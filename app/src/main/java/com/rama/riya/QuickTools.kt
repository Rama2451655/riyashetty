package com.rama.riya

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Voice notes, kept on this phone only (newest last). Used by the "take a note" commands and the Notes screen. */
object Notes {
    data class Note(val text: String, val time: Long)

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences("riya", Context.MODE_PRIVATE)

    @Synchronized
    fun all(ctx: Context): List<Note> {
        val out = ArrayList<Note>()
        try {
            val a = JSONArray(prefs(ctx).getString("notes", "[]") ?: "[]")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(Note(o.optString("t"), o.optLong("ts"))) }
        } catch (e: Exception) { }
        return out
    }

    private fun write(ctx: Context, list: List<Note>) {
        val a = JSONArray()
        for (n in list) a.put(JSONObject().put("t", n.text).put("ts", n.time))
        prefs(ctx).edit().putString("notes", a.toString()).apply()
    }

    @Synchronized
    fun add(ctx: Context, text: String) {
        val t = text.trim().take(500)
        if (t.isEmpty()) return
        val l = ArrayList(all(ctx))
        l.add(Note(t, System.currentTimeMillis()))
        while (l.size > 200) l.removeAt(0)
        write(ctx, l)
    }

    @Synchronized
    fun removeAt(ctx: Context, index: Int) {
        val l = ArrayList(all(ctx))
        if (index in l.indices) { l.removeAt(index); write(ctx, l) }
    }

    @Synchronized
    fun clear(ctx: Context) { write(ctx, emptyList()) }
}

/**
 * Small offline helpers answered instantly by voice, with no internet and no AI key:
 * notes, calculator, coin / dice / random number, battery status and a daily briefing.
 * handle() returns the sentence to speak, or null when the phrase is not one of these (the normal command flow continues).
 */
object QuickTools {
    private val noteAdd1 = rx("^(?:please )?(?:take|make|add|save|write)(?: me)?(?: a| another)? note(?: that| to| saying| of)?[ :,]+(.+)$")
    private val noteAdd2 = rx("^(?:please )?(?:note down|note this|write down|remember that|note that)[ :,]*(.+)$")
    private val noteEmpty = rx("^(?:please )?(?:take|make|add|save|write)(?: me)?(?: a| another)? note$")
    private val noteRead = rx("^(?:please )?(?:read|tell me|what are|what is|show me|play)(?: me)?(?: all)?(?: my| the)?( last| latest| recent)? notes?(?: please)?$")
    private val noteClear = rx("^(?:please )?(?:clear|delete|remove|erase)(?: all)?(?: my| the)? (last |latest )?notes?$")
    private val noteCount = rx("^how many notes(?: do i have)?$")
    private val calcPrefix = rx("^(?:please )?(?:calculate|compute|what is|what's|whats|how much is|solve|work out)\\s+(.+)$")
    private val percentOf = rx("^(\\d+(?:\\.\\d+)?)\\s*(?:percent|%)\\s*of\\s*(\\d+(?:\\.\\d+)?)$")
    private val sqrtOf = rx("^(?:the )?square root of (\\d+(?:\\.\\d+)?)$")
    private val squared = rx("^(\\d+(?:\\.\\d+)?) squared$")
    private val coin = rx("\\b(?:flip|toss) (?:a |the )?coin\\b")
    private val dice = rx("^(?:roll|throw)(?: a| the)? (?:dice|die)$")
    private val randomNum = rx("(?:pick|choose|give me|say)(?: a| me a)?(?: random)? number between (\\d+) and (\\d+)")
    private val battery = rx("^(?:how much |what'?s |what is |whats |check )?(?:the |my |phone )*battery(?: level| percentage| percent| status| left)?(?: left)?$")
    private val findPhone = rx("^(?:please )?(?:find|locate|ring) my (?:phone|mobile)$|^where (?:are you|is my phone)$")
    private val reminderList = rx("reminders?$")
    private val briefing = rx("^(?:good (?:morning|afternoon|evening)|daily briefing|brief me|my briefing|morning briefing)$")

    private val themeCmd = rx("^(?:please )?(?:change|switch|set|use|make|next)(?: the| my| app)* theme(?: to)?\\s*(.*)$|^(?:please )?(?:use|set|switch to) (?:the )?(\\w+) theme$")

    /** "change theme" cycles to the next look; "set theme to violet / sunset / forest / black / ocean" picks one. */
    private fun themeReply(ctx: Context, c: String): String? {
        val m = themeCmd.find(c) ?: return null
        val want = (m.groupValues[1].ifBlank { m.groupValues[2] }).trim()
        val all = Themes.all
        Themes.load(ctx)
        val idx = when {
            want.isEmpty() || want == "next" -> (Themes.index + 1) % all.size
            Regex("ocean|blue|night").containsMatchIn(want) -> 0
            Regex("violet|purple|dream|pink").containsMatchIn(want) -> 1
            Regex("sunset|orange|ember|red").containsMatchIn(want) -> 2
            Regex("forest|green|emerald").containsMatchIn(want) -> 3
            Regex("black|amoled|dark|pure").containsMatchIn(want) -> 4
            else -> return "I know these themes: " + all.joinToString(", ") { it.label } + "."
        }
        Themes.save(ctx, idx)
        return "Theme changed to " + all[idx].label + ". It shows the next time you open the app."
    }

    private val convertRe = rx("^(?:please )?(?:convert|how many)\\s+(\\d+(?:\\.\\d+)?)\\s+([a-z ]+?)\\s+(?:to|into|in)\\s+([a-z ]+)$")

    /** Offline unit conversion: "convert 10 kilometers to miles", "convert 70 fahrenheit to celsius". */
    private fun convertReply(c: String): String? {
        val m = convertRe.find(c) ?: return null
        val v = m.groupValues[1].toDoubleOrNull() ?: return null
        fun norm(u: String): String = u.trim().removePrefix("degrees ").removePrefix("degree ").removeSuffix("s").trim().let {
            when (it) {
                "km", "kilometer", "kilometre" -> "km"; "mile", "mi" -> "mile"
                "kg", "kilo", "kilogram", "kilogramme" -> "kg"; "lb", "pound", "lbs" -> "lb"
                "cm", "centimeter", "centimetre" -> "cm"; "inch", "in" -> "inch"
                "m", "meter", "metre" -> "m"; "foot", "feet", "ft" -> "ft"
                "liter", "litre", "l" -> "l"; "gallon", "gal" -> "gal"
                "celsiu", "celsius", "c", "centigrade" -> "c"; "fahrenheit", "f" -> "f"
                else -> it
            }
        }
        val a = norm(m.groupValues[2]); val b = norm(m.groupValues[3])
        val r: Double = when ("$a>$b") {
            "km>mile" -> v * 0.621371; "mile>km" -> v / 0.621371
            "kg>lb" -> v * 2.20462; "lb>kg" -> v / 2.20462
            "cm>inch" -> v / 2.54; "inch>cm" -> v * 2.54
            "m>ft" -> v * 3.28084; "ft>m" -> v / 3.28084
            "l>gal" -> v * 0.264172; "gal>l" -> v / 0.264172
            "c>f" -> v * 9.0 / 5.0 + 32.0; "f>c" -> (v - 32.0) * 5.0 / 9.0
            else -> return null
        }
        fun fmt(x: Double): String = if (Math.abs(x - Math.round(x)) < 0.005) Math.round(x).toString() else String.format(Locale.US, "%.2f", x)
        return fmt(v) + " " + m.groupValues[2].trim() + " is about " + fmt(r) + " " + m.groupValues[3].trim() + "."
    }

    fun handle(ctx: Context, raw: String, owner: String): String? {
        val c = raw.lowercase(Locale.US).trim().trimEnd('.', '?', '!', ',').trim()
        if (c.isEmpty() || c.length > 160) return null

        // ---- notes
        noteAdd1.find(c)?.let { Notes.add(ctx, it.groupValues[1]); return "Noted: " + it.groupValues[1].take(80) }
        noteAdd2.find(c)?.let { Notes.add(ctx, it.groupValues[1]); return "Noted: " + it.groupValues[1].take(80) }
        if (noteEmpty.containsMatchIn(c)) return "Say it in one go, like: take a note, buy milk."
        noteClear.find(c)?.let {
            val list = Notes.all(ctx)
            if (list.isEmpty()) return "You have no notes."
            return if (it.groupValues[1].isNotBlank()) { Notes.removeAt(ctx, list.size - 1); "Deleted your last note." }
            else { Notes.clear(ctx); "All notes deleted." }
        }
        noteRead.find(c)?.let {
            val list = Notes.all(ctx)
            if (list.isEmpty()) return "You have no notes yet. Say: take a note, then what to remember."
            if (it.groupValues[1].isNotBlank()) return "Your last note: " + list.last().text
            val last = list.takeLast(3).reversed()
            return "You have " + list.size + (if (list.size == 1) " note. " else " notes. ") + last.joinToString(". ") { n -> n.text }
        }
        if (noteCount.containsMatchIn(c)) { val n = Notes.all(ctx).size; return if (n == 0) "You have no notes." else "You have $n " + (if (n == 1) "note." else "notes.") }

        // ---- fun
        if (coin.containsMatchIn(c)) return if (Math.random() < 0.5) "Heads." else "Tails."
        if (dice.containsMatchIn(c)) return "You rolled a " + (1 + (Math.random() * 6).toInt()) + "."
        val rn = randomNum.find(numberWordsToDigits(c))
        if (rn != null) {
            val a = rn.groupValues[1].toLongOrNull(); val b = rn.groupValues[2].toLongOrNull()
            if (a != null && b != null) {
                val lo = minOf(a, b); val hi = maxOf(a, b)
                return "Your number is " + (lo + (Math.random() * (hi - lo + 1)).toLong()) + "."
            }
        }

        // ---- unit conversion
        if (c.contains("convert") || c.startsWith("how many")) convertReply(numberWordsToDigits(c))?.let { return it }

        // ---- theme
        if (c.contains("theme")) themeReply(ctx, c)?.let { return it }

        // ---- battery + briefing
        if (battery.containsMatchIn(c)) return batteryLine(ctx)
        if (briefing.containsMatchIn(c)) return briefingLine(ctx, owner)

        // ---- find my phone
        if (findPhone.containsMatchIn(c)) { ring(ctx); return "I am here!" }

        // ---- reminders (numbers as digits so "six thirty pm" works)
        if (c.contains("remind")) {
            val r = Reminders.handle(ctx, numberWordsToDigits(c))
            if (r != null) return r
        }
        if (reminderList.containsMatchIn(c)) { val r = Reminders.handle(ctx, c); if (r != null) return r }

        // ---- calculator
        val cp = calcPrefix.find(c)
        if (cp != null) return calc(cp.groupValues[1])
        return null
    }

    /** Plays a loud alert for about 10 seconds so you can find the phone (alarm volume is raised for that time, then put back). */
    private fun ring(ctx: Context) {
        Thread(Runnable {
            var am: android.media.AudioManager? = null
            var old = -1
            try {
                am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                old = am.getStreamVolume(android.media.AudioManager.STREAM_ALARM)
                am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM), 0)
                val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 100)
                for (i in 0 until 14) { tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 500); Thread.sleep(700) }
                tg.release()
            } catch (e: Exception) { }
            try { if (am != null && old >= 0) am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, old, 0) } catch (e: Exception) { }
        }).start()
    }

    // ------------------------------------------------------------------ battery / briefing
    private fun batteryLine(ctx: Context): String {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return "I could not read the battery."
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (level < 0 || scale <= 0) return "I could not read the battery."
        val pct = level * 100 / scale
        val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        return "Battery is $pct percent" + (if (charging) ", charging." else if (pct <= 15) ", low. Please charge soon." else ", not charging.")
    }

    private fun briefingLine(ctx: Context, owner: String): String {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greet = if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else "Good evening"
        val who = if (owner.isBlank()) "" else " $owner"
        val now = Date()
        val notes = Notes.all(ctx).size
        return greet + who + ". It is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(now) + ", " +
            SimpleDateFormat("EEEE d MMMM", Locale.getDefault()).format(now) + ". " + batteryLine(ctx) +
            (if (notes > 0) " You have $notes " + (if (notes == 1) "note." else "notes.") else "") + " Have a great day."
    }

    // ------------------------------------------------------------------ calculator
    private fun fmt(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "that is not a number"
        if (Math.abs(v - Math.rint(v)) < 1e-9 && Math.abs(v) < 1e15) return Math.rint(v).toLong().toString()
        return String.format(Locale.US, "%.4f", v).trimEnd('0').trimEnd('.')
    }

    /** "twenty five" -> "25", "two lakh" -> "200000" (units to 19, tens, hundred, thousand, lakh, million). */
    fun numberWordsToDigits(s: String): String {
        val units = mapOf("zero" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
            "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16,
            "seventeen" to 17, "eighteen" to 18, "nineteen" to 19)
        val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)
        val out = StringBuilder()
        var total = 0L
        var cur = 0L
        var active = false
        var lastUnit = false
        fun flush() {
            if (active) { out.append(total + cur).append(' '); total = 0L; cur = 0L; active = false }
        }
        for (t in s.split(" ")) {
            val u = units[t]; val tn = tens[t]
            if ((u != null || tn != null) && lastUnit) { flush() }     // "six thirty" is two numbers: 6 and 30
            lastUnit = u != null
            if (u != null) { cur += u; active = true }
            else if (tn != null) { cur += tn; active = true }
            else if (t == "hundred" && active) { cur = (if (cur == 0L) 1L else cur) * 100L }
            else if (t == "thousand" && active) { total += (if (cur == 0L) 1L else cur) * 1000L; cur = 0L }
            else if (t == "lakh" && active) { total += (if (cur == 0L) 1L else cur) * 100000L; cur = 0L }
            else if (t == "million" && active) { total += (if (cur == 0L) 1L else cur) * 1000000L; cur = 0L }
            else { flush(); out.append(t).append(' ') }
        }
        flush()
        return out.toString().trim()
    }

    private fun calc(exprRaw: String): String? {
        var s = numberWordsToDigits(exprRaw.trim())
        percentOf.find(s)?.let { return fmt(it.groupValues[1].toDouble() * it.groupValues[2].toDouble() / 100.0) }
        sqrtOf.find(s)?.let { return fmt(Math.sqrt(it.groupValues[1].toDouble())) }
        squared.find(s)?.let { val x = it.groupValues[1].toDouble(); return fmt(x * x) }
        s = " $s "
        s = s.replace(" multiplied by ", " * ").replace(" times ", " * ").replace(" into ", " * ").replace(" x ", " * ")
            .replace(" divided by ", " / ").replace(" over ", " / ").replace(" plus ", " + ").replace(" minus ", " - ")
            .replace(" to the power of ", " ^ ").replace(" power ", " ^ ")
        s = s.replace(" ", "")
        if (s.isEmpty() || !rx("^[0-9+\\-*/().^]+$").matches(s)) return null
        if (!rx("[0-9][+\\-*/^][0-9(]|\\)[+\\-*/^]").containsMatchIn(s)) return null   // needs a real operation, otherwise it is another question
        if (s.contains("/0") && !s.contains("/0.")) return "I cannot divide by zero."
        return try { fmt(Parser(s).parse()) } catch (e: Exception) { null }
    }

    private class Parser(val s: String) {
        var i = 0
        fun parse(): Double { val v = expr(); if (i != s.length) throw IllegalStateException(); return v }
        private fun expr(): Double {
            var v = term()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) { val op = s[i++]; val r = term(); v = if (op == '+') v + r else v - r }
            return v
        }
        private fun term(): Double {
            var v = power()
            while (i < s.length && (s[i] == '*' || s[i] == '/')) { val op = s[i++]; val r = power(); v = if (op == '*') v * r else v / r }
            return v
        }
        private fun power(): Double {
            val b = unary()
            if (i < s.length && s[i] == '^') { i++; return Math.pow(b, power()) }
            return b
        }
        private fun unary(): Double {
            if (i < s.length && s[i] == '-') { i++; return -unary() }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            if (i < s.length && s[i] == '(') { i++; val v = expr(); if (i >= s.length || s[i] != ')') throw IllegalStateException(); i++; return v }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalStateException()
            return s.substring(st, i).toDouble()
        }
    }
}
