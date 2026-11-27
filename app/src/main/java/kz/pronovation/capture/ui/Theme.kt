package kz.pronovation.capture.ui

import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kz.pronovation.capture.R

private val inter = FontFamily(Font(R.font.inter_regular), Font(R.font.inter_semibold, FontWeight.SemiBold))
private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = inter, fontWeight = weight, fontSize = size.sp, lineHeight = height.sp)
internal val studioType = Typography(
    headlineMedium = type(30, 37, FontWeight.SemiBold), headlineSmall = type(24, 31, FontWeight.SemiBold),
    titleLarge = type(21, 28, FontWeight.SemiBold), titleMedium = type(16, 22, FontWeight.SemiBold),
    titleSmall = type(14, 20, FontWeight.SemiBold), bodyLarge = type(16, 24), bodyMedium = type(14, 21),
    bodySmall = type(12, 18), labelLarge = type(14, 20), labelMedium = type(12, 17), labelSmall = type(11, 16)
)
internal val technical = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp)

internal val Night = darkColorScheme(
    primary = Color(0xFF9BD4FF), onPrimary = Color(0xFF0E2940),
    primaryContainer = Color(0xFF284763), onPrimaryContainer = Color(0xFFCDE9FF),
    secondary = Color(0xFFAAC2D5), onSecondary = Color(0xFF162A39),
    secondaryContainer = Color(0xFF293A49), onSecondaryContainer = Color(0xFFDFEBF5),
    tertiary = Color(0xFF9DDBBE), tertiaryContainer = Color(0xFF203D36), onTertiaryContainer = Color(0xFFBFEBD4),
    background = Color(0xFF101720), onBackground = Color(0xFFE8EFF7),
    surface = Color(0xFF101720), onSurface = Color(0xFFE8EFF7),
    surfaceContainerLowest = Color(0xFF0F151D), surfaceContainerLow = Color(0xFF151E29),
    surfaceContainer = Color(0xFF1B2633), surfaceContainerHigh = Color(0xFF233141),
    surfaceContainerHighest = Color(0xFF2C3B4B), surfaceVariant = Color(0xFF263342),
    onSurfaceVariant = Color(0xFFB1BED0), outline = Color(0xFF8392A4), outlineVariant = Color(0xFF384857)
)
internal val Day = lightColorScheme(
    primary = Color(0xFF225D88), onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E9FC), onPrimaryContainer = Color(0xFF103956),
    secondary = Color(0xFF486175), secondaryContainer = Color(0xFFDEE8F1), onSecondaryContainer = Color(0xFF193446),
    tertiary = Color(0xFF29634B), tertiaryContainer = Color(0xFFD4EEDF), onTertiaryContainer = Color(0xFF164D38),
    background = Color(0xFFF3F6FA), onBackground = Color(0xFF172837),
    surface = Color(0xFFF3F6FA), onSurface = Color(0xFF172837),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF9FBFD),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFEAF0F6),
    surfaceContainerHighest = Color(0xFFE1EAF2), surfaceVariant = Color(0xFFE6EDF4),
    onSurfaceVariant = Color(0xFF45596C), outline = Color(0xFF748597), outlineVariant = Color(0xFFCED9E3)
)
