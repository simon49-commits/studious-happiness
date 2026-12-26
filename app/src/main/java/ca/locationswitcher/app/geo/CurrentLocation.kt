package ca.locationswitcher.app.geo

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.SystemClock
import kotlin.math.max
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the phone's real location once, when the user asks for it. The result only fills in a form or a pin;
 * nothing is recorded or sent, and there is no background access.
 */
class CurrentLocation(private val context: Context, private val providers: List<String> = ALL) {
    data class Fix(val point: LatLon, val accuracyMeters: Float)

    private val manager = context.getSystemService(LocationManager::class.java)

    /** False when Google's Wi-Fi and cell positioning is off, which leaves only satellites: slow or impossible indoors. */
    fun networkPositioningOn(): Boolean =
        manager.hasProvider(LocationManager.NETWORK_PROVIDER) && manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

    /**
     * Listens to every provider at once and returns the best answer, or null when none arrived.
     *
     * [recentlySimulated]: for a while after a simulation, Android's "fused" provider can slide from the simulated
     * spot to the real one without marking the points in between as mock. Then it is trusted only once it holds still.
     */
    @SuppressLint("MissingPermission") // The screens ask for permission before calling this.
    suspend fun read(recentlySimulated: Boolean): Fix? {
        val usable = providers.filter { manager.hasProvider(it) && manager.isProviderEnabled(it) }
        val settling = Settling()
        var best: Location? = null
        var firstAt = 0L
        withTimeoutOrNull(WAIT_MS) {
            merge(tick(), *usable.map { updates(it) }.toTypedArray()).first { new ->
                val trusted = new != null && !new.isMock &&
                    (!recentlySimulated || new.provider != LocationManager.FUSED_PROVIDER || settling.isStill(new))
                if (trusted && (best == null || new!!.accuracy < best!!.accuracy)) {
                    best = new
                    if (firstAt == 0L) firstAt = SystemClock.elapsedRealtime()
                }
                // Good enough, or no better after a few more seconds.
                best?.let { it.accuracy <= GOOD_METERS || SystemClock.elapsedRealtime() - firstAt > IMPROVE_MS } ?: false
            }
        }
        val found = best ?: usable
            .filter { !recentlySimulated || it != LocationManager.FUSED_PROVIDER }
            .mapNotNull { manager.getLastKnownLocation(it) }
            .filter { !it.isMock && it.elapsedRealtimeAgeMillis < RECENT_MS }
            .minByOrNull { it.accuracy }
        return found?.let { Fix(LatLon.wrapped(it.latitude, it.longitude), it.accuracy) }
    }

    private fun tick(): Flow<Location?> = flow { while (true) { delay(1_000); emit(null) } }

    @SuppressLint("MissingPermission")
    private fun updates(provider: String): Flow<Location?> = callbackFlow {
        val listener = LocationListener { trySend(it) }
        val request = LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        manager.requestLocationUpdates(provider, request, context.mainExecutor, listener)
        awaitClose { manager.removeUpdates(listener) }
    }

    /** True once readings have stayed in one place for [STILL_MS]. Any jump starts the wait again. */
    private class Settling {
        private var anchor: Location? = null
        fun isStill(new: Location): Boolean {
            val a = anchor
            if (a == null || a.distanceTo(new) > max(30f, minOf(new.accuracy, 100f))) {
                anchor = new
                return false
            }
            return new.elapsedRealtimeMillis - a.elapsedRealtimeMillis >= STILL_MS
        }
    }

    companion object {
        private val ALL = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER)
        private const val WAIT_MS = 30_000L
        private const val IMPROVE_MS = 6_000L
        private const val STILL_MS = 8_000L
        private const val RECENT_MS = 10 * 60_000L
        private const val GOOD_METERS = 30f
    }
}
