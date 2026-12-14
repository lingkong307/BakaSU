package ejyrc.anony.pzqrd.domain.usecase

import ejyrc.anony.pzqrd.data.module.ModuleActionRepository

class ExecuteModuleActionUseCase(
    private val repository: ModuleActionRepository,
) {
    operator fun invoke(moduleId: String) = repository.execute(moduleId)
}

class SendModuleActionInputUseCase(
    private val repository: ModuleActionRepository,
) {
    operator fun invoke(text: String): Boolean = repository.sendInput(text)
}

class StopModuleActionUseCase(
    private val repository: ModuleActionRepository,
) {
    operator fun invoke() = repository.stop()
}

class SaveModuleActionLogUseCase(
    private val repository: ModuleActionRepository,
) {
    suspend operator fun invoke(content: String) = repository.saveLog(content)
}
