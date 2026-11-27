package dev.ehssan.tabremote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.view.Choreographer
import android.widget.FrameLayout
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import java.util.concurrent.CopyOnWriteArrayList

class Dev(val name: String, val secret: String)

/** State shared between the service and the screen of the tablet role. */
object Host {
    @Volatile var service: TabService? = null
    @Volatile var code: String? = null
    @Volatile var codeUntil = 0L
    @Volatile var fails = 0
    @Volatile var ip = ""
    @Volatile var port = 0
    val live = CopyOnWriteArrayList<String>()
    val sessions = java.util.concurrent.ConcurrentHashMap<String, Boolean>()
    var onChange: (() -> Unit)? = null

    private fun p(ctx: Context) = ctx.getSharedPreferences("host", Context.MODE_PRIVATE)

    fun devices(ctx: Context): List<Dev> =
        (p(ctx).getStringSet("devs", emptySet()) ?: emptySet()).mapNotNull {
            val a = it.split("\t")
            if (a.size == 2) Dev(a[0], a[1]) else null
        }.sortedBy { it.name }

    fun add(ctx: Context, name: String, secret: String) {
        val s = HashSet(p(ctx).getStringSet("devs", emptySet()) ?: emptySet())
        s.removeAll { it.startsWith(name + "\t") }
        s.add(name + "\t" + secret)
        p(ctx).edit().putStringSet("devs", s).apply()
    }

    fun remove(ctx: Context, name: String) {
        val s = HashSet(p(ctx).getStringSet("devs", emptySet()) ?: emptySet())
        s.removeAll { it.startsWith(name + "\t") }
        p(ctx).edit().putStringSet("devs", s).apply()
    }

    fun newCode(): String {
        fails = 0
        val c = String.format("%06d", SecureRandom().nextInt(1_000_000))
        code = c
        codeUntil = System.currentTimeMillis() + 120000
        return c
    }

    fun codeValid() = code != null && System.currentTimeMillis() < codeUntil && fails < 5
}

private class CursorView(ctx: Context) : View(ctx) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val d = resources.displayMetrics.density

    init {
        fill.color = Color.WHITE
        line.color = Color.BLACK
        line.style = Paint.Style.STROKE
        line.strokeWidth = 2f * d
        line.strokeJoin = Paint.Join.ROUND
        path.moveTo(2 * d, 2 * d)
        path.lineTo(2 * d, 30 * d)
        path.lineTo(9 * d, 23 * d)
        path.lineTo(15 * d, 36 * d)
        path.lineTo(19 * d, 34 * d)
        path.lineTo(13 * d, 22 * d)
        path.lineTo(23 * d, 22 * d)
        path.close()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((26 * d).toInt(), (40 * d).toInt())

    override fun onDraw(c: Canvas) {
        c.drawPath(path, fill)
        c.drawPath(path, line)
    }
}

class TabService : AccessibilityService() {

    private val main = Handler(Looper.getMainLooper())
    private var wm: WindowManager? = null
    private var cursor: CursorView? = null
    private var layer: FrameLayout? = null
    private var cx = 0f
    private var cy = 0f
    private var px = 0f
    private var py = 0f
    private var animating = false
    private var wifiLock: WifiManager.WifiLock? = null
    private val mvLock = Any()
    private var mdx = 0f
    private var mdy = 0f
    private var mPosted = false

    private val frame = object : Choreographer.FrameCallback {
        override fun doFrame(t: Long) {
            val v = cursor
            if (v == null) {
                animating = false
                return
            }
            val ex = px - cx
            val ey = py - cy
            if (Math.abs(ex) < 0.5f && Math.abs(ey) < 0.5f) {
                cx = px
                cy = py
                animating = false
            } else {
                cx += ex * 0.8f
                cy += ey * 0.8f
                Choreographer.getInstance().postFrameCallback(this)
            }
            v.translationX = cx
            v.translationY = cy
        }
    }
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null
    private var nsd: NsdManager? = null
    private var reg: NsdManager.RegistrationListener? = null

    private val hideCursor = Runnable { cursor?.visibility = View.GONE }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        Host.service = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        try {
            val w = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiLock = w.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "tabremote").also { it.acquire() }
        } catch (e: Exception) {
        }
        startServer()
        main.post { Host.onChange?.invoke() }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        Host.service = null
        try {
            server?.close()
        } catch (e: Exception) {
        }
        try {
            reg?.let { nsd?.unregisterService(it) }
        } catch (e: Exception) {
        }
        try {
            udp?.close()
        } catch (e: Exception) {
        }
        removeCursor()
        try {
            wifiLock?.release()
        } catch (e: Exception) {
        }
        main.post { Host.onChange?.invoke() }
        return super.onUnbind(intent)
    }

    // ---------- network ----------

    private fun localIp(): String {
        try {
            for (ni in NetworkInterface.getNetworkInterfaces()) {
                if (!ni.isUp || ni.isLoopback) continue
                for (a in ni.inetAddresses) if (a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress ?: ""
            }
        } catch (e: Exception) {
        }
        return ""
    }

    private fun startServer() {
        Thread {
            val ss = try {
                ServerSocket(Net.PORT)
            } catch (e: Exception) {
                try {
                    ServerSocket(0)
                } catch (e2: Exception) {
                    return@Thread
                }
            }
            server = ss
            Host.port = ss.localPort
            startUdp(ss.localPort)
            Host.ip = localIp()
            main.post {
                registerNsd(ss.localPort)
                Host.onChange?.invoke()
            }
            while (!ss.isClosed) {
                try {
                    val s = ss.accept()
                    Thread { handle(s) }.start()
                } catch (e: Exception) {
                    break
                }
            }
        }.start()
    }

    private fun registerNsd(port: Int) {
        try {
            val m = getSystemService(Context.NSD_SERVICE) as NsdManager
            nsd = m
            val info = NsdServiceInfo()
            info.serviceName = "TabRemote-" + Build.MODEL
            info.serviceType = Net.TYPE
            info.port = port
            val l = object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(i: NsdServiceInfo?) {}
                override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
                override fun onServiceUnregistered(i: NsdServiceInfo?) {}
                override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            }
            reg = l
            m.registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {
        }
    }

    private fun queueMove(dx: Float, dy: Float) {
        synchronized(mvLock) {
            mdx += dx
            mdy += dy
            if (!mPosted) {
                mPosted = true
                main.post {
                    var a: Float
                    var b: Float
                    synchronized(mvLock) {
                        a = mdx
                        b = mdy
                        mdx = 0f
                        mdy = 0f
                        mPosted = false
                    }
                    move(a, b)
                }
            }
        }
    }

    private fun startUdp(port: Int) {
        Thread {
            try {
                val ds = DatagramSocket(port)
                udp = ds
                val buf = ByteArray(128)
                val pk = DatagramPacket(buf, buf.size)
                while (!ds.isClosed) {
                    pk.length = buf.size
                    ds.receive(pk)
                    val t = String(pk.data, 0, pk.length).split(" ")
                    if (t.size == 3 && Host.sessions.containsKey(t[0])) {
                        val dx = t[1].toFloatOrNull() ?: continue
                        val dy = t[2].toFloatOrNull() ?: continue
                        queueMove(dx, dy)
                    }
                }
            } catch (e: Exception) {
            }
        }.start()
    }

    private fun handle(s: Socket) {
        var who = ""
        var tok = ""
        var keep = false
        try {
            s.tcpNoDelay = true
            s.soTimeout = 20000
            val rd = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
            val wr = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8), false)
            val lock = Any()
            val out: (String) -> Unit = { l ->
                synchronized(lock) {
                    wr.print(l + "\n")
                    wr.flush()
                }
            }
            val nonce = Net.rnd(16)
            out("CHAL " + Net.hex(nonce))
            val first = rd.readLine() ?: return
            if (first.startsWith("VID ")) {
                val t = first.substring(4).trim()
                if (Host.sessions.containsKey(t) && Mirror.wanted) {
                    keep = true
                    Mirror.attach(s)
                }
                return
            }
            val a = first.split(" ", limit = 3)
            if (a.size < 3) {
                out("FAIL format")
                return
            }
            val name = Net.clean(a[2])
            val proof = try {
                Net.unhex(a[1])
            } catch (e: Exception) {
                out("FAIL format")
                return
            }
            when (a[0]) {
                "PAIR" -> {
                    val c = Host.code
                    if (c == null || !Host.codeValid()) {
                        out("FAIL pairing-off")
                        return
                    }
                    if (!Net.eq(proof, Net.hmac(c.toByteArray(), nonce))) {
                        Host.fails++
                        out("FAIL bad-code")
                        return
                    }
                    val secret = Net.rnd(32)
                    val mask = Net.mask(c, nonce)
                    val enc = ByteArray(32) { (secret[it].toInt() xor mask[it].toInt()).toByte() }
                    Host.add(this, name, Net.hex(secret))
                    Host.code = null
                    out("PAIRED " + Net.hex(enc) + " " + Build.MODEL)
                }

                "AUTH" -> {
                    val ok = Host.devices(this).any { Net.eq(proof, Net.hmac(Net.unhex(it.secret), nonce)) }
                    if (!ok) {
                        out("FAIL unknown")
                        return
                    }
                    out("OK " + Build.MODEL)
                }

                else -> {
                    out("FAIL format")
                    return
                }
            }
            who = name
            tok = Net.hex(Net.rnd(8))
            Host.sessions[tok] = true
            out("TOKEN " + tok)
            s.soTimeout = 0
            Host.live.add(who)
            main.post { Host.onChange?.invoke() }
            while (true) {
                val l = rd.readLine() ?: break
                try {
                    exec(l, out)
                } catch (e: Exception) {
                    out("ERR " + (e.message ?: "error"))
                }
            }
        } catch (e: Exception) {
        } finally {
            if (tok.isNotEmpty()) {
                Host.sessions.remove(tok)
                Mirror.stopStream()
            }
            if (who.isNotEmpty()) {
                Host.live.remove(who)
                main.post {
                    dragEnd()
                    Host.onChange?.invoke()
                }
            }
            if (!keep) {
                try {
                    s.close()
                } catch (e: Exception) {
                }
            }
        }
    }

    // ---------- commands ----------

    private fun audio() = getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private fun state(): String {
        val am = audio()
        val b = try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (e: Exception) {
            -1
        }
        return "STATE " + am.getStreamVolume(AudioManager.STREAM_MUSIC) + " " +
                am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) + " " + b
    }

    private fun exec(line: String, out: (String) -> Unit) {
        val p = line.trim().split(" ")
        when (p[0]) {
            "M" -> {
                val dx = p[1].toFloat()
                val dy = p[2].toFloat()
                queueMove(dx, dy)
            }

            "TAP" -> main.post { ensureCursor(); tap(px, py, 40) }
            "MIRROR" -> if (p[1] == "1") {
                if (Mirror.ready) {
                    Mirror.wanted = true
                    out("MIRROR OK")
                } else out("MIRROR NO")
            } else Mirror.stopStream()

            "TD" -> {
                val x = p[1].toFloat()
                val y = p[2].toFloat()
                main.post { absTo(x, y); dragStart() }
            }

            "TM" -> {
                val x = p[1].toFloat()
                val y = p[2].toFloat()
                main.post { absTo(x, y); if (dStroke != null) dragPump() }
            }

            "TU" -> {
                val x = p[1].toFloat()
                val y = p[2].toFloat()
                main.post { absTo(x, y); dragEnd() }
            }

            "DS" -> main.post { dragStart() }
            "DE" -> main.post { dragEnd() }
            "SCR" -> {
                val dx = p[1].toFloat()
                val dy = p[2].toFloat()
                main.post { scroll(dx, dy) }
            }

            "BACK" -> main.post { performGlobalAction(GLOBAL_ACTION_BACK) }
            "HOME" -> main.post { performGlobalAction(GLOBAL_ACTION_HOME) }
            "RECENTS" -> main.post { performGlobalAction(GLOBAL_ACTION_RECENTS) }
            "NOTIF" -> main.post { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }
            "QS" -> main.post { performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) }
            "SHOT" -> main.post { performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT) }
            "LOCK" -> main.post { performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN) }
            "POWER" -> main.post { performGlobalAction(GLOBAL_ACTION_POWER_DIALOG) }
            "VOL+" -> {
                audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                out(state())
            }

            "VOL-" -> {
                audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                out(state())
            }

            "MUTE" -> {
                audio().adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
                out(state())
            }

            "VOLSET" -> {
                val am = audio()
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (p[1].toInt() * max / 100).coerceIn(0, max), AudioManager.FLAG_SHOW_UI)
                out(state())
            }

            "MEDIA" -> {
                val code = when (p[1]) {
                    "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
                    "prev" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                val am = audio()
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            }

            "BRIGHT" -> {
                if (!Settings.System.canWrite(this)) {
                    out("ERR bright-permission")
                } else {
                    val v = (p[1].toInt() * 255 / 100).coerceIn(1, 255)
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
                    out(state())
                }
            }

            "TYPE" -> {
                val t = String(Base64.decode(p[1], Base64.NO_WRAP), Charsets.UTF_8)
                main.post { typeText(t) }
            }

            "BKSP" -> main.post { backspace() }
            "ENTER" -> main.post { enter() }
            "LAUNCH" -> {
                val i = packageManager.getLaunchIntentForPackage(p[1])
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    main.post { startActivity(i) }
                }
            }

            "APPS" -> {
                val pm = packageManager
                val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                pm.queryIntentActivities(q, 0)
                    .map { it.activityInfo.packageName to it.loadLabel(pm).toString().replace(Regex("[\\t\\r\\n]"), " ") }
                    .distinctBy { it.first }
                    .sortedBy { it.second.lowercase() }
                    .forEach { out("APP\t" + it.first + "\t" + it.second) }
                out("APPS_END")
            }

            "STATE?" -> out(state())
            "WAKE" -> {
                @Suppress("DEPRECATION")
                val w = (getSystemService(Context.POWER_SERVICE) as PowerManager).newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "tabremote:wake"
                )
                w.acquire(3000)
            }
        }
    }

    // ---------- cursor and gestures ----------

    private fun screen(): DisplayMetrics {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm?.defaultDisplay?.getRealMetrics(dm)
        return dm
    }

    private fun params(x: Int, y: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = x
        lp.y = y
        return lp
    }

    private fun ensureCursor() {
        if (cursor != null) return
        val dm = screen()
        if (px == 0f && py == 0f) {
            px = dm.widthPixels / 2f
            py = dm.heightPixels / 2f
            cx = px
            cy = py
        }
        val f = FrameLayout(this)
        val v = CursorView(this)
        f.addView(v, FrameLayout.LayoutParams(-2, -2))
        v.translationX = cx
        v.translationY = cy
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        try {
            wm?.addView(f, lp)
            layer = f
            cursor = v
        } catch (e: Exception) {
        }
    }

    private fun removeCursor() {
        main.removeCallbacks(hideCursor)
        val f = layer ?: return
        layer = null
        cursor = null
        try {
            wm?.removeView(f)
        } catch (e: Exception) {
        }
    }

    private fun move(dx: Float, dy: Float) {
        ensureCursor()
        val v = cursor ?: return
        val dm = screen()
        px = (px + dx).coerceIn(0f, dm.widthPixels - 1f)
        py = (py + dy).coerceIn(0f, dm.heightPixels - 1f)
        v.visibility = View.VISIBLE
        main.removeCallbacks(hideCursor)
        main.postDelayed(hideCursor, 4000)
        if (!animating) {
            animating = true
            Choreographer.getInstance().postFrameCallback(frame)
        }
        if (dStroke != null) dragPump()
    }

    private fun tap(x: Float, y: Float, dur: Long) {
        val path = Path()
        path.moveTo(x, y)
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, dur)).build()
        dispatchGesture(g, null, null)
    }

    private var scrollBusy = false

    private fun scroll(dx: Float, dy: Float) {
        if (scrollBusy || dStroke != null) return
        ensureCursor()
        val dm = screen()
        val x2 = (px + dx).coerceIn(1f, dm.widthPixels - 1f)
        val y2 = (py + dy).coerceIn(1f, dm.heightPixels - 1f)
        val dist = Math.hypot((x2 - px).toDouble(), (y2 - py).toDouble())
        if (dist < 2) return
        val path = Path()
        path.moveTo(px, py)
        path.lineTo(x2, y2)
        val dur = maxOf(100L, (dist * 1.4).toLong())
        scrollBusy = true
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, dur)).build()
        val ok = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) {
                scrollBusy = false
            }

            override fun onCancelled(d: GestureDescription?) {
                scrollBusy = false
            }
        }, null)
        if (!ok) scrollBusy = false
    }

    private var dStroke: GestureDescription.StrokeDescription? = null
    private var dBusy = false
    private var dLx = 0f
    private var dLy = 0f
    private var dEnd = false

    private fun absTo(x: Float, y: Float) {
        val dm = screen()
        px = (x * dm.widthPixels).coerceIn(0f, dm.widthPixels - 1f)
        py = (y * dm.heightPixels).coerceIn(0f, dm.heightPixels - 1f)
        cx = px
        cy = py
        cursor?.visibility = View.GONE
    }

    private fun dragStart() {
        if (dStroke != null) return
        dLx = px
        dLy = py
        dEnd = false
        val path = Path()
        path.moveTo(dLx, dLy)
        val s = GestureDescription.StrokeDescription(path, 0, 1, true)
        dStroke = s
        dBusy = true
        val ok = dispatchGesture(GestureDescription.Builder().addStroke(s).build(), object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) {
                dBusy = false
                dragPump()
            }

            override fun onCancelled(d: GestureDescription?) {
                dStroke = null
                dBusy = false
            }
        }, null)
        if (!ok) {
            dStroke = null
            dBusy = false
        }
    }

    private fun dragPump() {
        val s = dStroke ?: return
        if (dBusy) return
        val tx = px
        val ty = py
        val ending = dEnd
        if (!ending && tx == dLx && ty == dLy) return
        val path = Path()
        path.moveTo(dLx, dLy)
        if (tx != dLx || ty != dLy) path.lineTo(tx, ty)
        val next = s.continueStroke(path, 0, 30, !ending)
        dStroke = if (ending) null else next
        dBusy = true
        val ok = dispatchGesture(GestureDescription.Builder().addStroke(next).build(), object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) {
                dBusy = false
                dLx = tx
                dLy = ty
                dragPump()
            }

            override fun onCancelled(d: GestureDescription?) {
                dStroke = null
                dBusy = false
            }
        }, null)
        if (!ok) {
            dStroke = null
            dBusy = false
        }
    }

    private fun dragEnd() {
        if (dStroke == null) return
        dEnd = true
        dragPump()
    }

    // ---------- typing ----------

    private fun input(): AccessibilityNodeInfo? {
        val r = rootInActiveWindow ?: return null
        return r.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
    }

    private fun setText(n: AccessibilityNodeInfo, s: String) {
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s)
        n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }

    private fun current(n: AccessibilityNodeInfo): String =
        if (n.isShowingHintText) "" else n.text?.toString() ?: ""

    private fun typeText(t: String) {
        val n = input() ?: return
        setText(n, current(n) + t)
    }

    private fun backspace() {
        val n = input() ?: return
        val c = current(n)
        if (c.isEmpty()) return
        setText(n, c.substring(0, c.offsetByCodePoints(c.length, -1)))
    }

    private fun enter() {
        val n = input() ?: return
        if (Build.VERSION.SDK_INT >= 30) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
    }
}
