package com.rama.riya

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice

/**
 * Selects the clearest, brightest, natural young-woman (20-25 age tone) voice available
 * on the installed TTS engine for English and Telugu.
 */
object VoiceTools {

    private const val GOOGLE_TTS_PKG = "com.google.android.tts"

    fun pickEnginePackage(ctx: Context, avoidGoogle: Boolean): String? {
        if (!avoidGoogle) return null
        return try {
            val pm = ctx.packageManager
            val intent = android.content.Intent("android.intent.action.TTS_SERVICE")
            val services = pm.queryIntentServices(intent, 0)
            val nonGoogle = services.mapNotNull { it.serviceInfo?.packageName }
                .firstOrNull { !it.equals(GOOGLE_TTS_PKG, ignoreCase = true) }
            nonGoogle
        } catch (_: Throwable) {
            null
        }
    }

    fun allInstalled(tts: TextToSpeech, avoidGoogle: Boolean = true): List<Voice> {
        val list = try { tts.voices?.filter { !it.features.contains("notInstalled") } ?: emptyList() }
        catch (e: Throwable) { emptyList() }
        if (!avoidGoogle) return list
        val filtered = list.filter { !it.name.lowercase().contains("google") }
        return if (filtered.isNotEmpty()) filtered else list
    }

    fun english(tts: TextToSpeech, avoidGoogle: Boolean = true): List<Voice> =
        allInstalled(tts, avoidGoogle).filter { it.locale.language == "en" }

    fun telugu(tts: TextToSpeech, avoidGoogle: Boolean = true): List<Voice> =
        allInstalled(tts, avoidGoogle).filter { it.locale.language == "te" }

    private fun score(v: Voice): Int {
        var s = v.quality * 2
        val n = v.name.lowercase()
        // Strongly prefer studio / wavenet / neural voices for lifelike human texture
        if (n.contains("studio")) s += 750
        else if (n.contains("wavenet")) s += 600
        else if (n.contains("neural")) s += 550
        if (v.isNetworkConnectionRequired) s += 260

        // Penalize male voice tags so a young female voice is always chosen
        if (n.contains("male") && !n.contains("female")) s -= 800
        if (n.contains("-tpd-") || n.contains("-iom-") || n.contains("-iol-") || n.contains("-tem-")) s -= 500

        if (v.locale.language == "te") {
            // Prefer bright young female Telugu voice (-tef- / female)
            if (n.contains("-tef-") || n.contains("female")) s += 350
            return s
        }

        when (v.locale.country) {
            "US" -> s += 250
            "GB" -> s += 190
            "IN" -> s += 160
            "AU" -> s += 110
        }
        // Bright, youthful 20-25 year old female voice variants (-sfg-, -tpf-, -iob-, -ena-, -f00-, -f01-)
        if (n.contains("-sfg-") || n.contains("-tpf-") || n.contains("-f00") || n.contains("-f01")) s += 320
        else if (n.contains("-iob-") || n.contains("-ena-") || n.contains("-ene-") || n.contains("female")) s += 220
        return s
    }

    fun best(tts: TextToSpeech, avoidGoogle: Boolean = true): Voice? =
        english(tts, avoidGoogle).maxByOrNull { score(it) }

    fun bestTelugu(tts: TextToSpeech, avoidGoogle: Boolean = true): Voice? =
        telugu(tts, avoidGoogle).maxByOrNull { score(it) }

    fun bestOffline(tts: TextToSpeech, avoidGoogle: Boolean = true): Voice? =
        english(tts, avoidGoogle).filter { !it.isNetworkConnectionRequired }.maxByOrNull { score(it) }

    fun bestOfflineTelugu(tts: TextToSpeech, avoidGoogle: Boolean = true): Voice? =
        telugu(tts, avoidGoogle).filter { !it.isNetworkConnectionRequired }.maxByOrNull { score(it) }

    fun byName(tts: TextToSpeech, name: String, avoidGoogle: Boolean = true): Voice? =
        allInstalled(tts, avoidGoogle).firstOrNull { it.name == name }

    fun label(v: Voice): String {
        val net = if (v.isNetworkConnectionRequired) " · online HD" else " · offline"
        return "${v.locale.displayName}  ${v.name.substringAfter("-x-", v.name).take(14)}$net"
    }

    fun sorted(tts: TextToSpeech, avoidGoogle: Boolean = true): List<Voice> =
        english(tts, avoidGoogle).sortedByDescending { score(it) }

    fun star(i: Int) = if (i < 3) "★ " else ""
}
