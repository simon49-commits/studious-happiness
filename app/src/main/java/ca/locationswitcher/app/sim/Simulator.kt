package ca.locationswitcher.app.sim

import ca.locationswitcher.app.data.SimulationConfig
import ca.locationswitcher.app.data.Target
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface SimulationState {
    data object Stopped : SimulationState

    /** [updates] counts locations Android has actually accepted since Start. */
    data class Running(
        val target: Target,
        val config: SimulationConfig,
        val providers: List<String>,
        val updates: Long,
        val locationOn: Boolean,
    ) : SimulationState

    data class Failed(val reason: String, val needsSetup: Boolean) : SimulationState
}

/** What the service is doing, readable from anywhere in this process. Written only by [SimulationService]. */
object Simulator {
    private val _state = MutableStateFlow<SimulationState>(SimulationState.Stopped)
    val state: StateFlow<SimulationState> = _state.asStateFlow()

    internal fun set(state: SimulationState) { _state.value = state }

    fun dismissFailure() { if (_state.value is SimulationState.Failed) _state.value = SimulationState.Stopped }
}
