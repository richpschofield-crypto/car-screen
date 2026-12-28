package uk.schofield.carscreen.ui

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private const val START_ANGLE = 135f
private const val SWEEP = 270f

/**
 * A round classic dial: [max] is the top of the scale, [labelEvery] how often numbers appear,
 * [redFrom] where the red zone starts (null for none). [value] null shows the needle at rest.
 */
@Composable
fun ClassicDial(
    value: Double?,
    max: Double,
    labelEvery: Double,
    minorEvery: Double,
    labelScale: Double,
    redFrom: Double?,
    title: String,
    reading: String,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    if (p.racing) {
        RacingDial(value, max, labelEvery, minorEvery, labelScale, redFrom, title, reading, modifier)
        return
    }
    Canvas(modifier = modifier.aspectRatio(1f)) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)

        drawCircle(p.panel2, radius = r, center = c)
        drawCircle(p.border, radius = r, center = c, style = Stroke(width = r * 0.015f))

        val arcR = r * 0.86f
        val arcTopLeft = Offset(c.x - arcR, c.y - arcR)
        val arcSize = Size(arcR * 2, arcR * 2)
        drawArc(p.border, START_ANGLE, SWEEP, false, arcTopLeft, arcSize, style = Stroke(r * 0.02f))
        if (redFrom != null) {
            val startFrac = (redFrom / max).toFloat()
            drawArc(p.redZone, START_ANGLE + SWEEP * startFrac, SWEEP * (1 - startFrac), false,
                arcTopLeft, arcSize, style = Stroke(r * 0.06f))
        }

        // Tick marks
        var v = 0.0
        while (v <= max + 0.0001) {
            val major = isMultiple(v, labelEvery)
            val a = angleFor(v, max)
            val outer = arcR - r * 0.04f
            val inner = outer - (if (major) r * 0.12f else r * 0.06f)
            drawLine(p.text, pointAt(c, outer, a), pointAt(c, inner, a),
                strokeWidth = if (major) r * 0.022f else r * 0.01f, cap = StrokeCap.Round)
            if (major) drawLabel(fmt(v * labelScale), pointAt(c, inner - r * 0.13f, a), r * 0.12f, p.text)
            v += minorEvery
        }

        drawLabel(title, Offset(c.x, c.y + r * 0.38f), r * 0.10f, p.muted)
        drawLabel(reading, Offset(c.x, c.y + r * 0.62f), r * 0.2f, p.text, bold = true)

        // Needle
        val shown = (value ?: 0.0).coerceIn(0.0, max)
        val a = angleFor(shown, max)
        drawLine(p.text, pointAt(c, -r * 0.12f, a), pointAt(c, arcR - r * 0.08f, a),
            strokeWidth = r * 0.035f, cap = StrokeCap.Round)
        drawCircle(p.text, radius = r * 0.07f, center = c)
    }
}

private fun isMultiple(v: Double, step: Double): Boolean {
    val q = v / step
    return kotlin.math.abs(q - Math.round(q)) < 0.001
}

private fun fmt(v: Double): String = if (v == Math.floor(v)) v.toInt().toString() else "%.1f".format(v)

private fun angleFor(v: Double, max: Double): Float = START_ANGLE + SWEEP * (v / max).toFloat()

private fun pointAt(c: Offset, radius: Float, angleDeg: Float): Offset {
    val rad = Math.toRadians(angleDeg.toDouble())
    return Offset(c.x + radius * cos(rad).toFloat(), c.y + radius * sin(rad).toFloat())
}

private fun DrawScope.drawLabel(text: String, at: Offset, sizePx: Float, colour: Color, bold: Boolean = false) {
    val paint = Paint().apply {
        isAntiAlias = true
        color = colour.toArgb()
        textSize = sizePx
        textAlign = Paint.Align.CENTER
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
    drawContext.canvas.nativeCanvas.drawText(text, at.x, at.y + sizePx * 0.35f, paint)
}

/** Horizontal fuel gauge with E and F, or a dash if the car doesn't report fuel. */
@Composable
fun FuelBar(fuelPct: Double?, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    if (p.racing) { RacingFuel(fuelPct, modifier); return }
    Column(
        modifier
            .background(p.panel, RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Fuel", color = p.muted, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            Text(fuelPct?.let { "${it.toInt()}%" } ?: "–", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("E", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Box(
                Modifier
                    .weight(1f)
                    .height(16.dp)
                    .background(p.border, RoundedCornerShape(8.dp))
            ) {
                val frac = ((fuelPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                if (frac > 0f) Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(frac)
                        .background(if (frac < 0.15f) p.redZone else p.text, RoundedCornerShape(8.dp))
                )
            }
            Text("F", color = p.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Digital gauges: very large speed, revs as a segmented bar, fuel as a percentage. */
@Composable
fun DigitalGauges(speed: Int?, unitLabel: String, rpm: Double?, fuelPct: Double?, modifier: Modifier = Modifier, boostBar: Double? = null, gear: uk.schofield.carscreen.obd.GearState = uk.schofield.carscreen.obd.GearState()) {
    val p = LocalPalette.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(
            Modifier
                .weight(1.2f)
                .fillMaxHeight()
                .background(p.panel, RoundedCornerShape(20.dp))
                .border(1.dp, p.border, RoundedCornerShape(20.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            GearBadge(gear, Modifier.padding(bottom = 10.dp), small = true)
            Text("Speed", color = p.muted, fontSize = 18.sp)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(speed?.toString() ?: "–", color = p.text, fontSize = 150.sp, fontWeight = FontWeight.Bold, lineHeight = 150.sp)
                Text(" $unitLabel", color = p.muted, fontSize = 30.sp, modifier = Modifier.padding(bottom = 24.dp))
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(p.panel, RoundedCornerShape(20.dp))
                    .border(1.dp, p.border, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                Text("Revs", color = p.muted, fontSize = 18.sp)
                Text(rpm?.let { "%,d".format(it.toInt()) + " rpm" } ?: "–", color = p.text, fontSize = 48.sp, fontWeight = FontWeight.Bold)
                RevSegments(rpm)
                if (boostBar != null) Text("Boost %.1f bar".format(boostBar), color = p.muted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(p.panel, RoundedCornerShape(20.dp))
                    .border(1.dp, p.border, RoundedCornerShape(20.dp))
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
            ) {
                Text("Fuel", color = p.muted, fontSize = 18.sp)
                Text(fuelPct?.let { "${it.toInt()}%" } ?: "–", color = p.text, fontSize = 48.sp, fontWeight = FontWeight.Bold)
                Box(Modifier.fillMaxWidth().height(18.dp).background(p.border, RoundedCornerShape(9.dp))) {
                    val frac = ((fuelPct ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f)
                    if (frac > 0f) Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(p.text, RoundedCornerShape(9.dp)))
                }
            }
        }
    }
}

@Composable
private fun RevSegments(rpm: Double?) {
    val p = LocalPalette.current
    val lit = (((rpm ?: 0.0) / 6000.0) * 12).toInt().coerceIn(0, 12)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        for (i in 0 until 12) {
            val red = i >= 10
            val colour = when {
                i < lit && red -> p.redZone
                i < lit -> p.text
                red -> p.redZone.copy(alpha = 0.35f)
                else -> p.border
            }
            Box(Modifier.weight(1f).height(22.dp).background(colour, RoundedCornerShape(4.dp)))
        }
    }
}

/** Small speed readout used on the map-only layout. */
@Composable
fun SpeedPill(speed: Int?, unitLabel: String, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(
        modifier
            .background(p.panel2, RoundedCornerShape(12.dp))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(speed?.toString() ?: "–", color = p.text, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Text(" $unitLabel", color = p.muted, fontSize = 15.sp, modifier = Modifier.padding(bottom = 6.dp))
    }
}

@Composable
fun FillBox(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}


// ---------------- Racing look ----------------

/**
 * Racing dial: dark face, a glowing orange arc up to the reading, ticks lit up to the needle,
 * a short glowing pointer, and the reading large in a centre hub.
 */
@Composable
private fun RacingDial(
    value: Double?,
    max: Double,
    labelEvery: Double,
    minorEvery: Double,
    labelScale: Double,
    redFrom: Double?,
    title: String,
    reading: String,
    modifier: Modifier,
) {
    val p = LocalPalette.current
    Canvas(modifier = modifier.aspectRatio(1f)) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2f, size.height / 2f)
        val shown = (value ?: 0.0).coerceIn(0.0, max)
        val frac = (shown / max).toFloat()

        // Face
        drawCircle(
            androidx.compose.ui.graphics.Brush.radialGradient(
                listOf(Color(0xFF1E110C), Color(0xFF0C0706)), center = Offset(c.x, c.y - r * 0.2f), radius = r * 1.1f,
            ),
            radius = r, center = c,
        )
        drawCircle(Color(0xFF2E170F), radius = r, center = c, style = Stroke(r * 0.012f))

        val arcR = r * 0.84f
        val tl = Offset(c.x - arcR, c.y - arcR)
        val sz = Size(arcR * 2, arcR * 2)
        // Track, red zone, then the lit arc with a soft glow underneath.
        drawArc(Color(0xFF22110B), START_ANGLE, SWEEP, false, tl, sz, style = Stroke(r * 0.06f, cap = StrokeCap.Round))
        if (redFrom != null) {
            val sf = (redFrom / max).toFloat()
            drawArc(p.redZone.copy(alpha = 0.55f), START_ANGLE + SWEEP * sf, SWEEP * (1 - sf), false, tl, sz, style = Stroke(r * 0.06f))
        }
        if (frac > 0f) {
            drawArc(RacingOrange.copy(alpha = 0.22f), START_ANGLE, SWEEP * frac, false, tl, sz, style = Stroke(r * 0.16f, cap = StrokeCap.Round))
            drawArc(RacingOrange.copy(alpha = 0.35f), START_ANGLE, SWEEP * frac, false, tl, sz, style = Stroke(r * 0.10f, cap = StrokeCap.Round))
            drawArc(RacingOrange, START_ANGLE, SWEEP * frac, false, tl, sz, style = Stroke(r * 0.06f, cap = StrokeCap.Round))
        }

        // Ticks and numbers
        var v = 0.0
        while (v <= max + 0.0001) {
            val major = isMultiple(v, labelEvery)
            val a = angleFor(v, max)
            val outer = arcR - r * 0.09f
            val inner = outer - (if (major) r * 0.11f else r * 0.055f)
            val lit = v <= shown + 0.0001 && value != null
            val inRed = redFrom != null && v >= redFrom
            val col = when {
                inRed -> p.redZone
                lit -> Color(0xFFFF7A3D)
                major -> Color(0xFFD8C6BB)
                else -> Color(0xFF5B463D)
            }
            drawLine(col, pointAt(c, outer, a), pointAt(c, inner, a), strokeWidth = if (major) r * 0.02f else r * 0.011f, cap = StrokeCap.Round)
            if (major) drawLabel(fmt(v * labelScale), pointAt(c, inner - r * 0.12f, a), r * 0.105f,
                if (inRed) p.redZone else if (lit) Color(0xFFFF9A6B) else Color(0xFF8D7568))
            v += minorEvery
        }

        // Short pointer riding just inside the arc, with a glow.
        if (value != null) {
            val a = angleFor(shown, max)
            val from = pointAt(c, arcR - r * 0.30f, a)
            val to = pointAt(c, arcR - r * 0.10f, a)
            drawLine(RacingOrange.copy(alpha = 0.35f), from, to, strokeWidth = r * 0.075f, cap = StrokeCap.Round)
            drawLine(RacingOrange, from, to, strokeWidth = r * 0.03f, cap = StrokeCap.Round)
        }

        // Centre hub with the reading
        drawCircle(Color(0xFF0C0706), radius = r * 0.40f, center = c)
        drawCircle(Color(0xFF3A1A10), radius = r * 0.40f, center = c, style = Stroke(r * 0.012f))
        drawLabel(reading, Offset(c.x, c.y - r * 0.02f), r * if (reading.length > 3) 0.24f else 0.36f, p.text, bold = true)
        drawLabel(title.uppercase(), Offset(c.x, c.y + r * 0.24f), r * 0.075f, p.muted)
    }
}

/** Racing fuel gauge: a row of LED-style segments, E ½ F underneath. */
@Composable
private fun RacingFuel(fuelPct: Double?, modifier: Modifier) {
    val p = LocalPalette.current
    val segs = 20
    val lit = (((fuelPct ?: 0.0) / 100.0) * segs).toInt().coerceIn(0, segs)
    val low = fuelPct != null && fuelPct < 15.0
    Column(
        modifier
            .background(racingPanelBrush(), RoundedCornerShape(16.dp))
            .border(1.dp, p.border, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("FUEL", color = p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Text(fuelPct?.let { "${it.toInt()}%" } ?: "–", color = p.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (i in 0 until segs) {
                val on = i < lit
                Box(
                    Modifier.weight(1f).height(20.dp).background(
                        when {
                            on && low -> p.redZone
                            on -> RacingOrange
                            else -> Color(0xFF24120C)
                        },
                        RoundedCornerShape(3.dp),
                    )
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("E", color = p.muted, fontSize = 13.sp)
            Text("½", color = p.muted, fontSize = 13.sp)
            Text("F", color = p.muted, fontSize = 13.sp)
        }
    }
}
