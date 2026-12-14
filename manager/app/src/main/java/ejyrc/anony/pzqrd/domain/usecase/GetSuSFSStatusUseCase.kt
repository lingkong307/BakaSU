package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.susfs.SuSFSRepository

class GetSuSFSStatusUseCase(private val repository: SuSFSRepository) {
    suspend operator fun invoke() = repository.getStatus()
}
