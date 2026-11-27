package dev.ehssan.myway

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** Piano-like tones built in code, so no sound files are needed. */
object Synth {
    private const val RATE = 22050
    private val cache = HashMap<Int, ShortArray>()
    private val live = ArrayList<AudioTrack>()
    private val main = Handler(Looper.getMainLooper())

    private fun make(midi: Int): ShortArray {
        val n = (RATE * 1.3).toInt()
        val f = 440.0 * 2.0.pow((midi - 69) / 12.0)
        val amps = doubleArrayOf(1.0, 0.55, 0.32, 0.2, 0.12, 0.07)
        val decay = (2.4 + (midi - 60) * 0.03).coerceIn(1.2, 4.5)
        val out = ShortArray(n)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            var s = 0.0
            for (k in amps.indices) {
                val hf = f * (k + 1)
                if (hf >= RATE / 2.0) break
                s += amps[k] * sin(2 * PI * hf * t) * exp(-t * decay * (1 + 0.45 * k))
            }
            val attack = min(1.0, t / 0.004)
            out[i] = (s * attack * 0.32 * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun drop(t: AudioTrack) {
        try {
            t.stop()
        } catch (e: Exception) {
        }
        t.release()
    }

    fun play(ctx: Context, midi: Int) {
        if (Cfg.mute(ctx)) {
            try {
                @Suppress("DEPRECATION")
                val v = ctx.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                v.vibrate(VibrationEffect.createOneShot(14, 90))
            } catch (e: Exception) {
            }
            return
        }
        try {
            val data = cache.getOrPut(midi) { make(midi) }
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(data.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            t.write(data, 0, data.size)
            t.play()
            live.add(t)
            while (live.size > 12) drop(live.removeAt(0))
            main.postDelayed({
                if (live.remove(t)) drop(t)
            }, 1500)
        } catch (e: Exception) {
        }
    }
}
