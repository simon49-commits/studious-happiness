package ca.nfcvault.app.nfc

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Encodes and decodes NDEF records (NFC Forum NDEF 1.0, RTD Text, RTD URI, Smart Poster). */
object NdefCodec {
    const val TNF_EMPTY = 0
    const val TNF_WELL_KNOWN = 1
    const val TNF_MIME = 2
    const val TNF_ABSOLUTE_URI = 3
    const val TNF_EXTERNAL = 4
    const val TNF_UNKNOWN = 5

    private val NONE = ByteArray(0)

    /** URI identifier codes 0x00..0x23 from the RTD URI specification. */
    private val URI_PREFIXES = listOf(
        "", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:",
        "ftp://anonymous:anonymous@", "ftp://ftp.", "ftps://", "sftp://", "smb://", "nfs://", "ftp://",
        "dav://", "news:", "telnet://", "imap:", "rtsp://", "urn:", "pop:", "sip:", "sips:", "tftp:",
        "btspp://", "btl2cap://", "btgoep://", "tcpobex://", "irdaobex://", "file://",
        "urn:epc:id:", "urn:epc:tag:", "urn:epc:pat:", "urn:epc:raw:", "urn:epc:", "urn:nfc:"
    )

    // ---- building ----

    fun text(value: String, language: String = "en"): TagRecord {
        val lang = language.toByteArray(Charsets.US_ASCII).let { if (it.size in 1..63) it else "en".toByteArray() }
        return TagRecord(TNF_WELL_KNOWN, "T".toByteArray(), NONE, byteArrayOf(lang.size.toByte()) + lang + value.toByteArray())
    }

    fun uri(value: String): TagRecord {
        val index = URI_PREFIXES.indices.filter { it > 0 && value.startsWith(URI_PREFIXES[it]) }
            .maxByOrNull { URI_PREFIXES[it].length } ?: 0
        val rest = value.removePrefix(URI_PREFIXES[index]).toByteArray()
        return TagRecord(TNF_WELL_KNOWN, "U".toByteArray(), NONE, byteArrayOf(index.toByte()) + rest)
    }

    /** Serialises records into one NDEF message. */
    fun encode(records: List<TagRecord>): ByteArray {
        require(records.isNotEmpty()) { "An NDEF message needs at least one record" }
        val out = ByteArrayOutputStream()
        records.forEachIndexed { i, r ->
            require(r.tnf in 0..5 && r.type.size <= 255 && r.id.size <= 255) { "Record ${i + 1} is not valid NDEF" }
            val short = r.payload.size < 256
            var header = r.tnf
            if (i == 0) header = header or 0x80
            if (i == records.lastIndex) header = header or 0x40
            if (short) header = header or 0x10
            if (r.id.isNotEmpty()) header = header or 0x08
            out.write(header)
            out.write(r.type.size)
            if (short) out.write(r.payload.size)
            else out.write(ByteBuffer.allocate(4).putInt(r.payload.size).array())
            if (r.id.isNotEmpty()) out.write(r.id.size)
            out.write(r.type)
            out.write(r.id)
            out.write(r.payload)
        }
        return out.toByteArray()
    }

    // ---- reading ----

    fun decode(r: TagRecord): DecodedRecord {
        val type = String(r.type, Charsets.US_ASCII)
        return when (r.tnf) {
            TNF_EMPTY -> DecodedRecord(RecordKind.EMPTY, "", "No content")
            TNF_WELL_KNOWN -> when (type) {
                "T" -> decodeText(r.payload)
                "U" -> decodeUri(r.payload)
                "Sp" -> decodePoster(r.payload)
                else -> raw(RecordKind.UNKNOWN, r, "Well-known type \"$type\"")
            }
            TNF_MIME -> raw(RecordKind.MIME, r, type)
            TNF_ABSOLUTE_URI -> DecodedRecord(RecordKind.URL, String(r.type, Charsets.UTF_8), "Absolute URI")
            TNF_EXTERNAL -> raw(RecordKind.EXTERNAL, r, type)
            else -> raw(RecordKind.UNKNOWN, r, "Unknown type")
        }
    }

    /** Language code of a text record, or null if it isn't one. */
    fun textLanguage(r: TagRecord): String? {
        if (r.tnf != TNF_WELL_KNOWN || !r.type.contentEquals("T".toByteArray()) || r.payload.isEmpty()) return null
        val n = r.payload[0].toInt() and 0x3F
        return if (r.payload.size < 1 + n) null else String(r.payload, 1, n, Charsets.US_ASCII)
    }

    private fun decodeText(p: ByteArray): DecodedRecord {
        val status = if (p.isEmpty()) 0 else p[0].toInt() and 0xFF
        val langLen = status and 0x3F
        if (p.isEmpty() || p.size < 1 + langLen) return DecodedRecord(RecordKind.TEXT, "", "Damaged text record")
        val lang = String(p, 1, langLen, Charsets.US_ASCII)
        val utf16 = status and 0x80 != 0
        val value = String(p, 1 + langLen, p.size - 1 - langLen, if (utf16) Charsets.UTF_16 else Charsets.UTF_8)
        return DecodedRecord(RecordKind.TEXT, value, "Language $lang, ${if (utf16) "UTF-16" else "UTF-8"}")
    }

    private fun decodeUri(p: ByteArray): DecodedRecord {
        if (p.isEmpty()) return DecodedRecord(RecordKind.URL, "", "Damaged link record")
        val prefix = URI_PREFIXES.getOrElse(p[0].toInt() and 0xFF) { "" }
        return DecodedRecord(RecordKind.URL, prefix + String(p, 1, p.size - 1, Charsets.UTF_8), "URI")
    }

    private fun decodePoster(p: ByteArray): DecodedRecord {
        val inner = runCatching { parse(p) }.getOrNull()
            ?: return DecodedRecord(RecordKind.SMART_POSTER, "", "Damaged smart poster")
        // Nested posters are not legal; only read the title and link so malformed data can't recurse.
        val parts = inner.filter { it.tnf == TNF_WELL_KNOWN }.mapNotNull {
            when (String(it.type, Charsets.US_ASCII)) {
                "T" -> decodeText(it.payload).value
                "U" -> decodeUri(it.payload).value
                else -> null
            }
        }
        return DecodedRecord(RecordKind.SMART_POSTER, parts.joinToString("\n"), "${inner.size} inner records")
    }

    private fun raw(kind: RecordKind, r: TagRecord, detail: String): DecodedRecord =
        DecodedRecord(kind, printable(r.payload) ?: "${r.payload.size} bytes of binary data", detail)

    /** Returns the payload as text only when it is valid UTF-8 without control characters. */
    private fun printable(p: ByteArray): String? {
        if (p.isEmpty()) return ""
        val s = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(p)).toString()
        }.getOrNull() ?: return null
        return s.takeIf { t -> t.none { it.isISOControl() && it !in "\r\n\t" } }
    }

    /** Strict parser for an unchunked NDEF message. Throws IllegalArgumentException on malformed input. */
    fun parse(data: ByteArray): List<TagRecord> {
        val records = mutableListOf<TagRecord>()
        var pos = 0
        fun take(n: Int): ByteArray {
            require(n >= 0 && n <= data.size - pos) { "NDEF data ends too early" }
            return data.copyOfRange(pos, pos + n).also { pos += n }
        }
        fun u8() = take(1)[0].toInt() and 0xFF
        while (true) {
            val h = u8()
            require((h and 0x80 != 0) == records.isEmpty()) { "NDEF message start flag is wrong" }
            require(h and 0x20 == 0 && h and 7 < 6) { "Chunked or reserved NDEF record" }
            val typeLen = u8()
            val payloadLen = if (h and 0x10 != 0) u8() else ByteBuffer.wrap(take(4)).int
            val idLen = if (h and 0x08 != 0) u8() else 0
            val type = take(typeLen)
            val id = take(idLen)
            records += TagRecord(h and 7, type, id, take(payloadLen))
            if (h and 0x40 != 0) break
        }
        require(pos == data.size) { "Extra bytes after the NDEF message" }
        return records
    }
}
