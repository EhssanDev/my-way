package dev.ehssan.myway

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View

/** A piano with white and black keys covering C2..C7; the visible window can be moved by octaves. */
class PianoView(ctx: Context) : View(ctx) {

    companion object {
        const val TOTAL_WHITES = 36
        private val STEPS = intArrayOf(0, 2, 4, 5, 7, 9, 11)
        fun midiOfWhite(i: Int) = 36 + (i / 7) * 12 + STEPS[i % 7]
        private fun hasBlackAfter(i: Int) = (i % 7) in intArrayOf(0, 1, 3, 4, 5) && i + 1 < TOTAL_WHITES
    }

    var onKey: ((Int) -> Unit)? = null
    var first = 14
        private set
    var visibleWhites = 10
        private set

    private val pressed = HashMap<Int, Int>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    init {
        text.textAlign = Paint.Align.CENTER
        text.typeface = Typeface.DEFAULT_BOLD
        layoutDirection = LAYOUT_DIRECTION_LTR
    }

    fun shift(octaves: Int) {
        first = (first + octaves * 7).coerceIn(0, TOTAL_WHITES - visibleWhites)
        pressed.clear()
        invalidate()
    }

    fun canShift(octaves: Int): Boolean {
        val n = first + octaves * 7
        return n in 0..(TOTAL_WHITES - visibleWhites)
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val dp = resources.displayMetrics.density
        visibleWhites = (w / dp / 36f).toInt().coerceIn(7, 14)
        first = first.coerceIn(0, TOTAL_WHITES - visibleWhites)
    }

    private fun keyAt(x: Float, y: Float): Int {
        val ww = width.toFloat() / visibleWhites
        if (y < height * 0.6f) {
            for (i in 0 until visibleWhites) {
                val wi = first + i
                if (!hasBlackAfter(wi)) continue
                val cx = (i + 1) * ww
                if (x >= cx - ww * 0.3f && x <= cx + ww * 0.3f) return midiOfWhite(wi) + 1
            }
        }
        val i = (x / ww).toInt().coerceIn(0, visibleWhites - 1)
        return midiOfWhite(first + i)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = e.actionIndex
                val k = keyAt(e.getX(idx), e.getY(idx))
                pressed[e.getPointerId(idx)] = k
                onKey?.invoke(k)
                invalidate()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                pressed.remove(e.getPointerId(e.actionIndex))
                invalidate()
            }

            MotionEvent.ACTION_CANCEL -> {
                pressed.clear()
                invalidate()
            }
        }
        return true
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val ww = w / visibleWhites
        val down = pressed.values.toSet()
        text.textSize = ww * 0.28f
        for (i in 0 until visibleWhites) {
            val wi = first + i
            val m = midiOfWhite(wi)
            paint.color = if (m in down) Color.rgb(196, 181, 253) else Color.rgb(246, 246, 250)
            r.set(i * ww + 1.5f, -20f, (i + 1) * ww - 1.5f, h)
            c.drawRoundRect(r, 12f, 12f, paint)
            if (wi % 7 == 0) {
                text.color = Color.rgb(120, 120, 140)
                c.drawText("C" + (wi / 7 + 2), i * ww + ww / 2, h - ww * 0.25f, text)
            }
        }
        for (i in 0 until visibleWhites) {
            val wi = first + i
            if (!hasBlackAfter(wi)) continue
            val m = midiOfWhite(wi) + 1
            val cx = (i + 1) * ww
            paint.color = if (m in down) Color.rgb(139, 92, 246) else Color.rgb(22, 22, 28)
            r.set(cx - ww * 0.3f, -20f, cx + ww * 0.3f, h * 0.6f)
            c.drawRoundRect(r, 10f, 10f, paint)
        }
    }
}
