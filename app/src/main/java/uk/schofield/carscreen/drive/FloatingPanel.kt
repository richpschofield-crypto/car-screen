package uk.schofield.carscreen.drive

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import uk.schofield.carscreen.MainActivity
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The small panel that floats over Google Maps: your speed, the speed limit, and camera warnings.
 * Drag it to move it; tap it to go back to Car Screen.
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class FloatingPanel(private val context: Context) {

    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val sp = context.getSharedPreferences("car_screen", Context.MODE_PRIVATE)
    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()

    private val orange = Color.parseColor("#FF6A2E")
    private val black = Color.parseColor("#0A0503")
    private val red = Color.parseColor("#E5484D")

    private val speedText = TextView(context).apply {
        textSize = 40f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(orange)
        includeFontPadding = false
    }
    private val unitText = TextView(context).apply {
        textSize = 13f
        setTextColor(orange)
    }
    private val limitSign = LimitSignView(context)
    private val cameraBg = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(Color.parseColor("#D0021B")) }
    private var flashOn = false
    private var flashing = false
    private val flasher = object : Runnable {
        override fun run() {
            if (!flashing) return
            flashOn = !flashOn
            cameraBg.setColor(if (flashOn) Color.parseColor("#FF2A14") else Color.parseColor("#D0021B"))
            limitSign.flash = flashOn
            root.postDelayed(this, 330)
        }
    }
    private val cameraText = TextView(context).apply {
        textSize = 20f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        background = cameraBg
        visibility = View.GONE
    }

    private val root = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(10), dp(14), dp(10))
        background = GradientDrawable().apply {
            setColor(black)
            cornerRadius = dp(16).toFloat()
            setStroke(dp(2), orange)
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(speedText)
                addView(unitText)
            })
            addView(limitSign, LinearLayout.LayoutParams(dp(62), dp(62)).apply { leftMargin = dp(14) })
        }
        addView(row)
        addView(cameraText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
            gravity = Gravity.CENTER_HORIZONTAL
        })
    }

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = sp.getInt("panelX", dp(24))
        y = sp.getInt("panelY", dp(140))
    }

    private var shown = false

    init {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        root.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (dragging || abs(dx) > slop || abs(dy) > slop) {
                        dragging = true
                        params.x = startX + dx.roundToInt()
                        params.y = startY + dy.roundToInt()
                        if (shown) wm.updateViewLayout(root, params)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        sp.edit().putInt("panelX", params.x).putInt("panelY", params.y).apply()
                    } else {
                        context.startActivity(
                            Intent(context, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        )
                    }
                }
            }
            true
        }
    }

    fun show() {
        if (shown) return
        try {
            wm.addView(root, params)
            shown = true
        } catch (_: Exception) {}
    }

    fun hide() {
        setFlashing(false)
        if (!shown) return
        try { wm.removeView(root) } catch (_: Exception) {}
        shown = false
    }

    fun update(speedKmh: Double?, road: RoadState) {
        val mph = sp.getString("unit", "MPH") != "KMH"
        val speed = speedKmh?.let { if (mph) it / 1.609344 else it }?.roundToInt()
        val limit = road.limitMph?.let { if (mph) it else (it * 1.609344 / 10).roundToInt() * 10 }
        speedText.text = speed?.toString() ?: "–"
        unitText.text = if (mph) "mph" else "km/h"
        speedText.setTextColor(if (speed != null && limit != null && speed > limit + 1) red else orange)
        limitSign.limit = limit
        limitSign.visibility = if (limit != null) View.VISIBLE else View.GONE
        val cam = road.cameraAheadM
        if (cam != null) {
            cameraText.text = if (road.overNearCamera) "SLOW DOWN  $cam m" else "CAMERA  $cam m"
            cameraText.visibility = View.VISIBLE
        } else if (road.dataMissing) {
            cameraText.text = "NO CAMERA DATA"
            cameraText.visibility = View.VISIBLE
        } else {
            cameraText.visibility = View.GONE
        }
        setFlashing(cam != null && road.overNearCamera)
    }

    private fun setFlashing(on: Boolean) {
        if (on == flashing) return
        flashing = on
        root.removeCallbacks(flasher)
        flashOn = false
        cameraBg.setColor(Color.parseColor("#D0021B"))
        limitSign.flash = false
        if (on) root.post(flasher)
    }
}

/** A round UK speed-limit sign: white disc, red ring, black number. */
@SuppressLint("ViewConstructor")
class LimitSignView(context: Context) : View(context) {
    var limit: Int? = null
        set(v) { field = v; invalidate() }

    /** Flashes red (white number) when you're over the limit near a camera. */
    var flash: Boolean = false
        set(v) { field = v; invalidate() }

    private val flashRed = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF2A14") }

    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#D0021B"); style = Paint.Style.STROKE }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val l = limit ?: return
        val size = min(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val ringW = size * 0.12f
        canvas.drawCircle(cx, cy, size / 2f, if (flash) flashRed else white)
        ring.strokeWidth = ringW
        canvas.drawCircle(cx, cy, size / 2f - ringW / 2f, ring)
        text.textSize = size * (if (l >= 100) 0.34f else 0.42f)
        text.color = if (flash) Color.WHITE else Color.BLACK
        canvas.drawText(l.toString(), cx, cy - (text.descent() + text.ascent()) / 2f, text)
    }
}
