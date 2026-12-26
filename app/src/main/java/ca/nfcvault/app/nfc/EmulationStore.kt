package ca.nfcvault.app.nfc

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import ca.nfcvault.app.data.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class EmulationState(val tagId: Long, val tagName: String, val size: Int, val active: Boolean)

enum class LinkStatus { IDLE, CONNECTED, DELIVERED, BLOCKED_BY_LOCK }

data class LinkState(val status: LinkStatus = LinkStatus.IDLE, val deliveries: Int = 0)

/**
 * The selected profile, kept in SharedPreferences rather than Room: Android may start the HCE service in a
 * fresh process, and its first reply must be ready within milliseconds.
 */
class EmulationStore(private val context: Context, private val settings: AppSettings) {
    private val prefs: SharedPreferences = context.getSharedPreferences("emulation", Context.MODE_PRIVATE)
    @Volatile private var message: ByteArray? = prefs.getString("ndef", null)?.let { Base64.decode(it, Base64.NO_WRAP) }

    private val _state = MutableStateFlow(loadState())
    val state: StateFlow<EmulationState?> = _state.asStateFlow()

    private val _link = MutableStateFlow(LinkState())
    val link: StateFlow<LinkState> = _link.asStateFlow()

    private fun loadState(): EmulationState? {
        val bytes = message ?: return null
        return EmulationState(prefs.getLong("tagId", 0), prefs.getString("name", "").orEmpty(), bytes.size, prefs.getBoolean("active", false))
    }

    fun select(tagId: Long, name: String, ndef: ByteArray, activate: Boolean) {
        require(ndef.isNotEmpty() && ndef.size <= Type4.MAX_MESSAGE)
        message = ndef
        prefs.edit().putLong("tagId", tagId).putString("name", name)
            .putString("ndef", Base64.encodeToString(ndef, Base64.NO_WRAP)).putBoolean("active", activate).apply()
        _link.value = LinkState()
        _state.value = loadState()
    }

    fun setActive(active: Boolean) {
        if (message == null) return
        prefs.edit().putBoolean("active", active).apply()
        _link.value = LinkState()
        _state.value = loadState()
    }

    fun clear() {
        message = null
        prefs.edit().clear().apply()
        _link.value = LinkState()
        _state.value = null
    }

    /** What the HCE service may send right now, or null when it must stay silent. */
    fun messageForReader(): ByteArray? {
        if (_state.value?.active != true) return null
        val locked = context.getSystemService(KeyguardManager::class.java)?.isDeviceLocked == true
        if (locked && !settings.current.shareWhenLocked) {
            _link.update { it.copy(status = LinkStatus.BLOCKED_BY_LOCK) }
            return null
        }
        _link.update { it.copy(status = LinkStatus.CONNECTED) }
        return message
    }

    fun onDelivered() = _link.update { LinkState(LinkStatus.DELIVERED, it.deliveries + 1) }

    fun onReaderLeft() = _link.update { if (it.status == LinkStatus.CONNECTED) it.copy(status = LinkStatus.IDLE) else it }
}
