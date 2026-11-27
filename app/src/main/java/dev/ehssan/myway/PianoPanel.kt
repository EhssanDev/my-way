package dev.ehssan.myway

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Piano plus the controls around it; used both inside the app and in the lock overlay. */
class PianoPanel(private val ctx: Context) : LinearLayout(ctx) {

    val notes = ArrayList<Int>()
    var autoSubmit = false
    var onSubmit: ((List<Int>) -> Unit)? = null

    private val handler = Handler(Looper.getMainLooper())
    private val auto = Runnable { submit() }
    private val titleTv = TextView(ctx)
    private val hintTv = TextView(ctx)
    private val dotsTv = TextView(ctx)
    private val piano = PianoView(ctx)
    private val forgot = TextView(ctx)
    private val muteBtn: TextView
    private val up: TextView
    private val down: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun pill(t: String, bg: Int, fg: Int = Color.WHITE): TextView {
        val v = TextView(ctx)
        v.text = t
        v.textSize = 15f
        v.typeface = Typeface.DEFAULT_BOLD
        v.setTextColor(fg)
        v.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.setColor(bg)
        g.cornerRadius = dp(14).toFloat()
        v.background = g
        v.setPadding(dp(16), dp(11), dp(16), dp(11))
        return v
    }

    init {
        orientation = VERTICAL
        layoutDirection = LAYOUT_DIRECTION_LTR
        gravity = Gravity.CENTER_HORIZONTAL

        titleTv.textSize = 22f
        titleTv.typeface = Typeface.DEFAULT_BOLD
        titleTv.setTextColor(Color.WHITE)
        titleTv.gravity = Gravity.CENTER
        addView(titleTv, LayoutParams(-1, -2))

        hintTv.textSize = 14f
        hintTv.setTextColor(Color.rgb(160, 168, 184))
        hintTv.gravity = Gravity.CENTER
        hintTv.setPadding(dp(16), dp(6), dp(16), 0)
        addView(hintTv, LayoutParams(-1, -2))

        dotsTv.textSize = 16f
        dotsTv.setTextColor(Color.rgb(167, 139, 250))
        dotsTv.gravity = Gravity.CENTER
        dotsTv.minHeight = dp(34)
        dotsTv.setPadding(dp(16), dp(10), dp(16), dp(6))
        addView(dotsTv, LayoutParams(-1, -2))

        piano.onKey = { m ->
            Synth.play(ctx, m)
            notes.add(m)
            handler.removeCallbacks(auto)
            if (autoSubmit) handler.postDelayed(auto, 2200)
            dots()
        }
        addView(piano, LayoutParams(-1, dp(230)).also { it.setMargins(dp(6), dp(8), dp(6), 0) })

        val row = LinearLayout(ctx)
        row.gravity = Gravity.CENTER
        down = pill("◀", Color.rgb(44, 49, 66))
        up = pill("▶", Color.rgb(44, 49, 66))
        val clear = pill("مسح", Color.rgb(44, 49, 66))
        val ok = pill("✓ تأكيد", Color.rgb(139, 92, 246))
        muteBtn = pill("", Color.rgb(44, 49, 66))
        down.setOnClickListener { piano.shift(-1); arrows() }
        up.setOnClickListener { piano.shift(1); arrows() }
        clear.setOnClickListener { clear() }
        ok.setOnClickListener { submit() }
        muteBtn.setOnClickListener {
            Cfg.setMute(ctx, !Cfg.mute(ctx))
            mute()
        }
        row.addView(down)
        row.addView(up, LayoutParams(-2, -2).also { it.marginStart = dp(8) })
        row.addView(clear, LayoutParams(-2, -2).also { it.marginStart = dp(8) })
        row.addView(ok, LayoutParams(-2, -2).also { it.marginStart = dp(8) })
        addView(row, LayoutParams(-2, -2).also { it.topMargin = dp(14) })

        addView(muteBtn, LayoutParams(-2, -2).also { it.topMargin = dp(10) })

        forgot.text = "نسيت المعزوفة؟"
        forgot.textSize = 14f
        forgot.setTextColor(Color.rgb(160, 168, 184))
        forgot.gravity = Gravity.CENTER
        forgot.setPadding(dp(16), dp(12), dp(16), dp(12))
        forgot.visibility = View.GONE
        addView(forgot, LayoutParams(-2, -2))

        mute()
        dots()
        post { arrows() }
    }

    private fun arrows() {
        down.alpha = if (piano.canShift(-1)) 1f else 0.35f
        up.alpha = if (piano.canShift(1)) 1f else 0.35f
    }

    private fun mute() {
        muteBtn.text = if (Cfg.mute(ctx)) "الصوت: صامت (اهتزاز)" else "الصوت: يعمل"
    }

    private fun dots() {
        dotsTv.text = if (notes.isEmpty()) "" else "●  ".repeat(notes.size).trim()
    }

    private fun submit() {
        handler.removeCallbacks(auto)
        if (notes.isEmpty()) return
        onSubmit?.invoke(ArrayList(notes))
    }

    fun clear() {
        handler.removeCallbacks(auto)
        notes.clear()
        dots()
    }

    fun title(s: String) {
        titleTv.text = s
    }

    fun hint(s: String, error: Boolean = false) {
        hintTv.text = s
        hintTv.setTextColor(if (error) Color.rgb(248, 113, 113) else Color.rgb(160, 168, 184))
    }

    fun forgot(cb: (() -> Unit)?) {
        forgot.visibility = if (cb == null) View.GONE else View.VISIBLE
        forgot.setOnClickListener { cb?.invoke() }
    }

    fun shake() {
        animate().translationX(-24f).setDuration(50).withEndAction {
            animate().translationX(24f).setDuration(80).withEndAction {
                animate().translationX(0f).setDuration(50).start()
            }.start()
        }.start()
    }
}
