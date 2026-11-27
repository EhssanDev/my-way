package dev.ehssan.myway

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Base64
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

class MainActivity : Activity() {

    private val bg = Color.rgb(14, 16, 22)
    private val card = Color.rgb(28, 32, 42)
    private val chipBg = Color.rgb(44, 49, 66)
    private val violet = Color.rgb(139, 92, 246)
    private val sub = Color.rgb(160, 168, 184)
    private val green = Color.rgb(52, 211, 153)
    private val red = Color.rgb(248, 113, 113)

    private val main = Handler(Looper.getMainLooper())
    private lateinit var content: FrameLayout
    private var back: (() -> Unit)? = null
    private var finder: Finder? = null
    private var refresh: Runnable? = null
    private var inRemote = false
    private var wantConnected = false
    private var remoteTab = 0

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun cfg() = getSharedPreferences("tabremote", Context.MODE_PRIVATE)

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

    private fun button(t: String, primary: Boolean = false, sp: Float = 15f, onClick: () -> Unit): TextView {
        val v = label(t, sp, Color.WHITE, true)
        v.gravity = Gravity.CENTER
        v.background = rounded(if (primary) violet else chipBg, 14)
        v.setPadding(dp(14), dp(13), dp(14), dp(13))
        v.setOnClickListener { onClick() }
        return v
    }

    private fun lp(w: Int, h: Int) = LinearLayout.LayoutParams(w, h)
    private fun lpw(h: Int = -2) = LinearLayout.LayoutParams(0, h, 1f)

    private fun gap(l: LinearLayout.LayoutParams, top: Int = 0, start: Int = 0): LinearLayout.LayoutParams {
        l.topMargin = dp(top)
        l.marginStart = dp(start)
        return l
    }

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = bg
        window.navigationBarColor = bg
        content = FrameLayout(this)
        content.setBackgroundColor(bg)
        setContentView(content)
        Client.onStatus = { onClientStatus() }
        Client.onLine = { l -> onLine(l) }
        Host.onChange = { if (cfg().getString("role", "") == "tablet" && !inRemote) showTablet() }
        start()
    }

    override fun onDestroy() {
        finder?.stop()
        Host.onChange = null
        Client.onStatus = null
        Client.onLine = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        if (cfg().getString("role", "") == "tablet" && !inRemote) showTablet()
    }

    private fun start() {
        when (cfg().getString("role", "")) {
            "tablet" -> showTablet()
            "phone" -> if (Client.status == 2) showRemote() else showPhoneHome()
            else -> showRoles()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val b = back
        if (b != null) b() else super.onBackPressed()
    }

    private fun setScreen(v: View) {
        refresh?.let { main.removeCallbacks(it) }
        refresh = null
        content.removeAllViews()
        content.addView(v, FrameLayout.LayoutParams(-1, -1))
    }

    private fun scroller(): Pair<ScrollView, LinearLayout> {
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(22), dp(16), dp(28))
        sv.addView(col)
        return sv to col
    }

    private fun setRole(r: String) {
        cfg().edit().putString("role", r).apply()
        start()
    }

    // ---------- role ----------

    private fun showRoles() {
        back = null
        inRemote = false
        val (sv, col) = scroller()
        col.addView(label("Tab Remote", 28f, Color.WHITE, true))
        col.addView(label("تحكم بتابلتك من جوالك عبر الواي فاي", 14f, sub).also { it.setPadding(0, dp(4), 0, dp(20)) })
        col.addView(label("ثبّت التطبيق على الجهازين، ثم اختر دور كل جهاز:", 14f, sub).also { it.setPadding(0, 0, 0, dp(10)) })
        col.addView(button("هذا الجهاز هو التابلت", true, 17f) { setRole("tablet") })
        col.addView(button("هذا الجهاز هو الجوال (الريموت)", false, 17f) { setRole("phone") }, gap(lp(-1, -2), 10))
        setScreen(sv)
    }

    private fun changeRole(col: LinearLayout) {
        col.addView(
            label("تغيير دور هذا الجهاز", 13f, sub).also {
                it.setPadding(dp(4), dp(22), dp(4), dp(8))
                it.setOnClickListener {
                    Client.close()
                    wantConnected = false
                    cfg().edit().putString("role", "").apply()
                    showRoles()
                }
            }
        )
    }

    // ---------- tablet role ----------

    private fun accessibilityOn() = Host.service != null

    private fun showTablet() {
        back = null
        inRemote = false
        val (sv, col) = scroller()
        col.addView(label("التابلت", 26f, Color.WHITE, true))
        col.addView(label("هذا الجهاز ينفّذ أوامر الجوال.", 14f, sub).also { it.setPadding(0, dp(2), 0, dp(14)) })

        val on = accessibilityOn()
        val st = LinearLayout(this)
        st.orientation = LinearLayout.VERTICAL
        st.background = rounded(card, 18)
        st.setPadding(dp(16), dp(14), dp(16), dp(14))
        st.addView(label(if (on) "الخدمة تعمل" else "الخدمة غير مفعّلة", 17f, if (on) green else red, true))
        if (on) {
            val addr = if (Host.ip.isNotEmpty()) Host.ip + ":" + Host.port else "..."
            st.addView(label("العنوان: $addr", 13f, sub).also { it.setPadding(0, dp(4), 0, 0) })
            val live = Host.live.toList()
            st.addView(
                label(if (live.isEmpty()) "لا يوجد جوال متصل" else "متصل: " + live.joinToString("، "), 13f, if (live.isEmpty()) sub else green)
                    .also { it.setPadding(0, dp(2), 0, 0) }
            )
        } else {
            st.addView(label("فعّل «Tab Remote» من إعدادات إمكانية الوصول ليتمكن الجوال من التحكم.", 13f, sub).also { it.setPadding(0, dp(4), 0, 0) })
            st.addView(button("فتح إعدادات إمكانية الوصول", true) {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (e: Exception) {
                }
            }, gap(lp(-1, -2), 12))
        }
        col.addView(st, lp(-1, -2))

        // pairing
        val pc = LinearLayout(this)
        pc.orientation = LinearLayout.VERTICAL
        pc.background = rounded(card, 18)
        pc.setPadding(dp(16), dp(14), dp(16), dp(14))
        pc.addView(label("اقتران جهاز جديد", 17f, Color.WHITE, true))
        val code = Host.code
        if (code != null && Host.codeValid()) {
            val left = ((Host.codeUntil - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            val c = label(code.substring(0, 3) + " " + code.substring(3), 40f, Color.rgb(196, 181, 253), true)
            c.gravity = Gravity.CENTER
            c.setPadding(0, dp(10), 0, dp(4))
            pc.addView(c, lp(-1, -2))
            pc.addView(label("أدخل هذا الرمز في الجوال (يصلح لمدة $left ثانية)", 13f, sub).also { it.gravity = Gravity.CENTER })
        } else {
            pc.addView(label(if (code != null && Host.fails >= 5) "تم إيقاف الاقتران بعد محاولات خاطئة كثيرة." else "اضغط الزر لإظهار رمز يدخله الجوال مرة واحدة.", 13f, sub).also { it.setPadding(0, dp(4), 0, 0) })
            pc.addView(button("إظهار رمز الاقتران", true) {
                Host.newCode()
                showTablet()
            }, gap(lp(-1, -2), 12))
        }
        col.addView(pc, gap(lp(-1, -2), 12))

        val devs = Host.devices(this)
        if (devs.isNotEmpty()) {
            col.addView(label("الأجهزة المقترنة", 14f, sub, true).also { it.setPadding(dp(4), dp(16), 0, dp(6)) })
            for (d in devs) {
                val r = LinearLayout(this)
                r.gravity = Gravity.CENTER_VERTICAL
                r.background = rounded(card, 14)
                r.setPadding(dp(14), dp(10), dp(10), dp(10))
                r.addView(label(d.name, 15f, Color.WHITE, true), lpw())
                r.addView(button("حذف") {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setMessage("إلغاء اقتران ${d.name}؟")
                        .setPositiveButton("إلغاء الاقتران") { _, _ ->
                            Host.remove(this, d.name)
                            showTablet()
                        }
                        .setNegativeButton("رجوع", null)
                        .show()
                })
                col.addView(r, gap(lp(-1, -2), 8))
            }
        }

        if (!Settings.System.canWrite(this)) {
            col.addView(label("للتحكم بسطوع الشاشة من الجوال امنح التطبيق إذن تعديل إعدادات النظام:", 12f, sub).also { it.setPadding(dp(4), dp(16), dp(4), dp(6)) })
            col.addView(button("منح إذن السطوع") {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                }
            })
        }
        col.addView(
            label("نصيحة: استثنِ التطبيق من «توفير البطارية» حتى لا يوقف النظام الخدمة، واترك الواي فاي يعمل أثناء السكون.", 12f, sub)
                .also { it.setPadding(dp(4), dp(16), dp(4), 0) }
        )
        changeRole(col)
        setScreen(sv)

        // keep the pairing countdown and connection list fresh
        val r = object : Runnable {
            override fun run() {
                if (cfg().getString("role", "") == "tablet" && !inRemote) {
                    showTablet()
                }
            }
        }
        refresh = r
        main.postDelayed(r, 2000)
    }

    // ---------- phone: choose a tablet ----------

    private fun myName() = Build.MODEL

    private fun showPhoneHome() {
        inRemote = false
        wantConnected = false
        back = null
        val (sv, col) = scroller()
        col.addView(label("الريموت", 26f, Color.WHITE, true))
        col.addView(label("اختر التابلت للتحكم به (على نفس شبكة الواي فاي).", 14f, sub).also { it.setPadding(0, dp(2), 0, dp(14)) })

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        col.addView(box, lp(-1, -2))

        val status = label("", 13f, sub)
        status.setPadding(dp(4), dp(10), dp(4), 0)

        fun draw() {
            box.removeAllViews()
            val saved = Store.all(this)
            val f = finder?.found ?: emptyMap()
            if (saved.isNotEmpty()) box.addView(label("الأجهزة المقترنة", 14f, sub, true).also { it.setPadding(dp(4), 0, 0, dp(6)) })
            for (s in saved) {
                val addr = f[s.name]
                val r = LinearLayout(this)
                r.gravity = Gravity.CENTER_VERTICAL
                r.background = rounded(card, 16)
                r.setPadding(dp(16), dp(14), dp(12), dp(14))
                val t = LinearLayout(this)
                t.orientation = LinearLayout.VERTICAL
                t.addView(label(s.name, 17f, Color.WHITE, true))
                t.addView(label(if (addr != null) "متاح على الشبكة" else "لم يظهر بعد، سيُجرَّب العنوان المحفوظ", 12f, if (addr != null) green else sub))
                r.addView(t, lpw())
                r.addView(button("حذف", false, 13f) {
                    Store.remove(this, s.name)
                    draw()
                })
                r.setOnClickListener {
                    val a = f[s.name]
                    connect(a?.first ?: s.host, a?.second ?: s.port, s.secret, null, s.name)
                }
                box.addView(r, gap(lp(-1, -2), 8))
            }
            val fresh = f.filter { e -> saved.none { it.name == e.key } }
            if (fresh.isNotEmpty()) box.addView(label("تابلتات جديدة على الشبكة", 14f, sub, true).also { it.setPadding(dp(4), dp(14), 0, dp(6)) })
            for ((name, a) in fresh) {
                val r = LinearLayout(this)
                r.gravity = Gravity.CENTER_VERTICAL
                r.background = rounded(card, 16)
                r.setPadding(dp(16), dp(14), dp(12), dp(14))
                r.addView(label(name, 17f, Color.WHITE, true), lpw())
                r.addView(button("اقتران", true, 13f) { askCode(a.first, a.second) })
                box.addView(r, gap(lp(-1, -2), 8))
            }
            if (saved.isEmpty() && fresh.isEmpty()) {
                box.addView(label("جارٍ البحث عن تابلت... تأكد أنه يعمل وأن الخدمة مفعّلة عليه وأن الجهازين على نفس الواي فاي.", 13f, sub).also { it.setPadding(dp(4), dp(4), dp(4), 0) })
            }
        }

        finder?.stop()
        val fd = Finder(this) { draw() }
        finder = fd
        fd.start()
        draw()

        col.addView(status)
        col.addView(button("اتصال يدوي بعنوان IP") {
            val ip = EditText(this)
            ip.hint = "مثال: 192.168.1.20"
            ip.inputType = InputType.TYPE_CLASS_TEXT
            ip.setTextColor(Color.WHITE)
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("عنوان التابلت")
                .setView(ip)
                .setPositiveButton("متابعة") { _, _ ->
                    val t = ip.text.toString().trim()
                    val h = t.substringBefore(":")
                    val pt = t.substringAfter(":", "").toIntOrNull() ?: Net.PORT
                    if (h.isNotEmpty()) askCode(h, pt)
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }, gap(lp(-1, -2), 14))
        changeRole(col)
        setScreen(sv)
    }

    private fun askCode(host: String, port: Int) {
        val et = EditText(this)
        et.hint = "الرمز المكوّن من 6 أرقام"
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.setTextColor(Color.WHITE)
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("اقتران بالتابلت")
            .setMessage("على التابلت اضغط «إظهار رمز الاقتران» ثم أدخل الرمز هنا.")
            .setView(et)
            .setPositiveButton("اقتران") { _, _ ->
                connect(host, port, null, et.text.toString().trim(), null)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun connect(host: String, port: Int, secret: String?, code: String?, knownName: String?) {
        toast("جارٍ الاتصال...")
        Client.connect(host, port, myName(), secret, code) { ok, msg, name, newSecret ->
            if (!ok) {
                toast(msg)
                return@connect
            }
            val tn = if (name.isNotEmpty()) name else knownName ?: host
            if (newSecret != null) Store.save(this, Saved(tn, host, port, newSecret))
            else if (secret != null) Store.save(this, Saved(knownName ?: tn, host, port, secret))
            wantConnected = true
            finder?.stop()
            showRemote()
        }
    }

    // ---------- phone: remote ----------

    private var volBar: SeekBar? = null
    private var brightBar: SeekBar? = null
    private var volLabel: TextView? = null
    private var touching = false
    private var apps: ArrayList<Pair<String, String>> = ArrayList()
    private var appsAdapter: BaseAdapter? = null
    private var appsFilter = ""
    private var statusDot: TextView? = null
    private val poll = object : Runnable {
        override fun run() {
            if (inRemote && Client.status == 2 && remoteTab == 1) {
                Client.send("STATE?")
                main.postDelayed(this, 2000)
            }
        }
    }

    private fun onClientStatus() {
        if (!inRemote) return
        statusDot?.let {
            it.text = when (Client.status) {
                2 -> "● متصل"
                1 -> "● جارٍ الاتصال"
                else -> "● غير متصل"
            }
            it.setTextColor(if (Client.status == 2) green else if (Client.status == 1) Color.rgb(250, 204, 21) else red)
        }
        if (Client.status == 0 && wantConnected) {
            main.postDelayed({
                if (inRemote && wantConnected && Client.status == 0) {
                    val s = Store.all(this).firstOrNull { it.name == Client.tablet }
                    if (s != null) {
                        val a = finder?.found?.get(s.name)
                        Client.connect(a?.first ?: s.host, a?.second ?: s.port, myName(), s.secret, null) { _, _, _, _ -> }
                    }
                }
            }, 2000)
        }
    }

    private fun onLine(l: String) {
        val p = l.split(" ")
        when {
            p[0] == "STATE" && p.size >= 4 -> {
                val v = p[1].toIntOrNull() ?: return
                val m = p[2].toIntOrNull() ?: 1
                val b = p[3].toIntOrNull() ?: -1
                if (!touching) {
                    volBar?.progress = if (m > 0) v * 100 / m else 0
                    volLabel?.text = "الصوت: " + (if (m > 0) v * 100 / m else 0) + "%"
                    if (b >= 0) brightBar?.progress = b * 100 / 255
                }
            }

            l.startsWith("APP\t") -> {
                val a = l.split("\t")
                if (a.size >= 3) apps.add(a[1] to a[2])
            }

            p[0] == "APPS_END" -> appsAdapter?.notifyDataSetChanged()
            p[0] == "ERR" && l.contains("bright-permission") -> toast("امنح التابلت إذن السطوع من شاشته أولاً")
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (inRemote && Client.status == 2) {
            if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
                Client.send("VOL+")
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
                Client.send("VOL-")
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun showRemote() {
        inRemote = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        back = {
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setMessage("قطع الاتصال بالتابلت؟")
                .setPositiveButton("قطع") { _, _ -> leaveRemote() }
                .setNegativeButton("بقاء", null)
                .show()
        }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL

        val top = LinearLayout(this)
        top.gravity = Gravity.CENTER_VERTICAL
        top.setPadding(dp(16), dp(14), dp(12), dp(6))
        val tt = label(Client.tablet.ifEmpty { "التابلت" }, 18f, Color.WHITE, true)
        top.addView(tt, lpw())
        val dot = label("", 13f, green, true)
        dot.setPadding(0, 0, dp(10), 0)
        statusDot = dot
        top.addView(dot)
        top.addView(button("قطع", false, 13f) { leaveRemote() })
        root.addView(top)

        val body = FrameLayout(this)
        root.addView(body, lpw(0).also { it.height = 0; it.weight = 1f })

        val tabs = LinearLayout(this)
        tabs.setPadding(dp(8), dp(6), dp(8), dp(8))
        val names = listOf("الماوس", "التحكم", "الكتابة", "التطبيقات")
        val btns = ArrayList<TextView>()
        fun select(i: Int) {
            remoteTab = i
            for ((k, b) in btns.withIndex()) {
                b.background = rounded(if (k == i) violet else chipBg, 12)
            }
            body.removeAllViews()
            main.removeCallbacks(poll)
            when (i) {
                0 -> body.addView(padTab(), FrameLayout.LayoutParams(-1, -1))
                1 -> {
                    body.addView(controlsTab(), FrameLayout.LayoutParams(-1, -1))
                    Client.send("STATE?")
                    main.postDelayed(poll, 2000)
                }

                2 -> body.addView(typeTab(), FrameLayout.LayoutParams(-1, -1))
                else -> body.addView(appsTab(), FrameLayout.LayoutParams(-1, -1))
            }
        }
        for ((i, n) in names.withIndex()) {
            val b = button(n, false, 14f) { select(i) }
            btns.add(b)
            tabs.addView(b, lpw().also { it.marginStart = dp(if (i == 0) 0 else 6) })
        }
        root.addView(tabs)
        setScreen(root)
        select(remoteTab.coerceIn(0, 3))
        onClientStatus()
    }

    private fun leaveRemote() {
        wantConnected = false
        inRemote = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacks(poll)
        Client.close()
        showPhoneHome()
    }

    private fun sysRow(): LinearLayout {
        val r = LinearLayout(this)
        r.addView(button("◁  رجوع", false, 15f) { Client.send("BACK") }, lpw())
        r.addView(button("○  الرئيسية", false, 15f) { Client.send("HOME") }, lpw().also { it.marginStart = dp(8) })
        r.addView(button("□  الأخيرة", false, 15f) { Client.send("RECENTS") }, lpw().also { it.marginStart = dp(8) })
        return r
    }

    private fun padTab(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(6), dp(14), dp(4))
        val pad = Touchpad(this)
        pad.sens = Store.sens(this)
        pad.send = { Client.send(it) }
        col.addView(pad, lpw(0).also { it.height = 0; it.weight = 1f })
        col.addView(
            label("حرّك بإصبع · نقرة = ضغط · اضغط مطولاً ثم حرّك = سحب · إصبعان = تمرير · نقرة بإصبعين = رجوع", 12f, sub)
                .also { it.gravity = Gravity.CENTER; it.setPadding(dp(4), dp(8), dp(4), dp(8)) }
        )
        col.addView(sysRow())
        val sr = LinearLayout(this)
        sr.gravity = Gravity.CENTER_VERTICAL
        sr.addView(label("الحساسية", 13f, sub), lp(-2, -2))
        val sb = SeekBar(this)
        sb.max = 100
        sb.progress = (((pad.sens - 0.5f) / 3.0f) * 100).toInt().coerceIn(0, 100)
        tint(sb)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                pad.sens = 0.5f + p / 100f * 3.0f
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                Store.setSens(this@MainActivity, pad.sens)
            }
        })
        sr.addView(sb, lpw().also { it.marginStart = dp(10) })
        col.addView(sr, gap(lp(-1, -2), 6))
        return col
    }

    private fun tint(s: SeekBar) {
        s.progressTintList = ColorStateList.valueOf(violet)
        s.thumbTintList = ColorStateList.valueOf(violet)
    }

    private fun controlsTab(): View {
        val sv = ScrollView(this)
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(8), dp(16), dp(16))
        sv.addView(col)

        val vl = label("الصوت", 15f, Color.WHITE, true)
        volLabel = vl
        col.addView(vl)
        val vb = SeekBar(this)
        vb.max = 100
        tint(vb)
        volBar = vb
        vb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                if (u) {
                    vl.text = "الصوت: $p%"
                    Client.send("VOLSET $p")
                }
            }

            override fun onStartTrackingTouch(s: SeekBar?) {
                touching = true
            }

            override fun onStopTrackingTouch(s: SeekBar?) {
                touching = false
            }
        })
        col.addView(vb, gap(lp(-1, -2), 4))
        val vr = LinearLayout(this)
        vr.addView(button("−", false, 20f) { Client.send("VOL-") }, lpw())
        vr.addView(button("كتم", false, 15f) { Client.send("MUTE") }, lpw().also { it.marginStart = dp(8) })
        vr.addView(button("+", false, 20f) { Client.send("VOL+") }, lpw().also { it.marginStart = dp(8) })
        col.addView(vr, gap(lp(-1, -2), 8))

        col.addView(label("الوسائط", 15f, Color.WHITE, true), gap(lp(-2, -2), 18))
        val mr = LinearLayout(this)
        mr.addView(button("⏮", false, 20f) { Client.send("MEDIA prev") }, lpw())
        mr.addView(button("⏯", false, 20f) { Client.send("MEDIA play") }, lpw().also { it.marginStart = dp(8) })
        mr.addView(button("⏭", false, 20f) { Client.send("MEDIA next") }, lpw().also { it.marginStart = dp(8) })
        col.addView(mr, gap(lp(-1, -2), 8))

        col.addView(label("سطوع الشاشة", 15f, Color.WHITE, true), gap(lp(-2, -2), 18))
        val bb = SeekBar(this)
        bb.max = 100
        tint(bb)
        brightBar = bb
        bb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                if (u) Client.send("BRIGHT $p")
            }

            override fun onStartTrackingTouch(s: SeekBar?) {
                touching = true
            }

            override fun onStopTrackingTouch(s: SeekBar?) {
                touching = false
            }
        })
        col.addView(bb, gap(lp(-1, -2), 4))

        col.addView(label("النظام", 15f, Color.WHITE, true), gap(lp(-2, -2), 18))
        col.addView(sysRow(), gap(lp(-1, -2), 8))
        fun pair(a: String, ca: String, b: String, cb: String) {
            val r = LinearLayout(this)
            r.addView(button(a, false, 14f) { Client.send(ca) }, lpw())
            r.addView(button(b, false, 14f) { Client.send(cb) }, lpw().also { it.marginStart = dp(8) })
            col.addView(r, gap(lp(-1, -2), 8))
        }
        pair("الإشعارات", "NOTIF", "الإعدادات السريعة", "QS")
        pair("لقطة شاشة", "SHOT", "قفل الشاشة", "LOCK")
        pair("قائمة الإغلاق", "POWER", "إيقاظ الشاشة", "WAKE")
        return sv
    }

    private fun typeTab(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(10), dp(16), dp(10))
        col.addView(label("اضغط على حقل نص في التابلت بالماوس أولاً، ثم اكتب هنا وأرسل.", 13f, sub))
        val et = EditText(this)
        et.setTextColor(Color.WHITE)
        et.setHintTextColor(sub)
        et.hint = "النص"
        et.background = rounded(card, 14)
        et.setPadding(dp(14), dp(12), dp(14), dp(12))
        et.minLines = 3
        et.gravity = Gravity.TOP or Gravity.START
        et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        col.addView(et, gap(lp(-1, -2), 10))
        val r = LinearLayout(this)
        r.addView(button("إرسال", true) {
            val t = et.text.toString()
            if (t.isNotEmpty()) {
                Client.send("TYPE " + Base64.encodeToString(t.toByteArray(Charsets.UTF_8), Base64.NO_WRAP))
                et.setText("")
            }
        }, lpw())
        r.addView(button("⌫", false, 18f) { Client.send("BKSP") }, lpw().also { it.marginStart = dp(8) })
        r.addView(button("↵", false, 18f) { Client.send("ENTER") }, lpw().also { it.marginStart = dp(8) })
        col.addView(r, gap(lp(-1, -2), 10))
        return col
    }

    private fun appsTab(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(16), dp(6), dp(16), 0)
        val q = EditText(this)
        q.hint = "بحث في تطبيقات التابلت"
        q.setSingleLine(true)
        q.setTextColor(Color.WHITE)
        q.setHintTextColor(sub)
        q.background = rounded(card, 14)
        q.setPadding(dp(14), 0, dp(14), 0)
        col.addView(q, lp(-1, dp(46)))
        val list = ListView(this)
        list.divider = null
        val ad = object : BaseAdapter() {
            private fun shown() = if (appsFilter.isEmpty()) apps else apps.filter { it.second.lowercase().contains(appsFilter) }
            override fun getCount() = shown().size
            override fun getItem(p: Int) = shown()[p]
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup?): View {
                val a = shown()[p]
                val t = label(a.second, 16f, Color.WHITE)
                t.background = rounded(card, 12)
                t.setPadding(dp(16), dp(14), dp(16), dp(14))
                val w = FrameLayout(this@MainActivity)
                w.setPadding(0, dp(4), 0, dp(4))
                w.addView(t, FrameLayout.LayoutParams(-1, -2))
                t.setOnClickListener {
                    Client.send("LAUNCH " + a.first)
                    toast("جارٍ فتح " + a.second)
                }
                return w
            }
        }
        appsAdapter = ad
        list.adapter = ad
        col.addView(list, gap(lp(-1, 0), 8).also { it.weight = 1f })
        q.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                appsFilter = s.toString().trim().lowercase()
                ad.notifyDataSetChanged()
            }
        })
        apps = ArrayList()
        Client.send("APPS")
        return col
    }
}
