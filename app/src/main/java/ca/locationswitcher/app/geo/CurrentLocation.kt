package ca.locationswitcher.app.geo

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import kotlin.coroutines.resume
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Reads the phone's real location once, when the user asks for it. The result only fills in a form or a pin;
 * nothing is recorded or sent, and there is no background access.
 */
class CurrentLocation(private val context: Context) {
    data class Fix(val point: LatLon, val accuracyMeters: Float)

    private val manager = context.getSystemService(LocationManager::class.java)

    /**
     * Null when no real fix arrived in time. Needs precise or approximate location permission.
     *
     * Asks GPS and the network provider directly. Android's "fused" provider is avoided on purpose: just after a
     * simulation it can return a point part-way between the simulated spot and the real one, not marked as a mock.
     */
    suspend fun read(): Fix? = coroutineScope {
        val network = async { fixFrom(LocationManager.NETWORK_PROVIDER) }
        val gps = async { fixFrom(LocationManager.GPS_PROVIDER) }
        (gps.await() ?: network.await()).also { coroutineContext.cancelChildren() }
    }

    private suspend fun fixFrom(provider: String): Fix? {
        if (!manager.hasProvider(provider) || !manager.isProviderEnabled(provider)) return null
        val fix = withTimeoutOrNull(WAIT_MS) { request(provider) }?.takeIf { !it.isMock } ?: return null
        return Fix(LatLon.wrapped(fix.latitude, fix.longitude), fix.accuracy)
    }

    @SuppressLint("MissingPermission") // The screens ask for permission before calling this.
    private suspend fun request(provider: String): Location? = suspendCancellableCoroutine { waiting ->
        val cancel = CancellationSignal()
        waiting.invokeOnCancellation { cancel.cancel() }
        val request = LocationRequest.Builder(1_000).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).setDurationMillis(WAIT_MS).build()
        manager.getCurrentLocation(provider, request, cancel, context.mainExecutor) { if (waiting.isActive) waiting.resume(it) }
    }

    private companion object {
        const val WAIT_MS = 20_000L
    }
}
