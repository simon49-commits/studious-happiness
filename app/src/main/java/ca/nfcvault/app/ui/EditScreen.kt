package ca.nfcvault.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.RecordKind
import ca.nfcvault.app.nfc.TagRecord

/** A record being edited. Records that aren't text or links keep their exact original bytes. */
private class Draft(val original: TagRecord?, val kind: RecordKind, initial: String) {
    var value by mutableStateOf(initial)
    private val initialValue = initial
    val editable = kind == RecordKind.TEXT || kind == RecordKind.URL

    val valid get() = !editable || value.isNotBlank() || (original != null && value == initialValue)

    fun build(): TagRecord = when {
        original != null && (!editable || value == initialValue) -> original
        kind == RecordKind.TEXT -> NdefCodec.text(value, original?.let(NdefCodec::textLanguage) ?: "en")
        else -> NdefCodec.uri(value.trim().let { if (SCHEME.containsMatchIn(it)) it else "https://$it" })
    }

    private companion object { val SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*:(?![0-9]+(/|$))") }
}

@Composable
fun EditScreen(vm: AppViewModel, id: Long?) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val tag = if (id == null) null else tags?.firstOrNull { it.id == id } ?: return
    var name by remember { mutableStateOf(tag?.name.orEmpty()) }
    var categoryId by remember { mutableStateOf(tag?.categoryId) }
    val drafts = remember {
        mutableStateListOf<Draft>().apply {
            tag?.records?.forEach { r -> NdefCodec.decode(r).let { add(Draft(r, it.kind, it.value)) } }
            if (tag == null) add(Draft(null, RecordKind.URL, ""))
        }
    }
    val complete = name.isNotBlank() && drafts.all { it.valid } && (tag != null || drafts.isNotEmpty())

    Scaffold(topBar = { PageBar(if (tag == null) "Make a tag" else "Edit tag", vm::back) }) { inner ->
        Column(Modifier.padding(inner).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
            Heading("Records")
            if (tag != null && tag.uid.isNotEmpty()) Text(
                "Editing changes the saved copy only. The physical tag stays as it is.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            drafts.forEach { d ->
                key(d) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (d.editable) OutlinedTextField(
                            d.value, { d.value = it.take(30_000) }, Modifier.weight(1f), label = { Text(d.kind.label) },
                            singleLine = d.kind == RecordKind.URL,
                            keyboardOptions = if (d.kind == RecordKind.URL) KeyboardOptions(keyboardType = KeyboardType.Uri) else KeyboardOptions.Default
                        ) else Column(Modifier.weight(1f)) {
                            Text(d.kind.label, style = MaterialTheme.typography.titleSmall)
                            Text("${d.value.take(120)}\nThis record type is kept as it is.", style = MaterialTheme.typography.bodyMedium)
                        }
                        IconButton({ drafts.remove(d) }) { Icon(Icons.Filled.Delete, "Remove this record") }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ drafts.add(Draft(null, RecordKind.URL, "")) }) { Text("Add link") }
                OutlinedButton({ drafts.add(Draft(null, RecordKind.TEXT, "")) }) { Text("Add text") }
            }
            Heading("Category")
            Panel(padding = 8.dp) { CategoryPicker(categories, categoryId, { categoryId = it }) { n -> vm.createCategory(n) { categoryId = it } } }
            Button(
                { vm.saveEdit(id, name, categoryId, drafts.map { it.build() }) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                enabled = complete, shape = MaterialTheme.shapes.medium
            ) { Text(if (tag == null) "Save tag" else "Save changes") }
        }
    }
}
