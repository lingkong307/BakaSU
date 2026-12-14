package ejyrc.anony.pzqrd.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ejyrc.anony.pzqrd.domain.model.ModuleActionUpdate
import ejyrc.anony.pzqrd.domain.usecase.ExecuteModuleActionUseCase
import ejyrc.anony.pzqrd.domain.usecase.SendModuleActionInputUseCase
import ejyrc.anony.pzqrd.domain.usecase.SaveModuleActionLogUseCase
import ejyrc.anony.pzqrd.domain.usecase.StopModuleActionUseCase

data class ExecuteModuleActionUiState(
    val output: String = "",
    val running: Boolean = true,
)

sealed interface ExecuteModuleActionUiAction {
    data object SaveLog : ExecuteModuleActionUiAction

    /** 终止正在运行的脚本。 */
    data object Stop : ExecuteModuleActionUiAction

    /** 把输入框里的一行内容写进正在运行的脚本。 */
    data class SendInput(val text: String) : ExecuteModuleActionUiAction
}

sealed interface ExecuteModuleActionUiEvent {
    data class Completed(val successful: Boolean) : ExecuteModuleActionUiEvent
    data class LogSaved(val path: String) : ExecuteModuleActionUiEvent
    data class Error(val message: String) : ExecuteModuleActionUiEvent
}

class ExecuteModuleActionViewModel(
    private val moduleId: String,
    private val executeModuleAction: ExecuteModuleActionUseCase,
    private val sendModuleActionInput: SendModuleActionInputUseCase,
    private val stopModuleAction: StopModuleActionUseCase,
    private val saveModuleActionLog: SaveModuleActionLogUseCase,
) : ViewModel() {
    private val mutableState = MutableStateFlow(ExecuteModuleActionUiState())
    private val mutableEvents =
        MutableSharedFlow<ExecuteModuleActionUiEvent>(extraBufferCapacity = 1)
    private val log = StringBuilder()
    private var actionJob: Job? = null

    val state: StateFlow<ExecuteModuleActionUiState> = mutableState.asStateFlow()
    val events: SharedFlow<ExecuteModuleActionUiEvent> = mutableEvents.asSharedFlow()

    init {
        execute()
    }

    fun dispatch(action: ExecuteModuleActionUiAction) {
        when (action) {
            ExecuteModuleActionUiAction.SaveLog -> saveLog()
            ExecuteModuleActionUiAction.Stop -> {
                stopModuleAction()
                mutableState.update { it.copy(running = false) }
            }
            is ExecuteModuleActionUiAction.SendInput -> {
                sendModuleActionInput(action.text)
            }
        }
    }

    private fun execute() {
        if (actionJob?.isActive == true) return
        actionJob = viewModelScope.launch {
            executeModuleAction(moduleId).collect { update ->
                when (update) {
                    is ModuleActionUpdate.Output -> appendOutput(update.text, update.isError)

                    is ModuleActionUpdate.Completed -> {
                        mutableState.update { it.copy(running = false) }
                        mutableEvents.emit(ExecuteModuleActionUiEvent.Completed(update.successful))
                    }
                }
            }
        }
    }

    private fun appendOutput(text: String, isError: Boolean) {
        if (text.isEmpty()) return
        log.append(text)
        mutableState.update { current ->
            val output =
                if (text.startsWith(CLEAR_SCREEN)) {
                    text.removePrefix(CLEAR_SCREEN)
                } else {
                    current.output + text
                }
            current.copy(output = output)
        }
    }

    private fun saveLog() {
        if (mutableState.value.running) return
        viewModelScope.launch {
            saveModuleActionLog(log.toString())
                .onSuccess { mutableEvents.tryEmit(ExecuteModuleActionUiEvent.LogSaved(it)) }
                .onFailure { mutableEvents.tryEmit(ExecuteModuleActionUiEvent.Error(it.message.orEmpty())) }
        }
    }

    private companion object {
        const val CLEAR_SCREEN = "\u001B[H\u001B[J"
    }
}
