package com.muppets.tuner

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** The whole UI: a needle gauge from -50 to +50 cents, and the note name. */
class DialView(context: Context) : View(context) {

    /** When set, shown instead of the dial (e.g. permission prompts). */
    var message: String? = null
        set(value) { field = value; invalidate() }

    private var string: GuitarString? = null
    private var cents = 0.0          // latest reading, unclamped
    private var shownCents = 0f      // where the needle is drawn (smoothed)
    private var live = false         // is a note sounding right now?
    private var strum: StrumResult? = null   // last strum check, shown until the next note

    /** Called on a long press anywhere (used for debug recordings). */
    var onLongPress: (() -> Unit)? = null

    /** Called when a string in the row is tapped. */
    var onStringTapped: ((GuitarString) -> Unit)? = null

    /** String the tuner is locked to (outlined in the row), or null for auto. */
    var locked: GuitarString? = null
        set(value) {
            field = value
            strum = null
            if (value != null) {     // show the locked string straight away
                string = value
                cents = 0.0
                live = false
            }
            invalidate()
        }

    // Where the string row was last drawn, for hit-testing taps.
    private var rowY = 0f
    private var rowLeft = 0f
    private var slot = 0f

    fun showStrum(result: StrumResult) {
        strum = result
        live = false
        invalidate()
    }

    fun show(reading: Reading?) {
        if (reading != null) {
            strum = null
            string = reading.string
            cents = reading.cents
            live = true
        } else {
            live = false             // hold the last reading, but dimmed
        }
        invalidate()
    }

    private val arc = RectF()
    private val pill = RectF()
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(BACKGROUND)
        val w = width.toFloat()
        val h = height.toFloat()

        message?.let {
            text.color = FOREGROUND
            text.textSize = min(w, h) * 0.055f
            canvas.drawText(it, w / 2, h / 2, text)
            return
        }

        val r = min(w * 0.44f, h * 0.38f)
        val cx = w / 2
        val cy = h / 2 + r * 0.2f

        // Ease the needle towards the reading; keep animating until it arrives.
        val target = cents.coerceIn(-RANGE, RANGE).toFloat()
        shownCents += (target - shownCents) * 0.25f
        if (abs(target - shownCents) > 0.05f) postInvalidateOnAnimation()

        val inTune = live && string != null && abs(cents) <= IN_TUNE
        val dim = if (live) 255 else 90

        // Scale arc and the green "in tune" band.
        arc.set(cx - r, cy - r, cx + r, cy + r)
        stroke.strokeWidth = r * 0.012f
        stroke.color = SCALE
        canvas.drawArc(arc, (-90 - SWEEP).toFloat(), (2 * SWEEP).toFloat(), false, stroke)
        stroke.strokeWidth = r * 0.05f
        stroke.color = GREEN
        stroke.alpha = 110
        val band = (IN_TUNE / RANGE * SWEEP).toFloat()
        canvas.drawArc(arc, -90f - band, 2 * band, false, stroke)
        stroke.alpha = 255

        // Ticks every 5 cents; longer at 10s and 25s.
        stroke.color = SCALE
        for (c in -50..50 step 5) {
            val len = when {
                c % 25 == 0 -> 0.12f
                c % 10 == 0 -> 0.08f
                else -> 0.05f
            } * r
            stroke.strokeWidth = r * if (c % 25 == 0) 0.014f else 0.008f
            val a = angle(c.toFloat())
            canvas.drawLine(
                cx + r * sin(a), cy - r * cos(a),
                cx + (r - len) * sin(a), cy - (r - len) * cos(a),
                stroke,
            )
        }

        // Flat / sharp hints at either end.
        text.color = SCALE
        text.textSize = r * 0.13f
        val end = angle(RANGE.toFloat()) + 0.12f
        canvas.drawText("♭", cx - r * 0.9f * sin(end), cy - r * 0.9f * cos(end), text)
        canvas.drawText("♯", cx + r * 0.9f * sin(end), cy - r * 0.9f * cos(end), text)

        slot = 2 * r / STANDARD_TUNING.size
        rowLeft = cx - r
        rowY = cy + r * 1.02f

        strum?.let {
            drawStrum(canvas, it, cx, cy, r)
            return
        }

        // Needle and pivot.
        val a = angle(shownCents)
        stroke.color = if (inTune) GREEN else FOREGROUND
        stroke.alpha = dim
        stroke.strokeWidth = r * 0.025f
        canvas.drawLine(cx, cy, cx + r * 0.92f * sin(a), cy - r * 0.92f * cos(a), stroke)
        stroke.alpha = 255
        fill.color = FOREGROUND
        canvas.drawCircle(cx, cy, r * 0.045f, fill)

        // Row of all six strings, the one being tuned highlighted in a pill.
        val s = string
        text.textSize = r * 0.13f
        val textMid = (text.descent() + text.ascent()) / 2   // to centre text vertically
        STANDARD_TUNING.forEachIndexed { i, gs ->
            val x = cx - r + slot * (i + 0.5f)
            if (gs == s) {
                fill.color = if (inTune) GREEN else FOREGROUND
                fill.alpha = dim
                val half = slot * 0.36f
                pill.set(x - half, rowY - half, x + half, rowY + half)
                canvas.drawRoundRect(pill, half, half, fill)
                fill.alpha = 255
                text.color = BACKGROUND
            } else {
                text.color = if (gs == locked) FOREGROUND else SCALE
            }
            if (gs == locked) {
                val ring = slot * 0.46f
                pill.set(x - ring, rowY - ring, x + ring, rowY + ring)
                stroke.color = FOREGROUND
                stroke.strokeWidth = r * 0.012f
                canvas.drawRoundRect(pill, ring, ring, stroke)
            }
            canvas.drawText(label(gs), x, rowY - textMid, text)
        }

        // Big note name and cents readout.
        if (s == null) {
            text.color = SCALE
            text.textSize = r * 0.11f
            canvas.drawText("Play a string", cx, cy + r * 0.45f, text)
            text.textSize = r * 0.08f
            canvas.drawText("or tap one below to lock it", cx, cy + r * 0.62f, text)
            return
        }
        text.color = if (inTune) GREEN else FOREGROUND
        text.alpha = dim
        text.textSize = r * 0.42f
        val noteY = cy + r * 0.55f
        canvas.drawText(label(s), cx, noteY, text)

        text.textSize = r * 0.1f
        val c = cents.roundToInt()
        val label = when {
            c > RANGE -> "+$c¢  ·  loosen"
            c < -RANGE -> "$c¢  ·  tighten"
            c > 0 -> "+$c¢"
            else -> "$c¢"
        }
        canvas.drawText(label, cx, noteY + r * 0.2f, text)
        text.alpha = 255
    }

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            val i = ((e.x - rowLeft) / slot).toInt()
            val onRow = message == null && slot > 0f &&
                abs(e.y - rowY) < slot * 0.8f &&
                e.x >= rowLeft && i in STANDARD_TUNING.indices
            if (onRow) onStringTapped?.invoke(STANDARD_TUNING[i]) else performClick()
            return true
        }

        override fun onLongPress(e: MotionEvent) {
            val action = onLongPress ?: return
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            action()
        }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        return gestures.onTouchEvent(event) || super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    /** Strum result: every string green or red with its offset, plus a verdict. */
    private fun drawStrum(canvas: Canvas, st: StrumResult, cx: Float, cy: Float, r: Float) {
        text.textSize = r * 0.13f
        val textMid = (text.descent() + text.ascent()) / 2
        val half = slot * 0.36f
        STANDARD_TUNING.forEachIndexed { i, gs ->
            val x = rowLeft + slot * (i + 0.5f)
            val ok = st.passes(i)
            fill.color = if (ok) GREEN else RED
            pill.set(x - half, rowY - half, x + half, rowY + half)
            canvas.drawRoundRect(pill, half, half, fill)
            text.color = BACKGROUND
            text.textSize = r * 0.13f
            canvas.drawText(label(gs), x, rowY - textMid, text)
            text.color = if (ok) GREEN else RED
            text.textSize = r * 0.07f
            val c = st.cents[i]
            canvas.drawText(c?.let { "%+d".format(it.roundToInt()) } ?: "?", x, rowY + half + r * 0.11f, text)
        }
        val all = st.allInTune
        text.color = if (all) GREEN else FOREGROUND
        text.textSize = r * 0.2f
        canvas.drawText(if (all) "In tune ✓" else "Not quite", cx, cy + r * 0.45f, text)
        text.color = SCALE
        text.textSize = r * 0.08f
        canvas.drawText(if (all) "all six strings" else "tap a red string to fix it", cx, cy + r * 0.65f, text)
    }

    /** Guitarists' shorthand: low E is "E", high E is "e". */
    private fun label(gs: GuitarString) = if (gs == STANDARD_TUNING.last()) "e" else gs.note

    /** Needle angle in radians from vertical for a cents value. */
    private fun angle(c: Float): Float = Math.toRadians(c / RANGE * SWEEP).toFloat()

    private companion object {
        const val RANGE = 50.0       // cents at full deflection
        const val SWEEP = 60.0       // degrees either side of vertical
        const val IN_TUNE = 5.0      // cents counted as "in tune"
        val BACKGROUND = Color.rgb(0x12, 0x12, 0x12)
        val FOREGROUND = Color.rgb(0xEE, 0xEE, 0xEE)
        val SCALE = Color.rgb(0x77, 0x77, 0x77)
        val GREEN = Color.rgb(0x4C, 0xD9, 0x64)
        val RED = Color.rgb(0xFF, 0x5A, 0x4F)
    }
}
