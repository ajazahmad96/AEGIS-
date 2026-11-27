package com.ajaz.aegis.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ajaz.aegis.data.prefs.ThemeMode

// AEGIS brand colours
val AegisBg = Color(0xFF0A0A0C)
val AegisAccent = Color(0xFF5B9BD5)

val StatusGreen = Color(0xFF6FCF97)
val StatusAmber = Color(0xFFF2C94C)

private val DarkScheme = darkColorScheme(
    primary = AegisAccent,
    onPrimary = Color(0xFF06121F),
    primaryContainer = Color(0xFF15283B),
    onPrimaryContainer = Color(0xFFD9E8F7),
    secondary = AegisAccent,
    background = AegisBg,
    onBackground = Color(0xFFE6E8EC),
    surface = AegisBg,
    onSurface = Color(0xFFE6E8EC),
    surfaceVariant = Color(0xFF16161C),
    onSurfaceVariant = Color(0xFF9CA1AC),
    outline = Color(0xFF2B2B34),
    outlineVariant = Color(0xFF1F1F27),
    error = Color(0xFFE57373),
    onError = Color(0xFF2A0A0A),
    errorContainer = Color(0xFF331A1D),
    onErrorContainer = Color(0xFFF5CACA)
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF2F6FAB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD7E7F6),
    onPrimaryContainer = Color(0xFF0B2236),
    secondary = Color(0xFF2F6FAB),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF14161A),
    surface = Color(0xFFF5F6F8),
    onSurface = Color(0xFF14161A),
    surfaceVariant = Color(0xFFE9EBEF),
    onSurfaceVariant = Color(0xFF59606B),
    outline = Color(0xFFC9CDD4),
    outlineVariant = Color(0xFFDDE0E5),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFF9DEDC),
    onErrorContainer = Color(0xFF410E0B)
)

private val AegisTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp)
)

@Composable
fun AegisTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = AegisTypography,
        content = content
    )
}
