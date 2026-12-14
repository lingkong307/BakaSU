package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.AppSettingsRepository
import ejyrc.anony.pzqrd.data.startup.ApplicationInitializationRepository
import ejyrc.anony.pzqrd.data.startup.StartupRepository

class InitializeApplicationUseCase(
    private val settingsRepository: AppSettingsRepository,
    private val startupRepository: StartupRepository,
    private val initializationRepository: ApplicationInitializationRepository,
) {
    suspend operator fun invoke() {
        runCatching {
            settingsRepository.preload()
            initializationRepository.initialize()
        }.onSuccess {
            startupRepository.markReady()
        }.onFailure { error ->
            startupRepository.markFailed(error)
        }
    }
}
