package ca.locationswitcher.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.R
import ca.locationswitcher.app.Tab
import ca.locationswitcher.app.data.Profile
import ca.locationswitcher.app.geo.LatLon
import ca.locationswitcher.app.sim.SimulationState

private const val QUICK_LIMIT = 6

@Composable
fun HomeScreen(vm: MainViewModel, start: (() -> Unit) -> Unit) {
    val target by vm.target.collectAsStateWithLifecycle()
    val state by vm.simulation.collectAsStateWithLifecycle()
    val setup by vm.setup.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val cities by vm.cities.collectAsStateWithLifecycle()
    val outline by vm.outline.collectAsStateWithLifecycle()
    val running = state as? SimulationState.Running

    val scroll = rememberScrollState()
    val background = MaterialTheme.colorScheme.background
    // The map runs under the status bar. Once it scrolls away, a backdrop keeps the clock readable.
    val bar = Modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars)
        .drawBehind { drawRect(background, alpha = (scroll.value / 200.dp.toPx()).coerceIn(0f, 1f)) }
    Column(Modifier.fillMaxSize().verticalScroll(scroll)) {
        Box {
            LocatorMap(outline, target?.point ?: LatLon(30.0, 10.0), running != null, Modifier.fillMaxWidth().height(260.dp))
            StatusPill(state, Modifier.statusBarsPadding().padding(16.dp))
        }
        Column(Modifier.padding(horizontal = 20.dp).padding(top = 20.dp, bottom = 32.dp)) {
            val t = target
            if (t == null) {
                Text("Choose a location", style = MaterialTheme.typography.headlineMedium)
                Muted("Pick a spot on the map or type its coordinates. Nothing changes until you press Start.", Modifier.padding(top = 6.dp))
            } else {
                Text(t.name, style = MaterialTheme.typography.headlineMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(t.point.format(), Modifier.padding(top = 4.dp).testTag("target"), style = CoordinateStyle)
                val near = remember(cities, t.point) { nearText(cities, t.point) }
                (t.address ?: near)?.let { Muted(it, Modifier.padding(top = 2.dp)) }

                Spacer(Modifier.height(18.dp))
                Controls(state, onStart = { start(vm::start) }, onPause = vm::pause, onStop = vm::stop)
            }

            running?.let { Details(it) }
            (state as? SimulationState.Failed)?.let { failure ->
                Notice(failure.reason, "Dismiss", vm::stop)
            }
            (state as? SimulationState.Interrupted)?.let { Notice("${it.reason} It won't start again until you press Resume.", "Keep it off", vm::stop) }
            if (running != null && !running.locationOn) {
                val context = androidx.compose.ui.platform.LocalContext.current
                Notice("Location is turned off on this phone, so apps get no location at all.", "Turn it on") {
                    context.openSettings(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                }
            }

            if (running != null) {
                val held = running.heldBackMs
                if (held > 0) Notice("Android held back updates for up to ${durationText(held)}. Allow unrestricted battery use to prevent this.", "Fix in Settings") { vm.open(Tab.SETTINGS) }
                else if (setup.backgroundBlocked || !setup.batteryUnrestricted) {
                    Hint("Android may stop this in the background to save battery.", "Fix in Settings") { vm.open(Tab.SETTINGS) }
                }
            }

            if (!state.alive && !setup.ready) {
                SectionTitle("Finish setup")
                SetupSteps(setup)
            }

            val list = profiles.orEmpty()
            SectionTitle("Switch to")
            if (profiles != null && list.isEmpty()) Muted("Locations you save appear here, so you can switch with one tap.")
            list.take(QUICK_LIMIT).forEach { p -> QuickRow(p, p.id == target?.profileId) { vm.select(p) } }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton({ vm.open(Tab.MAP) }) { Text("Pick on map") }
                OutlinedButton({ vm.newDraft() }) { Text("Enter coordinates") }
            }
            if (list.size > QUICK_LIMIT) {
                TextButton({ vm.open(Tab.SAVED) }, Modifier.offsetStart()) { Text("All ${list.size} saved locations") }
            }
        }
    }
    Box(bar)
}

@Composable
private fun StatusPill(state: SimulationState, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val (text, color) = when (state) {
        is SimulationState.Running -> "Simulating" to scheme.primary
        is SimulationState.Paused -> "Paused: apps see your real location" to scheme.secondary
        is SimulationState.Failed -> "Stopped by a problem" to scheme.error
        is SimulationState.Interrupted -> "Stopped: not by you" to scheme.error
        SimulationState.Stopped -> "Off: apps see your real location" to scheme.secondary
    }
    Surface(modifier.semantics { liveRegion = LiveRegionMode.Polite }, shape = CircleShape, color = scheme.surfaceContainerLow, shadowElevation = 2.dp) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Dot(color)
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** Start; or Pause and Stop while simulating; or Resume and Stop while paused or interrupted. */
@Composable
private fun Controls(state: SimulationState, onStart: () -> Unit, onPause: () -> Unit, onStop: () -> Unit) {
    val dark = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface)
    val play = rememberVectorPainter(Icons.Filled.PlayArrow)
    val stop = painterResource(R.drawable.ic_stop)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        when (state) {
            is SimulationState.Running -> {
                BigButton("Pause", painterResource(R.drawable.ic_pause), Modifier.weight(1f).testTag("pause"), ButtonDefaults.filledTonalButtonColors(), onPause)
                BigButton("Stop", stop, Modifier.weight(1f).testTag("stop"), dark, onStop)
            }
            is SimulationState.Paused -> {
                BigButton("Resume", play, Modifier.weight(1f).testTag("start"), onClick = onStart)
                BigButton("Stop", stop, Modifier.weight(1f).testTag("stop"), dark, onStop)
            }
            is SimulationState.Interrupted -> BigButton("Resume", play, Modifier.weight(1f).testTag("start"), onClick = onStart)
            else -> BigButton("Start simulating", play, Modifier.weight(1f).testTag("start"), onClick = onStart)
        }
    }
}

@Composable
private fun BigButton(text: String, icon: Painter, modifier: Modifier, colors: ButtonColors = ButtonDefaults.buttonColors(), onClick: () -> Unit) {
    Button(onClick, modifier.heightIn(min = 58.dp), shape = RoundedCornerShape(16.dp), colors = colors) {
        Icon(icon, null)
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Hint(text: String, action: String, onClick: () -> Unit) = Column(Modifier.padding(top = 14.dp)) {
    Muted(text)
    TextButton(onClick, Modifier.offsetStart()) { Text(action) }
}

private fun durationText(ms: Long): String = if (ms < 90_000) "${ms / 1000} seconds" else "${(ms + 30_000) / 60_000} minutes"

@Composable
private fun Details(r: SimulationState.Running) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Detail("Accuracy", accuracyText(r.config.accuracyMeters))
        Detail("Sent every", intervalText(r.config.intervalMs))
        Detail("Updates sent", "%,d".format(r.updates))
    }
}

@Composable
private fun Detail(label: String, value: String) = Column {
    Muted(label)
    Text(value, style = CoordinateStyle)
}

@Composable
private fun Notice(text: String, action: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(top = 16.dp), shape = RoundedCornerShape(12.dp), color = scheme.errorContainer, contentColor = scheme.onErrorContainer) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick, Modifier.offsetStart(), colors = ButtonDefaults.textButtonColors(contentColor = scheme.onErrorContainer)) { Text(action) }
        }
    }
}

@Composable
private fun QuickRow(p: Profile, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null, Modifier.size(24.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(p.point.format())
        }
    }
}
