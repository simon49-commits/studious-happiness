package ca.nfcvault.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.Page
import ca.nfcvault.app.data.CategoryEntity
import ca.nfcvault.app.data.SavedTag

@Composable
fun TagsScreen(vm: AppViewModel) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf<Long?>(null) }
    var shareableOnly by rememberSaveable { mutableStateOf(false) }
    var managing by rememberSaveable { mutableStateOf(false) }

    val all = tags.orEmpty()
    val filterCategory = categoryId?.takeIf { id -> categories.any { it.id == id } }
    val shown = all.filter {
        it.matches(query) && (filterCategory == null || it.categoryId == filterCategory) && (!shareableOnly || it.compatibility.canShare)
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("My Tags", Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
            TextButton({ managing = true }) { Text("Categories") }
            IconButton({ vm.open(Page.Edit(null)) }) { Icon(Icons.Filled.Add, "Make a tag") }
        }
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), singleLine = true,
            placeholder = { Text("Search names, links, text or UID") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Filled.Clear, "Clear search") } },
            shape = MaterialTheme.shapes.medium
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), Arrangement.spacedBy(8.dp)) {
            FilterChip(shareableOnly, { shareableOnly = !shareableOnly }, { Text("Can be shared") })
            categories.forEach { c ->
                FilterChip(filterCategory == c.id, { categoryId = if (filterCategory == c.id) null else c.id }, { Text(c.name) })
            }
        }
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (tags != null && shown.isEmpty()) item {
                Panel {
                    if (all.isEmpty()) {
                        Text("No saved tags yet.", style = MaterialTheme.typography.bodyLarge)
                        TextButton(vm::startScan) { Text("Scan a tag") }
                    } else {
                        Text("No tags match your search and filters.", style = MaterialTheme.typography.bodyLarge)
                        TextButton({ query = ""; categoryId = null; shareableOnly = false }) { Text("Show all tags") }
                    }
                }
            }
            items(shown, { it.id }) { tag -> TagListRow(tag, { vm.open(Page.Detail(tag.id)) }) { TagMenu(vm, tag, categories) } }
        }
    }
    if (managing) CategoriesDialog(categories, vm) { managing = false }
}

/** Rename, move, edit and delete. Shared by the list and the detail page. */
@Composable
fun TagMenu(vm: AppViewModel, tag: SavedTag, categories: List<CategoryEntity>) {
    var open by remember { mutableStateOf(false) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, "Options for ${tag.name}") }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem({ Text("Rename") }, { open = false; dialog = "rename" })
            DropdownMenuItem({ Text("Move to category") }, { open = false; dialog = "move" })
            DropdownMenuItem({ Text("Edit content") }, { open = false; vm.open(Page.Edit(tag.id)) })
            DropdownMenuItem({ Text("Delete") }, { open = false; dialog = "delete" })
        }
    }
    when (dialog) {
        "rename" -> NameDialog("Rename tag", tag.name, "Rename", { dialog = null }) { vm.rename(tag, it) }
        "delete" -> ConfirmDialog(
            "Delete ${tag.name}?", "Its saved content is removed from this phone. The physical tag isn't affected.", "Delete", { dialog = null }
        ) { vm.delete(tag) }
        "move" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Move to category") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CategoryPicker(categories, tag.categoryId, { vm.move(tag, it); dialog = null }) { name ->
                        vm.createCategory(name) { vm.move(tag, it) }
                        dialog = null
                    }
                }
            },
            confirmButton = { TextButton({ dialog = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun CategoriesDialog(categories: List<CategoryEntity>, vm: AppViewModel, onDismiss: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Categories") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (categories.isEmpty()) Text("Group tags by place or purpose, such as Home or Work.")
                else Text("Deleting a category keeps its tags.", style = MaterialTheme.typography.bodyMedium)
                categories.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        IconButton({ vm.deleteCategory(c.id) }) { Icon(Icons.Filled.Delete, "Delete ${c.name}") }
                    }
                }
                TextButton({ adding = true }) { Text("New category") }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } }
    )
    if (adding) NameDialog("New category", "", "Create", { adding = false }) { vm.createCategory(it) }
}
