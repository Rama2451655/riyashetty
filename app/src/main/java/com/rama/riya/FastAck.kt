package com.rama.riya

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Bundle
import android.speech.tts.TextToSpeech
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap

/**
 * Instant "Yes?" for the wake phrase.
 *
 * The speech engine needs a few hundred milliseconds (sometimes over a second) to start talking. So the short
 * acknowledgements are recorded ONCE with the phone's own voice (TTS synthesizeToFile) and kept in memory in a
 * SoundPool; when you say "Hey ..." the clip starts about 30 ms later. If a clip is not ready yet (first seconds
 * after start, or a voice change) the caller simply speaks normally.
 */
class FastAck(private val ctx: Context) {
    private val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(1)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        ).build()

    private val textOfUid = ConcurrentHashMap<String, String>()
    private val fileOfUid = ConcurrentHashMap<String, File>()
    private val textOfSound = ConcurrentHashMap<Int, String>()
    private val msOfText = ConcurrentHashMap<String, Long>()
    private val soundOfText = ConcurrentHashMap<String, Int>()
    @Volatile private var tag = ""


    /** true when the clips have to be recorded again (other voice or other text). */
    fun needs(voiceTag: String) = voiceTag != tag

    /** Remember that this voice/text combination cannot be recorded (e.g. no Telugu voice on the phone). */
    fun mark(voiceTag: String) { tag = voiceTag; soundOfText.clear() }

    /** Record the clips with the voice that is selected right now. Does nothing if that voice was already recorded. */
    fun prepare(tts: TextToSpeech, texts: List<String>, voiceTag: String) {
        if (voiceTag == tag) return
        tag = voiceTag
        soundOfText.clear()
        for (text in texts) {
            try {
                val uid = "ack_" + (voiceTag + "|" + text).hashCode().toString().replace('-', 'm')
                val f = File(ctx.cacheDir, "$uid.wav")
                f.delete()
                textOfUid[uid] = text
                fileOfUid[uid] = f
                tts.synthesizeToFile(text, Bundle(), f, uid)
            } catch (e: Throwable) { }
        }
    }

    /** Called by the TTS listener when recording of "ack_..." has finished. */
    fun synthesized(uid: String) {
        try {
            val f = fileOfUid[uid] ?: return
            val text = textOfUid[uid] ?: return
            val ms = wavMs(f)
            if (ms <= 0L || !audible(f)) return          // an empty or silent recording must never be used: she would seem dead
            msOfText[text] = ms
            val sid = pool.load(f.absolutePath, 1)
            textOfSound[sid] = text
            soundOfText[text] = sid      // if it has not finished loading, play() returns 0 and the caller speaks normally
        } catch (e: Throwable) { }
    }

    /** One of the clips that is ready, rotating, or null. */
    fun pick(i: Int): String? {
        val ready = soundOfText.keys.sorted()
        if (ready.isEmpty()) return null
        return ready[(i and 0x7fffffff) % ready.size]
    }

    /** Plays the clip and returns its length in ms, or -1 if it cannot be played. */
    fun play(text: String): Long {
        val sid = soundOfText[text] ?: return -1L
        val ms = msOfText[text] ?: return -1L
        return try { if (pool.play(sid, 1f, 1f, 1, 0, 1f) != 0) ms else -1L } catch (e: Throwable) { -1L }
    }

    /** true when the recording really contains sound (loudest sample above ~2 % of full scale). */
    private fun audible(f: File): Boolean = try {
        RandomAccessFile(f, "r").use { r ->
            val n = (r.length() - 44L).coerceAtLeast(0L).coerceAtMost(400_000L).toInt()
            val b = ByteArray(n)
            r.seek(44L)
            r.readFully(b)
            var peak = 0
            var i = 0
            while (i + 1 < n) {
                val v = ((b[i].toInt() and 0xff) or (b[i + 1].toInt() shl 8)).toShort().toInt()
                val a = if (v < 0) -v else v
                if (a > peak) peak = a
                i += 2
            }
            peak > 650
        }
    } catch (e: Throwable) { false }

    fun release() { try { pool.release() } catch (e: Throwable) { } }

    /** Length of a plain 16-bit PCM wav written by Android's TTS (44-byte header). */
    private fun wavMs(f: File): Long = try {
        RandomAccessFile(f, "r").use { r ->
            if (r.length() <= 44L) 0L else {
                val h = ByteArray(44)
                r.readFully(h)
                fun le16(o: Int) = (h[o].toInt() and 0xff) or ((h[o + 1].toInt() and 0xff) shl 8)
                fun le32(o: Int) = le16(o).toLong() or (le16(o + 2).toLong() shl 16)
                val ch = le16(22).coerceAtLeast(1)
                val rate = le32(24).coerceAtLeast(8000L)
                val bits = le16(34).coerceAtLeast(8)
                (r.length() - 44L) * 1000L / (rate * ch * (bits / 8))
            }
        }
    } catch (e: Throwable) { 0L }
}
