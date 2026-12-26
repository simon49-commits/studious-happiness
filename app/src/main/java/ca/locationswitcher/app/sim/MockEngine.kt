package ca.locationswitcher.app.sim

import android.app.AppOpsManager
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.location.provider.ProviderProperties
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import ca.locationswitcher.app.geo.LatLon

/**
 * The only class that talks to Android's mock-location API (LocationManager test providers).
 *
 * Android allows these calls only for the app picked under Developer options > Select mock location app,
 * and throws SecurityException for anyone else. Every location delivered this way is marked by the system
 * as a mock (Location.isMock), and this app does not try to hide that.
 */
class MockEngine(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)
    private val active = linkedSetOf<String>()

    val activeProviders: List<String> get() = active.toList()

    fun isSelectedMockApp(): Boolean = context.getSystemService(AppOpsManager::class.java)
        .unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED

    fun isLocationOn(): Boolean = manager.isLocationEnabled

    fun developerOptionsOn(): Boolean =
        Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1

    /** Makes exactly these providers simulated and hands any others back to the real hardware. */
    fun useProviders(wanted: List<String>) {
        (active - wanted.toSet()).forEach(::remove)
        (wanted - active).forEach { provider ->
            manager.addTestProvider(provider, propertiesOf(provider))
            active += provider
            manager.setTestProviderEnabled(provider, true)
        }
    }

    fun push(point: LatLon, accuracyMeters: Float) {
        active.forEach { provider ->
            manager.setTestProviderLocation(provider, Location(provider).apply {
                latitude = point.latitude
                longitude = point.longitude
                accuracy = accuracyMeters
                speed = 0f
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            })
        }
    }

    /**
     * Hands every provider back to the real hardware. Covers all of them, not just [active], because Android
     * keeps test providers registered if this app is killed mid-simulation.
     */
    fun releaseAll() {
        ALL.forEach(::remove)
        active.clear()
    }

    private fun remove(provider: String) {
        // Throws when we are no longer the mock app or nothing was registered; either way there is nothing to undo.
        runCatching { manager.removeTestProvider(provider) }
        active -= provider
    }

    private fun propertiesOf(provider: String): ProviderProperties = ProviderProperties.Builder()
        .setHasSatelliteRequirement(provider == LocationManager.GPS_PROVIDER)
        .setHasNetworkRequirement(provider == LocationManager.NETWORK_PROVIDER)
        .setHasSpeedSupport(true)
        .setPowerUsage(ProviderProperties.POWER_USAGE_LOW)
        .setAccuracy(ProviderProperties.ACCURACY_FINE)
        .build()

    companion object {
        val GPS_ONLY = listOf(LocationManager.GPS_PROVIDER)
        val ALL = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.FUSED_PROVIDER)
    }
}
