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
        /** Longest time Android kept this service from sending an update. 0 when updates have been on time. */
        val heldBackMs: Long = 0,
    ) : SimulationState

    /** The service is alive and ready, but every provider is back on the real hardware. */
    data class Paused(val target: Target) : SimulationState

    /** Something other than the user ended the simulation, and it can be resumed. */
    data class Interrupted(val reason: String) : SimulationState

    data class Failed(val reason: String, val needsSetup: Boolean) : SimulationState

    val alive get() = this is Running || this is Paused
}

/** What the service is doing right now, readable from anywhere in this process. */
object Simulator {
    private val _state = MutableStateFlow<SimulationState>(SimulationState.Stopped)
    val state: StateFlow<SimulationState> = _state.asStateFlow()

    internal fun set(state: SimulationState) { _state.value = state }
}
