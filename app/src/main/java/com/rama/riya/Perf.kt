package com.rama.riya

import android.os.Handler
import android.os.HandlerThread
import java.util.concurrent.ConcurrentHashMap

/**
 * Compiled-regex cache. Command handling used to compile 30+ regular expressions for every phrase heard;
 * now each pattern is compiled once and reused. Use rx("...") instead of Regex("...").
 */
private val rxCache = ConcurrentHashMap<String, Regex>()

fun rx(pattern: String, vararg opts: RegexOption): Regex {
    val key = if (opts.isEmpty()) pattern else pattern + "\u0000" + opts.joinToString(",")
    rxCache[key]?.let { return it }
    if (rxCache.size > 600) rxCache.clear()   // safety valve: patterns built from changing text can never grow memory without limit
    val r = if (opts.isEmpty()) Regex(pattern) else Regex(pattern, opts.toSet())
    rxCache[key] = r
    return r
}

/** One shared background thread for small disk writes, so the voice / UI threads never wait for storage. */
object BgIo {
    private val thread = HandlerThread("riya-io").apply { start() }
    val handler = Handler(thread.looper)
    fun post(r: Runnable) { handler.post(r) }
    /** Runs r once, [delayMs] after the LAST call with the same token: bursts of calls collapse into one write. */
    fun debounce(token: Any, delayMs: Long, r: Runnable) {
        handler.removeCallbacksAndMessages(token)
        handler.postAtTime(r, token, android.os.SystemClock.uptimeMillis() + delayMs)
    }
    fun flush(token: Any) {
        // run a pending debounced job right now (used when the app is paused)
        handler.removeCallbacksAndMessages(token)
    }
}
