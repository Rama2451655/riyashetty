package com.rama.riya

/**
 * Speech engines mishear and mis-spell: "cal vinod", "opan instagram", "plae music", "sent 500 to vinod",
 * "turn on bluetoot". This fixes the COMMAND words (the verb and the system words) by sound / spelling, and tells
 * when a sentence is only half said ("send 500 to ...") so Riya waits for the rest instead of cutting it.
 * Names of people and apps are not touched here: contacts and apps are matched by sound elsewhere.
 * Pure Kotlin (no Android classes) so it can be tested on a computer.
 */
object SpeechFixer {

    /** Words that start a command. A first word close to one of these is replaced by it. */
    private val verbs = setOf(
        "open", "launch", "start", "run", "call", "phone", "dial", "play", "pause", "resume", "stop", "next", "previous",
        "mute", "unmute", "send", "pay", "transfer", "turn", "switch", "set", "increase", "decrease", "raise", "lower",
        "search", "close", "type", "read", "take", "record", "remind", "cancel", "answer", "reject", "unlock", "lock",
        "go", "show", "text", "message", "whatsapp", "volume", "brightness", "wifi", "bluetooth", "flashlight", "torch",
        "hotspot", "screenshot", "alarm", "timer", "skip", "swipe", "scroll", "tell", "find", "navigate", "directions",
        "share", "click", "tap", "press", "exit", "quit", "enable", "disable", "reply", "forward", "delete", "check",
        "dictate", "typing", "dictation", "decline", "accept", "hang", "disconnect", "increase", "reduce"
    )

    /** Ordinary sentence starters: never "fixed" (they are questions / talk for Gemini). */
    private val starters = setOf(
        "what", "whats", "who", "whom", "whose", "why", "how", "when", "where", "which", "is", "are", "am", "was", "can", "could",
        "do", "does", "did", "will", "would", "should", "shall", "the", "this", "that", "there", "here", "i", "my", "me", "we",
        "you", "he", "she", "it", "they", "hi", "hello", "hey", "good", "thanks", "thank", "yes", "no", "okay", "ok", "please",
        "also", "and", "then", "give", "get", "make", "let", "let's", "explain", "describe", "write", "list", "name", "define",
        "translate", "calculate", "count", "sing", "say", "speak", "talk", "wake", "sleep", "listen", "help", "stay", "wait",
        "time", "date", "news", "weather", "battery", "joke", "jokes", "song", "songs", "music", "cricket", "score", "movie", "movies",
        "recipe", "lunch", "dinner", "breakfast", "today", "tomorrow", "yesterday", "morning", "night", "evening", "bye", "sorry", "photos", "gallery", "camera",
        "clock", "calculator", "settings", "contacts", "chrome", "maps", "email", "gmail", "files", "store",
        "back", "home", "exit", "repeat", "again", "more", "less", "louder", "quieter", "faster", "slower", "up", "down", "on", "off"
    )

    /** Words that follow a system verb ("turn on bluetooth", "increase the volume"). */
    private val systemWords = setOf(
        "wifi", "bluetooth", "flashlight", "torch", "hotspot", "volume", "brightness", "airplane", "flight", "mode", "silent",
        "vibrate", "location", "data", "screen", "rotation", "battery", "saver", "music", "sound", "ringtone", "alarm", "timer"
    )
    private val systemVerbs = setOf("turn", "switch", "enable", "disable", "increase", "decrease", "raise", "lower", "reduce", "set", "toggle")

    private val numberWords = setOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
        "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty", "thirty", "forty", "fifty", "sixty",
        "seventy", "eighty", "ninety", "hundred", "thousand", "lakh", "lakhs", "k", "and", "half"
    )
    private val moneyFiller = setOf("please", "rupees", "rupee", "rs", "inr", "only", "\u20b9")

    // ---------- spelling distance ----------

    /** Edit distance where swapping two neighbouring letters counts once. */
    fun dist(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var p2 = IntArray(b.length + 1)
        var p1 = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = minOf(p1[j] + 1, cur[j - 1] + 1, p1[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, p2[j - 2] + 1)
                cur[j] = v
            }
            val t = p2; p2 = p1; p1 = cur; cur = t
        }
        return p1[b.length]
    }

    /** First letter + consonants, y = i, repeats collapsed: "opan" and "open" differ only by a vowel. */
    private fun skeleton(s: String): String {
        val sb = StringBuilder()
        for ((i, c0) in s.withIndex()) {
            val c = if (c0 == 'y') 'i' else c0
            if (i > 0 && c in "aeiouh") continue
            if (sb.isNotEmpty() && sb.last() == c) continue
            sb.append(c)
        }
        return sb.toString()
    }

    private val skelCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    private fun skel(w: String): String = skelCache.getOrPut(w) { skeleton(w) }

    /** The one vocabulary word [t] was most likely meant to be, or null if none is close enough or two are equally close. */
    private fun nearest(t: String, vocab: Collection<String>): String? {
        if (t.length < 3 || !t.all { it.isLetter() }) return null
        if (t in vocab) return t
        val limit = when { t.length <= 3 -> 1; t.length <= 5 -> 1; else -> 2 }     // 3 letters: only one missing letter ("cal" -> call)
        var best: String? = null
        var bestD = Int.MAX_VALUE
        var tie = false
        val tSk = skel(t)
        for (v in vocab) {
            if (kotlin.math.abs(v.length - t.length) > 1) continue
            if (t.length == 3 && v.length != 4) continue
            if (t[0] != v[0]) continue                 // a slip rarely changes the first letter
            var d = dist(t, v)
            // same consonants (a vowel slip): "opan" -> open, "plae" -> play
            if (d > limit && t.length >= 4 && v.length == t.length && tSk.length >= 2 && tSk == skel(v) && d <= 2) d = limit
            if (d > limit) continue
            if (d < bestD) { best = v; bestD = d; tie = false }
            else if (d == bestD && v != best) tie = true
        }
        return if (tie) null else best
    }

    // ---------- fixing ----------

    /** Very common mis-hearings (Indian English, fast speech) that sound-distance alone cannot reach. First word only. */
    private val verbAliases = mapOf(
        "kall" to "call", "coll" to "call", "kol" to "call", "col" to "call", "caul" to "call",
        "pley" to "play", "plei" to "play", "ple" to "play", "pla" to "play",
        "opan" to "open", "oppen" to "open", "opem" to "open", "upen" to "open",
        "stap" to "stop", "stup" to "stop", "sop" to "stop", "stopp" to "stop",
        "sent" to "send", "sand" to "send", "cend" to "send",
        "clos" to "close", "cloz" to "close",
        "serch" to "search", "surch" to "search", "sarch" to "search",
        "volum" to "volume", "valume" to "volume", "wolume" to "volume",
        "lanch" to "launch", "launc" to "launch",
        "plea" to "play", "plai" to "play", "blay" to "play", "plaay" to "play",
        "nex" to "next", "nexxt" to "next", "nekst" to "next",
        "previos" to "previous", "previus" to "previous", "privious" to "previous", "previouse" to "previous", "prevous" to "previous",
        "paws" to "pause", "pos" to "pause", "pouse" to "pause", "paus" to "pause",
        "mut" to "mute", "meut" to "mute", "unmut" to "unmute",
        "tern" to "turn", "torn" to "turn", "tarn" to "turn",
        "swich" to "switch", "swetch" to "switch", "sweech" to "switch",
        "serach" to "search", "sirch" to "search", "seach" to "search",
        "remaind" to "remind", "remined" to "remind", "reminde" to "remind",
        "mesage" to "message", "massage" to "message", "mesege" to "message", "messege" to "message",
        "watsap" to "whatsapp", "whatsap" to "whatsapp", "whatzapp" to "whatsapp",
        "screenshot" to "screenshot", "scrinshot" to "screenshot", "screensot" to "screenshot",
        "bluetoot" to "bluetooth", "blutooth" to "bluetooth", "bluthooth" to "bluetooth", "blutooth" to "bluetooth",
        "flashlite" to "flashlight", "flaslight" to "flashlight", "flash light" to "flashlight",
        "brightnes" to "brightness", "britness" to "brightness", "brightnass" to "brightness",
        "alram" to "alarm", "alarem" to "alarm", "alaram" to "alarm",
        "tymer" to "timer", "timar" to "timer", "taimer" to "timer",
        "unlok" to "unlock", "anlock" to "unlock", "unluck" to "unlock",
        "answr" to "answer", "anser" to "answer", "ansar" to "answer", "ansur" to "answer",
        "rejet" to "reject", "regect" to "reject", "rajet" to "reject", "rijekt" to "reject",
        "increse" to "increase", "incres" to "increase", "increas" to "increase", "encrease" to "increase",
        "decrese" to "decrease", "decreas" to "decrease", "dicrease" to "decrease",
        "lauch" to "launch", "lonch" to "launch", "lounch" to "launch",
        "recod" to "record", "rekord" to "record", "ricord" to "record",
        "cancle" to "cancel", "cancal" to "cancel", "kansel" to "cancel",
        "opne" to "open", "oben" to "open", "apen" to "open", "opin" to "open", "opun" to "open",
        "cal" to "call", "kal" to "call", "caal" to "call", "cawl" to "call",
        "snd" to "send", "sendd" to "send", "sned" to "send",
        "plae" to "play", "plaey" to "play",
        "searsh" to "search", "sirach" to "search", "searc" to "search",
        "bluetuth" to "bluetooth", "bluetooh" to "bluetooth", "bluetoth" to "bluetooth",
        "wi-fi" to "wifi", "wify" to "wifi", "waifai" to "wifi", "wyfy" to "wifi",
        "volyum" to "volume", "volumn" to "volume", "vollume" to "volume"
    )

    /** App names that follow open / launch / start, so "open instagrm" or "open whatsap" still lands on the app. */
    private val appWords = setOf(
        "whatsapp", "instagram", "youtube", "facebook", "telegram", "snapchat", "chrome", "camera", "gallery", "settings",
        "calculator", "spotify", "gmail", "maps", "paytm", "phonepe", "gpay", "bhim", "twitter", "linkedin", "messages",
        "contacts", "calendar", "browser", "playstore", "netflix", "hotstar", "amazon", "flipkart", "swiggy", "zomato",
        "photos", "clock", "files", "music", "gaana", "jiosaavn", "wynk", "truecaller", "meesho", "myntra"
    )
    private val openVerbs = setOf("open", "launch", "start", "run")
    /** One-word labels of the apps installed on THIS phone (set by the service), so \"open instagrm\" or \"open zomto\" lands on the real app. */
    @Volatile private var appsAll: Set<String> = appWords
    @Volatile var extraApps: Set<String> = emptySet()
        set(v) { field = v; appsAll = appWords + v }
    private val verbsAndStarters: Set<String> by lazy { verbs + starters }

    private fun isAmountWord(w: String): Boolean =
        w in numberWords || w.firstOrNull()?.isDigit() == true || w.startsWith("\u20b9") || w.endsWith("/-") || w in moneyFiller

    /**
     * Returns [text] with the misheard command words corrected, or [text] unchanged.
     * [extraVerbs]: more words that may start a command (none needed today; kept for future use).
     */
    fun fix(text: String, extraVerbs: Collection<String> = emptyList()): String {
        val orig = text.trim()
        if (orig.isEmpty()) return text
        val tokens = orig.lowercase().split(rx("\\s+")).filter { it.isNotEmpty() }.toMutableList()
        if (tokens.size > 16) return text                      // fix up to 16-word commands and queries
        var changed = false
        val verbSet = if (extraVerbs.isEmpty()) verbs else verbs + extraVerbs
        val allFirst = if (extraVerbs.isEmpty()) verbsAndStarters else verbSet + starters

        // 0a. Only normalize misspelled Riya wake variants so exact spoken words stay intact
        val midTypos = mapOf(
            "ria" to "riya", "reya" to "riya", "rhea" to "riya", "reeya" to "riya",
            "riyah" to "riya", "riyaa" to "riya", "reiya" to "riya", "riha" to "riya",
            "reeha" to "riya", "reha" to "riya", "riyu" to "riya", "riyi" to "riya",
            "riyo" to "riya", "riyan" to "riya", "raya" to "riya", "rya" to "riya"
        )
        for (i in tokens.indices) {
            val rep = midTypos[tokens[i]]
            if (rep != null) { tokens[i] = rep; changed = true }
        }

        // 0b. stutter: "open open instagram", "call call vinod" -> one word
        var k = 0
        while (k < tokens.size - 1) {
            if (tokens[k] == tokens[k + 1] && tokens[k] in verbSet) { tokens.removeAt(k + 1); changed = true } else k++
        }

        // 1. "sent / sand / cent 500 to vinod" -> send   (also "pay" heard as "pie", "bay")
        for (i in 0 until tokens.size - 1) {
            val t = tokens[i]
            val next = tokens[i + 1]
            val amountNext = isAmountWord(next) && next !in moneyFiller
            if (amountNext && t in setOf("sent", "sand", "cent", "sant", "scent", "sending", "sends", "sen", "sind", "sandy")) { tokens[i] = "send"; changed = true }
            else if (amountNext && t in setOf("pie", "bay", "pee", "pay\u0027s", "paid", "paying")) { tokens[i] = "pay"; changed = true }
        }

        // 2. the first word: a command verb
        val first = tokens[0]
        val al = verbAliases[first]
        if (al != null && tokens.size >= 2 && first !in verbSet) { tokens[0] = al; changed = true }
        else if (first !in allFirst && first.all { it.isLetter() }) {
            val fx = nearest(first, verbSet)
            if (fx != null) { tokens[0] = fx; changed = true }
        }

        // 2b. "open instagrm" / "launch whatsap": the app name right after the verb
        if (tokens.size >= 2 && tokens[0] in openVerbs) {
            val t = tokens[1]
            val apps = appsAll
            if (t !in apps && t.length >= 4 && t.all { it.isLetter() }) {
                val fx = nearest(t, apps)
                if (fx != null) { tokens[1] = fx; changed = true }
            }
        }

        // 3. "turn on bluetoot", "increas volume": the system words after a system verb
        if (tokens[0] in systemVerbs || tokens[0] in setOf("volume", "brightness")) {
            for (i in 1 until tokens.size) {
                val t = tokens[i]
                if (t in systemWords || t in starters || t.length < 4 || !t.all { it.isLetter() }) continue
                val fx = nearest(t, systemWords)
                if (fx != null) { tokens[i] = fx; changed = true }
            }
        }
        return if (changed) tokens.joinToString(" ") else text
    }

    // ---------- half-finished sentences ----------

    private val connectors = setOf(
        "to", "for", "and", "the", "a", "an", "of", "in", "at", "my", "by", "with", "from", "then", "is", "are", "as", "into",
        "about", "called", "named", "that", "your", "his", "her", "our", "or", "but", "if", "so", "on", "off"
    )
    private val needsObject = setOf(
        "open", "launch", "start", "call", "phone", "dial", "play", "send", "pay", "transfer", "message", "text", "search",
        "set", "remind", "type", "tell", "find", "show", "turn", "switch", "whatsapp", "navigate", "take", "record", "go"
    )

    /** true when the sentence stops where more is clearly coming ("open", "call", "send 500", "pay 500 to"). */
    fun dangling(textRaw: String): Boolean {
        val t = textRaw.lowercase().trim(' ', '.', ',', '?', '!').split(rx("\\s+")).filter { it.isNotEmpty() }
        if (t.isEmpty()) return false
        val last = t.last()
        if (last == "on" || last == "off") {
            // "wifi on" is complete; "turn on" / "switch off" is not
            if (t.size <= 2 && t[0] in setOf("turn", "switch")) return true
            if (t.size >= 3 && t[t.size - 2] in setOf("turn", "switch")) return true
            return false
        }
        if (last in connectors) return true
        if (t.size == 1 && t[0] in needsObject) return true
        // money: the amount without the person ("send 500", "open paytm send 500 rupees")
        val payAt = t.indexOfFirst { it == "send" || it == "pay" || it == "transfer" }
        val question = t[0] in setOf("how", "what", "why", "when", "where", "who", "which", "is", "can", "do", "does", "should", "will")
        if (!question && payAt in 0..3) {
            val tail = t.drop(payAt + 1).filter { it !in moneyFiller }
            if (tail.all { isAmountWord(it) || it == "to" }) return true
        }
        return false
    }
}
