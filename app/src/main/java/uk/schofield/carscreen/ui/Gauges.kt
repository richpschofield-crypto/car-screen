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
fun DigitalGauges(speed: Int?, unitLabel: String, rpm: Double?, fuelPct: Double?, modifier: Modifier = Modifier, boostBar: Double? = null) {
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
