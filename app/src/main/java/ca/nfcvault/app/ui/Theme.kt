package ca.nfcvault.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ca.nfcvault.app.R

/** Circuit-board green and antenna copper: the two materials inside every NFC tag. */
val Board = Color(0xFF0E4B3C)
val BoardDeep = Color(0xFF0A3A2E)
val Copper = Color(0xFFE8A06A)
val OnBoard = Color(0xFFF1F6F2)
val OnBoardMuted = Color(0xFFB4CDC2)

private val Light = lightColorScheme(
    primary = Board, onPrimary = OnBoard,
    primaryContainer = Color(0xFFD3E7DD), onPrimaryContainer = BoardDeep,
    secondary = Color(0xFF9A4F1E), onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E7DD), onSecondaryContainer = BoardDeep,
    tertiary = Color(0xFF9A4F1E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFBE3D1), onTertiaryContainer = Color(0xFF5A2B0D),
    background = Color(0xFFF3F6F4), onBackground = Color(0xFF14211C),
    surface = Color(0xFFF3F6F4), onSurface = Color(0xFF14211C),
    surfaceVariant = Color(0xFFE2E9E5), onSurfaceVariant = Color(0xFF4A5A53),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFEAF0EC), surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFE2E9E5),
    inverseSurface = Color(0xFF22302A), inverseOnSurface = Color(0xFFEAF0EC),
    outline = Color(0xFF75867E), outlineVariant = Color(0xFFD0DAD5),
    error = Color(0xFFB3261E), onError = Color.White, errorContainer = Color(0xFFFBE0DD), onErrorContainer = Color(0xFF6E130D)
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8FD3B8), onPrimary = Color(0xFF06291F),
    primaryContainer = Color(0xFF1C5746), onPrimaryContainer = Color(0xFFD3E7DD),
    secondary = Copper, onSecondary = Color(0xFF3C1C07),
    secondaryContainer = Color(0xFF1C4A3C), onSecondaryContainer = Color(0xFFD3E7DD),
    tertiary = Copper, onTertiary = Color(0xFF3C1C07),
    tertiaryContainer = Color(0xFF55301A), onTertiaryContainer = Color(0xFFFBE3D1),
    background = Color(0xFF0B1512), onBackground = Color(0xFFE3EBE6),
    surface = Color(0xFF0B1512), onSurface = Color(0xFFE3EBE6),
    surfaceVariant = Color(0xFF26332E), onSurfaceVariant = Color(0xFFA9BAB2),
    surfaceContainerLowest = Color(0xFF14201C), surfaceContainerLow = Color(0xFF14201C),
    surfaceContainer = Color(0xFF111C18), surfaceContainerHigh = Color(0xFF1B2924), surfaceContainerHighest = Color(0xFF26332E),
    inverseSurface = Color(0xFFDCE6E1), inverseOnSurface = Color(0xFF14211C),
    outline = Color(0xFF7C8E86), outlineVariant = Color(0xFF2C3A35),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF5C1A15), onErrorContainer = Color(0xFFFFDAD6)
)

private val Barlow = FontFamily(Font(R.font.barlow_500, FontWeight.Medium), Font(R.font.barlow_600, FontWeight.SemiBold))

private fun head(size: Int, line: Int) =
    TextStyle(fontFamily = Barlow, fontWeight = FontWeight.SemiBold, fontSize = size.sp, lineHeight = line.sp)

private val Type = Typography(
    headlineLarge = head(32, 36), headlineMedium = head(28, 32), headlineSmall = head(24, 28),
    titleLarge = head(22, 26), titleMedium = head(18, 22), titleSmall = head(16, 20),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp)
)

@Composable
fun VaultTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light,
    typography = Type,
    shapes = Shapes(small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(20.dp)),
    content = content
)
