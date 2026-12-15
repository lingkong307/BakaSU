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
        "echo '===== files'",
        "ls -l /data/adb/ksud 2>&1",
        "ls /data/adb/ksu 2>&1",
        "ls -l /data/adb/ksu/lib 2>&1",
        "echo '===== ksud'",
        "/data/adb/ksud -V 2>&1",
        "echo '===== dmesg'",
        "dmesg 2>/dev/null | grep -iE 'KernelSU|manager pkg|Crowning|crown|kernelsu|ksu fd' | tail -30",
        "echo '===== ksud-log'",
        "L=\$(ls -t /data/adb/ksu/log 2>/dev/null | head -1); [ -n \"\$L\" ] && tail -30 /data/adb/ksu/log/\$L",
        "echo '===== done'",
    )

    suspend fun collect(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val now = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.appendLine("# 神秘管理诊断 $now")
        sb.appendLine("pkg=" + context.packageName)
        runCatching {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                0,
            )
            sb.appendLine("ver=" + info.versionName + " (" + info.versionCode + ")")
        }
        sb.appendLine("device=" + Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE)
        sb.appendLine("kernel=" + System.getProperty("os.version").orEmpty())

        sb.appendLine()
        sb.appendLine("# 内核接口 (JNI)")
        sb.appendLine("isManager=" + safe { Natives.isManager })
        sb.appendLine("version=" + safe { Natives.version })
        sb.appendLine("kernelUapi=" + safe { Natives.kernelUAPIVersion })
        sb.appendLine("managerUapi=" + safe { Natives.managerUAPIVersion })
        sb.appendLine("isLkmMode=" + safe { Natives.isLkmMode })
        sb.appendLine("isFullFeatured=" + safe { Natives.isFullFeatured() })
        sb.appendLine("fullVersion=" + safe { Natives.getFullVersion() })
        // 挂起函数必须先在协程里取出来，不能塞进普通 lambda
        val officialSignature = runCatching { ksuCli.isOfficialSignature(context) }
            .getOrElse { "ERR: " + it.message }
        sb.appendLine("isOfficialSignature=$officialSignature")

        sb.appendLine()
        sb.appendLine("# /proc/modules")
        runCatching {
            java.io.File("/proc/modules").useLines { lines ->
                lines.filter { it.startsWith("kernelsu") }.forEach { sb.appendLine(it) }
            }
        }.onFailure { sb.appendLine("read /proc/modules failed: " + it.message) }

        sb.appendLine()
        sb.appendLine("# root shell 采集")
        runCatching {
            ksuCli.runRootCommands(rootCmds).forEach { sb.appendLine(it) }
        }.onFailure {
            sb.appendLine("root shell failed: " + it.message)
        }

        sb.toString()
    }

    private fun <T> safe(block: () -> T): String = runCatching { block().toString() }
        .getOrElse { "ERR: " + it.message }
}
