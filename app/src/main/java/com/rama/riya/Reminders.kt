package com.rama.riya

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Voice reminders that really fire: "remind me to call mom at 6 pm", "remind me in 10 minutes to drink water",
 * "remind me every day at 8 am to take my medicine". Uses exact alarm-clock alarms (no extra permission) and a
 * notification when it is time. Reminders survive a phone restart.
 */
object Reminders {
    data class Item(val id: Int, val text: String, var at: Long, val daily: Boolean)

    private const val CHANNEL = "riya_reminders"
    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("riya", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ storage
    @Synchronized
    fun all(ctx: Context): List<Item> {
        val out = ArrayList<Item>()
        try {
            val a = JSONArray(prefs(ctx).getString("reminders", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(Item(o.optInt("id"), o.optString("t"), o.optLong("at"), o.optBoolean("d")))
            }
        } catch (e: Exception) { }
        return out
    }

    private fun write(ctx: Context, list: List<Item>) {
        val a = JSONArray()
        for (r in list) a.put(JSONObject().put("id", r.id).put("t", r.text).put("at", r.at).put("d", r.daily))
        prefs(ctx).edit().putString("reminders", a.toString()).apply()
    }

    // ------------------------------------------------------------------ alarms
    private fun firePi(ctx: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(ctx, 9000 + id, Intent(ctx, ReminderReceiver::class.java).setAction("com.rama.riya.REMIND").putExtra("id", id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun schedule(ctx: Context, r: Item) {
        try {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val show = PendingIntent.getActivity(ctx, 8999, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(r.at, show), firePi(ctx, r.id))
        } catch (e: Exception) { }
    }

    private fun unschedule(ctx: Context, id: Int) {
        try { (ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(firePi(ctx, id)) } catch (e: Exception) { }
    }

    @Synchronized
    fun add(ctx: Context, text: String, at: Long, daily: Boolean): Item {
        val p = prefs(ctx)
        val id = p.getInt("rem_id", 0) + 1
        p.edit().putInt("rem_id", id).apply()
        val item = Item(id, text.trim().take(200), at, daily)
        val l = ArrayList(all(ctx)); l.add(item); write(ctx, l)
        schedule(ctx, item)
        return item
    }

    @Synchronized
    fun clear(ctx: Context): Int {
        val l = all(ctx)
        for (r in l) unschedule(ctx, r.id)
        write(ctx, emptyList())
        return l.size
    }

    /** After a restart every alarm is gone: schedule them again (past one-off reminders are dropped, daily ones roll forward). */
    @Synchronized
    fun rescheduleAll(ctx: Context) {
        val now = System.currentTimeMillis()
        val keep = ArrayList<Item>()
        for (r in all(ctx)) {
            if (r.at <= now) { if (!r.daily) continue; while (r.at <= now) r.at += 24L * 3600L * 1000L }
            keep.add(r); schedule(ctx, r)
        }
        write(ctx, keep)
    }

    /** Called when an alarm fires. */
    @Synchronized
    fun fired(ctx: Context, id: Int) {
        val l = ArrayList(all(ctx))
        val r = l.firstOrNull { it.id == id } ?: return
        notify(ctx, r)
        if (r.daily) {
            val now = System.currentTimeMillis()
            while (r.at <= now) r.at += 24L * 3600L * 1000L
            schedule(ctx, r)
        } else l.remove(r)
        write(ctx, l)
    }

    private fun notify(ctx: Context, r: Item) {
        try {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Reminders", NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
            val open = PendingIntent.getActivity(ctx, 8998, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val n = android.app.Notification.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Reminder")
                .setContentText(r.text)
                .setStyle(android.app.Notification.BigTextStyle().bigText(r.text))
                .setCategory(android.app.Notification.CATEGORY_REMINDER)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            nm.notify(7000 + r.id, n)
        } catch (e: Exception) { }
    }

    // ------------------------------------------------------------------ voice
    private val prefixSet = rx("^(?:please )?set (?:a |my )?reminder (?:for|to|that|about)\\s+")
    private val listRe = rx("^(?:what are|what is|list|show|read)(?: me)?(?: all)?(?: my| the)? reminders?$|^do i have (?:any )?reminders?$")
    private val cancelRe = rx("^(?:cancel|clear|delete|remove)(?: all)?(?: my| the)? reminders?$")
    private val remindRe = rx("^(?:please )?remind me\\s+(.+)$")
    private val inRe1 = rx("^(?:to |about |that )?(.+?)\\s+in\\s+(\\d+(?:\\.\\d+)?|an?|half an?)\\s*(second|minute|min|hour|hr|day)s?$")
    private val inRe2 = rx("^in\\s+(\\d+(?:\\.\\d+)?|an?|half an?)\\s*(second|minute|min|hour|hr|day)s?\\s+(?:to |about |that )?(.+)$")
    private val atRe1 = rx("^(?:to |about |that )?(.+?)\\s+(?:at|by)\\s+(\\d{1,2})(?:[: ](\\d{2}))?\\s*(am|pm|a m|p m)?(?: o'?clock)?$")
    private val atRe2 = rx("^(?:at|by)\\s+(\\d{1,2})(?:[: ](\\d{2}))?\\s*(am|pm|a m|p m)?(?: o'?clock)?\\s+(?:to |about |that )?(.+)$")

    private fun fmtTime(t: Long, daily: Boolean): String {
        val cal = Calendar.getInstance(); val today = cal.get(Calendar.DAY_OF_YEAR); val y = cal.get(Calendar.YEAR)
        val tc = Calendar.getInstance().apply { timeInMillis = t }
        val time = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(t))
        if (daily) return "every day at $time"
        return if (tc.get(Calendar.YEAR) == y && tc.get(Calendar.DAY_OF_YEAR) == today) "at $time" else "tomorrow at $time"
    }

    private fun delayMs(n: String, unit: String): Long {
        val v = when { n == "a" || n == "an" -> 1.0; n.startsWith("half") -> 0.5; else -> n.toDoubleOrNull() ?: 0.0 }
        val per = when (unit) { "second" -> 1000L; "minute", "min" -> 60000L; "hour", "hr" -> 3600000L; else -> 86400000L }
        return (v * per).toLong()
    }

    private fun clock(hIn: Int, mIn: Int, ampmRaw: String, tomorrow: Boolean): Long? {
        if (hIn > 23 || mIn > 59) return null
        val ampm = ampmRaw.replace(" ", "")
        val now = System.currentTimeMillis()
        val cands = ArrayList<Int>()
        if (ampm == "pm") cands.add(if (hIn < 12) hIn + 12 else hIn)
        else if (ampm == "am") cands.add(if (hIn == 12) 0 else hIn)
        else { cands.add(hIn); if (hIn in 1..11) cands.add(hIn + 12) }     // no am / pm said: take the next one that is still ahead
        val times = cands.map { h ->
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, mIn); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (tomorrow) add(Calendar.DAY_OF_YEAR, 1)
            }.timeInMillis
        }
        val future = times.filter { it > now + 5000L }
        return if (future.isNotEmpty()) future.min() else times.max() + 24L * 3600L * 1000L
    }

    /** Returns the sentence to speak, or null when this is not a reminder phrase. */
    fun handle(ctx: Context, c0: String): String? {
        var c = c0
        if (listRe.containsMatchIn(c)) {
            val l = all(ctx).sortedBy { it.at }
            if (l.isEmpty()) return "You have no reminders."
            return "You have " + l.size + (if (l.size == 1) " reminder. " else " reminders. ") +
                l.take(3).joinToString(". ") { it.text + " " + fmtTime(it.at, it.daily) }
        }
        if (cancelRe.containsMatchIn(c)) {
            val n = clear(ctx)
            return if (n == 0) "You have no reminders." else "Cancelled $n " + (if (n == 1) "reminder." else "reminders.")
        }
        c = prefixSet.replace(c, "remind me to ")
        val m = remindRe.find(c) ?: return null
        var rest = m.groupValues[1].trim()
        val daily = rx("\\b(every ?day|daily)\\b").containsMatchIn(rest)
        val tomorrow = rx("\\btomorrow\\b").containsMatchIn(rest)
        rest = rest.replace(rx("\\b(every ?day|daily|tomorrow)\\b"), " ").replace(rx("\\s+"), " ").trim()
        // let "tomorrow morning" style leftovers go; only a clock time or a delay is understood
        var text: String? = null
        var at: Long? = null
        inRe1.find(rest)?.let { text = it.groupValues[1]; at = System.currentTimeMillis() + delayMs(it.groupValues[2], it.groupValues[3]) }
        if (at == null) inRe2.find(rest)?.let { text = it.groupValues[3]; at = System.currentTimeMillis() + delayMs(it.groupValues[1], it.groupValues[2]) }
        if (at == null) atRe1.find(rest)?.let { text = it.groupValues[1]; at = clock(it.groupValues[2].toInt(), it.groupValues[3].ifEmpty { "0" }.toInt(), it.groupValues[4], tomorrow) }
        if (at == null) atRe2.find(rest)?.let { text = it.groupValues[4]; at = clock(it.groupValues[1].toInt(), it.groupValues[2].ifEmpty { "0" }.toInt(), it.groupValues[3], tomorrow) }
        val t = text?.trim().orEmpty()
        val whenMs = at
        if (whenMs == null || t.isEmpty()) return "Tell me what and when, like: remind me to call mom at 6 pm, or in 10 minutes."
        val fixed = t.replace(rx("\\bmy\\b"), "your").replace(rx("\\bme\\b"), "you")      // "call my mom" -> "call your mom"
        val item = add(ctx, fixed.replaceFirstChar { it.uppercase() }, whenMs, daily)
        return "Okay, I will remind you to $fixed " + (if (rx("^in |\\bin \\d").containsMatchIn(rest) && !daily) "in " + inWords(whenMs - System.currentTimeMillis()) else fmtTime(item.at, daily)) + "."
    }

    private fun inWords(ms: Long): String {
        val min = Math.round(ms / 60000.0)
        return if (min < 1) "a few seconds" else if (min < 60) "$min " + (if (min == 1L) "minute" else "minutes")
        else if (min < 1440) (min / 60).toString() + (if (min / 60 == 1L) " hour" else " hours") else (min / 1440).toString() + (if (min / 1440 == 1L) " day" else " days")
    }
}

/** Fires reminders, and puts them back after the phone restarts. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        try {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminders.rescheduleAll(context)
            else {
                val id = intent.getIntExtra("id", -1)
                if (id >= 0) Reminders.fired(context, id)
            }
        } catch (e: Exception) { }
    }
}
