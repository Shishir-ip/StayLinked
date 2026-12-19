package com.shishir.staylinked.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// Monochrome palette — one restrained blue accent, semantic colors only where meaningful.
val Ink = Color(0xFF0A0A0B)
val Paper = Color(0xFFFFFFFF)
val Accent = Color(0xFF3B82F6)
val AccentDark = Color(0xFF60A5FA)
val LiveGreen = Color(0xFF22C55E)
val AlertRed = Color(0xFFEF4444)
val WarnAmber = Color(0xFFF59E0B)

private val LightColors = lightColorScheme(
    primary = Ink, onPrimary = Paper,
    secondary = Accent, onSecondary = Paper,
    background = Paper, onBackground = Ink,
    surface = Paper, onSurface = Ink,
    surfaceVariant = Color(0xFFF4F4F5), onSurfaceVariant = Color(0xFF52525B),
    surfaceContainer = Color(0xFFF7F7F8),
    surfaceContainerHigh = Color(0xFFF1F1F3),
    outline = Color(0xFFE4E4E7), outlineVariant = Color(0xFFEEEEF0),
    error = AlertRed, onError = Paper
)

private val DarkColors = darkColorScheme(
    primary = Paper, onPrimary = Ink,
    secondary = AccentDark, onSecondary = Ink,
    background = Ink, onBackground = Color(0xFFFAFAFA),
    surface = Color(0xFF121214), onSurface = Color(0xFFFAFAFA),
    surfaceVariant = Color(0xFF1C1C20), onSurfaceVariant = Color(0xFFA1A1AA),
    surfaceContainer = Color(0xFF161619),
    surfaceContainerHigh = Color(0xFF1E1E23),
    outline = Color(0xFF2C2C33), outlineVariant = Color(0xFF222228),
    error = AlertRed, onError = Paper
)

val SlShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private val SlTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, letterSpacing = (-0.5).sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 24.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp)
)

@Composable
fun StayLinkedTheme(themeMode: String = "system", content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val colors = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = colors, shapes = SlShapes, typography = SlTypography, content = content)
}