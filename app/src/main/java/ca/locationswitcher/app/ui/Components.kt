package ca.locationswitcher.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ca.locationswitcher.app.SetupStatus
import ca.locationswitcher.app.data.Profile
import ca.locationswitcher.app.geo.Cities
import ca.locationswitcher.app.geo.LatLon
import kotlin.math.roundToInt

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) = Text(
    text,
    modifier.padding(top = 28.dp, bottom = 8.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium,
)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun Dot(color: Color) = Box(Modifier.size(9.dp).background(color, CircleShape))

/** "Near Winnipeg, Canada", worked out on the phone. */
fun nearText(cities: Cities?, point: LatLon): String? {
    val (city, km) = cities?.nearest(point) ?: return null
    val place = "${city.name}, ${city.country}"
    return if (km < 8) "In or near $place" else "${km.roundToInt()} km from $place"
}

fun Profile.usedText(): String =
    if (lastUsedAt == null) "Added ${ago(createdAt)}" else "Used ${ago(lastUsedAt)}"

private fun ago(time: Long): String {
    val now = System.currentTimeMillis()
    if (now - time < DateUtils.MINUTE_IN_MILLIS) return "just now"
    return DateUtils.getRelativeTimeSpanString(time, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar { it.lowercase() }
        .let { s -> if (s.firstOrNull()?.isDigit() == true || s == "yesterday") s else "on " + s.replaceFirstChar { it.uppercase() } }
}

/** The three things Android needs before it accepts a simulated location, with live status. */
@Composable
fun SetupSteps(status: SetupStatus, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier) {
        SetupStep(
            // The mock app can only be chosen inside Developer options, so step 2 also proves step 1.
            1, status.developerOptions || status.mockApp, "Turn on Developer options",
            "Open Settings > About device > Version, then tap Build number 7 times.",
            "Open About device",
        ) { context.openSettings(Settings.ACTION_DEVICE_INFO_SETTINGS) }
        SetupStep(
            2, status.mockApp, "Choose the mock location app",
            "Open Settings > System & updates > Developer options > Select mock location app, then tap Location Switcher.",
            "Open Developer options",
        ) { context.openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }
        SetupStep(
            3, status.locationOn, "Keep Location turned on",
            "Android gives apps no location at all, real or simulated, while this is off.",
            "Open Location settings",
        ) { context.openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS) }
    }
}

/** What keeps a simulation alive while the app is closed. The last step can't be checked by an app, so it is only advice. */
@Composable
fun BackgroundSteps(status: SetupStatus, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    Column(modifier) {
        SetupStep(
            1, status.batteryUnrestricted && !status.backgroundBlocked, "Allow unrestricted battery use",
            if (status.backgroundBlocked) "Background activity is blocked for this app. Open App info > Battery usage and allow it."
            else "Android asks you to confirm. Without it, the phone may stop the simulation to save battery.",
            if (status.backgroundBlocked) "Open App info" else "Allow",
        ) {
            if (status.backgroundBlocked) context.openAppSettings()
            else context.openSettings(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", context.packageName, null))
        }
        SetupStep(
            2, status.notificationsOn, "Allow notifications",
            "The notification shows that a simulation is on, and tells you if Android stops it.",
            "Open App info",
        ) { context.openAppSettings() }
        SetupStep(
            3, null, "Set the OxygenOS options",
            "In App info > Battery usage, allow background activity and auto launch. In Recents, open this app's menu and tap Lock. " +
                "Android doesn't let apps check these, so there is no check mark.",
            "Open App info",
        ) { context.openAppSettings() }
    }
}

/** [checked] is null for a step the app can't check. */
@Composable
private fun SetupStep(number: Int, checked: Boolean?, title: String, help: String, action: String, onClick: () -> Unit) {
    val done = checked == true
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Surface(
            shape = CircleShape,
            color = if (done) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = if (done) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(28.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (done) Icon(Icons.Filled.Check, "Done", Modifier.size(18.dp))
                else Text("$number", style = MaterialTheme.typography.labelLarge)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.padding(top = 3.dp), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            if (!done) {
                Muted(help, Modifier.padding(top = 2.dp))
                TextButton(onClick, modifier = Modifier.offsetStart()) { Text(action) }
            }
        }
    }
}

/** Lines a text button's label up with the text above it. */
fun Modifier.offsetStart(): Modifier = offset(x = (-12).dp)

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(text) },
    confirmButton = {
        TextButton({ onDismiss(); onConfirm() }, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(confirm) }
    },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

fun Context.openSettings(action: String, uri: Uri? = null) {
    try {
        startActivity(Intent(action, uri))
    } catch (e: ActivityNotFoundException) {
        startActivity(Intent(Settings.ACTION_SETTINGS))
    }
}

fun Context.openAppSettings() = openSettings(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
