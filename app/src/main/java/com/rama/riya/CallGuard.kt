package com.rama.riya

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Calls Nova handled or missed. Kept on this phone only (last 60). */
object MissedCalls {
    class Item(val name: String?, val number: String?, val type: String, val reason: String, val time: Long, var seen: Boolean)

    // "plain" = rang out, "busy" = a saved contact got the "busy, will call back" message, "missed" = a real person was held but you did not take it
    private val reminded = setOf("plain", "missed", "busy")
    private val list = ArrayList<Item>()
    private var loaded = false

    private fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        try {
            val s = ctx.getSharedPreferences("riya", Context.MODE_PRIVATE).getString("missed_log", "") ?: ""
            if (s.isNotBlank()) {
                val a = JSONArray(s)
                for (i in 0 until a.length()) {
                    val o = a.getJSONObject(i)
                    list.add(Item(o.optString("n").ifEmpty { null }, o.optString("p").ifEmpty { null }, o.optString("t"), o.optString("r"), o.optLong("ts"), o.optBoolean("s")))
                }
            }
        } catch (e: Exception) { }
    }

    private fun save(ctx: Context) {
        try {
            val a = JSONArray()
            for (m in list) a.put(JSONObject().put("n", m.name ?: "").put("p", m.number ?: "").put("t", m.type).put("r", m.reason).put("ts", m.time).put("s", m.seen))
            ctx.getSharedPreferences("riya", Context.MODE_PRIVATE).edit().putString("missed_log", a.toString()).apply()
        } catch (e: Exception) { }
    }

    @Synchronized
    fun add(ctx: Context, name: String?, number: String?, type: String, reason: String) {
        load(ctx.applicationContext)
        list.add(Item(name, number, type, reason, System.currentTimeMillis(), type !in reminded))
        while (list.size > 60) list.removeAt(0)
        save(ctx.applicationContext)
    }

    @Synchronized
    fun pending(ctx: Context): List<Item> { load(ctx.applicationContext); return list.filter { it.type in reminded && !it.seen } }

    @Synchronized
    fun all(ctx: Context): List<Item> { load(ctx.applicationContext); return ArrayList(list) }

    @Synchronized
    fun markSeen(ctx: Context) {
        load(ctx.applicationContext)
        for (m in list) m.seen = true
        save(ctx.applicationContext)
    }
}

/** Decides whether a caller is a real person or a sales / scam / robot call. */
object CallJudge {
    enum class Kind { HUMAN, SPAM, BOT }

    private val botPhrases = listOf("press 1", "press one", "press 2", "press two", "press 9", "press nine", "this is an automated", "automated call",
        "recorded message", "do not disconnect", "after the tone", "after the beep", "for english press", "stay on the line", "this is a recorded")
    private val strong = listOf("loan", "credit card", "insurance", "policy", "kyc", "lottery", "prize", "you have won", "congratulations", "jio", "airtel",
        "vodafone", "bsnl", "recharge", "emi", "pre approved", "pre-approved", "investment", "demat", "trading", "customer care", "offer", "scheme",
        "survey", "cashback", "tata sky", "dish tv", "telemarketing", "work from home", "part time job", "arrest", "cbi", "customs", "parcel", "courier",
        "otp", "aadhaar", "aadhar", "blocked", "credit limit", "personal loan", "business loan", "gold loan", "sim card", "5g")
    private val weak = listOf("executive", "service", "product", "sales", "marketing", "promotion", "bank", "account", "verification", "update", "plan",
        "discount", "company", "limited", "pvt", "representative", "calling from", "on behalf")

    fun local(text: String): Kind {
        val t = " " + text.lowercase() + " "
        if (botPhrases.any { it in t }) return Kind.BOT
        val s = strong.count { Regex("\\b" + Regex.escape(it) + "\\b").containsMatchIn(t) }
        val w = weak.count { it in t }
        return if (s >= 1 || w >= 2) Kind.SPAM else Kind.HUMAN
    }

    /** Online check with Gemini. Returns the kind and a short reason, or null when Gemini could not be reached. */
    fun online(key: String, owner: String, said: String): Pair<Kind, String>? {
        val system = "You screen phone calls for $owner. An unknown caller was asked who they are and why they are calling. " +
            "Their reply is given as text (it may contain speech recognition mistakes). Decide: " +
            "HUMAN = a real person with a personal or genuine reason (friend, family, colleague, doctor, school, a delivery person for something expected, someone who wants to speak to $owner). " +
            "SPAM = sales, marketing, telemarketing, loan, credit card, insurance, investment, a telecom or company offer (Jio, Airtel, Vi, BSNL and similar), a bank promotion, a survey, a lottery, or a scam such as fake police, courier, KYC or OTP. " +
            "BOT = an automated or recorded message or a menu (press 1). " +
            "Reply with exactly one line: LABEL | a reason of at most 8 words. LABEL is HUMAN, SPAM or BOT."
        val out = (try { GeminiBrain.classify(key, system, said) } catch (e: Throwable) { null }) ?: return null
        val up = out.trim().uppercase()
        val reason = out.substringAfter("|", "").trim()
        return when {
            up.startsWith("SPAM") -> Pair(Kind.SPAM, reason)
            up.startsWith("BOT") -> Pair(Kind.BOT, reason)
            up.startsWith("HUMAN") -> Pair(Kind.HUMAN, reason)
            else -> null
        }
    }
}
