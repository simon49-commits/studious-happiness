package ca.locationswitcher.app

import android.app.ActivityManager
import android.app.Application
import android.app.NotificationManager
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ca.locationswitcher.app.data.Profile
import ca.locationswitcher.app.data.SimulationConfig
import ca.locationswitcher.app.data.Target
import ca.locationswitcher.app.data.nextDefaultName
import ca.locationswitcher.app.geo.Cities
import ca.locationswitcher.app.geo.CoordinateParser
import ca.locationswitcher.app.geo.LatLon
import ca.locationswitcher.app.geo.Place
import ca.locationswitcher.app.sim.SessionMonitor
import ca.locationswitcher.app.sim.SimulationService
import ca.locationswitcher.app.sim.SimulationState
import ca.locationswitcher.app.sim.Simulator
import ca.locationswitcher.app.ui.Outline
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

enum class Tab { HOME, SAVED, MAP, SETTINGS }

data class SetupStatus(
    val developerOptions: Boolean,
    val mockApp: Boolean,
    val locationOn: Boolean,
    /** Android won't limit this app to save battery. */
    val batteryUnrestricted: Boolean,
    /** Background use has been blocked for this app in Android's settings. */
    val backgroundBlocked: Boolean,
    val notificationsOn: Boolean,
) {
    val ready get() = mockApp && locationOn
}

/** The add/edit form. Coordinates stay as text until they are valid. */
data class Draft(
    val id: Long? = null,
    val name: String = "",
    val latitude: String = "",
    val longitude: String = "",
    val address: String = "",
) {
    val point: LatLon?
        get() {
            val lat = latitude.trim().replace(',', '.').toDoubleOrNull() ?: return null
            val lon = longitude.trim().replace(',', '.').toDoubleOrNull() ?: return null
            return LatLon.orNull(lat, lon)
        }

    fun at(p: LatLon) = copy(
        latitude = String.format(Locale.US, "%.6f", p.latitude),
        longitude = String.format(Locale.US, "%.6f", p.longitude),
    )
}

data class Pin(val point: LatLon, val name: String? = null, val address: String? = null)
data class Camera(val point: LatLon, val zoom: Double)
data class FocusRequest(val point: LatLon, val id: Long)
data class Message(val text: String, val action: String? = null, val onAction: () -> Unit = {})

data class SearchState(val query: String = "", val loading: Boolean = false, val results: List<Place>? = null, val error: String? = null)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SwitcherApp
    private val settings = app.settings
    private val dao get() = app.database.profiles()

    val target = settings.target
    val config = settings.config
    val online = settings.online
    val searchServer = settings.searchServer
    val simulation = Simulator.state

    /** null while the database is still opening. */
    val profiles: StateFlow<List<Profile>?> =
        app.database.profiles().observeAll().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _setup = MutableStateFlow(readSetup())
    val setup = _setup.asStateFlow()

    private val _tab = MutableStateFlow(Tab.HOME)
    val tab = _tab.asStateFlow()

    private val _draft = MutableStateFlow<Draft?>(null)
    val draft = _draft.asStateFlow()

    /** A draft waiting for the user to pick its spot on the map. */
    private val _picking = MutableStateFlow<Draft?>(null)
    val picking = _picking.asStateFlow()

    private val _pin = MutableStateFlow<Pin?>(null)
    val pin = _pin.asStateFlow()

    private val _focus = MutableStateFlow<FocusRequest?>(null)
    val focus = _focus.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search = _search.asStateFlow()
    private var searchJob: Job? = null

    private val _cities = MutableStateFlow<Cities?>(null)
    val cities = _cities.asStateFlow()
    private val _outline = MutableStateFlow<Outline?>(null)
    val outline = _outline.asStateFlow()

    private val _messages = Channel<Message>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    /** Where the map was left. Kept in memory only. */
    var camera: Camera? = null

    init {
        viewModelScope.launch(Dispatchers.IO) { _outline.value = app.outline }
        viewModelScope.launch(Dispatchers.IO) { _cities.value = app.cities }
    }

    // --- Navigation and messages ---

    fun open(tab: Tab) {
        if (tab != Tab.MAP) _picking.value = null
        _tab.value = tab
    }

    private fun say(text: String, action: String? = null, onAction: () -> Unit = {}) {
        _messages.trySend(Message(text, action, onAction))
    }

    // --- Setup and simulation ---

    private fun readSetup() = SetupStatus(
        app.engine.developerOptionsOn(), app.engine.isSelectedMockApp(), app.engine.isLocationOn(),
        batteryUnrestricted = app.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName),
        backgroundBlocked = app.getSystemService(ActivityManager::class.java).isBackgroundRestricted,
        notificationsOn = app.getSystemService(NotificationManager::class.java).areNotificationsEnabled(),
    )

    /** Called whenever the app comes to the front. Also notices a simulation that ended while it was closed. */
    fun refreshSetup() {
        _setup.value = readSetup()
        SessionMonitor.reconcile(app)
    }

    fun start() {
        refreshSetup()
        when {
            target.value == null -> say("Choose a location first")
            !setup.value.mockApp -> {
                open(Tab.SETTINGS)
                say("Finish the setup steps first")
            }
            else -> SimulationService.start(app)
        }
    }

    fun pause() = SimulationService.pause(app)

    /** Ends the session for good. Also clears a "stopped by Android" message. */
    fun stop() = SimulationService.stop(app)

    /** Makes a saved profile the current location. If a simulation is running it moves there at once. */
    fun select(profile: Profile) {
        settings.setTarget(Target(profile.id, profile.name, profile.point, profile.address))
        viewModelScope.launch { dao.markUsed(profile.id, System.currentTimeMillis()) }
        if (simulation.value.alive) say("Switched to ${profile.name}")
    }

    /** Simulates a point without saving it. */
    fun simulateHere(pin: Pin) {
        settings.setTarget(Target(null, pin.name ?: "Custom location", pin.point, pin.address))
        if (simulation.value is SimulationState.Running) say("Switched to ${pin.name ?: "the pin"}") else start()
    }

    fun setConfig(config: SimulationConfig) = settings.setConfig(config)

    // --- Profiles ---

    fun newDraft(draft: Draft = Draft()) {
        _draftNote.value = null
        _draft.value = draft
    }

    fun edit(p: Profile) = newDraft(Draft(p.id, p.name, address = p.address.orEmpty()).at(p.point))

    fun changeDraft(draft: Draft) {
        if (draft.point != _draft.value?.point) _draftNote.value = null
        _draft.value = draft
    }

    fun closeDraft() { _draft.value = null }

    // --- Current location: read once per tap, only to fill in the form or drop a pin ---

    private val _locating = MutableStateFlow(false)
    val locating = _locating.asStateFlow()

    /** A message inside the add/edit form, because the form covers the usual messages. */
    private val _draftNote = MutableStateFlow<String?>(null)
    val draftNote = _draftNote.asStateFlow()

    fun locationDenied(inForm: Boolean) =
        tell(inForm, "Location permission is off. You can allow it in App info > Permissions, or type the coordinates.")

    fun useCurrentLocation(inForm: Boolean) {
        if (_locating.value) return
        val problem = when {
            simulation.value is SimulationState.Running -> "The phone is reporting the simulated spot. Pause the simulation first."
            !app.engine.isLocationOn() -> "Location is turned off on this phone. Turn it on in Quick Settings."
            else -> null
        }
        if (problem != null) return tell(inForm, problem)
        _draftNote.value = null
        _locating.value = true
        viewModelScope.launch {
            val fix = try { app.currentLocation.read(settings.simulatedRecently()) } catch (e: SecurityException) { null } finally { _locating.value = false }
            if (fix == null) return@launch tell(
                inForm,
                if (app.currentLocation.networkPositioningOn()) "Couldn't get your location. Turn Wi-Fi on, or try near a window, then tap again."
                else "Couldn't get your location. Indoors, the phone needs Location Accuracy: open Settings > Location > Location services " +
                    "and turn it on, then tap again.",
            )
            if (inForm) {
                // The old address belonged to the old point.
                _draft.update { it?.at(fix.point)?.copy(address = "") }
                tell(true, "Your location, accurate to about ${fix.accuracyMeters.roundToInt().coerceAtLeast(1)} m.")
            } else show(Pin(fix.point, "My location"))
        }
    }

    private fun tell(inForm: Boolean, text: String) { if (inForm) _draftNote.value = text else say(text) }

    fun saveDraft() {
        val d = _draft.value ?: return
        val point = d.point ?: return
        _draft.value = null
        viewModelScope.launch {
            val name = d.name.trim().ifEmpty { nextDefaultName(dao.names()) }
            val address = d.address.trim().ifEmpty { null }
            val old = d.id?.let { dao.byId(it) }
            if (old == null) {
                dao.insert(
                    Profile(name = name, latitude = point.latitude, longitude = point.longitude, address = address, createdAt = System.currentTimeMillis())
                )
                say("Saved $name")
            } else {
                dao.update(old.copy(name = name, latitude = point.latitude, longitude = point.longitude, address = address))
                if (target.value?.profileId == old.id) settings.setTarget(Target(old.id, name, point, address))
                say("Updated $name")
            }
        }
    }

    fun delete(p: Profile) {
        viewModelScope.launch {
            dao.delete(p.id)
            // The point itself stays selected, so deleting a profile never changes a running simulation.
            target.value?.takeIf { it.profileId == p.id }?.let { settings.setTarget(it.copy(profileId = null)) }
            say("Deleted ${p.name}", "Undo") { viewModelScope.launch { dao.insert(p) } }
        }
    }

    fun deleteAllProfiles() {
        stop()
        settings.setTarget(null)
        _pin.value = null
        camera = null
        clearSearch()
        app.geocoder.clearCache()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { app.database.clearAllTables() }
            say("All saved locations deleted")
        }
    }

    // --- Map ---

    fun dropPin(point: LatLon) { _pin.value = Pin(point) }

    fun show(pin: Pin) {
        _pin.value = pin
        _focus.value = FocusRequest(pin.point, System.nanoTime())
        clearSearch()
    }

    fun showOnMap(p: Profile) {
        show(Pin(p.point, p.name, p.address))
        open(Tab.MAP)
    }

    fun focusHandled() { _focus.value = null }

    fun pickOnMap() {
        val d = _draft.value ?: return
        _draft.value = null
        d.point?.let { show(Pin(it, d.name.ifBlank { null })) }
        open(Tab.MAP)
        _picking.value = d
    }

    fun finishPicking() {
        val d = _picking.value ?: return
        val p = _pin.value ?: return
        _picking.value = null
        val moved = p.point != d.point
        _draft.value = d.at(p.point).copy(address = p.address ?: if (moved) "" else d.address)
    }

    fun cancelPicking() {
        _draft.value = _picking.value
        _picking.value = null
    }

    fun savePin() {
        val p = _pin.value ?: return
        newDraft(Draft(name = p.name.orEmpty(), address = p.address.orEmpty()).at(p.point))
    }

    // --- Search ---

    fun setQuery(query: String) {
        searchJob?.cancel()
        _search.value = SearchState(query)
    }

    fun clearSearch() = setQuery("")

    /** Runs when the user presses Search. This is the only thing that sends search text off the phone. */
    fun submitSearch() {
        val query = _search.value.query.trim()
        if (query.isEmpty()) return
        CoordinateParser.parse(query)?.let { return show(Pin(it)) }
        if (online.value != true) {
            val city = cities.value?.search(query, 1)?.firstOrNull()
            if (city != null) show(Pin(city.point, city.name, city.detail))
            else _search.update { it.copy(error = "No city on this phone matches. Turn on online maps in Settings to search addresses.") }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _search.update { it.copy(loading = true, error = null, results = null) }
            val found = lookUp { app.geocoder.search(query) }
            _search.update {
                it.copy(
                    loading = false,
                    results = found,
                    error = if (found == null) "Couldn't reach the search server. City search still works offline."
                    else if (found.isEmpty()) "No address found. Try adding the city or country." else null,
                )
            }
        }
    }

    fun lookUpDraftAddress() {
        val d = _draft.value ?: return
        val point = d.point ?: return
        viewModelScope.launch {
            var reached = false
            val address = lookUp { app.geocoder.addressAt(point).also { reached = true } }
            if (address == null) return@launch tell(true, if (reached) "No address at that point" else "Couldn't reach the search server")
            // Only fill it in if the form still shows the same point.
            _draft.update { if (it?.point == point) it.copy(address = address) else it }
        }
    }

    private suspend fun <T> lookUp(block: suspend () -> T): T? = try {
        block()
    } catch (e: IOException) {
        null
    } catch (e: JSONException) {
        null
    } catch (e: SecurityException) {
        null
    }

    // --- Privacy ---

    fun setOnline(on: Boolean) = settings.setOnline(on)

    fun setSearchServer(url: String) {
        app.geocoder.clearCache()
        settings.setSearchServer(url)
    }

    fun mapCacheCleared(ok: Boolean) = say(if (ok) "Map cache cleared" else "Couldn't clear the map cache")
}
