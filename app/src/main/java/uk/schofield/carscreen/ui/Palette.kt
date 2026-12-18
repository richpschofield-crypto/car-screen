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
    /** The Racing look: black and orange glow, racing dials, glass panels, tilted map. */
    val racing: Boolean = false,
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

val RacingPalette = Palette(
    bg = Color(0xFF07080B),
    panel = Color(0xFF130A08),
    panel2 = Color(0xFF1A0D09),
    border = Color(0xFF3A1A10),
    text = Color(0xFFF6EFE9),
    muted = Color(0xFFB9A79C),
    accentBg = Color(0xFFFF5A24),
    accentText = Color(0xFF120806),
    redZone = Color(0xFFE1251B),
    ok = Color(0xFF4ADE80),
    warn = Color(0xFFE5484D),
    racing = true,
)

/** Racing orange used for glows, lit ticks and the value arc. */
val RacingOrange = Color(0xFFFF5A24)

fun paletteFor(mode: ColourMode) = if (mode == ColourMode.NIGHT) NightPalette else DayPalette

fun paletteFor(mode: ColourMode, look: uk.schofield.carscreen.Look) =
    if (look == uk.schofield.carscreen.Look.RACING) RacingPalette else paletteFor(mode)

val LocalPalette = staticCompositionLocalOf { DayPalette }

/** Smoked-glass panel fill for the Racing look: a warm dark top fading to near black. */
fun racingPanelBrush() = androidx.compose.ui.graphics.Brush.verticalGradient(
    listOf(Color(0xFF1A0D09), Color(0xFF0D0807))
)

/** Lit orange fill for primary buttons in the Racing look. */
fun racingAccentBrush() = androidx.compose.ui.graphics.Brush.verticalGradient(
    listOf(Color(0xFFFF6A2A), Color(0xFFE8360F))
)
