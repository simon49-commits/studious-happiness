package ca.locationswitcher.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.data.Profile
import ca.locationswitcher.app.geo.Cities

@Composable
fun SavedScreen(vm: MainViewModel) {
    val profiles by vm.profiles.collectAsStateWithLifecycle()
    val target by vm.target.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val all = profiles.orEmpty()
    val shown = remember(all, query) {
        val q = Cities.fold(query)
        if (q.isEmpty()) all else all.filter { q in Cities.fold("${it.name} ${it.address.orEmpty()} ${it.point.format()}") }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Text("Saved locations", Modifier.padding(horizontal = 20.dp, vertical = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
            if (all.isNotEmpty()) {
                OutlinedTextField(
                    query, { query = it },
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    placeholder = { Text("Search saved locations") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Filled.Close, "Clear search") } },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                )
            }
            if (profiles != null && shown.isEmpty()) {
                Muted(
                    if (all.isEmpty()) "Nothing saved yet. Add a location here, or drop a pin on the map and save it. They stay on this phone."
                    else "No saved location matches \"$query\".",
                    Modifier.padding(20.dp),
                )
            }
            // Bottom space keeps the last row clear of the Add button.
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp)) {
                items(shown, key = { it.id }) { p ->
                    ProfileRow(p, p.id == target?.profileId, { vm.select(p) }, { vm.edit(p) }, { vm.showOnMap(p) }, { vm.delete(p) })
                    HorizontalDivider(Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = { vm.newDraft() },
            modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            // The button hides its text from screen readers, so the icon carries the label.
            icon = { Icon(Icons.Filled.Add, "Add location") },
            text = { Text("Add location") },
        )
    }
}

@Composable
private fun ProfileRow(p: Profile, current: Boolean, onSelect: () -> Unit, onEdit: () -> Unit, onMap: () -> Unit, onDelete: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Switch to ${p.name}", onClick = onSelect).padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Muted(p.point.format())
            p.address?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (current) Text("Selected", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            else Text(p.usedText(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, "More for ${p.name}") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text("Edit") }, { menu = false; onEdit() })
                DropdownMenuItem({ Text("Show on map") }, { menu = false; onMap() })
                DropdownMenuItem({ Text("Delete", color = MaterialTheme.colorScheme.error) }, { menu = false; onDelete() })
            }
        }
    }
}
