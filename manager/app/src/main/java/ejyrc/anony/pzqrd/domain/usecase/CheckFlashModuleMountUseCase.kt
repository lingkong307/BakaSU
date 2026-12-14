package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.flash.FlashRepository

class CheckFlashModuleMountUseCase(private val repository: FlashRepository) {
    suspend operator fun invoke(uri: String) = repository.moduleNeedsMount(uri)
}
