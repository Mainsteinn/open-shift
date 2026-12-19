package dev.mainstein.convorra.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Fluent colours: a base surface, a content layer, cards and quiet controls. */
@Immutable
data class Palette(
    val dark: Boolean,
    val base: Color,
    val layer: Color,
    val card: Color,
    val line: Color,
    val ctl: Color,
    val ctlLine: Color,
    val navOn: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val onAccent: Color,
    val track: Color,
    val ok: Color,
    val bad: Color,
    val logoBg: Color,
    val logoLine: Color,
    val logoL1: Color,
    val logoL2: Color,
)

val Light = Palette(
    dark = false, base = Color(0xFFEEF1F6), layer = Color(0xFFF9F9FB), card = Color.White, line = Color(0xFFE5E7EC),
    ctl = Color.White, ctlLine = Color(0xFFD6D8DD), navOn = Color(0xFFE3E6EC), text = Color(0xFF1B1B1B),
    muted = Color(0xFF5C5C5C), accent = Color(0xFF005FB8), onAccent = Color.White, track = Color(0xFFE1E3E8),
    ok = Color(0xFF0F7B0F), bad = Color(0xFFC42B1C), logoBg = Color.White, logoLine = Color(0xFFDFE2E8),
    logoL1 = Color(0xFFCFCAFF), logoL2 = Color(0xFFA99FFF),
)

/** True black, for OLED screens. */
val Dark = Palette(
    dark = true, base = Color.Black, layer = Color.Black, card = Color(0xFF0C0C0E), line = Color(0xFF1F1F23),
    ctl = Color(0xFF141417), ctlLine = Color(0xFF2A2A2F), navOn = Color(0xFF18181C), text = Color(0xFFF3F3F3),
    muted = Color(0xFFA3A3A8), accent = Color(0xFF60CDFF), onAccent = Color.Black, track = Color(0xFF26262B),
    ok = Color(0xFF6CCB5F), bad = Color(0xFFFF99A4), logoBg = Color.Black, logoLine = Color(0xFF2A2B38),
    logoL1 = Color(0xFF4A3FB0), logoL2 = Color(0xFF6A5CF0),
)

val LocalPalette = staticCompositionLocalOf { Light }

@Composable
fun ConvorraTheme(dark: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalPalette provides if (dark) Dark else Light, content = content)
}
