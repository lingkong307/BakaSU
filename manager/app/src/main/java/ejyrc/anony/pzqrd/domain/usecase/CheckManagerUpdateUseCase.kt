package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.update.ManagerUpdateRepository
import ejyrc.anony.pzqrd.domain.model.ManagerUpdateChannel
import ejyrc.anony.pzqrd.domain.model.ManagerUpdateInfo

class CheckManagerUpdateUseCase(
    private val repository: ManagerUpdateRepository,
) {
    suspend operator fun invoke(channel: ManagerUpdateChannel): ManagerUpdateInfo? = when (channel) {
        ManagerUpdateChannel.STABLE -> repository.checkStableUpdate()
        ManagerUpdateChannel.BETA -> repository.checkBetaUpdate()
    }
}
