package ca.nfcvault.app.data

import ca.nfcvault.app.nfc.Compatibility
import ca.nfcvault.app.nfc.DecodedRecord
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord

data class SavedTag(
    val id: Long,
    val name: String,
    val uid: String,
    val kind: TagKind,
    val techs: List<String>,
    val details: List<Pair<String, String>>,
    val maxSize: Int?,
    val writable: Boolean?,
    val category: String?,
    val categoryId: Long?,
    val records: List<TagRecord>,
    val createdAt: Long,
    val updatedAt: Long
) {
    val decoded: List<DecodedRecord> by lazy { records.map(NdefCodec::decode) }
    val compatibility: Compatibility by lazy { Compatibility.check(kind, records) }

    /** One line describing the content, for lists. */
    val summary: String by lazy {
        val first = decoded.firstOrNull { it.value.isNotBlank() }
        when {
            first == null -> "No readable content"
            records.size == 1 -> first.value.lineSequence().first()
            else -> "${records.size} records: ${first.value.lineSequence().first()}"
        }
    }

    fun matches(query: String): Boolean {
        val q = query.trim()
        return q.isEmpty() || name.contains(q, true) || uid.contains(q, true) || kind.label.contains(q, true) ||
            category?.contains(q, true) == true || decoded.any { it.value.contains(q, true) }
    }
}
