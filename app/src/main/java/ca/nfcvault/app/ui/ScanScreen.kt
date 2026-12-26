package ca.nfcvault.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.ScanState
import ca.nfcvault.app.nfc.Compatibility
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.ScannedTag

@Composable
fun ScanScreen(vm: AppViewModel) {
    val state by vm.scan.collectAsStateWithLifecycle()
    val nfc by vm.nfc.collectAsStateWithLifecycle()
    Scaffold(topBar = { PageBar(if (state is ScanState.Found) "Tag found" else "Scan a tag", vm::back) }) { inner ->
        Column(Modifier.padding(inner).fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(16.dp), Arrangement.spacedBy(12.dp)) {
            if (!nfc.hasNfc || !nfc.enabled) NfcProblem(nfc)
            when (val s = state) {
                is ScanState.Found -> Found(vm, s.tag)
                else -> Waiting(s)
            }
        }
    }
}

@Composable
private fun ColumnScope.Waiting(state: ScanState) {
    Spacer(Modifier.height(48.dp))
    Box(Modifier.align(Alignment.CenterHorizontally).size(200.dp).background(Board, RoundedCornerShape(44.dp)), Alignment.Center) {
        Coil(4, Copper, Modifier.size(116.dp), pulsing = state !is ScanState.Failed)
    }
    Spacer(Modifier.height(20.dp))
    Text(
        if (state == ScanState.Reading) "Reading. Keep still" else "Hold a tag to the back of the phone",
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center
    )
    if (state is ScanState.Failed) Note("That didn't work", state.message, NoteTone.ERROR)
    else Text(
        "The antenna is near the top, around the camera. To read another phone, place them back to back and wait a second or two.",
        Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun Found(vm: AppViewModel, tag: ScannedTag) {
    val categories by vm.categories.collectAsStateWithLifecycle()
    val saved by vm.tags.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf(suggestName(tag)) }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    val duplicate = saved?.firstOrNull { it.uid.isNotEmpty() && it.uid == tag.uid && it.records == tag.records }

    tag.warning?.let { Note("Nothing readable", it, NoteTone.WARNING) }
    if (duplicate != null) Note("Already saved", "You saved this tag as ${duplicate.name}.", NoteTone.INFO)
    if (tag.records.isNotEmpty()) {
        Heading("Content")
        RecordList(tag.records)
        val c = Compatibility.check(tag.kind, tag.records)
        Note(c.headline, c.explanation, if (c.canShare) NoteTone.INFO else NoteTone.WARNING)
    }
    Heading("Save it")
    Panel {
        OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true)
        Spacer(Modifier.height(8.dp))
        Text("Category", style = MaterialTheme.typography.titleSmall)
        CategoryPicker(categories, categoryId, { categoryId = it }) { n -> vm.createCategory(n) { categoryId = it } }
        Button({ vm.saveScan(tag, name, categoryId) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = name.isNotBlank(), shape = MaterialTheme.shapes.medium) {
            Text("Save tag")
        }
        TextButton(vm::scanAgain, Modifier.fillMaxWidth()) { Text("Scan a different tag") }
    }
    Heading("Tag details")
    TagFacts(tag.uid, settings.hideUids, tag.kind, tag.techs, tag.maxSize, tag.writable, tag.details)
}

private fun suggestName(tag: ScannedTag): String {
    val first = tag.records.map(NdefCodec::decode).firstOrNull { it.value.isNotBlank() }
    return first?.value?.lineSequence()?.first()?.removePrefix("https://")?.removePrefix("http://")?.removePrefix("www.")?.trimEnd('/')?.take(40)
        ?: tag.kind.label
}
