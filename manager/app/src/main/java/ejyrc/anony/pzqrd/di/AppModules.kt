package ejyrc.anony.pzqrd.di

import coil.ImageLoader
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import me.zhanghai.android.appiconloader.coil.AppIconFetcher
import me.zhanghai.android.appiconloader.coil.AppIconKeyer
import okhttp3.Cache
import okhttp3.OkHttpClient
import ejyrc.anony.pzqrd.BuildConfig
import ejyrc.anony.pzqrd.data.AppSettingsRepository
import ejyrc.anony.pzqrd.data.application.ApplicationControlRepository
import ejyrc.anony.pzqrd.data.application.DynamicManagerRepository
import ejyrc.anony.pzqrd.data.count.CountRepository
import ejyrc.anony.pzqrd.data.download.DownloadRepository
import ejyrc.anony.pzqrd.data.file.ModuleFileRepository
import ejyrc.anony.pzqrd.data.flash.FlashRepository
import ejyrc.anony.pzqrd.data.kernel.KernelRepository
import ejyrc.anony.pzqrd.data.kernel.UmountRepository
import ejyrc.anony.pzqrd.data.logging.BugreportRepository
import ejyrc.anony.pzqrd.data.logging.SulogRepository
import ejyrc.anony.pzqrd.data.module.ModuleActionRepository
import ejyrc.anony.pzqrd.data.module.ModuleCatalogRepository
import ejyrc.anony.pzqrd.data.module.ModuleIconRepository
import ejyrc.anony.pzqrd.data.module.ModulePreferencesRepository
import ejyrc.anony.pzqrd.data.module.ModuleReleaseRepository
import ejyrc.anony.pzqrd.data.module.ModuleRepository
import ejyrc.anony.pzqrd.data.module.RepositorySourceStore
import ejyrc.anony.pzqrd.data.module.registry.KernelSuRegistryRepository
import ejyrc.anony.pzqrd.data.network.NetworkRequestRepository
import ejyrc.anony.pzqrd.data.network.NetworkStatusRepository
import ejyrc.anony.pzqrd.data.network.WebResourceRepository
import ejyrc.anony.pzqrd.data.packageinfo.AppIconDataSource
import ejyrc.anony.pzqrd.data.packageinfo.InstalledPackageCache
import ejyrc.anony.pzqrd.data.packageinfo.InstalledPackageRepository
import ejyrc.anony.pzqrd.data.packageinfo.RootServiceRepository
import ejyrc.anony.pzqrd.data.packageinfo.SuperUserRepository
import ejyrc.anony.pzqrd.data.profile.ProfileRepository
import ejyrc.anony.pzqrd.data.profile.ProfileTemplateRepository
import ejyrc.anony.pzqrd.data.script.ScriptRepository
import ejyrc.anony.pzqrd.data.settings.LocaleHelper
import ejyrc.anony.pzqrd.data.settings.LocaleRepository
import ejyrc.anony.pzqrd.data.settings.SettingsPlatformRepository
import ejyrc.anony.pzqrd.data.shell.KsuCliRepository
import ejyrc.anony.pzqrd.data.shell.ShortcutRepository
import ejyrc.anony.pzqrd.data.startup.ApplicationInitializationRepository
import ejyrc.anony.pzqrd.data.startup.StartupRepository
import ejyrc.anony.pzqrd.data.susfs.SuSFSConfigHelper
import ejyrc.anony.pzqrd.data.susfs.SuSFSRepository
import ejyrc.anony.pzqrd.data.system.HomeRuntimeRepository
import ejyrc.anony.pzqrd.data.system.HomeStateRepository
import ejyrc.anony.pzqrd.data.text.HanziToPinyin
import ejyrc.anony.pzqrd.data.theme.MonetCompatColorSource
import ejyrc.anony.pzqrd.data.theme.ThemeRepository
import ejyrc.anony.pzqrd.data.update.ManagerUpdateRepository
import ejyrc.anony.pzqrd.data.webui.WebUiRepository
import ejyrc.anony.pzqrd.domain.text.TextTransliterator
import ejyrc.anony.pzqrd.domain.usecase.AddModuleRepositoryUseCase
import ejyrc.anony.pzqrd.domain.usecase.AddUmountPathUseCase
import ejyrc.anony.pzqrd.domain.usecase.ApplyLanguageUseCase
import ejyrc.anony.pzqrd.domain.usecase.BackupAllowlistUseCase
import ejyrc.anony.pzqrd.domain.usecase.CalculateInstalledModuleSizeUseCase
import ejyrc.anony.pzqrd.domain.usecase.CheckFlashModuleMountUseCase
import ejyrc.anony.pzqrd.domain.usecase.CheckManagerUpdateUseCase
import ejyrc.anony.pzqrd.domain.usecase.CleanSulogUseCase
import ejyrc.anony.pzqrd.domain.usecase.ClearDynamicManagerUseCase
import ejyrc.anony.pzqrd.domain.usecase.ConfigureSuLogUseCase
import ejyrc.anony.pzqrd.domain.usecase.ControlAppUseCase
import ejyrc.anony.pzqrd.domain.usecase.DeleteProfileTemplateUseCase
import ejyrc.anony.pzqrd.domain.usecase.EnableSulogUseCase
import ejyrc.anony.pzqrd.domain.usecase.EnqueueDownloadUseCase
import ejyrc.anony.pzqrd.domain.usecase.EnqueueManagerUpdateUseCase
import ejyrc.anony.pzqrd.domain.usecase.EnsureManagerInstalledUseCase
import ejyrc.anony.pzqrd.domain.usecase.ExecuteFlashOperationUseCase
import ejyrc.anony.pzqrd.domain.usecase.ExecuteModuleActionUseCase
import ejyrc.anony.pzqrd.domain.usecase.SendModuleActionInputUseCase
import ejyrc.anony.pzqrd.domain.usecase.StopModuleActionUseCase
import ejyrc.anony.pzqrd.domain.usecase.ExportProfileTemplatesUseCase
import ejyrc.anony.pzqrd.domain.usecase.ExtractModuleIdUseCase
import ejyrc.anony.pzqrd.domain.usecase.ExtractModuleNameUseCase
import ejyrc.anony.pzqrd.domain.usecase.FetchRemoteTextUseCase
import ejyrc.anony.pzqrd.domain.usecase.GenerateBugreportUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetAppProfileUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetAppSepolicyUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetBooleanPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetCatalogModuleUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetDefaultUmountModulesUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetHomeBasicInfoUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetInstallEnvironmentUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetKernelFeatureSettingsUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetKernelStatusUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetLastScriptRunUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetManagerRuntimeInfoUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetModuleReadmeUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetModuleReleaseDetailsUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetModuleUpdateChangelogUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetPlatformFeatureStatusUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetProfileTemplateUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetStringPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetStringSetPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetSuSFSStatusUseCase
import ejyrc.anony.pzqrd.domain.usecase.GetSuperUserAppGroupUseCase
import ejyrc.anony.pzqrd.domain.usecase.ImportAllowlistUseCase
import ejyrc.anony.pzqrd.domain.usecase.ImportProfileTemplatesUseCase
import ejyrc.anony.pzqrd.domain.usecase.InitializeApplicationUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsCatalogModuleCurrentUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsLateLoadModeUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsModuleUriAccessibleUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsNetworkAvailableUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsSoftRebootPreferredUseCase
import ejyrc.anony.pzqrd.domain.usecase.IsSystemLanguageSettingsUseCase
import ejyrc.anony.pzqrd.domain.usecase.LaunchSystemLanguageSettingsUseCase
import ejyrc.anony.pzqrd.domain.usecase.LoadModuleIconUseCase
import ejyrc.anony.pzqrd.domain.usecase.LoadSettingsPlatformUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveAssetDownloadUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveCatalogModulesUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveDownloadUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveDynamicManagerStateUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveInstalledModulesUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveKernelFlashUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveModuleCatalogRefreshingUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveProfileTemplateOfflineUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveProfileTemplateRefreshingUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveProfileTemplatesUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveRepositorySourcesUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveStartupStateUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveSulogStateUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveSuperUserStateUseCase
import ejyrc.anony.pzqrd.domain.usecase.ObserveUmountStateUseCase
import ejyrc.anony.pzqrd.domain.usecase.PeekOneshotScriptUseCase
import ejyrc.anony.pzqrd.domain.usecase.PrepareScriptUseCase
import ejyrc.anony.pzqrd.domain.usecase.RebootUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshDynamicManagerUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshInstalledModulesUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshModuleCatalogUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshProfileTemplatesUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshSulogUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshSuperUsersUseCase
import ejyrc.anony.pzqrd.domain.usecase.RefreshUmountPathsUseCase
import ejyrc.anony.pzqrd.domain.usecase.ReleaseScriptUseCase
import ejyrc.anony.pzqrd.domain.usecase.RemoveModuleRepositoryUseCase
import ejyrc.anony.pzqrd.domain.usecase.RemovePreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.RemoveUmountPathUseCase
import ejyrc.anony.pzqrd.domain.usecase.RenameModuleRepositoryUseCase
import ejyrc.anony.pzqrd.domain.usecase.ResolveModuleUpdateUseCase
import ejyrc.anony.pzqrd.domain.usecase.RunScriptUseCase
import ejyrc.anony.pzqrd.domain.usecase.SaveModuleActionLogUseCase
import ejyrc.anony.pzqrd.domain.usecase.SaveProfileTemplateUseCase
import ejyrc.anony.pzqrd.domain.usecase.SelectDynamicManagerUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetAppProfileUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetAppSepolicyUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetBooleanPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetDefaultUmountModulesUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetKernelUmountEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetManualDynamicManagerUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetModuleEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetModuleRemovedUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetSelinuxHideEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetShellSuAdbOnlyEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetStringPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetStringSetPreferenceUseCase
import ejyrc.anony.pzqrd.domain.usecase.SetSuEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.StartKernelFlashUseCase
import ejyrc.anony.pzqrd.domain.usecase.SuSFSConfigUseCase
import ejyrc.anony.pzqrd.domain.usecase.TakeModuleUriPermissionUseCase
import ejyrc.anony.pzqrd.domain.usecase.TransliterateTextUseCase
import ejyrc.anony.pzqrd.domain.usecase.UpdateAppearanceUseCase
import ejyrc.anony.pzqrd.domain.usecase.UpdateCachedModuleEnabledUseCase
import ejyrc.anony.pzqrd.domain.usecase.UpdatePlatformSettingUseCase
import ejyrc.anony.pzqrd.domain.usecase.ValidateSepolicyUseCase
import ejyrc.anony.pzqrd.ui.activity.util.ThemeUtils
import ejyrc.anony.pzqrd.ui.component.ZipFileDetector
import ejyrc.anony.pzqrd.ui.theme.BackgroundManager
import ejyrc.anony.pzqrd.ui.theme.CardConfig
import ejyrc.anony.pzqrd.ui.theme.ThemeConfig
import ejyrc.anony.pzqrd.ui.util.Shortcut
import ejyrc.anony.pzqrd.ui.viewmodel.AppProfileViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.DynamicManagerViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.ExecuteModuleActionViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.FlashViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.HomeViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.InstallViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.KernelFlashViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.MainIntentViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.ModuleDetailViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.ModuleRepoViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.ModuleViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.RepositorySourcesViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.ScriptRunViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.SettingsViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.SuSFSViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.SulogViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.SuperUserViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.TemplateEditorViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.TemplateViewModel
import ejyrc.anony.pzqrd.ui.viewmodel.UmountManagerScreenViewModel
import ejyrc.anony.pzqrd.ui.webui.MonetColorsProvider
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

val applicationScopeQualifier = named("applicationScope")

val coreModule = module {
    single<CoroutineScope>(applicationScopeQualifier) {
        CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
    single {
        OkHttpClient.Builder()
            .cache(Cache(File(androidApplication().cacheDir, "okhttp"), 10L * 1024L * 1024L))
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", "Android/${BuildConfig.VERSION_CODE}")
                        .header("Accept-Language", Locale.getDefault().toLanguageTag())
                        .build(),
                )
            }
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build()
    }
    single {
        val application = androidApplication()
        val iconSize = application.resources.getDimensionPixelSize(android.R.dimen.app_icon_size)
        ImageLoader.Builder(application)
            .components {
                add(AppIconKeyer())
                add(AppIconFetcher.Factory(iconSize, false, application))
            }
            .build()
    }
}

val repositoryModule = module {
    single { KsuCliRepository(androidApplication()) }
    singleOf(::CountRepository)
    singleOf(::InstalledPackageCache)
    singleOf(::AppIconDataSource)
    singleOf(::RootServiceRepository)
    singleOf(::InstalledPackageRepository)
    single {
        SuperUserRepository(
            application = get(),
            cache = get(),
            installedPackageRepository = get(),
            profileRepository = get(),
            applicationScope = get(applicationScopeQualifier),
        )
    }
    single {
        AppSettingsRepository(
            context = androidApplication(),
            applicationScope = get(applicationScopeQualifier),
        )
    }
    singleOf(::StartupRepository)
    single {
        ApplicationInitializationRepository(
            application = get(),
            imageLoader = get(),
            applicationScope = get(applicationScopeQualifier),
            flashRepository = get(),
            ksuCliRepository = get(),
        )
    }
    singleOf(::ManagerUpdateRepository)
    singleOf(::ApplicationControlRepository)
    singleOf(::DownloadRepository)
    single { FlashRepository(get(), get(applicationScopeQualifier), get(), get()) }
    singleOf(::KernelRepository)
    singleOf(::HomeRuntimeRepository)
    singleOf(::HomeStateRepository)
    singleOf(::NetworkStatusRepository)
    singleOf(::NetworkRequestRepository)
    singleOf(::DynamicManagerRepository)
    singleOf(::SulogRepository)
    singleOf(::BugreportRepository)
    singleOf(::UmountRepository)
    singleOf(::ModuleCatalogRepository)
    single { ModuleReleaseRepository(get(), get(applicationScopeQualifier)) }
    singleOf(::ModuleIconRepository)
    single { KernelSuRegistryRepository(get(), get(), get(), get()) }
    singleOf(::RepositorySourceStore)
    singleOf(::ModuleRepository)
    singleOf(::ModulePreferencesRepository)
    singleOf(::ModuleActionRepository)
    single { ScriptRepository(androidApplication(), get(), get(applicationScopeQualifier)) }
    singleOf(::WebResourceRepository)
    singleOf(::WebUiRepository)
    singleOf(::ModuleFileRepository)
    singleOf(::ProfileRepository)
    singleOf(::ProfileTemplateRepository)
    singleOf(::SuSFSConfigHelper)
    singleOf(::SuSFSRepository)
    singleOf(::MonetCompatColorSource)
    singleOf(::ThemeRepository)
    single {
        val themeRepository = get<ThemeRepository>()
        ThemeConfig(themeRepository::defaultSeedColor)
    }
    singleOf(::CardConfig)
    singleOf(::BackgroundManager)
    singleOf(::ThemeUtils)
    singleOf(::LocaleHelper)
    singleOf(::LocaleRepository)
    singleOf(::SettingsPlatformRepository)
    singleOf(::ShortcutRepository)
    singleOf(::Shortcut)
    singleOf(::MonetColorsProvider)
    singleOf(::ZipFileDetector)
    single { HanziToPinyin.create() } bind TextTransliterator::class
}

val useCaseModule = module {
    factoryOf(::InitializeApplicationUseCase)
    factoryOf(::GetHomeBasicInfoUseCase)
    factoryOf(::IsNetworkAvailableUseCase)
    factoryOf(::LoadSettingsPlatformUseCase)
    factoryOf(::UpdateAppearanceUseCase)
    factoryOf(::UpdatePlatformSettingUseCase)
    factoryOf(::GetPlatformFeatureStatusUseCase)
    factoryOf(::IsSoftRebootPreferredUseCase)
    factoryOf(::CheckManagerUpdateUseCase)
    factoryOf(::EnsureManagerInstalledUseCase)
    factoryOf(::RebootUseCase)
    factoryOf(::EnqueueDownloadUseCase)
    factoryOf(::EnqueueManagerUpdateUseCase)
    factoryOf(::ObserveDownloadUseCase)
    factoryOf(::ObserveAssetDownloadUseCase)
    factoryOf(::GetKernelStatusUseCase)
    factoryOf(::GetInstallEnvironmentUseCase)
    factoryOf(::ExecuteFlashOperationUseCase)
    factoryOf(::CheckFlashModuleMountUseCase)
    factoryOf(::GetManagerRuntimeInfoUseCase)
    factoryOf(::GetKernelFeatureSettingsUseCase)
    factoryOf(::SetSuEnabledUseCase)
    factoryOf(::SetKernelUmountEnabledUseCase)
    factoryOf(::SetShellSuAdbOnlyEnabledUseCase)
    factoryOf(::ConfigureSuLogUseCase)
    factoryOf(::SetSelinuxHideEnabledUseCase)
    factoryOf(::SetDefaultUmountModulesUseCase)
    factoryOf(::IsLateLoadModeUseCase)
    factoryOf(::GetAppProfileUseCase)
    factoryOf(::SetAppProfileUseCase)
    factoryOf(::GetAppSepolicyUseCase)
    factoryOf(::SetAppSepolicyUseCase)
    factoryOf(::ControlAppUseCase)
    factoryOf(::ValidateSepolicyUseCase)
    factoryOf(::GetDefaultUmountModulesUseCase)
    factoryOf(::GetSuSFSStatusUseCase)
    factoryOf(::SuSFSConfigUseCase)
    factoryOf(::ApplyLanguageUseCase)
    factoryOf(::IsSystemLanguageSettingsUseCase)
    factoryOf(::LaunchSystemLanguageSettingsUseCase)
    factoryOf(::GenerateBugreportUseCase)
    factoryOf(::ObserveStartupStateUseCase)
    factoryOf(::GetSuperUserAppGroupUseCase)
    factoryOf(::ObserveCatalogModulesUseCase)
    factoryOf(::ObserveModuleCatalogRefreshingUseCase)
    factoryOf(::RefreshModuleCatalogUseCase)
    factoryOf(::GetCatalogModuleUseCase)
    factoryOf(::IsCatalogModuleCurrentUseCase)
    factoryOf(::GetModuleReadmeUseCase)
    factoryOf(::GetModuleReleaseDetailsUseCase)
    factoryOf(::LoadModuleIconUseCase)
    factoryOf(::ResolveModuleUpdateUseCase)
    factoryOf(::GetModuleUpdateChangelogUseCase)
    factoryOf(::ObserveRepositorySourcesUseCase)
    factoryOf(::AddModuleRepositoryUseCase)
    factoryOf(::RenameModuleRepositoryUseCase)
    factoryOf(::RemoveModuleRepositoryUseCase)
    factoryOf(::ObserveProfileTemplatesUseCase)
    factoryOf(::ObserveProfileTemplateRefreshingUseCase)
    factoryOf(::ObserveProfileTemplateOfflineUseCase)
    factoryOf(::RefreshProfileTemplatesUseCase)
    factoryOf(::GetProfileTemplateUseCase)
    factoryOf(::SaveProfileTemplateUseCase)
    factoryOf(::DeleteProfileTemplateUseCase)
    factoryOf(::ImportProfileTemplatesUseCase)
    factoryOf(::ExportProfileTemplatesUseCase)
    factoryOf(::GetBooleanPreferenceUseCase)
    factoryOf(::SetBooleanPreferenceUseCase)
    factoryOf(::GetStringPreferenceUseCase)
    factoryOf(::SetStringPreferenceUseCase)
    factoryOf(::GetStringSetPreferenceUseCase)
    factoryOf(::SetStringSetPreferenceUseCase)
    factoryOf(::ObserveDynamicManagerStateUseCase)
    factoryOf(::RefreshDynamicManagerUseCase)
    factoryOf(::SelectDynamicManagerUseCase)
    factoryOf(::SetManualDynamicManagerUseCase)
    factoryOf(::ClearDynamicManagerUseCase)
    factoryOf(::ObserveSulogStateUseCase)
    factoryOf(::RefreshSulogUseCase)
    factoryOf(::EnableSulogUseCase)
    factoryOf(::CleanSulogUseCase)
    factoryOf(::ObserveUmountStateUseCase)
    factoryOf(::RefreshUmountPathsUseCase)
    factoryOf(::AddUmountPathUseCase)
    factoryOf(::RemoveUmountPathUseCase)
    factoryOf(::ObserveKernelFlashUseCase)
    factoryOf(::StartKernelFlashUseCase)
    factoryOf(::RemovePreferenceUseCase)
    factoryOf(::ObserveSuperUserStateUseCase)
    factoryOf(::RefreshSuperUsersUseCase)
    factoryOf(::BackupAllowlistUseCase)
    factoryOf(::ImportAllowlistUseCase)
    factoryOf(::FetchRemoteTextUseCase)
    factoryOf(::IsModuleUriAccessibleUseCase)
    factoryOf(::TakeModuleUriPermissionUseCase)
    factoryOf(::ExtractModuleNameUseCase)
    factoryOf(::ExtractModuleIdUseCase)
    factoryOf(::ObserveInstalledModulesUseCase)
    factoryOf(::RefreshInstalledModulesUseCase)
    factoryOf(::CalculateInstalledModuleSizeUseCase)
    factoryOf(::UpdateCachedModuleEnabledUseCase)
    factoryOf(::ExecuteModuleActionUseCase)
    factoryOf(::SendModuleActionInputUseCase)
    factoryOf(::StopModuleActionUseCase)
    factoryOf(::PeekOneshotScriptUseCase)
    factoryOf(::PrepareScriptUseCase)
    factoryOf(::ReleaseScriptUseCase)
    factoryOf(::RunScriptUseCase)
    factoryOf(::GetLastScriptRunUseCase)
    factoryOf(::SaveModuleActionLogUseCase)
    factoryOf(::SetModuleEnabledUseCase)
    factoryOf(::SetModuleRemovedUseCase)
    factoryOf(::TransliterateTextUseCase)
}

val viewModelModule = module {
    viewModel { parameters -> ScriptRunViewModel(parameters[0], get(), get(), get(), get(), get()) }
    viewModel { parameters ->
        AppProfileViewModel(
            uid = parameters[0],
            packageName = parameters[1],
            getAppGroup = get(),
            getProfile = get(),
            getDefaultUmountModules = get(),
            setProfile = get(),
            getSepolicy = get(),
            setSepolicy = get(),
            controlApp = get(),
            validateSepolicy = get(),
        )
    }
    viewModelOf(::HomeViewModel)
    viewModelOf(::InstallViewModel)
    viewModelOf(::MainIntentViewModel)
    viewModelOf(::KernelFlashViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::ModuleViewModel)
    viewModelOf(::SuperUserViewModel)
    viewModelOf(::SuSFSViewModel)
    viewModel { parameters -> ModuleRepoViewModel(get(), get(), get(), get(), get(), get(), get(), get(), get(), get(), parameters.getOrNull<String>()) }
    viewModel { parameters -> ModuleDetailViewModel(parameters[0], parameters[1], get(), get(), get(), get(), get(), get(), get()) }
    viewModelOf(::RepositorySourcesViewModel)
    viewModelOf(::TemplateViewModel)
    viewModel { parameters ->
        TemplateEditorViewModel(
            templateId = parameters[0],
            readOnly = parameters[1],
            isCreation = parameters[2],
            getTemplate = get(),
            saveTemplate = get(),
            deleteTemplate = get(),
        )
    }
    viewModelOf(::SulogViewModel)
    viewModelOf(::DynamicManagerViewModel)
    viewModelOf(::FlashViewModel)
    viewModelOf(::UmountManagerScreenViewModel)
    viewModel { parameters ->
        ExecuteModuleActionViewModel(
            moduleId = parameters[0],
            executeModuleAction = get(),
            sendModuleActionInput = get(),
            stopModuleAction = get(),
            saveModuleActionLog = get(),
        )
    }
}

val appModules = listOf(coreModule, repositoryModule, useCaseModule, viewModelModule)
