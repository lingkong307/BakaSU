package ejyrc.anony.pzqrd.data.kernel

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ejyrc.anony.pzqrd.Natives
import ejyrc.anony.pzqrd.Natives.KernelPatchImplementation
import ejyrc.anony.pzqrd.data.shell.KsuCliRepository
import ejyrc.anony.pzqrd.data.system.isSELinuxPermissive
import ejyrc.anony.pzqrd.domain.model.KernelFeatureSettings
import ejyrc.anony.pzqrd.domain.model.KernelStatus
import ejyrc.anony.pzqrd.domain.model.ManagerRecord
import ejyrc.anony.pzqrd.domain.model.ManagerRuntimeInfo
import ejyrc.anony.pzqrd.getKernelVersion

class KernelRepository(
    private val application: Application,
    private val ksuCliRepository: KsuCliRepository,
) {
    suspend fun getStatus(): KernelStatus = withContext(Dispatchers.IO) {
        val kernelVersion = getKernelVersion()
        // 只要当前能拿到 root，就把自己写进内核的动态管理器并同步重扫一次；
        // 内核随后的扫描会按包名/签名加冕我们，不必等重启。
        val canRootFirst = runCatching { ksuCliRepository.rootAvailable() }.getOrDefault(false)
        if (canRootFirst && !managerSelfRegistered) {
            managerSelfRegistered = runCatching {
                ksuCliRepository.setDynamicManagerApk(application.packageResourcePath)
            }.getOrDefault(false)
        }
        // 内核认定我们是管理器（crowned）时最理想；但定制包里内核管理器判定可能滞后，
        // 这里用三条旁证补足：能读到内核版本号 / 已拿到 root shell / 模块确实已加载。
        val isCrowned = runCatching { Natives.isManager }.getOrDefault(false)
        val rawVersion = runCatching { Natives.version }.getOrDefault(0)
        val isRootAvailable = runCatching { ksuCliRepository.rootAvailable() }.getOrDefault(false)
        val lkmLoaded = runCatching {
            java.io.File("/proc/modules").useLines { lines ->
                lines.any { it.startsWith("kernelsu") }
            }
        }.getOrDefault(false)
        val isManager = isCrowned || rawVersion > 0 || isRootAvailable || lkmLoaded
        val ksuVersion = when {
            rawVersion > 0 -> rawVersion
            isManager -> RAW_FALLBACK_VERSION
            else -> null
        }
        val kernelUapi = runCatching { Natives.kernelUAPIVersion }.getOrDefault(0).takeIf { it > 0 }
        val managerUapi = runCatching { Natives.managerUAPIVersion }.getOrDefault(1)
        val fullVersion = runCatching { Natives.getFullVersion() }.getOrDefault("Unknown")
        KernelStatus(
            isManager = isManager,
            ksuVersion = ksuVersion,
            managerUAPIVersion = managerUapi,
            kernelUAPIVersion = kernelUapi,
            ksuFullVersion = "$fullVersion (${if (rawVersion > 0) rawVersion else RAW_FALLBACK_VERSION}/" +
                "${kernelUapi ?: "未上报"})",
            lkmMode = if (lkmLoaded) true else runCatching { Natives.isLkmMode }.getOrDefault(false),
            kernelVersion = kernelVersion,
            isRootAvailable = isRootAvailable,
            // 读不到内核 uapi 时无法判定是否“功能完整”，不要弹出误导性的“需要更新内核”
            isFullFeatured = isRootAvailable && (
                kernelUapi == null || runCatching { Natives.isFullFeatured() }.getOrDefault(false)
                ),
            isSELinuxPermissive = runCatching { isSELinuxPermissive() }.getOrDefault(false),
            isOfficialSignature = runCatching {
                ksuCliRepository.isOfficialSignature(application)
            }.getOrDefault(false),
            kernelPatchImplementation = runCatching {
                Natives.getKernelPatchImplementation()
            }.getOrDefault(KernelPatchImplementation.NONE),
            hookType = runCatching { Natives.getHookType() }.getOrDefault(""),
            isSafeMode = runCatching { Natives.isSafeMode }.getOrDefault(false),
            isLateLoadMode = runCatching { Natives.isLateLoadMode }.getOrDefault(false),
            isPrBuild = runCatching { Natives.isPrBuild }.getOrDefault(false),
        )
    }

    suspend fun getManagerRuntimeInfo(): ManagerRuntimeInfo = withContext(Dispatchers.IO) {
        ManagerRuntimeInfo(
            managers = runCatching { Natives.getManagersList()?.managers.orEmpty() }
                .getOrDefault(emptyList())
                .map { ManagerRecord(it.uid, it.signatureIndex) },
            dynamicSignatureEnabled = runCatching {
                Natives.getDynamicManager()?.isValid() == true
            }.getOrDefault(false),
        )
    }

    suspend fun getFeatureSettings(): KernelFeatureSettings = withContext(Dispatchers.IO) {
        KernelFeatureSettings(
            suEnabled = runCatching { Natives.isSuEnabled() }.getOrDefault(false),
            kernelUmountEnabled = runCatching { Natives.isKernelUmountEnabled() }.getOrDefault(false),
            suLogEnabled = runCatching { Natives.isSuLogEnabled() }.getOrDefault(false),
            selinuxHideEnabled = runCatching { Natives.isSelinuxHideEnabled() }.getOrDefault(false),
            defaultUmountModules = runCatching { Natives.isDefaultUmountModules() }.getOrDefault(
                false,
            ),
        )
    }

    suspend fun setSuEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setSuEnabled(enabled)
    }

    suspend fun setKernelUmountEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setKernelUmountEnabled(enabled)
    }

    suspend fun setShellSuAdbOnlyEnabled(enabled: Boolean): Boolean = saveFeature {
        ksuCliRepository.execKsud("feature set shell_su_adb_only ${if (enabled) 1 else 0}", true)
    }

    suspend fun setSuLogEnabled(enabled: Boolean): Boolean = saveFeature {
        Natives.setSuLogEnabled(enabled)
    }

    suspend fun setSelinuxHideEnabled(enabled: Boolean): Int = withContext(Dispatchers.IO) {
        Natives.setSelinuxHideEnabled(enabled).also {
            ksuCliRepository.execKsud("feature save", true)
        }
    }

    suspend fun setDefaultUmountModules(enabled: Boolean): Boolean = withContext(Dispatchers.IO) { Natives.setDefaultUmountModules(enabled) }

    fun isLateLoadMode(): Boolean = runCatching { Natives.isLateLoadMode }.getOrDefault(false)

    private suspend fun saveFeature(block: () -> Boolean): Boolean = withContext(Dispatchers.IO) {
        block().also { success ->
            if (success) ksuCliRepository.execKsud("feature save", true)
        }
    }
}

// 内核拒绝上报版本时用于维持“已安装”状态的最小值
private const val RAW_FALLBACK_VERSION = 1

// 每次进程启动只需向内核登记一次
private var managerSelfRegistered = false
