package dev.ehssan.tabremote

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.Socket

/** State of the screen-sharing feature on the tablet. */
object Mirror {
    @Volatile var ready = false
    @Volatile var wanted = false
    @Volatile var client: Socket? = null

    fun attach(s: Socket) {
        try {
            client?.close()
        } catch (e: Exception) {
        }
        client = s
    }

    fun stopStream() {
        wanted = false
        val c = client
        client = null
        try {
            c?.close()
        } catch (e: Exception) {
        }
    }
}

/** Captures the tablet screen with MediaProjection and pushes JPEG frames to the phone. */
class MirrorService : Service() {

    private var proj: MediaProjection? = null
    private var vd: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var w = 0
    private var h = 0
    private var dpi = 160
    private var last = 0L

    override fun onBind(i: Intent?): IBinder? = null

    private fun size(): Triple<Int, Int, Int> {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(dm)
        val k = minOf(1f, 1000f / maxOf(dm.widthPixels, dm.heightPixels))
        val cw = ((dm.widthPixels * k).toInt() / 2) * 2
        val ch = ((dm.heightPixels * k).toInt() / 2) * 2
        return Triple(maxOf(cw, 2), maxOf(ch, 2), dm.densityDpi)
    }

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        if (i == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("mirror", "مشاركة الشاشة", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "mirror")
            .setContentTitle("Tab Remote")
            .setContentText("شاشة هذا التابلت متاحة للجوال المقترن")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val code = i.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("data")
        if (data == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val t = HandlerThread("mirror")
            t.start()
            thread = t
            val hd = Handler(t.looper)
            handler = hd
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val p = mpm.getMediaProjection(code, data)
            if (p == null) {
                stopSelf()
                return START_NOT_STICKY
            }
            p.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    Handler(Looper.getMainLooper()).post { stopSelf() }
                }
            }, hd)
            proj = p
            val (cw, ch, d) = size()
            w = cw
            h = ch
            dpi = d
            val r = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2)
            r.setOnImageAvailableListener({ frame(it) }, hd)
            reader = r
            vd = p.createVirtualDisplay("tabremote", cw, ch, d, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, hd)
            Mirror.ready = true
            Handler(Looper.getMainLooper()).post { Host.onChange?.invoke() }
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun frame(r: ImageReader) {
        val img: Image = try {
            r.acquireLatestImage()
        } catch (e: Exception) {
            null
        } ?: return
        try {
            val c = Mirror.client
            val now = SystemClock.uptimeMillis()
            if (!Mirror.wanted || c == null || now - last < 45) return
            last = now
            val (nw, nh, _) = size()
            if (nw != w || nh != h) {
                val nr = ImageReader.newInstance(nw, nh, PixelFormat.RGBA_8888, 2)
                nr.setOnImageAvailableListener({ frame(it) }, handler)
                vd?.resize(nw, nh, dpi)
                vd?.surface = nr.surface
                val old = reader
                reader = nr
                w = nw
                h = nh
                try {
                    old?.close()
                } catch (e: Exception) {
                }
                return
            }
            val pl = img.planes[0]
            val padPx = (pl.rowStride - pl.pixelStride * img.width) / pl.pixelStride
            val full = Bitmap.createBitmap(img.width + padPx, img.height, Bitmap.Config.ARGB_8888)
            full.copyPixelsFromBuffer(pl.buffer)
            val bmp = if (padPx > 0) Bitmap.createBitmap(full, 0, 0, img.width, img.height) else full
            val bo = ByteArrayOutputStream(64 * 1024)
            bmp.compress(Bitmap.CompressFormat.JPEG, 60, bo)
            val b = bo.toByteArray()
            val o = DataOutputStream(c.getOutputStream())
            o.writeInt(b.size)
            o.write(b)
            o.flush()
        } catch (e: Exception) {
            Mirror.stopStream()
        } finally {
            img.close()
        }
    }

    override fun onDestroy() {
        Mirror.ready = false
        Mirror.stopStream()
        try {
            vd?.release()
        } catch (e: Exception) {
        }
        try {
            reader?.close()
        } catch (e: Exception) {
        }
        try {
            proj?.stop()
        } catch (e: Exception) {
        }
        thread?.quitSafely()
        Handler(Looper.getMainLooper()).post { Host.onChange?.invoke() }
        super.onDestroy()
    }
}
