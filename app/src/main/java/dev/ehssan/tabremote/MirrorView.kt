package dev.ehssan.tabremote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import java.util.Locale

/** Shows the tablet screen; touches are sent as absolute touches on the tablet. */
class MirrorView(ctx: Context) : View(ctx) {

    var send: (String) -> Unit = {}
    private var bmp: Bitmap? = null
    private val dest = RectF()
    private val d = resources.displayMetrics.density
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pic = Paint(Paint.FILTER_BITMAP_FLAG)
    private val frame = RectF()
    private var down = false
    private var lastSend = 0L

    init {
        bg.color = Color.rgb(8, 9, 14)
        txt.color = Color.rgb(140, 148, 170)
        txt.textAlign = Paint.Align.CENTER
        txt.textSize = 15f * d
    }

    fun show(b: Bitmap) {
        bmp = b
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        frame.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(frame, 18f * d, 18f * d, bg)
        val b = bmp
        if (b == null) {
            c.drawText("جارٍ تحميل شاشة التابلت...", width / 2f, height / 2f, txt)
            dest.setEmpty()
            return
        }
        val s = minOf(width.toFloat() / b.width, height.toFloat() / b.height)
        val dw = b.width * s
        val dh = b.height * s
        dest.set((width - dw) / 2f, (height - dh) / 2f, (width + dw) / 2f, (height + dh) / 2f)
        c.drawBitmap(b, null, dest, pic)
    }

    private fun pos(e: MotionEvent): String {
        val x = ((e.x - dest.left) / dest.width()).coerceIn(0f, 1f)
        val y = ((e.y - dest.top) / dest.height()).coerceIn(0f, 1f)
        return String.format(Locale.US, "%.4f %.4f", x, y)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (dest.isEmpty) return true
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                down = true
                send("TD " + pos(e))
                lastSend = SystemClock.uptimeMillis()
            }

            MotionEvent.ACTION_MOVE -> {
                val now = SystemClock.uptimeMillis()
                if (down && e.pointerCount == 1 && now - lastSend >= 12) {
                    send("TM " + pos(e))
                    lastSend = now
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (down) send("TU " + pos(e))
                down = false
            }
        }
        return true
    }
}
