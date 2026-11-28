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

/** Axio-like light theme: soft grey backdrop, white cards, near-black text, green income, purple/blue accents. */
object Palette {
    val bg = Color(0xFFF4F4F4)
    val surface = Color(0xFFFFFFFF)
    val surface2 = Color(0xFFF2F2F2)
    val line = Color(0xFFE7E7E7)
    val text = Color(0xFF161616)
    val muted = Color(0xFF737373)
    val faint = Color(0xFFA9A9A9)
    val gold = Color(0xFF7E2BD6)     // accent (Axio purple) — kept the old name so every screen picks it up
    val up = Color(0xFFE5484D)       // spend up / overdue
    val down = Color(0xFF539600)     // income / good (Axio green)
    val blue = Color(0xFF4456E3)
    val tag = Color(0xFF0047FF)
    val lime = Color(0xFFB4E300)
    val limeEnd = Color(0xFF6EC800)
    val heroTop = Color(0xFF4A90E2)
    val heroBottom = Color(0xFF4A5FE2)
    val series = listOf(Color(0xFF4456E3), Color(0xFFEA9648), Color(0xFF6EBA5B), Color(0xFFFF4D58), Color(0xFFAA00FF), Color(0xFF00BFA5), Color(0xFF6591ED), Color(0xFF72B9C2))
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val scheme = androidx.compose.material3.lightColorScheme(
        primary = Palette.gold, onPrimary = Color.White, secondary = Palette.blue, background = Palette.bg, onBackground = Palette.text,
        surface = Palette.surface, onSurface = Palette.text, surfaceVariant = Palette.surface2, onSurfaceVariant = Palette.muted,
        surfaceContainer = Palette.surface, surfaceContainerHigh = Palette.surface2, surfaceContainerHighest = Palette.surface2,
        surfaceContainerLow = Palette.surface, surfaceContainerLowest = Palette.surface, outline = Palette.line, outlineVariant = Palette.line,
        error = Palette.up,
    )
    val t = Typography(
        displaySmall = TextStyle(fontWeight = FontWeight.Bold, fontSize = 34.sp, letterSpacing = (-0.5).sp),
        headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
        titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        bodyLarge = TextStyle(fontSize = 15.sp), bodyMedium = TextStyle(fontSize = 14.sp),
        labelSmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    )
    MaterialTheme(colorScheme = scheme, typography = t, content = content)
}
