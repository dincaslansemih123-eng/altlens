package com.altlens

import android.content.Context
import java.time.LocalDate

/** Günlük çeviri süresi ve ayarlar. Süre her gün gece yarısı (telefonun saatine göre) yenilenir. */
class Quota(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("altlens", Context.MODE_PRIVATE)

    /** Günlük süre (dakika). 0 = sınırsız. */
    var budgetMin: Int
        get() = p.getInt("budgetMin", 60)
        set(v) {
            p.edit().putInt("budgetMin", v.coerceIn(0, 600)).apply()
        }

    /** Altyazı okunan alanın üst sınırı, ekran yüksekliğinin yüzdesi olarak. */
    var bandTopPct: Int
        get() = p.getInt("bandTop", 60)
        set(v) {
            p.edit().putInt("bandTop", v.coerceIn(40, 90)).apply()
        }

    /** İnternetli çeviri (daha iyi kalite). Kapalıysa yalnızca telefondaki model kullanılır. */
    var online: Boolean
        get() = p.getBoolean("online", true)
        set(v) {
            p.edit().putBoolean("online", v).apply()
        }

    private fun rollover() {
        val today = LocalDate.now().toString()
        if (p.getString("day", "") != today) {
            p.edit().putString("day", today).putLong("usedMs", 0L).apply()
        }
    }

    fun usedMs(): Long {
        rollover()
        return p.getLong("usedMs", 0L)
    }

    fun add(ms: Long) {
        val used = usedMs()
        p.edit().putLong("usedMs", used + ms).apply()
    }

    fun unlimited(): Boolean = budgetMin <= 0

    fun remainingMs(): Long {
        if (unlimited()) return Long.MAX_VALUE
        return maxOf(0L, budgetMin * 60_000L - usedMs())
    }

    fun remainingMinutes(): Long = (remainingMs() + 59_999L) / 60_000L

    fun remainingLabel(): String = if (unlimited()) "sınırsız" else "${remainingMinutes()} dk"
}
