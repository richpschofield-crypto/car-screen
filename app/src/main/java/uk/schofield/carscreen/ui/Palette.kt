package uk.schofield.carscreen.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import uk.schofield.carscreen.ColourMode

/** Colours from the signed-off mock-ups: orange by day, orange-on-black by night. */
data class Palette(
    val bg: Color,
    val panel: Color,
    val panel2: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accentBg: Color,
    val accentText: Color,
    val redZone: Color,
    val ok: Color,
    val warn: Color,
)

val DayPalette = Palette(
    bg = Color(0xFFE4501C),
    panel = Color(0xFFEE6C38),
    panel2 = Color(0xFFF07A48),
    border = Color(0xFFB83C10),
    text = Color(0xFF1A0A04),
    muted = Color(0xFF2A0F05),
    accentBg = Color(0xFF1A0A04),
    accentText = Color(0xFFFF9A6A),
    redZone = Color(0xFF8B0A0A),
    ok = Color(0xFF0B5D2E),
    warn = Color(0xFF7A0F0F),
)

val NightPalette = Palette(
    bg = Color(0xFF0A0503),
    panel = Color(0xFF170A05),
    panel2 = Color(0xFF1E0E06),
    border = Color(0xFF3A1A0C),
    text = Color(0xFFFF6A2E),
    muted = Color(0xFFD2602F),
    accentBg = Color(0xFFFF6A2E),
    accentText = Color(0xFF0A0503),
    redZone = Color(0xFFE5484D),
    ok = Color(0xFF4ADE80),
    warn = Color(0xFFE5484D),
)

fun paletteFor(mode: ColourMode) = if (mode == ColourMode.NIGHT) NightPalette else DayPalette

val LocalPalette = staticCompositionLocalOf { DayPalette }
