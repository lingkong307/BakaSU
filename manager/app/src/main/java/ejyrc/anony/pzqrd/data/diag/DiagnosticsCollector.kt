package ejyrc.anony.pzqrd.data.diag

import android.content.Context
import android.os.Build
import ejyrc.anony.pzqrd.Natives
import ejyrc.anony.pzqrd.data.shell.KsuCliRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 把“为什么没 root / 为什么显示未安装”需要的原始事实一次性抓出来，
 * 显示在管理器页面上，方便直接截屏定位，不用再让用户自己跑命令。
 */
class DiagnosticsCollector(private val context: Context) {
    private val ksuCli = KsuCliRepository(context)

    private val rootCmds = listOf(
        "echo '===== root'",
        "id",
        "getprop ro.boot.slot_suffix",
        "getprop ro.boot.verifiedbootstate",
        "echo '===== module'",
        "cat /proc/modules 2>&1 | grep -i kernelsu",
        "echo '===== files'",
        "ls -l /data/adb/ksud 2>&1",
        "ls /data/adb/ksu 2>&1",
        "ls -l /data/adb/ksu/lib 2>&1",
        "echo '===== ksud'",
        "/data/adb/ksud -V 2>&1",
        "echo '===== dmesg'",
        "dmesg 2>/dev/null | grep -iE 'KernelSU|manager pkg|Crowning|crown' | tail -25",
        "echo '===== dyn'",
        "/data/adb/ksud kernel dynamic-manager get --internal true 2>&1",
        "echo '===== done'",
    )

    /** 一键“强制加冕”：把本管理器的真实签名写进内核动态管理器并触发同步重扫。 */
    suspend fun repair(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        sb.appendLine("# 强制加冕")
        val apk = context.packageResourcePath
        sb.appendLine("apk=$apk")

        val sign = runCatching {
            ksuCli.runRootCommands(listOf("/data/adb/ksud debug get-sign '$apk' 2>&1"))
        }.getOrElse {
            sb.appendLine("read signature failed: " + it.message)
            return@withContext sb.toString()
        }
        sb.appendLine("# get-sign")
        sign.forEach { sb.appendLine(it) }

        val signLine = sign.firstOrNull { it.contains("size") }.orEmpty()
        val size = Regex("size: ?(0x[0-9a-fA-F]+|[0-9]+)")
            .find(signLine)?.groupValues?.getOrNull(1)
        val hash = Regex("hash: ?([0-9a-fA-F]{128})")
            .find(signLine)?.groupValues?.getOrNull(1)

        // 即使取不到签名（例如 APK 带 v3 块），也要走 set-apk 让内核自己读签名
        if (size == null || hash == null) {
            sb.appendLine("! 解析签名失败，跳过 set，继续 set-apk")
            runCatching {
                ksuCli.runRootCommands(
                    listOf(
                        "echo '===== set-apk'",
                        "/data/adb/ksud kernel dynamic-manager set-apk '$apk' 2>&1",
                        "echo '===== get'",
                        "/data/adb/ksud kernel dynamic-manager get --internal true 2>&1",
                        "echo '===== crowning'",
                        "dmesg 2>/dev/null | grep -iE 'Crowning|manager pkg' | tail -10",
                        "echo '===== done'",
                    ),
                ).forEach { sb.appendLine(it) }
            }.onFailure { sb.appendLine("repair cmds failed: " + it.message) }
        } else {
            val cmds = listOf(
                "echo '===== set size=$size'",
                "/data/adb/ksud kernel dynamic-manager set $size $hash 2>&1",
                "echo '===== set-apk'",
                "/data/adb/ksud kernel dynamic-manager set-apk '$apk' 2>&1",
                "echo '===== get'",
                "/data/adb/ksud kernel dynamic-manager get --internal true 2>&1",
                "echo '===== crowning'",
                "dmesg 2>/dev/null | grep -iE 'Crowning|manager pkg|Found new base.apk' | tail -10",
                "echo '===== done'",
            )
            runCatching {
                ksuCli.runRootCommands(cmds).forEach { sb.appendLine(it) }
            }.onFailure { sb.appendLine("repair cmds failed: " + it.message) }
        }
        sb.toString()
    }

    suspend fun collect(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.appendLine("# 神秘管理诊断 $now")
        sb.appendLine("pkg=" + context.packageName)
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            sb.appendLine("ver=" + info.versionName + " (" + info.versionCode + ")")
        }
        sb.appendLine("device=" + Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE)
        sb.appendLine("kernel=" + System.getProperty("os.version").orEmpty())

        // 先放 root shell 采到的关键行（能读到内核模块和 dmesg 的部分）
        sb.appendLine()
        sb.appendLine("# root shell 采集（关键行在首屏）")
        runCatching {
            ksuCli.runRootCommands(rootCmds).forEach { sb.appendLine(it) }
        }.onFailure { sb.appendLine("root shell failed: " + it.message) }

        sb.appendLine()
        sb.appendLine("# 内核接口 (JNI)")
        sb.appendLine("isManager=" + safe { Natives.isManager })
        sb.appendLine("version=" + safe { Natives.version })
        sb.appendLine("kernelUapi=" + safe { Natives.kernelUAPIVersion })
        sb.appendLine("managerUapi=" + safe { Natives.managerUAPIVersion })
        sb.appendLine("isLkmMode=" + safe { Natives.isLkmMode })
        sb.appendLine("isFullFeatured=" + safe { Natives.isFullFeatured() })
        sb.appendLine("fullVersion=" + safe { Natives.getFullVersion() })
        val officialSignature = runCatching { ksuCli.isOfficialSignature(context) }
            .getOrElse { "ERR: " + it.message }
        sb.appendLine("isOfficialSignature=$officialSignature")

        sb.appendLine()
        sb.appendLine("# /proc/modules（应用身份直读）")
        runCatching {
            java.io.File("/proc/modules").useLines { lines ->
                lines.filter { it.startsWith("kernelsu") }.forEach { sb.appendLine(it) }
            }
        }.onFailure { sb.appendLine("read /proc/modules failed: " + it.message) }

        sb.toString()
    }

    private fun <T> safe(block: () -> T): String = runCatching { block().toString() }
        .getOrElse { "ERR: " + it.message }
}
