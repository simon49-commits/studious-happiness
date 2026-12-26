package ca.locationswitcher.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.WindowInsets
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ca.locationswitcher.app.MainViewModel
import ca.locationswitcher.app.Tab
import kotlinx.coroutines.flow.collectLatest

@Composable
fun AppUi(vm: MainViewModel = viewModel()) {
    val tab by vm.tab.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val screens = rememberSaveableStateHolder()

    // Setup happens in Android's own settings, so check again every time the user comes back.
    LifecycleResumeEffect(vm) {
        vm.refreshSetup()
        onPauseOrDispose { }
    }
    LaunchedEffect(vm) {
        vm.messages.collectLatest { m ->
            val result = snackbar.showSnackbar(m.text, m.action, duration = if (m.action != null) SnackbarDuration.Long else SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) m.onAction()
        }
    }
    BackHandler(enabled = tab != Tab.HOME) { vm.open(Tab.HOME) }

    val start = rememberStart(vm)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    val (label, icon) = tabLook(t)
                    NavigationBarItem(
                        selected = t == tab,
                        onClick = { vm.open(t) },
                        icon = { Icon(icon, contentDescription = null) },
                        label = { Text(label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            screens.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.HOME -> HomeScreen(vm, start)
                    Tab.SAVED -> SavedScreen(vm)
                    Tab.MAP -> MapScreen(vm, start)
                    Tab.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }
    draft?.let { ProfileEditor(vm, it) }
}

/**
 * Wraps an action that may start a simulation. Asks once for permission to show the "simulating" notification;
 * the simulation works either way.
 */
@Composable
private fun rememberStart(vm: MainViewModel): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<() -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        pending[0]?.invoke()
        pending[0] = null
    }
    return remember(vm) {
        { action ->
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (granted || !vm.setup.value.mockApp) action() else {
                pending[0] = action
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

@Composable
private fun tabLook(tab: Tab): Pair<String, Painter> = when (tab) {
    Tab.HOME -> "Home" to rememberVectorPainter(Icons.Filled.Home)
    Tab.SAVED -> "Saved" to rememberVectorPainter(Icons.Filled.Place)
    Tab.MAP -> "Map" to painterResource(ca.locationswitcher.app.R.drawable.ic_map)
    Tab.SETTINGS -> "Settings" to rememberVectorPainter(Icons.Filled.Settings)
}
