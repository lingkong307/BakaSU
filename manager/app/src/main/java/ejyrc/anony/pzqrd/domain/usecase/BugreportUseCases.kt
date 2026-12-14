package ejyrc.anony.pzqrd.domain.usecase

import java.io.File
import ejyrc.anony.pzqrd.data.logging.BugreportRepository

class GenerateBugreportUseCase(
    private val repository: BugreportRepository,
) {
    operator fun invoke(): File = repository.create()
}
