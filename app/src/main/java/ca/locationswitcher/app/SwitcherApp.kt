package ca.locationswitcher.app

import android.app.Application
import ca.locationswitcher.app.data.AppDatabase
import ca.locationswitcher.app.data.AppSettings
import ca.locationswitcher.app.geo.Cities
import ca.locationswitcher.app.geo.CurrentLocation
import ca.locationswitcher.app.geo.Geocoder
import ca.locationswitcher.app.sim.MockEngine
import ca.locationswitcher.app.sim.Notifications
import ca.locationswitcher.app.ui.Outline

/** Holds the app's few long-lived objects. */
class SwitcherApp : Application() {
    val settings by lazy { AppSettings(this) }
    val database by lazy { AppDatabase.open(this) }
    val engine by lazy { MockEngine(this) }
    val currentLocation by lazy { CurrentLocation(this) }
    val geocoder by lazy { Geocoder { settings.searchServer.value } }
    val cities by lazy { assets.open("cities.tsv").bufferedReader().useLines { Cities.parse(it) } }
    val outline by lazy { assets.open("outline.bin").use { Outline.read(it) } }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        // A fresh process means nothing is running, so clear any simulation left behind by a crash or force stop.
        // If Android is restarting the service, it registers its providers again right after this.
        engine.releaseAll()
    }
}
