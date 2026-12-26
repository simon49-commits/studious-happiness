package ca.nfcvault.app

import android.app.Application
import android.net.Uri
import android.nfc.Tag
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ca.nfcvault.app.data.BackupException
import ca.nfcvault.app.data.CategoryEntity
import ca.nfcvault.app.data.SavedTag
import ca.nfcvault.app.data.Settings
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.ScanException
import ca.nfcvault.app.nfc.ScannedTag
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagReader
import ca.nfcvault.app.nfc.TagRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

enum class Tab { HOME, TAGS, EMULATOR, SETTINGS }

/** Full-screen pages that open over the tabs. */
sealed interface Page {
    data object Scan : Page
    data class Detail(val id: Long) : Page
    /** [id] is null when making a new tag. */
    data class Edit(val id: Long?) : Page
}

sealed interface ScanState {
    data object Waiting : ScanState
    data object Reading : ScanState
    data class Failed(val message: String) : ScanState
    data class Found(val tag: ScannedTag) : ScanState
}

data class NfcStatus(val hasNfc: Boolean = true, val enabled: Boolean = true, val hasHce: Boolean = true, val routed: Boolean = true) {
    val hasProblem get() = !hasNfc || !enabled || !hasHce
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val vault = app as VaultApp
    private val repo = vault.repository
    private val emulationStore = vault.emulation

    /** Null until the database has loaded. */
    val tags = repo.tags.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val categories = repo.categories.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList<CategoryEntity>())
    val emulation = emulationStore.state
    val link = emulationStore.link
    val settings = vault.settings.flow

    val tab = MutableStateFlow(Tab.HOME)
    val pages = MutableStateFlow<List<Page>>(emptyList())
    val scan = MutableStateFlow<ScanState>(ScanState.Waiting)
    val nfc = MutableStateFlow(NfcStatus())

    private val messageChannel = Channel<String>(Channel.BUFFERED)
    val messages = messageChannel.receiveAsFlow()
    fun say(text: String) { messageChannel.trySend(text) }

    // ---- navigation ----

    fun open(page: Page) { pages.value += page }
    fun back() { pages.value = pages.value.dropLast(1) }
    fun startScan() {
        scan.value = ScanState.Waiting
        open(Page.Scan)
    }

    // ---- scanning ----

    /** Runs on an NFC binder thread. */
    fun onTagDiscovered(tag: Tag) {
        val now = scan.value
        val ready = now is ScanState.Waiting || now is ScanState.Failed
        if (!ready || !scan.compareAndSet(now, ScanState.Reading)) return
        scan.value = try {
            ScanState.Found(TagReader.read(tag))
        } catch (e: ScanException) {
            ScanState.Failed(e.message!!)
        } catch (e: RuntimeException) {
            ScanState.Failed("This tag couldn't be read. Try holding it in a slightly different spot.")
        }
    }

    fun scanAgain() { scan.value = ScanState.Waiting }

    fun saveScan(tag: ScannedTag, name: String, categoryId: Long?) = viewModelScope.launch {
        val now = System.currentTimeMillis()
        val id = repo.save(
            SavedTag(
                0, name.trim(), tag.uid, tag.kind, tag.techs, tag.details, tag.maxSize, tag.writable,
                null, categoryId, tag.records, now, now
            )
        )
        pages.value = listOf(Page.Detail(id))
        say("Tag saved")
    }

    // ---- library ----

    fun saveEdit(id: Long?, name: String, categoryId: Long?, records: List<TagRecord>) = viewModelScope.launch {
        if (id == null) {
            val now = System.currentTimeMillis()
            val newId = repo.save(
                SavedTag(0, name.trim(), "", TagKind.CREATED, emptyList(), emptyList(), null, null, null, categoryId, records, now, now)
            )
            pages.value = listOf(Page.Detail(newId))
        } else {
            repo.update(id, name.trim(), categoryId, records)
            back()
        }
        say(if (id == null) "Tag saved" else "Changes saved")
    }

    fun rename(tag: SavedTag, name: String) = viewModelScope.launch { repo.update(tag.id, name.trim(), tag.categoryId, tag.records) }
    fun move(tag: SavedTag, categoryId: Long?) = viewModelScope.launch { repo.update(tag.id, tag.name, categoryId, tag.records) }

    fun delete(tag: SavedTag) = viewModelScope.launch {
        pages.value = emptyList()
        repo.delete(tag.id)
        say("${tag.name} deleted")
    }

    fun createCategory(name: String, then: (Long) -> Unit = {}) = viewModelScope.launch { then(repo.categoryId(name)) }
    fun deleteCategory(id: Long) = viewModelScope.launch { repo.deleteCategory(id) }

    // ---- emulation ----

    fun selectProfile(tag: SavedTag, activate: Boolean = emulation.value?.active == true) {
        if (!tag.compatibility.canShare) return say(tag.compatibility.explanation)
        emulationStore.select(tag.id, tag.name, NdefCodec.encode(tag.records), activate && nfc.value.hasHce)
    }

    fun setSharing(on: Boolean) {
        if (on && !nfc.value.hasHce) return say("This phone doesn't support card emulation.")
        emulationStore.setActive(on)
        if (on && !nfc.value.enabled) say("Turn on NFC so other phones can read the tag.")
    }

    // ---- settings ----

    fun updateSettings(change: (Settings) -> Settings) = vault.settings.update(change)

    fun deleteEverything() = viewModelScope.launch {
        repo.deleteEverything()
        say("All tags deleted")
    }

    fun exportTo(uri: Uri) = viewModelScope.launch {
        val ok = try {
            val json = repo.export(categories.value.map { it.name })
            withContext(Dispatchers.IO) {
                // "wt" clears the old contents when an existing file is replaced.
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
                out.use { it.write(json.toByteArray()) }
            }
            true
        } catch (e: IOException) { false } catch (e: SecurityException) { false }
        say(if (ok) "Backup saved" else "The backup couldn't be written there. Try another folder.")
    }

    fun importFrom(uri: Uri) = viewModelScope.launch {
        val text = try {
            val json = withContext(Dispatchers.IO) {
                val input = getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException()
                val bytes = input.use { it.readNBytes(MAX_BACKUP + 1) }
                if (bytes.size > MAX_BACKUP) throw BackupException("That file is too large to be an NFC Vault backup.")
                String(bytes)
            }
            val (added, skipped) = repo.import(json)
            "$added tags restored" + if (skipped > 0) ", $skipped already saved" else ""
        } catch (e: BackupException) {
            e.message!!
        } catch (e: IOException) {
            "That file couldn't be opened."
        } catch (e: SecurityException) {
            "That file couldn't be opened."
        }
        say(text)
    }

    private companion object { const val MAX_BACKUP = 32 * 1024 * 1024 }
}
