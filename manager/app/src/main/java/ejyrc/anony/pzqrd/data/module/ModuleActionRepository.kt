package ejyrc.anony.pzqrd.data.module

import android.os.Environment
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import ejyrc.anony.pzqrd.data.shell.InteractiveShellSession
import ejyrc.anony.pzqrd.data.shell.KsuCliRepository
import ejyrc.anony.pzqrd.domain.model.ModuleActionUpdate

class ModuleActionRepository(
    private val ksuCliRepository: KsuCliRepository,
) {
    @Volatile
    private var session: InteractiveShellSession? = null

    fun execute(moduleId: String): Flow<ModuleActionUpdate> = callbackFlow {
        val current = ksuCliRepository.openModuleActionSession(
            moduleId = moduleId,
            onOutput = { text -> trySend(ModuleActionUpdate.Output(text)) },
            onExit = { code ->
                trySend(ModuleActionUpdate.Completed(code == 0))
                close()
            },
        )
        session = current
        awaitClose {
            current.close()
            if (session === current) session = null
        }
    }

    /** 终止正在运行的脚本。 */
    fun stop() {
        session?.close()
    }

    /** 把界面输入的一行内容写进正在运行的脚本，返回是否写入成功。 */
    fun sendInput(text: String): Boolean = session?.send(text) == true

    suspend fun saveLog(content: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val date = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.getDefault()).format(Date())
            val file = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "KernelSU_module_action_log_$date.log",
            )
            file.writeText(content)
            file.absolutePath
        }
    }
}