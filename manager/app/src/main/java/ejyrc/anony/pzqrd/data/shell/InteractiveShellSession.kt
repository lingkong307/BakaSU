package ejyrc.anony.pzqrd.data.shell

import android.util.Log
import java.io.OutputStream
import java.util.concurrent.Executors

/**
 * 保持 stdin 打开的 root shell 会话。
 *
 * 模块脚本（action.sh 等）如果调用 `read` 等待输入，普通的 Shell 任务没有 stdin，
 * 会一直卡在那里。这里直接起一个 `ksud debug su` 进程：输出逐块回调给界面，
 * 用户在输入框里敲的内容原样写回同一个 stdin，脚本就能收到。
 */
class InteractiveShellSession(command: List<String>) {
    private companion object {
        const val TAG = "InteractiveShell"
        const val CHUNK_SIZE = 1024
    }

    private val process: Process = ProcessBuilder(command)
        .redirectErrorStream(true)
        .start()

    private val stdin: OutputStream = process.outputStream
    private val writer = Executors.newSingleThreadExecutor()
    private val reader = Executors.newSingleThreadExecutor()

    @Volatile
    private var closed = false

    fun start(onChunk: (String) -> Unit, onExit: (Int) -> Unit) {
        reader.execute {
            try {
                process.inputStream.bufferedReader(Charsets.UTF_8).use { stream ->
                    val buffer = CharArray(CHUNK_SIZE)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        onChunk(String(buffer, 0, count))
                    }
                }
            } catch (error: Throwable) {
                if (!closed) Log.w(TAG, "read shell output failed", error)
            }
            val code = runCatching { process.waitFor() }.getOrDefault(-1)
            // 主动停止时也要回调，否则界面会一直停在“运行中”
            onExit(code)
        }
    }

    /** 把一行输入写进 shell 的 stdin；进程已退出时返回 false。 */
    fun send(input: String): Boolean {
        if (closed || !process.isAlive) return false
        writer.execute {
            runCatching {
                stdin.write((input + "\n").toByteArray(Charsets.UTF_8))
                stdin.flush()
            }.onFailure { Log.w(TAG, "write shell stdin failed", it) }
        }
        return true
    }

    fun close() {
        closed = true
        runCatching { stdin.close() }
        runCatching { process.destroy() }
        writer.shutdownNow()
        reader.shutdownNow()
    }
}