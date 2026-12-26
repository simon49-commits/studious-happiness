package ca.locationswitcher.app.geo

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the phone's real location once, when the user asks for it. The result only fills in a form or a pin;
 * nothing is recorded or sent, and there is no background access.
 */
class CurrentLocation(private val context: Context) {
    data class Fix(val point: LatLon, val accuracyMeters: Float)

    private val manager = context.getSystemService(LocationManager::class.java)

    /** Null when no real fix arrived in time. Needs precise or approximate location permission. */
    suspend fun read(): Fix? {
        for (provider in listOf(LocationManager.FUSED_PROVIDER, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            if (!manager.hasProvider(provider) || !manager.isProviderEnabled(provider)) continue
            // A simulated point can linger in a cache just after a simulation ends. It is never passed off as real.
            val fix = withTimeoutOrNull(20_000) { request(provider) }?.takeIf { !it.isMock } ?: continue
            return Fix(LatLon.wrapped(fix.latitude, fix.longitude), fix.accuracy)
        }
        return null
    }

    @SuppressLint("MissingPermission") // The screens ask for permission before calling this.
    private suspend fun request(provider: String): Location? = suspendCancellableCoroutine { waiting ->
        val cancel = CancellationSignal()
        waiting.invokeOnCancellation { cancel.cancel() }
        val request = LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(20_000).build()
        manager.getCurrentLocation(provider, request, cancel, context.mainExecutor) { if (waiting.isActive) waiting.resume(it) }
    }
}
