package com.rama.riya

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The last 60 things you said and Nova answered, kept on this phone only. */
object ChatLog {
    data class Msg(val user: Boolean, var text: String, var time: Long)

    private val list = ArrayList<Msg>()
    private var loaded = false

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val s = ctx.getSharedPreferences("riya", Context.MODE_PRIVATE).getString("chat_log", "") ?: ""
            if (s.isNotBlank()) {
                val a = JSONArray(s)
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    list.add(Msg(o.optBoolean("u"), o.optString("t"), o.optLong("ts")))
                }
            }
        } catch (e: Exception) { }
    }

    /**
     * Streaming answers call reply() for every few words. Writing the whole log each time was slow, so the write is
     * delayed 800 ms after the LAST change and done on a background thread. flushNow() saves immediately.
     */
    private fun save(ctx: Context) {
        val app = ctx.applicationContext
        BgIo.debounce(this, 800L, Runnable { writeNow(app) })
    }

    private fun writeNow(ctx: Context) {
        try {
            val a = JSONArray()
            synchronized(this) { for (m in list) a.put(JSONObject().put("u", m.user).put("t", m.text).put("ts", m.time)) }
            ctx.getSharedPreferences("riya", Context.MODE_PRIVATE).edit().putString("chat_log", a.toString()).apply()
        } catch (e: Exception) { }
    }

    /** Call when the app goes to the background so nothing is lost. */
    fun flushNow(ctx: Context) {
        BgIo.flush(this)
        writeNow(ctx.applicationContext)
    }

    // ---------- lifetime statistics (profile screen) ----------
    private fun dayKey(t: Long): String = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).format(java.util.Date(t))

    private fun bumpStats(ctx: Context, now: Long) {
        try {
            val p = ctx.getSharedPreferences("riya", Context.MODE_PRIVATE)
            val today = dayKey(now)
            val last = p.getString("stat_last_day", "") ?: ""
            var streak = p.getInt("stat_streak", 0)
            if (last != today) {
                val yesterday = dayKey(now - 24L * 3600L * 1000L)
                streak = if (last == yesterday) streak + 1 else 1
            }
            val todayCount = (if (last == today) p.getInt("stat_today", 0) else 0) + 1
            val e = p.edit()
                .putLong("stat_total", p.getLong("stat_total", 0L) + 1L)
                .putString("stat_last_day", today).putInt("stat_today", todayCount)
                .putInt("stat_streak", streak).putInt("stat_best_streak", maxOf(streak, p.getInt("stat_best_streak", 0)))
            if (!p.contains("stat_since")) e.putLong("stat_since", now)
            e.apply()
        } catch (ex: Exception) { }
    }

    @Synchronized
    fun user(ctx: Context, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        load(ctx.applicationContext)
        val now = System.currentTimeMillis()
        list.add(Msg(true, t, now))
        while (list.size > 60) list.removeAt(0)
        bumpStats(ctx.applicationContext, now)
        save(ctx.applicationContext)
    }

    /** Streaming answers grow word by word: a reply that extends the previous one replaces it instead of adding a new bubble. */
    @Synchronized
    fun reply(ctx: Context, text: String) {
        val t = text.trim()
        if (t.length < 2) return
        load(ctx.applicationContext)
        val last = list.lastOrNull()
        val now = System.currentTimeMillis()
        if (last != null && !last.user && now - last.time < 10000L && (t.startsWith(last.text) || last.text.startsWith(t))) {
            if (t.length >= last.text.length) last.text = t
            last.time = now
        } else {
            list.add(Msg(false, t, now))
            while (list.size > 60) list.removeAt(0)
        }
        save(ctx.applicationContext)
    }

    @Synchronized
    fun all(ctx: Context): List<Msg> { load(ctx.applicationContext); return ArrayList(list) }

    @Synchronized
    fun clear(ctx: Context) {
        load(ctx.applicationContext)
        list.clear()
        BgIo.flush(this)
        writeNow(ctx.applicationContext)
    }
}
