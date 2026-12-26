package ca.nfcvault.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ca.nfcvault.app.AppViewModel
import ca.nfcvault.app.Page
import ca.nfcvault.app.R
import ca.nfcvault.app.Tab
import kotlinx.coroutines.flow.collectLatest

@Composable
fun VaultUi(vm: AppViewModel) = VaultTheme {
    val tab by vm.tab.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collectLatest { snackbar.showSnackbar(it) }
    }
    BackHandler(pages.isNotEmpty()) { vm.back() }
    BackHandler(pages.isEmpty() && tab != Tab.HOME) { vm.tab.value = Tab.HOME }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            when (val page = pages.lastOrNull()) {
                null -> Tabs(vm, tab, snackbar)
                Page.Scan -> ScanScreen(vm)
                is Page.Detail -> key(page) { DetailScreen(vm, page.id) }
                is Page.Edit -> key(page) { EditScreen(vm, page.id) }
            }
            if (pages.isNotEmpty()) SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
        }
    }
}

@Composable
private fun Tabs(vm: AppViewModel, tab: Tab, snackbar: SnackbarHostState) = Scaffold(
    snackbarHost = { SnackbarHost(snackbar) },
    bottomBar = {
        NavigationBar {
            Tab.entries.forEach {
                val (label, icon) = when (it) {
                    Tab.HOME -> "Home" to rememberVectorPainter(Icons.Filled.Home)
                    Tab.TAGS -> "My Tags" to painterResource(R.drawable.ic_tag)
                    Tab.EMULATOR -> "Emulator" to painterResource(R.drawable.ic_waves)
                    Tab.SETTINGS -> "Settings" to rememberVectorPainter(Icons.Filled.Settings)
                }
                NavigationBarItem(tab == it, { vm.tab.value = it }, { Icon(icon, null) }, label = { Text(label) })
            }
        }
    }
) { inner ->
    Box(Modifier.padding(inner).fillMaxSize()) {
        when (tab) {
            Tab.HOME -> HomeScreen(vm)
            Tab.TAGS -> TagsScreen(vm)
            Tab.EMULATOR -> EmulatorScreen(vm)
            Tab.SETTINGS -> SettingsScreen(vm)
        }
    }
}
