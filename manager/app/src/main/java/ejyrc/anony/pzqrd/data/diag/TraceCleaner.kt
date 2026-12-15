package ejyrc.anony.pzqrd.data.diag

import android.content.Context
import ejyrc.anony.pzqrd.data.shell.KsuCliRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 检测类工具（Maple/春秋等）的「第三方痕迹」清理：
 *  1. 零宽字符命名的目录/文件（隐藏应用列表常用手段），列出并读出里面的包名；
 *  2. /data/local/tmp 的 mtime 与 ctime 严重不一致（chmod/chown/放文件留下的证据）；
 *  3. 临时目录里我们自己产生的 apk/img 残留。
 * 全部动作走 root shell，结果显示在管理器弹窗里，方便直接截屏。
 */
class TraceCleaner(private val context: Context) {
    private val ksuCli = KsuCliRepository(context)

    companion object {
        private val SCAN_DIRS = listOf(
            "/data/local/tmp",
            "/data/adb",
            "/data/system",
            "/data/app",
            "/data/misc",
            "/data/data",
            "/storage/emulated/0/Android/data",
            "/storage/emulated/0",
        )

        /** 零宽 / 不可见字符：U+180E、U+200B–U+200F、U+2060–U+2064、U+3164、U+FEFF、U+FFA0 */
        fun isZeroWidth(c: Char): Boolean {
            val code = c.code
            return code == 0x180E || code in 0x200B..0x200F || code in 0x2060..0x2064 ||
                code == 0x3164 || code == 0xFEFF || code == 0xFFA0 ||
                code in 0x115F..0x1160
        }

        fun hasZeroWidth(s: String): Boolean = s.any { isZeroWidth(it) }

        fun describe(s: String): String = buildString {
            for (c in s) {
                if (isZeroWidth(c)) {
                    append(String.format("<U+%04X>", c.code))
                } else if (c.code < 0x20) {
                    append(String.format("<0x%02X>", c.code))
                } else {
                    append(c)
                }
            }
        }
    }

    private val scanCmd = listOf(
        "echo '===== 零宽条目扫描'",
        "for d in " + SCAN_DIRS.joinToString(" ") +
            "; do find \"\$d\" -maxdepth 2 -print 2>/dev/null; done",
        "echo '===== 临时目录时间戳'",
        "stat -c '%n mtime=%Y ctime=%Z' /data/local/tmp 2>/dev/null",
        "stat -c '%n mtime=%Y ctime=%Z' /data/adb/ksu 2>/dev/null",
        "echo '===== 临时目录内容'",
        "ls -la /data/local/tmp 2>/dev/null",
        "echo '===== done'",
    )

    suspend fun scan(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.appendLine("# 痕迹扫描 $ts")

        val raw = runCatching { ksuCli.runRootCommands(scanCmd) }.getOrElse {
            sb.appendLine("root shell failed: " + it.message)
            return@withContext sb.toString()
        }

        val hits = raw.filter { line ->
            line.isNotBlank() && !line.startsWith("=====") &&
                !line.startsWith("mtime=") && !line.contains(" mtime=") &&
                hasZeroWidth(line)
        }

        sb.appendLine()
        sb.appendLine("# 零宽字符条目：${hits.size} 个")
        if (hits.isEmpty()) {
            sb.appendLine("未发现零宽字符命名的目录/文件（${SCAN_DIRS.size} 个目录已扫）")
        }
        hits.forEach { sb.appendLine(" * " + describe(it)) }

        // 把命中的条目内容也抓出来（隐藏应用列表一般就是一个写着包名的文本文件）
        if (hits.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("# 命中条目内容")
            runCatching {
                ksuCli.runRootCommands(
                    hits.take(8).map { p ->
                        "echo \"--- " + p.replace("\"", "") + "\"; ls -la '" + p + "' 2>&1 | head -20; " +
                            "for f in '" + p + "'/*; do echo \"[file] \$f\"; head -c 400 \"\$f\" 2>/dev/null; echo; done"
                    },
                ).forEach { sb.appendLine(it) }
            }.onFailure { sb.appendLine("read content failed: " + it.message) }
        }

        sb.appendLine()
        sb.appendLine("# 其余采集（时间戳 / tmp 内容）")
        raw.filter { it.contains("mtime=") || it.startsWith("-") || it.startsWith("d") }
            .forEach { sb.appendLine(it) }
        sb.toString()
    }

    /** 一键清理：备份记录 → 删零宽条目 → 清 tmp 残留 → 时间戳对齐。 */
    suspend fun clean(): String = withContext(Dispatchers.IO) {
        val sb = StringBuilder()
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val logFile = "/data/adb/ksu/log/zw_clean_$ts.txt"
        sb.appendLine("# 痕迹清理 $ts")

        val raw = runCatching { ksuCli.runRootCommands(scanCmd) }.getOrElse {
            sb.appendLine("scan failed: " + it.message)
            return@withContext sb.toString()
        }
        val hits = raw.filter { line ->
            line.isNotBlank() && !line.startsWith("=====") && !line.contains(" mtime=") &&
                hasZeroWidth(line)
        }

        sb.appendLine("零宽条目 " + hits.size + " 个")
        hits.forEach { sb.appendLine(" * " + describe(it)) }

        val cmds = mutableListOf(
            "echo '===== 备份记录'",
            "mkdir -p /data/adb/ksu/log 2>/dev/null",
            "printf '%s\\n' " + hits.joinToString(" ") { "'" + it.replace("'", "") + "'" } +
                " > '" + logFile + "' 2>/dev/null; echo saved: " + logFile,
            "echo '===== 删除零宽条目'",
        )
        if (hits.isEmpty()) cmds += "echo nothing to delete"
        hits.forEach { cmds += "rm -rf '" + it + "' 2>&1; echo rm: '" + it.replace("'", "") + "'" }

        cmds += listOf(
            "echo '===== 清理 tmp 残留'",
            "rm -f /data/local/tmp/*.apk /data/local/tmp/*.img /data/local/tmp/ksuinit* 2>/dev/null; echo tmp cleaned",
            "echo '===== 时间戳对齐'",
            "touch /data/local/tmp 2>&1; touch /data/adb/ksu 2>&1; echo touched",
            "stat -c '%n mtime=%Y ctime=%Z' /data/local/tmp 2>/dev/null",
            "echo '===== 复查'",
            "for d in " + SCAN_DIRS.joinToString(" ") +
                "; do find \"\$d\" -maxdepth 2 -print 2>/dev/null; done | grep -c . ",
            "echo '===== done'",
        )

        runCatching { ksuCli.runRootCommands(cmds) }.getOrElse {
            sb.appendLine("clean failed: " + it.message)
            return@withContext sb.toString()
        }.forEach { sb.appendLine(it) }

        sb.appendLine()
        sb.appendLine("提示：若 Maple 仍报“零宽目录”，说明条目不在已扫目录内，把扫描结果截图发我即可。")
        sb.toString()
    }
}
