package dev.ehssan.tabremote

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * One finger moves the pointer, a tap clicks, press-and-hold then move drags,
 * two fingers scroll, and a quick two-finger tap goes back.
 */
class Touchpad(ctx: Context) : View(ctx) {

    var sens = 1.5f
    var send: (String) -> Unit = {}

    private val d = resources.displayMetrics.density
    private val h = Handler(Looper.getMainLooper())
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    private var mode = 0 // 0 idle, 1 pending tap, 2 moving, 3 dragging, 4 scrolling, 6 finished multi-touch
    private var lx = 0f
    private var ly = 0f
    private var sx = 0f
    private var sy = 0f
    private var t0 = 0L
    private var accX = 0f
    private var accY = 0f
    private var scX = 0f
    private var scY = 0f
    private var lastScroll = 0L
    private var most = 0
    private var scrolled = false
    private var running = false
    private var down = false
    private var fx = 0f
    private var fy = 0f
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hint = Paint(Paint.ANTI_ALIAS_FLAG)

    init {
        bg.color = Color.rgb(24, 27, 38)
        edge.color = Color.rgb(54, 60, 82)
        edge.style = Paint.Style.STROKE
        edge.strokeWidth = 2f * d
        dot.color = Color.argb(70, 139, 92, 246)
        hint.color = Color.rgb(110, 118, 140)
        hint.textAlign = Paint.Align.CENTER
        hint.textSize = 15f * d
    }

    private val hold = Runnable {
        if (mode == 1) {
            mode = 3
            send("DS")
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            flush(false)
            if (running) h.postDelayed(this, 8)
        }
    }

    private fun f(v: Float) = String.format(Locale.US, "%.1f", v)

    private fun flush(all: Boolean) {
        if (accX != 0f || accY != 0f) {
            send("M " + f(accX) + " " + f(accY))
            accX = 0f
            accY = 0f
        }
        val now = System.currentTimeMillis()
        if ((scX != 0f || scY != 0f) && (all || now - lastScroll >= 90)) {
            send("SCR " + f(scX) + " " + f(scY))
            scX = 0f
            scY = 0f
            lastScroll = now
        }
    }

    private fun begin() {
        running = true
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onDraw(c: Canvas) {
        r.set(2f * d, 2f * d, width - 2f * d, height - 2f * d)
        c.drawRoundRect(r, 22f * d, 22f * d, bg)
        c.drawRoundRect(r, 22f * d, 22f * d, edge)
        if (down) {
            c.drawCircle(fx, fy, 34f * d, dot)
        } else {
            c.drawText("حرّك إصبعك هنا", width / 2f, height / 2f - 6f * d, hint)
            hint.textSize = 12f * d
            c.drawText("نقرة = ضغط · إصبعان = تمرير", width / 2f, height / 2f + 18f * d, hint)
            hint.textSize = 15f * d
        }
    }

    private fun cx(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getX(i)
        return s / e.pointerCount
    }

    private fun cy(e: MotionEvent): Float {
        var s = 0f
        for (i in 0 until e.pointerCount) s += e.getY(i)
        return s / e.pointerCount
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val slop = 8f * d
        fx = cx(e)
        fy = cy(e)
        down = e.actionMasked != MotionEvent.ACTION_UP && e.actionMasked != MotionEvent.ACTION_CANCEL
        invalidate()
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                mode = 1
                lx = e.x
                ly = e.y
                sx = e.x
                sy = e.y
                t0 = System.currentTimeMillis()
                most = 1
                scrolled = false
                accX = 0f
                accY = 0f
                scX = 0f
                scY = 0f
                h.postDelayed(hold, 450)
                begin()
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                h.removeCallbacks(hold)
                if (mode == 3) send("DE")
                flush(true)
                mode = 4
                most = maxOf(most, e.pointerCount)
                lx = cx(e)
                ly = cy(e)
            }

            MotionEvent.ACTION_MOVE -> {
                if (mode == 4) {
                    val x = cx(e)
                    val y = cy(e)
                    val dx = x - lx
                    val dy = y - ly
                    if (hypot(dx, dy) > 1f) scrolled = scrolled || hypot(x - sx, y - sy) > slop || abs(dx) + abs(dy) > 3f * d
                    scX += dx * 2.2f
                    scY += dy * 2.2f
                    lx = x
                    ly = y
                } else if (mode == 1 || mode == 2 || mode == 3) {
                    val x = e.x
                    val y = e.y
                    if (mode == 1 && hypot(x - sx, y - sy) > slop) {
                        mode = 2
                        h.removeCallbacks(hold)
                    }
                    if (mode == 2 || mode == 3) {
                        val dx = x - lx
                        val dy = y - ly
                        val v = hypot(dx, dy)
                        val gain = sens * (1f + min(v / (6f * d), 2.5f) * 0.5f)
                        accX += dx * gain
                        accY += dy * gain
                    }
                    lx = x
                    ly = y
                }
                flush(false)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (mode == 4 && e.pointerCount - 1 < 2) {
                    flush(true)
                    mode = 6
                }
            }

            MotionEvent.ACTION_UP -> {
                h.removeCallbacks(hold)
                val dur = System.currentTimeMillis() - t0
                flush(true)
                when (mode) {
                    1 -> if (dur < 350) {
                        send("TAP")
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }

                    3 -> send("DE")
                    4, 6 -> if (most >= 2 && !scrolled && dur < 300) {
                        send("BACK")
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    }
                }
                mode = 0
                running = false
            }

            MotionEvent.ACTION_CANCEL -> {
                h.removeCallbacks(hold)
                if (mode == 3) send("DE")
                mode = 0
                running = false
            }
        }
        return true
    }
}
