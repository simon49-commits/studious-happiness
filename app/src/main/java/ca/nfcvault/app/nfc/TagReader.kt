package ca.nfcvault.app.nfc

import android.nfc.FormatException
import android.nfc.NdefMessage
import android.nfc.Tag
import android.nfc.TagLostException
import android.nfc.tech.IsoDep
import android.nfc.tech.MifareClassic
import android.nfc.tech.MifareUltralight
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.nfc.tech.NfcA
import android.nfc.tech.NfcB
import android.nfc.tech.NfcF
import android.nfc.tech.NfcV
import java.io.IOException

/** Everything read from a physical tag, before the user decides to save it. */
data class ScannedTag(
    val uid: String,
    val kind: TagKind,
    val techs: List<String>,
    val details: List<Pair<String, String>>,
    val maxSize: Int?,
    val writable: Boolean?,
    val records: List<TagRecord>,
    /** Set when the tag was recognised but its content could not be read. */
    val warning: String? = null
)

/** A scan failure with a message meant for the user. */
class ScanException(message: String, cause: Throwable? = null) : Exception(message, cause)

fun NdefMessage.toTagRecords() = records.map { TagRecord(it.tnf.toInt(), it.type, it.id, it.payload) }

object TagReader {
    /** Reads a tag. Blocks on NFC I/O, so call it off the main thread (reader-mode callbacks already are). */
    fun read(tag: Tag): ScannedTag {
        val techs = tag.techList.map { it.substringAfterLast('.') }
        val details = mutableListOf<Pair<String, String>>()
        var sak: Int? = null

        NfcA.get(tag)?.let {
            sak = it.sak.toInt() and 0xFF
            details += "ATQA" to it.atqa.toHex(" ")
            details += "SAK" to "%02X".format(sak)
        }
        NfcB.get(tag)?.let {
            details += "Application data" to it.applicationData.orEmptyHex()
            details += "Protocol info" to it.protocolInfo.orEmptyHex()
        }
        NfcF.get(tag)?.let {
            details += "Manufacturer (PMm)" to it.manufacturer.orEmptyHex()
            details += "System code" to it.systemCode.orEmptyHex()
        }
        NfcV.get(tag)?.let {
            details += "DSFID" to "%02X".format(it.dsfId.toInt() and 0xFF)
            details += "Response flags" to "%02X".format(it.responseFlags.toInt() and 0xFF)
        }
        IsoDep.get(tag)?.let {
            it.historicalBytes?.let { b -> details += "Historical bytes" to b.orEmptyHex() }
            it.hiLayerResponse?.let { b -> details += "Higher-layer response" to b.orEmptyHex() }
        }
        MifareUltralight.get(tag)?.let {
            details += "Chip family" to when (it.type) {
                MifareUltralight.TYPE_ULTRALIGHT -> "MIFARE Ultralight or NTAG"
                MifareUltralight.TYPE_ULTRALIGHT_C -> "MIFARE Ultralight C"
                else -> "Ultralight compatible"
            }
        }
        MifareClassic.get(tag)?.let { details += "Memory" to "${it.size} bytes, ${it.sectorCount} sectors" }

        val ndef = Ndef.get(tag)
        var kind = TagKind.classify(techs, ndef?.type, sak)
        var records = emptyList<TagRecord>()
        var warning: String? = null
        var maxSize = ndef?.maxSize?.takeIf { it > 0 }
        val writable = ndef?.isWritable

        try {
            if (ndef != null) {
                records = readNdef(ndef)?.toTagRecords().orEmpty()
            } else if (kind == TagKind.ISO_DEP) {
                // Android didn't detect NDEF. Ask the card directly, which also covers phones emulating a tag.
                readType4(tag)?.let {
                    kind = TagKind.TYPE4
                    records = it
                }
            }
        } catch (e: TagLostException) {
            throw ScanException("The tag moved away too soon. Hold it still against the back of the phone and try again.", e)
        } catch (e: FormatException) {
            warning = "The tag's NDEF data is damaged, so its records couldn't be read."
        } catch (e: IllegalArgumentException) {
            warning = "The tag's NDEF data is damaged, so its records couldn't be read."
        } catch (e: Type4Exception) {
            warning = e.message
        } catch (e: SecurityException) {
            // Android throws this when the Tag handle went stale because the tag left the field.
            throw ScanException("The tag moved away too soon. Try again.", e)
        } catch (e: IOException) {
            throw ScanException("The connection to the tag dropped. Hold it still and try again.", e)
        }

        if (records.isEmpty() && warning == null) {
            warning = when {
                kind == TagKind.ISO_DEP -> "This is a secure card with no public NDEF data. Only its technical details can be saved."
                NdefFormatable.get(tag) != null -> "This tag is blank. It hasn't been formatted for NDEF yet."
                ndef != null -> "This tag is formatted but has no records on it."
                else -> "This tag has no NDEF data that Android can read. Only its technical details can be saved."
            }
        }
        if (maxSize == null && records.isNotEmpty()) maxSize = NdefCodec.encode(records).size
        return ScannedTag(tag.id?.toHex(":").orEmpty(), kind, techs, details, maxSize, writable, records, warning)
    }

    private fun readNdef(ndef: Ndef): NdefMessage? {
        ndef.cachedNdefMessage?.let { return it }
        return ndef.use {
            it.connect()
            it.ndefMessage
        }
    }

    /** Null when the card simply has no NDEF application; throws if it has one that can't be read. */
    private fun readType4(tag: Tag): List<TagRecord>? {
        val iso = IsoDep.get(tag) ?: return null
        return iso.use {
            it.connect()
            it.timeout = 3000
            var hasApplication = false
            val reader = Type4TagReader { apdu -> it.transceive(apdu).also { r -> if (r.size >= 2 && r[r.size - 2] == 0x90.toByte()) hasApplication = true } }
            try {
                reader.read()?.let { bytes -> NdefMessage(bytes).toTagRecords() } ?: emptyList()
            } catch (e: Type4Exception) {
                if (hasApplication) throw e else null
            }
        }
    }

    private fun ByteArray?.orEmptyHex() = if (this == null || isEmpty()) "None" else toHex(" ")
}
