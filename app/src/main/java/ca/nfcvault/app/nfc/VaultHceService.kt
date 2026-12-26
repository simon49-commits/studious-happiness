package ca.nfcvault.app.nfc

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import android.util.Log
import ca.nfcvault.app.VaultApp

/** Android calls this when another device selects our AID. The protocol itself lives in [Type4TagEmulator]. */
class VaultHceService : HostApduService() {
    private val store by lazy { (application as VaultApp).emulation }
    private val tag by lazy { Type4TagEmulator(store::messageForReader, store::onDelivered) }

    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray = try {
        tag.process(commandApdu ?: ByteArray(0))
    } catch (e: RuntimeException) {
        Log.e("NfcVault", "Could not answer the reader", e)
        byteArrayOf(0x6F, 0x00)
    }

    override fun onDeactivated(reason: Int) {
        tag.reset()
        store.onReaderLeft()
    }
}
