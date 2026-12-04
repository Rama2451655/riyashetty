package com.rama.riya

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.SearchManager
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.AlarmClock
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.view.KeyEvent
import android.os.Vibrator
import android.os.BatteryManager
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject
import android.provider.Settings
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.provider.ContactsContract
import android.provider.MediaStore
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RiyaService : Service() {

    data class Contact(val name: String, val number: String)

    companion object {
        // Shown live on the main screen: stopped | listening | thinking | speaking
        @Volatile var state = "stopped"
        @Volatile var lastHeard = ""
        @Volatile var lastReply = ""
        @Volatile var lastError = ""
        @Volatile var lastHint = ""
        /** true while hearing is "phone mic + Google online text": the screen then says Google, never offline. */
        @Volatile var cloudHearing = false
        @Volatile var engineInfo = ""
            set(v) { field = if (cloudHearing && v.isNotEmpty()) "Hearing: Google online (silent phone mic)" else v }
        @Volatile var listener: (() -> Unit)? = null
        @Volatile var level = 0f          // microphone loudness 0..1 for the animated bars
        @Volatile var typing = false      // type-by-voice mode is on
        @Volatile var instance: RiyaService? = null   // lets the call-screening service hand over the caller instantly
    }

    private fun setState(st: String) {
        state = st
        notifyUi()
        handler.removeCallbacks(thinkGuard)
        if (st == "thinking") handler.postDelayed(thinkGuard, 30000L)
        if ((st == "thinking" || st == "speaking") && !typing) showVoiceUi()
    }

    // ---------- Google-style voice panel (overlay on an unlocked phone, full sheet on the lock screen) ----------
    private var voiceOverlay: VoiceOverlay? = null
    private val thinkGuard = Runnable {
        if (thinking && !speaking) {
            aiSeq++
            thinking = false
            setState("listening")
            say("Sorry, that took too long. Please ask me again.", true)
        }
    }
    private val vib: Vibrator? by lazy { try { getSystemService(Vibrator::class.java) } catch (e: Exception) { null } }

    @Volatile private var wakeTickAt = 0L
    @Volatile private var lockLaunchAt = 0L

    private fun tick(ms: Long = 30) {
        if (prefs().getBoolean("silent_mic", true)) return      // "Silent listening": no buzz / tick from the microphone
        try { vib?.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)) } catch (e: Exception) { }
    }

    private fun showVoiceUi() {
        if (!running || unlocking || !prefs().getBoolean("voice_ui", true)) return
        if (isPhoneLocked()) launchLockVoice() else voiceOverlay?.show(false)
    }

    private fun launchLockVoice() {
        if (LockVoiceActivity.alive) return
        val nowMs = System.currentTimeMillis()
        if (nowMs - lockLaunchAt < 1500L) return
        lockLaunchAt = nowMs
        val i = Intent(this, LockVoiceActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try { startActivity(i) } catch (e: Exception) { }
        handler.postDelayed({
            if (running && !LockVoiceActivity.alive && isPhoneLocked()) {
                try {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.createNotificationChannel(NotificationChannel("riya_voice", "${AppInfo.NAME} voice screen", NotificationManager.IMPORTANCE_HIGH))
                    val pi = android.app.PendingIntent.getActivity(this, 7, i,
                        android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
                    val n = Notification.Builder(this, "riya_voice")
                        .setSmallIcon(R.drawable.ic_notification).setContentTitle(assistantName)
                        .setCategory(Notification.CATEGORY_CALL).setFullScreenIntent(pi, true).setAutoCancel(true).build()
                    nm.notify(77, n)
                    handler.postDelayed({ try { nm.cancel(77) } catch (e: Exception) { } }, 3000L)
                } catch (e: Exception) { }
            }
        }, 450L)
    }

    private fun notifyUi() { handler.post { listener?.invoke() } }
    private fun prefs() = getSharedPreferences("riya", Context.MODE_PRIVATE)

    // Used when a contact number has no country code (change if you are not in India)
    private val defaultCountryCode = "91"

    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var speaking = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var torchOn = false
    private val handler = Handler(Looper.getMainLooper())
    private var running = true

    // When Riya asks "whom?", the next sentence is the answer (no wake word needed)
    private var pendingContacts: List<Contact>? = null
    private var pendingAction: ((Contact) -> Unit)? = null
    private val clearPending = Runnable { pendingContacts = null; pendingAction = null; pendingMisses = 0 }
    private var pendingMisses = 0

    // Speech bookkeeping: only the latest utterance may end "speaking", plus a watchdog
    // so a lost TTS callback can never leave Riya deaf.
    private var utteranceCounter = 0
    private var currentUtterance: String? = null
    private val speakWatchdog = Runnable { endGuard(); speaking = false; setState("listening"); resumeAfterSpeech() }

    // ---------- Stop while speaking / language ----------
    private var stopGuard: StopGuard? = null
    private var guardOn = false
    @Volatile private var aiSeq = 0            // bumps when the user says stop, so a late online answer is dropped
    private var curTtsLang = "en"

    @Volatile private var lastChunkAt = 0L
    private var sessionChars = 0
    // a whole short utterance that is just "stop" (optionally with her name / "please"): the only thing that may cut her off
    private val stopPhraseRe = rx("^(?:\\w+[ ,]+)?(stop|enough|cancel|quiet|silence)(?: it| talking| speaking| please| now)?(?:[ ,]+\\w+)?[ .!]*$")
    private fun isStopPhrase(list: List<String>) = list.any { stopPhraseRe.matches(it.lowercase().trim()) || nameOnly(it) }
    /** The whole sentence is just her name: she is being called. */
    private fun nameOnly(t: String): Boolean {
        val s = t.lowercase().trim()
        val m = wakeRegex.find(s) ?: return false
        return s.removeRange(m.range).trim(' ', '.', ',', '!', '?').isEmpty()
    }

    // ---------- Silent mode: "Dhawni silent" = stop talking and ignore everything until "Hey Dhawni" ----------
    @Volatile private var silentMode = false
    @Volatile private var silentSince = 0L
    private val silentRe = rx("^(?:be |go |stay |keep |go to |turn on |switch to |enter |keep it )?(?:silent|silant|sylent|sailent)(?: mode)?(?: now| please)?$")

    /** The whole sentence is "<name> silent" / "be silent" / "silent mode" (her name and filler words are dropped first). */
    private fun isSilentPhrase(list: List<String>): Boolean = list.any {
        var t = it.lowercase().trim(' ', '.', ',', '!', '?')
        wakeRegex.find(t)?.let { m -> t = t.removeRange(m.range) }
        t = t.replace(rx("\\b(hey|hay|hi|hello|ok|okay|please)\\b"), " ").replace(rx("\\s+"), " ").trim(' ', '.', ',', '!', '?')
        silentRe.matches(t)
    }

    /** Stops talking at once and answers nothing (no voice, no commands, no replies) until she is called by name. */
    private fun enterSilent() {
        silentMode = true
        silentSince = System.currentTimeMillis()
        aiSeq++
        payAbort = true
        endGuard()
        handler.removeCallbacks(speakWatchdog)
        handler.removeCallbacks(fragFlush)
        fragText = null
        currentUtterance = ""
        try { tts?.stop() } catch (e: Exception) { }
        if (liveOn) endLive("Silent mode")
        thinking = false
        speaking = false
        afterSpeech = null
        pendingFreeText = null
        pendingContacts = null
        if (dictating) dictating = false
        conversationUntil = 0L
        lastHint = "Silent mode. Say \u201CHey $assistantName\u201D to wake me."
        setState("listening")
        notifyUi()
        startListening()
    }

    /** She is in the middle of an answer (speaking, or between the sentences of a streamed answer). */
    private fun answeringNow() = speaking || (thinking && System.currentTimeMillis() - lastChunkAt < 15000L)

    private fun beginGuard() {
        if (guardOn) return
        guardOn = true
        val e = ears
        if (useVosk && e != null) e.guardStart() else stopGuard?.begin()
    }

    private fun endGuard() {
        if (!guardOn) return
        guardOn = false
        ears?.guardEnd()
        stopGuard?.end()
    }

    /** The user said "stop": be quiet right now and be ready for the next task. */
    private fun interruptSpeech() {
        aiSeq++
        payAbort = true
        if (!speaking && !thinking) return
        endGuard()
        handler.removeCallbacks(speakWatchdog)
        currentUtterance = ""
        try { tts?.stop() } catch (e: Exception) { }
        thinking = false
        speaking = false
        afterSpeech = null
        pendingFreeText = null
        conversationUntil = System.currentTimeMillis() + 8000   // next sentence works even without my name
        setState("listening")
        notifyUi()
        startListening()
    }

    /** Switch the voice to the language of the answer. False = that voice is not installed on the phone. */
    private fun setSpeakLang(tag: String): Boolean {
        val t = tts ?: return true
        val loc = Locale.forLanguageTag(tag.ifBlank { "en-IN" })
        val key = loc.language
        if (key == curTtsLang) return true
        var r = t.setLanguage(loc)
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = t.setLanguage(Locale(key))
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            t.setLanguage(Locale("en", "IN"))
            applyVoice()
            curTtsLang = "en"
            return false
        }
        curTtsLang = key
        if (key == "en") {
            applyVoice()
        } else if (key == "te") {
            try {
                val noG = prefs().getBoolean("no_google_voice", true)
                val tv = if (NetQuality.level(this) == NetQuality.Level.GOOD) VoiceTools.bestTelugu(t, noG) else VoiceTools.bestOfflineTelugu(t, noG)
                if (tv != null) t.voice = tv
            } catch (_: Throwable) { }
        }
        return true
    }

    private fun allowedLangs(): List<String> {
        val extra = (prefs().getString("langs", "te-IN,hi-IN") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return (listOf("en-IN") + extra).distinct()
    }

    /** Next time, listen in the language the user just used. */
    private fun noteLanguage(tag: String) {
        val lang = Locale.forLanguageTag(tag).language
        val match = allowedLangs().firstOrNull { Locale.forLanguageTag(it).language == lang } ?: return
        if (match != recLang) {
            recLang = match
            recognizerIntent = buildRecognizerIntent()
            resetRecognizer()
        }
    }

    private fun hasNonLatin(s: String) =
        s.any { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }

    private fun geminiKey() = prefs().getString("gemini_key", "").orEmpty().trim()
    private fun geminiReady() = geminiKey().isNotEmpty() && isOnline()

    private var overlayView: View? = null

    private var afterSpeech: (() -> Unit)? = null    // runs when the current sentence finishes

    private var useVosk = false
    private var ears: VoskEars? = null

    private var listening = false
    private var thinking = false
    private var conversationUntil = 0L          // after Riya talks, you can answer without the wake word
    private var currentFollowUp = false
    private var pendingFreeText: ((String) -> Unit)? = null
    private var freeUntil = 0L
    private val io = Executors.newSingleThreadExecutor()
    private val aiHistory = ArrayList<Pair<String, String>>()
    private var appCache: List<AppEntry> = emptyList()
    private var appCacheAt = 0L

    private lateinit var wakeRegex: Regex
    private var assistantName = AppInfo.NAME.lowercase()

    private fun loadWakeName() {
        val sp = getSharedPreferences("riya", Context.MODE_PRIVATE)
        if (!sp.contains("name_v9_riya")) {
            sp.edit().putString("name", AppInfo.NAME).putBoolean("wake_required", true).putBoolean("name_v9_riya", true).apply()
        }
        assistantName = sp.getString("name", AppInfo.NAME.lowercase())!!.trim().lowercase().ifEmpty { AppInfo.NAME.lowercase() }
        val riyaNameAlts = "(?:ri\\s*ya|re\\s*ya|ree\\s*ya|ri\\s*ha|ria|reya|rhea|reeya|riyah|riyaa|reiya|riha|reeha|reha|riyu|riyi|riyo|riyan|raya|rya|riaa|reah|riya)"
        val heyRiyaPattern = "(?:\\b(?:hey|hi|hay|ok|okay|a)\\s+" + riyaNameAlts + "\\b|(?:హే|హాయ్)\\s+(?:రియా|రియ))"
        wakeRegex = try {
            rx(heyRiyaPattern, RegexOption.IGNORE_CASE)
        } catch (_: Throwable) {
            Regex("\\b(hey|hi|hay|ok|okay)\\s+(riya|ria|reya|rhea|reeya)\\b", RegexOption.IGNORE_CASE)
        }
        StopWords.names = listOf("hey riya", "hey ria", "hey reya", "hey rhea", "హే రియా")
        MediaWords.names = listOf("hey riya", "hey ria", "hey reya", "hey rhea", "hey reeya", "hey riyah", "హే రియా")
    }

    private fun autoVariants(n: String): List<String> {
        val out = LinkedHashSet<String>()
        out.add(n)
        val stems = LinkedHashSet<String>()
        stems.add(n)
        for ((a, b) in listOf("ksh" to "x", "ksh" to "ks", "ksh" to "csh", "sh" to "s", "ph" to "f", "kh" to "k", "th" to "t", "aa" to "a", "ee" to "i", "oo" to "u", "v" to "w", "w" to "v", "z" to "j", "j" to "z"))
            if (n.contains(a)) stems.add(n.replaceFirst(a, b))
        val doubled = rx("[aeiou]").find(n)?.let { n.replaceRange(it.range, it.value + it.value) }
        if (doubled != null) stems.add(doubled)
        for (st in stems) {
            out.add(st)
            val ends = listOf("ee", "ie", "ey", "i", "y")
            val e = ends.firstOrNull { st.endsWith(it) }
            if (e != null) for (x in ends) out.add(st.dropLast(e.length) + x)
            if (st.endsWith("a")) { out.add(st + "h"); out.add(st + "a") }
            if (st.endsWith("ah")) out.add(st.dropLast(1))
        }
        return out.filter { it.length >= 2 }.take(14)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        return START_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        loadWakeName()
        val channelId = "riya_channel"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(channelId, "${AppInfo.NAME}", NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, channelId)
            .setContentTitle("$assistantName is listening")
            .setContentText("Say \"$assistantName\" followed by a command")
            .setSmallIcon(R.drawable.ic_notification)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, notification)
        }

        // Keep the CPU awake so Riya keeps listening when the screen is off / locked
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "riya:listen").apply { acquire() }

        addOverlay()
        voiceOverlay = VoiceOverlay(this)
        muteBeeps()

        val avoidG = prefs().getBoolean("no_google_voice", true)
        val ttsPkg = VoiceTools.pickEnginePackage(this, avoidG)
        val ttsInitCb: (Int) -> Unit = { status ->
            if (status == TextToSpeech.SUCCESS) {
                val lr = tts?.setLanguage(Locale("en", "IN"))
                if (lr == TextToSpeech.LANG_MISSING_DATA || lr == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale.US)
                applyVoice()
                tts?.setSpeechRate(1.01f)
                tts?.setPitch(1.07f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { if (utteranceId?.startsWith("ack_") == true) return; startedId = utteranceId }
                    override fun onError(utteranceId: String?) { if (utteranceId?.startsWith("ack_") == true) { endAckRecording(); return }; finishSpeaking(utteranceId) }
                    override fun onStop(utteranceId: String?, interrupted: Boolean) { if (utteranceId?.startsWith("ack_") == true) return; finishSpeaking(utteranceId) }
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId?.startsWith("ack_") == true) { fastAck?.synthesized(utteranceId); endAckRecording(); return }
                        finishSpeaking(utteranceId)
                    }
                })
                ttsReady = true
                stopGuard = StopGuard(this, prefs().getString("vosk_model", "en-in") ?: "en-in") { handler.post { if (StopWords.sawSilent) enterSilent() else interruptSpeech() } }
                // quiet on start: one tiny buzz instead of a spoken greeting; she speaks only after "Hey ..."
                tick(15)
                fastAck = FastAck(this)
                prepareAcks()
            }
        }
        tts = if (ttsPkg != null) TextToSpeech(this, ttsInitCb, ttsPkg) else TextToSpeech(this, ttsInitCb)
        if (prefs().getBoolean("offline_ears", false).not() && !SpeechRecognizer.isRecognitionAvailable(this)) {
            lastError = "No speech recognition on this phone. Install or update the Google app."
            notifyUi()
        }
        io.execute { installedApps() }   // warm the app list so "open ..." is instant

        instance = this
        ContactCache.start(this)
        registerCallWatcher()
        registerNetWatcher()
        registerUnlockWatcher()
        registerScreenWatcher()
        handler.postDelayed(mediaWatch, 3000L)
        handler.postDelayed(earsHeartbeat, 6000L)
        // auto-correct is ON for everyone from this version (it used to type "exact words only"): misheard / misspelled words get fixed while typing
        if (!prefs().contains("autocorrect_v1")) prefs().edit().putBoolean("type_exact", false).putBoolean("autocorrect_v1", true).apply()
        if (!prefs().contains("gemini_only_v9")) prefs().edit()
            .putBoolean("offline_ears", false)
            .putBoolean("online_only", true)
            .putBoolean("cloud_ears", true)
            .putBoolean("search_all", true)
            .putBoolean("gemini_only_v9", true)
            .apply()
        cloudHearing = cloudEarsAvailable()
        VoskModels.preload(this, prefs().getString("vosk_model", "en-in") ?: "en-in", voiceLockOn() || prefs().getBoolean("voice_enroll", false) || VoiceTrain.pending != null)
        useVosk = wantVosk() || prefs().getBoolean("voice_enroll", false) || VoiceTrain.pending != null
        engineInfo = if (useVosk) "Hearing: offline (Vosk " + (prefs().getString("vosk_model", "en-in") ?: "en-in") + ")" else "Hearing: Google speech"
        if (useVosk) startOfflineEars() else startListening()
    }

    // ---------- Weak signal: switch hearing between Google (good signal) and on-phone Vosk (weak / none) ----------
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private var lastNetPoor: Boolean? = null
    private val netSwitch = Runnable { reevaluateNet() }

    private fun registerNetWatcher() {
        lastNetPoor = NetQuality.level(this) != NetQuality.Level.GOOD
        netCb = NetQuality.watch(this) {
            handler.post { handler.removeCallbacks(netSwitch); handler.postDelayed(netSwitch, 2500L) }
        }
        Thread { NetQuality.prewarm() }.start()
    }

    private fun reevaluateNet() {
        if (!running) return
        val poor = NetQuality.level(this) != NetQuality.Level.GOOD
        if (poor == lastNetPoor) return
        if (switchedForScreen || switchedForMedia || speaking || thinking || enrolling || typing || inCall) {
            handler.postDelayed(netSwitch, 3000L)       // busy right now: try again in a moment
            return
        }
        lastNetPoor = poor
        if (!poor) Thread { NetQuality.prewarm() }.start()
        val want = wantVosk()
        if (want == useVosk) return
        handler.removeCallbacks(listenWatchdog)
        try { recognizer?.cancel() } catch (e: Exception) { }
        resetRecognizer()
        ears?.stop()
        ears = null
        useVosk = want
        engineInfo = if (useVosk) "Hearing: on-phone (weak signal, no waiting)" else "Hearing: Google speech"
        notifyUi()
        if (useVosk) startOfflineEars() else startListening()
    }

    // ---------- Incoming calls: read out who is calling (works offline) ----------

    private var callReceiver: BroadcastReceiver? = null
    @Volatile private var inCall = false
    @Volatile private var ringing = false
    private var ringingNumber: String? = null
    private var ringRepeats = 0
    private var announced = false
    private var announcedHadNumber = false
    private val ringTimeout = Runnable { endRing() }

    private fun registerCallWatcher() {
        try {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    val state = i?.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
                    @Suppress("DEPRECATION")
                    val num = i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
                    handler.post { onCallState(state, num) }
                }
            }
            val f = IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED) else registerReceiver(r, f)
            callReceiver = r
        } catch (e: Exception) { /* call announcing is optional */ }
    }

    /** The call-screening service delivers the number before the phone even rings: this is the fastest path. */
    fun onScreenedNumber(number: String?, preSilencedUnknown: Boolean = false) {
        handler.post {
            if (!running || inCall) return@post
            if (!number.isNullOrBlank()) { ringingNumber = number; ringNumberCache = number }
            if (preSilencedUnknown && guardEnabled() && !guardActive) {
                ringSeen = true
                ringing = true
                ringNameCache = null
                ringKind = 2
                announced = true
                startGuard()
            } else {
                startRing(number)
            }
        }
    }

    private fun endRing() {
        handler.removeCallbacks(busyRunnable)
        ringKind = 0
        ringWaitedNum = false
        ringing = false
        announced = false
        announcedHadNumber = false
        ringingNumber = null
        handler.removeCallbacks(announceRunnable)
        handler.removeCallbacks(ringTimeout)
    }

    private fun startRing(number: String?) {
        if (!running || inCall) return
        ringSeen = true
        if (!number.isNullOrBlank()) { ringingNumber = number; ringNumberCache = number }
        handler.removeCallbacks(ringTimeout)
        handler.postDelayed(ringTimeout, 60000L)
        if (!ringing) {
            ringing = true
            ringRepeats = 0
            announced = false
            announcedHadNumber = false
        }
        val have = !ringingNumber.isNullOrBlank()
        if (!announced) {
            handler.removeCallbacks(announceRunnable)
            // number known: speak NOW. Number not known yet: give the second broadcast a very short moment.
            if (have) announceCaller() else handler.postDelayed(announceRunnable, 250L)
        } else if (!announcedHadNumber && have) {
            ringRepeats = 0
            if (ringKind == 1) ringKind = 0
            announceCaller()          // first broadcast had no number, now evaluate saved vs unknown
        }
    }

    private fun onCallState(state: String, number: String?) {
        when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> startRing(number)
            TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                ringAnswered = true
                if (guardActive) { if (guardWaitConnect) guardConnected(); return }       // the call guard is talking: stay on the line
                endRing()
                try { tts?.stop() } catch (e: Exception) { }      // never talk over a connected call
                speaking = false
                enterCallMode(false)          // silent: only "<name> cut the call" etc. is heard
            }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val wasGuard = guardActive
                if (wasGuard) guardCallEnded()
                if (ringSeen && !ringAnswered && !ringHandledByGuard && !wasGuard) recordMissed()
                ringSeen = false; ringAnswered = false; ringHandledByGuard = false
                ringNameCache = null; ringNumberCache = null
                endRing()
                exitCallMode()
            }
        }
    }

    // ---------- During a call: Riya is completely silent and only reacts to "<name> + a call command" ----------
    @Volatile private var voipCall = false
    private var switchedForCall = false

    private fun enterCallMode(voip: Boolean) {
        if (voip) voipCall = true
        if (inCall) return
        inCall = true
        aiSeq++
        thinking = false
        pendingFreeText = null
        conversationUntil = 0L
        handler.removeCallbacks(listenWatchdog)
        // Google speech would take the microphone away from the call, so only the on-phone ears may run now
        try { recognizer?.cancel() } catch (e: Exception) { }
        resetRecognizer()
        voiceOverlay?.hide()
        if (!useVosk) {
            switchedForCall = true
            useVosk = true
            engineInfo = "Hearing: on-phone (in a call, silent)"
            ears?.stop()
            ears = null
            startOfflineEars()
        } else {
            ears?.resume()
        }
        setState("listening")
    }

    private fun exitCallMode() {
        if (!inCall) return
        inCall = false
        voipCall = false
        if (switchedForCall) {
            switchedForCall = false
            ears?.stop()
            ears = null
            useVosk = wantVosk() || switchedForScreen
            handler.postDelayed({
                if (!running) return@postDelayed
                if (useVosk) startOfflineEars() else { engineInfo = "Hearing: Google speech"; startListening() }
            }, 800L)
        } else handler.postDelayed({ startListening() }, 800L)
    }

    /** "riya cut the call" -> "cut the call". Null = the name was not said, so in a call Riya stays silent and does nothing. */
    private fun nameCommand(heard: List<String>): String? {
        for (text in heard) {
            val m = wakeRegex.find(text) ?: continue
            val after = text.substring(m.range.last + 1).trim()
            val before = text.substring(0, m.range.first).trim()
            return if (after.isNotEmpty()) after else before
        }
        for (text in heard) {
            val w = text.trim().split(" ").filter { it.isNotEmpty() }
            if (w.size >= 2 && isCallWord(w[0])) return w.drop(1).joinToString(" ")
            if (w.size == 1 && isCallWord(w[0])) return ""
        }
        // Speech engines write "Maya" as "my a", "mia", "mai" ...: accept such a word ONLY when the rest is a plain media command
        for (text in heard) {
            val w = text.trim(' ', '.', ',').split(" ").filter { it.isNotEmpty() }
            if (w.size < 2 || w.size > 4) continue
            val rests = ArrayList<String>()
            if (soundsLikeName(w[0])) rests.add(w.drop(1).joinToString(" "))
            if (w.size >= 3 && soundsLikeName(w[0] + w[1])) rests.add(w.drop(2).joinToString(" "))
            if (soundsLikeName(w.last())) rests.add(w.dropLast(1).joinToString(" "))
            for (r in rests) if (mediaRe.matches(r.trim()) || endCallRe.matches(r.trim())) return r.trim()
        }
        return null
    }

    /** "hang up", "hangup", "hung up", "end the call", "cut call", "disconnect" ... */
    private val endCallRe = rx("^(cut|end|hang ?-?up|hung ?up|hanging up|disconnect|drop|finish|reject|decline)( the| this| my| that| it)?( call| phone)?$")

    /** Vowels and h dropped, y = i: "maya", "maia", "mia", "mya" all become "ma". */
    private fun looseKey(s: String): String {
        val sb = StringBuilder()
        for (c0 in s.lowercase()) {
            if (!c0.isLetter() || c0 == 'h') continue
            val c = if (c0 == 'y') 'i' else c0
            val out = if (c in "aeiou") 'a' else c
            if (sb.isNotEmpty() && sb.last() == out) continue
            sb.append(out)
        }
        return sb.toString()
    }

    private fun soundsLikeName(w: String): Boolean {
        if (isCallWord(w)) return true
        val low = w.lowercase().trim('.', ',', '!', '?')
        if (low in setOf("riya", "ria", "reya", "rhea", "reeya", "riyah", "riyaa", "reiya", "riha", "reeha", "reha", "riyu", "riyi", "riyo", "riyan", "raya", "rya", "riaa", "reah")) return true
        if (assistantName == "maya" && low in setOf("my", "mai", "ma", "maa")) return true
        val k = looseKey(low)
        return low.length >= 3 && k.length >= 2 && k == looseKey(assistantName)
    }

    /** Small buzz instead of a spoken answer (nothing is said into the call): one buzz = done, two = could not. */
    private fun callFeedback(ok: Boolean, msg: String) {
        if (ok) { lastHint = ""; lastReply = msg; tick(35) }
        else { lastHint = msg; tick(70); handler.postDelayed({ tick(70) }, 160L) }
        notifyUi()
    }

    /** Whole-sentence "hang up" style phrases: obeyed in a call even without the name (talking to the caller can never match these). */
    private val bareEndRe = rx("^(?:please )?(?:hang ?-?up|hung ?up|hanging up|disconnect)(?: the| this| my| that| it)?(?: call| phone)?$|^(?:please )?(?:cut|end)(?: the| this| my| that)? (?:call|phone)$")

    private fun isHangupUtterance(heard: List<String>): Boolean {
        val hangRe = rx(""".*\b(hang ?-?up|hung ?up|hanging up|cut (the )?call|end (the )?call|disconnect( (the )?call)?)\b.*""")
        return heard.any { raw ->
            val clean = raw.lowercase().replace(rx("""[^a-z0-9\s-]"""), " ").replace(rx("""\s+"""), " ").trim()
            bareEndRe.matches(clean) || endCallRe.containsMatchIn(clean) || hangRe.matches(clean)
        }
    }

    private fun handleCallSpeech(heard: List<String>) {
        if (isHangupUtterance(heard)) {
            lastHeard = heard[0]
            notifyUi()
            endCallNow()
            return
        }
        var named = nameCommand(heard)
        if (named == null && prefs().getBoolean("bare_media", true)) {
            named = heard.map { it.lowercase().trim(' ', '.', ',', '!', '?') }.firstOrNull { bareEndRe.matches(it) }
        }
        val raw = named ?: return
        val c = raw.lowercase().replace(rx("^(please|can you|could you|just|now|hey|hay|hi|hello|ok|okay)\b[ ,]*"), "").trim(' ', '.', ',')
        lastHeard = heard[0]
        notifyUi()
        when {
            c.isEmpty() -> tick(25)
            endCallRe.containsMatchIn(c) || rx("\b(hang ?-?up|hung ?up|hanging up|disconnect)\b").containsMatchIn(c) -> endCallNow()
            rx("\b(speaker|speaker ?phone|loud ?speaker)\b").containsMatchIn(c) ->
                callSpeaker(!rx("\b(off|normal|earpiece|stop|disable|remove)\b").containsMatchIn(c))
            rx("\b(video|camera)\b").containsMatchIn(c) && !rx("\b(off|stop|end)\b").containsMatchIn(c) -> callVideo()
            radioParse(c) != null -> radioParse(c)!!.let { setRadio(it.first, it.second) }
            else -> { lastHint = "In a call I only do: cut the call, speaker, video, Wi-Fi on/off, Bluetooth on/off."; notifyUi() }
        }
    }

    /** Brings the phone's in-call screen to the front so its buttons can be pressed. Call from a background thread. */
    private fun showInCallUi() {
        try { getSystemService(TelecomManager::class.java).showInCallScreen(false) } catch (e: Exception) { }
        try { Thread.sleep(700) } catch (e: InterruptedException) { }
    }

    private fun endCallNow() {
        handler.post {
            if (guardActive) {
                guardHangup("ended", guardReason.ifEmpty { "Ended by user" })
                return@post
            }
            endRing()
        }
        typeExec.execute {
            var ok = false
            if (!voipCall) {
                try {
                    if (Build.VERSION.SDK_INT >= 28 && checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED)
                        ok = getSystemService(TelecomManager::class.java).endCall()
                } catch (e: Exception) { }
            }
            if (!ok) {
                val acc = RiyaAccessibility.instance
                if (acc != null) {
                    if (!voipCall) showInCallUi()
                    ok = acc.pressInCallButton(listOf("end call", "hang up", "end", "leave", "disconnect", "decline", "end phone call"), null, true) != 0
                }
            }
            if (!ok && Build.VERSION.SDK_INT >= 28) {
                try {
                    ok = getSystemService(TelecomManager::class.java).endCall()
                } catch (_: Exception) { }
            }
            handler.post {
                if (ok) {
                    inCall = false
                    voipCall = false
                    guardActive = false
                    callFeedback(true, "Call ended.")
                } else {
                    callFeedback(false, "I could not end the call. Enable Phone/Answer calls permission or Accessibility service.")
                }
            }
        }
    }

    private fun callSpeaker(on: Boolean) {
        typeExec.execute {
            val am = getSystemService(AudioManager::class.java)
            try { am.isSpeakerphoneOn = on } catch (e: Exception) { }
            try { Thread.sleep(500) } catch (e: InterruptedException) { }
            var ok = am.isSpeakerphoneOn == on
            if (!ok) {     // this phone ignored it: press the Speaker button on the call screen
                val acc = RiyaAccessibility.instance
                if (acc != null) { showInCallUi(); ok = acc.pressInCallButton(listOf("speaker"), on) != 0 }
            }
            handler.post { callFeedback(ok, "I could not switch the speaker. Please tap it once.") }
        }
    }

    private fun callVideo() {
        val acc = RiyaAccessibility.instance
        if (acc == null) { callFeedback(false, "Turn on ${AppInfo.NAME} in Accessibility settings to use video."); return }
        typeExec.execute {
            showInCallUi()
            val r = acc.pressInCallButton(listOf("switch to video call", "start video call", "video call", "turn on video",
                "start video", "turn on camera", "switch to video", "video", "camera"), null)
            if (r != 0) {
                try { Thread.sleep(1300) } catch (e: InterruptedException) { }
                acc.clickLabel(listOf("switch", "request", "ask"), true)      // "switch to video?" confirmation, if the phone asks
            }
            handler.post { callFeedback(r != 0, "No video button on this call. Your phone, SIM or network may not support video calling.") }
        }
    }

    // ---------- Wi-Fi / Bluetooth by voice (through the Quick Settings panel) ----------
    private val radioRe = rx("\\b(wi ?fi|wi-fi|bluetooth|blue tooth)\\b")

    /** "turn on wifi" -> ("wifi", true), "bluetooth off" -> ("bluetooth", false). Null if it is not an on/off request. */
    private fun radioParse(c: String): Pair<String, Boolean>? {
        if ("setting" in c || c.startsWith("play")) return null
        val m = radioRe.find(c) ?: return null
        val off = rx("\\b(off|disable|disconnect|stop)\\b").containsMatchIn(c)
        val on = rx("\\b(on|enable|start|connect)\\b").containsMatchIn(c)
        if (!on && !off) return null
        return (if (m.value.startsWith("blue")) "bluetooth" else "wifi") to !off
    }

    private fun setRadio(kind: String, on: Boolean) {
        val label = if (kind == "bluetooth") "Bluetooth" else "Wi-Fi"
        val state = if (on) "on" else "off"
        fun report(ok: Boolean, msg: String) { if (inCall) callFeedback(ok, msg) else say(msg, true) }
        val acc = RiyaAccessibility.instance
        if (acc == null) { report(false, "Please turn on ${AppInfo.NAME} in Accessibility settings first, so I can switch $label $state."); return }
        if (isPhoneLocked()) { report(false, "Please unlock your phone to switch $label $state."); return }
        typeExec.execute {
            val r = try { acc.toggleRadio(kind, on) } catch (e: Exception) { 0 }
            handler.post {
                when (r) {
                    0 -> report(false, "I could not switch $label $state. Please tap it in quick settings.")
                    2 -> report(true, "$label is already $state.")
                    else -> report(true, "$label $state.")
                }
            }
        }
    }

    /** Video / music is playing and quiet mode is on: Riya answers only when her name is said. */
    private fun quietMedia() = prefs().getBoolean("quiet_media", true) && isMediaPlaying()

    private val announceRunnable = Runnable { announceCaller() }

    private fun callText(name: String?, n: String?): String = when {
        name != null -> "$name is calling"
        !n.isNullOrBlank() -> spellNumber(n) + " is calling"
        else -> "Unknown number is calling"
    }

    private fun announceCaller() {
        if (!ringing || !running) return
        if (ringKind == 3 || ringKind == 2) return           // deciding / a stranger the call guard is handling
        val wantGuard = (guardEnabled() || prefs().getBoolean("callback_msg", true)) && !guardActive && !inCall
        if (ringKind == 0 && wantGuard) {
            val n0 = ringingNumber ?: ringNumberCache
            if (n0.isNullOrBlank() && !ringWaitedNum) {          // number often arrives with the second broadcast
                ringWaitedNum = true
                handler.removeCallbacks(announceRunnable)
                handler.postDelayed(announceRunnable, 650L)
                return
            }
            ringKind = 3
            Thread {
                val name = if (n0.isNullOrBlank() || !contactsOk()) null else (ContactCache.quickName(n0) ?: lookupContactName(n0) ?: ContactCache.slowName(this, n0))
                handler.post {
                    if (!ringing || !running) { ringKind = 0; return@post }
                    ringNameCache = name
                    if (name != null) {
                        ringKind = 1
                        scheduleBusyReply()
                        announceCallerPlain()
                    } else if (guardEnabled() && contactsOk()) {
                        ringKind = 2
                        startGuard()
                    } else {
                        ringKind = 1
                        announceCallerPlain()
                    }
                }
            }.start()
            return
        }
        announceCallerPlain()
    }

    private fun announceCallerPlain() {
        if (!ringing || !running) return
        handler.removeCallbacks(announceRunnable)
        announced = true
        val n = ringingNumber
        val hasNum = !n.isNullOrBlank()
        announcedHadNumber = hasNum
        val quick = if (hasNum) ContactCache.quickName(n!!) else null
        if (quick != null || !hasNum) {
            sayCall(callText(quick, n))           // memory lookup: speaks with no waiting at all
            scheduleRepeat()
        } else {
            val num = n!!
            // not in the memory list: ask the contacts / call log, on its own thread so nothing queues behind it
            Thread {
                val name = ContactCache.slowName(this, num)
                handler.post { if (ringing && running) { sayCall(callText(name, num)); scheduleRepeat() } }
            }.start()
        }
    }

    private fun scheduleRepeat() {
        ringRepeats++
        if (ringRepeats < 3) handler.postDelayed(announceRunnable, 8000L)
    }

    /** Lean speech path for calls: voice starts first, microphone housekeeping happens after. */
    private fun sayCall(text: String, force: Boolean = false) {
        if (silentMode && !force) return
        lastReply = text
        ChatLog.reply(this, text)
        val t = tts
        if (!ttsReady || t == null) { notifyUi(); return }
        val id = "riya_" + (++utteranceCounter)
        currentUtterance = id
        currentFollowUp = true          // "answer" / "reject" work without the name right after
        handler.removeCallbacks(speakWatchdog)
        if (guardActive) {
            try {
                t.setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build())
            } catch (_: Exception) { }
        }
        val lang = langTagOf(text)
        if (lang != "en-IN") setSpeakLang(lang) else { setSpeakLang("en-IN"); forceOfflineVoice() }   // on-phone voice: starts instantly, even with no signal
        speaking = true
        setState("speaking")
        val r = t.speak(text.replace(AppInfo.NAME, AppInfo.SPOKEN), TextToSpeech.QUEUE_FLUSH, null, id)
        if (r != TextToSpeech.SUCCESS) {
            speaking = false
            setState("listening")
            restart()
            return
        }
        handler.postDelayed(speakWatchdog, 3000L + text.length * 90L)
        ears?.pause()
        recognizer?.cancel()
        listening = false
        handler.removeCallbacks(listenWatchdog)
    }

    private fun lookupContactName(number: String): String? {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } catch (e: Exception) { null }
    }

    /** "+91 98765 43210" -> "9 8 7 6 5, 4 3 2 1 0" so the voice reads digit by digit. */
    private fun spellNumber(n: String): String {
        val digits = n.filter { it.isDigit() }
        val national = if (digits.length > 10) digits.takeLast(10) else digits
        return national.chunked(5).joinToString(", ") { it.toCharArray().joinToString(" ") }
    }

    private fun answerCall() {
        if (!ringing) { say("No call is ringing right now.", true); return }
        if (prefs().getBoolean("swipe_answer", true) && RiyaAccessibility.instance != null) { swipeCall(true); return }
        answerCallApi()
    }

    /** "Answer" / "reject" by voice: the finger swipe you would do on the call screen (right = answer, left = reject), the phone's own call API is the back-up. */
    private fun swipeCall(answer: Boolean) {
        Thread {
            val acc = RiyaAccessibility.instance
            // Realme / Google Phone / Oppo style call screens: button tap, sideways slider, round handle dragged up / down
            val steps = listOf<() -> Unit>(
                { acc?.clickCallButton(answer) },
                { acc?.swipeHorizontal(answer, 0.84f) },
                { acc?.swipeVertical(answer, 0.82f) },
                { acc?.swipeHorizontal(answer, 0.76f) },
                { acc?.swipeVertical(answer, 0.88f) },
                { acc?.swipeHorizontal(answer, 0.90f) }
            )
            var step = 0
            while (running && ringing && step < steps.size) {
                try { steps[step]() } catch (e: Throwable) { }
                step++
                try { Thread.sleep(950) } catch (e: InterruptedException) { }
            }
            if (running && ringing) handler.post { if (answer) answerCallApi() else rejectCallApi() }
        }.start()
    }

    private fun answerCallApi() {
        try {
            if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                getSystemService(TelecomManager::class.java).acceptRingingCall()
                return
            }
        } catch (e: Exception) { }
        say("Please allow phone permission in the ${AppInfo.NAME} app so I can answer calls.", true)
    }

    private fun rejectCall() {
        if (!ringing && !inCall) { say("There is no call right now.", true); return }
        if (ringing && !inCall && prefs().getBoolean("swipe_answer", true) && RiyaAccessibility.instance != null) { swipeCall(false); return }
        rejectCallApi()
    }

    private fun rejectCallApi() {
        try {
            if (Build.VERSION.SDK_INT >= 28 &&
                checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                getSystemService(TelecomManager::class.java).endCall()
                return
            }
        } catch (e: Exception) { }
        say("I could not end the call. Please allow phone permission in the ${AppInfo.NAME} app.", true)
    }

    // ---------- Call guard: strangers are screened, saved contacts get a polite message, missed calls are remembered ----------
    private var guardActive = false
    private var guardMode = ""                 // "screen" = unknown number, "busy" = saved contact you did not answer
    private var guardWaitConnect = false
    @Volatile private var guardAwait = false
    private var guardStage = 0
    private var guardNumber: String? = null
    private var guardName: String? = null
    private var guardReason = ""
    private var guardHanded = false
    private val guardText = StringBuilder()
    private var guardOldVol = -1
    private var guardOldSpeaker = false
    private var guardReceiver: BroadcastReceiver? = null
    private var guardRingtone: android.media.Ringtone? = null
    private var proxListener: android.hardware.SensorEventListener? = null
    private var ringKind = 0                   // 0 not decided, 1 saved contact, 2 stranger, 3 deciding
    private var ringWaitedNum = false
    private var ringSeen = false
    private var ringAnswered = false
    private var ringHandledByGuard = false
    private var ringNameCache: String? = null
    private var ringNumberCache: String? = null
    private var remindCount = 0
    private var lastRemindAt = 0L

    private fun ownerName() = prefs().getString("owner", "RK").orEmpty().trim().ifEmpty { "RK" }
    private fun guardEnabled() = prefs().getBoolean("call_guard", true)
    private fun contactsOk() = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    private val busyRunnable = Runnable {
        if (ringing && running && !inCall && !guardActive) { guardMode = "busy"; beginGuardCall() }
    }
    private val guardSilenceRunnable = Runnable {
        if (!guardActive || !guardAwait) return@Runnable
        if (guardText.isNotBlank()) { guardJudge(); return@Runnable }
        if (guardStage == 1) guardSpeak("Please state your name and reason for calling so I can connect you.") { guardListen(2) }
        else { guardAwait = false; guardHangup("silent", "No one spoke") }
    }
    private val guardJudgeRunnable = Runnable { guardJudge() }
    private fun setInternalCallAudio() {
        try {
            val am = getSystemService(AudioManager::class.java)
            am.isSpeakerphoneOn = false
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                am.clearCommunicationDevice()
                val earpiece = am.availableCommunicationDevices.firstOrNull {
                    it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                if (earpiece != null) am.setCommunicationDevice(earpiece)
            } else {
                @Suppress("DEPRECATION")
                am.stopBluetoothSco()
            }
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            // Keep all external & earpiece speakers silent to the owner while screening in the background
            for (st in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
                try { if (!am.isStreamMute(st)) am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0) } catch (_: Exception) { }
            }
            val minV = if (android.os.Build.VERSION.SDK_INT >= 28) am.getStreamMinVolume(AudioManager.STREAM_VOICE_CALL) else 0
            am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, minV, 0)
        } catch (e: Exception) { }
    }

    private val guardGiveUp = Runnable {
        if (!guardActive || !guardHanded) return@Runnable
        guardStopAlert()
        setInternalCallAudio()
        guardSpeak("Sorry, ${ownerName()} is not available right now. Please call back a little later. Goodbye.") { guardHangup("missed", guardReason) }
    }
    private val remindRunnable = Runnable { missedRemind(false) }

    /** A saved contact is ringing: if you have not answered after 14s (before carrier timeout), answer and tell them you are busy. */
    private fun scheduleBusyReply() {
        if (!prefs().getBoolean("callback_msg", true)) return
        handler.removeCallbacks(busyRunnable)
        handler.postDelayed(busyRunnable, 14000L)
    }

    /** A stranger is ringing: answer for the owner and ask who it is and why. */
    private fun startGuard() {
        announced = true
        guardMode = "screen"
        beginGuardCall()
    }

    private fun beginGuardCall() {
        guardNumber = ringingNumber ?: ringNumberCache
        guardName = ringNameCache
        if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED || Build.VERSION.SDK_INT < 26) {
            guardMode = ""
            if (ringKind == 2) { ringKind = 1; announceCallerPlain() }
            return
        }
        guardActive = true
        guardWaitConnect = true
        guardStage = 0
        guardHanded = false
        guardReason = ""
        guardText.setLength(0)
        ringHandledByGuard = true
        announced = true
        try { tts?.stop() } catch (e: Exception) { }
        try {
            getSystemService(TelecomManager::class.java).acceptRingingCall()
        } catch (e: Exception) { guardAbort(); return }
        handler.postDelayed({ if (guardActive && guardWaitConnect) guardAbort() }, 5000L)
    }

    private fun guardAbort() {
        guardActive = false; guardWaitConnect = false; guardMode = ""; ringHandledByGuard = false
        if (ringing) { ringKind = 1; announceCallerPlain() }
    }

    private fun setCallSpeechAudio(loudForCaller: Boolean) {
        try {
            val am = getSystemService(AudioManager::class.java)
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            if (loudForCaller) {
                // Enable speakerphone + voice call volume so phone mic couples TTS clearly to caller on devices without direct uplink injection
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    val spk = am.availableCommunicationDevices.firstOrNull {
                        it.type == android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                    }
                    if (spk != null) am.setCommunicationDevice(spk)
                }
                am.isSpeakerphoneOn = true
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, maxOf(1, (maxV * 0.85f).toInt()), 0)
            } else {
                setInternalCallAudio()
            }
        } catch (_: Exception) { }
    }

    private fun guardConnected() {
        guardWaitConnect = false
        endRing()
        enterCallMode(false)          // the on-phone ears keep listening during the call
        try {
            val am = getSystemService(AudioManager::class.java)
            guardOldSpeaker = am.isSpeakerphoneOn
            guardOldVol = am.getStreamVolume(AudioManager.STREAM_VOICE_CALL)
            setCallSpeechAudio(guardMode == "busy")
        } catch (e: Exception) { }
        try {
            tts?.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
        } catch (e: Exception) { }
        handler.postDelayed({
            if (!guardActive) return@postDelayed
            val who = ownerName()
            if (guardMode == "busy") {
                val nm = guardName?.takeIf { it.isNotBlank() }?.let { " $it" } ?: ""
                setCallSpeechAudio(true)
                guardSpeak("Hello$nm. This is ${AppInfo.NAME}, $who's assistant. $who may be busy, or due to surrounding noise the phone could not be heard. $who will definitely call you back.") {
                    guardHangup("busy", "Saved contact auto-reply")
                }
            } else {
                setCallSpeechAudio(true)
                guardSpeak("Hi, this is ${AppInfo.NAME}, $who's assistant. $who is using call screening. Please state your name and why you're calling.") {
                    setInternalCallAudio()
                    guardListen(1)
                }
            }
        }, 850L)
    }

    private fun guardSpeak(text: String, done: () -> Unit) {
        afterSpeech = { if (guardActive) { ears?.resume(); done() } }
        sayCall(text, true)
        if (!speaking) handler.postDelayed({ val h = afterSpeech; afterSpeech = null; h?.invoke() }, 400L)
    }

    private fun guardListen(stage: Int) {
        guardStage = stage
        guardAwait = true
        handler.removeCallbacks(guardSilenceRunnable)
        handler.postDelayed(guardSilenceRunnable, if (stage == 1) 9000L else 8000L)
    }

    private fun guardHeard(t: List<String>, pcm: ByteArray?) {
        if (!guardAwait || t.isEmpty()) return
        val local = t[0]
        if (pcm != null && geminiReady() && cloudQuotaOk()) {
            val key = geminiKey()
            Thread {
                val txt = try { GeminiBrain.transcribe(key, VoskEars.wav(pcm), "", 3000L) } catch (e: Throwable) { null }
                handler.post { guardAdd(txt ?: local) }
            }.start()
        } else guardAdd(local)
    }

    private fun guardAdd(s: String) {
        if (!guardActive || !guardAwait) return
        val c = s.replace(Regex("[.,!?;:\"]"), " ").replace(Regex("\\s+"), " ").trim()
        if (c.isEmpty()) return
        if (guardText.isNotEmpty()) guardText.append(' ')
        guardText.append(c.lowercase())
        handler.removeCallbacks(guardSilenceRunnable)
        handler.removeCallbacks(guardJudgeRunnable)
        handler.postDelayed(guardJudgeRunnable, 1800L)      // wait a moment for the rest of what they say
    }

    private fun guardJudge() {
        if (!guardActive || !guardAwait) return
        guardAwait = false
        handler.removeCallbacks(guardSilenceRunnable)
        handler.removeCallbacks(guardJudgeRunnable)
        val said = guardText.toString()
        val words = said.split(" ").count { it.isNotEmpty() }
        val local = CallJudge.local(said)
        if (words < 3 && guardStage == 1 && local == CallJudge.Kind.HUMAN) {      // maybe only "hello": ask once more
            guardText.setLength(0)
            guardSpeak("Please tell me your name and the reason for your call.") { guardListen(2) }
            return
        }
        val key = geminiKey()
        val online = geminiReady()
        Thread {
            val verdict = if (online) CallJudge.online(key, ownerName(), said) else null
            handler.post {
                if (!guardActive) return@post
                guardDecide(verdict?.first ?: local, verdict?.second ?: "", said, words)
            }
        }.start()
    }

    private fun guardDecide(kind: CallJudge.Kind, why: String, said: String, words: Int) {
        val reason = why.ifEmpty { said.take(100) }
        when {
            kind == CallJudge.Kind.SPAM ->
                guardSpeak("Sorry, we are not interested. Please remove this number from your list. Goodbye.") { guardHangup("spam", reason) }
            kind == CallJudge.Kind.BOT -> guardHangup("bot", reason)
            words < 3 -> guardSpeak("I could not understand you. Please call again later. Goodbye.") { guardHangup("unclear", said) }
            else -> guardHandOff(reason)
        }
    }

    /** A real person with a real reason: tell them to hold, ring the owner, and give up politely after 35 seconds. */
    private fun guardHandOff(reason: String) {
        guardHanded = true
        guardReason = reason
        setInternalCallAudio()
        guardSpeak("Thank you. Please hold while I connect you.") {
            try {
                val am = getSystemService(AudioManager::class.java)
                am.isSpeakerphoneOn = false
                for (st in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
                    try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) { }
                }
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_VOICE_CALL)
                val restoreV = if (guardOldVol > 0) guardOldVol else maxOf(1, (maxV * 0.75f).toInt())
                am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, restoreV, 0)
            } catch (_: Exception) { }
            guardAlertOwner(reason)
            handler.postDelayed(guardGiveUp, 35000L)
        }
    }

    private fun guardAlertOwner(reason: String) {
        val who = guardName ?: guardNumber ?: "Unknown Caller"
        val transcript = guardText.toString().trim().ifEmpty { reason.ifEmpty { "Caller stated a reason" } }
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("riya_guard", "${AppInfo.NAME} Call Screening", NotificationManager.IMPORTANCE_HIGH))
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    val act = i?.action ?: ""
                    handler.post {
                        if (act == "com.rama.riya.GUARD_DECLINE") {
                            guardSpeak("Sorry, ${ownerName()} is unavailable right now. Goodbye.") {
                                guardHangup("declined", guardReason)
                            }
                        } else {
                            guardTaken()
                        }
                    }
                }
            }
            guardReceiver = r
            val f = IntentFilter().apply {
                addAction("com.rama.riya.GUARD_TAKE")
                addAction("com.rama.riya.GUARD_DECLINE")
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(r, f)
            val piTake = android.app.PendingIntent.getBroadcast(this, 7711, Intent("com.rama.riya.GUARD_TAKE").setPackage(packageName),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val piDecline = android.app.PendingIntent.getBroadcast(this, 7712, Intent("com.rama.riya.GUARD_DECLINE").setPackage(packageName),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            val n = Notification.Builder(this, "riya_guard")
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Screened Call: $who")
                .setContentText("\u201C$transcript\u201D")
                .setStyle(Notification.BigTextStyle().bigText("Caller says: \u201C$transcript\u201D"))
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setAutoCancel(true)
                .addAction(Notification.Action.Builder(null, "Accept", piTake).build())
                .addAction(Notification.Action.Builder(null, "Decline", piDecline).build())
                .build()
            nm.notify(7711, n)
        } catch (e: Exception) { }
        try {
            val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
            val rt = android.media.RingtoneManager.getRingtone(this, uri)
            rt.audioAttributes = android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
            if (Build.VERSION.SDK_INT >= 28) rt.isLooping = true
            rt.play()
            guardRingtone = rt
        } catch (e: Exception) { }
        try { vib?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 400, 700, 400, 700, 400, 700), -1)) } catch (e: Exception) { }
        try {
            // phone lifted to the ear = you are taking the call
            val sm = getSystemService(android.hardware.SensorManager::class.java)
            val prox = sm.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY)
            if (prox != null) {
                val l = object : android.hardware.SensorEventListener {
                    override fun onSensorChanged(e: android.hardware.SensorEvent) {
                        if (e.values[0] < prox.maximumRange && e.values[0] < 5f) handler.post { guardTaken() }
                    }
                    override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {}
                }
                proxListener = l
                sm.registerListener(l, prox, android.hardware.SensorManager.SENSOR_DELAY_NORMAL)
            }
        } catch (e: Exception) { }
    }

    private fun guardStopAlert() {
        try { guardRingtone?.stop() } catch (e: Exception) { }
        guardRingtone = null
        try { vib?.cancel() } catch (e: Exception) { }
        try { getSystemService(NotificationManager::class.java).cancel(7711) } catch (e: Exception) { }
        try { guardReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
        guardReceiver = null
        try { proxListener?.let { getSystemService(android.hardware.SensorManager::class.java).unregisterListener(it) } } catch (e: Exception) { }
        proxListener = null
    }

    /** You picked it up (tapped Take call, or lifted the phone to your ear): the call guard goes quiet and leaves the line to you. */
    private fun guardTaken() {
        if (!guardActive || !guardHanded) return
        handler.removeCallbacks(guardGiveUp)
        guardStopAlert()
        MissedCalls.add(this, guardName, guardNumber, "answered", guardReason)
        guardActive = false
        guardMode = ""
        guardHanded = false
        guardAudioRestore()
    }

    private fun guardAudioRestore() {
        try {
            val am = getSystemService(AudioManager::class.java)
            for (st in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
                try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) { }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                try { am.clearCommunicationDevice() } catch (_: Exception) { }
            }
            am.mode = AudioManager.MODE_NORMAL
            am.isSpeakerphoneOn = guardOldSpeaker
            if (guardOldVol >= 0) am.setStreamVolume(AudioManager.STREAM_VOICE_CALL, guardOldVol, 0)
        } catch (e: Exception) { }
        guardOldVol = -1
        try {
            tts?.setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build())
        } catch (e: Exception) { }
    }

    private fun guardCleanup() {
        guardAwait = false
        handler.removeCallbacks(guardSilenceRunnable)
        handler.removeCallbacks(guardJudgeRunnable)
        handler.removeCallbacks(guardGiveUp)
        guardStopAlert()
        guardAudioRestore()
    }

    private fun guardHangup(type: String, reason: String) {
        if (!guardActive) return
        guardCleanup()
        try { if (Build.VERSION.SDK_INT >= 28) getSystemService(TelecomManager::class.java).endCall() } catch (e: Exception) { }
        MissedCalls.add(this, guardName, guardNumber, type, reason)
        guardActive = false
        guardMode = ""
        guardHanded = false
        if (type == "busy" || type == "missed") { postMissedCallNotification(guardName, guardNumber, type, reason); noteMissed() }
    }

    /** The caller put the phone down while the guard was talking. */
    private fun guardCallEnded() {
        val handed = guardHanded
        guardCleanup()
        if (handed) { MissedCalls.add(this, guardName, guardNumber, "missed", guardReason); postMissedCallNotification(guardName, guardNumber, "missed", guardReason); noteMissed() }
        else if (guardMode == "busy") { MissedCalls.add(this, guardName, guardNumber, "busy", ""); postMissedCallNotification(guardName, guardNumber, "busy", ""); noteMissed() }
        else MissedCalls.add(this, guardName, guardNumber, "hungup", guardText.toString().take(100))
        guardActive = false
        guardMode = ""
        guardHanded = false
    }

    // ---------- Missed calls: remembered, notified immediately, and reminded until you have seen them ----------
    private fun postMissedCallNotification(name: String?, number: String?, type: String, reason: String) {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel("riya_missed", "${AppInfo.NAME} Missed Call Alerts", NotificationManager.IMPORTANCE_HIGH)
            )
            val who = name?.takeIf { it.isNotBlank() } ?: number?.takeIf { it.isNotBlank() } ?: "Unknown Number"
            val detail = when {
                type == "busy" -> "Saved contact called — ${AppInfo.NAME} told them you are busy and will call back."
                type == "missed" && reason.isNotBlank() -> "Screened caller: “$reason”"
                else -> "You missed a call from $who."
            }
            val openIntent = Intent(this, HistoryActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = android.app.PendingIntent.getActivity(
                this, 8810, openIntent,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = Notification.Builder(this, "riya_missed")
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Missed Call: $who")
                .setContentText(detail)
                .setStyle(Notification.BigTextStyle().bigText(detail))
                .setCategory(Notification.CATEGORY_MISSED_CALL)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify((System.currentTimeMillis() % 100000).toInt() + 9000, n)
        } catch (_: Exception) { }
    }

    private fun recordMissed() {
        val n = ringNumberCache
        val nm = ringNameCache ?: n?.let { ContactCache.quickName(it) ?: lookupContactName(it) }
        MissedCalls.add(this, nm, n, "plain", "")
        postMissedCallNotification(nm, n, "plain", "")
        noteMissed()
    }

    private fun noteMissed() {
        remindCount = 0
        handler.removeCallbacks(remindRunnable)
        handler.postDelayed(remindRunnable, 6000L)
    }

    private fun callerLabel(m: MissedCalls.Item): String {
        val base = m.name ?: m.number?.let { "an unknown number ending " + it.filter { c -> c.isDigit() }.takeLast(4).toCharArray().joinToString(" ") } ?: "an unknown number"
        return if (m.type == "missed" && m.reason.isNotBlank()) base + ", about " + m.reason.take(60) else base
    }

    private fun missedText(): String? {
        val list = MissedCalls.pending(this)
        if (list.isEmpty()) return null
        val names = list.takeLast(4).map { callerLabel(it) }
        val who = if (names.size == 1) names[0] else names.dropLast(1).joinToString(", ") + " and " + names.last()
        val n = list.size
        return "${ownerName()}, you have $n missed call" + (if (n > 1) "s" else "") + ". From $who."
    }

    private fun missedRemind(fromUnlock: Boolean) {
        val txt = missedText() ?: return
        val now = System.currentTimeMillis()
        val interactive = try { getSystemService(PowerManager::class.java).isInteractive } catch (e: Exception) { true }
        val busy = !running || inCall || ringing || speaking || thinking || liveOn || silentMode || guardActive
        if (busy || (!fromUnlock && !interactive)) {
            if (!fromUnlock) { handler.removeCallbacks(remindRunnable); handler.postDelayed(remindRunnable, 120000L) }
            return
        }
        if (fromUnlock && now - lastRemindAt < 120000L) return
        if (!fromUnlock && remindCount >= 6) return
        lastRemindAt = now
        remindCount++
        say("$txt Say clear missed calls when you have seen them.")
        if (!fromUnlock) { handler.removeCallbacks(remindRunnable); handler.postDelayed(remindRunnable, 10 * 60000L) }
    }

    private fun readMissed() {
        val txt = missedText()
        val spam = MissedCalls.all(this).count { (it.type == "spam" || it.type == "bot") && System.currentTimeMillis() - it.time < 86400000L }
        val extra = if (spam > 0) " I also blocked $spam spam call" + (if (spam > 1) "s" else "") + " today." else ""
        say((txt ?: "You have no missed calls.") + extra, true)
    }

    // ---------- Offline hearing (Vosk) ----------

    private var voskRetries = 0

    // ---------- Voice Match: answer only to the enrolled voice ----------
    @Volatile private var enrolling = false
    private val enrollVecs = ArrayList<FloatArray>()
    /** 14 phrases that cover the wake name, short and long commands, numbers and Indian-English style. The first 6 are the "Quick" set. */
    private val enrollPrompts: List<String> get() = listOf(
        "Hey Riya",
        "Hey $assistantName",
        "Open the camera",
        "Play some music",
        "Hey Riya, what's the time",
        "Stop the music",
        "Hey $assistantName, call mom",
        "Next song please",
        "Set an alarm for six thirty",
        "Hey Riya, open WhatsApp",
        "Turn the volume up",
        "What is the weather today",
        "Lock the phone",
        "Hey Riya, I am here"
    )
    /** One coaching line per phrase: includes 150 cm far-field calibration so distant calls respond instantly. */
    private val enrollTips = listOf(
        "Normal voice, arm\u2019s length.",
        "Normal voice.",
        "A little softer, like in a quiet room.",
        "Normal voice.",
        "150 cm Far-Field: step back ~1.5 meters and call clearly.",
        "A little louder, like a busy room.",
        "Normal voice, a bit faster.",
        "Hold the phone at arm\u2019s length.",
        "Slowly and clearly.",
        "150 cm Far-Field: speak from across the desk (~1.5 m).",
        "A little louder.",
        "Relaxed, like talking to a friend.",
        "Softly, like at night.",
        "150 cm Far-Field: final check from 1.5 meters."
    )
    @Volatile private var testing = false
    private var enrollBase = 0          // samples that already existed when "improve" was started
    private var enrollNeed = 14
    private var enrollTries = 0
    private var wordTries = 0

    private fun voicePrint(): FloatArray? {
        val s = prefs().getString("voice_print", "").orEmpty()
        if (s.isBlank()) return null
        return try { s.split(",").map { it.toFloat() }.toFloatArray() } catch (e: Exception) { null }
    }

    private fun voiceLockOn() = prefs().getBoolean("voice_lock", false) && voicePrint() != null
    /** Online first: Google speech whenever it can work (also on a weak signal). On-phone ears only where Google cannot hear at all (no internet, call, screen off / locked, video playing) or Voice Lock needs them, so no feature is lost. */
    private fun onlineFirst() = prefs().getBoolean("online_only", true)
    private fun headsetBluetooth(): Boolean = try {
        getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
            it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            it.type == android.media.AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == android.media.AudioDeviceInfo.TYPE_HEARING_AID }
    } catch (e: Exception) { false }

    private fun earbudsQuiet() = prefs().getBoolean("earbud_clear", true) && !prefs().getBoolean("earbud_mic", false) && headsetBluetooth()

    private fun wantVosk(): Boolean {
        if (cloudEarsAvailable()) return true       // phone-mic ears + Google (Gemini) text: no ding, no audio-focus grab, no earbud call mode
        // Voice Match keeps Google (online) hearing unless "strict" is switched on; it still checks your voice wherever the
        // on-phone ears run (screen off / locked, video playing, no internet). Earbuds: Google's recogniser opens the earbuds'
        // call channel and the music turns quiet, so the phone mic (on-phone ears) is used while Bluetooth earbuds are connected.
        if (prefs().getBoolean("offline_ears", false) || (voiceLockOn() && prefs().getBoolean("voice_strict", false)) || earbudsQuiet()) return true
        val lvl = NetQuality.level(this)
        // online first: only "no internet" forces on-phone ears; with the switch off, a weak signal does too (old behaviour)
        return if (onlineFirst()) lvl == NetQuality.Level.NONE else lvl != NetQuality.Level.GOOD
    }

    private fun cosDist(a: FloatArray, b: FloatArray): Double {
        var d = 0.0; var na = 0.0; var nb = 0.0
        for (i in 0 until minOf(a.size, b.size)) { d += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i] }
        if (na == 0.0 || nb == 0.0) return 1.0
        return 1.0 - d / (Math.sqrt(na) * Math.sqrt(nb))
    }

    private fun voiceSamples(): List<FloatArray> {
        val raw = prefs().getString("voice_prints", "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return try { raw.split(";").filter { it.isNotBlank() }.map { l -> l.split(",").map { it.toFloat() }.toFloatArray() } } catch (e: Exception) { emptyList() }
    }

    private fun voiceThreshold(frames: Int): Double {
        val base = prefs().getFloat("voice_thresh", 0.5f).toDouble()
        val sens = when (prefs().getInt("voice_sens", 2)) { 0 -> -0.05; 2 -> 0.22; else -> 0.12 }   // strict / balanced / far-field
        return (base + sens + (if (frames < 60) 0.15 else 0.0)).coerceAtMost(0.9)
    }

    private fun voiceDistance(sp: FloatArray, print: FloatArray): Double {
        var d = cosDist(sp, print)
        for (v in voiceSamples()) d = minOf(d, cosDist(sp, v))     // close to the average OR to any one training sentence
        return d
    }

    private fun isMyVoice(sp: FloatArray?, frames: Int, nameSaid: Boolean = false): Boolean {
        val print = voicePrint() ?: return true
        if (sp == null) {
            if (nameSaid) return true          // very short command with her name: no voice print could be made, do not ignore you
            lastHint = "Voice not clear enough, ignored. Say her name first, or speak a little longer or closer."
            notifyUi(); tick(60); handler.postDelayed({ tick(60) }, 150L)
            return false
        }
        val thr = voiceThreshold(frames)
        val d = voiceDistance(sp, print)
        if (d <= thr || (nameSaid && d <= thr + 0.12)) { lastHint = ""; return true }   // she is called by name: be a little more forgiving
        tick(60); handler.postDelayed({ tick(60) }, 150L)         // two buzzes: heard you, but the voice did not match
        lastHint = "Not your voice, ignored (match " + String.format(Locale.US, "%.2f", d) + ", needs " + String.format(Locale.US, "%.2f", thr) + " or less). Set Match strictness to Relaxed or train again."
        notifyUi()
        return false
    }

    /** Called by the Voice Match screen (and by the service itself after a restart): start | append | test | cancel. */
    fun trainCommand(cmd: String) {
        handler.post {
            when (cmd) {
                "start" -> startEnroll(false, 14)
                "quick" -> startEnroll(false, 6)
                "append" -> startEnroll(true, 6)
                "test" -> startTest()
                else -> cancelTrain()
            }
        }
    }

    /** true when the microphone is already running with the voice model, so training can start at once. */
    fun canTrain(): Boolean = running && ears?.speakerReady == true

    private fun trainFail(msg: String) {
        prefs().edit().putBoolean("voice_enroll", false).apply()
        enrolling = false; testing = false
        VoiceTrain.phase = VoiceTrain.ERROR
        VoiceTrain.message = msg
        VoiceTrain.changed()
        if (!VoiceTrain.uiOpen) say(msg)
    }

    private fun cancelTrain() {
        if (enrolling || testing) { enrolling = false; testing = false; enrollVecs.clear() }
        prefs().edit().putBoolean("voice_enroll", false).apply()
        VoiceTrain.pending = null
        VoiceTrain.phase = VoiceTrain.IDLE
        VoiceTrain.changed()
    }

    private fun startEnroll(append: Boolean, count: Int) {
        if (ears?.speakerReady != true) { trainFail("Voice training is not available in this build. The voice model is missing."); return }
        enrolling = true
        testing = false
        enrollVecs.clear()
        enrollTries = 0
        wordTries = 0
        enrollBase = 0
        if (append) {
            val old = voiceSamples()
            enrollVecs.addAll(old)
            enrollBase = old.size
        }
        enrollNeed = if (append && enrollBase > 0) count else minOf(count, enrollPrompts.size)
        VoiceTrain.total = enrollNeed
        VoiceTrain.step = 0
        VoiceTrain.heard = ""
        showTrainPrompt("Say the phrase.")
        if (!VoiceTrain.uiOpen) say("Voice training. Say " + enrollNeed + " short phrases. First: " + VoiceTrain.prompt)
    }

    private fun showTrainPrompt(msg: String) {
        val idx = (enrollVecs.size - enrollBase + (if (enrollBase > 0) enrollBase else 0)) % enrollPrompts.size
        VoiceTrain.prompt = enrollPrompts[idx]
        VoiceTrain.tip = enrollTips[idx % enrollTips.size]
        VoiceTrain.step = enrollVecs.size - enrollBase
        VoiceTrain.message = msg
        VoiceTrain.phase = VoiceTrain.LISTEN
        VoiceTrain.changed()
    }

    private fun startTest() {
        if (ears?.speakerReady != true) { trainFail("The voice model is missing in this build."); return }
        if (voicePrint() == null) { trainFail("Train your voice first."); return }
        enrolling = true
        testing = true
        VoiceTrain.heard = ""
        VoiceTrain.score = 0
        VoiceTrain.prompt = "Say anything"
        VoiceTrain.message = "Speak a full sentence. Then ask a friend to try."
        VoiceTrain.phase = VoiceTrain.TEST
        VoiceTrain.changed()
    }

    private fun testSample(text: String, sp: FloatArray?, frames: Int) {
        lastHeard = text
        notifyUi()
        VoiceTrain.heard = text
        val print = voicePrint()
        if (sp == null || print == null || frames < 30) {
            VoiceTrain.score = 0
            VoiceTrain.phase = VoiceTrain.TEST_NO
            VoiceTrain.message = "Too short to tell. Say a longer sentence."
            VoiceTrain.changed()
            return
        }
        val d = voiceDistance(sp, print)
        val thr = voiceThreshold(frames)
        VoiceTrain.score = (100.0 * (1.0 - d / (2.0 * thr))).toInt().coerceIn(0, 100)
        val ok = d <= thr
        VoiceTrain.phase = if (ok) VoiceTrain.TEST_YES else VoiceTrain.TEST_NO
        VoiceTrain.message = if (ok) "That is your voice." else "That is not your voice."
        tick(if (ok) 25 else 60)
        VoiceTrain.changed()
    }

    private fun normalizedMean(list: List<FloatArray>): FloatArray {
        val n = list[0].size
        val mean = FloatArray(n)
        for (v in list) {
            var len = 0.0
            for (x in v) len += x * x
            val l = Math.sqrt(len).toFloat().coerceAtLeast(1e-6f)
            for (i in 0 until minOf(n, v.size)) { mean[i] = mean[i] + v[i] / l }
        }
        val count = list.size.toFloat()
        for (i in 0 until n) { mean[i] = mean[i] / count }
        return mean
    }

    private fun words(t: String): List<String> =
        t.lowercase().replace(rx("[^a-z0-9' ]"), " ").split(rx("\\s+")).filter { it.isNotEmpty() }

    private fun trainReject(msg: String) {
        VoiceTrain.phase = VoiceTrain.RETRY
        VoiceTrain.message = msg
        VoiceTrain.changed()
        tick(60)
        if (!VoiceTrain.uiOpen) say(msg + " " + VoiceTrain.prompt)
        // go back to waiting for the phrase after a moment so the screen can show the message
        handler.postDelayed({ if (enrolling && !testing && VoiceTrain.phase == VoiceTrain.RETRY) { VoiceTrain.phase = VoiceTrain.LISTEN; VoiceTrain.changed() } }, 1400L)
    }

    private fun enrollSample(text: String, sp: FloatArray?, frames: Int) {
        lastHeard = text
        notifyUi()
        VoiceTrain.heard = text
        val heardWords = words(text)
        if (sp == null || frames < 22 || heardWords.isEmpty()) {
            enrollTries++
            trainReject("I did not catch that. Speak a little louder and closer.")
            return
        }
        // 1) did you say the phrase? (lenient: the offline recogniser may mishear accents; after 2 misses we accept the voice anyway)
        val want = words(VoiceTrain.prompt)
        val said = want.any { it in heardWords } || wakeRegex.containsMatchIn(text.lowercase()) && want.any { wakeRegex.containsMatchIn(it) }
        if (!said && wordTries < 2) {
            wordTries++
            trainReject("I heard \u201c" + text + "\u201d. Please say the phrase shown.")
            return
        }
        // 2) is it the same voice as the earlier phrases? (catches somebody else talking during training)
        val mine = enrollVecs.size - enrollBase
        if (mine >= 2 && enrollTries < 3) {
            val d = cosDist(sp, normalizedMean(enrollVecs.takeLast(mine)))
            if (d > 0.75) {
                enrollTries++
                trainReject("That did not sound like the same voice. Only you should speak.")
                return
            }
        }
        enrollTries = 0
        wordTries = 0
        enrollVecs.add(sp)
        val done = enrollVecs.size - enrollBase
        VoiceTrain.step = done
        if (done < enrollNeed) {
            VoiceTrain.phase = VoiceTrain.GOOD
            VoiceTrain.message = "Got it"
            VoiceTrain.changed()
            tick(20)
            handler.postDelayed({
                if (enrolling && !testing) showTrainPrompt("Say the phrase.")
            }, 650L)
            return
        }
        while (enrollVecs.size > 24) enrollVecs.removeAt(0)
        val mean = normalizedMean(enrollVecs)
        var worst = 0.0
        for (v in enrollVecs) worst = maxOf(worst, cosDist(v, mean))
        val thr = (worst + 0.30).coerceIn(0.50, 0.75)      // short phrases vary more, so a little wider
        prefs().edit().putString("voice_prints", enrollVecs.joinToString(";") { v -> v.joinToString(",") }).putString("voice_print", mean.joinToString(","))
            .putFloat("voice_thresh", thr.toFloat())
            .putBoolean("voice_lock", true).putBoolean("voice_enroll", false).apply()
        enrolling = false
        // voice print quality: how tightly all samples cluster (tight = reliable), 0..100
        var avg = 0.0
        for (v in enrollVecs) avg += cosDist(v, mean)
        avg /= enrollVecs.size.toDouble()
        val quality = (100.0 * (1.0 - avg / 0.55)).toInt().coerceIn(20, 99)
        prefs().edit().putInt("voice_quality", quality).putLong("voice_trained_at", System.currentTimeMillis()).apply()
        VoiceTrain.score = quality
        VoiceTrain.phase = VoiceTrain.DONE
        VoiceTrain.message = "$assistantName will now answer only to your voice."
        VoiceTrain.changed()
        tick(40)
        if (!VoiceTrain.uiOpen) say("Done. From now on I will answer only to your voice.", true)
    }

    // ---------- Google online hearing: the phone's own mic (silent) + Google Gemini speech-to-text ----------
    // Google's own listener plays a ding, takes the speaker away from music / videos and switches earbuds to call quality.
    // So the phone mic records you itself and the finished sentence is sent to Google (Gemini) as audio. The on-phone
    // recogniser only finds where a sentence starts and ends and is the fallback when there is no internet.
    private fun cloudEarsAvailable() = prefs().getBoolean("cloud_ears", true) && geminiKey().isNotEmpty()
    @Volatile private var cloudBusy = false
    private val cloudCalls = java.util.ArrayDeque<Long>()

    private fun cloudQuotaOk(): Boolean {
        val now = System.currentTimeMillis()
        while (cloudCalls.isNotEmpty() && now - cloudCalls.first() > 60000L) cloudCalls.removeFirst()
        if (cloudCalls.size >= 60) return false
        cloudCalls.addLast(now)
        return true
    }

    private fun deliverHeard(t: List<String>, pcm: ByteArray?) {
        fun direct() { lastHeard = t[0]; notifyUi(); logUser(t[0]); handleSpeech(t) }
        val quick = isStopPhrase(t) || t.any { mediaRe.matches(fixMediaWord(it.lowercase().trim(' ', '.', ','))) }
        val namedHere = t.any { wakeRegex.containsMatchIn(it) }
        // only "Hey Riya" / "Hey <name>" with nothing after it: answer at once, no round trip to the online transcriber
        val bareWake = namedHere && t.any {
            wakeRegex.containsMatchIn(it) &&
                it.replace(wakeRegex, " ").replace(rx("\\b(hey|hay|hi|hello|ok|okay)\\b"), " ").trim(' ', '.', ',', '!', '?').isEmpty()
        }
        // "Hey <name>" first; after that she is in a conversation for a few seconds and no name is needed. Anything else
        // (talk, TV, noise) is not sent to Google at all and gets no answer.
        val inChat = System.currentTimeMillis() < conversationUntil || dictating || enrolling || pendingContacts != null || pendingFreeText != null
        // Use Gemini STT even when wake word was partially clipped by local Vosk so Gemini catches the exact wake word + command
        if (bareWake || !cloudEarsAvailable() || pcm == null || cloudBusy || quick || !isOnline() ||
            (isMediaPlaying() && !namedHere) || !cloudQuotaOk()) { direct(); return }
        cloudBusy = true
        lastHeard = t[0]; notifyUi()
        val key = geminiKey()
        val me = prefs().getString("name", AppInfo.NAME) ?: AppInfo.NAME
        Thread {
            val hints = try {
                val apps = appCache.take(25).joinToString(", ") { it.label }
                val contacts = contactNames().take(45).joinToString(", ")
                listOf("Hey Riya", me, contacts, apps).filter { it.isNotBlank() }.joinToString(", ")
            } catch (e: Throwable) { "Hey Riya, " + me }
            val txt = try { GeminiBrain.transcribe(key, VoskEars.wav(pcm), hints, 3400L) } catch (e: Throwable) { null }
            handler.post {
                cloudBusy = false
                if (!running) return@post
                val clean = txt?.replace(Regex("[.,!?;:\"\u201C\u201D]"), " ")?.replace(Regex("\\s+"), " ")?.trim()
                when {
                    clean == null -> direct()                        // Google not reachable in time: use the on-phone words
                    clean.isEmpty() -> { if (namedHere) direct() }   // Google heard no speech: noise or a video, not a command
                    else -> { val g = clean.lowercase(); lastHeard = g; notifyUi(); logUser(g); handleSpeech(listOf(g)) }
                }
            }
        }.start()
    }

    private fun startOfflineEars() {
        if (liveOn) return
        val model = prefs().getString("vosk_model", "en-in") ?: "en-in"
        ears?.stop()
        ears = null
        lastError = ""
        notifyUi()
        val e = VoskEars(
            this, model,
            onReady = {
                handler.post {
                    if (!running) return@post
                    voskRetries = 0
                    lastError = ""
                    notifyUi()
                    startListening()
                    val pend = VoiceTrain.pending
                    if (pend != null) { VoiceTrain.pending = null; handler.postDelayed({ if (running) trainCommand(pend) }, 1000L) }
                    else if (prefs().getBoolean("voice_enroll", false)) handler.postDelayed({ if (running) trainCommand("start") }, 4000L)
                    else if (voiceLockOn() && ears?.speakerReady != true) {
                        lastError = "Voice Match model is missing in this build, so voice lock is not active."
                        notifyUi()
                    }
                }
            },
            onPartial = { p ->
                handler.post {
                    if (running && !speaking && !thinking && isHumanVoiceUtterance(p)) {
                        lastHeard = p
                        notifyUi()
                        if (!typing && !enrolling && !inCall && !isMediaPlaying() && wakeRegex.containsMatchIn(p)) {
                            val t = System.currentTimeMillis()
                            silentMode = false
                            conversationUntil = t + 9000L
                            val tailNow = p.replace(wakeRegex, " ")
                                .replace(rx("""\b(hey|hay|hi|hello|ok|okay)\b""", RegexOption.IGNORE_CASE), " ")
                                .trim(' ', '.', ',', '!', '?')
                            if (tailNow.isNotEmpty()) cancelWakeAck()
                            if (t - wakeTickAt > 500L) {
                                wakeTickAt = t
                                tick(18)
                                showVoiceUi()
                                if (tailNow.isEmpty()) wakeAckSoon()
                            }
                        }
                        partialMediaHit(p)
                    }
                }
            },
            onText = { t ->
                val sp = ears?.lastSpk
                val fr = ears?.lastSpkFrames ?: 0
                val pcm = ears?.lastPcm
                handler.post {
                    if (guardActive) { if (!speaking) guardHeard(t, pcm); return@post }      // the caller is talking to the call guard
                    if (running && thinking && !speaking && isStopPhrase(t) && System.currentTimeMillis() - lastChunkAt < 15000L) { interruptSpeech(); return@post }
                    if (running && thinking && !speaking && System.currentTimeMillis() - lastChunkAt > 15000L && !enrolling && t.any { wakeRegex.containsMatchIn(it) || mediaRe.matches(fixMediaWord(it.trim(' ', '.', ','))) }) {
                        aiSeq++                                  // she was busy: drop that answer, listen to the new call
                        thinking = false
                        setState("listening")
                    }
                    if (running && !speaking && !thinking) {
                        try {
                            if (enrolling) { if (testing) testSample(t[0], sp, fr) else enrollSample(t[0], sp, fr); return@post }
                            if (voiceLockOn() && ears?.speakerReady == true && !isMyVoice(sp, fr, t.any { wakeRegex.containsMatchIn(it) })) return@post
                            deliverHeard(t, pcm)
                        } catch (err: Throwable) {
                            lastError = "Voice error: " + (err.message ?: err.javaClass.simpleName)
                            notifyUi()
                        }
                    }
                }
            },
            onFail = { msg ->
                handler.post {
                    if (!running) return@post
                    // Locked / screen off: Google speech is silent there, so NEVER give up on the offline ears; keep reopening the mic
                    val screenDark = isPhoneLocked() || !(try { getSystemService(PowerManager::class.java).isInteractive } catch (e: Exception) { true })
                    if (screenDark || voiceLockOn()) {
                        voskRetries++
                        ears?.stop()
                        ears = null
                        handler.postDelayed({ if (running && useVosk) startOfflineEars() }, minOf(400L * voskRetries, 3000L))
                        return@post
                    }
                    lastError = "Offline hearing failed ($msg). Using the Google recogniser instead."
                    useVosk = false
                    engineInfo = "Hearing: Google speech"
                    ears?.stop()
                    ears = null
                    notifyUi()
                    startListening()
                }
            }
        )
        e.looksComplete = { p -> val m = wakeRegex.find(p); m != null && p.substring(m.range.last + 1).trim().isNotEmpty() }
        // A pause in the middle of a sentence must not cut it ("open paytm ... send 500 ... to vinod"):
        // wait long when the sentence is clearly half said, short when it is a finished command like "next one".
        e.pauseFor = { p ->
            val m = wakeRegex.find(p)
            val tail = (if (m != null) p.substring(m.range.last + 1) else p).trim(' ', '.', ',')
            when {
                tail.isEmpty() -> 260L
                SpeechFixer.dangling(SpeechFixer.fix(tail)) -> 1150L
                mediaRe.matches(fixMediaWord(tail)) -> 180L
                m != null -> 380L
                else -> 480L
            }
        }
        e.onStopWord = { handler.post { tick(25); if (StopWords.sawSilent) enterSilent() else interruptSpeech() } }
        e.onMediaWord = { hit -> handler.post { mediaGuardHit(hit) } }
        e.onLevel = { v -> level = maxOf(level, v) }
        e.wantSpeaker = voiceLockOn() || prefs().getBoolean("voice_enroll", false) || VoiceTrain.pending != null
        ears = e
        e.start()
    }

    // The speech recogniser plays a "ding" each time it starts listening. Mute the system and
    // notification streams while Riya runs (restored when Riya stops).
    private val mutedStreams = ArrayList<Int>()

    /**
     * OFF by default now: muting the notification / system streams made the whole phone quieter while Dhawni was
     * running (message tones, touch sounds ...) and left them muted if the app was killed. Switch on with the
     * "mute_beeps" preference only if you want the old behaviour (hides Google's listening ding).
     * Anything an earlier run left muted is restored here.
     */
    private fun muteBeeps() {
        val am = getSystemService(AudioManager::class.java)
        val sp = prefs()
        if (sp.getBoolean("beeps_muted", false)) {          // a previous run died while the streams were muted: give the sound back
            for (st in intArrayOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_MUSIC)) {
                try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (e: Exception) { }
            }
            sp.edit().putBoolean("beeps_muted", false).apply()
        }
        if (!sp.getBoolean("mute_beeps", false)) return
        for (st in intArrayOf(AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)) {
            try {
                if (!am.isStreamMute(st)) {
                    am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0)
                    mutedStreams.add(st)
                    sp.edit().putBoolean("beeps_muted", true).apply()
                }
            } catch (e: Exception) { /* needs Do Not Disturb access on some phones */ }
        }
    }

    private val dingRestore = Runnable { unmuteBeeps() }

    /**
     * Google's recogniser plays a "ding" every time it starts listening, and it restarts every few seconds.
     * Mute the notification / system streams for half a second around each start, then give them back at once.
     */
    private fun quietDing(ms: Long = 900L) {
        if (!prefs().getBoolean("silent_mic", true)) return
        try {
            val am = getSystemService(AudioManager::class.java)
            val list = ArrayList<Int>()
            list.add(AudioManager.STREAM_NOTIFICATION)
            list.add(AudioManager.STREAM_SYSTEM)
            // On many phones the recogniser's start / stop "ding" plays on the MEDIA stream. Google ears run only while nothing
            // is playing (a video or song switches her to the on-phone ears), so muting it for a moment cuts no music.
            if (!am.isMusicActive) list.add(AudioManager.STREAM_MUSIC)
            // earbuds: the ding is played on the Bluetooth-headset (SCO) stream, which is stream 6; also the call stream
            if (!inCall) { list.add(6); list.add(AudioManager.STREAM_VOICE_CALL) }
            for (st in list) {
                try {
                    if (!am.isStreamMute(st) && !mutedStreams.contains(st)) {
                        am.adjustStreamVolume(st, AudioManager.ADJUST_MUTE, 0)
                        mutedStreams.add(st)
                    }
                } catch (e: Exception) { /* that stream does not exist on this phone: skip it */ }
            }
            if (mutedStreams.isNotEmpty()) prefs().edit().putBoolean("beeps_muted", true).apply()
        } catch (e: Exception) { }
        handler.removeCallbacks(dingRestore)
        handler.postDelayed(dingRestore, ms)
    }

    private fun unmuteBeeps() {
        val am = getSystemService(AudioManager::class.java)
        for (st in mutedStreams) {
            try { am.adjustStreamVolume(st, AudioManager.ADJUST_UNMUTE, 0) } catch (e: Exception) { }
        }
        mutedStreams.clear()
        try { prefs().edit().putBoolean("beeps_muted", false).apply() } catch (e: Exception) { }
    }

    // A 1px invisible overlay lets Android allow starting apps/calls from this background service.
    private fun addOverlay() {
        try {
            if (!Settings.canDrawOverlays(this) || overlayView != null) return
            val wm = getSystemService(WindowManager::class.java)
            val v = View(this)
            val lp = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            wm.addView(v, lp)
            overlayView = v
        } catch (e: Exception) { /* optional helper */ }
    }

    // ---------- Listening (one reused recognizer = much faster restarts) ----------

    private var recLang = "en-IN"
    // built later (needs the app context, which does not exist yet while the service object is being created)
    private lateinit var recognizerIntent: Intent

    private fun buildRecognizerIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, recLang)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 10)     // more alternative spellings to choose the right one from
            if (onlineFirst()) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)   // always the full online Google model (more accurate than the small on-device one)
            // Natural silence window so multi-word commands and contact names are never chopped mid-sentence
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, if (typing) 1400L else 750L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, if (typing) 950L else 520L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 500L)
            val langs = ArrayList(allowedLangs())
            if (langs.size > 1) {   // Android 13+ Google speech: pick the spoken language automatically
                putExtra("android.speech.extra.ENABLE_LANGUAGE_DETECTION", true)
                putStringArrayListExtra("android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES", langs)
                putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced")
                putStringArrayListExtra("android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", langs)
            }
            val names = ArrayList<String>()
            names.add("hey riya"); names.add("riya"); names.add("hey $assistantName"); names.add(assistantName); names.add("hey $assistantName hang up")
            names.addAll(contactNames())
            // bias Google towards the exact commands and the apps on this phone ("open zomato", "next song", "go home" ...)
            for (c in listOf("go home", "go back", "open", "play next song", "play previous song", "next", "previous", "pause", "resume",
                "volume up", "volume down", "turn on flashlight", "turn off flashlight", "take a screenshot", "recent apps",
                "call", "send message", "set alarm", "set timer", "remind me", "silent", "hey $assistantName silent",
                "launch", "dial", "play", "stop", "mute", "unmute", "send message to", "send whatsapp message to", "pay", "hang up",
                "turn on wifi", "turn off wifi", "turn on bluetooth", "turn off bluetooth", "increase volume", "decrease volume",
                "increase brightness", "decrease brightness", "set alarm for", "set timer for", "remind me to", "answer the call",
                "reject the call", "unlock phone", "lock phone", "search for", "missed calls", "what is the weather", "what time is it",
                "whatsapp", "youtube", "instagram", "phone pe", "google pay")) names.add(c)
            try { for (a in appCache.take(60)) names.add("open " + a.label) } catch (e: Throwable) { }
            putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", names)  // Android 13+
        }

    // Use the voice you picked in the app; otherwise the most natural non-Google young female voice on the phone
    private fun applyVoice() {
        val t = tts ?: return
        try {
            val avoidG = prefs().getBoolean("no_google_voice", true)
            val saved = prefs().getString("tts_voice", "").orEmpty()
            val v = (if (saved.isNotEmpty()) VoiceTools.byName(t, saved, avoidG) else null) ?: VoiceTools.best(t, avoidG)
            if (v != null) t.voice = v
            voiceIsOffline = false
            t.setSpeechRate(1.01f)
            t.setPitch(1.07f)
        } catch (e: Throwable) { }
        prepareAcks()      // the instant "Yes?" must use the voice that is selected now
    }

    // ---------- Instant wake reply ----------
    @Volatile private var fastAck: FastAck? = null
    private var ackIdx = 0
    private var ackJob: Runnable? = null

    /** What she says when called. Default: "చెప్పు చిన్నా" (cheppu chinna). Changeable in Settings. */
    private fun wakeReply(): String = prefs().getString("wake_reply", "చెప్పు చిన్నా").orEmpty().trim().ifEmpty { "చెప్పు చిన్నా" }

    @Volatile private var teRecording = false
    @Volatile private var preparedReply = ""     // the wake reply the clip was recorded for
    @Volatile private var teAck = 0          // 0 = not known yet, 1 = Telugu clip can be made, -1 = no Telugu voice on this phone

    private fun endAckRecording() {
        if (!teRecording) return
        handler.post { teRecording = false; try { setSpeakLang("en-IN") } catch (e: Throwable) { } }   // give her English voice back
    }

    private fun prepareAcks() {
        try {
            val t = tts ?: return
            val fa = fastAck ?: return
            if (!ttsReady || curTtsLang != "en" || speaking || teRecording) return
            val reply = wakeReply()
            val te = hasNonLatin(reply)
            val tag = (t.voice?.name ?: "default") + "/" + (t.defaultEngine ?: "") + "/" + reply
            if (!fa.needs(tag)) return
            preparedReply = reply
            if (!te) { fa.prepare(t, listOf(reply), tag); return }
            // Telugu: the speaker must be in Telugu while the clip is recorded; endAckRecording() puts English back
            teRecording = true
            if (!setSpeakLang("te-IN")) { teRecording = false; teAck = -1; fa.mark(tag); return }
            teAck = 1
            fa.prepare(t, listOf(reply), tag)
        } catch (e: Throwable) { teRecording = false }
    }

    /** Normal speech for the wake reply (used whenever the instant clip cannot be played). */
    private fun sayWakeReply() {
        val reply = wakeReply()
        val te = hasNonLatin(reply)
        if (te && teAck < 0) say("Yes?", followUp = true)         // this phone has no Telugu voice
        else say(reply, followUp = true, lang0 = if (te) "te-IN" else "en-IN")
    }

    private fun cancelWakeAck() { ackJob?.let { handler.removeCallbacks(it) }; ackJob = null }

    /** Only the wake phrase has been heard so far. Answer after a tiny pause, so "Hey ..., call Vinod" said in one breath is never cut. */
    private fun wakeAckSoon() {
        cancelWakeAck()
        val job = Runnable { ackJob = null; wakeAckNow() }
        ackJob = job
        handler.postDelayed(job, 240L)
    }

    /** force = the final speech result asks for the answer: if she is busy she still answers (normal speech) instead of staying silent. */
    private fun wakeAckNow(force: Boolean = false) {
        try {
            val now = System.currentTimeMillis()
            if (!running || silentMode || inCall || liveOn) return
            if (speaking || thinking) { if (force) sayWakeReply(); return }
            if (now - lastAckAt < 1100L) return
            lastAckAt = now
            conversationUntil = now + 9000L
            handler.removeCallbacks(dingRestore); unmuteBeeps()      // never answer inside a "no ding" mute
            val volOk = try { getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC) > 0 } catch (_: Throwable) { true }
            val fa = fastAck
            val text = try { fa?.pick(ackIdx++) } catch (_: Throwable) { null }
            val reply = wakeReply()
            if (reply != preparedReply) handler.post { prepareAcks() }     // the words were changed in Settings: record the new ones
            val usable = !teRecording && reply == preparedReply && (!hasNonLatin(reply) || teAck > 0)
            val ms = try { if (fa != null && text != null && usable && volOk) fa.play(text) else -1L } catch (_: Throwable) { -1L }
            if (ms <= 0L) { sayWakeReply(); return }    // clip not ready yet: normal speech with the same words
            lastReply = reply
            speaking = true
            setState("speaking")
            try { ears?.pause() } catch (_: Throwable) { }
            try { recognizer?.cancel() } catch (_: Throwable) { }
            listening = false
            handler.removeCallbacks(listenWatchdog)
            handler.removeCallbacks(speakWatchdog)
            val id = "riya_" + (++utteranceCounter)
            currentUtterance = id
            currentFollowUp = true
            handler.postDelayed({ finishSpeaking(id) }, ms + 120L)    // clip over: she listens again with the follow-up window open
        } catch (t: Throwable) {
            speaking = false
            setState("listening")
            try { sayWakeReply() } catch (_: Throwable) { }
        }
    }

    // ---------- Voice that never waits for the network ----------
    @Volatile private var voiceIsOffline = false
    @Volatile private var startedId: String? = null

    /** Natural network voices stall on a weak signal; switch to the on-phone voice then, and back when the signal is good. */
    private fun ensureVoiceForNet() {
        if (curTtsLang != "en") return
        val t = tts ?: return
        val avoidG = prefs().getBoolean("no_google_voice", true)
        val poor = NetQuality.level(this) != NetQuality.Level.GOOD
        if (poor == voiceIsOffline) return
        try {
            if (poor) { VoiceTools.bestOffline(t, avoidG)?.let { t.voice = it; voiceIsOffline = true } }
            else applyVoice()
        } catch (e: Throwable) { }
    }

    private fun forceOfflineVoice() {
        if (curTtsLang != "en" || voiceIsOffline) return
        val t = tts ?: return
        val avoidG = prefs().getBoolean("no_google_voice", true)
        try { VoiceTools.bestOffline(t, avoidG)?.let { t.voice = it; voiceIsOffline = true } } catch (e: Throwable) { }
    }

    private fun errorName(e: Int) = when (e) {
        1 -> "network timeout"; 2 -> "network error"; 3 -> "audio problem"; 4 -> "server error"
        5 -> "client error"; 8 -> "recogniser busy"; 9 -> "microphone permission missing"
        10 -> "too many requests"; 11 -> "server disconnected"
        12 -> "language not supported"; 13 -> "language not available"
        else -> "error $e"
    }

    // She must never stay deaf: every 4 seconds, if nobody is speaking and the ears are not running, start them again.
    private var deadBeats = 0
    private val earsHeartbeat = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                val idle = !speaking && !enrolling && !(thinking && answeringNow())
                if (idle && !(inCall && !useVosk)) {
                    if (useVosk) {
                        val e = ears
                        if (e == null || !e.loopActive) {
                            if (++deadBeats >= 2) { deadBeats = 0; startOfflineEars() }
                        } else { deadBeats = 0; e.resume() }
                    } else {
                        deadBeats = 0
                        if (!listening) startListening()
                    }
                } else deadBeats = 0
            } catch (e: Throwable) { }
            handler.postDelayed(this, 4000L)
        }
    }

    private fun resetRecognizer() {
        try { recognizer?.destroy() } catch (_: Exception) { }
        recognizer = null
        listening = false
    }

    private val listenWatchdog = Runnable { listening = false; resetRecognizer(); startListening() }

    private val recListener = object : RecognitionListener {
        override fun onResults(results: Bundle?) {
            quietDing(700L)
            listening = false
            handler.removeCallbacks(listenWatchdog)
            val heard = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.map { it.lowercase().trim() }?.filter { it.isNotEmpty() } ?: emptyList()
            if (heard.isNotEmpty()) {
                pendingMisses = 0
                lastHeard = heard[0]
                notifyUi()
                try { logUser(heard[0]) } catch (_: Throwable) { }
                try { handleSpeech(heard) } catch (t: Throwable) {
                    lastError = "Speech error: " + (t.message ?: t.javaClass.simpleName)
                    notifyUi()
                }
            }
            restart()
        }

        override fun onError(error: Int) {
            quietDing(700L)
            listening = false
            handler.removeCallbacks(listenWatchdog)
            val soft = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (!soft) {
                lastError = "Mic problem: " + errorName(error)
                notifyUi()
                if ((error == 12 || error == 13) && recLang != "en-US") {
                    recLang = "en-US"
                    recognizerIntent = buildRecognizerIntent()
                }
                resetRecognizer()
            }
            if (pendingContacts != null && soft) {
                pendingMisses++
                if (pendingMisses >= 3) {
                    pendingMisses = 0
                    say("I did not hear you. Please say the number, like one, two or three.")
                }
            }
            restart(if (soft) 15L else 120L)
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (lastError.isNotEmpty()) { lastError = ""; notifyUi() }
            if (!thinking && !speaking) setState("listening")
        }

        // Fastest path: immediate wake-word reaction + instant contact choice
        override fun onPartialResults(partialResults: Bundle?) {
            val p = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.map { it.lowercase().trim() }?.filter { it.isNotEmpty() && isHumanVoiceUtterance(it) } ?: return
            val text = p[0]
            lastHeard = text
            notifyUi()
            val pending = pendingContacts
            if (pending != null && p.any { parseChoice(it, pending.size, strictOnly = true) != null }) {
                listening = false
                handler.removeCallbacks(listenWatchdog)
                recognizer?.cancel()
                handleChoice(p, pending)
                restart(20L)
                return
            }
            if (!typing && !enrolling && !inCall && wakeRegex.containsMatchIn(text)) {
                val tNow = System.currentTimeMillis()
                silentMode = false
                running = true
                conversationUntil = tNow + 9000L
                if (!speaking && !thinking) setState("listening")
                val afterWake = text.replace(wakeRegex, " ")
                    .replace(rx("""\b(hey|hay|hi|hello|ok|okay)\b""", RegexOption.IGNORE_CASE), " ")
                    .trim(' ', '.', ',', '!', '?')
                if (afterWake.isNotEmpty()) cancelWakeAck()
                if (tNow - wakeTickAt > 500L) {
                    wakeTickAt = tNow
                    tick(18)
                    showVoiceUi()
                    if (afterWake.isEmpty() && !speaking && !thinking) wakeAckSoon()
                }
            }
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { level = maxOf(level, ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() { quietDing(700L) }
        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun startListening() {
        if (!running || speaking || liveOn) return
        if (inCall && !useVosk) return     // in a call only the on-phone ears may run
        if (useVosk) {
            ears?.resume()
            if (!thinking) setState("listening")
            return
        }
        if (listening) return
        try {
            if (recognizer == null) {
                recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { it.setRecognitionListener(recListener) }
            }
            listening = true
            handler.removeCallbacks(listenWatchdog)
            handler.postDelayed(listenWatchdog, 20000)
            recognizerIntent = buildRecognizerIntent()   // refresh contact-name hints
            quietDing()
            recognizer?.startListening(recognizerIntent)
        } catch (t: Throwable) {
            listening = false
            resetRecognizer()
            lastError = "Speech mic busy: " + (t.message ?: t.javaClass.simpleName)
            notifyUi()
            restart(600L)
        }
    }

    private fun restart(delay: Long = 60) {
        if (running && !speaking) handler.postDelayed({ startListening() }, if (pendingContacts != null) 0L else delay)
    }

    // ---------- Speaking ----------

    private fun localizeTeluguIfNeeded(msg: String, lang: String): Pair<String, String> {
        val teluguPref = prefs().getBoolean("telugu_reply", true)
        if (!teluguPref || lang != "en-IN") return Pair(msg, lang)
        val trimmed = msg.trim()
        val mapped = when {
            trimmed.startsWith("Calling ", ignoreCase = true) ->
                trimmed.removePrefix("Calling ").removePrefix("calling ").trimEnd('.') + " గారికి కాల్ చేస్తున్నాను."
            trimmed.startsWith("Opening ", ignoreCase = true) ->
                trimmed.removePrefix("Opening ").removePrefix("opening ").trimEnd('.') + " ఓపెన్ చేస్తున్నాను."
            trimmed.startsWith("Playing ", ignoreCase = true) ->
                trimmed.removePrefix("Playing ").removePrefix("playing ").trimEnd('.') + " ప్లే చేస్తున్నాను."
            trimmed.equals("Home", ignoreCase = true) -> "హోమ్ స్క్రీన్‌కు వెళ్తున్నాను."
            trimmed.equals("Back", ignoreCase = true) -> "వెనుకకు వెళ్తున్నాను."
            trimmed.equals("Recent apps", ignoreCase = true) -> "రీసెంట్ యాప్స్ చూపిస్తున్నాను."
            trimmed.equals("Taking a screenshot", ignoreCase = true) -> "స్క్రీన్‌షాట్ తీస్తున్నాను."
            trimmed.startsWith("Battery is at ", ignoreCase = true) -> {
                val pct = trimmed.removePrefix("Battery is at ").substringBefore(" ").trim()
                "బ్యాటరీ $pct శాతం ఉంది."
            }
            trimmed.equals("Yes?", ignoreCase = true) || trimmed.equals("I’m listening.", ignoreCase = true) || trimmed.equals("Go ahead.", ignoreCase = true) ->
                "చెప్పండి, నేను వింటున్నాను."
            else -> null
        }
        return if (mapped != null) Pair(mapped, "te-IN") else Pair(msg, lang)
    }

    private fun humanizeSpeech(raw: String): String {
        var s = raw.replace("*", "").replace("#", "").replace("_", " ").replace("~", " ").trim()
        // Expand abbreviations & symbols so TTS reads like natural human speech
        s = s.replace(rx("""\bDr\.\s*"""), "Doctor ")
        s = s.replace(rx("""\bMr\.\s*"""), "Mister ")
        s = s.replace(rx("""\bMrs\.\s*"""), "Missus ")
        s = s.replace(rx("""\bMs\.\s*"""), "Miss ")
        s = s.replace(rx("""\be\.g\.\b"""), "for example")
        s = s.replace(rx("""\bi\.e\.\b"""), "that is")
        s = s.replace(rx("""\betc\.?\b"""), "and so on")
        s = s.replace(" & ", " and ")
        s = s.replace(" / ", " or ")
        s = s.replace(" → ", ", ")
        s = s.replace(rx("""([a-zA-Z0-9\u0C00-\u0C7F])\s+\-\s+([a-zA-Z0-9\u0C00-\u0C7F])"""), "$1, $2")
        s = s.replace(rx("""\s+"""), " ").trim()
        return s.replace(AppInfo.NAME, AppInfo.SPOKEN)
    }

    private fun say(msg0: String, followUp: Boolean = false, lang0: String = "en-IN") {
        val (msg, lang) = localizeTeluguIfNeeded(msg0, lang0)
        if (silentMode) { afterSpeech = null; notifyUi(); return }      // silent mode: no voice at all
        lastReply = msg
        if (!enrolling) ChatLog.reply(this, msg)
        if (inCall) { afterSpeech = null; notifyUi(); return }      // silent during a call
        if (liveOn) { notifyUi(); return }                          // Gemini Live is speaking by itself
        if (!ttsReady) {
            if (followUp) conversationUntil = System.currentTimeMillis() + 8000
            notifyUi()
            val h = afterSpeech; afterSpeech = null
            h?.invoke()
            return
        }
        handler.removeCallbacks(dingRestore); unmuteBeeps()      // never start her voice inside a "no ding" mute
        val busy = speaking            // she is still talking: the new sentence is added after it, never on top of it
        speaking = true
        setState("speaking")
        ears?.pause()
        recognizer?.cancel()
        listening = false
        handler.removeCallbacks(listenWatchdog)
        val id = "riya_" + (++utteranceCounter)
        currentUtterance = id
        currentFollowUp = followUp
        handler.removeCallbacks(speakWatchdog)
        var spoken = msg
        if (!setSpeakLang(lang)) {
            spoken = "I do not have a " + Locale.forLanguageTag(lang).getDisplayLanguage(Locale.ENGLISH) +
                " voice on this phone. Please install it in the text to speech settings."
        }
        if (!busy) ensureVoiceForNet()
        spoken = humanizeSpeech(spoken)
        val r = tts?.speak(spoken, if (busy) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, id)
        if (r != TextToSpeech.SUCCESS) {
            speaking = false
            setState("listening")
            val h = afterSpeech; afterSpeech = null
            if (h != null) h() else restart()
        } else {
            beginGuard()
            if (!busy) sessionChars = 0
            sessionChars += spoken.length
            handler.postDelayed(speakWatchdog, 4000L + sessionChars * 90L)
            // a network voice that has not started after 1.3 s (signal dropped): say it again with the on-phone voice
            if (!busy && !voiceIsOffline && curTtsLang == "en") {
                val txt = spoken
                handler.postDelayed({
                    if (running && speaking && currentUtterance == id && startedId != id) {
                        forceOfflineVoice()
                        val nid = "riya_" + (++utteranceCounter)
                        currentUtterance = nid
                        try { tts?.speak(txt, TextToSpeech.QUEUE_FLUSH, null, nid) } catch (e: Exception) { }
                    }
                }, 1300L)
            }
        }
    }

    private fun finishSpeaking(id: String?) {
        handler.post {
            if (id != currentUtterance) return@post
            handler.removeCallbacks(speakWatchdog)
            endGuard()
            speaking = false
            conversationUntil = if (currentFollowUp) System.currentTimeMillis() + 8000 else 0L
            if (pendingContacts != null) armPending()
            setState("listening")
            resumeAfterSpeech()
        }
    }

    private fun resumeAfterSpeech() {
        val h = afterSpeech
        afterSpeech = null
        if (h != null) h() else startListening()
    }

    private fun armPending() {
        handler.removeCallbacks(clearPending)
        handler.postDelayed(clearPending, 30000)
    }

    // ---------- Command handling ----------

    @Volatile private var heardAlts: List<String> = emptyList()

    // A sentence cut in the middle ("riya open paytm send 500" | "to vinod") is held for a moment and joined with the next words.
    @Volatile private var fragText: String? = null
    @Volatile private var fragAt = 0L
    private val fragFlush = Runnable {
        val f = fragText
        fragText = null
        if (f != null && running && !speaking && !thinking) handleSpeech(listOf(f), true)
    }

    /** Only things said to Nova go into the history (not every sound in the room). */
    private fun logUser(t: String) {
        if (wakeRegex.containsMatchIn(t) || System.currentTimeMillis() < conversationUntil || !prefs().getBoolean("wake_required", true)) ChatLog.user(this, t)
    }

    private fun autoCorrectUtterance(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return s
        // Normalize "call to <name>" / "phone to <name>" / "dial to <name>"
        s = s.replace(rx("""^(call|phone|dial)\s+to\s+"""), "$1 ")
        // Fix misspelled / split "hey riya" & "riya" variants into canonical "hey riya" / "riya"
        s = s.replace(
            rx("""\b(hey|hi|hay|ok|okay|a)\s+(ri\s*ya|re\s*ya|ree\s*ya|ri\s*ha|ria|reya|rhea|reeya|riyah|riyaa|reiya|riha|reeha|reha|riyu|riyi|riyo|riyan|raya|rya|riaa|reah)\b""", RegexOption.IGNORE_CASE),
            "hey riya"
        )
        s = s.replace(
            rx("""\b(ri\s*ya|re\s*ya|ree\s*ya|ri\s*ha|ria|reya|rhea|reeya|riyah|riyaa|reiya|riha|reeha|reha|riyu|riyi|riyo|riyan|raya|rya|riaa|reah)\b""", RegexOption.IGNORE_CASE),
            "riya"
        )
        s = SpeechFixer.fix(s)
        return s.trim()
    }

    private val nonHumanSoundRe = rx(
        """^(?:\[.*?\]|\(.*?\)|\*.*?\*|clap|clapping|cough|coughing|sneeze|sneezing|snort|snoring|sigh|sighing|gasp|groan|laugh|laughing|laughter|chuckle|cheering|applause|music|singing|noise|static|beep|buzz|ringtone|alarm|bark|barking|meow|whistle|whistling|throat clearing|clearing throat|uh|um|umm|uhh|ah|ahh|oh|ooh|hmm|hm|mmm|mm|eh|er|huh|tsk|psst|shh)+$""",
        RegexOption.IGNORE_CASE
    )

    private fun isHumanVoiceUtterance(raw: String): Boolean {
        val cleaned = raw.trim().trim('.', ',', '!', '?', ';', ':', '-', '—', '…').trim()
        if (cleaned.length < 2) return false
        if (nonHumanSoundRe.matches(cleaned.lowercase())) return false
        val letterCount = cleaned.count { it.isLetter() }
        return letterCount >= 2
    }

    /** Promotes the N-best speech hypothesis that contains "hey riya" or a clear command/contact match. */
    private fun rankHypotheses(list: List<String>): List<String> {
        if (list.size <= 1) return list
        val best = list.maxByOrNull { h ->
            var sc = 0
            if (wakeRegex.containsMatchIn(h)) sc += 100
            val fixed = SpeechFixer.fix(h)
            if (verbStart.containsMatchIn(fixed.replace(wakeRegex, "").trim())) sc += 30
            if (h.split(" ").size >= 2) sc += 10
            sc
        } ?: return list
        return if (best == list[0]) list else (listOf(best) + list.filter { it != best })
    }

    private fun exactWords(raw: String): String =
        raw.trim().replace(rx("""\s+"""), " ")

    private fun handleSpeech(heard0: List<String>, noHold: Boolean = false) {
        val rawClean = rankHypotheses(heard0.map { exactWords(it) }.filter { it.isNotEmpty() && isHumanVoiceUtterance(it) })
        if (rawClean.isNotEmpty()) {
            lastHeard = rawClean[0]
            notifyUi()
        }
        var heard = rankHypotheses(rawClean.map { autoCorrectUtterance(it) }.filter { it.isNotEmpty() && isHumanVoiceUtterance(it) })
        if (heard.isEmpty()) return
        val fr = fragText
        if (fr != null) {
            handler.removeCallbacks(fragFlush)
            fragText = null
            if (System.currentTimeMillis() - fragAt < 3500L && heard.none { wakeRegex.containsMatchIn(it) })
                heard = heard.map { "$fr $it".trim() }
        }
        heardAlts = heard
        if (silentMode) {
            val called = System.currentTimeMillis() - silentSince > 1500L && !isSilentPhrase(heard) &&
                heard.any { wakeRegex.containsMatchIn(it.lowercase()) || nameOnly(it) }
            if (!called) return
            silentMode = false
            lastHint = ""
            notifyUi()
            conversationUntil = 0L
            handle((nameCommand(heard) ?: "").trim(' ', '.', ','))
            return
        }
        if (inCall) { handleCallSpeech(heard); return }
        if (answeringNow()) {
            if (isSilentPhrase(heard)) enterSilent()
            else if (isStopPhrase(heard)) interruptSpeech()
            return
        }
        run {
            val key = heard[0].trim(' ', '.', ',').lowercase()
            val tNow = System.currentTimeMillis()
            if (key.isNotEmpty() && key == lastSpeechKey && tNow - lastSpeechAt < 1200L) return
            lastSpeechKey = key
            lastSpeechAt = tNow
        }
        val pending = pendingContacts
        if (pending != null) {
            handleChoice(heard, pending)
            return
        }
        if (dictating) { handleDictation(heard); return }
        val now = System.currentTimeMillis()
        val free = pendingFreeText
        if (free != null) {
            pendingFreeText = null
            if (now < freeUntil) { free(heard[0]); return }
        }
        if (!noHold && heard[0].isNotBlank()) {
            val named = nameCommand(heard)
            val best = (bestAfterName(heard) ?: named ?: heard[0]).trim(' ', '.', ',')
            val addressed = named != null || now < conversationUntil || !prefs().getBoolean("wake_required", true)
            if (addressed && best.isNotEmpty() && SpeechFixer.dangling(SpeechFixer.fix(best))) {
                fragText = heard[0]
                fragAt = now
                handler.removeCallbacks(fragFlush)
                handler.postDelayed(fragFlush, 2300L)
                lastHint = "Waiting for the rest of what you were saying … (“$best”)"
                notifyUi()
                return
            }
        }
        if (quietMedia() && !(hasNonLatin(heard[0]) && indicNamedText(heard) != null)) {
            val cmd = (bestAfterName(heard) ?: nameCommand(heard))?.let { trimMediaTail(it) }
            if (cmd != null && now - partialHitAt < 2500L) {
                val fc = fixMediaWord(cmd.trim(' ', '.', ','))
                if (mediaRe.matches(fc) || musicParse(SpeechFixer.fix(fc)) != null) return
            }
            if (cmd != null) { conversationUntil = 0; handle(cmd) }
            else if (now < conversationUntil) { conversationUntil = 0; handle(trimToCommand(heard[0])) }
            else {
                val bareCmd = heard.map { fixMediaWord(it.trim(' ', '.', ',')) }.firstOrNull {
                    ((nextRe.matches(it) || prevRe.matches(it)) && mediaRe.matches(it)) || musicNextRe.matches(it) || musicPrevRe.matches(it) }
                if (bareCmd != null) {
                    if (now - partialHitAt < 2500L) return
                    val song = musicNextRe.matches(bareCmd) || musicPrevRe.matches(bareCmd)
                    typeExec.execute {
                        if (bareMediaAllowed(song)) handler.post { partialHitAt = System.currentTimeMillis(); handle(bareCmd, false) }
                    }
                    return
                }
                return
            }
            return
        }
        indicLocal(heard)?.let {
            if (wakeRegex.containsMatchIn(it) || now < conversationUntil || !prefs().getBoolean("wake_required", true)) {
                conversationUntil = 0; handle(it); return
            }
        }
        val indicText = if (hasNonLatin(heard[0])) indicNamedText(heard) else null
        if (indicText != null && geminiReady() && (!isMediaPlaying() || voiceLockOn())) {
            conversationUntil = 0
            askGemini(indicText, false, true)
            return
        }
        val named = bestAfterName(heard)
        if (named != null) { conversationUntil = 0; handle(named); return }
        val bare = heard.map { fixMediaWord(it.trim(' ', '.', ',')) }.firstOrNull { mediaRe.matches(it) || musicNextRe.matches(it) || musicPrevRe.matches(it) }
        if (bare != null && (now < conversationUntil || !prefs().getBoolean("wake_required", true))) {
            val skipOnly = nextRe.matches(bare) || prevRe.matches(bare) || musicNextRe.matches(bare) || musicPrevRe.matches(bare)
            if (voiceLockOn() || now < mediaUntil || !isMediaPlaying() || (skipOnly && prefs().getBoolean("bare_media", true))) { handle(bare, false); return }
        }
        if (now < conversationUntil) { conversationUntil = 0; handle(trimToCommand(heard[0])); return }
        val t = heard[0].trim()
        val words = t.split(" ").filter { it.isNotEmpty() }
        val firstWords = t0First(heard[0])
        if (firstWords != null) { conversationUntil = 0; handle(firstWords); return }
        // Only "hey riya" (or active follow-up window) triggers responses; standalone "riya" is ignored
        if (!prefs().getBoolean("wake_required", true)) {
            val noise = setOf("the", "a", "uh", "huh", "hmm", "um", "oh", "ah", "eh", "and", "but")
            if (t.length >= 3 && t !in noise) handle(t, false)
            return
        }
        // Stay silent and do not speak when not addressed with "Hey Riya"
        lastHint = "Say “Hey $assistantName” to speak."
        notifyUi()
    }

    private fun indicNamedText(heard: List<String>): String? {
        for (h in heard) {
            if (!hasNonLatin(h)) continue
            val r = IndicRoman.toLatin(h)
            if (wakeRegex.containsMatchIn(r)) return h
            val w = r.split(" ").filter { it.isNotEmpty() }
            if (w.size >= 2 && isCallWord(w[0])) return h
        }
        return null
    }

    /** "రియా, కాల్ టు వెంకటేష్" / "వెంకటేష్ కి కాల్ చేయి" / "ఇన్‌స్టాగ్రామ్ ఓపెన్" ... -> "call venkatesh" etc. */
    private fun indicLocal(heard: List<String>): String? {
        val now = System.currentTimeMillis()
        for (h in heard) {
            if (!hasNonLatin(h)) continue
            var r = IndicRoman.toLatin(h)
            val m = wakeRegex.find(r)
            if (m != null) r = (r.substring(0, m.range.first) + " " + r.substring(m.range.last + 1)).trim()
            if (m == null && prefs().getBoolean("wake_required", true) && now >= conversationUntil) continue   // name required and not said
            val cmd = IndicCommands.parse(r) ?: continue
            lastHint = "Heard \u201c$h\u201d \u2192 $cmd"
            notifyUi()
            return cmd
        }
        return null
    }

    /** Of all guesses that contain my name, the command that is a real next / pause / music / payment command; else the first guess. */
    private fun bestAfterName(heard: List<String>): String? {
        var first: String? = null
        for (text in heard) {
            val m = wakeRegex.find(text) ?: continue
            val after = text.substring(m.range.last + 1).trim()
            val before = text.substring(0, m.range.first).trim()
            val cmd = if (after.isNotEmpty()) after else before
            if (first == null) first = cmd
            val fx = SpeechFixer.fix(fixMediaWord(cmd.trim(' ', '.', ',')))
            if (mediaRe.matches(fx) || musicParse(fx) != null || payParse(fx) != null) return cmd
        }
        return first
    }

    /** A video keeps talking and can end up in the same sentence: "next one and then she said ..." -> "next one". */
    private fun trimMediaTail(cmd: String): String {
        val c = cmd.trim(' ', '.', ',')
        val whole = fixMediaWord(c)
        if (mediaRe.matches(whole) || musicParse(whole) != null || payParse(whole) != null) return cmd
        val w = c.split(" ").filter { it.isNotEmpty() }
        for (k in minOf(3, w.size) downTo 1) {
            val head = fixMediaWord(w.take(k).joinToString(" "))
            if (mediaRe.matches(head) && head.split(" ")[0] in setOf("next", "previous", "pause", "mute", "unmute", "skip")) return head
        }
        return cmd
    }

    @Volatile private var partialHitAt = 0L
    private var lastSpeechKey = ""
    private var lastSpeechAt = 0L
    private var lastAckAt = 0L
    private var now0AckIdx = 0

    /** A video keeps talking, so the sentence may never end: act as soon as "<name> next / previous / pause / mute" is heard. */
    private fun partialMediaHit(p: String) {
        if (silentMode || typing || enrolling || inCall || voiceLockOn() || !quietMedia()) return
        val now = System.currentTimeMillis()
        if (now - partialHitAt < 2000L) return
        val m = wakeRegex.find(p) ?: return
        val tail = p.substring(m.range.last + 1).trim().split(" ").filter { it.isNotEmpty() }
        if (tail.isEmpty()) return
        var cmd: String? = null
        for (k in minOf(2, tail.size) downTo 1) {
            val fx = fixMediaWord(tail.take(k).joinToString(" "))
            if (mediaRe.matches(fx) && fx.split(" ")[0] in setOf("next", "previous", "pause", "mute", "unmute", "skip")) { cmd = fx; break }
        }
        val c = cmd ?: return
        partialHitAt = now
        ears?.flushNow = true
        conversationUntil = 0
        handle(c)
    }

    private val verbStart = Regex(
        "^(open|launch|start|run|call|phone|dial|play|message|send|close|clear|kill|remove|clean|go|press|show|take|set|turn|switch|" +
        "volume|mute|unmute|increase|decrease|flashlight|torch|lock|stop|exit|wake|what|whats|tell|how|who|why|when|where)\\b"
    )

    /** "area open instagram" -> "open instagram" (only when 1-2 stray words sit in front of a real command). */
    private fun trimToCommand(t: String): String {
        if (verbStart.containsMatchIn(t)) return t
        val words = t.split(" ").filter { it.isNotEmpty() }
        for (k in 1..minOf(2, words.size - 1)) {
            val rest = words.drop(k).joinToString(" ")
            if (verbStart.containsMatchIn(rest)) return rest
        }
        return t
    }

    /** Standalone name without "hey" is intentionally disabled so only "hey riya" wakes her. */
    private fun t0First(text: String): String? = null

    private fun isCallWord(w: String): Boolean = false

    @Volatile private var inAppBypass = ""

    private fun handle(raw: String, addressed: Boolean = true) {
        if (silentMode) return
        lastHint = ""
        var c = raw.trim()
        // "WhatsApp Business" / "WA business": remember it, then treat it as plain "whatsapp"
        val bizRe = rx("\\b(whats ?app business|what'?s ?app business|what'?s ?up business|whatsapp biz|business whats ?app|business what'?s ?app|wa business|wa biz|w a business)\\b", RegexOption.IGNORE_CASE)
        waBiz = bizRe.containsMatchIn(c)
        if (waBiz) c = c.replace(bizRe, "whatsapp")
        // speech engines write the app name oddly: "open what's up" -> whatsapp
        c = c.replace(rx("\\b(open|launch|start|on|to) (what'?s ?up|what sap|whats ?app|watsapp|what's ?app)\\b"), "$1 whatsapp")
        val filler = rx("^(please|can you|could you|would you|will you|hey|hay|hi|hello|ok|okay|just|now)\\b[ ,]*")
        var prev: String
        do { prev = c; c = c.replace(filler, "").trim() } while (c != prev)
        c = c.trim(' ', '.', ',', '!', '?', ';', ':')       // "Hey Riya." -> nothing left, not the "command" "."
        // "hey riya hey riya": only calling her again, not a question about "riya"
        if (c.isNotEmpty() && wakeRegex.containsMatchIn(c) &&
            c.replace(wakeRegex, " ").replace(rx("\\b(hey|hay|hi|hello|ok|okay)\\b"), " ").trim(' ', '.', ',', '!', '?').isEmpty()) c = ""
        c = SpeechFixer.fix(c)       // "cal vinod" -> call vinod, "sent 500" -> send 500, "opan" -> open ...
        val cPre = c                 // before "go back" is turned into "previous": in-app control needs the real words
        c = fixMediaWord(c)          // "nest" -> next, "paws" -> pause ... (only when the result is a real next / pause / mute command)
        if (c.isEmpty()) {
            val nowAck = System.currentTimeMillis()
            conversationUntil = nowAck + 9000L
            if (ackJob != null) return                  // the instant reply is already on its way
            if (nowAck - lastAckAt < 1900L) return      // the instant reply for this very call has just been played
            wakeAckNow(force = true)
            return
        }

        if (silentRe.matches(c)) { enterSilent(); return }          // "Dhawni silent"
        val openRe = rx("^(open|launch|start|run)\\s+(?:the\\s+)?(.+)$")
        if (isPhoneLocked()) {
            val need = lockedTaskPhrase(c)
            if (need != null) {
                if (autoUnlockThen(c)) return          // saved PIN: unlock by myself, then do the task
                afterUnlockCmd = c
                afterUnlockUntil = System.currentTimeMillis() + 60000
                val why = if (PinVault.has(this)) unlockBlocker()
                    else "I can unlock by myself if you save your phone PIN in my settings."
                say((if (why != null) "$why " else "") + "For now, please unlock your phone $need. I will do it as soon as you unlock.", true)
                return
            }
        }

        // offline quick tools: notes, calculator, coin / dice, battery, daily briefing
        val quick = try { QuickTools.handle(this, c, prefs().getString("owner", "").orEmpty().trim()) } catch (e: Exception) { null }
        if (quick != null) { say(quick, true); return }

        // in-app voice control: inside YouTube (or any app) "go home", "go back", "search ...", "play the second video", "like" ...
        val inAppAcc = RiyaAccessibility.instance
        if (inAppAcc != null && cPre != inAppBypass) {
            val ic = try { InApp.parse(cPre) } catch (e: Exception) { null }
            if (ic != null) {
                typeExec.execute {
                    val pkg = try { inAppAcc.foregroundPkg() } catch (e: Exception) { null }
                    val out = try { InApp.run(inAppAcc, pkg, ic) } catch (e: Exception) { null }
                    handler.post {
                        if (out == null) {
                            inAppBypass = cPre
                            try { handle(raw, addressed) } finally { inAppBypass = "" }
                        } else {
                            if (out.ytLaunch != null) youtube(out.ytLaunch.ifEmpty { null })
                            mediaUntil = System.currentTimeMillis() + 25000L
                            if (out.speak) { lastReply = out.msg; say(out.msg, true) }
                            else if (out.ok) callFeedback(true, out.msg)
                            else say(out.msg, true)
                        }
                    }
                }
                return
            }
        }

        when {
            liveStartRe.containsMatchIn(c) -> startLive(null)
            rx("^test (the )?(lock|unlock|locking|unlocking)( (and|then) (lock|unlock|locking|unlocking))?( test)?$|^(lock|unlock) test$").containsMatchIn(c) -> selfTestLockUnlock()
            unlockRe.containsMatchIn(c) -> {
                if (!isPhoneLocked()) say("The phone is already unlocked.", true)
                else if (!autoUnlockThen(null)) {
                    val why = unlockBlocker()
                    say(why ?: "I could not start the unlock. Please try again.", true)
                }
            }
            c == "exit" || c == "quit" || c == "stop listening" ||
                c.startsWith("shut down $assistantName") || c == "shut down" || c == "exit $assistantName" -> {
                enterSilent()
            }
            musicParse(c) != null -> {
                val mc = musicParse(c)!!
                when (mc.first) {
                    "stop" -> pauseMusic()
                    "next" -> musicSkip(true)
                    "previous" -> musicSkip(false)
                    else -> startMusic(mc.second)
                }
            }
            rx("^(stop|wait|enough|cancel|quiet|silence|shut up)( it| talking| speaking| please)?( $assistantName)?$").containsMatchIn(c) ->
                if (!speaking && !thinking && c.startsWith("stop") && isMediaPlaying()) pauseMusic() else interruptSpeech()
            rx("^(start |begin |turn on )?(typing|dictation|dictate)( mode)?$").containsMatchIn(c) -> startDictation(true)
            rx("^(type|dictate)\\s+.+$").containsMatchIn(c) -> typeSpeech(c.replace(rx("^(type|dictate)\\s+"), ""))
            payParse(c) != null -> startPay(payParse(c)!!)
            mediaRe.matches(c) -> mediaControl(c)
            waCallParse(c) != null -> { val wc = waCallParse(c)!!; openWaCall(wc.first, wc.second) }
            waChatName(c) != null -> openWaChat(waChatName(c)!!)
            rx("^(call|phone|dial)\\b").containsMatchIn(c) -> {
                val name = c.replace(rx("^(call|phone|dial)( to)?"), "").trim()
                if (name.isEmpty()) {
                    pendingFreeText = { n ->
                        val nm = n.replace(rx("^(call|phone|dial)( to)?"), "").trim()
                        if (nm.isNotEmpty()) pickContact(nm, "call") { dial(it) }
                    }
                    freeUntil = System.currentTimeMillis() + 15000
                    say("Whom should I call?")
                } else pickContact(name, "call") { dial(it) }
            }
            rx("^(any |show |read |tell me |what are |what is |check )?(my |the )?(missed|miss) calls?( list)?( please)?$").containsMatchIn(c) ||
                rx("^who (called|rang|phoned)( me)?( (today|just now|earlier))?$").containsMatchIn(c) -> readMissed()
            rx("^(clear|delete|dismiss|remove|forget)( my| the| all)? (missed|miss) calls?$").containsMatchIn(c) ||
                rx("^(i know|i saw|i have seen|okay i know|ok i know) (about )?(the |my )?(missed )?calls?$").containsMatchIn(c) -> {
                MissedCalls.markSeen(this); handler.removeCallbacks(remindRunnable); say("Okay, the missed calls are cleared.")
            }
            rx("^(answer|pick up|pickup|accept)( the| this)?( call| phone)?$").containsMatchIn(c) -> answerCall()
            endCallRe.containsMatchIn(c) -> rejectCall()
            rx("^(close|clear|kill|remove|clean)\\b.*\\b(apps|applications|recents|recent|background|tasks)\\b").containsMatchIn(c) ||
                rx("^(close|clear) all$").containsMatchIn(c) -> closeAllApps()
            rx("^(go |take me |bring me |press |show )?(back )?(to )?(the )?(my )?home ?(screen|page)?( please)?$").containsMatchIn(c) || c == "go home" ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME, "Home")
            rx("^(go |press )?back$").containsMatchIn(c) ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK, "Back")
            rx("\\b(recent apps|recents|app switcher|recent screen)\\b").containsMatchIn(c) ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS, "Recent apps")
            rx("\\b(notifications?|notification panel|notification bar)\\b").containsMatchIn(c) ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "Notifications")
            "quick settings" in c ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "Quick settings")
            rx("\\b(screenshot|screen shot)\\b").containsMatchIn(c) ->
                sysAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, "Taking a screenshot")
            rx("\\b(alarm|wake me)\\b").containsMatchIn(c) -> setAlarm(c)
            rx("\\btimer\\b").containsMatchIn(c) -> setTimer(c)
            radioParse(c) != null && RiyaAccessibility.instance != null -> radioParse(c)!!.let { setRadio(it.first, it.second) }
            rx("\\b(wi ?fi|wi-fi|bluetooth|brightness|airplane mode|flight mode|hotspot|location settings|gps)\\b").containsMatchIn(c) &&
                !c.startsWith("play") -> openSettingsFor(c)
            openRe.containsMatchIn(c) -> {
                val target = openRe.find(c)!!.groupValues[2].replace(rx("\\s+app$"), "").trim()
                if ("camera" in target) openCamera() else openApp(target)
            }
            c.startsWith("play") -> {
                val m = rx("^play (.+?)(?: on (youtube|spotify))?$").find(c)
                val song = m?.groupValues?.get(1) ?: c.replace("play", "").trim()
                val platform = m?.groupValues?.get(2).orEmpty()
                if (!isOnline()) playLocal(song)
                else if (platform == "youtube") youtube(song) else playSpotify(song)
            }
            "whatsapp" in c || c.startsWith("message") || c.startsWith("send message") -> whatsapp(c)
            (rx("\\block\\b").containsMatchIn(c) && "unlock" !in c) ||
                rx("^(luck|lok|log|look)( the| my)?( phone| screen| mobile| it| now| please)+$").containsMatchIn(c) -> lockScreen()
            "flashlight" in c || "torch" in c || "flash light" in c -> flashlight(c)
            "volume" in c || "mute" in c || "louder" in c -> volume(c)
            rx("^(what('?s| is) )?(the )?(current )?time( now| please)?$|\\bwhat time\\b|\\btime is it\\b|\\bthe time\\b").containsMatchIn(c) ->
                say("It is " + SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date()), true)
            rx("\\b(what('?s| is) (the )?(date|day)|today'?s date|what day|which day|the date)\\b").containsMatchIn(c) ->
                say("Today is " + SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()), true)
            "camera" in c -> openCamera()
            else -> {
                if (addressed && c.split(" ").size <= 2 && openApp(c, quiet = true)) { /* opened */ }
                else if (geminiReady()) {
                    val live = needsLiveData(c)
                    if (live) askGeminiStream(c, true, false)
                    else askGemini(c, false, true)
                } else if (needsLiveData(c) && isOnline()) {
                    askWeb(c, false)
                } else {
                    val talk = smallTalk(c)
                    if (talk != null) say(talk, true)
                    else answerFreeText(c, addressed)
                }
            }
        }
    }

    // ---------- Chat: offline small talk + optional AI brain ----------

    private val jokes = listOf(
        "Why did the phone go to school? To get smarter!",
        "Why was the computer cold? It left its Windows open.",
        "I told my phone a joke, but it did not laugh. It just buffered.",
        "Why do programmers prefer dark mode? Because light attracts bugs."
    )

    // ---------- Type by voice (cursor in any app) + WhatsApp / WhatsApp Business chats ----------

    private var dictating: Boolean
        get() = typing
        set(v) {
            typing = v
            if (v) voiceOverlay?.show(true) else voiceOverlay?.hide()
            notifyUi()
        }
    @Volatile private var waBiz = false
    private val typeExec = Executors.newSingleThreadExecutor()
    private var lastNoFieldHint = 0L
    private val dictIdle = Runnable { if (dictating) { dictating = false; tick(20) } }

    private fun pkgInstalled(p: String) = try { packageManager.getPackageInfo(p, 0); true } catch (e: Exception) { false }

    private fun waPkg(biz: Boolean): String? {
        if (biz && pkgInstalled("com.whatsapp.w4b")) return "com.whatsapp.w4b"
        if (pkgInstalled("com.whatsapp")) return "com.whatsapp"
        if (pkgInstalled("com.whatsapp.w4b")) return "com.whatsapp.w4b"
        return null
    }

    /** "open whatsapp ramu", "whatsapp business chat with ramu", "open ramu chat on whatsapp" -> the person's name. */
    private fun waChatName(c: String): String? {
        if (" saying " in c || c.startsWith("send ") || c.startsWith("message ")) return null
        val a = rx("^(?:open |launch |start |go to )?(?:the )?whatsapp(?: app)?(?: chat)?(?: with| of| to| for| and)?\\s+(.+)$").find(c)
        val b = rx("^(?:open|start)\\s+(.+?)\\s+(?:chat\\s+)?(?:on|in)\\s+whatsapp$").find(c)
        val n = (a?.groupValues?.get(1) ?: b?.groupValues?.get(1))?.trim() ?: return null
        val words = setOf("status", "settings", "web", "call", "calls", "app", "business", "chats", "chat")
        return if (n.isEmpty() || n in words) null else n
    }

    /** "whatsapp call ramu", "open whatsapp ramu video call", "video call ramu", "call ramu on whatsapp" -> (name, isVideo) */
    private fun waCallParse(c: String): Pair<String, Boolean>? {
        val w = "(?:with |of |to |for |and )?"
        val tail = "(?: (?:on|in|using|through|via) whatsapp)?"
        val pats = listOf(
            rx("^(?:open |launch |start |make |do )?(?:a )?whatsapp(?: app)?\\s+(video call|voice call|call|video)\\s+$w(.+)$") to 0,
            rx("^(?:open |launch |start )?whatsapp(?: app)?\\s+(?:chat\\s+)?$w(.+?)\\s+(video call|voice call|call|video)$") to 1,
            rx("^(video call|voice call)\\s+$w(.+?)$tail$") to 0,
            rx("^(call|video call|voice call)\\s+(.+?)\\s+(?:on|in|using|through|via)\\s+whatsapp$") to 0
        )
        for ((re, order) in pats) {
            val m = re.find(c) ?: continue
            val kind = if (order == 0) m.groupValues[1] else m.groupValues[2]
            val name = (if (order == 0) m.groupValues[2] else m.groupValues[1]).trim()
            if (name.isEmpty() || name in setOf("call", "video", "chat", "status")) continue
            return Pair(name, kind.contains("video"))
        }
        return null
    }

    private fun waCallDataId(mime: String, c: Contact): Long? {
        val tail = c.number.filter { it.isDigit() }.takeLast(10)
        var byName: Long? = null
        try {
            contentResolver.query(
                ContactsContract.Data.CONTENT_URI,
                arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DATA1, ContactsContract.Data.DISPLAY_NAME),
                ContactsContract.Data.MIMETYPE + "=?", arrayOf(mime), null
            )?.use { cur ->
                while (cur.moveToNext()) {
                    val id = cur.getLong(0)
                    val jid = (cur.getString(1) ?: "").substringBefore("@").filter { it.isDigit() }
                    if (tail.length >= 7 && jid.endsWith(tail)) return id
                    if (byName == null && (cur.getString(2) ?: "").equals(c.name, ignoreCase = true)) byName = id
                }
            }
        } catch (e: Exception) { }
        return byName
    }

    private fun openWaCall(name: String, video: Boolean) {
        val biz = waBiz
        pickContact(name, if (video) "start the video call" else "start the call") { contact ->
            val pkg = waPkg(biz)
            if (pkg == null) { say("WhatsApp is not installed."); return@pickContact }
            val b = pkg == "com.whatsapp.w4b"
            val mime = "vnd.android.cursor.item/vnd.com.whatsapp." + (if (b) "w4b." else "") + (if (video) "video.call" else "voip.call")
            say("Starting a " + (if (video) "video call" else "call") + " with " + contact.name + " on " + (if (b) "WhatsApp Business" else "WhatsApp") + ".")
            val id = waCallDataId(mime, contact)
            if (id != null) {
                val di = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(Uri.withAppendedPath(ContactsContract.Data.CONTENT_URI, id.toString()), mime)
                    .setPackage(pkg)
                if (launch(di)) return@pickContact
            }
            // no call shortcut for this contact: open the chat and press the call button
            var digits = contact.number.filter { it.isDigit() }
            if (digits.length == 10) digits = defaultCountryCode + digits
            val ci = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits")).setPackage(pkg)
            if (!launch(ci)) { say("I could not open WhatsApp."); return@pickContact }
            typeExec.execute {
                Thread.sleep(2500)
                var ok = false
                for (t in 0 until 4) {
                    ok = RiyaAccessibility.instance?.pressCallButton(video) == true
                    if (ok) break
                    Thread.sleep(700)
                }
                if (!ok) handler.post { say("I opened the chat, but could not find the call button. Please tap it.") }
            }
        }
    }

    private fun openWaChat(name: String) {
        val biz = waBiz
        pickContact(name, "open the chat") { contact ->
            var digits = contact.number.filter { it.isDigit() }
            if (digits.length == 10) digits = defaultCountryCode + digits
            val pkg = waPkg(biz)
            val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$digits"))
            if (pkg != null) i.setPackage(pkg)
            if (!launch(i)) { say("I could not open WhatsApp."); return@pickContact }
            startDictation(false)
            say("Opening " + contact.name + "'s chat on " + (if (pkg == "com.whatsapp.w4b") "WhatsApp Business" else "WhatsApp") +
                ". Say your message, then say send.")
        }
    }

    private fun startDictation(announce: Boolean) {
        if (RiyaAccessibility.instance == null) {
            say("Please turn on ${AppInfo.NAME} in Accessibility settings first, so I can type for you.")
            return
        }
        RiyaAccessibility.instance?.pinTarget()      // type exactly where the cursor is right now
        lastReply = ""
        dictating = true
        handler.removeCallbacks(dictIdle)
        handler.postDelayed(dictIdle, 180000L)
        tick(40)                                       // a small buzz instead of a spoken message
    }

    private fun handleDictation(heard: List<String>) {
        val raw = heard[0].trim()
        val c = raw.lowercase().trim(' ', '.', ',')
        handler.removeCallbacks(dictIdle)
        handler.postDelayed(dictIdle, 180000L)
        when {
            rx("^(stop|end|finish|exit|quit|close|done|cancel)( the)?( typing| dictation| dictating)( mode)?$").containsMatchIn(c) ||
                c == "stop typing" || c == "done typing" -> { dictating = false; tick(20) }
            rx("^(send|send it|send message|send this|send now|press send)$").containsMatchIn(c) -> typeExec.execute {
                val ok = RiyaAccessibility.instance?.pressSend() == true
                handler.post { if (ok) tick(30) else { lastHint = "Could not find the Send button"; tick(80) }; notifyUi() }
            }
            rx("^(delete that|undo that|undo|scratch that|remove that)$").containsMatchIn(c) -> typeExec.execute {
                val ok = RiyaAccessibility.instance?.deleteLastInserted() == true
                handler.post { tick(if (ok) 30L else 80L); notifyUi() }
            }
            rx("^(clear (all )?(the )?text|delete everything|clear everything|clear all)$").containsMatchIn(c) -> typeExec.execute {
                val ok = RiyaAccessibility.instance?.clearField() == true
                handler.post { tick(if (ok) 30L else 80L); notifyUi() }
            }
            else -> typeSpeech(raw)
        }
    }

    /** Auto-correct with the online AI when it is available (3 second limit), otherwise the offline fixer runs. */
    private fun fixOnline(text: String): String? {
        if (!prefs().getBoolean("smart_fix", true) || !isOnline() || text.length < 3) return null
        val out: String? = try {
            val g = geminiKey()
            val k = prefs().getString("ai_key", "").orEmpty().trim()
            if (g.isNotEmpty()) GeminiBrain.fix(g, text) else if (k.isNotEmpty()) fixClaude(k, text) else null
        } catch (e: Exception) { null }
        if (out.isNullOrBlank() || out.length > text.length * 2 + 20 || out.length < text.length / 2) return null
        if (rx("^(here|sure|okay|ok|corrected|the corrected|i'm sorry|i am sorry|sorry|as an ai)\\b", RegexOption.IGNORE_CASE).containsMatchIn(out)) return null
        return out.trim().trim('"', '\u201c', '\u201d')
    }

    private fun fixClaude(key: String, text: String): String? {
        val body = JSONObject()
            .put("model", "claude-haiku-5-5")
            .put("max_tokens", 300)
            .put("system", "You fix dictated text. Correct spelling, grammar and obvious speech-recognition mistakes. " +
                "Keep the same language, meaning and wording as far as possible. Do not add, remove or explain anything. " +
                "Do not answer questions in the text, only fix them. Output ONLY the corrected text.")
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", text)))
        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 3000
            conn.readTimeout = 4000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) return null
            val txt = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(txt).getJSONArray("content").getJSONObject(0).getString("text").trim()
        } finally {
            conn.disconnect()
        }
    }

    /** Types what was said into the text box that has the cursor. */
    private fun typeSpeech(raw: String) {
        typeExec.execute {
            val acc = RiyaAccessibility.instance
            if (acc == null) {
                handler.post { dictating = false; say("Please turn on ${AppInfo.NAME} in Accessibility settings first.") }
                return@execute
            }
            // short pieces are typed at once (no waiting for the AI); only longer ones are AI-corrected
            val exact = prefs().getBoolean("type_exact", true)      // type exactly the words heard, nothing added or changed
            val aiFixed = if (!exact && raw.trim().split(rx("\\s+")).size >= 3) fixOnline(raw) else null
            var fixed = aiFixed ?: raw
            var before: String? = null
            for (i in 0 until 6) {                      // the app may still be opening
                before = acc.textBeforeCursor()
                if (before != null) break
                Thread.sleep(500)
            }
            if (before == null) {
                handler.post {
                    val now = System.currentTimeMillis()
                    if (now - lastNoFieldHint > 8000) { lastNoFieldHint = now; lastHint = "Tap inside a text box, then speak."; tick(60); notifyUi() }
                }
                return@execute
            }
            if (aiFixed != null) {
                // the AI treats every piece as a finished sentence: undo the full stop and capital it added to a half sentence
                val rawEnds = raw.trimEnd().let { it.isNotEmpty() && it.last() in ".!?" }
                if (!rawEnds && fixed.endsWith(".")) fixed = fixed.dropLast(1)
                val tb = before.trimEnd(' ', '\t')
                val midSentence = tb.isNotEmpty() && !tb.endsWith("\n") && tb.last() !in ".!?"
                if (midSentence && fixed.isNotEmpty() && fixed[0].isUpperCase() && raw.trimStart().firstOrNull()?.isLowerCase() == true &&
                    !fixed.startsWith("I ") && !fixed.startsWith("I'")) fixed = fixed[0].lowercaseChar() + fixed.substring(1)
            }
            val out = if (exact) Dictation.punctuationOnly(raw, before)      // exact words; only spoken "comma", "full stop" ... become symbols
            else Dictation.polish(fixed, before)
            val ok = out.isNotEmpty() && acc.insertAtCursor(out)
            handler.post { if (!ok) { lastHint = "Could not type here"; tick(80) }; notifyUi() }
        }
    }

    /** Locked phone: returns what to say after "Please unlock your phone ..." for tasks, or null when it can be done / answered right now. */
    @Volatile private var afterUnlockCmd: String? = null
    @Volatile private var afterUnlockUntil = 0L
    @Volatile private var unlocking = false

    /** PIN saved + switched on + (unless turned off) Voice Match active, so only the owner's voice can make Riya type the PIN. */
    // "unlock", "un lock", "unlocked", "unlock my phone", and the usual mis-hearing "on lock ..." at the start
    private val unlockRe = rx("\\bun ?(lock|luck|look|lok)\\w*\\b|^(on|an|and|a|in) (lock|luck|look)\\b|\\bopen (the |my )?lock\\b")

    /** null = unlocking is possible; otherwise the exact reason (spoken and shown on the main screen). */
    private fun unlockBlocker(): String? {
        if (!PinVault.has(this)) return "No phone PIN is saved. Open my settings, Phone unlock, type your PIN and tap save."
        if (!prefs().getBoolean("auto_unlock", true)) return "Automatic unlock is switched off in my settings."
        if (PinVault.load(this) == null) return "I could not read the saved PIN. Please save it again in my settings."
        if (RiyaAccessibility.instance == null) return "Accessibility is off for me. Please switch ${AppInfo.NAME} on in the phone's Accessibility settings."
        if (prefs().getBoolean("unlock_voice_only", true) && voiceLockOn()) {
            // Voice Match is trained, so only the owner's voice may unlock. (Not trained = nothing to check, so unlock works.)
            if (ears?.speakerReady != true) return "Voice Match is still starting. Please say it again in a moment."
        }
        return null
    }

    private fun unlockAllowed(): Boolean = unlockBlocker() == null

    /** Locked phone: unlock with the saved PIN, then run [cmd] (if any). true = Riya is handling it. */
    private fun autoUnlockThen(cmd: String?): Boolean {
        val why = unlockBlocker()
        if (why != null) {
            // only complain when the user really set up auto-unlock (a PIN is saved)
            if (PinVault.has(this)) { lastHint = why; notifyUi() }
            return false
        }
        val acc = RiyaAccessibility.instance ?: return false
        val pin = PinVault.load(this) ?: return false
        if (unlocking) return true
        unlocking = true
        lastHint = ""
        handler.removeCallbacks(unlockReset)
        handler.postDelayed(unlockReset, 25000L)          // never stay "busy unlocking" forever
        handler.post { LockVoiceActivity.dismiss() }       // the voice sheet would cover the PIN pad
        handler.postDelayed({ LockVoiceActivity.dismiss() }, 400L)
        typeExec.execute {
            var ok = try { acc.unlockWithPin(pin) } catch (e: Exception) { false }
            // one more try when the pad was not found / a key could not be pressed (never after a wrong PIN: that would count twice)
            if (!ok && (acc.unlockFail == "nopad" || acc.unlockFail == "tap")) {
                handler.post { LockVoiceActivity.dismiss() }
                ok = try { acc.unlockWithPin(pin) } catch (e: Exception) { false }
            }
            val fail = acc.unlockFail
            handler.post {
                unlocking = false
                handler.removeCallbacks(unlockReset)
                if (!running) return@post
                if (ok) {
                    tick(35)
                    if (cmd != null) handler.postDelayed({ if (running) handle(cmd) }, 500L)
                    else if (testingLock) { testingLock = false; say("Lock and unlock test passed. Both work.", true) }
                    else { lastReply = "Phone unlocked."; notifyUi() }
                } else {
                    testingLock = false
                    val msg = when (fail) {
                        "pin" -> "I can only unlock a number PIN of four or more digits. Please save a number PIN in my settings."
                        "nopad" -> "I could not find the number pad on your lock screen. ${AppInfo.NAME} unlocks only number PIN screens, not pattern or password."
                        "wrong" -> "I typed the PIN but the phone did not unlock. Please check the saved PIN in my settings."
                        else -> "I could not press the keys on the lock screen. Please unlock it yourself."
                    }
                    lastHint = msg
                    notifyUi()
                    if (cmd != null) { afterUnlockCmd = cmd; afterUnlockUntil = System.currentTimeMillis() + 60000 }
                    say(msg, true)
                }
            }
        }
        return true
    }

    private val unlockReset = Runnable { unlocking = false }

    private fun lockedTaskPhrase(c: String): String? {
        fun has(r: String) = rx(r).containsMatchIn(c)
        return when {
            has("^(stop|wait|enough|cancel|quiet|silence|shut up)\\b") || c == "exit" || c == "quit" ||
                c.startsWith("turn off") || c.startsWith("shut down") -> null
            unlockRe.containsMatchIn(c) -> null
            liveStartRe.containsMatchIn(c) || liveChatLike(c) -> null
            payParse(c) != null -> "to make that payment"
            mediaRe.matches(c) -> null
            has("^(answer|pick up|pickup|accept|reject|decline|cut|end|hang up|disconnect)\\b") -> null
            has("^(start |begin |turn on )?(typing|dictation|dictate)( mode)?$") || has("^(type|dictate)\\s+") -> "to type"
            has("^(call|phone|dial)\\b") -> {
                val n = c.replace(rx("^(call|phone|dial)( to)?"), "").trim()
                if (n.isEmpty()) "to make a call" else "to call $n"
            }
            has("^(open|launch|start|run)\\s+") -> {
                val n = c.replace(rx("^(open|launch|start|run)\\s+(the\\s+)?"), "").replace(rx("\\s+app$"), "").trim()
                if (n.isEmpty()) "to open that" else "to open $n"
            }
            c.startsWith("play") -> {
                val n = c.removePrefix("play").trim()
                if (n.isEmpty()) "to play music" else "to play $n"
            }
            waCallParse(c) != null -> "to make that call"
            "whatsapp" in c || c.startsWith("message") || c.startsWith("send message") -> "to send that message"
            "camera" in c -> "to open the camera"
            has("^(close|clear|kill|remove|clean)\\b.*\\b(apps|applications|recents|recent|background|tasks)\\b") || has("^(close|clear) all$") -> "to close your apps"
            has("^(go |take me |bring me |press |show )?(back )?(to )?(the )?(my )?home ?(screen|page)?( please)?$") || c == "go home" || has("^(go |press )?back$") ||
                has("\\b(recent apps|recents|app switcher|recent screen)\\b") ||
                has("\\b(notifications?|notification panel|notification bar)\\b") || "quick settings" in c ||
                has("\\b(screenshot|screen shot)\\b") -> "to do that"
            has("\\b(wi ?fi|wi-fi|bluetooth|brightness|airplane mode|flight mode|hotspot|location settings|gps)\\b") -> "to change that setting"
            radioParse(c) != null -> "to change that setting"
            has("\\b(alarm|wake me|timer)\\b") -> "to set that"
            prefs().getBoolean("unlock_all", true) && !rx("^(what|whats|who|why|how|when|where|tell|hi|hello|hey|thanks|thank)\\b").containsMatchIn(c) -> "to do that"
            else -> null      // time, date, volume, flashlight, chat and every question: answered right on the lock screen
        }
    }

    private fun smallTalk(c: String): String? {
        fun has(vararg w: String) = w.any { rx("\\b" + it + "\\b").containsMatchIn(c) }
        val short = c.split(" ").size <= 3
        return when {
            short && has("hi", "hii", "hello", "hey", "namaste") -> "Hello! How can I help you?"
            "how are you" in c -> "I am doing great, thanks for asking! What can I do for you?"
            "your name" in c || "who are you" in c -> "I am $assistantName, your voice assistant."
            has("thanks", "thank you") -> "You are welcome!"
            "good morning" in c -> "Good morning! Have a wonderful day."
            "good night" in c -> "Good night! Sleep well."
            "joke" in c -> jokes.random()
            "i love you" in c -> "Aww, that is sweet! I am always here to help."
            has("bye", "goodbye") -> "Bye! Call me anytime."
            "battery" in c -> {
                val bm = getSystemService(BatteryManager::class.java)
                "Battery is at " + bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) + " percent"
            }
            "what can you do" in c || c == "help" ->
                "I can open any app, call your contacts, send WhatsApp messages, play songs, control the flashlight and volume, lock your screen, and chat with you."
            else -> null
        }
    }

    /** Movies, series, releases, OTT, box office, songs and cast change every week: these always use live search and are never answered from memory or Wikipedia. */
    private fun entertainmentQ(c: String): Boolean =
        rx("\\b(movie|movies|film|films|cinema|tollywood|bollywood|kollywood|web ?series|series|season|episode|episodes|ott|netflix|prime video|amazon prime|aha|hotstar|jiohotstar|zee5|sonyliv|sun nxt|trailer|teaser|release|releases|releasing|released|upcoming|box office|collections?|cast|director|hero|heroine|album|review|reviews|imdb|rating|telugu movies?|serial|serials)\\b").containsMatchIn(c) ||
        rx("(\u0C38\u0C3F\u0C28\u0C3F\u0C2E\u0C3E|\u0C1A\u0C3F\u0C24\u0C4D\u0C30\u0C02|\u0C35\u0C46\u0C2C\u0C4D|\u0C35\u0C3F\u0C21\u0C41\u0C26\u0C32|\u092B\u093F\u0932\u094D\u092E|\u0938\u0940\u0930\u0940\u091C|\u0930\u093F\u0932\u0940\u091C)").containsMatchIn(c)

    private fun needsLiveData(c: String) = entertainmentQ(c) || rx(
        "\\b(weather|temperature|forecast|news|headlines|score|stock|share price|price of|exchange rate|latest|trending|who won|live)\\b"
    ).containsMatchIn(c)

    /** Every answer comes from Google (Gemini, with Google Search for live facts). No on-phone model. */
    private fun answerFreeText(c: String, addressed: Boolean) {
        if (addressed && liveWanted()) { startLive(c); return }          // locked: talk with Gemini Live instead of typing/unlocking
        val live = needsLiveData(c)
        // repeat of a recent question: answer at once from memory (not for live facts like news or scores)
        if (!live) {
            val key = cacheKey(c)
            if (key.split(" ").size >= 4) {
                val hit = synchronized(answerCache) { answerCache[key] }
                if (hit != null && System.currentTimeMillis() - hit.first < 300000L) { finishOnline(c, hit.second); return }
            }
        }
        val searchAll = prefs().getBoolean("search_all", true)
        when {
            geminiReady() -> {
                if (live || searchAll) askGeminiStream(c, true, false)
                else askGemini(c, false, true)
            }
            isOnline() -> askWeb(c, false)
            geminiKey().isEmpty() -> say("Please add your Gemini API key in Settings, or connect to the internet for live answers.", true)
            else -> say("I am offline right now. Please turn on internet to check that.", true)
        }
    }

    /** Recent answers (5 minutes) so asking the same thing again is instant. */
    private val answerCache = object : LinkedHashMap<String, Pair<Long, String>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, String>>?): Boolean = size > 40
    }
    private fun cacheKey(q: String): String = q.lowercase().replace(rx("[^\\p{L}\\p{N} ]"), "").replace(rx("\\s+"), " ").trim()

    private fun langTagOf(s: String): String {
        for (ch in s) {
            if (!ch.isLetter()) continue
            return when (Character.UnicodeScript.of(ch.code)) {
                Character.UnicodeScript.TELUGU -> "te-IN"
                Character.UnicodeScript.DEVANAGARI -> "hi-IN"
                Character.UnicodeScript.TAMIL -> "ta-IN"
                Character.UnicodeScript.KANNADA -> "kn-IN"
                Character.UnicodeScript.MALAYALAM -> "ml-IN"
                Character.UnicodeScript.BENGALI -> "bn-IN"
                Character.UnicodeScript.GUJARATI -> "gu-IN"
                Character.UnicodeScript.GURMUKHI -> "pa-IN"
                Character.UnicodeScript.ARABIC -> "ur-IN"
                Character.UnicodeScript.LATIN -> "en-IN"
                else -> continue
            }
        }
        return "en-IN"
    }

    private fun finishOnline(q: String, txt: String) {
        aiHistory.add("user" to q)
        aiHistory.add("assistant" to txt)
        while (aiHistory.size > 20) aiHistory.removeAt(0)
        say(txt, true, langTagOf(txt))
    }

    /** Gemini with live Google Search. */
    private fun askGeminiSearch(q: String, fallbackLocal: Boolean) {
        val key = geminiKey()
        thinking = true
        setState("thinking")
        val my = ++aiSeq
        io.execute {
            val txt = try { GeminiBrain.askSearch(key, assistantName, q) } catch (e: Exception) { null }
            handler.post {
                if (my != aiSeq || !running) return@post
                thinking = false
                if (!txt.isNullOrBlank()) finishOnline(q, txt) else askGemini(q, fallbackLocal, false)   // plain Gemini next, then web answer
            }
        }
    }

    /** No key needed: weather, Wikipedia and DuckDuckGo answers. */
    private fun askWeb(q: String, fallbackLocal: Boolean) {
        thinking = true
        setState("thinking")
        val my = ++aiSeq
        io.execute {
            val txt = try { WebAnswer.answer(q) } catch (e: Exception) { null }
            handler.post {
                if (my != aiSeq || !running) return@post
                thinking = false
                if (!txt.isNullOrBlank()) finishOnline(q, txt)
                else say("Sorry, I could not find that online. Try asking in other words, or add a Gemini key in the app for full Google answers.", true)
            }
        }
    }

    private val streamBuf = StringBuilder()
    private var streamSpoken = 0
    private var streamAny = false
    private var streamQuestion = ""
    private val sentenceEnd = rx("[.!?]\\s|\\n")

    private fun speakChunk(raw: String, lang: String = "en-IN") {
        val msg = raw.replace("*", "").replace("#", "").replace("_", " ").trim()
        if (msg.count { it.isLetter() } < 2 || inCall || silentMode) return
        val first = !streamAny
        streamAny = true
        lastReply = if (first) msg else lastReply + " " + msg
        ChatLog.reply(this, lastReply)
        notifyUi()
        if (!ttsReady) return
        if (first && !speaking) setSpeakLang(lang)
        handler.removeCallbacks(dingRestore); unmuteBeeps()
        val busyNow = speaking
        lastChunkAt = System.currentTimeMillis()
        speaking = true
        setState("speaking")
        ears?.pause()
        recognizer?.cancel()
        listening = false
        handler.removeCallbacks(speakWatchdog)
        val id = "riya_" + (++utteranceCounter)
        currentUtterance = id
        currentFollowUp = true
        val r = tts?.speak(humanizeSpeech(msg), if (first && !busyNow) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        if (r != TextToSpeech.SUCCESS) {
            speaking = false
            setState("listening")
            startListening()
        } else {
            beginGuard()
            handler.postDelayed(speakWatchdog, 6000L + msg.length * 90L)
        }
    }

    /** Fast path: Gemini streams its answer and Riya speaks each sentence as it arrives. Web answer if Google fails. */
    private fun askGeminiStream(q: String, search: Boolean, fallbackLocal: Boolean) {
        val key = geminiKey()
        thinking = true
        setState("thinking")
        val my = ++aiSeq
        streamAny = false
        lastReply = ""
        val past = aiHistory.takeLast(8).toList()
        val said = StringBuilder()
        io.execute {
            val ok = try {
                GeminiBrain.askStream(key, assistantName, past, q, search) { sentence ->
                    handler.post {
                        if (my != aiSeq || !running) return@post
                        said.append(sentence).append(' ')
                        val lang = langTagOf(sentence)
                        noteLanguage(lang)
                        speakChunk(sentence, lang)
                    }
                }
            } catch (e: Exception) { false }
            handler.post {
                if (my != aiSeq || !running) return@post
                thinking = false
                if (streamAny) {
                    if (!needsLiveData(q) && said.isNotBlank()) synchronized(answerCache) { answerCache[cacheKey(q)] = System.currentTimeMillis() to said.toString().trim() }
                    aiHistory.add("user" to q)
                    aiHistory.add("assistant" to said.toString().trim())
                    while (aiHistory.size > 20) aiHistory.removeAt(0)
                } else if (geminiReady() && !search) askGemini(q, false, true)
                else if (isOnline()) askWeb(q, false)
                else say("Sorry, I could not respond right now. Please check your internet or API key.", true)
            }
        }
    }

    private fun askGemini(q: String, fallbackLocal: Boolean, allowCommand: Boolean) {
        val key = geminiKey()
        thinking = true
        setState("thinking")
        val my = ++aiSeq
        val past = aiHistory.takeLast(8).toList()
        io.execute {
            val reply = try { GeminiBrain.ask(key, assistantName, past, q) } catch (e: Exception) { null }
            handler.post {
                if (my != aiSeq) return@post        // the user said stop meanwhile
                thinking = false
                if (!running) return@post
                if (reply == null || (reply.text.isBlank() && reply.command.isBlank())) {
                    if (isOnline()) askWeb(q, false)
                    else say("Sorry, I could not reach Google. Please check your internet.", true)
                    return@post
                }
                if (reply.lang.isNotBlank()) noteLanguage(reply.lang)
                if (allowCommand && reply.command.isNotBlank()) {
                    handle(reply.command)           // \"call dwaraka\" said in Telugu
                    return@post
                }
                aiHistory.add("user" to q)
                aiHistory.add("assistant" to reply.text)
                while (aiHistory.size > 20) aiHistory.removeAt(0)
                say(reply.text, true, reply.lang)
            }
        }
    }

    private fun askAi(q: String, fallbackLocal: Boolean = false) {
        val key = prefs().getString("ai_key", "").orEmpty().trim()
        thinking = true
        setState("thinking")
        val past = aiHistory.takeLast(8).toList()
        io.execute {
            val reply = try { callClaude(key, past, q) } catch (e: Exception) { null }
            handler.post {
                thinking = false
                if (!running) return@post
                if (reply.isNullOrBlank()) {
                    say("Sorry, I could not reach my brain. Please check your internet and key.", true)
                } else {
                    aiHistory.add("user" to q)
                    aiHistory.add("assistant" to reply)
                    while (aiHistory.size > 20) aiHistory.removeAt(0)
                    say(reply, true)
                }
            }
        }
    }

    private fun callClaude(key: String, past: List<Pair<String, String>>, q: String): String? {
        val msgs = JSONArray()
        for ((role, text) in past) msgs.put(JSONObject().put("role", role).put("content", text))
        msgs.put(JSONObject().put("role", "user").put("content", q))
        val body = JSONObject()
            .put("model", "claude-haiku-5-5")
            .put("max_tokens", 150)
            .put("system", "You are $assistantName, a friendly voice assistant on the user's phone. " +
                "Reply in one or two short spoken sentences. No markdown, no lists, no emojis.")
            .put("messages", msgs)
        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 8000
            conn.readTimeout = 20000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", key)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            if (conn.responseCode != 200) return null
            val txt = conn.inputStream.bufferedReader().use { it.readText() }
            return JSONObject(txt).getJSONArray("content").getJSONObject(0).getString("text").trim()
        } finally {
            conn.disconnect()
        }
    }

    // ---------- Open ANY app by name ----------

    private data class AppEntry(val label: String, val norm: String, val pkg: String)

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private val appAliases = mapOf(
        "insta" to "instagram", "fb" to "facebook", "gpay" to "googlepay", "googlepay" to "gpay",
        "yt" to "youtube", "maps" to "maps", "gmail" to "gmail", "mail" to "gmail",
        "settings" to "settings", "setting" to "settings", "whatsapp" to "whatsapp",
        "chrome" to "chrome", "browser" to "chrome", "play store" to "playstore",
        "playstore" to "playstore", "photos" to "photos", "gallery" to "gallery",
        "calculator" to "calculator", "phonepe" to "phonepe", "paytm" to "paytm",
        "telegram" to "telegram", "snapchat" to "snapchat", "snap" to "snapchat",
        "twitter" to "x", "insta gram" to "instagram", "what's app" to "whatsapp"
    )

    @Synchronized
    private fun installedApps(): List<AppEntry> {
        val now = System.currentTimeMillis()
        if (appCache.isNotEmpty() && now - appCacheAt < 60000) return appCache
        appCache = loadInstalledApps()
        appCacheAt = now
        // the spoken-command fixer learns the real app names on this phone
        try {
            val words = LinkedHashSet<String>()
            for (a in appCache) {
                val l = a.label.lowercase()
                if (l.length >= 4 && l.all { it.isLetter() }) words.add(l)
                val w0 = l.split(" ", "-").firstOrNull().orEmpty()
                if (w0.length >= 5 && w0.all { it.isLetter() }) words.add(w0)
            }
            SpeechFixer.extraApps = words
        } catch (e: Throwable) { }
        return appCache
    }

    private fun loadInstalledApps(): List<AppEntry> {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(i, 0)
            .map {
                val label = it.loadLabel(packageManager).toString()
                AppEntry(label, norm(label), it.activityInfo.packageName)
            }
            .filter { it.pkg != packageName && it.norm.isNotEmpty() }
            .distinctBy { it.pkg }
    }

    private fun editDistance(a: String, b: String): Int {
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]; dp[0] = i
            for (j in 1..b.length) {
                val tmp = dp[j]
                dp[j] = minOf(dp[j] + 1, dp[j - 1] + 1, prev + if (a[i - 1] == b[j - 1]) 0 else 1)
                prev = tmp
            }
        }
        return dp[b.length]
    }

    private fun findApp(spoken: String): AppEntry? {
        val apps = installedApps()
        val rawTarget = norm(spoken)
        if (rawTarget.isEmpty()) return null
        val targets = listOfNotNull(rawTarget, appAliases[spoken.trim()], appAliases[rawTarget]).distinct()

        for (t in targets) {
            apps.firstOrNull { it.norm == t }?.let { return it }
        }
        for (t in targets) {
            apps.filter { it.norm.startsWith(t) }.minByOrNull { it.norm.length }?.let { return it }
        }
        for (t in targets) {
            if (t.length >= 3) apps.filter { it.norm.contains(t) }.minByOrNull { it.norm.length }?.let { return it }
        }
        // speech-recognition slips ("whats up" / "spotifi"): closest spelling wins
        val t = rawTarget
        val best = apps.map { it to editDistance(t, it.norm) }.minByOrNull { it.second }
        if (best != null) {
            val limit = maxOf(1, maxOf(t.length, best.first.norm.length) / 4)
            if (best.second <= limit) return best.first
        }
        // sounds like: "instagrum", "yutube", "whats up" -> the app whose name sounds the same (only if clearly the best)
        if (rawTarget.length >= 4) {
            val ranked = apps.map { it to ContactMatcher.score(spoken, it.label) }.filter { it.second >= 0.85 }.sortedByDescending { it.second }
            if (ranked.isNotEmpty() && (ranked.size == 1 || ranked[0].second - ranked[1].second >= 0.05)) return ranked[0].first
        }
        return null
    }

    private fun openApp(spoken: String, quiet: Boolean = false): Boolean {
        val app = findApp(spoken)
        if (app == null) {
            if (!quiet) say("I could not find an app named $spoken")
            return false
        }
        val intent = packageManager.getLaunchIntentForPackage(app.pkg)
        if (intent != null && launch(intent)) {
            say("Opening ${app.label}")
            return true
        }
        if (!quiet) say("I could not open ${app.label}")
        return false
    }

    // ---------- Contacts: search + ask whom ----------

    private fun queryContacts(like: String): List<Contact> {
        val result = LinkedHashMap<String, Contact>()
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$like%"),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
        )?.use { cur ->
            while (cur.moveToNext()) {
                val n = cur.getString(0) ?: continue
                val num = cur.getString(1) ?: continue
                val key = num.filter { it.isDigit() }.takeLast(10)
                if (key.isNotEmpty() && !result.containsKey(key)) result[key] = Contact(n, num)
            }
        }
        return result.values.toList()
    }

    private fun findContacts(name: String): List<Contact> {
        var r = queryContacts(name)
        if (r.isNotEmpty()) {
            // "rama" also means Ramya Krishna: add contacts whose name sounds the same, so every candidate is offered
            val seen = r.map { it.number.filter { d -> d.isDigit() }.takeLast(10) }.toMutableSet()
            val extra = try { fuzzyContacts(name) } catch (e: Exception) { emptyList() }
            r = r + extra.filter { seen.add(it.number.filter { d -> d.isDigit() }.takeLast(10)) }
            return r
        }
        if (r.isEmpty()) {
            // "vinod kumar" not saved that way? try the individual words
            for (w in name.split(" ").filter { it.length >= 3 }.sortedByDescending { it.length }) {
                r = queryContacts(w)
                if (r.isNotEmpty()) break
            }
        }
        if (r.isEmpty()) r = fuzzyContacts(name)   // misheard name: match by sound
        return r
    }

    // Compare how names SOUND ("the worker" / "dwarka" -> Dwaraka)
    private fun fuzzyContacts(spoken: String): List<Contact> {
        val all = queryContacts("")
        if (all.isEmpty()) return all
        val names = all.map { it.name }
        // the phrase as heard + every other guess of the engine, with "call to" stripped off
        val callWord = rx("^.*?\\b(call|phone|dial)( to)?\\b")
        val guesses = (listOf(spoken) + heardAlts.map { it.replace(callWord, "").trim() })
            .filter { it.isNotBlank() }.distinct()
        var bestSet: Set<String> = emptySet()
        var bestScore = 0.0
        for (g in guesses) {
            val r = ContactMatcher.rank(g, names)
            if (r.isNotEmpty() && r[0].second > bestScore) { bestScore = r[0].second; bestSet = r.map { it.first }.toSet() }
        }
        return all.filter { it.name in bestSet }
    }

    // Contact names, cached, used to teach the Google recogniser the names you say
    @Volatile private var nameCache: List<String> = emptyList()
    @Volatile private var nameCacheAt = 0L
    private fun contactNames(): ArrayList<String> {
        try {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return ArrayList()
        } catch (e: Throwable) { return ArrayList() }
        if (System.currentTimeMillis() - nameCacheAt > 300_000 || nameCache.isEmpty()) {
            try {
                val set = LinkedHashSet<String>()
                contentResolver.query(ContactsContract.Contacts.CONTENT_URI,
                    arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use {
                    while (it.moveToNext() && set.size < 1000) it.getString(0)?.let { n -> set.add(n) }
                }
                nameCache = set.toList(); nameCacheAt = System.currentTimeMillis()
            } catch (e: Exception) { }
        }
        return ArrayList(nameCache)
    }

    private fun pickContact(name: String, what: String = "", action: (Contact) -> Unit) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            say("Please allow contacts permission in the ${AppInfo.NAME} app"); return
        }
        val list = findContacts(name)
        when {
            list.isEmpty() -> say("I could not find $name in your contacts")
            list.size == 1 -> action(list[0])
            else -> {
                val shown = list.take(6)
                pendingContacts = shown
                pendingAction = action
                pendingMisses = 0
                armPending()
                val options = shown.mapIndexed { i, ct -> "${i + 1}, ${labelFor(ct, shown)}" }.joinToString(". ")
                val ask = if (what.isEmpty()) "Say the number." else "Say the number to $what."
                say("I found ${list.size} contacts. $options. $ask")
            }
        }
    }

    private fun labelFor(c: Contact, all: List<Contact>): String =
        if (all.count { it.name == c.name } > 1)
            "${c.name}, number ending ${c.number.filter { it.isDigit() }.takeLast(2)}"
        else c.name

    // Clear number words first; sound-alikes only if nothing clear was heard
    private val strictNumbers = mapOf(
        "one" to 1, "first" to 1, "two" to 2, "second" to 2, "three" to 3, "third" to 3,
        "four" to 4, "fourth" to 4, "five" to 5, "fifth" to 5, "six" to 6, "sixth" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9
    )
    private val soundAlikes = mapOf(
        "won" to 1, "wan" to 1, "to" to 2, "too" to 2, "tu" to 2, "tree" to 3, "free" to 3, "tri" to 3, "thri" to 3,
        "for" to 4, "fore" to 4, "far" to 4, "fife" to 5, "hive" to 5, "sex" to 6, "ate" to 8
    )

    private fun parseChoice(text: String, size: Int, strictOnly: Boolean = false): Int? {
        val tokens = text.split(rx("[^a-z0-9]+")).filter { it.isNotEmpty() }
        if ("last" in tokens) return size
        for (t in tokens) {
            val digits = rx("^(\\d+)(st|nd|rd|th)?$").find(t)?.groupValues?.get(1)?.toIntOrNull()
            val n = digits ?: strictNumbers[t]
            if (n != null && n in 1..size) return n
        }
        if (strictOnly) return null
        for (t in tokens) {
            val n = soundAlikes[t]
            if (n != null && n in 1..size) return n
        }
        return null
    }

    private val choiceStopWords = setOf("call", "the", "please", "number", "want", "i", "to", "for", "a", "and", "of", "that", "this", "one", "ok", "okay")

    private fun handleChoice(heard: List<String>, list: List<Contact>) {
        if (heard.any { rx("\\b(cancel|nobody|none|never mind|stop)\\b").containsMatchIn(it) }) {
            clearPending.run(); handler.removeCallbacks(clearPending)
            say("Okay, cancelled")
            return
        }
        var chosen: Contact? = null
        for (text in heard) {
            val idx = parseChoice(text, list.size)
            if (idx != null) { chosen = list[idx - 1]; break }
        }
        if (chosen == null) {
            for (text in heard) {
                val words = text.split(rx("[^a-z0-9]+")).filter { it.length >= 2 && it !in choiceStopWords }
                if (words.isEmpty()) continue
                val matches = list.filter { c -> words.all { c.name.lowercase().contains(it) } }
                if (matches.size == 1) { chosen = matches[0]; break }
            }
        }
        if (chosen != null) {
            val action = pendingAction
            clearPending.run(); handler.removeCallbacks(clearPending)
            action?.invoke(chosen)
        } else {
            armPending()
            say("Sorry, say the number, like one, two or three")
        }
    }

    // ---------- Call ----------

    private fun dial(c: Contact) {
        say("Calling ${c.name}")
        val uri = Uri.fromParts("tel", c.number, null)
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
            try {
                // TelecomManager places the call even when the phone is locked
                getSystemService(TelecomManager::class.java).placeCall(uri, Bundle())
                return
            } catch (e: Exception) { /* fall through */ }
            if (launch(Intent(Intent.ACTION_CALL, uri))) return
        }
        launch(Intent(Intent.ACTION_DIAL, uri))
    }

    // ---------- WhatsApp ----------

    private fun whatsapp(c: String) {
        val cleaned = c.replace(rx("^(send )?(a )?(whatsapp )?(message )?(on whatsapp )?(to )?"), "").trim()
        val m = rx("^(.+?) (?:saying|that|message|as) (.+)$").find(cleaned)
        if (m == null) {
            say("Say it like: ${AppInfo.NAME} send WhatsApp to Vinod saying hello")
            return
        }
        val name = m.groupValues[1].trim()
        val text = m.groupValues[2].trim()
        val biz = waBiz
        pickContact(name, "send the message") { contact ->
            var digits = contact.number.filter { it.isDigit() }
            if (digits.length == 10) digits = defaultCountryCode + digits
            say("Sending WhatsApp to ${contact.name}")
            RiyaAccessibility.arm()
            val url = "https://wa.me/$digits?text=" + Uri.encode(text)
            val wi = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            waPkg(biz)?.let { wi.setPackage(it) }
            launch(wi)
        }
    }

    // ---------- Flashlight ----------

    private fun flashlight(c: String) {
        val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        if (id == null) { say("No flashlight found"); return }
        torchOn = if ("off" in c) false else if ("on" in c) true else !torchOn
        try {
            cm.setTorchMode(id, torchOn)
            say(if (torchOn) "Flashlight on" else "Flashlight off")
        } catch (e: Exception) { say("Could not control the flashlight") }
    }

    // ---------- Offline phone controls ----------

    private val numWords = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "thirteen" to 13,
        "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17, "eighteen" to 18, "nineteen" to 19
    )
    private val tensWords = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50, "sixty" to 60,
        "seventy" to 70, "eighty" to 80, "ninety" to 90
    )

    /** Pulls numbers out of speech, both "7 30" and "seven thirty" / "twenty five". */
    private fun parseNums(text: String): List<Int> {
        val out = ArrayList<Int>()
        val tokens = text.lowercase().split(rx("[^a-z0-9]+")).filter { it.isNotEmpty() }
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val digits = t.toIntOrNull()
            val tens = tensWords[t]
            val unit = numWords[t]
            if (digits != null) {
                out.add(digits)
            } else if (tens != null) {
                var v: Int = tens
                if (i + 1 < tokens.size) {
                    val u = numWords[tokens[i + 1]]
                    if (u != null && u in 1..9) { v += u; i++ }
                }
                out.add(v)
            } else if (unit != null && t != "oh") {
                out.add(unit)
            } else if (t == "oh") {
                out.add(0)
            }
            i++
        }
        return out
    }

    private fun isOnline(): Boolean = NetQuality.level(this) != NetQuality.Level.NONE

    private fun sysAction(action: Int, doneMsg: String) {
        val acc = RiyaAccessibility.instance
        if (acc == null) {
            say("Please turn on ${AppInfo.NAME} in Accessibility settings first.", true)
            return
        }
        acc.performGlobalAction(action)
        say(doneMsg)
    }

    // ---------- Pay by voice: PhonePe / Google Pay / Paytm / BHIM (stops at the UPI PIN, you type the PIN) ----------
    private class UpiApp(val pkg: String, val label: String)
    private val upiApps = mapOf(
        "paytm" to UpiApp("net.one97.paytm", "Paytm"),
        "phonepe" to UpiApp("com.phonepe.app", "PhonePe"),
        "gpay" to UpiApp("com.google.android.apps.nbu.paisa.user", "Google Pay"),
        "bhim" to UpiApp("in.org.npci.upiapp", "BHIM")
    )
    private val payExec = Executors.newSingleThreadExecutor()
    @Volatile private var payAbort = false

    private fun upiKey(s: String): String? {
        val n = s.lowercase().replace(rx("[^a-z]"), "")
        return when {
            n.contains("paytm") || n.contains("paytem") || n.contains("paytn") ||
                rx("^pay(t|te|tea|tee|tem|tim|tm|tame|team|teem)m?$").matches(n) -> "paytm"      // "pay team", "pay t m" ...
            n.contains("phonepe") || n.contains("phonepay") || n.contains("fonepe") || n.contains("phonepea") ||
                n.contains("fonepay") || n.contains("phonepi") || n == "phonep" -> "phonepe"
            n.contains("gpay") || n.contains("googlepay") || n.contains("googlepe") || n.contains("gepay") ||
                n.contains("jeepay") || n.contains("geepay") || n.contains("googlepai") || n == "gpe" -> "gpay"
            n.contains("bhim") || n.contains("bheem") || n == "beam" || n == "bim" -> "bhim"
            else -> null
        }
    }

    private val amtUnits = setOf("hundred", "thousand", "lakh", "lakhs", "k")
    private fun isAmtToken(t: String) =
        t.matches(rx("\\d[\\d,.]*k?")) || numWords.containsKey(t) || tensWords.containsKey(t) || t in amtUnits

    /** "5k", "5000", "five thousand", "two thousand five hundred" -> number. */
    private fun parseAmount(text: String): Int? {
        val t = text.lowercase().replace(",", "")
        rx("(\\d+(?:\\.\\d+)?)\\s*(thousand|hundred|lakhs?|k)\\b").find(t)?.let {
            val mul = when (it.groupValues[2]) { "hundred" -> 100.0; "thousand", "k" -> 1000.0; else -> 100000.0 }
            return (it.groupValues[1].toDouble() * mul).toInt()
        }
        rx("\\d+").find(t)?.let { return it.value.toInt() }
        var total = 0
        var cur = 0
        var any = false
        var prevUnit = false         // "two fifty" is said for 250, "seven fifty" for 750
        for (w in t.split(rx("[^a-z]+")).filter { it.isNotEmpty() }) {
            val u = numWords[w]
            val tn = tensWords[w]
            val unitNow = u != null && w != "oh" && u in 1..9
            when {
                tn != null -> { cur = if (prevUnit && cur in 1..9) cur * 100 + tn else cur + tn; any = true }
                u != null && w != "oh" -> { cur += u; any = true }
                w == "hundred" -> { cur = maxOf(cur, 1) * 100; any = true }
                w == "thousand" -> { total += maxOf(cur, 1) * 1000; cur = 0; any = true }
                w == "lakh" || w == "lakhs" -> { total += maxOf(cur, 1) * 100000; cur = 0; any = true }
            }
            prevUnit = unitNow
        }
        return if (any) total + cur else null
    }

    private class PayCmd(val app: String, val name: String, val amount: Int)

    /** "open paytm send vinod 5000" / "send 5000 to vinod on phonepe" / "gpay pay vinod 2000 rupees". */
    private fun payParse(c0: String): PayCmd? {
        // "\u20b9500", "500 rs", "rs. 500", "500/-" -> "500"
        val c = c0.replace("\u20b9", " ")
            .replace(rx("(\\d)\\s*(?:/-|rs\\.?|rupees?|inr)(?=\\s|$)"), "$1")
            .replace(rx("\\b(?:rs\\.?|inr)\\s*(?=\\d)"), "")
            .replace(rx("\\s+"), " ").trim()
        var appKey: String? = null
        var rest: String? = null
        // try every "send / pay / transfer" word as the split, so "open Google Pay send 500 to Vinod" and "Phone Pay" work too
        val verbRe = rx("\\s+(?:and |then )?(?:send|pay|transfer)\\s+")
        var from = 0
        while (appKey == null) {
            val vm = verbRe.find(c, from) ?: break
            val before = c.substring(0, vm.range.first).replace(rx("^(?:open |launch |start )"), "")
            val k = upiKey(before)
            if (k != null) { appKey = k; rest = c.substring(vm.range.last + 1) }
            from = vm.range.first + 1
        }
        if (appKey == null) {
            rx("^(?:send|pay|transfer)\\s+(.+?)\\s+(?:on|in|using|via|through|with)\\s+(.+)$").find(c)?.let {
                val k = upiKey(it.groupValues[2])
                if (k != null) { appKey = k; rest = it.groupValues[1] }
            }
        }
        val a = appKey ?: return null
        val tokens = (rest ?: return null).split(" ").filter { it.isNotEmpty() && it !in setOf("to", "rupees", "rupee", "rs", "for", "rs.", "and") || it == "and" }
            .filter { it !in setOf("to", "rupees", "rupee", "rs", "for", "rs.", "please", "now", "only", "amount", "of") }
        // the amount is the run of number words at the end (or at the start) of what remains
        var s0 = tokens.size
        while (s0 > 0 && isAmtToken(tokens[s0 - 1])) s0--
        val name: String
        val amtText: String
        if (s0 < tokens.size) {
            name = tokens.subList(0, s0).joinToString(" ")
            amtText = tokens.subList(s0, tokens.size).joinToString(" ")
        } else {
            var e0 = 0
            while (e0 < tokens.size && isAmtToken(tokens[e0])) e0++
            if (e0 == 0) return null
            amtText = tokens.subList(0, e0).joinToString(" ")
            name = tokens.subList(e0, tokens.size).joinToString(" ")
        }
        val amount = parseAmount(amtText) ?: return null
        if (name.isBlank()) return null
        return PayCmd(a, name.trim(), amount)
    }

    private fun startPay(p: PayCmd) {
        val app = upiApps[p.app] ?: return
        if (!pkgInstalled(app.pkg)) { say("${app.label} is not installed on this phone."); return }
        if (RiyaAccessibility.instance == null) { say("Please turn on ${AppInfo.NAME} in Accessibility settings first, so I can fill the payment."); return }
        if (p.amount <= 0 || p.amount > 100000) { say("I heard ${p.amount} rupees. That is not a valid amount. Please say it again."); return }
        pickContact(p.name, "pay") { ct -> confirmPay(app, ct, p.amount) }
    }

    private val payYesRe = rx("^(yes|yeah|yep|yup|ya|haa|haan|han|ha|ok|okay|confirm|proceed|do it|go ahead|correct|sure|right|avunu|sare)\\b")
    private val payNoRe = rx("\\b(no|nope|cancel|stop|dont|don'?t|wait|never ?mind)\\b")

    private fun confirmPay(app: UpiApp, c: Contact, amount: Int, tries: Int = 0) {
        pendingFreeText = { ans ->
            val alts = (listOf(ans) + heardAlts).map { it.lowercase().trim(' ', '.', ',', '!') }
            when {
                alts.any { payYesRe.containsMatchIn(it) } -> runPay(app, c, amount)
                alts.any { payNoRe.containsMatchIn(it) } || tries >= 2 -> say("Payment cancelled.")
                else -> confirmPay(app, c, amount, tries + 1)      // noise or something else: ask again, at most twice
            }
        }
        freeUntil = System.currentTimeMillis() + 25000L
        say("Pay $amount rupees to ${c.name} using ${app.label}. Say yes to confirm.")
    }

    private val pinWords = listOf("enter upi pin", "enter your upi pin", "enter 4-digit upi pin", "enter 6-digit upi pin", "enter 4 digit upi pin", "enter 6 digit upi pin")
    private val homeKeys = listOf("pay contacts", "pay contact", "to contact", "pay to contact", "to mobile number", "pay phone number",
        "pay anyone", "new payment", "send money", "pay by name", "mobile number or contact", "contact or number",
        "select contact", "pay mobile", "to upi", "search")

    private fun runPay(app: UpiApp, c: Contact, amount: Int) {
        payAbort = false
        lastHint = ""
        lastReply = ""
        handler.post {
            val i = packageManager.getLaunchIntentForPackage(app.pkg)
            if (i != null) launch(i)
        }
        payExec.execute {
            val acc = RiyaAccessibility.instance ?: return@execute
            val digits = c.number.filter { it.isDigit() }.takeLast(10)
            val first = c.name.lowercase().trim().split(" ").first().filter { it.isLetterOrDigit() }
            val amt = amount.toString()
            var searched = false
            var picked = false
            var amountSet = false
            var payClicks = 0
            var blank = 0
            var searchTicks = 0
            var finished = false
            var aborted = false
            var appPinTries = 0
            val appPin: String? = if (unlockAllowed()) PinVault.load(this) else null     // for the payment app's own lock only
            val end = System.currentTimeMillis() + 70000L
            try { Thread.sleep(2500) } catch (e: InterruptedException) { return@execute }
            while (System.currentTimeMillis() < end && running && !payAbort) {
                try { Thread.sleep(800) } catch (e: InterruptedException) { return@execute }
                if (acc.screenHas(pinWords)) { finished = true; break }          // PIN screen: stop here, never touch it
                // the payment app asks to be unlocked (app PIN / screen lock): type the saved phone PIN, at most twice.
                // A screen that mentions UPI, a bank or an amount is never treated as a lock screen.
                if (appPin != null && appPinTries < 2 && acc.onAppLockScreen()) {
                    appPinTries++
                    acc.typeAppPin(appPin)
                    continue
                }
                val nodes = acc.allNodes().size
                if (payClicks > 0 && nodes < 4) { if (++blank >= 3) { finished = true; break } } else blank = 0
                if (!amountSet) {
                    val ed = acc.editableNode(listOf("amount"))
                    val onAmount = ed != null || (picked && acc.screenHas(listOf("\u20b9")) && acc.editableNode(emptyList()) != null)
                    if (onAmount) {
                        val target = ed ?: acc.editableNode(emptyList())
                        val whoOk = acc.screenHas(listOf(first)) || (digits.length >= 4 && acc.screenHas(listOf(digits.takeLast(4))))
                        if (!whoOk) { aborted = true; break }                    // not sure who is being paid: stop
                        if (target != null && acc.setText(target, amt)) { amountSet = true; picked = true }
                        continue
                    }
                }
                if (amountSet) {
                    if (payClicks < 4) {
                        val ok = acc.clickLabel(listOf("proceed to pay", "pay \u20b9$amt", "pay rs $amt", "send \u20b9$amt", "proceed", "pay", "send", "next", "continue"), true) ||
                            acc.clickLabel(listOf("pay \u20b9", "proceed to pay"), false)
                        if (ok) payClicks++
                    }
                    continue
                }
                if (!picked) {
                    val ed = acc.editableNode(listOf("search", "name", "number", "contact", "phone", "mobile", "upi"))
                    if (ed != null) {
                        if (!searched) {
                            if (acc.setText(ed, digits)) searched = true
                        } else {
                            searchTicks++
                            if (acc.clickLabel(listOf(first), false) || (digits.length >= 4 && acc.clickLabel(listOf(digits.takeLast(4)), false))) picked = true
                            else if (searchTicks >= 4) acc.clickLabel(listOf("proceed", "next", "continue"), true)
                        }
                        continue
                    }
                    acc.clickLabel(homeKeys, false)
                }
            }
            handler.post {
                when {
                    payAbort -> { }
                    finished -> { tick(60); say("Please enter your UPI PIN.") }
                    aborted -> say("I could not confirm who the payment is for on screen, so I stopped. Please check and continue yourself.")
                    else -> {
                        lastHint = "Payment steps stopped. Screen: " + acc.screenLabels(14).joinToString(" | ")
                        notifyUi()
                        say("I could not complete the payment steps. Please finish it on screen.")
                    }
                }
            }
        }
    }

    // ---------- Music by voice: stop / start in ANY music app (Spotify, JioSaavn, PLAYit, YouTube Music ...) ----------
    private val musicStopRe = Regex(
        "^(?:stop|pause|turn off|switch off|shut off|kill|quiet)(?: playing)?(?: the| this| that| my)? ?(?:music|songs?|playing|playback|audio|spotify|saavn|playit)(?: please| now)?$" +
        "|^(?:music|songs?) (?:stop|off|pause)$"
    )
    private val musicStartRe = Regex(
        "^(?:please )?(?:start|begin|resume|continue|play|turn on|put on)(?: playing)?(?: some| my| the| a| any)?(?: music| songs?| playlist)?" +
        "(?: please| now)?(?: (?:on|in|using|with) (.+))?$"
    )
    private val musicLabels = listOf("spotify", "jiosaavn", "youtubemusic", "gaana", "wynk", "amazonmusic", "playit", "resso", "applemusic", "hungama", "samsungmusic", "musicplayer", "music")
    private val musicNextRe = Regex(
        "^(?:please )?(?:play |go to |skip to |switch to |change to )?(?:the |a )?next (?:song|songs|track)(?: please| now)?$" +
        "|^skip (?:the |this )?(?:song|track)(?: please| now)?$"
    )
    private val musicPrevRe = Regex(
        "^(?:please )?(?:play |go to |go back to |skip to )?(?:the )?(?:previous|last|earlier) (?:song|track)(?: please| now)?$" +
        "|^(?:go )?back (?:one )?(?:song|track)$"
    )
    @Volatile private var musicHitAt = 0L

    /** "stop" or "start" plus the app named in the sentence (blank = automatic). */
    private fun musicParse(c: String): Pair<String, String>? {
        if (musicStopRe.matches(c)) return "stop" to ""
        if (musicNextRe.matches(c)) return "next" to ""
        if (musicPrevRe.matches(c)) return "previous" to ""
        val m = musicStartRe.matchEntire(c) ?: return null
        val app = m.groupValues[1].trim()
        if (app.isEmpty() && !rx("\\b(music|songs?|playlist)\\b").containsMatchIn(c)) return null   // bare "play" stays a video command
        return "start" to app
    }

    /** The music app to use: the one named, else the one chosen in the app, else Spotify, then the other known players. */
    private fun musicApp(named: String): AppEntry? {
        val apps = installedApps()
        if (named.isNotBlank()) {
            var n = norm(named).replace("savan", "saavn").replace("saavan", "saavn")
            if (n == "saavn" || n == "jiosaavn" || n == "jio") n = "jiosaavn"
            if (n == "ytmusic" || n == "youtubemusic") n = "youtubemusic"
            apps.firstOrNull { it.norm == n }?.let { return it }
            apps.firstOrNull { n.length >= 4 && it.norm.length >= 4 && (it.norm.contains(n) || n.contains(it.norm)) }?.let { return it }
            return null
        }
        val pref = prefs().getString("music_app", "").orEmpty()
        if (pref.isNotEmpty()) apps.firstOrNull { it.pkg == pref }?.let { return it }
        for (l in musicLabels) apps.firstOrNull { it.norm.contains(l) }?.let { return it }
        return null
    }

    /** Silent (small buzz): pauses whatever is playing, in any app. */
    private fun pauseMusic() {
        lastHint = ""
        lastReply = ""
        val acc = RiyaAccessibility.instance
        val locked = isPhoneLocked()
        typeExec.execute {
            val am = getSystemService(AudioManager::class.java)
            mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            Thread.sleep(450)
            if (am.isMusicActive) { mediaKey(KeyEvent.KEYCODE_MEDIA_STOP); Thread.sleep(450) }
            if (am.isMusicActive) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); Thread.sleep(450) }
            if (am.isMusicActive && acc != null && !locked) acc.clickLabel(listOf("pause"), true)
            handler.post { tick(40); lastReply = if (am.isMusicActive) "" else "Music paused"; notifyUi() }
        }
    }

    /** Next / previous song in any music app. If music was paused it starts playing; if no app is open it opens one. */
    private fun musicSkip(next: Boolean) {
        lastHint = ""
        lastReply = ""
        typeExec.execute {
            val am = getSystemService(AudioManager::class.java)
            if (next) mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            else {
                mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)      // first press restarts the song if it already played a few seconds,
                Thread.sleep(350)
                mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS)      // second press goes to the real previous song
            }
            Thread.sleep(700)
            if (!am.isMusicActive) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); Thread.sleep(800) }
            handler.post {
                if (am.isMusicActive) tick(30) else startMusic("")      // nothing was open: open the music app and play
            }
        }
    }

    /** Resumes music, or opens the music app (Spotify by default) and starts playing by itself. */
    private fun startMusic(named: String) {
        lastHint = ""
        lastReply = ""
        val acc = RiyaAccessibility.instance
        typeExec.execute {
            val am = getSystemService(AudioManager::class.java)
            if (named.isBlank()) {
                if (!am.isMusicActive) { mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY); Thread.sleep(800) }   // something was paused: resume it
                if (am.isMusicActive) { handler.post { tick(30) }; return@execute }
            } else if (am.isMusicActive) { mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE); Thread.sleep(300) }
            val app = musicApp(named)
            if (app == null) {
                handler.post { say(if (named.isBlank()) "I could not find a music app on this phone." else "I could not find $named on this phone.", true) }
                return@execute
            }
            // 1) empty search = "just play something": most players start straight away; 2) plain open
            val s = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(app.pkg)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, "")
            }
            var opened = launch(s)
            if (!opened) { val i = packageManager.getLaunchIntentForPackage(app.pkg); opened = i != null && launch(i) }
            if (!opened) { handler.post { say("I could not open " + app.label, true) }; return@execute }
            Thread.sleep(2500)
            for (attempt in 0..2) {
                if (am.isMusicActive) break
                when (attempt) {
                    1 -> if (acc != null) acc.clickLabel(listOf("play", "shuffle play", "play all", "resume"), true)
                    else -> mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                }
                Thread.sleep(1500)
            }
            handler.post {
                if (am.isMusicActive) tick(30)
                else say("I opened " + app.label + ". If music did not start, tap play once.", true)
            }
        }
    }

    /** Music guard heard "stop music" / "next song". With Voice Match on, only your voice is accepted. */
    @Volatile private var mediaNameAt = 0L
    @Volatile private var duckedFrom = -1
    private val unduckRun = object : Runnable {
        override fun run() {
            if (speaking || thinking) { handler.postDelayed(this, 1500L); return }
            restoreDuck()
        }
    }

    /** Lowers the video / music volume so you can be heard and understood; restoreDuck() brings it back. */
    private fun duckMedia() {
        if (!prefs().getBoolean("duck_media", false)) return      // OFF by default: video / music volume is never touched
        try {
            val am = getSystemService(AudioManager::class.java)
            if (duckedFrom < 0) {
                val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                if (v <= 2) return
                duckedFrom = v
                am.setStreamVolume(AudioManager.STREAM_MUSIC, maxOf(1, v / 5), 0)
            }
            handler.removeCallbacks(unduckRun)
            handler.postDelayed(unduckRun, 7000L)
        } catch (e: Exception) { }
    }

    private fun restoreDuck() {
        handler.removeCallbacks(unduckRun)
        val v = duckedFrom
        if (v < 0) return
        duckedFrom = -1
        try { getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } catch (e: Exception) { }
    }

    /** Bare "next" / "previous" (no name) may act when: a song word was said, a reels app is in front, or a media command was just given. Call off the main thread. */
    private fun bareMediaAllowed(song: Boolean): Boolean {
        if (song) return true
        if (System.currentTimeMillis() < mediaUntil) return true
        if (!prefs().getBoolean("bare_media", true)) return false
        // sound is playing (this is only reached then): a lone "next" is yours to use, reels screen detected or not
        return true
    }

    /** The tiny media-word recogniser heard her name or "next / previous / stop music / play next song" - works even when a video is loud. */
    private fun mediaGuardHit(h: MediaWords.Hit) {
        if (!running || speaking || typing || enrolling || inCall || !prefs().getBoolean("music_guard", true)) return
        val now = System.currentTimeMillis()
        if (h.kind == "name") {
            // only her name so far: wait a moment; if no command follows, lower the sound so she can hear the rest and answer
            if (now - mediaNameAt < 4000L) return
            mediaNameAt = now
            tick(20)
            handler.postDelayed({ if (running && !speaking && partialHitAt < now) duckMedia() }, 650L)
            return
        }
        if (now - partialHitAt < 1800L) return
        val run = {
            partialHitAt = System.currentTimeMillis()
            musicHitAt = partialHitAt
            ears?.flushNow = true
            conversationUntil = 0
            when (h.kind) {
                "stop" -> pauseMusic()
                "next" -> if (h.song) musicSkip(true) else mediaControl("next")
                "previous" -> if (h.song) musicSkip(false) else mediaControl("previous")
                "pause" -> mediaControl("pause")
                "play" -> mediaControl("play")
                else -> { }
            }
        }
        val e = ears
        typeExec.execute {
            val ok = h.named || h.kind == "stop" || bareMediaAllowed(h.song)
            if (!ok) return@execute
            handler.post {
                if (voiceLockOn() && e?.speakerReady == true) {
                    handler.postDelayed({ if (running && isMyVoice(e.lastSpk, e.lastSpkFrames, true)) run() }, 900L)
                } else run()
            }
        }
    }

    // ---------- Videos / reels playing: never interrupt them, never listen to them ----------
    private val mediaRe = Regex(
        "^(next|next (reel|video|short|shorts|one|song)|skip( this| it)?|swipe up|next (one )?please|" +
        "previous|previous (reel|video|short|shorts|one|song)|last (one|reel|video)|go to previous|swipe down|" +
        "pause|pause (it|video|reel|short|song|music|playing)|hold on|freeze|" +
        "play|resume|continue|unpause|play (it|video|reel|short)|start playing|" +
        "mute|unmute|mute (it|video|reel)|unmute (it|video|reel))$"
    )
    private val nextRe = rx("^(next|next .*|skip.*|swipe up)$")
    private val prevRe = rx("^(previous.*|last .*|go to previous|swipe down)$")
    private val pauseRe = rx("^(pause.*|hold on|freeze)$")
    private val playRe = rx("^(play|resume|continue|unpause|play (it|video|reel|short)|start playing)$")
    @Volatile private var mediaUntil = 0L        // after one video command, bare "next" / "previous" work without my name for a while
    @Volatile private var volBeforeMute = 0
    private var switchedForMedia = false

    /** Speech engines mishear the short words: "nest" -> next, "paws" -> pause, "mood" -> mute ... Used only if the result is a real media command. */
    private fun fixMediaWord(c: String): String {
        if (mediaRe.matches(c)) return c
        val map = mapOf("nest" to "next", "necks" to "next", "text" to "next", "nex" to "next", "nexed" to "next", "nexts" to "next",
            "nextone" to "next one", "next1" to "next one", "mex" to "next",
            "previews" to "previous", "previus" to "previous", "privious" to "previous", "pervious" to "previous", "previou" to "previous",
            "paws" to "pause", "pores" to "pause", "pass" to "pause", "paused" to "pause", "pose" to "pause", "paus" to "pause",
            "mood" to "mute", "moot" to "mute", "mutes" to "mute", "muted" to "mute", "meet" to "mute",
            "won" to "one", "wan" to "one", "on" to "one", "when" to "one", "1" to "one",
            "reels" to "reel", "videos" to "video", "shorts" to "short")
        var w = c.trim().split(" ").filter { it.isNotEmpty() }.map { it.trim('.', ',', '!', '?', ';', ':') }
            .flatMap { (map[it] ?: it).split(" ") }
        w = w.filter { it.isNotEmpty() && it != "please" && it != "now" }
        val joined = w.joinToString(" ").replace("un mute", "unmute").replace("go back", "previous").replace("back one", "previous one")
        return if (mediaRe.matches(joined)) joined else c
    }
    private var mediaQuietSince = 0L

    private fun isMediaPlaying(): Boolean = try {
        !speaking && getSystemService(AudioManager::class.java).isMusicActive
    } catch (e: Exception) { false }

    private fun mediaKey(code: Int) {
        try {
            val am = getSystemService(AudioManager::class.java)
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        } catch (e: Exception) { }
    }

    /** Silent (a small buzz): next / previous reel, pause, play, mute. */
    private fun mediaControl(c0: String) {
        restoreDuck()
        val c = fixMediaWord(c0)
        mediaUntil = System.currentTimeMillis() + 25000L
        lastHint = ""
        lastReply = ""
        val acc = RiyaAccessibility.instance
        val locked = isPhoneLocked()
        if (acc == null && !locked) { lastHint = "To press next / pause inside Reels and Shorts, switch ${AppInfo.NAME} on in Accessibility."; notifyUi() }
        typeExec.execute {
            val am = getSystemService(AudioManager::class.java)
            var how = ""
            when {
                c.startsWith("unmute") -> try {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
                    if (am.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, if (volBeforeMute > 0) volBeforeMute else max / 2, 0)
                    }
                } catch (e: Exception) { }
                c.startsWith("mute") -> try {
                    val v = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                    if (v > 0) volBeforeMute = v
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)
                    if (!am.isStreamMute(AudioManager.STREAM_MUSIC) && am.getStreamVolume(AudioManager.STREAM_MUSIC) > 0)
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)       // phones that ignore ADJUST_MUTE
                } catch (e: Exception) { }
                nextRe.matches(c) || prevRe.matches(c) -> {
                    val up = nextRe.matches(c)
                    val word = if (up) "Next" else "Previous"
                    if (acc != null && !locked && acc.looksLikeReels()) { acc.swipe(up); how = "$word: swiped the reel" }
                    else if (acc != null && !locked && acc.foregroundPkg() == "com.google.android.youtube") {
                        if (acc.clickLabel(listOf(if (up) "next video" else "previous video"), false)) how = "$word: pressed the player button"
                        else { acc.swipe(up); how = "$word: swiped (YouTube Shorts)" }
                    }
                    else {
                        mediaKey(if (up) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS)
                        how = "$word: sent the media key" + (if (acc == null) " (Accessibility is OFF, so reels cannot be swiped)" else "")
                    }
                }
                pauseRe.matches(c) -> {
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
                    Thread.sleep(450)
                    if (am.isMusicActive && acc != null && !locked) acc.tapCenter()      // Instagram reels ignore media keys
                }
                playRe.matches(c) -> {
                    mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)
                    Thread.sleep(450)
                    if (!am.isMusicActive && acc != null && !locked) acc.tapCenter()
                }
            }
            handler.post { tick(25); if (how.isNotEmpty()) { lastHint = how; notifyUi() } }
        }
    }

    private val mediaWatch = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                val am0 = getSystemService(AudioManager::class.java)
                if (am0.mode == AudioManager.MODE_IN_COMMUNICATION) { if (!inCall) enterCallMode(true) }     // WhatsApp / Meet call
                else if (inCall && voipCall) exitCallMode()
                if (inCall) { ears?.musicMode = false; handler.postDelayed(this, 1500L); return }
                val playing = isMediaPlaying()
                ears?.musicMode = playing && prefs().getBoolean("music_guard", true)
                if (playing) mediaQuietSince = 0L
                if (playing && !useVosk && !speaking && !thinking && !switchedForScreen) {
                    // Google's recogniser takes audio focus and pauses videos; the offline mic does not
                    handler.removeCallbacks(listenWatchdog)
                    try { recognizer?.cancel() } catch (e: Exception) { }
                    resetRecognizer()
                    switchedForMedia = true
                    useVosk = true
                    engineInfo = "Hearing: offline (video playing, so it is not interrupted)"
                    startOfflineEars()
                } else if (!playing && switchedForMedia && !speaking) {
                    if (mediaQuietSince == 0L) mediaQuietSince = System.currentTimeMillis()
                    if (System.currentTimeMillis() - mediaQuietSince > 15000L && !isPhoneLocked()) {
                        switchedForMedia = false
                        ears?.stop()
                        ears = null
                        useVosk = wantVosk()
                        if (useVosk) startOfflineEars() else { engineInfo = "Hearing: Google speech"; startListening() }
                    }
                }
            } catch (e: Exception) { }
            try { syncEars() } catch (e: Exception) { }
            handler.postDelayed(this, 2000L)
        }
    }

    /** Earbuds plugged in / taken out, Voice Match switched: move between Google and on-phone ears when she is idle. */
    private fun syncEars() {
        if (!running || inCall || liveOn || speaking || thinking || enrolling || testing || typing || switchedForScreen || switchedForMedia) return
        if (VoiceTrain.pending != null || prefs().getBoolean("voice_enroll", false)) return
        val want = wantVosk()
        if (want == useVosk) return
        handler.removeCallbacks(listenWatchdog)
        try { recognizer?.cancel() } catch (e: Exception) { }
        resetRecognizer()
        ears?.stop()
        ears = null
        useVosk = want
        engineInfo = if (useVosk) (if (earbudsQuiet()) "Hearing: phone mic (earbuds connected, music stays clear)" else "Hearing: on-phone") else "Hearing: Google speech"
        notifyUi()
        if (useVosk) startOfflineEars() else startListening()
    }

    // ---------- Screen off / locked: Google speech goes quiet, so use the offline mic then ----------
    private var screenReceiver: BroadcastReceiver? = null
    private var switchedForScreen = false

    private fun registerScreenWatcher() {
        try {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    when (i?.action) {
                        Intent.ACTION_SCREEN_OFF -> handler.post { onScreenOff() }
                        Intent.ACTION_USER_PRESENT -> handler.post { onScreenOn() }
                        Intent.ACTION_SCREEN_ON -> handler.post { if (isPhoneLocked()) onScreenOff() }
                    }
                }
            }
            val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_ON) }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED) else registerReceiver(r, f)
            screenReceiver = r
        } catch (e: Exception) { }
    }

    private fun onScreenOff() {
        if (!running || useVosk) return
        handler.removeCallbacks(listenWatchdog)
        try { recognizer?.cancel() } catch (e: Exception) { }
        resetRecognizer()
        switchedForScreen = true
        useVosk = true
        engineInfo = "Hearing: offline (screen off)"
        startOfflineEars()
    }

    private fun onScreenOn() {
        try { missedRemind(true) } catch (e: Exception) { }
        if (!running || !switchedForScreen) return
        switchedForScreen = false
        if (inCall) return
        ears?.stop()
        ears = null
        useVosk = wantVosk()
        handler.postDelayed({
            if (!running) return@postDelayed
            if (useVosk) startOfflineEars()
            else { engineInfo = "Hearing: Google speech"; startListening() }
        }, 120L)
    }

    @Volatile private var clearOnUnlock = false
    private var unlockReceiver: BroadcastReceiver? = null

    private fun isPhoneLocked(): Boolean = try {
        (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked
    } catch (e: Exception) { false }

    private fun killBackgroundApps() {
        try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            for (a in installedApps()) {
                if (a.pkg != packageName) {
                    try { am.killBackgroundProcesses(a.pkg) } catch (e: Exception) { }
                }
            }
        } catch (e: Exception) { }
    }

    // When the phone is unlocked after a "close all" asked on the lock screen, finish clearing the recent list
    private fun registerUnlockWatcher() {
        try {
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    val pend = afterUnlockCmd
                    afterUnlockCmd = null
                    if (pend != null && System.currentTimeMillis() < afterUnlockUntil) {
                        handler.postDelayed({ if (running) handle(pend) }, 450L)
                    }
                    if (!clearOnUnlock) return
                    clearOnUnlock = false
                    io.execute {
                        Thread.sleep(1200)
                        val ok = RiyaAccessibility.instance?.clearRecents() ?: false
                        handler.post { if (running) say(if (ok) "Recent apps cleared." else "I could not clear the recent list.", true) }
                    }
                }
            }
            val f = IntentFilter(Intent.ACTION_USER_PRESENT)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, f, Context.RECEIVER_EXPORTED) else registerReceiver(r, f)
            unlockReceiver = r
        } catch (e: Exception) { }
    }

    private fun closeAllApps() {
        val acc = RiyaAccessibility.instance
        if (isPhoneLocked()) {
            // Android does not let any app touch the recent-apps screen while locked, so stop the apps now
            // and clear the list the moment the phone is unlocked.
            io.execute { killBackgroundApps() }
            if (acc != null) clearOnUnlock = true
            say(if (acc != null) "The phone is locked, so I stopped the background apps. I will clear the recent list when you unlock."
                else "The phone is locked, so I stopped the background apps. Turn on ${AppInfo.NAME} in Accessibility to clear the recent list too.", true)
            return
        }
        say("Closing all apps.")
        io.execute {
            killBackgroundApps()
            val cleared = if (acc != null) acc.clearRecents() else false
            handler.post {
                if (!running) return@post
                val msg = when {
                    cleared -> "All apps are closed."
                    acc == null -> "I stopped the background apps. Turn on ${AppInfo.NAME} in Accessibility to clear the recent list too."
                    else -> "I stopped the background apps, but I could not clear the recent list on this phone."
                }
                say(msg, true)
            }
        }
    }

    private fun setAlarm(c: String) {
        val nums = parseNums(c)
        if (nums.isEmpty()) { say("Tell me the time, for example set alarm for seven thirty a m", true); return }
        var h = nums[0]
        var m = 0
        if (nums.size > 2 && nums[1] == 0) m = nums[2]
        else if (nums.size > 1) m = nums[1]
        val pm = rx("\\b(p m|pm|evening|night|afternoon)\\b").containsMatchIn(c)
        val am = rx("\\b(a m|am|morning)\\b").containsMatchIn(c)
        if (pm && h < 12) h += 12
        if (am && h == 12) h = 0
        if (h > 23 || m > 59) { say("I did not get that time. Please say it again.", true); return }
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, m)
            .putExtra(AlarmClock.EXTRA_MESSAGE, assistantName)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (launch(i)) {
            val shown = SimpleDateFormat("h:mm a", Locale.getDefault()).format(
                java.util.Calendar.getInstance().apply { set(java.util.Calendar.HOUR_OF_DAY, h); set(java.util.Calendar.MINUTE, m) }.time)
            say("Alarm set for $shown", true)
        } else say("I could not find a clock app", true)
    }

    private fun setTimer(c: String) {
        val nums = parseNums(c)
        var secs = -1
        if ("half an hour" in c || "half hour" in c) secs = 1800
        else {
            val n = nums.firstOrNull() ?: if (rx("\\b(an|a|one) (hour|minute)\\b").containsMatchIn(c)) 1 else null
            if (n != null) {
                val unit = when {
                    "hour" in c -> 3600
                    "second" in c -> 1
                    else -> 60
                }
                secs = n * unit
            }
        }
        if (secs <= 0) { say("For how long? Say for example set a timer for five minutes", true); return }
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, secs)
            .putExtra(AlarmClock.EXTRA_MESSAGE, assistantName)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        if (launch(i)) {
            val spoken = if (secs % 3600 == 0) "${secs / 3600} hour" else if (secs % 60 == 0) "${secs / 60} minute" else "$secs second"
            say("Timer set for $spoken", true)
        } else say("I could not find a clock app", true)
    }

    private fun openSettingsFor(c: String) {
        val i = when {
            "bluetooth" in c -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
            "brightness" in c -> Intent(Settings.ACTION_DISPLAY_SETTINGS)
            "airplane" in c || "flight" in c -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)
            "location" in c || "gps" in c -> Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "hotspot" in c -> Intent(Settings.ACTION_WIRELESS_SETTINGS)
            else -> if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                    else Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        if (launch(i)) say("Opening it. Android needs you to tap the switch yourself.", true)
        else say("I could not open that setting", true)
    }

    private fun playLocal(song: String) {
        say("No internet, so I will play music stored on your phone.")
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, song)
        }
        if (!launch(i)) {
            val j = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
            if (!launch(j)) say("I could not find a music player on this phone", true)
        }
    }

    // ---------- Volume ----------

    private fun volume(c: String) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val stream = AudioManager.STREAM_MUSIC
        val percent = parseNums(c).firstOrNull()
        when {
            "unmute" in c -> am.setStreamVolume(stream, max / 2, AudioManager.FLAG_SHOW_UI)
            "mute" in c -> am.setStreamVolume(stream, 0, AudioManager.FLAG_SHOW_UI)
            percent != null -> am.setStreamVolume(stream, (percent.coerceIn(0, 100) * max / 100), AudioManager.FLAG_SHOW_UI)
            "max" in c || "full" in c -> am.setStreamVolume(stream, max, AudioManager.FLAG_SHOW_UI)
            "up" in c || "increase" in c || "raise" in c || "louder" in c || "high" in c -> {
                repeat(2) { am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI) }
            }
            "down" in c || "decrease" in c || "lower" in c || "low" in c || "reduce" in c -> {
                repeat(2) { am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI) }
            }
            else -> { say("Say volume up, down, mute, or a number"); return }
        }
        say("Volume " + (am.getStreamVolume(stream) * 100 / max) + " percent")
    }

    // ---------- Other actions ----------

    private fun launch(intent: Intent): Boolean = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }

    // ---------- Gemini Live: real-time voice chat, also on the lock screen ----------
    @Volatile private var liveOn = false
    private var live: GeminiLive? = null
    private val liveBuf = StringBuilder()
    private val liveReply = StringBuilder()
    private val liveStartRe = rx("^(start |open |go |switch to )?(gemini )?live( mode| chat| talk| conversation| voice)?$|^(let'?s |lets )?(talk|chat|speak)( to me| with me| live| to gemini)?$|\\bgemini live\\b|^talk to gemini$")
    private val liveStopRe = rx("\\b(bye|goodbye|good bye|stop (the )?(live|chat|talking|conversation)|end (the )?(live|chat|conversation)|exit live|quit live|that'?s all)\\b")

    /** A longer sentence that is not a phone command: it is chat, so a locked phone must not be unlocked for it. */
    private fun liveChatLike(c: String): Boolean =
        prefs().getBoolean("live_when_locked", true) && c.trim().split(" ").size >= 4 &&
            !rx("^(please )?(open|launch|start|call|dial|phone|play|send|message|whatsapp|close|turn|switch|set|take|record|volume|increase|decrease|flashlight|torch|brightness|alarm|timer|remind|next|previous|pause|resume|mute|unmute|lock|read|type|dictate|search|youtube|spotify|camera|capture|go|show|enable|disable|raise|lower|answer|reject|decline|cut|end|hang)\\b").containsMatchIn(c)

    private fun liveWanted(): Boolean =
        isPhoneLocked() && prefs().getBoolean("live_when_locked", true) && geminiReady() && !inCall && !liveOn

    private fun startLive(first: String?) {
        if (liveOn || inCall) return
        val key = geminiKey()
        if (key.isEmpty() || !isOnline()) { say("Gemini Live needs internet and the Gemini key in my settings.", true); return }
        liveOn = true
        aiSeq++
        thinking = false
        speaking = false
        try { tts?.stop() } catch (e: Exception) { }
        handler.removeCallbacks(listenWatchdog)
        try { recognizer?.cancel() } catch (e: Exception) { }
        resetRecognizer()
        ears?.stop()
        ears = null
        liveBuf.setLength(0)
        liveReply.setLength(0)
        lastHint = ""
        lastReply = "Gemini Live is on. Just talk. Say bye to stop."
        setState("listening")
        notifyUi()
        tick(40)
        val defaults = listOf("gemini-3.8-live", "gemini-3.1-flash-live-preview", "gemini-2.5-flash-native-audio-preview-12-2025", "gemini-2.5-flash-native-audio-preview-09-2025")
        val custom = prefs().getString("live_model", "").orEmpty().trim()
        val models = if (custom.isNotEmpty()) listOf(custom) + defaults else defaults
        val g = GeminiLive(key, assistantName, prefs().getString("owner", "").orEmpty().trim(), first, models,
            { user, text -> handler.post { onLiveText(user, text) } },
            { why -> handler.post { endLive(why) } }, applicationContext)
        live = g
        handler.postDelayed({ if (liveOn && live === g) g.start() }, 450L)       // let the offline mic close first
    }

    private fun onLiveText(user: Boolean, text: String) {
        if (!liveOn) return
        if (user) {
            liveReply.setLength(0)
            liveBuf.append(text)
            if (liveBuf.length > 120) liveBuf.delete(0, liveBuf.length - 120)
            lastHeard = liveBuf.toString().trim()
            if (liveStopRe.containsMatchIn(liveBuf.toString().lowercase())) {
                liveBuf.setLength(0)
                handler.postDelayed({ endLive("Gemini Live ended.") }, 2500L)      // let her say goodbye first
            }
        } else {
            liveBuf.setLength(0)
            liveReply.append(text)
            lastReply = liveReply.toString().trim()
        }
        notifyUi()
    }

    private fun endLive(why: String) {
        if (!liveOn) return
        liveOn = false
        try { live?.stop() } catch (e: Exception) { }
        live = null
        lastHint = why
        notifyUi()
        tick(40)
        if (!running) return
        if (isPhoneLocked() && !useVosk) { switchedForScreen = true; useVosk = true }
        handler.postDelayed({
            if (!running || liveOn) return@postDelayed
            if (useVosk) startOfflineEars() else { engineInfo = "Hearing: Google speech"; startListening() }
        }, 700L)
    }

    @Volatile private var testingLock = false

    /** "Riya, test unlock": locks the phone, waits, unlocks it with the saved PIN and says exactly what failed, if anything. */
    private fun selfTestLockUnlock() {
        val why = unlockBlocker()
        if (why != null) { say("The unlock test cannot run. $why", true); return }
        testingLock = true
        if (isPhoneLocked()) { autoUnlockThen(null); return }
        say("Testing. I will lock the phone now, wait a few seconds, then unlock it.", true)
        handler.postDelayed({ if (running) lockScreen() }, 3500L)
        handler.postDelayed({
            if (!running || !testingLock) return@postDelayed
            if (isPhoneLocked()) autoUnlockThen(null)
            else {
                testingLock = false
                say("The screen did not lock. Please turn on ${AppInfo.NAME} in Accessibility settings or Device admin in my app. If the screen did turn off, your phone waits a few seconds before it really locks, so open Settings, Lock screen, and set Automatically lock to immediately.", true)
            }
        }, 13000L)
    }

    private fun lockScreen() {
        if (isPhoneLocked()) return
        val dpm = getSystemService(DevicePolicyManager::class.java)
        var ok = false
        if (dpm.isAdminActive(ComponentName(this, AdminReceiver::class.java))) {
            try { dpm.lockNow(); ok = true } catch (e: Exception) { }
        }
        if (!ok) {
            val acc = RiyaAccessibility.instance
            if (acc != null && Build.VERSION.SDK_INT >= 28)
                ok = acc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        }
        if (ok) tick(40)
        else say("I could not lock the phone. Please turn on ${AppInfo.NAME} in Accessibility settings, or turn on Device admin in my app.", true)
    }

    private fun openCamera() {
        if (!launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE))) {
            if (!launch(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) say("Camera not found")
        }
    }

    private fun youtube(query: String?) {
        val url = if (query.isNullOrBlank()) "https://www.youtube.com"
        else "https://www.youtube.com/results?search_query=" + Uri.encode(query)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage("com.google.android.youtube")
        if (!launch(i)) launch(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    }

    private fun openSpotify() {
        val i = packageManager.getLaunchIntentForPackage("com.spotify.music")
        if (i == null || !launch(i)) say("Spotify is not installed")
    }

    private fun playSpotify(song: String) {
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            setPackage("com.spotify.music")
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, song)
        }
        if (!launch(i)) {
            if (!launch(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:" + Uri.encode(song))))) {
                say("Spotify is not installed")
            }
        }
    }

    override fun onDestroy() {
        running = false
        try { fastAck?.release() } catch (e: Exception) { }
        try { restoreDuck() } catch (e: Exception) { }
        try { live?.stop() } catch (e: Exception) { }
        state = "stopped"
        handler.removeCallbacksAndMessages(null)
        listener?.invoke()
        io.shutdownNow()
        voiceOverlay?.destroy()
        typing = false
        try { overlayView?.let { getSystemService(WindowManager::class.java).removeView(it) } } catch (e: Exception) {}
        instance = null
        NetQuality.unwatch(this, netCb)
        ContactCache.stop(this)
        try { guardCleanup() } catch (e: Exception) { }
        try { callReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
        try { unlockReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
        try { screenReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
        ears?.stop()
        recognizer?.destroy()
        tts?.shutdown()
        wakeLock?.let { if (it.isHeld) it.release() }
        unmuteBeeps()
        VoskModels.release()
        super.onDestroy()
    }
}
