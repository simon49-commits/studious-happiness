package ca.nfcvault.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.Page
import ca.nfcvault.app.nfc.Type4

@Composable
fun EmulatorScreen(vm: AppViewModel) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    val emulation by vm.emulation.collectAsStateWithLifecycle()
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    val (shareable, blocked) = tags.orEmpty().partition { it.compatibility.canShare }
    val selected = shareable.firstOrNull { it.id == emulation?.tagId }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Emulator", style = MaterialTheme.typography.headlineLarge) }
        if (nfc.hasProblem) item { NfcProblem(nfc) }
        item { SharePanel(vm, onChoose = null) }
        if (!nfc.routed) item {
            Note("Another app handles NDEF tags", "Keep NFC Vault open on screen while sharing, so Android picks it over the other app.", NoteTone.WARNING)
        }
        if (selected != null) item { Note(selected.compatibility.headline, selected.compatibility.explanation, NoteTone.INFO) }

        item { Heading("Choose a tag") }
        if (tags != null && shareable.isEmpty()) item {
            Panel {
                Text("No saved tag has content to share yet.", style = MaterialTheme.typography.bodyLarge)
                TextButton(vm::startScan) { Text("Scan a tag") }
                TextButton({ vm.open(Page.Edit(null)) }) { Text("Make a tag") }
            }
        }
        items(shareable, { it.id }) { tag ->
            TagListRow(tag, { vm.selectProfile(tag) }) { RadioButton(tag.id == selected?.id, { vm.selectProfile(tag) }) }
        }
        if (blocked.isNotEmpty()) {
            item { Heading("Can't be shared") }
            items(blocked, { it.id }) { tag -> TagListRow(tag, { vm.open(Page.Detail(tag.id)) }) }
        }

        item { Heading("How it works") }
        item {
            Panel {
                LabelledValue("Protocol", "NFC Forum Type 4 Tag over ISO-DEP (ISO 14443-4)")
                LabelledValue("Application ID", Type4.AID, mono = true)
                LabelledValue("Access", "Read-only. Other devices can't change your saved tag.")
                LabelledValue("Largest message", "${Type4.MAX_MESSAGE} bytes")
            }
        }
        item {
            Note(
                "What a phone can't copy",
                "Android only lets apps emulate ISO-DEP cards. It can't act as a Type 2, Type 5, FeliCa or MIFARE Classic tag, and it chooses its own UID. " +
                    "Readers that check the UID or the tag type, such as many door locks, won't accept the phone.",
                NoteTone.WARNING
            )
        }
    }
}
