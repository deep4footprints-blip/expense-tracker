package com.deep.expense.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** True-black editorial theme. */
object Palette {
    val bg = Color(0xFF000000)
    val surface = Color(0xFF0E0E0E)
    val surface2 = Color(0xFF161616)
    val line = Color(0xFF262626)
    val text = Color(0xFFF2F2F2)
    val muted = Color(0xFF9A9A9A)
    val faint = Color(0xFF5E5E5E)
    val gold = Color(0xFFE8C872)
    val up = Color(0xFFE26D5A)      // spend up = bad
    val down = Color(0xFF6CC28A)    // spend down = good
    val blue = Color(0xFF7FA7E8)
    val series = listOf(Color(0xFFE8C872), Color(0xFF7FA7E8), Color(0xFF6CC28A), Color(0xFFE26D5A), Color(0xFFB48CE0), Color(0xFF5FC6C6), Color(0xFFE59A5B), Color(0xFF9A9A9A))
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = Palette.gold, onPrimary = Color.Black, secondary = Palette.blue, background = Palette.bg, onBackground = Palette.text,
        surface = Palette.bg, onSurface = Palette.text, surfaceVariant = Palette.surface2, onSurfaceVariant = Palette.muted,
        surfaceContainer = Palette.surface, surfaceContainerHigh = Palette.surface2, surfaceContainerHighest = Palette.surface2,
        surfaceContainerLow = Palette.surface, surfaceContainerLowest = Palette.bg, outline = Palette.line, outlineVariant = Palette.line,
        error = Palette.up,
    )
    val serif = FontFamily.Serif
    val t = Typography(
        displaySmall = TextStyle(fontFamily = serif, fontWeight = FontWeight.Normal, fontSize = 40.sp, letterSpacing = (-0.5).sp),
        headlineSmall = TextStyle(fontFamily = serif, fontWeight = FontWeight.Normal, fontSize = 24.sp),
        titleLarge = TextStyle(fontFamily = serif, fontWeight = FontWeight.Normal, fontSize = 22.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 16.sp),
        bodyLarge = TextStyle(fontSize = 16.sp), bodyMedium = TextStyle(fontSize = 14.sp),
        labelSmall = TextStyle(fontSize = 11.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium),
    )
    MaterialTheme(colorScheme = scheme, typography = t, content = content)
}
