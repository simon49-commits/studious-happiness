package ca.locationswitcher.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.locationswitcher.app.Camera
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.Pin
import ca.locationswitcher.app.R
import ca.locationswitcher.app.geo.CoordinateParser
import ca.locationswitcher.app.geo.LatLon
import ca.locationswitcher.app.sim.SimulationState

@Composable
fun MapScreen(vm: MainViewModel, start: (() -> Unit) -> Unit) {
    val online by vm.online.collectAsStateWithLifecycle()
    val choice = online
    if (choice == null) {
        Box(Modifier.fillMaxSize().background(LocalMapColors.current.water))
        OnlineChoice(vm::setOnline)
        return
    }
    val pin by vm.pin.collectAsStateWithLifecycle()
    val focus by vm.focus.collectAsStateWithLifecycle()
    val cities by vm.cities.collectAsStateWithLifecycle()
    var mode by remember { mutableStateOf(MapMode.LOADING) }
    val locating by vm.locating.collectAsStateWithLifecycle()
    val locate = rememberLocate(onAllowed = { vm.useCurrentLocation(false) }, onDenied = { vm.locationDenied(false) })
    var attempt by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
            key(attempt) {
                MapCanvas(
                    pin = pin?.point,
                    cities = cities,
                    online = choice,
                    startAt = remember {
                        val point = focus?.point ?: vm.camera?.point ?: vm.pin.value?.point ?: vm.target.value?.point
                        val zoom = if (focus == null) vm.camera?.zoom else null
                        if (point == null) Camera(LatLon(30.0, 0.0), 1.0) else Camera(point, zoom ?: if (choice) 13.0 else 5.0)
                    },
                    focus = focus,
                    onFocusHandled = vm::focusHandled,
                    onPin = vm::dropPin,
                    onCamera = { vm.camera = it },
                    onMode = { mode = it },
                    modifier = Modifier.fillMaxSize().testTag("map"),
                )
            }
            SearchPanel(vm, choice, Modifier.statusBarsPadding().padding(12.dp))
            FloatingActionButton(
                locate, Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 44.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                if (locating) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                else Icon(painterResource(R.drawable.ic_locate), "Pin my current location")
            }
            Column(Modifier.align(Alignment.BottomStart).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (mode == MapMode.OUTLINE_FALLBACK) MapNote("Street map didn't load. Showing the offline outline map.", "Retry") { attempt++ }
                if (mode == MapMode.OUTLINE) MapNote("Offline outline map", "Go online") { vm.setOnline(true) }
                if (mode == MapMode.STREET) {
                    Text(
                        "OpenFreeMap © OpenMapTiles, data from OpenStreetMap",
                        Modifier.background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp).testTag("streetMap"),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
        PinPanel(vm, pin, start)
    }
}

@Composable
private fun OnlineChoice(onChoose: (Boolean) -> Unit) = AlertDialog(
    onDismissRequest = {},
    title = { Text("Use online maps?") },
    text = {
        Text(
            "Street maps come from OpenFreeMap and address search from OpenStreetMap. Those servers see your real IP address and " +
                "the area or text you look up. They never get your saved locations.\n\nIf you stay offline, you get an outline map " +
                "and 7,300 cities stored in the app. You can change this in Settings."
        )
    },
    confirmButton = { TextButton({ onChoose(true) }) { Text("Use online maps") } },
    dismissButton = { TextButton({ onChoose(false) }) { Text("Stay offline") } },
)

@Composable
private fun MapNote(text: String, action: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick) { Text(action) }
        }
    }
}

@Composable
private fun PinPanel(vm: MainViewModel, pin: Pin?, start: (() -> Unit) -> Unit) {
    val picking by vm.picking.collectAsStateWithLifecycle()
    val cities by vm.cities.collectAsStateWithLifecycle()
    val state by vm.simulation.collectAsStateWithLifecycle()
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp)) {
            if (pin == null) {
                Text("Tap the map to drop a pin", style = MaterialTheme.typography.titleMedium)
                Muted("Then drag the pin to move it, or search for a place above.", Modifier.padding(top = 2.dp))
                if (picking != null) TextButton(vm::cancelPicking, Modifier.offsetStart()) { Text("Cancel") }
                return@Column
            }
            val near = remember(cities, pin.point) { nearText(cities, pin.point) }
            Text(pin.name ?: "Dropped pin", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(pin.point.format(), Modifier.testTag("pin"), style = CoordinateStyle)
            (pin.address ?: near)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (picking != null) {
                    Button(vm::finishPicking, Modifier.weight(1f)) { Text("Use this point") }
                    OutlinedButton(vm::cancelPicking) { Text("Cancel") }
                } else {
                    Button({ start { vm.simulateHere(pin) } }, Modifier.weight(1f)) {
                        Text(if (state is SimulationState.Running) "Switch here" else "Simulate here")
                    }
                    OutlinedButton({ vm.savePin() }, Modifier.weight(1f)) { Text("Save location") }
                }
            }
        }
    }
}

@Composable
private fun SearchPanel(vm: MainViewModel, online: Boolean, modifier: Modifier = Modifier) {
    val search by vm.search.collectAsStateWithLifecycle()
    val cities by vm.cities.collectAsStateWithLifecycle()
    val keyboard = LocalFocusManager.current
    val typed = search.query.trim()
    // Worked out on the phone while typing. Nothing goes online until Search is pressed.
    val point = remember(typed) { CoordinateParser.parse(typed) }
    val nearby = remember(cities, typed) { if (point != null) emptyList() else cities?.search(typed).orEmpty() }
    val submit = { keyboard.clearFocus(); vm.submitSearch() }
    val go = { pin: Pin -> keyboard.clearFocus(); vm.show(pin) }

    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, shadowElevation = 3.dp) {
        Column {
            TextField(
                search.query, vm::setQuery, Modifier.fillMaxWidth().testTag("search"),
                placeholder = { Text("Address, city or coordinates", maxLines = 1) },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    if (search.loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    else if (search.query.isNotEmpty()) IconButton(vm::clearSearch) { Icon(Icons.Filled.Close, "Clear search") }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                ),
            )
            if (typed.isEmpty()) return@Column
            Column(Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()).padding(bottom = 8.dp)) {
                val places = search.results
                when {
                    point != null -> Result("Go to ${point.format()}", "Coordinates") { go(Pin(point)) }
                    places != null -> places.forEach { p -> Result(p.name, p.detail) { go(Pin(p.point, p.name, p.detail)) } }
                    else -> {
                        nearby.forEach { c -> Result(c.name, c.detail) { go(Pin(c.point, c.name, c.detail)) } }
                        if (online && !search.loading && search.error == null) Result("Search addresses for \"$typed\"", "Uses OpenStreetMap") { submit() }
                    }
                }
                if (!places.isNullOrEmpty()) Muted("Results © OpenStreetMap contributors", Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                val note = search.error ?: if (!online && point == null && nearby.isEmpty() && typed.length > 1) "No city on this phone matches." else null
                note?.let { Muted(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
        }
    }
}

@Composable
private fun Result(title: String, detail: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 9.dp)
) {
    Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (detail.isNotBlank()) Text(
        detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
    )
}
