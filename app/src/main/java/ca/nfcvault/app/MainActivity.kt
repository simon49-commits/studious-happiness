package ca.nfcvault.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.cardemulation.CardEmulation
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import ca.nfcvault.app.nfc.Type4
import ca.nfcvault.app.nfc.VaultHceService
import ca.nfcvault.app.ui.VaultUi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var adapter: NfcAdapter? = null
    private val hce by lazy { ComponentName(this, VaultHceService::class.java) }

    /** What the NFC chip should do while this screen is in front. Reading and emulating can't run together. */
    private enum class Mode { DEFAULT, SCAN, SHARE }

    private val adapterChanges = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refreshNfcStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        adapter = NfcAdapter.getDefaultAdapter(this)
        setContent { VaultUi(vm) }

        lifecycleScope.launch {
            vm.settings.collect {
                if (it.blockScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                combine(vm.pages, vm.emulation, vm.nfc) { pages, emulation, nfc ->
                    when {
                        !nfc.enabled -> Mode.DEFAULT
                        pages.lastOrNull() == Page.Scan -> Mode.SCAN
                        emulation?.active == true -> Mode.SHARE
                        else -> Mode.DEFAULT
                    }
                }.distinctUntilChanged().collect(::applyMode)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Exported because the NFC system app sends this. The receiver only re-reads the adapter state.
        registerReceiver(adapterChanges, IntentFilter(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED), Context.RECEIVER_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        refreshNfcStatus()
    }

    override fun onPause() {
        applyMode(Mode.DEFAULT)
        super.onPause()
    }

    override fun onStop() {
        unregisterReceiver(adapterChanges)
        if (vm.settings.value.stopOnLeave && !isChangingConfigurations && vm.emulation.value?.active == true) vm.setSharing(false)
        super.onStop()
    }

    private fun refreshNfcStatus() {
        val nfc = adapter
        val hasHce = nfc != null && packageManager.hasSystemFeature(PackageManager.FEATURE_NFC_HOST_CARD_EMULATION)
        val enabled = nfc?.isEnabled == true
        val routed = nfc == null || !enabled || !hasHce ||
            attempt { CardEmulation.getInstance(nfc).isDefaultServiceForAid(hce, Type4.AID) } != false
        vm.nfc.value = NfcStatus(nfc != null, enabled, hasHce, routed)
    }

    private fun applyMode(mode: Mode) {
        val nfc = adapter ?: return
        // Start from a clean slate; each call is harmless if that mode wasn't on.
        attempt { nfc.disableReaderMode(this) }
        attempt { nfc.disableForegroundDispatch(this) }
        if (Build.VERSION.SDK_INT >= 35) attempt { nfc.resetDiscoveryTechnology(this) }
        val cards = if (vm.nfc.value.hasHce) attempt { CardEmulation.getInstance(nfc) } else null
        attempt { cards?.unsetPreferredService(this) }
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        when (mode) {
            Mode.DEFAULT -> Unit
            Mode.SCAN -> {
                // Reader mode stops this phone's own emulation, and stops Android opening links from the tag.
                val flags = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or
                    NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V
                val extras = Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 1000) }
                attempt { nfc.enableReaderMode(this, vm::onTagDiscovered, flags, extras) }
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            Mode.SHARE -> {
                attempt { cards?.setPreferredService(this, hce) }
                // Two phones facing each other can both try to be the reader. Make this one listen only.
                if (Build.VERSION.SDK_INT >= 35) attempt {
                    nfc.setDiscoveryTechnology(this, NfcAdapter.FLAG_READER_DISABLE, NfcAdapter.FLAG_LISTEN_KEEP)
                } else attempt {
                    // Android 14 can't turn reading off, so swallow anything this phone reads by accident.
                    val ignored = PendingIntent.getActivity(
                        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    nfc.enableForegroundDispatch(this, ignored, null, null)
                }
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    /** NFC calls throw when the adapter is switched off or its service restarts. Neither should crash the app. */
    private fun <T> attempt(block: () -> T): T? = try {
        block()
    } catch (e: RuntimeException) {
        Log.w("NfcVault", "NFC call failed", e)
        null
    }
}
