package ca.nfcvault.app.data

import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.Base64

class BackupException(message: String) : Exception(message)

/** Reads and writes the JSON backup file. */
object BackupCodec {
    private const val FORMAT = "nfc-vault-backup"
    private const val VERSION = 1
    private const val MAX_TAGS = 10_000
    private const val MAX_TAG_BYTES = 512 * 1024

    fun export(tags: List<SavedTag>, categories: List<String>): String = JSONObject()
        .put("format", FORMAT).put("version", VERSION)
        .put("categories", JSONArray(categories))
        .put("tags", JSONArray().apply { tags.forEach { put(tagToJson(it)) } })
        .toString(2)

    private fun tagToJson(t: SavedTag) = JSONObject()
        .put("name", t.name).put("uid", t.uid).put("kind", t.kind.name)
        .put("techs", JSONArray(t.techs))
        .put("details", JSONArray().apply { t.details.forEach { put(JSONArray(listOf(it.first, it.second))) } })
        .put("maxSize", t.maxSize ?: JSONObject.NULL).put("writable", t.writable ?: JSONObject.NULL)
        .put("category", t.category ?: JSONObject.NULL)
        .put("createdAt", t.createdAt).put("updatedAt", t.updatedAt)
        .put("records", JSONArray().apply {
            t.records.forEach {
                put(JSONObject().put("tnf", it.tnf).put("type", b64(it.type)).put("id", b64(it.id)).put("payload", b64(it.payload)))
            }
        })

    /** Checks the whole file before returning, so a bad backup never leaves a half-finished import. */
    fun import(json: String): Pair<List<SavedTag>, List<String>> {
        try {
            val root = JSONObject(json)
            if (root.optString("format") != FORMAT) throw BackupException("This file isn't an NFC Vault backup.")
            if (root.getInt("version") > VERSION) throw BackupException("This backup was made by a newer version of NFC Vault. Update the app first.")
            val tags = root.getJSONArray("tags")
            if (tags.length() > MAX_TAGS) throw BackupException("This backup has too many tags.")
            val cats = root.optJSONArray("categories") ?: JSONArray()
            return List(tags.length()) { tagFromJson(tags.getJSONObject(it)) } to
                List(cats.length()) { cats.getString(it).trim() }.filter { it.isNotEmpty() }
        } catch (e: JSONException) {
            throw BackupException("This backup file is damaged or incomplete.")
        } catch (e: IllegalArgumentException) {
            throw BackupException("This backup file is damaged or incomplete.")
        }
    }

    private fun tagFromJson(o: JSONObject): SavedTag {
        val r = o.getJSONArray("records")
        val records = List(r.length()) {
            val x = r.getJSONObject(it)
            val rec = TagRecord(x.getInt("tnf"), unb64(x.getString("type")), unb64(x.getString("id")), unb64(x.getString("payload")))
            require(rec.tnf in 0..5 && rec.type.size <= 255 && rec.id.size <= 255)
            rec
        }
        require(records.sumOf { it.payload.size } <= MAX_TAG_BYTES)
        val techs = o.getJSONArray("techs")
        val details = o.getJSONArray("details")
        val created = o.getLong("createdAt")
        return SavedTag(
            id = 0, name = o.getString("name").trim().ifEmpty { "Unnamed tag" }, uid = o.getString("uid"),
            kind = TagKind.of(o.getString("kind")),
            techs = List(techs.length()) { techs.getString(it) },
            details = List(details.length()) { details.getJSONArray(it).let { d -> d.getString(0) to d.getString(1) } },
            maxSize = if (o.isNull("maxSize")) null else o.getInt("maxSize"),
            writable = if (o.isNull("writable")) null else o.getBoolean("writable"),
            category = if (o.isNull("category")) null else o.getString("category").trim().ifEmpty { null },
            categoryId = null, records = records, createdAt = created, updatedAt = o.optLong("updatedAt", created)
        )
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)
    private fun unb64(s: String) = Base64.getDecoder().decode(s)
}
