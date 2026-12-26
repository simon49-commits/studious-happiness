package ca.nfcvault.app.nfc

/** One NDEF record exactly as stored on a tag. No Android types, so it can be unit-tested on a PC. */
class TagRecord(val tnf: Int, val type: ByteArray, val id: ByteArray, val payload: ByteArray) {
    override fun equals(other: Any?) = other is TagRecord && tnf == other.tnf &&
        type.contentEquals(other.type) && id.contentEquals(other.id) && payload.contentEquals(other.payload)

    override fun hashCode() =
        ((tnf * 31 + type.contentHashCode()) * 31 + id.contentHashCode()) * 31 + payload.contentHashCode()
}

enum class RecordKind(val label: String) {
    TEXT("Text"), URL("Link"), SMART_POSTER("Smart poster"), MIME("MIME data"),
    EXTERNAL("App data"), EMPTY("Empty record"), UNKNOWN("Unknown data")
}

/** Human-readable view of a record. [value] is what a person reads; [detail] is a short technical note. */
data class DecodedRecord(val kind: RecordKind, val value: String, val detail: String)

fun ByteArray.toHex(separator: String = ""): String = joinToString(separator) { "%02X".format(it.toInt() and 0xFF) }

fun String.hexToBytes(): ByteArray {
    val clean = filterNot { it.isWhitespace() || it == ':' }
    require(clean.length % 2 == 0) { "Odd number of hex digits" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
