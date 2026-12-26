package ca.nfcvault.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.BuildConfig
import java.time.LocalDate

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    var confirmWipe by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let(vm::exportTo) }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importFrom) }
    fun launch(block: () -> Unit) = try {
        block()
    } catch (e: ActivityNotFoundException) {
        vm.say("This phone has no file picker.")
    }

    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Settings", style = MaterialTheme.typography.headlineLarge) }

        item { Heading("NFC") }
        item {
            Panel {
                LabelledValue("NFC chip", if (!nfc.hasNfc) "Not found" else if (nfc.enabled) "On" else "Off")
                LabelledValue("Card emulation", if (nfc.hasHce) "Supported" else "Not supported")
                if (nfc.hasNfc) TextButton({ context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text("Open NFC settings") }
            }
        }

        item { Heading("Backup") }
        item {
            Panel {
                Text(
                    "Saves every tag to a file you choose. The file isn't encrypted, so keep it somewhere private. Restoring adds to your tags and skips copies.",
                    style = MaterialTheme.typography.bodyMedium
                )
                Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(8.dp)) {
                    Button({ launch { export.launch("nfc-vault-${LocalDate.now()}.json") } }, enabled = !tags.isNullOrEmpty()) { Text("Back up") }
                    OutlinedButton({ launch { import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } }) { Text("Restore") }
                }
            }
        }

        item { Heading("Privacy") }
        item {
            Panel(padding = 4.dp) {
                Toggle("Share while locked", "Lets other phones read the selected tag when this phone is locked with the screen on.", settings.shareWhenLocked) { on -> vm.updateSettings { it.copy(shareWhenLocked = on) } }
                Toggle("Stop sharing when I leave the app", "Sharing turns off when you switch apps or turn off the screen.", settings.stopOnLeave) { on -> vm.updateSettings { it.copy(stopOnLeave = on) } }
                Toggle("Hide UIDs", "Keeps tag serial numbers off the screen.", settings.hideUids) { on -> vm.updateSettings { it.copy(hideUids = on) } }
                Toggle("Block screenshots", "Also hides the app in the recent apps view.", settings.blockScreenshots) { on -> vm.updateSettings { it.copy(blockScreenshots = on) } }
            }
        }
        item {
            Panel {
                Text("Tags stay on this phone. NFC Vault has no internet permission and no account.", style = MaterialTheme.typography.bodyMedium)
                TextButton({ confirmWipe = true }, enabled = !tags.isNullOrEmpty()) { Text("Delete all tags", color = MaterialTheme.colorScheme.error) }
            }
        }

        item { Heading("About") }
        item {
            Panel {
                LabelledValue("Version", BuildConfig.VERSION_NAME)
                Text("Only copy tags that you own or have permission to copy.", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    if (confirmWipe) ConfirmDialog(
        "Delete all tags?", "Every tag and category is removed from this phone. This can't be undone unless you have a backup.", "Delete all", { confirmWipe = false }
    ) { vm.deleteEverything() }
}

@Composable
private fun Toggle(title: String, body: String, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(12.dp),
    verticalAlignment = Alignment.CenterVertically
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.width(12.dp))
    Switch(checked, null)
}
