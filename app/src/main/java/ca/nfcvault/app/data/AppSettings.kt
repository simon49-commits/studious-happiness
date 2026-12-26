package ca.nfcvault.app.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Settings(
    val shareWhenLocked: Boolean = false,
    val stopOnLeave: Boolean = false,
    val hideUids: Boolean = false,
    val blockScreenshots: Boolean = false
)

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _flow = MutableStateFlow(
        Settings(
            prefs.getBoolean("shareWhenLocked", false), prefs.getBoolean("stopOnLeave", false),
            prefs.getBoolean("hideUids", false), prefs.getBoolean("blockScreenshots", false)
        )
    )
    val flow = _flow.asStateFlow()
    val current get() = _flow.value

    fun update(change: (Settings) -> Settings) {
        val s = change(current)
        prefs.edit().putBoolean("shareWhenLocked", s.shareWhenLocked).putBoolean("stopOnLeave", s.stopOnLeave)
            .putBoolean("hideUids", s.hideUids).putBoolean("blockScreenshots", s.blockScreenshots).apply()
        _flow.value = s
    }
}
