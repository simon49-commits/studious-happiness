package ca.locationswitcher.app

import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ca.locationswitcher.app.data.Profile
import ca.locationswitcher.app.data.SimulationConfig
import ca.locationswitcher.app.data.Target
import ca.locationswitcher.app.geo.CurrentLocation
import ca.locationswitcher.app.geo.LatLon
import ca.locationswitcher.app.sim.SessionMonitor
import ca.locationswitcher.app.sim.SimulationService
import ca.locationswitcher.app.sim.SimulationState
import ca.locationswitcher.app.sim.Simulator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as SwitcherApp
    private val vm get() = ViewModelProvider(rule.activity)[MainViewModel::class.java]
    private val dark = InstrumentationRegistry.getArguments().getString("suffix").orEmpty()

    private fun shell(command: String): String {
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes().decodeToString() }
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(700)
        shell("screencap -p /sdcard/ls_$name$dark.png")
    }

    /** Same effect as choosing (or un-choosing) the app under Select mock location app. */
    private fun mockApp(allowed: Boolean) {
        shell("appops set ${app.packageName} android:mock_location ${if (allowed) "allow" else "deny"}")
        rule.runOnUiThread { vm.refreshSetup() }
    }

    private fun waitFor(what: String, millis: Long = 10_000, check: () -> Boolean) {
        val end = System.currentTimeMillis() + millis
        while (!check()) {
            check(System.currentTimeMillis() < end) { "Timed out: $what. State: ${Simulator.state.value}\n${lastLocations()}" }
            Thread.sleep(150)
        }
    }

    /** What Android's location service itself reports, seen from outside the app. */
    private fun lastLocations() = shell("dumpsys location").lines().filter { "last location=" in it || "[mock]" in it || "provider:" in it }.joinToString("\n")

    private val running get() = Simulator.state.value as? SimulationState.Running

    @Before fun clean() {
        shell("settings put global hide_error_dialogs 1")
        shell("cmd location set-location-enabled true")
        shell("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        app.database.clearAllTables()
        app.settings.endSession()
        app.settings.setTarget(null)
        app.settings.setConfig(SimulationConfig())
        mockApp(true)
    }

    @After fun stop() {
        rule.runOnUiThread { vm.stop() }
        waitFor("stop") { Simulator.state.value == SimulationState.Stopped }
    }

    @Test fun androidReceivesTheSimulatedLocation() {
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.onNodeWithTag("start").performClick()
        waitFor("three updates") { (running?.updates ?: 0) >= 3 }
        val first = lastLocations()
        assertTrue(first, "49.895100,-97.138400" in first)
        assertTrue("marked as mock\n$first", "mock" in first)
        assertEquals(listOf("gps", "network", "fused"), running!!.providers)

        // Switching while running moves it without a restart.
        rule.runOnUiThread { app.settings.setTarget(Target(null, "Tokyo", LatLon(35.6812, 139.7671))) }
        waitFor("switch to Tokyo") { "35.681200,139.767100" in lastLocations() }
        assertFalse("49.895100,-97.138400" in lastLocations())

        // GPS alone, with a new accuracy.
        rule.runOnUiThread { app.settings.setConfig(SimulationConfig(accuracyMeters = 50f, intervalMs = 500, allProviders = false)) }
        waitFor("GPS only") { running?.providers == listOf("gps") }
        waitFor("50 m accuracy") { "hAcc=50" in lastLocations() }

        rule.onNodeWithTag("stop").performClick()
        waitFor("stopped") { Simulator.state.value == SimulationState.Stopped }
        val updates = shell("dumpsys activity services ${app.packageName}")
        assertFalse(updates, "SimulationService" in updates)
        val left = shell("dumpsys location")
        android.util.Log.i("AppTest", "after stop:\n" + lastLocations())
        assertFalse("mock provider left behind:\n${lastLocations()}", "[mock]" in left)
    }

    @Test fun pauseAndResume() {
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.onNodeWithTag("start").performClick()
        waitFor("running") { (running?.updates ?: 0) >= 2 }
        val before = running!!.updates
        rule.onNodeWithTag("pause").performClick()
        waitFor("paused") { Simulator.state.value is SimulationState.Paused }
        assertFalse("real GPS is back while paused", "gps 49.895100" in shell("dumpsys location").substringAfter("gps provider:"))
        shot("paused")

        // Switching while paused must not start anything.
        rule.runOnUiThread { app.settings.setTarget(Target(null, "Tokyo", LatLon(35.6812, 139.7671))) }
        waitFor("switched while paused") { (Simulator.state.value as? SimulationState.Paused)?.target?.name == "Tokyo" }
        rule.onNodeWithTag("start").performClick()
        waitFor("resumed in Tokyo") { "gps 35.681200,139.767100" in lastLocations() }
        assertTrue("same service carried on counting", running!!.updates > before)
    }

    /** What Android does when it brings a closed service back: it starts it with no instruction. */
    private fun androidRestartsService() {
        rule.runOnUiThread { app.startService(Intent(app, SimulationService::class.java)) }
        Thread.sleep(2_500)
    }

    @Test fun neverRestartsAfterStop() {
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.runOnUiThread { vm.start() }
        waitFor("running") { running != null }
        rule.runOnUiThread { vm.stop() }
        waitFor("stopped") { Simulator.state.value == SimulationState.Stopped }
        androidRestartsService()
        assertEquals(SimulationState.Stopped, Simulator.state.value)
        rule.runOnUiThread { vm.refreshSetup() }
        assertEquals("nothing to report after the user's own Stop", SimulationState.Stopped, Simulator.state.value)
    }

    @Test fun asksAfterAPhoneRestart() {
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        app.settings.startSession(bootCount = SessionMonitor.bootCount(app) - 1) // Started before the last restart.
        androidRestartsService()
        assertFalse("must not start by itself", Simulator.state.value.alive)
        rule.runOnUiThread { vm.refreshSetup() }
        assertTrue((Simulator.state.value as SimulationState.Interrupted).reason.contains("restarted"))
        shot("interrupted")
        rule.onNodeWithTag("start").performClick() // Resume
        waitFor("resumed by the user") { running != null }
    }

    @Test fun losingTheMockPermissionStopsCleanly() {
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.runOnUiThread { vm.start() }
        waitFor("running") { running != null }
        mockApp(false)
        waitFor("failure reported") { (Simulator.state.value as? SimulationState.Failed)?.needsSetup == true }
        shot("failed")
        mockApp(true) // Lets the next start clear what Android kept registered.
        app.engine.releaseAll()
    }

    @Test fun refusesToStartBeforeSetup() {
        mockApp(false)
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.onNodeWithTag("start").performClick()
        rule.onNodeWithText("Set up mock location").assertExists()
        assertEquals(SimulationState.Stopped, Simulator.state.value)
        mockApp(true)
    }

    @Test fun onlyAsksForWhatItNeeds() {
        val asked = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
            .filter { it.startsWith("android.permission.") }.map { it.removePrefix("android.permission.") }.toSet()
        assertEquals(
            setOf("ACCESS_MOCK_LOCATION", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", "POST_NOTIFICATIONS", "INTERNET", "ACCESS_NETWORK_STATE",
                "ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "WAKE_LOCK", "RECEIVE_BOOT_COMPLETED", "REQUEST_IGNORE_BATTERY_OPTIMIZATIONS"),
            asked,
        )
    }

    @Test fun fillsInMyCurrentLocation() {
        shell("pm grant ${app.packageName} android.permission.ACCESS_COARSE_LOCATION")
        shell("pm grant ${app.packageName} android.permission.ACCESS_FINE_LOCATION")
        // While simulating, the phone only knows the simulated spot, so it must not be offered as the real one.
        app.settings.setTarget(Target(null, "Tokyo", LatLon(35.6812, 139.7671)))
        rule.runOnUiThread { vm.start() }
        waitFor("running") { running != null }
        rule.runOnUiThread { vm.newDraft() }
        rule.onNodeWithText("Use my current location").performClick()
        waitFor("told to pause") { vm.draftNote.value.orEmpty().contains("Pause the simulation") }
        assertEquals("", vm.draft.value!!.latitude)

        rule.runOnUiThread { vm.stop() }
        waitFor("stopped") { Simulator.state.value == SimulationState.Stopped }
        rule.onNodeWithText("Use my current location").performClick()
        waitFor("a real fix: ${vm.draftNote.value}", 70_000) { !vm.locating.value }
        val point = vm.draft.value!!.point
        assertTrue("no fix: ${vm.draftNote.value}", point != null)
        // The build sets the emulator's own GPS to Churchill, Manitoba. Elsewhere, only check that it isn't Tokyo.
        val churchill = InstrumentationRegistry.getArguments().getString("realGps") == "churchill"
        if (churchill) assertTrue("wrong place: $point", point!!.distanceKmTo(LatLon(58.7684, -94.1650)) < 1)
        else assertTrue("got the old simulated point", point!!.distanceKmTo(LatLon(35.6812, 139.7671)) > 100)
        shot("5b_my_location")
        rule.runOnUiThread { vm.closeDraft() }
    }

    /** The blended provider is needed indoors, but it must never hand over a point between the fake and real spots. */
    @Test fun blendedProviderIsNeverHalfway() {
        shell("pm grant ${app.packageName} android.permission.ACCESS_COARSE_LOCATION")
        shell("pm grant ${app.packageName} android.permission.ACCESS_FINE_LOCATION")
        val real = LatLon(58.7684, -94.1650)
        val onCi = InstrumentationRegistry.getArguments().getString("realGps") == "churchill"
        val fusedOnly = CurrentLocation(app, listOf(LocationManager.FUSED_PROVIDER))
        var found = 0
        repeat(3) { round ->
            app.settings.setTarget(Target(null, "Tokyo", LatLon(35.6812, 139.7671)))
            rule.runOnUiThread { vm.start() }
            waitFor("running") { (running?.updates ?: 0) >= 5 }
            rule.runOnUiThread { vm.stop() }
            waitFor("stopped") { Simulator.state.value == SimulationState.Stopped }
            assertTrue(app.settings.simulatedRecently())
            val fix = runBlocking { fusedOnly.read(recentlySimulated = true) }
            android.util.Log.i("AppTest", "blended round $round: $fix")
            if (fix != null) {
                found++
                if (onCi) assertTrue("halfway point: $fix", fix.point.distanceKmTo(real) < 1)
            }
        }
        assertTrue("the blended provider never answered", found > 0)
    }

    @Test fun addEditDelete() = runBlocking {
        rule.onNodeWithText("Saved").performClick()
        rule.onNode(hasContentDescription("Add location")).performClick()
        rule.onNodeWithText("Save location").assertIsNotEnabled()
        rule.onNodeWithTag("latitude").performTextInput("49.8951, -97.1384") // Pasting both fills both boxes.
        rule.onNodeWithText("Save location").performClick()
        waitFor("saved") { runBlocking { app.database.profiles().names() } == listOf("Location 1") }

        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("More for Location 1")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("More for Location 1")).performClick()
        rule.onNodeWithText("Edit").performClick()
        rule.onNodeWithTag("name").performTextReplacement("Work")
        rule.onNodeWithText("Save changes").performClick()
        waitFor("renamed") { runBlocking { app.database.profiles().names() } == listOf("Work") }
        val saved = app.database.profiles().observeAll().first().single()
        assertEquals(LatLon(49.8951, -97.1384), saved.point)

        rule.waitUntil(5_000) { rule.onAllNodes(hasContentDescription("More for Work")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNode(hasContentDescription("More for Work")).performClick()
        rule.onNodeWithText("Delete").performClick()
        waitFor("deleted") { runBlocking { app.database.profiles().names() }.isEmpty() }
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Undo")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Undo").performClick()
        waitFor("undone") { runBlocking { app.database.profiles().names() } == listOf("Work") }
    }

    /** Taps the map for a pin, drags it, and checks that it moved the right way. */
    @Test fun dropAndDragPin() {
        app.settings.setOnline(false)
        app.settings.setTarget(Target(null, "Winnipeg", LatLon(49.8951, -97.1384)))
        rule.runOnUiThread { vm.open(Tab.MAP) }
        rule.waitUntil(20_000) { rule.onAllNodes(hasText("Offline outline map")).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(1_500)
        rule.onNodeWithTag("map").performTouchInput { down(center); advanceEventTime(60); up() }
        waitFor("pin dropped") { vm.pin.value != null }
        val before = vm.pin.value!!.point
        assertEquals(49.8951, before.latitude, 0.5)
        assertEquals(-97.1384, before.longitude, 0.5)
        rule.onNodeWithTag("map").performTouchInput {
            down(center.copy(y = center.y - 20))
            repeat(10) { moveBy(androidx.compose.ui.geometry.Offset(20f, -15f)) }
            up()
        }
        rule.waitForIdle()
        val after = vm.pin.value!!.point
        assertTrue("moved east: $before -> $after", after.longitude > before.longitude + 0.05)
        assertTrue("moved north: $before -> $after", after.latitude > before.latitude + 0.05)
        // The pin on screen must sit where the finger left it: its tip is at the bottom centre.
        val map = rule.onNodeWithTag("map").fetchSemanticsNode().boundsInRoot
        val mark = rule.onNodeWithTag("pinMark").fetchSemanticsNode().boundsInRoot
        assertEquals(map.center.x + 200f, mark.center.x, 12f)
        assertEquals(map.center.y - 150f, mark.bottom, 12f)
        shot("map_offline")
    }

    @Test fun walkThrough() {
        app.settings.setOnline(true)
        val now = System.currentTimeMillis()
        runBlocking {
            listOf(
                Profile(name = "Location 1", latitude = 49.8951, longitude = -97.1384, address = "Downtown Winnipeg, Manitoba", createdAt = now - 86_400_000L * 9),
                Profile(name = "Location 2", latitude = 43.6426, longitude = -79.3871, address = "Toronto, Ontario", createdAt = now - 86_400_000L * 4, lastUsedAt = now - 7_200_000),
                Profile(name = "Location 3", latitude = 35.6812, longitude = 139.7671, createdAt = now - 86_400_000L),
                Profile(name = "Custom Location", latitude = 51.5007, longitude = -0.1246, address = "Westminster, London", createdAt = now - 600_000),
            ).forEach { app.database.profiles().insert(it) }
        }
        shot("1_home_empty")
        rule.waitUntil(5_000) { rule.onAllNodes(hasText("Location 1")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Location 1").performScrollTo().performClick()
        shot("2_home_ready")
        rule.onNodeWithTag("start").performScrollTo().performClick()
        waitFor("running") { (running?.updates ?: 0) >= 2 }
        shot("3_home_running")
        rule.onNodeWithText("Saved").performClick()
        shot("4_saved")
        rule.onNode(hasContentDescription("Add location")).performClick()
        shot("5_editor")
        rule.runOnUiThread { vm.closeDraft() }
        rule.onNodeWithText("Map").performClick()
        rule.waitUntil(30_000) { rule.onAllNodesWithTag("streetMap").fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(6_000)
        shot("6_map")
        rule.onNodeWithTag("search").performTextInput("toron")
        shot("7_search_typing")
        rule.onNodeWithTag("search").performTextReplacement("CN Tower Toronto")
        rule.onNodeWithTag("search").performImeAction()
        rule.waitUntil(20_000) { !vm.search.value.loading }
        shot("8_search_results")
        android.util.Log.i("AppTest", "address search: ${vm.search.value}")
        vm.search.value.results?.firstOrNull()?.let { place ->
            rule.runOnUiThread { vm.show(Pin(place.point, place.name, place.detail)) }
            rule.waitForIdle()
            Thread.sleep(8_000)
            shot("9_map_pin")
        }
        rule.onNodeWithText("Settings").performClick()
        shot("10_settings")
        rule.onNodeWithText("Cover all Android location providers").performScrollTo()
        shot("11_settings")
        rule.onNodeWithText("What this can't do").performScrollTo()
        shot("12_settings")
        mockApp(false)
        waitFor("stopped") { running == null }
        rule.runOnUiThread { vm.stop() }
        rule.onNodeWithText("Home").performClick()
        shot("13_home_setup")
        mockApp(true)
        app.engine.releaseAll()
    }
}
