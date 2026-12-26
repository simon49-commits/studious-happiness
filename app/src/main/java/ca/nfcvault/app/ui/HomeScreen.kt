package ca.nfcvault.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.NfcStatus
import ca.nfcvault.app.Page
import ca.nfcvault.app.R
import ca.nfcvault.app.Tab
import ca.nfcvault.app.nfc.EmulationState
import ca.nfcvault.app.nfc.LinkState
import ca.nfcvault.app.nfc.LinkStatus

@Composable
fun HomeScreen(vm: AppViewModel) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("NFC Vault", style = MaterialTheme.typography.headlineLarge) }
        if (nfc.hasProblem) item { NfcProblem(nfc) }
        item { SharePanel(vm, onChoose = { vm.tab.value = Tab.EMULATOR }) }
        item {
            Button(vm::startScan, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = nfc.hasNfc, shape = MaterialTheme.shapes.medium) {
                Icon(painterResource(R.drawable.ic_waves), null)
                Spacer(Modifier.width(8.dp))
                Text("Scan a tag")
            }
        }
        val recent = tags.orEmpty().take(5)
        item {
            Heading("Recently saved") {
                if (tags.orEmpty().size > recent.size) TextButton({ vm.tab.value = Tab.TAGS }) { Text("See all") }
            }
        }
        if (tags != null && recent.isEmpty()) item {
            Panel {
                Text("Your saved tags appear here. Scan a tag, or make one yourself to try sharing.", style = MaterialTheme.typography.bodyLarge)
                TextButton({ vm.open(Page.Edit(null)) }) { Text("Make a tag") }
            }
        }
        items(recent, { it.id }) { TagListRow(it, { vm.open(Page.Detail(it.id)) }) }
    }
}

/** Shown only when something about NFC stops the app from working. */
@Composable
fun NfcProblem(nfc: NfcStatus) {
    val context = LocalContext.current
    when {
        !nfc.hasNfc -> Note("This phone has no NFC", "You can still look at saved tags and backups, but scanning and sharing need an NFC chip.", NoteTone.ERROR)
        !nfc.enabled -> Note("NFC is off", "Turn it on to scan and share tags.", NoteTone.WARNING) {
            TextButton({ context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }, contentPadding = PaddingValues(0.dp)) {
                Text("Open NFC settings", color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
        }
        !nfc.hasHce -> Note("Sharing isn't supported", "This phone can scan tags but can't emulate them.", NoteTone.WARNING)
    }
}

fun statusText(emulation: EmulationState?, link: LinkState, nfc: NfcStatus): String = when {
    emulation == null -> "No tag selected"
    !emulation.active -> "Sharing is off"
    !nfc.enabled -> "Waiting for NFC to be turned on"
    link.status == LinkStatus.CONNECTED -> "A reader is connected"
    link.status == LinkStatus.BLOCKED_BY_LOCK -> "Blocked because the phone was locked"
    link.status == LinkStatus.DELIVERED -> if (link.deliveries == 1) "Sent once" else "Sent ${link.deliveries} times"
    else -> "Ready. Hold the phones back to back"
}

/** The selected profile and the start/stop control. Used on Home and Emulator. */
@Composable
fun SharePanel(vm: AppViewModel, onChoose: (() -> Unit)?) {
    val emulation by vm.emulation.collectAsStateWithLifecycle()
    val link by vm.link.collectAsStateWithLifecycle()
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val current = emulation
    val active = current?.active == true
    val tag = tags?.firstOrNull { it.id == current?.tagId }

    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = Board, contentColor = OnBoard) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp)) {
                    Text(if (active) "Sharing now" else if (current != null) "Selected tag" else "Nothing selected", style = MaterialTheme.typography.bodyMedium, color = OnBoardMuted)
                    Text(
                        current?.tagName ?: "Choose a tag to share",
                        style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (current != null) Text(
                        statusText(current, link, nfc), style = MaterialTheme.typography.bodyMedium, color = if (active) Copper else OnBoardMuted,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }
                Spacer(Modifier.width(20.dp))
                Coil(tag?.coilSeed ?: 5, if (active) Copper else OnBoardMuted, Modifier.padding(8.dp).size(76.dp), pulsing = active)
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val copper = ButtonDefaults.buttonColors(containerColor = Copper, contentColor = BoardDeep)
                if (current != null) Button({ vm.setSharing(!active) }, Modifier.heightIn(min = 48.dp), colors = copper, shape = MaterialTheme.shapes.medium) {
                    Text(if (active) "Stop sharing" else "Start sharing")
                }
                if (onChoose != null) {
                    if (current == null) Button(onChoose, Modifier.heightIn(min = 48.dp), colors = copper, shape = MaterialTheme.shapes.medium) { Text("Choose a tag") }
                    else TextButton(onChoose, Modifier.heightIn(min = 48.dp)) { Text("Change tag", color = OnBoard) }
                }
            }
        }
    }
}
