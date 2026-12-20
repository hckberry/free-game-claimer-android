package com.fgc.steamclaimer

import android.content.Context
import android.content.SharedPreferences

/** Main-process settings. (Never touches WebView.) */
object Prefs {
    private fun p(c: Context): SharedPreferences = c.getSharedPreferences("fgc", Context.MODE_PRIVATE)
    fun enabled(c: Context) = p(c).getBoolean("enabled", true)
    fun setEnabled(c: Context, v: Boolean) = p(c).edit().putBoolean("enabled", v).apply()
    fun auto(c: Context) = p(c).getBoolean("auto", true)
    fun setAuto(c: Context, v: Boolean) = p(c).edit().putBoolean("auto", v).apply()
    fun steam(c: Context) = p(c).getBoolean("steam", true)
    fun setSteam(c: Context, v: Boolean) = p(c).edit().putBoolean("steam", v).apply()
    fun epic(c: Context) = p(c).getBoolean("epic", true)
    fun setEpic(c: Context, v: Boolean) = p(c).edit().putBoolean("epic", v).apply()
    fun hours(c: Context) = p(c).getInt("hours", 6)
    fun setHours(c: Context, v: Int) = p(c).edit().putInt("hours", v).apply()
    fun nextRun(c: Context) = p(c).getLong("next", 0L)
    fun setNextRun(c: Context, v: Long) = p(c).edit().putLong("next", v).apply()
    /** 0 = unknown, 1 = connected, 2 = login needed */
    fun state(c: Context, platform: String) = p(c).getInt("state_$platform", 0)
    fun setState(c: Context, platform: String, v: Int) = p(c).edit().putInt("state_$platform", v).apply()
    fun batteryAsked(c: Context) = p(c).getBoolean("battAsked", false)
    fun setBatteryAsked(c: Context) = p(c).edit().putBoolean("battAsked", true).apply()

    class Claim(val time: Long, val platform: String, val title: String)

    fun claims(c: Context): List<Claim> =
        (p(c).getString("claims", "") ?: "").split("\n").mapNotNull {
            val f = it.split("\t")
            if (f.size == 3) f[0].toLongOrNull()?.let { t -> Claim(t, f[1], f[2]) } else null
        }

    fun addClaims(c: Context, items: List<Claim>) {
        val all = (items + claims(c)).take(40)
        p(c).edit().putString("claims", all.joinToString("\n") { "${it.time}\t${it.platform}\t${it.title.replace('\t', ' ').replace('\n', ' ')}" }).apply()
    }
}

/** What the screen and the notification show. Lives in the main process. */
object Status {
    const val OFF = 0
    const val IDLE = 1
    const val RUN = 2
    const val ATTN = 3
    @Volatile var state = OFF
    @Volatile var headline = "Starting"
    @Volatile var detail = ""
    @Volatile var listener: (() -> Unit)? = null
}
