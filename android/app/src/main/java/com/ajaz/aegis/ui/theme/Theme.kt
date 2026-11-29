package com.ajaz.aegis.ui.theme

import android.app.Activity
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.ajaz.aegis.data.prefs.MotionMode
import com.ajaz.aegis.data.prefs.ThemeMode

/* =====================================================================
   AEGIS design tokens - same values as the web design system (index.html).
   Colours, shapes and motion are defined here and nowhere else.
   ===================================================================== */

val AegisBlue = Color(0xFF5B9BD5)          // brand accent
val AegisBlueStrong = Color(0xFF3478B8)    // filled controls

@Immutable
class AegisColors(
    val isDark: Boolean,
    val bg: Color, val surface: Color, val surface2: Color, val btn: Color, val hairline: Color,
    val ink: Color, val muted: Color,
    val accent: Color, val accentStrong: Color, val navy: Color, val accentSoft: Color,
    val danger: Color, val success: Color, val warning: Color,
    val bubbleBg: Color, val bubbleBorder: Color, val scrim: Color
)

val LightAegisColors = AegisColors(
    isDark = false,
    bg = Color(0xFFF5F7FA), surface = Color(0xFFFFFFFF), surface2 = Color(0xFFEEF1F5), btn = Color(0xFFE8ECF1), hairline = Color(0xFFE1E6EC),
    ink = Color(0xFF15191F), muted = Color(0xFF7B8490),
    accent = Color(0xFF3478B8), accentStrong = Color(0xFF3478B8), navy = Color(0xFF1E4A75), accentSoft = Color(0x245B9BD5),
    danger = Color(0xFFD64545), success = Color(0xFF2E9E5B), warning = Color(0xFFB7791F),
    bubbleBg = Color(0xFFE3EEF9), bubbleBorder = Color(0x333478B8), scrim = Color(0x6B0F1620)
)

val DarkAegisColors = AegisColors(
    isDark = true,
    bg = Color(0xFF0E1116), surface = Color(0xFF171B22), surface2 = Color(0xFF1F242D), btn = Color(0xFF232933), hairline = Color(0xFF2A313C),
    ink = Color(0xFFEDF0F4), muted = Color(0xFF8C95A3),
    accent = Color(0xFF6FAEE3), accentStrong = Color(0xFF4A90D0), navy = Color(0xFF3A78B5), accentSoft = Color(0x295B9BD5),
    danger = Color(0xFFF07070), success = Color(0xFF4CC380), warning = Color(0xFFE0A94A),
    bubbleBg = Color(0xFF1D3550), bubbleBorder = Color(0x4D5B9BD5), scrim = Color(0x99000000)
)

val LocalAegisColors = staticCompositionLocalOf { LightAegisColors }
val LocalReducedMotion = staticCompositionLocalOf { false }

object Aegis {
    val colors: AegisColors @Composable @ReadOnlyComposable get() = LocalAegisColors.current
    val reducedMotion: Boolean @Composable @ReadOnlyComposable get() = LocalReducedMotion.current
}

/** Motion helpers: with reduced motion everything becomes instant (opacity-only changes stay gentle). */
@Composable
fun <T> aegisTween(millis: Int = 280) = tween<T>(durationMillis = if (Aegis.reducedMotion) 0 else millis)

private fun systemAnimationsOff(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

private fun materialScheme(c: AegisColors) =
    if (c.isDark) darkColorScheme(
        primary = c.accentStrong, onPrimary = Color.White, primaryContainer = c.bubbleBg, onPrimaryContainer = c.ink,
        background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.surface2, onSurfaceVariant = c.muted, outline = c.hairline, outlineVariant = c.hairline,
        error = c.danger, surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface2
    ) else lightColorScheme(
        primary = c.accentStrong, onPrimary = Color.White, primaryContainer = c.bubbleBg, onPrimaryContainer = c.ink,
        background = c.bg, onBackground = c.ink, surface = c.bg, onSurface = c.ink,
        surfaceVariant = c.surface2, onSurfaceVariant = c.muted, outline = c.hairline, outlineVariant = c.hairline,
        error = c.danger, surfaceContainer = c.surface, surfaceContainerHigh = c.surface, surfaceContainerHighest = c.surface2
    )

private val AegisTypography = Typography(
    headlineSmall = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.4.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.4.sp)
)

@Composable
fun AegisTheme(theme: ThemeMode, motion: MotionMode, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (theme) {
        ThemeMode.Dark -> true
        ThemeMode.Light -> false
        ThemeMode.System -> isSystemInDarkTheme()
    }
    val reduced = when (motion) {
        MotionMode.Reduced -> true
        MotionMode.Normal -> false
        MotionMode.System -> systemAnimationsOff(context)
    }
    val colors = if (dark) DarkAegisColors else LightAegisColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val c = WindowCompat.getInsetsController(window, view)
                c.isAppearanceLightStatusBars = !dark
                c.isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalAegisColors provides colors, LocalReducedMotion provides reduced) {
        MaterialTheme(colorScheme = materialScheme(colors), typography = AegisTypography, content = content)
    }
}
