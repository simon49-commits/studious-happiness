package ca.locationswitcher.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.locationswitcher.app.BuildConfig
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.geo.Geocoder
import kotlin.math.abs
import kotlin.math.roundToInt
import org.maplibre.android.MapLibre
import org.maplibre.android.offline.OfflineManager

private val ACCURACIES = listOf(1f, 3f, 5f, 10f, 20f, 50f, 100f)
private val INTERVALS = listOf(500L, 1_000L, 2_000L, 5_000L, 10_000L)

fun accuracyText(meters: Float) = "±${meters.roundToInt()} m"
fun intervalText(ms: Long) = if (ms % 1000 == 0L) "${ms / 1000} s" else "${ms / 1000.0} s"

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val setup by vm.setup.collectAsStateWithLifecycle()
    val config by vm.config.collectAsStateWithLifecycle()
    val online by vm.online.collectAsStateWithLifecycle()
    val server by vm.searchServer.collectAsStateWithLifecycle()
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    var editServer by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)
    ) {
        Text("Settings", Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)

        SectionTitle("Set up mock location")
        SetupSteps(setup)

        SectionTitle("Keep it running when the app is closed")
        BackgroundSteps(setup)

        SectionTitle("Simulation")
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Reported accuracy", style = MaterialTheme.typography.bodyLarge)
            Text(accuracyText(config.accuracyMeters), style = CoordinateStyle)
        }
        val index = ACCURACIES.indices.minBy { abs(ACCURACIES[it] - config.accuracyMeters) }
        Slider(
            value = index.toFloat(),
            onValueChange = { vm.setConfig(config.copy(accuracyMeters = ACCURACIES[it.roundToInt()])) },
            valueRange = 0f..ACCURACIES.lastIndex.toFloat(),
            steps = ACCURACIES.size - 2,
            modifier = Modifier.semantics {
                contentDescription = "Reported accuracy"
                stateDescription = accuracyText(config.accuracyMeters)
            },
        )
        Muted("How precise apps are told the location is. The point itself doesn't move.")

        Text("Send an update every", Modifier.padding(top = 18.dp, bottom = 8.dp), style = MaterialTheme.typography.bodyLarge)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            INTERVALS.forEachIndexed { i, ms ->
                SegmentedButton(
                    selected = config.intervalMs == ms,
                    onClick = { vm.setConfig(config.copy(intervalMs = ms)) },
                    shape = SegmentedButtonDefaults.itemShape(i, INTERVALS.size),
                    icon = {},
                ) { Text(intervalText(ms), maxLines = 1) }
            }
        }
        Toggle(
            "Cover all Android location providers",
            "Simulates the network and fused providers as well as GPS, so apps don't jump between real and simulated. Turn off to test GPS alone.",
            config.allProviders, Modifier.padding(top = 10.dp),
        ) { vm.setConfig(config.copy(allProviders = it)) }

        Toggle(
            "Keep updating while the screen is off",
            "Holds the processor awake while a simulation runs. Turn off to save battery; updates may then pause until the phone wakes.",
            config.keepAwake,
        ) { vm.setConfig(config.copy(keepAwake = it)) }

        SectionTitle("Privacy")
        Muted("Saved locations are stored only on this phone. There is no account, analytics, advertising or cloud backup. The app reads your real location only when you tap Use my current location.")
        Toggle(
            "Online maps and address search",
            "Uses OpenFreeMap and OpenStreetMap, which see your IP address and what you look up. Off means this app never goes online.",
            online == true, Modifier.padding(top = 8.dp), vm::setOnline,
        )
        if (online == true) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Search server", style = MaterialTheme.typography.bodyLarge)
                    Muted(server.removePrefix("https://"))
                }
                TextButton({ editServer = true }) { Text("Change") }
            }
        }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({
                MapLibre.getInstance(context)
                OfflineManager.getInstance(context).clearAmbientCache(object : OfflineManager.FileSourceCallback {
                    override fun onSuccess() = vm.mapCacheCleared(true)
                    override fun onError(message: String) = vm.mapCacheCleared(false)
                })
            }) { Text("Clear map cache") }
            OutlinedButton(
                { confirmDelete = true }, enabled = !profiles.isNullOrEmpty(),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            ) { Text("Delete all locations") }
        }

        SectionTitle("What this can't do")
        listOf(
            "Every simulated location is marked as a mock by Android. Apps can check for that, and some refuse to work.",
            "Your IP address doesn't change. Websites and apps can still place you by it.",
            "Your Wi-Fi and cell connections don't change. Apps and carriers can still locate you from them.",
            "Apps can also use your SIM country, time zone, language, account history or Bluetooth beacons.",
            "It doesn't hide your location from your carrier or from emergency services.",
        ).forEach { Muted(it, Modifier.padding(vertical = 4.dp)) }

        SectionTitle("About")
        Muted(
            "Location Switcher ${BuildConfig.VERSION_NAME}. Street maps: MapLibre, OpenFreeMap, © OpenMapTiles, data from OpenStreetMap. " +
                "Address search: Nominatim, © OpenStreetMap contributors. Offline map and cities: Natural Earth."
        )
    }

    if (confirmDelete) {
        val n = profiles.orEmpty().size
        ConfirmDialog(
            "Delete all saved locations?",
            "This stops any simulation and removes ${if (n == 1) "your 1 saved location" else "all $n saved locations"} from this phone. It can't be undone.",
            "Delete all", vm::deleteAllProfiles,
        ) { confirmDelete = false }
    }
    if (editServer) ServerDialog(server, vm::setSearchServer) { editServer = false }
}

@Composable
private fun Toggle(title: String, detail: String, checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    Row(
        modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Muted(detail)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun ServerDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val url = text.trim().trimEnd('/')
    val valid = Regex("""https://[^\s/?#]+(/[^\s?#]*)?""").matches(url)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search server") },
        text = {
            Column {
                Text("Any server that runs Nominatim works, including your own.")
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().padding(top = 12.dp), isError = !valid, singleLine = true,
                    supportingText = if (valid) null else { { Text("Must start with https://") } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
                )
                TextButton({ text = Geocoder.DEFAULT_SERVER }, Modifier.offsetStart()) { Text("Use the default") }
            }
        },
        confirmButton = { TextButton({ onSave(url); onDismiss() }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
