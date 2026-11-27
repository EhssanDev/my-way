package dev.ehssan.tabremote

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
import android.media.projection.MediaProjectionManager
import android.view.HapticFeedbackConstants
import android.net.wifi.WifiManager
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
    private val card = Color.rgb(24, 28, 40)
    private val chipBg = Color.rgb(42, 47, 64)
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

    private val line = Color.rgb(48, 54, 74)

    private fun rounded(c: Int, r: Int, stroke: Boolean = false): GradientDrawable {
        val d = GradientDrawable()
        d.setColor(c)
        d.cornerRadius = dp(r).toFloat()
        if (stroke) d.setStroke(dp(1), line)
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
        v.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
        return v
    }

    /** Big square key used for remote controls. */
    private fun key(t: String, sp: Float = 22f, primary: Boolean = false, onClick: () -> Unit): TextView {
        val v = button(t, primary, sp, onClick)
        v.setPadding(dp(4), 0, dp(4), 0)
        return v
    }

    private fun row(vararg v: View): LinearLayout {
        val r = LinearLayout(this)
        for ((i, x) in v.withIndex()) {
            r.addView(x, LinearLayout.LayoutParams(0, dp(54), 1f).also { it.marginStart = dp(if (i == 0) 0 else 8) })
        }
        return r
    }

    private fun cardBox(): LinearLayout {
        val c = LinearLayout(this)
        c.orientation = LinearLayout.VERTICAL
        c.background = rounded(card, 20, true)
        c.setPadding(dp(16), dp(14), dp(16), dp(16))
        return c
    }

    private fun badge(n: String): TextView {
        val b = label(n, 14f, Color.WHITE, true)
        b.gravity = Gravity.CENTER
        val g = GradientDrawable()
        g.shape = GradientDrawable.OVAL
        g.setColor(violet)
        b.background = g
        return b
    }

    private fun head(n: String, title: String, right: View? = null): LinearLayout {
        val h = LinearLayout(this)
        h.gravity = Gravity.CENTER_VERTICAL
        if (n.isNotEmpty()) h.addView(badge(n), LinearLayout.LayoutParams(dp(28), dp(28)).also { it.marginEnd = dp(10) })
        h.addView(label(title, 17f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
        if (right != null) h.addView(right)
        return h
    }

    private fun pill(t: String, c: Int): TextView {
        val v = label(t, 12f, c, true)
        v.setPadding(dp(10), dp(4), dp(10), dp(4))
        v.background = rounded(Color.argb(40, Color.red(c), Color.green(c), Color.blue(c)), 20)
        return v
    }

    private fun sec(t: String): TextView = label(t, 13f, sub, true).also { it.setPadding(dp(4), dp(18), dp(4), dp(8)) }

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
        content = FrameLayout(this)
        content.setBackgroundColor(bg)
        content.setOnApplyWindowInsetsListener { v, ins ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = ins.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(ins.systemWindowInsetLeft, ins.systemWindowInsetTop, ins.systemWindowInsetRight, ins.systemWindowInsetBottom)
            }
            ins
        }
        setContentView(content)
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                val b = back
                if (b != null) b() else finish()
            }
        }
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
        lockWifi(false)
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
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 77 && resultCode == RESULT_OK && data != null) {
            startForegroundService(Intent(this, MirrorService::class.java).putExtra("code", resultCode).putExtra("data", data))
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (Build.VERSION.SDK_INT >= 33) return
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

    private fun roleCard(emoji: String, title: String, desc: String, onClick: () -> Unit): LinearLayout {
        val c = LinearLayout(this)
        c.gravity = Gravity.CENTER_VERTICAL
        c.background = rounded(card, 22, true)
        c.setPadding(dp(18), dp(20), dp(18), dp(20))
        c.addView(label(emoji, 34f), LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(16) })
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.addView(label(title, 18f, Color.WHITE, true))
        t.addView(label(desc, 13f, sub).also { it.setPadding(0, dp(3), 0, 0) })
        c.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        c.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            onClick()
        }
        return c
    }

    private fun showRoles() {
        back = null
        inRemote = false
        val (sv, col) = scroller()
        col.addView(label("Tab Remote", 32f, Color.WHITE, true).also { it.setPadding(0, dp(24), 0, 0) })
        col.addView(label("تحكم بتابلتك من جوالك عبر الواي فاي", 15f, sub).also { it.setPadding(0, dp(6), 0, dp(28)) })
        col.addView(label("ما هو هذا الجهاز؟", 14f, sub, true).also { it.setPadding(dp(4), 0, 0, dp(10)) })
        col.addView(roleCard("📱", "هذا هو الجوال", "الريموت: ماوس وصوت وكتابة وتطبيقات") { setRole("phone") }, lp(-1, -2))
        col.addView(roleCard("📟", "هذا هو التابلت", "الجهاز الذي سيتم التحكم به") { setRole("tablet") }, gap(lp(-1, -2), 12))
        col.addView(label("ثبّت التطبيق على الجهازين ثم اختر لكل جهاز دوره. تظهر هذه الشاشة مرة واحدة فقط.", 12f, sub).also { it.setPadding(dp(6), dp(20), dp(6), 0) })
        footer(col)
        setScreen(sv)
    }


    private fun footer(col: LinearLayout) {
        val v = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: ""
        } catch (e: Exception) {
            ""
        }
        val t = label("الإصدار $v  ·  سياسة الخصوصية", 12f, sub)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(8), dp(22), dp(8), dp(8))
        t.setOnClickListener { openPrivacy() }
        col.addView(t, lp(-1, -2))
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

    private var leftView: TextView? = null

    private val privacyUrl = "https://ehssandev.github.io/my-way/privacy.html"

    private fun openPrivacy() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(privacyUrl)))
        } catch (e: Exception) {
            toast(privacyUrl)
        }
    }

    /** Prominent disclosure and consent required before the accessibility service is enabled. */
    private fun consentThen(next: () -> Unit) {
        if (cfg().getBoolean("consent", false)) {
            next()
            return
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("إفصاح عن استخدام خدمة إمكانية الوصول")
            .setMessage(
                "يحتاج Tab Remote إلى خدمة إمكانية الوصول (AccessibilityService) على هذا التابلت فقط، " +
                        "ليتمكن جوالك المقترن من التحكم به.\n\n" +
                        "تُستخدم الخدمة من أجل:\n" +
                        "• تنفيذ النقر والسحب والتمرير حسب أوامرك من الجوال.\n" +
                        "• أزرار النظام: رجوع، الرئيسية، الأخيرة، الإشعارات، قفل الشاشة، لقطة الشاشة.\n" +
                        "• الكتابة في حقل النص الذي تحدده على التابلت (يقرأ التطبيق هذا الحقل وحده لإضافة ما تكتبه).\n" +
                        "• رسم مؤشر الماوس فوق الشاشة.\n\n" +
                        "لا يقرأ التطبيق محتوى شاشتك ولا يخزّنه ولا يرسله إلى أي جهة، ولا ينفّذ أي إجراء " +
                        "إلا بأمر مباشر منك من جوال أقترنتَ به. تعمل الاتصالات داخل شبكتك المحلية فقط. " +
                        "يمكنك إيقاف الخدمة في أي وقت من إعدادات إمكانية الوصول."
            )
            .setPositiveButton("أوافق") { _, _ ->
                cfg().edit().putBoolean("consent", true).apply()
                next()
            }
            .setNeutralButton("سياسة الخصوصية") { _, _ -> openPrivacy() }
            .setNegativeButton("لا أوافق", null)
            .setCancelable(false)
            .show()
    }

    private fun requestProjection() {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), 77)
        } catch (e: Exception) {
            toast("تعذر فتح نافذة المشاركة")
        }
    }

    private fun startMirrorFlow() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 78)
        } else requestProjection()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 78) requestProjection()
    }

    private fun showTablet() {
        back = null
        inRemote = false
        val (sv, col) = scroller()
        col.addView(label("التابلت", 28f, Color.WHITE, true))
        col.addView(label("اتبع الخطوتين ليتحكم جوالك بهذا التابلت.", 14f, sub).also { it.setPadding(0, dp(4), 0, dp(16)) })

        // step 1
        val on = accessibilityOn()
        val st = cardBox()
        st.addView(head("1", "تفعيل الخدمة", pill(if (on) "تعمل ✓" else "متوقفة", if (on) green else red)))
        if (on) {
            val live = Host.live.toList()
            st.addView(
                label(if (live.isEmpty()) "بانتظار اتصال الجوال" else "متصل الآن: " + live.joinToString("، "), 14f, if (live.isEmpty()) sub else green, live.isNotEmpty())
                    .also { it.setPadding(0, dp(10), 0, 0) }
            )
            if (Host.ip.isNotEmpty()) st.addView(label("العنوان: ${Host.ip}:${Host.port}", 12f, sub).also { it.setPadding(0, dp(4), 0, 0) })
        } else {
            st.addView(label("اضغط الزر، ثم اختر «Tab Remote» وفعّله. هذا يسمح للجوال بالنقر والتمرير على هذا التابلت.", 13f, sub).also { it.setPadding(0, dp(10), 0, dp(12)) })
            st.addView(button("فتح الإعدادات", true, 16f) {
                consentThen {
                    try {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    } catch (e: Exception) {
                    }
                }
            }, lp(-1, -2))
        }
        col.addView(st, lp(-1, -2))

        // step 2
        val pc = cardBox()
        pc.addView(head("2", "اقتران الجوال"))
        leftView = null
        val code = Host.code
        if (code != null && Host.codeValid()) {
            val c = label(code.substring(0, 3) + " " + code.substring(3), 44f, Color.rgb(196, 181, 253), true)
            c.gravity = Gravity.CENTER
            c.background = rounded(Color.rgb(18, 20, 30), 16)
            c.setPadding(0, dp(16), 0, dp(16))
            pc.addView(c, gap(lp(-1, -2), 12))
            val lv = label("", 13f, sub)
            lv.gravity = Gravity.CENTER
            lv.setPadding(0, dp(10), 0, 0)
            leftView = lv
            pc.addView(lv, lp(-1, -2))
            pc.addView(label("أدخل هذا الرمز في الجوال عند الضغط على «اقتران».", 12f, sub).also { it.gravity = Gravity.CENTER; it.setPadding(0, dp(4), 0, 0) })
        } else {
            pc.addView(
                label(
                    if (code != null && Host.fails >= 5) "أُوقف الاقتران بعد محاولات خاطئة كثيرة. اطلب رمزاً جديداً."
                    else "اضغط الزر ليظهر رمز من 6 أرقام تدخله في الجوال مرة واحدة فقط.",
                    13f, sub
                ).also { it.setPadding(0, dp(10), 0, dp(12)) }
            )
            pc.addView(button("إظهار رمز الاقتران", on, 16f) {
                Host.newCode()
                showTablet()
            }, lp(-1, -2))
        }
        col.addView(pc, gap(lp(-1, -2), 12))

        val mr = cardBox()
        mr.addView(head("3", "مشاركة الشاشة (اختياري)", pill(if (Mirror.ready) "جاهزة ✓" else "متوقفة", if (Mirror.ready) green else sub)))
        mr.addView(label("تسمح للجوال بعرض شاشة التابلت والتحكم بها باللمس. عند ظهور نافذة النظام اختر «الشاشة بالكامل».", 13f, sub).also { it.setPadding(0, dp(10), 0, dp(12)) })
        mr.addView(button(if (Mirror.ready) "إيقاف المشاركة" else "السماح بمشاركة الشاشة", !Mirror.ready, 15f) {
            if (Mirror.ready) {
                stopService(Intent(this, MirrorService::class.java))
            } else {
                startMirrorFlow()
            }
        }, lp(-1, -2))
        col.addView(mr, gap(lp(-1, -2), 12))

        val devs = Host.devices(this)
        if (devs.isNotEmpty()) {
            col.addView(sec("الأجهزة المقترنة"))
            for (d in devs) {
                val r = LinearLayout(this)
                r.gravity = Gravity.CENTER_VERTICAL
                r.background = rounded(card, 16, true)
                r.setPadding(dp(16), dp(10), dp(10), dp(10))
                r.addView(label("📱  " + d.name, 15f, Color.WHITE, true), LinearLayout.LayoutParams(0, -2, 1f))
                r.addView(button("حذف", false, 13f) {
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
            col.addView(sec("اختياري"))
            val bc = cardBox()
            bc.addView(label("للتحكم بسطوع الشاشة من الجوال امنح التطبيق إذن تعديل إعدادات النظام.", 13f, sub))
            bc.addView(button("منح إذن السطوع", false, 14f) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                }
            }, gap(lp(-1, -2), 10))
            col.addView(bc, lp(-1, -2))
        }
        col.addView(
            label("💡 استثنِ التطبيق من «توفير البطارية» حتى لا يوقف النظام الخدمة، وأبقِ الواي فاي يعمل أثناء السكون.", 12f, sub)
                .also { it.setPadding(dp(6), dp(18), dp(6), 0) }
        )
        changeRole(col)
        footer(col)
        setScreen(sv)

        if (leftView != null) {
            val r = object : Runnable {
                override fun run() {
                    if (cfg().getString("role", "") != "tablet" || inRemote) return
                    if (!Host.codeValid()) {
                        showTablet()
                        return
                    }
                    val left = ((Host.codeUntil - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
                    leftView?.text = "ينتهي بعد $left ثانية"
                    main.postDelayed(this, 1000)
                }
            }
            refresh = r
            r.run()
        }
    }

    // ---------- phone: choose a tablet ----------

    private fun myName() = Build.MODEL

    private var autoTried = false

    private fun tabletRow(name: String, sub1: String, subColor: Int, action: String, primary: Boolean, onClick: () -> Unit, extra: View? = null): LinearLayout {
        val r = LinearLayout(this)
        r.gravity = Gravity.CENTER_VERTICAL
        r.background = rounded(card, 18, true)
        r.setPadding(dp(16), dp(14), dp(12), dp(14))
        r.addView(label("📟", 26f), LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(12) })
        val t = LinearLayout(this)
        t.orientation = LinearLayout.VERTICAL
        t.addView(label(name, 17f, Color.WHITE, true))
        t.addView(label(sub1, 12f, subColor))
        r.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        if (extra != null) r.addView(extra, LinearLayout.LayoutParams(-2, -2).also { it.marginEnd = dp(8) })
        r.addView(button(action, primary, 14f, onClick))
        return r
    }

    private fun showPhoneHome() {
        inRemote = false
        wantConnected = false
        back = null
        val (sv, col) = scroller()
        col.addView(label("الريموت", 28f, Color.WHITE, true))
        col.addView(label("اختر التابلت للتحكم به. يجب أن يكون الجهازان على نفس الواي فاي.", 14f, sub).also { it.setPadding(0, dp(4), 0, dp(14)) })

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        col.addView(box, lp(-1, -2))

        fun draw() {
            box.removeAllViews()
            val saved = Store.all(this)
            val f = finder?.found ?: emptyMap()
            if (saved.isNotEmpty()) box.addView(sec("أجهزتي"))
            for (s in saved) {
                val addr = f[s.name]
                val del = label("🗑", 18f, sub)
                del.setPadding(dp(8), dp(8), dp(8), dp(8))
                del.setOnClickListener {
                    AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                        .setMessage("حذف ${s.name} من القائمة؟")
                        .setPositiveButton("حذف") { _, _ ->
                            Store.remove(this, s.name)
                            draw()
                        }
                        .setNegativeButton("رجوع", null)
                        .show()
                }
                box.addView(
                    tabletRow(
                        s.name,
                        if (addr != null) "● متاح على الشبكة" else "لم يظهر بعد، سيُجرَّب العنوان المحفوظ",
                        if (addr != null) green else sub,
                        "اتصال", true,
                        { connect(addr?.first ?: s.host, addr?.second ?: s.port, s.secret, null, s.name) },
                        del
                    ),
                    gap(lp(-1, -2), 8)
                )
            }
            val fresh = f.filter { e -> saved.none { it.name == e.key } }
            if (fresh.isNotEmpty()) box.addView(sec("تابلتات جديدة على الشبكة"))
            for ((name, a) in fresh) {
                box.addView(tabletRow(name, "غير مقترن بعد", sub, "اقتران", true, { askCode(a.first, a.second) }), gap(lp(-1, -2), 8))
            }
            if (saved.isEmpty() && fresh.isEmpty()) {
                val e = cardBox()
                e.addView(label("جارٍ البحث عن تابلت...", 16f, Color.WHITE, true))
                e.addView(label("1. افتح التطبيق على التابلت واختر «هذا هو التابلت».", 13f, sub).also { it.setPadding(0, dp(10), 0, 0) })
                e.addView(label("2. فعّل الخدمة من إعدادات إمكانية الوصول.", 13f, sub).also { it.setPadding(0, dp(4), 0, 0) })
                e.addView(label("3. اضغط «إظهار رمز الاقتران» ثم اقترن من هنا.", 13f, sub).also { it.setPadding(0, dp(4), 0, 0) })
                box.addView(e, gap(lp(-1, -2), 8))
            }
        }

        finder?.stop()
        val fd = Finder(this) { draw() }
        finder = fd
        fd.start()
        draw()

        col.addView(button("اتصال يدوي بعنوان IP", false, 14f) {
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
        }, gap(lp(-1, -2), 16))
        changeRole(col)
        setScreen(sv)

        if (!autoTried) {
            autoTried = true
            val last = cfg().getString("last", "")
            Store.all(this).firstOrNull { it.name == last }?.let { connect(it.host, it.port, it.secret, null, it.name) }
        }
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
            cfg().edit().putString("last", if (newSecret != null) tn else knownName ?: tn).apply()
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
        if (Client.status != 2 && mirrorOn) {
            mirrorOn = false
            applyPad?.invoke()
        }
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
            l == "MIRROR OK" -> Client.openVideo { b -> mirrorView?.show(b) }
            l == "MIRROR NO" -> {
                mirrorOn = false
                applyPad?.invoke()
                toast("على التابلت اضغط «السماح بمشاركة الشاشة» أولاً")
            }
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

    private var wifiLock: WifiManager.WifiLock? = null

    private fun lockWifi(on: Boolean) {
        try {
            if (on) {
                if (wifiLock == null) {
                    val w = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                    wifiLock = w.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "tabremote")
                }
                if (wifiLock?.isHeld == false) wifiLock?.acquire()
            } else if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (e: Exception) {
        }
    }

    private fun showHelp() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("طريقة الاستخدام")
            .setMessage(
                "• حرّك إصبعاً واحداً لتحريك المؤشر.\n" +
                        "• نقرة خفيفة = ضغط.\n" +
                        "• اضغط مطولاً ثم حرّك = سحب.\n" +
                        "• إصبعان = تمرير.\n" +
                        "• نقرة بإصبعين = رجوع.\n" +
                        "• أزرار صوت الجوال تتحكم بصوت التابلت."
            )
            .setPositiveButton("حسناً", null)
            .show()
    }

    private fun showRemote() {
        inRemote = true
        lockWifi(true)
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
        top.setPadding(dp(16), dp(12), dp(12), dp(8))
        val tl = LinearLayout(this)
        tl.orientation = LinearLayout.VERTICAL
        tl.addView(label(Client.tablet.ifEmpty { "التابلت" }, 18f, Color.WHITE, true))
        val dot = label("", 12f, green, true)
        statusDot = dot
        tl.addView(dot)
        top.addView(tl, LinearLayout.LayoutParams(0, -2, 1f))
        top.addView(button("؟", false, 15f) { showHelp() }, LinearLayout.LayoutParams(dp(46), -2).also { it.marginEnd = dp(8) })
        top.addView(button("قطع", false, 14f) { leaveRemote() })
        root.addView(top)

        val body = FrameLayout(this)
        root.addView(body, lp(-1, 0).also { it.weight = 1f })

        val nav = LinearLayout(this)
        nav.setPadding(dp(6), dp(6), dp(6), dp(8))
        nav.setBackgroundColor(Color.rgb(18, 20, 28))
        val icons = listOf("🖱", "🎚", "⌨", "📱")
        val names = listOf("الماوس", "التحكم", "الكتابة", "التطبيقات")
        val items = ArrayList<Pair<TextView, TextView>>()
        fun select(i: Int) {
            remoteTab = i
            for ((k, p) in items.withIndex()) {
                val on = k == i
                p.first.alpha = if (on) 1f else 0.55f
                p.second.setTextColor(if (on) Color.rgb(196, 181, 253) else sub)
                (p.first.parent as View).background = if (on) rounded(Color.argb(45, 139, 92, 246), 14) else null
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
        for (i in 0 until 4) {
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.gravity = Gravity.CENTER
            c.setPadding(0, dp(8), 0, dp(6))
            val ic = label(icons[i], 22f)
            ic.gravity = Gravity.CENTER
            val tx = label(names[i], 12f, sub, true)
            tx.gravity = Gravity.CENTER
            c.addView(ic, lp(-1, -2))
            c.addView(tx, lp(-1, -2))
            c.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                select(i)
            }
            items.add(ic to tx)
            nav.addView(c, LinearLayout.LayoutParams(0, -2, 1f).also { it.marginStart = dp(if (i == 0) 0 else 4) })
        }
        root.addView(nav)
        setScreen(root)
        select(remoteTab.coerceIn(0, 3))
        onClientStatus()
    }

    private fun leaveRemote() {
        wantConnected = false
        inRemote = false
        autoTried = true
        lockWifi(false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        main.removeCallbacks(poll)
        Client.close()
        showPhoneHome()
    }

    private var mirrorOn = false
    private var mirrorView: MirrorView? = null
    private var applyPad: (() -> Unit)? = null

    private fun padTab(): View {
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.setPadding(dp(14), dp(4), dp(14), dp(10))
        val toggle = button("", false, 14f) {}
        val area = FrameLayout(this)
        fun render() {
            toggle.text = if (mirrorOn) "📺 عرض الشاشة يعمل · اضغط للإيقاف" else "📺 عرض شاشة التابلت"
            toggle.background = rounded(if (mirrorOn) violet else chipBg, 14)
            area.removeAllViews()
            if (mirrorOn) {
                val mv = MirrorView(this)
                mv.send = { Client.send(it) }
                mirrorView = mv
                area.addView(mv, FrameLayout.LayoutParams(-1, -1))
            } else {
                mirrorView = null
                val pad = Touchpad(this)
                pad.sens = Store.sens(this)
                pad.send = { Client.sendFast(it) }
                area.addView(pad, FrameLayout.LayoutParams(-1, -1))
            }
        }
        applyPad = { render() }
        toggle.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            mirrorOn = !mirrorOn
            if (mirrorOn) Client.send("MIRROR 1") else {
                Client.send("MIRROR 0")
                Client.closeVideo()
            }
            render()
        }
        render()
        col.addView(toggle, gap(lp(-1, -2), 0))
        col.addView(area, gap(lp(-1, 0), 10).also { it.weight = 1f })
        col.addView(
            row(
                key("◁") { Client.send("BACK") },
                key("○") { Client.send("HOME") },
                key("□") { Client.send("RECENTS") },
                key("🔉") { Client.send("VOL-") },
                key("🔊") { Client.send("VOL+") }
            ),
            gap(lp(-1, -2), 12)
        )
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
        col.setPadding(dp(16), dp(4), dp(16), dp(20))
        sv.addView(col)

        // volume
        val vc = cardBox()
        val vl = label("الصوت", 15f, Color.WHITE, true)
        volLabel = vl
        vc.addView(vl)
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
        vc.addView(vb, gap(lp(-1, -2), 6))
        vc.addView(row(key("−", 24f) { Client.send("VOL-") }, key("🔇", 20f) { Client.send("MUTE") }, key("+", 24f) { Client.send("VOL+") }), gap(lp(-1, -2), 10))
        col.addView(vc, lp(-1, -2))

        // media
        col.addView(sec("الوسائط"))
        col.addView(row(key("⏮") { Client.send("MEDIA prev") }, key("⏯", 24f, true) { Client.send("MEDIA play") }, key("⏭") { Client.send("MEDIA next") }))

        // brightness
        col.addView(sec("سطوع الشاشة"))
        val bc = cardBox()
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
        bc.addView(bb, lp(-1, -2))
        col.addView(bc, lp(-1, -2))

        // mouse speed
        col.addView(sec("سرعة الماوس"))
        val mc = cardBox()
        val mb = SeekBar(this)
        mb.max = 100
        mb.progress = (((Store.sens(this) - 0.5f) / 3.0f) * 100).toInt().coerceIn(0, 100)
        tint(mb)
        mb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {
                Store.setSens(this@MainActivity, 0.5f + (s?.progress ?: 50) / 100f * 3.0f)
            }
        })
        mc.addView(mb, lp(-1, -2))
        mc.addView(
            row(label("بطيء", 12f, sub).also { it.gravity = Gravity.START }, label("سريع", 12f, sub).also { it.gravity = Gravity.END }),
            lp(-1, -2)
        )
        col.addView(mc, lp(-1, -2))

        // system
        col.addView(sec("النظام"))
        col.addView(row(key("◁") { Client.send("BACK") }, key("○") { Client.send("HOME") }, key("□") { Client.send("RECENTS") }))
        col.addView(row(key("🔔 الإشعارات", 13f) { Client.send("NOTIF") }, key("⚙ سريعة", 13f) { Client.send("QS") }), gap(lp(-1, -2), 8))
        col.addView(row(key("📸 لقطة", 13f) { Client.send("SHOT") }, key("🔒 قفل", 13f) { Client.send("LOCK") }), gap(lp(-1, -2), 8))
        col.addView(row(key("⏻ إغلاق", 13f) { Client.send("POWER") }, key("☀ إيقاظ", 13f) { Client.send("WAKE") }), gap(lp(-1, -2), 8))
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
