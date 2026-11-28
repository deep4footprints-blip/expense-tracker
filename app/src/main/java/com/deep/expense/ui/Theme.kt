package com.deep.expense.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.deep.expense.Store

/** Theme choice, observable so switching in Settings repaints the app instantly. */
object ThemeMode {
    var mode by mutableStateOf(runCatching { Store.prefs.themeMode }.getOrDefault("dark"))   // system | light | dark
}

/**
 * Axio-like palette in light and dark. Every colour is a getter on [dark], which is Compose state,
 * so all screens recolour the moment the theme changes.
 */
object Palette {
    var dark by mutableStateOf(false)
    private fun c(light: Long, night: Long) = if (dark) Color(night) else Color(light)
    val bg get() = c(0xFFF4F4F4, 0xFF000000)            // pure black on AMOLED
    val surface get() = c(0xFFFFFFFF, 0xFF0B0B0C)
    val surface2 get() = c(0xFFEDEDED, 0xFF171719)
    val line get() = c(0xFFE2E2E2, 0xFF222226)
    val text get() = c(0xFF0A0A0A, 0xFFFFFFFF)
    val muted get() = c(0xFF4E4E4E, 0xFFCFCFD6)          // higher contrast secondary text
    val faint get() = c(0xFF767676, 0xFF9C9CA4)
    val gold get() = c(0xFF7E2BD6, 0xFFB07CFF)     // accent (Axio purple)
    val up get() = c(0xFFE5484D, 0xFFFF6B6B)       // spend up / overdue
    val down get() = c(0xFF539600, 0xFF86CC3E)     // income / good (Axio green)
    val blue get() = c(0xFF4456E3, 0xFF7B8BFF)
    val tag get() = c(0xFF0047FF, 0xFF5C8DFF)
    val lime = Color(0xFFB4E300)
    val limeEnd = Color(0xFF6EC800)
    val heroTop get() = c(0xFF4A90E2, 0xFF2A63C9)
    val heroBottom get() = c(0xFF4A5FE2, 0xFF3B3FC4)
    val onAccent = Color.White
    val series get() = listOf(blue, Color(0xFFEA9648), Color(0xFF6EBA5B), Color(0xFFFF4D58), Color(0xFFAA00FF), Color(0xFF00BFA5), Color(0xFF6591ED), Color(0xFF72B9C2))
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val sys = isSystemInDarkTheme()
    val want = when (ThemeMode.mode) { "dark" -> true; "light" -> false; else -> sys }
    if (Palette.dark != want) Palette.dark = want
    val common = arrayOf(Palette.gold, Palette.blue)
    val scheme = if (Palette.dark) darkColorScheme(
        primary = common[0], onPrimary = Color.White, secondary = common[1], background = Palette.bg, onBackground = Palette.text,
        surface = Palette.surface, onSurface = Palette.text, surfaceVariant = Palette.surface2, onSurfaceVariant = Palette.muted,
        surfaceContainer = Palette.surface, surfaceContainerHigh = Palette.surface2, surfaceContainerHighest = Palette.surface2,
        surfaceContainerLow = Palette.surface, surfaceContainerLowest = Palette.bg, outline = Palette.line, outlineVariant = Palette.line, error = Palette.up,
    ) else lightColorScheme(
        primary = common[0], onPrimary = Color.White, secondary = common[1], background = Palette.bg, onBackground = Palette.text,
        surface = Palette.surface, onSurface = Palette.text, surfaceVariant = Palette.surface2, onSurfaceVariant = Palette.muted,
        surfaceContainer = Palette.surface, surfaceContainerHigh = Palette.surface2, surfaceContainerHighest = Palette.surface2,
        surfaceContainerLow = Palette.surface, surfaceContainerLowest = Palette.surface, outline = Palette.line, outlineVariant = Palette.line, error = Palette.up,
    )
    // Inter, bundled in the app, so phones with a custom system font (often serif-looking) still get crisp sans text
    val f = FontFamily(
        Font(com.deep.expense.R.font.inter_regular, FontWeight.Normal), Font(com.deep.expense.R.font.inter_medium, FontWeight.Medium),
        Font(com.deep.expense.R.font.inter_semibold, FontWeight.SemiBold), Font(com.deep.expense.R.font.inter_bold, FontWeight.Bold),
    )
    val t = Typography(
        displaySmall = TextStyle(fontFamily = f, fontWeight = FontWeight.Bold, fontSize = 32.sp, letterSpacing = (-0.5).sp),
        headlineSmall = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        titleSmall = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 14.sp),
        bodyLarge = TextStyle(fontFamily = f, fontSize = 15.sp, lineHeight = 21.sp),
        bodyMedium = TextStyle(fontFamily = f, fontSize = 14.sp, lineHeight = 19.sp),
        bodySmall = TextStyle(fontFamily = f, fontSize = 12.sp),
        labelLarge = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 14.sp),
        labelMedium = TextStyle(fontFamily = f, fontWeight = FontWeight.Medium, fontSize = 12.sp),
        labelSmall = TextStyle(fontFamily = f, fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    )
    MaterialTheme(colorScheme = scheme, typography = t) {
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalTextStyle provides t.bodyLarge, content = content)
    }
}
