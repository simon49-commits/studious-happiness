package ca.locationswitcher.app.data

import android.content.Context
import androidx.core.content.edit
import ca.locationswitcher.app.geo.Geocoder
import ca.locationswitcher.app.geo.LatLon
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
        )
    )
    val config: StateFlow<SimulationConfig> = _config.asStateFlow()

    /** null until the user has chosen; nothing goes online before that. */
    private val _online = MutableStateFlow(if (prefs.contains("online")) prefs.getBoolean("online", false) else null)
    val online: StateFlow<Boolean?> = _online.asStateFlow()

    private val _searchServer = MutableStateFlow(prefs.getString("searchServer", null) ?: Geocoder.DEFAULT_SERVER)
    val searchServer: StateFlow<String> = _searchServer.asStateFlow()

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
