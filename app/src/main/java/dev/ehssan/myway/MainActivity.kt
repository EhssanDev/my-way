package dev.ehssan.myway

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private val bg = Color.rgb(14, 16, 22)
    private val card = Color.rgb(28, 32, 42)
    private val chipBg = Color.rgb(44, 49, 66)
    private val violet = Color.rgb(139, 92, 246)
    private val sub = Color.rgb(160, 168, 184)

    private lateinit var content: FrameLayout
    private lateinit var lock: LockView

    private var unlocked = false
    private var skipLock = false
    private var forgotPkg: String? = null
    private var back: (() -> Unit)? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun rounded(c: Int, r: Int): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(c)
        d.cornerRadius = dp(r).toFloat()
        return d
    }

    private fun label(t: String, sp: Float, c: Int = Color.WHITE, bold: Boolean = false): TextView {
        val v = TextView(this)
        v.text = t
        v.textSize = sp
        v.setTextColor(c)
        if (bold) v.typeface = Typeface.DEFAULT_BOLD
        return v
    }

    private fun button(t: String, primary: Boolean, onClick: () -> Unit): TextView {
        val v = label(t, 16f, Color.WHITE, true)
        v.gravity = Gravity.CENTER
        v.background = rounded(if (primary) violet else chipBg, 16)
        v.setPadding(dp(18), dp(14), dp(18), dp(14))
        v.setOnClickListener { onClick() }
        return v
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        content = FrameLayout(this)
        content.setBackgroundColor(bg)
        lock = LockView(this)
        val root = FrameLayout(this)
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        root.addView(lock, FrameLayout.LayoutParams(-1, -1))
        lock.visibility = View.GONE
        setContentView(root)
        forgotPkg = intent.getStringExtra("forgot_pkg")
        begin()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        forgotPkg = intent.getStringExtra("forgot_pkg")
        unlocked = false
        begin()
    }

    override fun onPause() {
        super.onPause()
        if (!skipLock && unlocked && forgotPkg == null) {
            unlocked = false
            begin()
        }
    }

    override fun onResume() {
        super.onResume()
        skipLock = false
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (lock.isShowing) {
            if (forgotPkg != null) {
                forgotPkg = null
                finish()
            } else {
                moveTaskToBack(true)
            }
            return
        }
        val b = back
        if (b != null) b() else moveTaskToBack(true)
    }

    private fun begin() {
        lock.visibility = View.GONE
        when {
            !Melody.isSet(this) -> showSetup(false)
            forgotPkg != null -> showForgot()
            unlocked -> showHome()
            else -> showEnter()
        }
    }

    private fun setScreen(v: View) {
        content.removeAllViews()
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    // ---------- entering the app ----------

    private fun showEnter() {
        back = null
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(8), dp(64), dp(8), dp(24))
        sv.addView(col)
        val panel = PianoPanel(this)
        panel.autoSubmit = true
        panel.title("Piano Lock")
        panel.hint("اعزف معزوفتك السرية لفتح التطبيق")
        panel.onSubmit = { notes ->
            val wait = Melody.lockSeconds(this)
            if (wait > 0) {
                panel.hint("محاولات كثيرة، حاول بعد $wait ثانية", true)
                panel.shake()
                panel.clear()
            } else if (Melody.verify(this, notes)) {
                unlocked = true
                showHome()
            } else {
                val w2 = Melody.lockSeconds(this)
                panel.hint(if (w2 > 0) "محاولات كثيرة، حاول بعد $w2 ثانية" else "المعزوفة غير صحيحة", true)
                panel.shake()
                panel.clear()
            }
        }
        panel.forgot { askPin { unlocked = true; showHome() } }
        col.addView(panel, lp(-1, -2))
        setScreen(sv)
    }

    private fun askPin(ok: () -> Unit) {
        if (!Pin.isSet(this)) {
            toast("لا يوجد رمز احتياطي")
            return
        }
        lock.showUnlock("الرمز الاحتياطي", Bio.available(this), true, {
            lock.visibility = View.GONE
            ok()
        }, { lock.visibility = View.GONE }, false)
    }

    private fun showForgot() {
        back = null
        val pkg = forgotPkg ?: return
        setScreen(View(this))
        if (!Pin.isSet(this)) {
            forgotPkg = null
            finish()
            return
        }
        lock.showUnlock("الرمز الاحتياطي", Bio.available(this), true, {
            lock.visibility = View.GONE
            Guard.unlock(this, pkg)
            forgotPkg = null
            val i = packageManager.getLaunchIntentForPackage(pkg)
            if (i != null) startActivity(i)
            finish()
        }, {
            forgotPkg = null
            finish()
        }, true)
    }

    // ---------- melody setup ----------

    private fun showSetup(changing: Boolean) {
        back = if (changing) ({ showHome() }) else null
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER_HORIZONTAL
        col.setPadding(dp(8), dp(48), dp(8), dp(24))
        sv.addView(col)
        val panel = PianoPanel(this)
        var first: List<Int>? = null
        fun stepOne() {
            first = null
            panel.clear()
            panel.title("اعزف معزوفتك السرية")
            panel.hint("${Melody.MIN_NOTES} نوتات على الأقل (يمكن أن تكون أطول)، ثم اضغط تأكيد")
        }
        stepOne()
        panel.onSubmit = { notes ->
            val f = first
            if (f == null) {
                if (notes.size < Melody.MIN_NOTES) {
                    panel.hint("اعزف ${Melody.MIN_NOTES} نوتات على الأقل (عزفت ${notes.size})", true)
                } else {
                    first = notes
                    panel.clear()
                    panel.title("أعد عزف المعزوفة")
                    panel.hint("لتأكيدها، اعزفها مرة ثانية ثم اضغط تأكيد")
                }
            } else if (notes == f) {
                Melody.set(this, notes)
                if (Pin.isSet(this)) {
                    toast("تم حفظ المعزوفة")
                    unlocked = true
                    showHome()
                } else {
                    toast("اختر الآن رمزاً احتياطياً (PIN) لحالة نسيان المعزوفة")
                    lock.showSetup(false, {
                        lock.visibility = View.GONE
                        unlocked = true
                        showHome()
                    }, null)
                }
            } else {
                panel.shake()
                stepOne()
                panel.hint("المعزوفتان غير متطابقتين، ابدأ من جديد", true)
            }
        }
        col.addView(panel, lp(-1, -2))
        if (changing) {
            col.addView(button("إلغاء", false) { showHome() }, lp(-2, -2).also { it.topMargin = dp(16) })
        }
        setScreen(sv)
    }

    // ---------- home ----------

    private fun serviceOn(): Boolean {
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return s.contains(packageName + "/") && s.contains("LockService")
    }

    private fun showHome() {
        back = null
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(20), dp(16), dp(28))
        sv.addView(col)

        col.addView(label("Piano Lock", 26f, Color.WHITE, true))
        col.addView(label("قفل تطبيقاتك بمعزوفة سرية", 14f, sub).also { it.setPadding(0, dp(2), 0, dp(14)) })

        val on = serviceOn()
        val st = LinearLayout(this)
        st.orientation = LinearLayout.VERTICAL
        st.background = rounded(card, 18)
        st.setPadding(dp(16), dp(14), dp(16), dp(14))
        st.addView(label(if (on) "الحماية فعّالة" else "الحماية غير مفعّلة", 17f, if (on) Color.rgb(52, 211, 153) else Color.rgb(248, 113, 113), true))
        st.addView(
            label(
                if (on) "التطبيقات المختارة تطلب معزوفتك قبل أن تُفتح."
                else "فعّل خدمة «Piano Lock» من إعدادات إمكانية الوصول لكي يعمل القفل.",
                13f, sub
            ).also { it.setPadding(0, dp(4), 0, 0) }
        )
        if (!on) {
            st.addView(button("تفعيل الخدمة", true) {
                skipLock = true
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                    skipLock = false
                }
            }, lp(-1, -2).also { it.topMargin = dp(12) })
        }
        col.addView(st, lp(-1, -2))

        val n = Cfg.locked(this).size
        col.addView(button("التطبيقات المقفلة ($n)", true) { showApps() }, lp(-1, -2).also { it.topMargin = dp(14) })

        fun row(title: String, value: String, click: () -> Unit): View {
            val r = LinearLayout(this)
            r.gravity = Gravity.CENTER_VERTICAL
            r.background = rounded(card, 16)
            r.setPadding(dp(16), dp(15), dp(16), dp(15))
            r.addView(label(title, 15f, Color.WHITE, true), lp(0, -2).also { it.weight = 1f })
            r.addView(label(value, 14f, Color.rgb(196, 181, 253), true))
            r.setOnClickListener { click() }
            return r
        }

        val relock = Cfg.relock(this)
        val relockText = when (relock) {
            0 -> "عند مغادرة التطبيق"
            -1 -> "عند إطفاء الشاشة"
            else -> "بعد $relock دقيقة"
        }
        col.addView(row("إعادة القفل", relockText) {
            val order = listOf(0, 1, 5, 15, -1)
            Cfg.setRelock(this, order[(order.indexOf(relock) + 1) % order.size])
            showHome()
        }, lp(-1, -2).also { it.topMargin = dp(12) })
        col.addView(row("الصوت", if (Cfg.mute(this)) "صامت" else "يعمل") {
            Cfg.setMute(this, !Cfg.mute(this))
            showHome()
        }, lp(-1, -2).also { it.topMargin = dp(8) })
        col.addView(row("تغيير المعزوفة", "") { showSetup(true) }, lp(-1, -2).also { it.topMargin = dp(8) })
        col.addView(row("تغيير الرمز الاحتياطي", "") {
            lock.showUnlock("الرمز الحالي", false, true, {
                lock.showSetup(true, {
                    lock.visibility = View.GONE
                    toast("تم تغيير الرمز")
                }, { lock.visibility = View.GONE })
            }, { lock.visibility = View.GONE }, false)
        }, lp(-1, -2).also { it.topMargin = dp(8) })

        col.addView(
            label(
                "نصيحة: في بعض الهواتف (Xiaomi وSamsung وغيرها) استثنِ التطبيق من «توفير البطارية» حتى لا يوقف النظام الخدمة.",
                12f, sub
            ).also { it.setPadding(dp(4), dp(16), dp(4), 0) }
        )
        setScreen(sv)
    }

    // ---------- app list ----------

    private class Entry(val pkg: String, val name: String)

    private fun showApps() {
        back = { showHome() }
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val all = pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .map { Entry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .distinctBy { it.pkg }
            .sortedBy { it.name.lowercase() }
        val chosen = HashSet(Cfg.locked(this))

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(16), dp(16), 0)
        val head = LinearLayout(this)
        head.gravity = Gravity.CENTER_VERTICAL
        head.addView(button("←", false) { showHome() }, lp(dp(52), dp(46)))
        head.addView(label("التطبيقات المقفلة", 20f, Color.WHITE, true), lp(0, -2).also { it.weight = 1f; it.marginStart = dp(12) })
        col.addView(head)
        val search = EditText(this)
        search.hint = "بحث عن تطبيق"
        search.setSingleLine(true)
        search.setTextColor(Color.WHITE)
        search.setHintTextColor(sub)
        search.background = rounded(card, 14)
        search.setPadding(dp(14), 0, dp(14), 0)
        col.addView(search, lp(-1, dp(48)).also { it.topMargin = dp(12); it.bottomMargin = dp(8) })

        val list = ListView(this)
        list.divider = null
        var shown: List<Entry> = all
        val adapter = object : BaseAdapter() {
            override fun getCount() = shown.size
            override fun getItem(p: Int) = shown[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                val e = shown[p]
                val r = LinearLayout(this@MainActivity)
                r.gravity = Gravity.CENTER_VERTICAL
                r.background = rounded(card, 14)
                r.setPadding(dp(12), dp(10), dp(12), dp(10))
                val ic = ImageView(this@MainActivity)
                try {
                    ic.setImageDrawable(pm.getApplicationIcon(e.pkg))
                } catch (x: Exception) {
                }
                r.addView(ic, lp(dp(40), dp(40)))
                r.addView(label(e.name, 15f, Color.WHITE), lp(0, -2).also { it.weight = 1f; it.marginStart = dp(12); it.marginEnd = dp(8) })
                val sw = Switch(this@MainActivity)
                sw.isChecked = e.pkg in chosen
                sw.setOnCheckedChangeListener { _, on ->
                    if (on) chosen.add(e.pkg) else chosen.remove(e.pkg)
                    Cfg.setLocked(this@MainActivity, chosen)
                }
                r.addView(sw)
                r.setOnClickListener { sw.toggle() }
                val w = FrameLayout(this@MainActivity)
                w.setPadding(0, 0, 0, dp(8))
                w.addView(r, FrameLayout.LayoutParams(-1, -2))
                return w
            }
        }
        list.adapter = adapter
        col.addView(list, lp(-1, 0).also { it.weight = 1f })
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s.toString().trim().lowercase()
                shown = if (q.isEmpty()) all else all.filter { it.name.lowercase().contains(q) }
                adapter.notifyDataSetChanged()
            }
        })
        setScreen(col)
    }
}
