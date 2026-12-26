package ca.nfcvault.app.data

import androidx.room.withTransaction
import ca.nfcvault.app.nfc.EmulationStore
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class TagRepository(private val db: VaultDatabase, private val emulation: EmulationStore) {
    private val dao = db.dao()

    val tags: Flow<List<SavedTag>> = dao.observeTags().map { rows -> rows.map { it.toDomain() } }
    val categories: Flow<List<CategoryEntity>> = dao.observeCategories()

    suspend fun save(tag: SavedTag): Long = db.withTransaction { insert(tag) }

    /** Changes a saved tag. If it is the selected profile, the shared content is updated too. */
    suspend fun update(id: Long, name: String, categoryId: Long?, records: List<TagRecord>) {
        db.withTransaction {
            val row = dao.tag(id) ?: return@withTransaction
            dao.updateTag(row.tag.copy(name = name, categoryId = categoryId, updatedAt = System.currentTimeMillis()))
            dao.deleteRecords(id)
            dao.insertRecords(records.toEntities(id))
        }
        val selected = emulation.state.value ?: return
        val saved = dao.tag(id)?.toDomain() ?: return
        if (selected.tagId == id) {
            if (saved.compatibility.canShare) emulation.select(id, saved.name, NdefCodec.encode(saved.records), selected.active)
            else emulation.clear()
        }
    }

    suspend fun delete(id: Long) {
        dao.deleteTag(id)
        if (emulation.state.value?.tagId == id) emulation.clear()
    }

    suspend fun deleteEverything() {
        emulation.clear()
        db.withTransaction {
            dao.deleteAllTags()
            dao.deleteAllCategories()
        }
    }

    /** Returns the id of the category with this name, creating it if needed. */
    suspend fun categoryId(name: String): Long {
        val clean = name.trim()
        dao.categoryByName(clean)?.let { return it.id }
        val id = dao.insertCategory(CategoryEntity(name = clean))
        return if (id > 0) id else dao.categoryByName(clean)!!.id
    }

    suspend fun deleteCategory(id: Long) = dao.deleteCategory(id)

    suspend fun export(categoryNames: List<String>): String = BackupCodec.export(dao.allTags().map { it.toDomain() }, categoryNames)

    /** Adds the tags in a backup, skipping any already saved. Returns how many were added and skipped. */
    suspend fun import(json: String): Pair<Int, Int> {
        val (tags, categories) = BackupCodec.import(json)
        var added = 0
        db.withTransaction {
            categories.forEach { categoryId(it) }
            val existing = dao.allTags().map { it.toDomain() }.map { Triple(it.name, it.uid, it.records) }.toMutableSet()
            // Oldest first, so ids keep the same order as creation dates.
            tags.sortedBy { it.createdAt }.forEach { t ->
                if (existing.add(Triple(t.name, t.uid, t.records))) {
                    insert(t.copy(categoryId = t.category?.let { categoryId(it) }))
                    added++
                }
            }
        }
        return added to tags.size - added
    }

    private suspend fun insert(t: SavedTag): Long {
        val id = dao.insertTag(
            TagEntity(
                name = t.name, uid = t.uid, kind = t.kind.name, techs = t.techs.joinToString(","),
                details = t.details.joinToString("\n") { "${it.first.oneLine()}\t${it.second.oneLine()}" },
                maxSize = t.maxSize, writable = t.writable, categoryId = t.categoryId,
                createdAt = t.createdAt, updatedAt = t.updatedAt
            )
        )
        dao.insertRecords(t.records.toEntities(id))
        return id
    }

    private fun String.oneLine() = replace('\t', ' ').replace('\n', ' ')

    private fun List<TagRecord>.toEntities(tagId: Long) =
        mapIndexed { i, r -> RecordEntity(tagId = tagId, position = i, tnf = r.tnf, type = r.type, recordId = r.id, payload = r.payload) }

    private fun TagRow.toDomain() = SavedTag(
        id = tag.id, name = tag.name, uid = tag.uid, kind = TagKind.of(tag.kind),
        techs = tag.techs.split(',').filter { it.isNotEmpty() },
        details = tag.details.lines().filter { '\t' in it }.map { it.substringBefore('\t') to it.substringAfter('\t') },
        maxSize = tag.maxSize, writable = tag.writable, category = category?.name, categoryId = tag.categoryId,
        records = records.sortedBy { it.position }.map { TagRecord(it.tnf, it.type, it.recordId, it.payload) },
        createdAt = tag.createdAt, updatedAt = tag.updatedAt
    )
}
