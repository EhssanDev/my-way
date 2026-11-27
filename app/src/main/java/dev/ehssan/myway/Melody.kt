package dev.ehssan.myway

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** App settings kept in SharedPreferences. */
object Cfg {
    private fun p(ctx: Context) = ctx.getSharedPreferences("pianolock", Context.MODE_PRIVATE)

    fun locked(ctx: Context): Set<String> = HashSet(p(ctx).getStringSet("apps", emptySet()) ?: emptySet())

    fun setLocked(ctx: Context, s: Set<String>) {
        p(ctx).edit().putStringSet("apps", HashSet(s)).apply()
    }

    fun mute(ctx: Context) = p(ctx).getBoolean("mute", false)
    fun setMute(ctx: Context, v: Boolean) = p(ctx).edit().putBoolean("mute", v).apply()

    /** 0 = as soon as the app is left, N = minutes, -1 = until the screen turns off. */
    fun relock(ctx: Context) = p(ctx).getInt("relock", 1)
    fun setRelock(ctx: Context, v: Int) = p(ctx).edit().putInt("relock", v).apply()
}

/** The secret melody, stored only as a salted hash of its note sequence. */
object Melody {
    const val MIN_NOTES = 7

    private fun p(ctx: Context) = ctx.getSharedPreferences("melody", Context.MODE_PRIVATE)

    private fun hash(notes: List<Int>, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(notes.joinToString(",").toCharArray(), salt, 20000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun isSet(ctx: Context) = p(ctx).contains("hash")

    fun set(ctx: Context, notes: List<Int>) {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        p(ctx).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash(notes, salt), Base64.NO_WRAP))
            .putInt("fails", 0)
            .putLong("until", 0)
            .apply()
    }

    fun lockSeconds(ctx: Context): Int {
        val left = p(ctx).getLong("until", 0) - System.currentTimeMillis()
        return if (left > 0) ((left + 999) / 1000).toInt() else 0
    }

    fun verify(ctx: Context, notes: List<Int>): Boolean {
        if (lockSeconds(ctx) > 0) return false
        val pr = p(ctx)
        val salt = Base64.decode(pr.getString("salt", "") ?: return false, Base64.NO_WRAP)
        val want = Base64.decode(pr.getString("hash", "") ?: return false, Base64.NO_WRAP)
        val ok = java.security.MessageDigest.isEqual(want, hash(notes, salt))
        if (ok) {
            pr.edit().putInt("fails", 0).putLong("until", 0).apply()
        } else {
            val f = pr.getInt("fails", 0) + 1
            val e = pr.edit().putInt("fails", f)
            if (f >= 5) e.putLong("until", System.currentTimeMillis() + minOf(600, 30 * (f - 4)) * 1000L)
            e.apply()
        }
        return ok
    }
}

/** Which locked apps are currently open for use (kept in memory, so a restart relocks everything). */
object Guard {
    private val open = HashMap<String, Long>()

    fun isOpen(pkg: String): Boolean {
        val u = open[pkg] ?: return false
        if (System.currentTimeMillis() > u) {
            open.remove(pkg)
            return false
        }
        return true
    }

    fun unlock(ctx: Context, pkg: String) {
        val r = Cfg.relock(ctx)
        open[pkg] = if (r <= 0) Long.MAX_VALUE else System.currentTimeMillis() + r * 60000L
    }

    fun keepOnly(pkg: String) {
        val it = open.entries.iterator()
        while (it.hasNext()) if (it.next().key != pkg) it.remove()
    }

    fun clear() = open.clear()
}
