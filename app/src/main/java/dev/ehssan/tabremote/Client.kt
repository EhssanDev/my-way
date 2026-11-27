package dev.ehssan.tabremote

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue

class Saved(val name: String, val host: String, val port: Int, val secret: String)

/** Tablets this phone has paired with. */
object Store {
    private fun p(ctx: Context) = ctx.getSharedPreferences("remote", Context.MODE_PRIVATE)

    fun all(ctx: Context): List<Saved> =
        (p(ctx).getStringSet("tabs", emptySet()) ?: emptySet()).mapNotNull {
            val a = it.split("\t")
            if (a.size == 4) Saved(a[0], a[1], a[2].toIntOrNull() ?: Net.PORT, a[3]) else null
        }.sortedBy { it.name }

    fun save(ctx: Context, s: Saved) {
        val set = HashSet(p(ctx).getStringSet("tabs", emptySet()) ?: emptySet())
        set.removeAll { it.startsWith(s.name + "\t") }
        set.add(s.name + "\t" + s.host + "\t" + s.port + "\t" + s.secret)
        p(ctx).edit().putStringSet("tabs", set).apply()
    }

    fun remove(ctx: Context, name: String) {
        val set = HashSet(p(ctx).getStringSet("tabs", emptySet()) ?: emptySet())
        set.removeAll { it.startsWith(name + "\t") }
        p(ctx).edit().putStringSet("tabs", set).apply()
    }

    fun sens(ctx: Context) = p(ctx).getFloat("sens", 1.5f)
    fun setSens(ctx: Context, v: Float) = p(ctx).edit().putFloat("sens", v).apply()
}

/** The phone's connection to one tablet. */
object Client {
    @Volatile var status = 0 // 0 off, 1 connecting, 2 connected
    @Volatile var tablet = ""
    var onStatus: (() -> Unit)? = null
    var onLine: ((String) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val q = LinkedBlockingQueue<String>()
    private var sock: Socket? = null
    private var gen = 0

    fun send(s: String) {
        if (status == 2) q.offer(s)
    }

    @Volatile private var vsock: Socket? = null
    private var lastHost = ""
    private var lastPort = 0

    fun closeVideo() {
        try {
            vsock?.close()
        } catch (e: Exception) {
        }
        vsock = null
    }

    /** Opens the screen-sharing stream; [onFrame] runs on the main thread. */
    fun openVideo(onFrame: (Bitmap) -> Unit) {
        closeVideo()
        val h = lastHost
        val p = lastPort
        val t = uTok
        val g = gen
        Thread {
            try {
                val s = Socket()
                s.connect(InetSocketAddress(h, p), 4000)
                s.tcpNoDelay = true
                vsock = s
                val o = s.getOutputStream()
                o.write(("VID " + t + "\n").toByteArray())
                o.flush()
                val di = DataInputStream(BufferedInputStream(s.getInputStream(), 65536))
                while (true) { // skip the greeting line
                    if (di.read() == 10) break
                }
                while (g == gen) {
                    val n = di.readInt()
                    if (n <= 0 || n > 3_000_000) break
                    val b = ByteArray(n)
                    di.readFully(b)
                    val bm = BitmapFactory.decodeByteArray(b, 0, n)
                    if (bm != null) main.post { onFrame(bm) }
                }
            } catch (e: Exception) {
            } finally {
                try {
                    vsock?.close()
                } catch (e: Exception) {
                }
            }
        }.start()
    }

    @Volatile private var udp: DatagramSocket? = null
    private var uAddr: InetAddress? = null
    private var uPort = 0
    private var uTok = ""
    private val ex = Executors.newSingleThreadExecutor()

    private fun closeUdp() {
        try {
            udp?.close()
        } catch (e: Exception) {
        }
        udp = null
    }

    private fun openUdp(h: String, p: Int, t: String) {
        closeUdp()
        try {
            uAddr = InetAddress.getByName(h)
            uPort = p
            uTok = t
            udp = DatagramSocket()
        } catch (e: Exception) {
        }
    }

    /** Pointer moves go over UDP (no retransmit stalls); everything else stays on TCP. */
    fun sendFast(s: String) {
        if (status != 2) return
        val u = udp
        if (u != null && s.startsWith("M ")) {
            val b = (uTok + " " + s.substring(2)).toByteArray()
            ex.execute {
                try {
                    u.send(DatagramPacket(b, b.size, uAddr, uPort))
                } catch (e: Exception) {
                }
            }
        } else q.offer(s)
    }

    fun close() {
        gen++
        status = 0
        closeUdp()
        closeVideo()
        try {
            sock?.close()
        } catch (e: Exception) {
        }
        q.clear()
        main.post { onStatus?.invoke() }
    }

    /** [done] runs on the main thread: ok, message, tablet name, new secret (set after pairing). */
    fun connect(host: String, port: Int, me: String, secret: String?, code: String?, done: (Boolean, String, String, String?) -> Unit) {
        try {
            sock?.close()
        } catch (e: Exception) {
        }
        lastHost = host
        lastPort = port
        val g = ++gen
        status = 1
        main.post { onStatus?.invoke() }
        Thread {
            var fail = "تعذر الاتصال"
            var newSecret: String? = null
            try {
                val s = Socket()
                s.connect(InetSocketAddress(host, port), 4000)
                s.tcpNoDelay = true
                s.soTimeout = 8000
                sock = s
                val rd = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val wr = PrintWriter(OutputStreamWriter(s.getOutputStream(), Charsets.UTF_8), false)
                val ch = (rd.readLine() ?: throw Exception()).split(" ")
                if (ch[0] != "CHAL") throw Exception()
                val nonce = Net.unhex(ch[1])
                val key = if (secret != null) Net.unhex(secret) else (code ?: "").toByteArray()
                val cmd = if (secret != null) "AUTH" else "PAIR"
                wr.print(cmd + " " + Net.hex(Net.hmac(key, nonce)) + " " + Net.clean(me) + "\n")
                wr.flush()
                val r = (rd.readLine() ?: throw Exception()).split(" ", limit = 3)
                var name = ""
                when (r[0]) {
                    "OK" -> name = r.getOrElse(1) { "" } + if (r.size > 2) " " + r[2] else ""
                    "PAIRED" -> {
                        val enc = Net.unhex(r[1])
                        val mask = Net.mask(code ?: "", nonce)
                        val sec = ByteArray(32) { (enc[it].toInt() xor mask[it].toInt()).toByte() }
                        newSecret = Net.hex(sec)
                        name = r.getOrElse(2) { "" }
                    }

                    else -> {
                        fail = when (r.getOrElse(1) { "" }) {
                            "bad-code" -> "الرمز غير صحيح"
                            "pairing-off" -> "فعّل «اقتران جهاز جديد» على التابلت أولاً"
                            "unknown" -> "هذا الجوال غير مقترن، اقترن من جديد"
                            else -> "تعذر الاتصال"
                        }
                        throw Exception()
                    }
                }
                s.soTimeout = 0
                if (g != gen) {
                    s.close()
                    return@Thread
                }
                tablet = name
                q.clear()
                status = 2
                main.post {
                    done(true, "", name, newSecret)
                    onStatus?.invoke()
                }
                val w = Thread {
                    try {
                        while (g == gen) {
                            val l = q.take()
                            wr.print(l + "\n")
                            wr.flush()
                        }
                    } catch (e: Exception) {
                    }
                }
                w.start()
                while (g == gen) {
                    val l = rd.readLine() ?: break
                    if (l.startsWith("TOKEN ")) {
                        openUdp(host, port, l.substring(6).trim())
                        continue
                    }
                    main.post { onLine?.invoke(l) }
                }
                w.interrupt()
            } catch (e: Exception) {
                if (g == gen && status != 2) {
                    status = 0
                    main.post {
                        done(false, fail, "", null)
                        onStatus?.invoke()
                    }
                    return@Thread
                }
            }
            if (g == gen) {
                status = 0
                closeUdp()
                try {
                    sock?.close()
                } catch (e: Exception) {
                }
                main.post { onStatus?.invoke() }
            }
        }.start()
    }
}

/** Finds tablets on the Wi-Fi through mDNS. */
class Finder(private val ctx: Context, private val changed: () -> Unit) {
    val found = LinkedHashMap<String, Pair<String, Int>>()
    private val main = Handler(Looper.getMainLooper())
    private val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val queue = ArrayList<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    private fun next() {
        if (queue.isEmpty()) {
            resolving = false
            return
        }
        resolving = true
        val i = queue.removeAt(0)
        try {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) {
                    main.post { next() }
                }

                override fun onServiceResolved(s: NsdServiceInfo) {
                    val h = s.host?.hostAddress
                    if (h != null) {
                        val nm = s.serviceName.removePrefix("TabRemote-")
                        main.post {
                            found[nm] = h to s.port
                            changed()
                            next()
                        }
                    } else main.post { next() }
                }
            })
        } catch (e: Exception) {
            main.post { next() }
        }
    }

    fun start() {
        stop()
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(t: String?, e: Int) {}
            override fun onStopDiscoveryFailed(t: String?, e: Int) {}
            override fun onDiscoveryStarted(t: String?) {}
            override fun onDiscoveryStopped(t: String?) {}
            override fun onServiceFound(s: NsdServiceInfo) {
                main.post {
                    queue.add(s)
                    if (!resolving) next()
                }
            }

            override fun onServiceLost(s: NsdServiceInfo) {
                main.post {
                    found.remove(s.serviceName.removePrefix("TabRemote-"))
                    changed()
                }
            }
        }
        listener = l
        try {
            nsd.discoverServices(Net.TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) {
        }
    }

    fun stop() {
        listener?.let {
            try {
                nsd.stopServiceDiscovery(it)
            } catch (e: Exception) {
            }
        }
        listener = null
        queue.clear()
        resolving = false
    }
}
