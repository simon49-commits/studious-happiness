package ca.nfcvault.app

import android.app.Application
import androidx.room.Room
import ca.nfcvault.app.data.AppSettings
import ca.nfcvault.app.data.TagRepository
import ca.nfcvault.app.data.VaultDatabase
import ca.nfcvault.app.nfc.EmulationStore

class VaultApp : Application() {
    val settings by lazy { AppSettings(this) }
    val emulation by lazy { EmulationStore(this, settings) }
    val repository by lazy {
        TagRepository(Room.databaseBuilder(this, VaultDatabase::class.java, "vault.db").build(), emulation)
    }
}
