package ca.nfcvault.app

import ca.nfcvault.app.data.BackupCodec
import ca.nfcvault.app.data.BackupException
import ca.nfcvault.app.data.SavedTag
import ca.nfcvault.app.nfc.Compatibility
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord
import ca.nfcvault.app.nfc.Type4
import ca.nfcvault.app.nfc.Type4Exception
import ca.nfcvault.app.nfc.Type4TagEmulator
import ca.nfcvault.app.nfc.Type4TagReader
import ca.nfcvault.app.nfc.hexToBytes
import ca.nfcvault.app.nfc.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ProtocolTest {
    private val records = listOf(
        NdefCodec.uri("https://www.example.com/a?b=1"), NdefCodec.text("ሰላም مرحبا", "ti"), NdefCodec.text("x".repeat(5000)),
        TagRecord(NdefCodec.TNF_MIME, "text/plain".toByteArray(), "id".toByteArray(), "hey".toByteArray())
    )

    @Test fun readerGetsExactlyWhatTheEmulatorHolds() {
        val random = Random(1)
        for (size in listOf(3, 254, 255, 256, 1000, Type4.MAX_MESSAGE)) {
            val message = ByteArray(size).also(random::nextBytes)
            var delivered = 0
            val phone = Type4TagEmulator({ message }, { delivered++ })
            assertArrayEquals(message, Type4TagReader(phone::process).read())
            Type4TagReader(phone::process).read()
            assertEquals("one tap counts once", 1, delivered)
        }
    }

    @Test fun apduReplies() {
        val phone = Type4TagEmulator({ ByteArray(10) })
        fun expect(command: String, reply: String) = assertEquals(command, reply, phone.process(command.hexToBytes()).toHex())
        expect("00B0000002", "6985")
        expect("00A4040007D276000085010000", "6A82")
        expect("00A4040007D276000085010100", "9000")
        expect("00A4000C02E103", "9000")
        expect("00B000000F", "000F2000F000F00406E104000C00FF9000")
        expect("00A4000C02E104", "9000")
        expect("00B0000002", "000A9000")
        expect("00B0000C01", "6B00")
        expect("00D600000100", "6982")
        expect("90600000", "6E00")
        expect("00CA0000", "6D00")
        expect("00B0", "6700")
    }

    @Test fun switchingProfileMidReadDoesNotMixTags() {
        var current = ByteArray(600) { 1 }
        val phone = Type4TagEmulator({ current })
        var calls = 0
        val read = Type4TagReader { if (++calls == 6) current = ByteArray(600) { 2 }; phone.process(it) }.read()
        assertArrayEquals(ByteArray(600) { 1 }, read)
    }

    @Test fun silentWhenSharingIsOff() {
        assertThrows(Type4Exception::class.java) { Type4TagReader(Type4TagEmulator({ null })::process).read() }
    }

    @Test fun ndefRoundTripAndMalformedInput() {
        val bytes = NdefCodec.encode(records)
        assertEquals(records, NdefCodec.parse(bytes))
        assertEquals("ሰላም مرحبا", NdefCodec.decode(records[1]).value)
        for (cut in 0 until 60) assertThrows(IllegalArgumentException::class.java) { NdefCodec.parse(bytes.copyOf(cut)) }
    }

    @Test fun classification() {
        assertEquals(TagKind.TYPE2, TagKind.classify(listOf("NfcA", "MifareUltralight", "Ndef"), "org.nfcforum.ndef.type2", 0))
        assertEquals(TagKind.TYPE4, TagKind.classify(listOf("IsoDep", "NfcA", "Ndef"), "org.nfcforum.ndef.type4", 0x20))
        assertEquals(TagKind.ISO_DEP, TagKind.classify(listOf("IsoDep", "NfcB"), null, null))
        assertEquals(TagKind.MIFARE_CLASSIC, TagKind.classify(listOf("NfcA", "MifareClassic"), null, 8))
        assertFalse(Compatibility.check(TagKind.ISO_DEP, emptyList()).canShare)
        assertTrue(Compatibility.check(TagKind.TYPE2, records).explanation.contains("won't be a copy"))
    }

    @Test fun backupRoundTrip() {
        val tag = SavedTag(0, "Door", "04:A1", TagKind.TYPE2, listOf("NfcA"), listOf("SAK" to "00"), 504, true, "Work", null, records, 1, 2)
        val (tags, categories) = BackupCodec.import(BackupCodec.export(listOf(tag), listOf("Work")))
        assertEquals(listOf(tag), tags)
        assertEquals(listOf("Work"), categories)
        for (bad in listOf("", "{}", "[1]", "{\"format\":\"nfc-vault-backup\",\"version\":1,\"tags\":[{}]}"))
            assertThrows(BackupException::class.java) { BackupCodec.import(bad) }
    }
}
