package ca.locationswitcher.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

private val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Returns an action that asks for location permission the first time it is used, and only then. */
@Composable
fun rememberLocate(onAllowed: () -> Unit, onDenied: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val allowed by rememberUpdatedState(onAllowed)
    val denied by rememberUpdatedState(onDenied)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.values.any { it }) allowed() else denied()
    }
    return {
        if (LOCATION.any { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) allowed()
        else launcher.launch(LOCATION)
    }
}
