package dev.ehssan.myway

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class LockService : AccessibilityService() {

    private var wm: WindowManager? = null
    private var overlay: View? = null
    private var overlayPkg: String? = null

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            Guard.clear()
            hide()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        } catch (e: Exception) {
        }
    }

    private fun ignored(pkg: String) =
        pkg == "android" || pkg == "com.android.systemui" || pkg.contains("inputmethod") || pkg.contains("keyboard")

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || ignored(pkg)) return
        if (Cfg.relock(this) == 0) Guard.keepOnly(pkg)
        if (pkg in Cfg.locked(this) && !Guard.isOpen(pkg)) show(pkg) else hide()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        hide()
        try {
            unregisterReceiver(screenOff)
        } catch (e: Exception) {
        }
        return super.onUnbind(intent)
    }

    private fun hide() {
        val v = overlay ?: return
        overlay = null
        overlayPkg = null
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
        }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun show(pkg: String) {
        if (overlay != null && overlayPkg == pkg) return
        hide()
        val root = object : FrameLayout(this) {
            override fun dispatchKeyEvent(e: KeyEvent): Boolean {
                if (e.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (e.action == KeyEvent.ACTION_UP) performGlobalAction(GLOBAL_ACTION_HOME)
                    return true
                }
                return super.dispatchKeyEvent(e)
            }
        }
        root.setBackgroundColor(Color.rgb(14, 16, 22))
        root.isFocusable = true
        root.isFocusableInTouchMode = true

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(8), dp(48), dp(8), dp(16))

        val pm = packageManager
        val icon = ImageView(this)
        try {
            icon.setImageDrawable(pm.getApplicationIcon(pkg))
        } catch (e: Exception) {
        }
        col.addView(icon, LinearLayout.LayoutParams(dp(64), dp(64)))
        val name = TextView(this)
        name.text = try {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        }
        name.textSize = 18f
        name.typeface = Typeface.DEFAULT_BOLD
        name.setTextColor(Color.WHITE)
        name.gravity = Gravity.CENTER
        name.setPadding(0, dp(10), 0, dp(14))
        col.addView(name)

        val panel = PianoPanel(this)
        panel.autoSubmit = true
        panel.title("التطبيق مقفل")
        panel.hint("اعزف معزوفتك السرية")
        panel.onSubmit = { notes ->
            val wait = Melody.lockSeconds(this)
            if (wait > 0) {
                panel.hint("محاولات كثيرة، حاول بعد $wait ثانية", true)
                panel.shake()
                panel.clear()
            } else if (Melody.verify(this, notes)) {
                Guard.unlock(this, pkg)
                hide()
            } else {
                val w2 = Melody.lockSeconds(this)
                panel.hint(if (w2 > 0) "محاولات كثيرة، حاول بعد $w2 ثانية" else "المعزوفة غير صحيحة", true)
                panel.shake()
                panel.clear()
            }
        }
        panel.forgot {
            hide()
            val i = Intent(this, MainActivity::class.java)
            i.putExtra("forgot_pkg", pkg)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            startActivity(i)
        }
        col.addView(panel, LinearLayout.LayoutParams(-1, -2))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.OPAQUE
        )
        try {
            wm?.addView(root, lp)
            overlay = root
            overlayPkg = pkg
            root.post { root.requestFocus() }
        } catch (e: Exception) {
        }
    }
}
