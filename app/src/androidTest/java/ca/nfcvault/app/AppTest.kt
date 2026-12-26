package ca.nfcvault.app

import android.content.ComponentName
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.os.ParcelFileDescriptor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import ca.nfcvault.app.data.SavedTag
import ca.nfcvault.app.nfc.NdefCodec
import ca.nfcvault.app.nfc.TagKind
import ca.nfcvault.app.nfc.TagRecord
import ca.nfcvault.app.nfc.Type4TagEmulator
import ca.nfcvault.app.nfc.Type4TagReader
import ca.nfcvault.app.nfc.toTagRecords
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The emulator has no NFC chip, so these tests cover everything on either side of the radio. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val app get() = rule.activity.application as VaultApp
    private val vm get() = ViewModelProvider(rule.activity)[AppViewModel::class.java]

    @Before fun clean() = runBlocking { app.repository.deleteEverything() }

    private fun shot(name: String) {
        rule.waitForIdle()
        Thread.sleep(600)
        val fd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("screencap -p /sdcard/nv_$name.png")
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
    }

    private fun tag(name: String, kind: TagKind, records: List<TagRecord>, category: Long? = null) =
        SavedTag(0, name, "04:A2:5B:1C:9F:61:80", kind, listOf("NfcA", "Ndef"), listOf("SAK" to "00", "ATQA" to "44 00"), 504, true, null, category, records, System.currentTimeMillis(), 0)

    /** Android's own NDEF parser must accept our bytes, and our records must match the ones Android builds. */
    @Test fun androidReadsWhatWeEmulate() = runBlocking {
        val message = NdefMessage(
            NdefRecord.createUri("https://www.example.com/x"), NdefRecord.createTextRecord("en", "Hello"),
            NdefRecord.createMime("application/json", ByteArray(700) { 65 }), NdefRecord.createExternal("example.com", "thing", byteArrayOf(1, 2, 3))
        )
        val id = app.repository.save(tag("Mixed", TagKind.TYPE2, message.toTagRecords()))
        app.emulation.select(id, "Mixed", NdefCodec.encode(message.toTagRecords()), true)
        val phone = Type4TagEmulator(app.emulation::messageForReader, app.emulation::onDelivered)
        val received = Type4TagReader(phone::process).read()!!
        assertArrayEquals(message.toByteArray(), received)
        assertEquals(message, NdefMessage(received))
        assertEquals(1, app.emulation.link.value.deliveries)
        app.repository.update(id, "Mixed", null, listOf(NdefCodec.text("Changed")))
        phone.reset()
        assertEquals("Changed", NdefCodec.decode(NdefMessage(Type4TagReader(phone::process).read()!!).toTagRecords()[0]).value)
        app.repository.delete(id)
        assertNull(app.emulation.state.value)
        assertNull(app.emulation.messageForReader())
    }

    @Test fun hceServiceIsRegistered() {
        val pm = app.packageManager
        val found = pm.queryIntentServices(Intent("android.nfc.cardemulation.action.HOST_APDU_SERVICE").setPackage(app.packageName), 0)
        assertEquals(1, found.size)
        val info = pm.getServiceInfo(ComponentName(app, "ca.nfcvault.app.nfc.VaultHceService"), 128)
        assertEquals("android.permission.BIND_NFC_SERVICE", info.permission)
        assertNotNull(info.loadXmlMetaData(pm, "android.nfc.cardemulation.host_apdu_service"))
    }

    @Test fun backupRestoresAndSkipsCopies() = runBlocking {
        val repo = app.repository
        val work = repo.categoryId("Work")
        repo.save(tag("One", TagKind.TYPE2, listOf(NdefCodec.uri("https://a.ca")), work))
        val json = repo.export(listOf("Work"))
        assertEquals(0 to 1, repo.import(json))
        repo.deleteEverything()
        assertEquals(1 to 0, repo.import(json))
        assertEquals(json, repo.export(listOf("Work")))
    }

    @Test fun walkThrough() {
        val dark = InstrumentationRegistry.getArguments().getString("suffix").orEmpty()
        val home = runBlocking { app.repository.categoryId("Home") }
        runBlocking {
            app.repository.save(tag("Bank card", TagKind.ISO_DEP, emptyList()))
            app.repository.save(tag("Guest Wi-Fi note", TagKind.TYPE2, listOf(NdefCodec.text("Network: Guest. Ask at the front desk for the password."), NdefCodec.uri("https://example.com/wifi")), home))
        }
        shot("home_nochip$dark")
        rule.runOnUiThread { vm.nfc.value = NfcStatus() }

        rule.onNodeWithText("My Tags").performClick()
        rule.onNodeWithContentDescription("Make a tag").performClick()
        rule.onNode(hasSetTextAction() and hasText("Name")).performTextInput("My website")
        rule.onNode(hasSetTextAction() and hasText("Link")).performTextInput("example.com/simon")
        shot("edit$dark")
        rule.onNodeWithText("Save tag").performScrollTo().performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Share from this phone").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Share from this phone").performClick()
        rule.waitUntil(5000) { rule.onAllNodesWithText("Stop sharing").fetchSemanticsNodes().isNotEmpty() }
        shot("detail$dark")
        assertTrue(app.emulation.state.value!!.active)
        val sent = Type4TagReader(Type4TagEmulator(app.emulation::messageForReader, app.emulation::onDelivered)::process).read()!!
        assertEquals("https://example.com/simon", NdefMessage(sent).records[0].toUri().toString())

        rule.onNodeWithContentDescription("Back").performClick()
        shot("tags$dark")
        rule.onNode(hasSetTextAction()).performTextInput("wifi")
        rule.onNodeWithText("Guest Wi-Fi note").assertExists()
        rule.onNodeWithText("My website").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.onNodeWithText("Emulator").performClick()
        shot("emulator$dark")
        rule.onNodeWithText("Settings").performClick()
        shot("settings$dark")
        rule.onNodeWithText("Home").performClick()
        shot("home$dark")
        rule.onAllNodesWithText("Bank card").onFirst().performClick()
        shot("blocked$dark")
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Scan a tag").performClick()
        shot("scan$dark")
    }
}
