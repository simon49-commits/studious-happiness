package ca.locationswitcher.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/*
 * Printed topographic maps use magenta for what is drawn over the terrain rather than found on it.
 * The app follows that rule: anything magenta is simulated.
 */
private val Light = lightColorScheme(
    primary = Color(0xFFA3127F), onPrimary = Color.White,
    primaryContainer = Color(0xFFFADDF0), onPrimaryContainer = Color(0xFF560041),
    secondary = Color(0xFF2C6846), onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE8D6), onSecondaryContainer = Color(0xFF12301F),
    background = Color(0xFFF6F8F4), onBackground = Color(0xFF17211C),
    surface = Color(0xFFF6F8F4), onSurface = Color(0xFF17211C),
    surfaceVariant = Color(0xFFE4EBE0), onSurfaceVariant = Color(0xFF4A574F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFBFCF9),
    surfaceContainer = Color(0xFFEDF2EA), surfaceContainerHigh = Color(0xFFFBFCF9),
    surfaceContainerHighest = Color(0xFFE4EBE0),
    outline = Color(0xFF75827A), outlineVariant = Color(0xFFCDD7CB),
    error = Color(0xFFB3261E), errorContainer = Color(0xFFFBE3DF), onErrorContainer = Color(0xFF5C120C),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF592D3), onPrimary = Color(0xFF4F003C),
    primaryContainer = Color(0xFF66134F), onPrimaryContainer = Color(0xFFFFD8EE),
    secondary = Color(0xFF95CFA9), onSecondary = Color(0xFF0B3620),
    secondaryContainer = Color(0xFF2A3D32), onSecondaryContainer = Color(0xFFD3E8D8),
    background = Color(0xFF12181A), onBackground = Color(0xFFE2E9E4),
    surface = Color(0xFF12181A), onSurface = Color(0xFFE2E9E4),
    surfaceVariant = Color(0xFF29343A), onSurfaceVariant = Color(0xFFB2BEB7),
    surfaceContainerLowest = Color(0xFF0D1214), surfaceContainerLow = Color(0xFF1A2225),
    surfaceContainer = Color(0xFF1C2528), surfaceContainerHigh = Color(0xFF222C30),
    surfaceContainerHighest = Color(0xFF29343A),
    outline = Color(0xFF839089), outlineVariant = Color(0xFF38454A),
    error = Color(0xFFFFB4A9), errorContainer = Color(0xFF5C1A14), onErrorContainer = Color(0xFFFFDAD4),
)

@Immutable
data class MapColors(val land: Color, val water: Color, val border: Color, val region: Color, val idle: Color)

private val LightMap = MapColors(Color(0xFFDCE8D6), Color(0xFFA9CFE0), Color(0xFF7D8F7C), Color(0xFFBCCDB8), Color(0xFF4A574F))
private val DarkMap = MapColors(Color(0xFF2B3A32), Color(0xFF14272F), Color(0xFF7C9084), Color(0xFF445549), Color(0xFFB2BEB7))

val LocalMapColors = staticCompositionLocalOf { LightMap }

/** Tabular figures, so digits don't shift while a pin is dragged. */
val CoordinateStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")

private val Type = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 33.sp, letterSpacing = (-0.4).sp),
        titleLarge = it.titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        labelLarge = it.labelLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    )
}

@Composable
fun SwitcherTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalMapColors provides if (dark) DarkMap else LightMap) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, content = content)
    }
}
