package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.flash.FlashRepository
import ejyrc.anony.pzqrd.domain.model.FlashOperation

class ExecuteFlashOperationUseCase(private val repository: FlashRepository) {
    operator fun invoke(operation: FlashOperation) = repository.execute(operation)
}
