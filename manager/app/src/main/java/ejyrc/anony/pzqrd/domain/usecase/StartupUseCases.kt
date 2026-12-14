package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.startup.StartupRepository

class ObserveStartupStateUseCase(
    private val repository: StartupRepository,
) {
    operator fun invoke() = repository.state
}
