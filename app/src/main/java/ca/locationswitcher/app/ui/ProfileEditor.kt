package ca.locationswitcher.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.locationswitcher.app.Draft
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.R
import ca.locationswitcher.app.geo.CoordinateParser
import ca.locationswitcher.app.geo.LatLon

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditor(vm: MainViewModel, draft: Draft) {
    val online by vm.online.collectAsStateWithLifecycle()
    val locating by vm.locating.collectAsStateWithLifecycle()
    val note by vm.draftNote.collectAsStateWithLifecycle()
    val locate = rememberLocate(onAllowed = { vm.useCurrentLocation(true) }, onDenied = { vm.locationDenied(true) })
    val latError = numberError(draft.latitude, 90, LatLon::isValidLatitude)
    val lonError = numberError(draft.longitude, 180, LatLon::isValidLongitude)

    // Pasting "49.89, -97.13" into either box fills in both.
    fun change(text: String, old: String, single: (String) -> Draft) {
        // Only a paste adds several characters at once. Splitting while someone types would cut the number short.
        val both = if (text.length > old.length + 1) CoordinateParser.parse(text) else null
        vm.changeDraft(if (both != null) draft.at(both) else single(text))
    }

    ModalBottomSheet(vm::closeDraft, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding()
                .padding(horizontal = 20.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(if (draft.id == null) "Add location" else "Edit location", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                draft.name, { vm.changeDraft(draft.copy(name = it.take(60))) },
                Modifier.fillMaxWidth().testTag("name"), label = { Text("Name") }, placeholder = { Text("Location 1") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            )
            OutlinedButton(locate, Modifier.fillMaxWidth(), enabled = !locating) {
                if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Icon(painterResource(R.drawable.ic_locate), null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (locating) "Finding your location" else "Use my current location")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CoordinateField("Latitude", draft.latitude, latError, Modifier.weight(1f).testTag("latitude")) { t -> change(t, draft.latitude) { draft.copy(latitude = it) } }
                CoordinateField("Longitude", draft.longitude, lonError, Modifier.weight(1f).testTag("longitude")) { t -> change(t, draft.longitude) { draft.copy(longitude = it) } }
            }
            note?.let { Muted(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.testTag("note")) }
            OutlinedTextField(
                draft.address, { vm.changeDraft(draft.copy(address = it.take(300))) },
                Modifier.fillMaxWidth(), label = { Text("Address (optional)") }, maxLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
            )
            Row {
                TextButton(vm::pickOnMap, Modifier.offsetStart()) { Text("Pick on map") }
                if (online == true) TextButton(vm::lookUpDraftAddress, enabled = draft.point != null) { Text("Look up address") }
            }
            Button(vm::saveDraft, Modifier.fillMaxWidth(), enabled = draft.point != null) { Text(if (draft.id == null) "Save location" else "Save changes") }
        }
    }
}

@Composable
private fun CoordinateField(label: String, value: String, error: String?, modifier: Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value, onChange, modifier, label = { Text(label) }, singleLine = true, textStyle = CoordinateStyle,
    isError = error != null, supportingText = error?.let { { Text(it) } },
    // Not the number pad: many keyboards leave out the minus sign, and western longitudes need it.
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false, imeAction = ImeAction.Next),
)

private fun numberError(text: String, limit: Int, valid: (Double) -> Boolean): String? {
    val t = text.trim()
    if (t.isEmpty() || t == "-") return null
    val v = t.replace(',', '.').toDoubleOrNull()
    return if (v != null && valid(v)) null else "Use -$limit to $limit"
}
