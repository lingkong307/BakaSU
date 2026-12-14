package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.application.ApplicationControlRepository

class RebootUseCase(
    private val repository: ApplicationControlRepository,
) {
    suspend operator fun invoke(reason: String = "") = repository.reboot(reason)
}
