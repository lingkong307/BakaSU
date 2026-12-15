package ejyrc.anony.pzqrd.data.shell

import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.system.Os
import android.util.Log
import androidx.core.net.toUri
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ShellUtils
import com.topjohnwu.superuser.io.SuFile
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Properties
import java.util.concurrent.Executor
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ejyrc.anony.pzqrd.BuildConfig
import ejyrc.anony.pzqrd.Natives
import ejyrc.anony.pzqrd.R
import ejyrc.anony.pzqrd.data.module.registry.DownloadVerificationException
import ejyrc.anony.pzqrd.data.module.registry.RegistryDownloadStore
import ejyrc.anony.pzqrd.data.module.registry.copyForInstall
import ejyrc.anony.pzqrd.domain.model.LkmSelection
import org.json.JSONArray
import org.json.JSONObject

/**
 * @author weishu
 * @date 2023/1/1.
 */
class KsuCliRepository(context: Context) {
    private companion object {
        const val TAG = "KsuCli"
        // 本定制管理器签名证书的 SHA-256（与内核 manager_sign.h 的 EXPECTED_HASH_CUSTOM 一致）
        const val CUSTOM_MANAGER_CERT_SHA256 =
            "60805d4e207f3b717309736455ac3632a199e2714e57df48146e3c1f9c99e696"
        val MODULE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]+$")
    }

    private val nativeLibraryDir = context.applicationInfo.nativeLibraryDir
    private val shellLock = Any()
    private var rootShell: Shell? = null
    private var globalMountShell: Shell? = null

    private fun getNativeLibraryPath(name: String): String {
        val library = File(nativeLibraryDir, System.mapLibraryName(name))
        require(library.isFile) {
            "${library.name} was not found in the application native library path"
        }
        return library.absolutePath
    }

    fun getKsuDaemonPath(): String = getNativeLibraryPath("core")

    /** Shared shells belong to this repository; callers must not close them. */
    fun getRootShell(globalMnt: Boolean = false): Shell = synchronized(shellLock) {
        val cached = if (globalMnt) globalMountShell else rootShell
        if (cached != null && cached.isAlive) {
            cached
        } else {
            createRootShell(globalMnt).also {
                if (globalMnt) globalMountShell = it else rootShell = it
            }
        }
    }

    fun generateMainShellBuilder(): Shell.Builder {
        val builder = Shell.Builder.create()
        try {
            builder.setCommands(getKsuDaemonPath(), "debug", "su")
            builder.build().close()
        } catch (e: Throwable) {
            Log.w(TAG, "ksu failed: ", e)
            try {
                builder.setCommands("su")
                builder.build().close()
            } catch (e: Throwable) {
                Log.e(TAG, "su failed: ", e)
                builder.setCommands("sh")
                builder.build().close()
            }
        }

        return builder
    }

    inline fun <T> withNewRootShell(
        globalMnt: Boolean = false,
        block: Shell.() -> T,
    ): T = createRootShell(globalMnt).use(block)

    fun createRootShell(globalMnt: Boolean = false): Shell {
        Shell.enableVerboseLogging = BuildConfig.DEBUG
        val builder = Shell.Builder.create()
        return try {
            if (globalMnt) {
                builder.build(getKsuDaemonPath(), "debug", "su", "-g")
            } else {
                builder.build(getKsuDaemonPath(), "debug", "su")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "ksu failed: ", e)
            try {
                if (globalMnt) {
                    builder.build("su", "-mm")
                } else {
                    builder.build("su")
                }
            } catch (e: Throwable) {
                Log.e(TAG, "su failed: ", e)
                builder.build("sh")
            }
        }
    }

    fun execKsud(args: String, newShell: Boolean = false, globalMnt: Boolean = false): Boolean = if (newShell) {
        withNewRootShell(globalMnt = globalMnt) {
            ShellUtils.fastCmdResult(this, "${getKsuDaemonPath()} $args")
        }
    } else {
        ShellUtils.fastCmdResult(getRootShell(globalMnt), "${getKsuDaemonPath()} $args")
    }

    private fun shellQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

    data class DynamicManagerCliConfig(
        val size: Int = 0,
        val hash: String = "",
    ) {
        fun isValid(): Boolean = size > 0 && hash.length == 64
    }

    suspend fun getDynamicManagerConfig(): DynamicManagerCliConfig? = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val result = shell.newJob()
            .add("${getKsuDaemonPath()} kernel dynamic-manager get --internal true")
            .to(ArrayList<String>(), null)
            .exec()
        if (!result.isSuccess) return@withContext null

        runCatching {
            val obj = JSONObject(result.out.joinToString("\n"))
            DynamicManagerCliConfig(
                size = obj.optInt("size", 0),
                hash = obj.optString("hash", ""),
            )
        }.getOrNull()
    }

    fun setDynamicManager(size: Int, hash: String): Boolean {
        val result = execKsud("kernel dynamic-manager set $size $hash", true)
        Log.i(TAG, "set dynamic manager result: $result")
        return result
    }

    fun setDynamicManagerApk(apkPath: String): Boolean {
        val result = execKsud("kernel dynamic-manager set-apk ${shellQuote(apkPath)}", true)
        Log.i(TAG, "set dynamic manager apk result: $result")
        return result
    }

    /** 在 root shell 里顺序执行若干命令，逐条回收输出（诊断用）。 */
    suspend fun runRootCommands(commands: List<String>): List<String> = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val job = commands.fold(shell.newJob()) { acc, cmd -> acc.add(cmd) }
        val out = job.to(ArrayList<String>(), null).exec().out
        out.map { it.trimEnd() }
    }

    fun clearDynamicManager(): Boolean {
        val result = execKsud("kernel dynamic-manager clear", true)
        Log.i(TAG, "clear dynamic manager result: $result")
        return result
    }

    /**
     * 判定当前管理器是否为“官方管理器”：完全在本地比对签名证书指纹，
     * 不再依赖 root shell 调 ksud（未加冕时那条命令必然失败会被误判成非官方）。
     */
    suspend fun isOfficialSignature(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                    .signingInfo?.apkContentsSigners
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES).signatures
            }
            val der = signers?.firstOrNull()?.toByteArray() ?: return@runCatching false
            val hex = MessageDigest.getInstance("SHA-256")
                .digest(der)
                .joinToString("") { "%02x".format(it) }
            Log.i(TAG, "manager cert sha256: $hex")
            hex == CUSTOM_MANAGER_CERT_SHA256
        }.getOrDefault(false)
    }

    suspend fun getFeatureStatus(feature: String): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val out = shell.newJob()
            .add("${getKsuDaemonPath()} feature check $feature").to(ArrayList<String>(), null)
            .exec().out
        out.firstOrNull()?.trim().orEmpty()
    }

    suspend fun getFeaturePersistValue(feature: String): Long? = readFeatureValue("--config $feature")

    // Current value in kernel
    suspend fun getFeatureValue(feature: String): Long? = readFeatureValue(feature)

    private suspend fun readFeatureValue(args: String): Long? = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val out = shell.newJob()
            .add("${getKsuDaemonPath()} feature get $args")
            .to(ArrayList<String>(), null)
            .exec().out
        val valueLine =
            out.firstOrNull { it.trim().startsWith("Value:") } ?: return@withContext null
        valueLine.substringAfter("Value:").trim().toLongOrNull()
    }

    fun install() {
        val start = SystemClock.elapsedRealtime()
        val libadbroot = getNativeLibraryPath("netutil")
        val result = execKsud("install --libadbroot $libadbroot", true)
        Log.w(TAG, "install result: $result, cost: ${SystemClock.elapsedRealtime() - start}ms")
    }

    fun listModules(): String {
        val shell = getRootShell()

        val out = shell.newJob()
            .add("${getKsuDaemonPath()} module list").to(ArrayList(), null).exec().out
        return out.joinToString("\n").ifBlank { "[]" }
    }

    fun getModuleCount(): Int {
        val result = listModules()
        runCatching {
            val array = JSONArray(result)
            return array.length()
        }.getOrElse { return 0 }
    }

    fun getSuperuserCount(): Int = Natives.getSuperuserCount()

    fun toggleModule(id: String, enable: Boolean): Boolean {
        val cmd = if (enable) {
            "module enable $id"
        } else {
            "module disable $id"
        }
        val result = execKsud(cmd, true)
        Log.i(TAG, "$cmd result: $result")
        return result
    }

    fun uninstallModule(id: String): Boolean {
        val cmd = "module uninstall $id"
        val result = execKsud(cmd, true)
        Log.i(TAG, "uninstall module $id result: $result")
        return result
    }

    fun undoUninstallModule(id: String): Boolean {
        val cmd = "module undo-uninstall $id"
        val result = execKsud(cmd, true)
        Log.i(TAG, "undo uninstall module $id result: $result")
        return result
    }

    private fun flashWithIO(
        cmd: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Shell.Result {
        val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStdout(s ?: "")
            }
        }

        val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStderr(s ?: "")
            }
        }

        return withNewRootShell {
            newJob().add(cmd).to(stdoutCallback, stderrCallback).exec()
        }
    }

    fun flashModule(
        context: Context,
        uri: Uri,
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val root = File(context.filesDir, RegistryDownloadStore.DIR_NAME)
        val expected = if (uri.scheme == "file") uri.path?.let { RegistryDownloadStore.expectedFor(root, File(it)) } else null
        val file = File.createTempFile("module-", ".zip", context.cacheDir)
        try {
            try {
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open module")
                input.use { copyForInstall(it, file, expected) }
            } catch (error: IOException) {
                if (error is DownloadVerificationException) uri.path?.let { RegistryDownloadStore.delete(root, File(it)) }
                onStderr(context.getString(if (error is DownloadVerificationException) R.string.repo_install_verify_failed else R.string.repo_error_module_archive))
                onFinish(false, 1)
                return false
            }
            val cmd = "module install ${file.absolutePath}"
            val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
            Log.i("KernelSU", "install module $uri result: $result")

            onFinish(result.isSuccess && moduleNeedsReboot(file), result.code)
            return result.isSuccess
        } finally {
            file.delete()
        }
    }

    private fun moduleNeedsReboot(zip: File): Boolean {
        val id = runCatching {
            ZipFile(zip).use { archive ->
                val entry = archive.getEntry("module.prop") ?: return@use null
                archive.getInputStream(entry).bufferedReader().useLines { lines ->
                    lines.map { it.trim() }.firstOrNull { it.startsWith("id=") }
                        ?.substringAfter('=')?.trim()
                }
            }
        }.getOrNull()
        if (id == null || !MODULE_ID_REGEX.matches(id)) return true
        val dir = shellQuote("/data/adb/modules/$id")
        return runCatching {
            !ShellUtils.fastCmdResult(getRootShell(), "[ -d $dir ] && [ ! -e $dir/update ]")
        }.getOrDefault(true)
    }

    fun flashAnyKernel(
        zipFile: File,
        slot: String?,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val command = buildString {
            append("${getKsuDaemonPath()} anykernel3 ${shellQuote(zipFile.absolutePath)}")
            slot?.let {
                append(" --slot ${shellQuote(it)}")
            }
        }
        val result = flashWithIO(command, onStdout, onStderr)
        Log.i(TAG, "AnyKernel3 flash result: ${result.isSuccess}, code: ${result.code}")
        return result.isSuccess
    }

    /**
     * 打开一个 stdin 常开的 root shell，把模块脚本跑在里面。
     * 脚本里出现 `read` 一类的输入提示时，界面上的输入框可以直接把内容写回去。
     */
    fun openModuleActionSession(
        moduleId: String,
        onOutput: (String) -> Unit,
        onExit: (Int) -> Unit,
    ): InteractiveShellSession {
        val session = InteractiveShellSession(listOf(getKsuDaemonPath(), "debug", "su"))
        session.start(onChunk = onOutput, onExit = onExit)
        session.send("${getKsuDaemonPath()} module action ${shellQuote(moduleId)}")
        return session
    }

    fun runModuleAction(
        moduleId: String,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val stdoutCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStdout(s ?: "")
            }
        }

        val stderrCallback: CallbackList<String?> = object : CallbackList<String?>() {
            override fun onAddElement(s: String?) {
                onStderr(s ?: "")
            }
        }

        val result = withNewRootShell(true) {
            newJob().add("${getKsuDaemonPath()} module action $moduleId")
                .to(stdoutCallback, stderrCallback).exec()
        }

        Log.i("KernelSU", "Module runAction result: $result")

        return result.isSuccess
    }

    /** A dedicated shell keeps the script out of the manager's command stream. */
    fun runOneshotScript(command: String, onStdout: (String) -> Unit, onStderr: (String) -> Unit): Int = withNewRootShell(globalMnt = true) {
        check(isRoot) { "Root access is unavailable" }
        val direct = Executor { it.run() }
        val stdout = object : CallbackList<String?>(direct, null) {
            override fun onAddElement(s: String?) = onStdout(s.orEmpty())
        }
        val stderr = object : CallbackList<String?>(direct, null) {
            override fun onAddElement(s: String?) = onStderr(s.orEmpty())
        }
        newJob().add(command).to(stdout, stderr).exec().code
    }

    fun removeScriptDirectory(path: String): Boolean = withNewRootShell {
        isRoot && ShellUtils.fastCmdResult(this, "rm -rf -- ${shellQuote(path)}")
    }

    fun restoreBoot(
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val result = flashWithIO(
            "${getKsuDaemonPath()} boot-restore -f",
            onStdout,
            onStderr,
        )
        onFinish(result.isSuccess, result.code)
        return result.isSuccess
    }

    fun uninstallPermanently(
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
    ): Boolean {
        val result =
            flashWithIO(
                "${getKsuDaemonPath()} uninstall --package-name ${BuildConfig.APPLICATION_ID}",
                onStdout,
                onStderr,
            )
        onFinish(result.isSuccess, result.code)
        return result.isSuccess
    }

    fun installBoot(
        context: Context,
        bootUri: Uri?,
        lkm: LkmSelection,
        ota: Boolean,
        partition: String?,
        allowShell: Boolean = false,
        enableAdb: Boolean = false,
        forceBackup: Boolean = false,
        onFinish: (Boolean, Int) -> Unit,
        onStdout: (String) -> Unit,
        onStderr: (String) -> Unit,
        flash: Boolean = false,
        flashBothSlots: Boolean = false,
    ): Boolean {
        val resolver = context.contentResolver

        val bootFile = bootUri?.let { uri ->
            with(resolver.openInputStream(uri)) {
                val bootFile = File(context.cacheDir, "boot.img")
                bootFile.outputStream().use { output ->
                    this?.copyTo(output)
                }

                bootFile
            }
        }

        var cmd = "boot-patch"

        cmd += if (bootFile == null) {
            // no boot.img, use -f to flash
            " -f"
        } else {
            // 选定镜像修补；用户勾选“修补后刷入”时再追加 -f，由 ksud 写回真实分区
            " -b ${bootFile.absolutePath}" + if (flash) " -f" else ""
        }

        if (ota) {
            cmd += " -u"
        }

        var lkmFile: File? = null
        // 优先使用 APK 内置的 ko（随包分发，匹配定制管理器身份），其次才是用户选择的文件 / KMI 在线下载
        val requestedKmi = (lkm as? LkmSelection.KmiString)?.value
        if (lkm !is LkmSelection.LkmUri) {
            val builtinName = pickBuiltinLkmAsset(context, requestedKmi)
            if (builtinName != null) {
                lkmFile = copyBuiltinLkmAsset(context, builtinName)
            }
        }

        // 内置 ksuinit：显式传给 boot-patch，避免依赖 ksud 二进制内 rust_embed 是否打包了 ksuinit
        copyBuiltinAsset(context, "ksuinit")?.let { initFile ->
            cmd += " -i ${initFile.absolutePath}"
        }

        if (lkmFile != null) {
            cmd += " -m ${lkmFile.absolutePath}"
        } else {
            when (lkm) {
                is LkmSelection.LkmUri -> {
                    lkmFile = with(resolver.openInputStream(lkm.uri.toUri())) {
                        val file = File(context.cacheDir, "kernelsu-tmp-lkm.ko")
                        file.outputStream().use { output ->
                            this?.copyTo(output)
                        }

                        file
                    }
                    cmd += " -m ${lkmFile?.absolutePath}"
                }

                is LkmSelection.KmiString -> {
                    cmd += " --kmi ${lkm.value}"
                }

                LkmSelection.KmiNone -> {
                    // do nothing
                }
            }
        }

        // output dir
        if (bootFile != null) {
            val downloadsDir =
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            cmd += " -o $downloadsDir"
        }

        partition?.let { part ->
            cmd += " --partition $part"
        }

        // 双槽同时刷入：另一个 A/B 槽位也写一遍，避免刷错槽后切换槽位不生效
        if (flashBothSlots) {
            cmd += " --flash-both-slots"
        }

        if (allowShell) {
            cmd += " --allow-shell"
        }
        if (enableAdb) {
            cmd += " --enable-adbd"
        }
        if (forceBackup) {
            cmd += " --backup"
        }

        val result = flashWithIO("${getKsuDaemonPath()} $cmd", onStdout, onStderr)
        Log.i("KernelSU", "install boot result: ${result.isSuccess}")

        bootFile?.delete()
        lkmFile?.delete()

        // 直装，或“选定镜像 + 修补后刷入”，成功后都应提示重启并从内置资产更新 /data/adb
        val flashed = bootUri == null || flash
        onFinish(flashed && result.isSuccess, result.code)

        if (flashed && result.isSuccess) {
            install()
        }

        return result.isSuccess
    }

    fun reboot(reason: String = "") {
        if (reason == "soft_reboot") {
            execKsud("soft-reboot", newShell = true, globalMnt = true)
            return
        }
        val shell = getRootShell()
        if (reason == "recovery") {
            // KEYCODE_POWER = 26, hide incorrect "Factory data reset" message
            ShellUtils.fastCmd(shell, "/system/bin/input keyevent 26")
        }
        ShellUtils.fastCmd(
            shell,
            "/system/bin/svc power reboot $reason || /system/bin/reboot $reason",
        )
    }

    fun rootAvailable(): Boolean {
        val shell = getRootShell()
        return shell.isRoot
    }

    suspend fun getCurrentKmi(): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info current-kmi"
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd")
    }

    suspend fun getSupportedKmis(): List<String> = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info supported-kmis"
        val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
        out.filter { it.isNotBlank() }.map { it.trim() }
    }

    suspend fun isAbDevice(): Boolean = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info is-ab-device"
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim().toBoolean()
    }

    suspend fun getDefaultPartition(): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        if (shell.isRoot) {
            val cmd = "boot-info default-partition"
            ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
        } else {
            if (!Os.uname().release.contains("android12-")) "init_boot" else "boot"
        }
    }

    suspend fun getSlotSuffix(ota: Boolean): String = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = if (ota) {
            "boot-info slot-suffix --ota"
        } else {
            "boot-info slot-suffix"
        }
        ShellUtils.fastCmd(shell, "${getKsuDaemonPath()} $cmd").trim()
    }

    suspend fun getAvailablePartitions(): List<String> = withContext(Dispatchers.IO) {
        val shell = getRootShell()
        val cmd = "boot-info available-partitions"
        val out = shell.newJob().add("${getKsuDaemonPath()} $cmd").to(ArrayList(), null).exec().out
        out.filter { it.isNotBlank() }.map { it.trim() }
    }

    fun hasMagisk(): Boolean {
        val shell = getRootShell(true)
        val result = shell.newJob().add("which magisk").exec()
        Log.i(TAG, "has magisk: ${result.isSuccess}")
        return result.isSuccess
    }

    fun isSepolicyValid(rules: String?): Boolean {
        if (rules == null) {
            return true
        }
        val shell = getRootShell()
        val result =
            shell.newJob().add("${getKsuDaemonPath()} sepolicy check '$rules'")
                .to(ArrayList(), null)
                .exec()
        return result.isSuccess
    }

    fun getSepolicy(pkg: String): String {
        val shell = getRootShell()
        val result =
            shell.newJob().add("${getKsuDaemonPath()} profile get-sepolicy $pkg")
                .to(ArrayList(), null)
                .exec()
        Log.i(TAG, "code: ${result.code}, out: ${result.out}, err: ${result.err}")
        return result.out.joinToString("\n")
    }

    fun setSepolicy(pkg: String, rules: String): Boolean {
        val shell = getRootShell()
        val result = shell.newJob().add("${getKsuDaemonPath()} profile set-sepolicy $pkg '$rules'")
            .to(ArrayList(), null).exec()
        Log.i(TAG, "set sepolicy result: ${result.code}")
        return result.isSuccess
    }

    fun listAppProfileTemplates(): List<String> {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile list-templates")
            .to(ArrayList(), null)
            .exec().out
    }

    fun getAppProfileTemplate(id: String): String {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile get-template '$id'")
            .to(ArrayList(), null).exec().out.joinToString("\n")
    }

    fun setAppProfileTemplate(id: String, template: String): Boolean {
        val shell = getRootShell()
        val escapedTemplate = template.replace("\"", "\\\"")
        val cmd = """${getKsuDaemonPath()} profile set-template "$id" "$escapedTemplate""""
        return shell.newJob().add(cmd)
            .to(ArrayList(), null).exec().isSuccess
    }

    fun deleteAppProfileTemplate(id: String): Boolean {
        val shell = getRootShell()
        return shell.newJob().add("${getKsuDaemonPath()} profile delete-template '$id'")
            .to(ArrayList(), null).exec().isSuccess
    }

    fun runCmd(shell: Shell, cmd: String): String = shell.newJob()
        .add(cmd)
        .to(mutableListOf<String>(), null)
        .exec().out
        .joinToString("\n")

    fun forceStopApp(packageName: String) {
        val shell = getRootShell()
        val result = shell.newJob().add("am force-stop $packageName").exec()
        Log.i(TAG, "force stop $packageName result: $result")
    }

    fun launchApp(packageName: String) {
        val shell = getRootShell()
        val result =
            shell.newJob()
                .add("cmd package resolve-activity --brief $packageName | tail -n 1 | xargs cmd activity start-activity -n")
                .exec()
        Log.i(TAG, "launch $packageName result: $result")
    }

    fun restartApp(packageName: String) {
        forceStopApp(packageName)
        launchApp(packageName)
    }

    fun getMetaModuleImplement(): String {
        try {
            val metaModuleProp = SuFile.open("/data/adb/metamodule/module.prop")
            if (!metaModuleProp.isFile) {
                Log.i(TAG, "Meta module implement: None")
                return "None"
            }

            val prop = Properties()
            prop.load(metaModuleProp.newInputStream())

            val name = prop.getProperty("name")
            Log.i(TAG, "Meta module implement: $name")
            return name ?: "None"
        } catch (_: Throwable) {
            Log.i(TAG, "Meta module implement: None")
            return "None"
        }
    }

    fun getZygiskImplement(): String {
        val zygiskModuleIds = listOf(
            "zygisksu",
            "rezygisk",
        )

        for (moduleId in zygiskModuleIds) {
            if (SuFile.open("/data/adb/modules/$moduleId/disable").isFile || SuFile.open("/data/adb/modules/$moduleId/remove").isFile) continue

            val propFile = SuFile.open("/data/adb/modules/$moduleId/module.prop")
            if (!propFile.isFile) continue

            val prop = Properties()
            prop.load(propFile.newInputStream())

            val name = prop.getProperty("name")
            Log.i(TAG, "Zygisk implement: $name")
            return name ?: "None"
        }

        Log.i(TAG, "Zygisk implement: None")
        return "None"
    }

    fun addKernelUmountPath(path: String, flags: Int): Boolean {
        val shell = getRootShell()
        val flagsArg = if (flags >= 0) "--flags $flags" else ""
        val cmd = "${getKsuDaemonPath()} kernel umount add $path $flagsArg"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "add umount path $path result: $result")
        return result
    }

    fun removeKernelUmountPath(path: String): Boolean {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} kernel umount del $path"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "remove umount path $path result: $result")
        return result
    }

    fun listKernelUmountPaths(): String {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} kernel umount list"
        return try {
            runCmd(shell, cmd).trim()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list umount paths", e)
            ""
        }
    }

    fun addUmountConfigUmountPath(path: String, flags: Int): Boolean {
        val shell = getRootShell()
        val flagsArg = if (flags >= 0) "--flags $flags" else ""
        val cmd = "${getKsuDaemonPath()} umount-config add $path $flagsArg"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "add umount path $path result: $result")
        return result
    }

    fun removeUmountConfigUmountPath(path: String): Boolean {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} umount-config del $path"
        val result = ShellUtils.fastCmdResult(shell, cmd)
        Log.i(TAG, "remove umount path $path result: $result")
        return result
    }

    fun listUmountConfigUmountPaths(): String {
        val shell = getRootShell()
        val cmd = "${getKsuDaemonPath()} umount-config list"
        return try {
            runCmd(shell, cmd).trim()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to list umount paths", e)
            ""
        }
    }
}

private fun pickBuiltinLkmAsset(context: Context, kmi: String?): String? {
    val names = runCatching { context.assets.list("lkm")?.toList() }.getOrNull() ?: return null
    if (names.isEmpty()) return null
    if (!kmi.isNullOrBlank()) {
        names.firstOrNull { it.contains(kmi) }?.let { return it }
    }
    return if (names.size == 1) names.first() else null
}

private fun copyBuiltinAsset(context: Context, name: String): File? = runCatching {
    val file = File(context.cacheDir, name)
    context.assets.open(name).use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    file.setExecutable(true, false)
    file
}.getOrNull()

private fun copyBuiltinLkmAsset(context: Context, name: String): File? = runCatching {
    val file = File(context.cacheDir, name)
    context.assets.open("lkm/$name").use { input ->
        file.outputStream().use { output -> input.copyTo(output) }
    }
    file
}.getOrNull()
