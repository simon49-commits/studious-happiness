package ca.nfcvault.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.RecordKind
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord
import ca.nfcvault.app.nfc.toHex

@Composable
fun DetailScreen(vm: AppViewModel, id: Long) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val emulation by vm.emulation.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    val tag = tags?.firstOrNull { it.id == id }
    Scaffold(topBar = { PageBar(tag?.name.orEmpty(), vm::back) { if (tag != null) TagMenu(vm, tag, categories) } }) { inner ->
        if (tag == null) return@Scaffold
        val sharing = emulation?.tagId == tag.id && emulation?.active == true
        val c = tag.compatibility
        Column(Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoilBadge(tag, 72.dp)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(tag.kind.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        listOfNotNull(tag.category, "Saved " + DateUtils.getRelativeTimeSpanString(tag.createdAt)).joinToString(", "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (c.canShare) {
                Button(
                    { if (sharing) vm.setSharing(false) else vm.selectProfile(tag, activate = true) },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = nfc.hasHce, shape = MaterialTheme.shapes.medium
                ) { Text(if (sharing) "Stop sharing" else "Share from this phone") }
                if (sharing) Text("Sharing now. Hold the other phone back to back with this one.", style = MaterialTheme.typography.bodyMedium)
            }
            Note(c.headline, c.explanation, if (c.canShare) NoteTone.INFO else NoteTone.WARNING)
            Heading(if (tag.records.size == 1) "1 record" else "${tag.records.size} records")
            RecordList(tag.records)
            Heading("Tag details")
            TagFacts(tag.uid, settings.hideUids, tag.kind, tag.techs, tag.maxSize, tag.writable, tag.details)
        }
    }
}

@Composable
fun RecordList(records: List<TagRecord>) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (records.isEmpty()) Text("Nothing was read from this tag.", style = MaterialTheme.typography.bodyLarge)
    records.forEach { RecordCard(it) }
}

@Composable
private fun RecordCard(record: TagRecord) {
    val context = LocalContext.current
    val decoded = remember(record) { NdefCodec.decode(record) }
    var showRaw by rememberSaveable { mutableStateOf(false) }
    Panel {
        Text(decoded.kind.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.tertiary)
        if (decoded.value.isNotEmpty()) SelectionContainer {
            Text(decoded.value.take(4000), Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodyLarge)
        }
        Text("${decoded.detail}, ${record.payload.size} bytes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showRaw) SelectionContainer {
            Text(rawText(record), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
        Row {
            if (decoded.kind == RecordKind.URL && decoded.value.isNotEmpty()) TextButton({ openLink(context, decoded.value) }) { Text("Open") }
            if (decoded.value.isNotEmpty()) TextButton({
                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("NFC record", decoded.value))
            }) { Text("Copy") }
            TextButton({ showRaw = !showRaw }) { Text(if (showRaw) "Hide raw data" else "Raw data") }
        }
    }
}

private fun rawText(r: TagRecord): String {
    val shown = r.payload.copyOf(minOf(r.payload.size, 1024))
    return buildString {
        append("TNF ").append(r.tnf).append("\nType ").append(r.type.toHex(" "))
        if (r.id.isNotEmpty()) append("\nID ").append(r.id.toHex(" "))
        append("\nPayload\n").append(shown.toHex(" "))
        if (shown.size < r.payload.size) append("\n(first 1024 of ${r.payload.size} bytes)")
    }
}

/** Opens a link only through a normal VIEW intent, so a tag can't launch arbitrary app components. */
private fun openLink(context: Context, link: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)).addCategory(Intent.CATEGORY_BROWSABLE))
    } catch (e: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app can open this link", android.widget.Toast.LENGTH_SHORT).show()
    } catch (e: RuntimeException) {
        android.widget.Toast.makeText(context, "This link can't be opened", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun TagFacts(uid: String, hideUid: Boolean, kind: TagKind, techs: List<String>, maxSize: Int?, writable: Boolean?, details: List<Pair<String, String>>) = Panel {
    LabelledValue("Tag type", kind.label)
    if (uid.isNotEmpty()) {
        LabelledValue("UID", if (hideUid) "Hidden in Settings" else uid, mono = !hideUid)
        // ISO 14443-3: a 4-byte UID starting with 08 is random and changes on every tap.
        if (uid.length == 11 && uid.startsWith("08")) Text("This UID is random and changes on every tap, which is normal for phones.", style = MaterialTheme.typography.bodySmall)
    }
    if (techs.isNotEmpty()) LabelledValue("Technologies", techs.joinToString(", "))
    if (maxSize != null) LabelledValue("NDEF capacity", "$maxSize bytes")
    if (writable != null) LabelledValue("Writable", if (writable) "Yes" else "No, read-only")
    details.forEach { (label, value) -> LabelledValue(label, value, mono = true) }
}
