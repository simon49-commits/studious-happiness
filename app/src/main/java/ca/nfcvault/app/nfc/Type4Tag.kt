package ca.nfcvault.app.nfc

/** Shared constants of the NFC Forum Type 4 Tag specification (mapping version 2.0). */
object Type4 {
    /** NDEF Tag Application. Must match res/xml/hce_service.xml. */
    const val AID = "D2760000850101"
    val AID_BYTES = AID.hexToBytes()
    const val CC_FILE = 0xE103
    const val NDEF_FILE = 0xE104

    /** READ BINARY offsets are 15 bits, so a mapping 2.0 file is at most 0x7FFF bytes including its 2-byte length. */
    const val MAX_FILE = 0x7FFF
    const val MAX_MESSAGE = MAX_FILE - 2

    /** Largest chunk we advertise. Kept under 256 so every reader can use short APDUs. */
    const val MAX_CHUNK = 0xF0
}

/** ISO 7816-4 status words. */
private fun sw(value: Int) = byteArrayOf((value shr 8).toByte(), value.toByte())
private val OK = 0x9000
private val WRONG_LENGTH = 0x6700
private val WRITE_DENIED = 0x6982
private val NOT_READY = 0x6985
private val NOT_FOUND = 0x6A82
private val BAD_P1P2 = 0x6A86
private val BAD_OFFSET = 0x6B00
private val BAD_INS = 0x6D00
private val BAD_CLA = 0x6E00

/** A parsed command APDU. [le] is the number of bytes the reader wants, or null when it sent no Le field. */
class CommandApdu(val cla: Int, val ins: Int, val p1: Int, val p2: Int, val data: ByteArray, val le: Int?) {
    companion object {
        /** Parses short and extended APDUs (ISO 7816-4 cases 1 to 4). Returns null if the lengths don't add up. */
        fun parse(b: ByteArray): CommandApdu? {
            if (b.size < 4) return null
            fun u(i: Int) = b[i].toInt() and 0xFF
            fun make(data: ByteArray, le: Int?) = CommandApdu(u(0), u(1), u(2), u(3), data, le)
            val none = ByteArray(0)
            if (b.size == 4) return make(none, null)
            if (b.size == 5) return make(none, if (u(4) == 0) 256 else u(4))
            if (u(4) != 0) {
                val end = 5 + u(4)
                return when (b.size) {
                    end -> make(b.copyOfRange(5, end), null)
                    end + 1 -> make(b.copyOfRange(5, end), if (u(end) == 0) 256 else u(end))
                    else -> null
                }
            }
            if (b.size < 7) return null
            val len = (u(5) shl 8) or u(6)
            if (b.size == 7) return make(none, if (len == 0) 65536 else len)
            val end = 7 + len
            return when {
                len == 0 -> null
                b.size == end -> make(b.copyOfRange(7, end), null)
                b.size == end + 2 -> {
                    val le = (u(end) shl 8) or u(end + 1)
                    make(b.copyOfRange(7, end), if (le == 0) 65536 else le)
                }
                else -> null
            }
        }
    }
}

/**
 * Read-only NFC Forum Type 4 Tag. Feed it command APDUs, send back what it returns.
 *
 * [message] supplies the NDEF message to share, or null when sharing is off. It is asked once per
 * application SELECT, so switching profile in the middle of a read can't mix two tags together.
 */
class Type4TagEmulator(private val message: () -> ByteArray?, private val onDelivered: () -> Unit = {}) {
    private var ndefFile: ByteArray? = null
    private var selected: ByteArray? = null
    private var readUpTo = 0
    private var reported = false

    /** Call when the reader leaves the field. */
    fun reset() {
        ndefFile = null
        selected = null
        readUpTo = 0
        reported = false
    }

    fun process(raw: ByteArray): ByteArray {
        val apdu = CommandApdu.parse(raw) ?: return sw(WRONG_LENGTH)
        if (apdu.cla != 0x00) return sw(BAD_CLA)
        return when (apdu.ins) {
            0xA4 -> select(apdu)
            0xB0 -> readBinary(apdu)
            0xD6 -> sw(WRITE_DENIED)
            else -> sw(BAD_INS)
        }
    }

    private fun select(a: CommandApdu): ByteArray = when (a.p1) {
        0x04 -> selectApplication(a)
        0x00 -> selectFile(a)
        else -> sw(BAD_P1P2)
    }

    private fun selectApplication(a: CommandApdu): ByteArray {
        selected = null
        ndefFile = null
        readUpTo = 0
        if (!a.data.contentEquals(Type4.AID_BYTES)) return sw(NOT_FOUND)
        val msg = message() ?: return sw(NOT_FOUND)
        if (msg.isEmpty() || msg.size > Type4.MAX_MESSAGE) return sw(NOT_FOUND)
        ndefFile = byteArrayOf((msg.size shr 8).toByte(), msg.size.toByte()) + msg
        return sw(OK)
    }

    private fun selectFile(a: CommandApdu): ByteArray {
        val file = ndefFile ?: return sw(NOT_READY)
        if (a.data.size != 2) return sw(WRONG_LENGTH)
        val id = ((a.data[0].toInt() and 0xFF) shl 8) or (a.data[1].toInt() and 0xFF)
        selected = when (id) {
            Type4.CC_FILE -> capabilityContainer(file.size)
            Type4.NDEF_FILE -> file
            else -> return sw(NOT_FOUND)
        }
        return sw(OK)
    }

    private fun readBinary(a: CommandApdu): ByteArray {
        val file = selected ?: return sw(NOT_READY)
        if (a.p1 and 0x80 != 0) return sw(BAD_P1P2)
        if (a.data.isNotEmpty() || a.le == null) return sw(WRONG_LENGTH)
        val offset = (a.p1 shl 8) or a.p2
        if (offset >= file.size) return sw(BAD_OFFSET)
        val end = minOf(file.size, offset + minOf(a.le, 256))
        if (file === ndefFile && offset <= readUpTo) {
            readUpTo = maxOf(readUpTo, end)
            if (readUpTo == file.size && !reported) {
                reported = true
                onDelivered()
            }
        }
        return file.copyOfRange(offset, end) + sw(OK)
    }

    private fun capabilityContainer(fileSize: Int): ByteArray {
        val max = maxOf(fileSize, 5)
        return byteArrayOf(
            0x00, 0x0F,                                     // CC length
            0x20,                                           // mapping version 2.0
            0x00, Type4.MAX_CHUNK.toByte(),                 // largest read
            0x00, Type4.MAX_CHUNK.toByte(),                 // largest write
            0x04, 0x06,                                     // NDEF File Control TLV
            (Type4.NDEF_FILE shr 8).toByte(), Type4.NDEF_FILE.toByte(),
            (max shr 8).toByte(), max.toByte(),             // file size
            0x00,                                           // anyone may read
            0xFF.toByte()                                   // nobody may write
        )
    }
}

class Type4Exception(message: String) : Exception(message)

/**
 * Reads the NDEF message from a Type 4 tag over an ISO-DEP link. Used when Android has not already
 * read the message itself, so one phone can always read another phone running this app.
 */
class Type4TagReader(private val transceive: (ByteArray) -> ByteArray) {
    /** Returns the raw NDEF message, or null when the tag is formatted but blank. */
    fun read(): ByteArray? {
        val aid = Type4.AID_BYTES
        send(byteArrayOf(0x00, 0xA4.toByte(), 0x04, 0x00, aid.size.toByte()) + aid + 0x00, "This card has no NDEF application")
        selectFile(Type4.CC_FILE)
        val cc = readBinary(0, 15)
        if (cc.size < 15 || u8(cc, 7) != 0x04 || u8(cc, 8) < 6) throw Type4Exception("The tag's NDEF settings are damaged")
        if (u8(cc, 13) != 0x00) throw Type4Exception("This tag doesn't allow reading")
        val chunk = u16(cc, 3).coerceIn(1, 255)
        val fileSize = u16(cc, 11)
        selectFile(u16(cc, 9))
        val lengthField = readBinary(0, 2)
        if (lengthField.size < 2) throw Type4Exception("The tag's NDEF data is damaged")
        val length = u16(lengthField, 0)
        if (length == 0) return null
        if (length + 2 > fileSize) throw Type4Exception("The tag reports more data than it can hold")
        val out = ByteArray(length)
        var done = 0
        while (done < length) {
            val part = readBinary(done + 2, minOf(chunk, length - done))
            if (part.isEmpty() || part.size > length - done) throw Type4Exception("The tag stopped sending data")
            part.copyInto(out, done)
            done += part.size
        }
        return out
    }

    private fun selectFile(id: Int) = send(
        byteArrayOf(0x00, 0xA4.toByte(), 0x00, 0x0C, 0x02, (id shr 8).toByte(), id.toByte()),
        "The tag's NDEF file is missing"
    )

    private fun readBinary(offset: Int, count: Int): ByteArray {
        if (offset > 0x7FFF) throw Type4Exception("This tag is larger than the app can read")
        return send(byteArrayOf(0x00, 0xB0.toByte(), (offset shr 8).toByte(), offset.toByte(), count.toByte()), "The tag refused to be read")
    }

    private fun send(command: ByteArray, error: String): ByteArray {
        val r = transceive(command)
        if (r.size < 2 || u16(r, r.size - 2) != 0x9000) throw Type4Exception(error)
        return r.copyOf(r.size - 2)
    }

    private fun u8(b: ByteArray, i: Int) = b[i].toInt() and 0xFF
    private fun u16(b: ByteArray, i: Int) = (u8(b, i) shl 8) or u8(b, i + 1)
}
