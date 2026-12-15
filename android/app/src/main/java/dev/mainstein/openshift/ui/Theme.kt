package dev.mainstein.openshift.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class Palette(
    val dark: Boolean,
    val bg: Color,
    val card: Color,
    val glass: Color,
    val line: Color,
    val dash: Color,
    val text: Color,
    val muted: Color,
    val chipOnBg: Color,
    val chipOnFg: Color,
    val pill: Color,
    val pillFg: Color,
    val okBg: Color,
    val okFg: Color,
    val glow: Float,
    val logoBg: Color,
    val logoLine: Color,
    val logoL1: Color,
    val logoL2: Color,
)

val Accent = Color(0xFF6C5CFF)
val Accent2 = Color(0xFF20C9A5)
val Blue = Color(0xFF4F7BFF)
val Danger = Color(0xFFE5484D)

val Light = Palette(
    dark = false, bg = Color(0xFFF5F6FA), card = Color.White, glass = Color(0xA6FFFFFF), line = Color(0xFFE3E5EE),
    dash = Color(0xFFC9CCE0), text = Color(0xFF141724), muted = Color(0xFF5F6478), chipOnBg = Color(0xFF141724),
    chipOnFg = Color.White, pill = Color(0x1F7C6CFF), pillFg = Color(0xFF5546E6), okBg = Color(0x2420C9A5),
    okFg = Color(0xFF0F8063), glow = 0.28f, logoBg = Color.White, logoLine = Color(0xFFE3E5EE),
    logoL1 = Color(0xFFCFCAFF), logoL2 = Color(0xFFA99FFF),
)

/** True black, for OLED screens. */
val Dark = Palette(
    dark = true, bg = Color.Black, card = Color(0xFF0B0B10), glass = Color(0x08FFFFFF), line = Color(0xFF1F2029),
    dash = Color(0xFF2E3040), text = Color(0xFFF2F3F8), muted = Color(0xFF9A9FB3), chipOnBg = Color(0xFFF2F3F8),
    chipOnFg = Color.Black, pill = Color(0x2E7C6CFF), pillFg = Color(0xFFB9B0FF), okBg = Color(0x2920C9A5),
    okFg = Color(0xFF4FE0BD), glow = 0.12f, logoBg = Color.Black, logoLine = Color(0xFF2A2B38),
    logoL1 = Color(0xFF4A3FB0), logoL2 = Color(0xFF6A5CF0),
)

val LocalPalette = staticCompositionLocalOf { Light }

@Composable
fun ShiftTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides if (dark) Dark else Light, content = content)
}
