package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.flash.FlashRepository
import ejyrc.anony.pzqrd.domain.model.InstallEnvironment

class GetInstallEnvironmentUseCase(
    private val repository: FlashRepository,
) {
    fun cached(): InstallEnvironment? = repository.installEnvironment.value

    suspend operator fun invoke(forceRefresh: Boolean = false) = repository.getInstallEnvironment(forceRefresh)
}
