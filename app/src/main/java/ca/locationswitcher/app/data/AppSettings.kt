package ca.locationswitcher.app.data

import android.content.Context
import androidx.core.content.edit
import ca.locationswitcher.app.geo.Geocoder
import ca.locationswitcher.app.geo.LatLon
import ca.locationswitcher.app.sim.Mode
import ca.locationswitcher.app.sim.Problem
import ca.locationswitcher.app.sim.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The spot being simulated, or ready to be. [profileId] is null for a one-off point. */
data class Target(val profileId: Long?, val name: String, val point: LatLon, val address: String? = null)

/** How Android is told about the target. */
data class SimulationConfig(
    val accuracyMeters: Float = 5f,
    val intervalMs: Long = 1_000,
    /** Also feed Android's "network" and "fused" providers, so apps don't jump between real and simulated. */
    val allProviders: Boolean = true,
    /** Keep updates on time while the screen is off. Uses more battery. */
    val keepAwake: Boolean = true,
)

/** Small on-device preferences. Nothing here is backed up or sent anywhere. */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _target = MutableStateFlow(readTarget())
    val target: StateFlow<Target?> = _target.asStateFlow()

    private val _config = MutableStateFlow(
        SimulationConfig(
            accuracyMeters = prefs.getFloat("accuracy", 5f).coerceIn(1f, 100f),
            intervalMs = prefs.getLong("interval", 1_000).coerceIn(200, 60_000),
            allProviders = prefs.getBoolean("allProviders", true),
            keepAwake = prefs.getBoolean("keepAwake", true),
        )
    )
    val config: StateFlow<SimulationConfig> = _config.asStateFlow()

    /** null until the user has chosen; nothing goes online before that. */
    private val _online = MutableStateFlow(if (prefs.contains("online")) prefs.getBoolean("online", false) else null)
    val online: StateFlow<Boolean?> = _online.asStateFlow()

    private val _searchServer = MutableStateFlow(prefs.getString("searchServer", null) ?: Geocoder.DEFAULT_SERVER)
    val searchServer: StateFlow<String> = _searchServer.asStateFlow()

    private val _session = MutableStateFlow(readSession())
    val session: StateFlow<Session> = _session.asStateFlow()

    fun startSession(bootCount: Int) {
        val old = _session.value
        val same = old.active && old.bootCount == bootCount
        writeSession(Session(Mode.RUNNING, bootCount, if (same) old.startedAt else System.currentTimeMillis()))
    }

    /** Pause or resume. Ignored when nothing is active, so it can't start a session. */
    fun setMode(mode: Mode) { if (_session.value.active) writeSession(_session.value.copy(mode = mode)) }

    fun endSession(problem: Problem? = null) = writeSession(Session(problem = problem))

    private fun writeSession(s: Session) {
        // commit, not apply: a Stop must be on disk before anything else can happen to the process.
        val wasActive = _session.value.active
        prefs.edit(commit = true) {
            if (wasActive) putLong("lastSimulatedAt", System.currentTimeMillis())
            putString("mode", s.mode.name)
            putInt("bootCount", s.bootCount)
            putLong("startedAt", s.startedAt)
            putString("problem", s.problem?.text)
            putBoolean("problemNeedsSetup", s.problem?.needsSetup == true)
        }
        _session.value = s
    }

    /** True while a simulation is active and for 15 minutes after, when Android may still hold on to simulated points. */
    fun simulatedRecently(): Boolean =
        _session.value.active || System.currentTimeMillis() - prefs.getLong("lastSimulatedAt", 0) in 0..15 * 60_000L

    private fun readSession() = Session(
        Mode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: Mode.STOPPED,
        prefs.getInt("bootCount", -1),
        prefs.getLong("startedAt", 0),
        prefs.getString("problem", null)?.let { Problem(it, prefs.getBoolean("problemNeedsSetup", false)) },
    )

    fun setTarget(target: Target?) {
        prefs.edit {
            if (target == null) {
                TARGET_KEYS.forEach { remove(it) }
            } else {
                putLong("targetId", target.profileId ?: -1)
                putString("targetName", target.name)
                // Doubles are stored as raw bits so no precision is lost.
                putLong("targetLat", target.point.latitude.toRawBits())
                putLong("targetLon", target.point.longitude.toRawBits())
                putString("targetAddress", target.address)
            }
        }
        _target.value = target
    }

    fun setConfig(config: SimulationConfig) {
        prefs.edit {
            putFloat("accuracy", config.accuracyMeters)
            putLong("interval", config.intervalMs)
            putBoolean("allProviders", config.allProviders)
            putBoolean("keepAwake", config.keepAwake)
        }
        _config.value = config
    }

    fun setOnline(value: Boolean) {
        prefs.edit { putBoolean("online", value) }
        _online.value = value
    }

    fun setSearchServer(value: String) {
        prefs.edit { putString("searchServer", value) }
        _searchServer.value = value
    }

    private fun readTarget(): Target? {
        if (!prefs.contains("targetLat")) return null
        val point = LatLon.orNull(
            Double.fromBits(prefs.getLong("targetLat", 0)),
            Double.fromBits(prefs.getLong("targetLon", 0)),
        ) ?: return null
        return Target(
            prefs.getLong("targetId", -1).takeIf { it > 0 },
            prefs.getString("targetName", null) ?: "Custom location",
            point,
            prefs.getString("targetAddress", null),
        )
    }

    private companion object {
        val TARGET_KEYS = listOf("targetId", "targetName", "targetLat", "targetLon", "targetAddress")
    }
}
