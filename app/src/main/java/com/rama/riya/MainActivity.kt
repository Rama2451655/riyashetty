package com.rama.riya

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.role.RoleManager
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.text.Editable
import android.text.TextWatcher
import android.transition.TransitionManager
import android.view.GestureDetector
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.HorizontalScrollView
import kotlin.math.abs
import kotlin.math.min
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.graphics.Path
import android.view.animation.PathInterpolator
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private class Step(val title: String, val sub: String, val done: () -> Boolean, val action: () -> Unit)

    // Palette: iOS dark system colours
    private val bgTop = Color.parseColor("#000000")
    private val bgMid = Color.parseColor("#000000")
    private val bgBottom = Color.parseColor("#161133")
    private val purple: Int get() = Themes.current.tint   // iOS system blue (the one tint colour)
    private val pink: Int get() = Themes.current.hi     // iOS purple
    private val teal = Color.parseColor("#34D399")     // iOS green
    private val amber = Color.parseColor("#FBBF24")    // iOS orange
    private val red = Color.parseColor("#FB7185")      // iOS red
    private val white = Color.WHITE
    private val soft = Color.parseColor("#94A3B8")     // iOS secondary label
    private val semi: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)   // closest to SF Pro Semibold on Android

    private lateinit var prefs: SharedPreferences
    private lateinit var titleView: TextView
    private lateinit var nameBox: EditText
    private lateinit var keyBox: EditText
    private lateinit var geminiBox: android.widget.EditText
    private lateinit var ownerBox: EditText
    private lateinit var replyBox: EditText
    private lateinit var errorText: TextView
    private lateinit var crystalOrb: CrystalOrbView
    private lateinit var bars: SiriWaveView
    private lateinit var statusText: TextView
    private lateinit var heardText: TextView
    private lateinit var replyText: TextView
    private lateinit var urlBox: EditText
    @Volatile private var downloading = false
    private val modelUrlDefault =
        "https://huggingface.co/litert-community/Qwen2.5-0.5B-Instruct/resolve/main/Qwen2.5-0.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    private val bigBrainUrl =
        "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/main/Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv1280.task"
    private val statusViews = ArrayList<Pair<TextView, Step>>()

    // ---------- helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private val glassKey = Color.parseColor("#161133")
    private val insetKey = Color.parseColor("#261D56")

    /** Futuristic surfaces: the old dark-grey cell colours become frosted glass, buttons become a neon gradient. */
    private fun rounded(color: Int, radius: Int, stroke: Int? = null): GradientDrawable {
        val r = dp(radius).toFloat()
        return when (color) {
            glassKey -> Fx.glass(r, resources.displayMetrics.density)
            insetKey -> Fx.inset(r)
            purple -> Fx.accent(r)
            else -> GradientDrawable().apply { setColor(color); cornerRadius = r }
        }
    }

    private fun oval(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    private fun gradOval(c1: Int, c2: Int) = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply {
        shape = GradientDrawable.OVAL
    }

    /** iOS has no ripple: the press feedback is a quick dim (see pressable). */
    private fun ripple(bg: GradientDrawable): GradientDrawable = bg

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = semi
    }

    private fun params(top: Int = 0) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(top) }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Color.parseColor("#161133"), 16)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = params(14)
    }

    private fun input(hint: String, value: String, password: Boolean = false) = EditText(this).apply {
        this.hint = hint
        setText(value)
        setSingleLine()
        textSize = 17f
        setTextColor(white)
        setHintTextColor(Color.parseColor("#94A3B8"))
        background = rounded(Color.parseColor("#261D56"), 10)
        setPadding(dp(14), dp(11), dp(14), dp(11))
        if (password) inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = params(8)
    }

    private fun chooseLanguages() {
        val tags = arrayOf("te-IN", "hi-IN", "ta-IN", "kn-IN", "ml-IN", "mr-IN", "bn-IN", "gu-IN", "pa-IN", "ur-IN")
        val names = arrayOf("Telugu", "Hindi", "Tamil", "Kannada", "Malayalam", "Marathi", "Bengali", "Gujarati", "Punjabi", "Urdu")
        val chosen = (prefs.getString("langs", "te-IN,hi-IN") ?: "").split(",").map { it.trim() }
        val checked = BooleanArray(tags.size) { tags[it] in chosen }
        android.app.AlertDialog.Builder(this)
            .setTitle("Languages I speak (English always on)")
            .setMultiChoiceItems(names, checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Save") { _, _ ->
                val sel = tags.filterIndexed { i, _ -> checked[i] }.joinToString(",")
                prefs.edit().putString("langs", sel).apply()
                Toast.makeText(this, "Saved. Restart ${AppInfo.NAME} to use it.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun chooseMusicApp() {
        val known = listOf("spotify", "jiosaavn", "youtubemusic", "gaana", "wynk", "amazonmusic", "playit", "resso", "applemusic", "hungama", "samsungmusic", "musicplayer", "music")
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
            .map { Pair(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
            .filter { (l, _) -> val n = l.lowercase().filter { ch -> ch.isLetterOrDigit() }; known.any { k -> n.contains(k) } }
            .distinctBy { it.second }
        val labels = (listOf("Auto (Spotify first, then others)") + apps.map { it.first }).toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("Music app to open")
            .setItems(labels) { _, pos ->
                if (pos == 0) prefs.edit().remove("music_app").apply()
                else prefs.edit().putString("music_app", apps[pos - 1].second).apply()
                Toast.makeText(this, "Saved: " + labels[pos], Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private var pickerTts: android.speech.tts.TextToSpeech? = null

    private fun chooseVoice() {
        pickerTts?.shutdown()
        val avoidG = prefs.getBoolean("no_google_voice", true)
        val pkg = VoiceTools.pickEnginePackage(this, avoidG)
        val cb = android.speech.tts.TextToSpeech.OnInitListener { st ->
            val t = pickerTts
            if (st != android.speech.tts.TextToSpeech.SUCCESS || t == null) return@OnInitListener
            runOnUiThread {
                val voices = VoiceTools.sorted(t, avoidG)
                if (voices.isEmpty()) {
                    android.widget.Toast.makeText(this, "No voices found on the selected engine.", android.widget.Toast.LENGTH_LONG).show()
                    return@runOnUiThread
                }
                val labels = (listOf("★ Auto: best non-Google voice") +
                    voices.mapIndexed { i, v -> VoiceTools.star(i) + VoiceTools.label(v) }).toTypedArray()
                android.app.AlertDialog.Builder(this)
                    .setTitle("Tap a voice to hear it")
                    .setItems(labels) { _, pos ->
                        if (pos == 0) {
                            prefs.edit().remove("tts_voice").apply()
                            VoiceTools.best(t, avoidG)?.let { t.voice = it }
                            t.setSpeechRate(1.01f); t.setPitch(1.07f)
                            t.speak("Hi, I am ${AppInfo.NAME}. This is my voice.", android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "demo")
                            android.widget.Toast.makeText(this, "Auto voice saved. Restart ${AppInfo.NAME} to use it.", android.widget.Toast.LENGTH_SHORT).show()
                            return@setItems
                        }
                        val v = voices[pos - 1]
                        prefs.edit().putString("tts_voice", v.name).apply()
                        t.voice = v
                        t.setSpeechRate(1.01f); t.setPitch(1.07f)
                        t.speak("Hi, I am ${AppInfo.NAME}. How does this voice sound?", android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "demo")
                        android.widget.Toast.makeText(this, "Saved. Restart ${AppInfo.NAME} to use it.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Close", null)
                    .show()
            }
        }
        pickerTts = if (pkg != null) android.speech.tts.TextToSpeech(this, cb, pkg) else android.speech.tts.TextToSpeech(this, cb)
    }

    override fun onDestroy() { pickerTts?.shutdown(); super.onDestroy() }

    private fun bigButton(text: String, c1: Int, c2: Int, outlineOnly: Boolean, weight: Float, onClick: () -> Unit): TextView {
        // iOS "filled" button = solid system blue; "tinted" button = grey fill with coloured text (used for Stop)
        val bg = if (outlineOnly) rounded(Color.parseColor("#261D56"), 14) else rounded(purple, 14)
        return TextView(this).apply {
            this.text = text
            textSize = 17f
            typeface = semi
            setTextColor(if (outlineOnly) c1 else white)
            gravity = Gravity.CENTER
            background = bg
            isClickable = true
            setOnClickListener { if (prefs.getBoolean("haptics", true)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
            layoutParams = LinearLayout.LayoutParams(0, dp(50), weight).apply { marginStart = dp(4); marginEnd = dp(4) }
            pressable(this)
        }
    }

    private fun granted(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun accessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
        return enabled.contains(packageName)
    }

    private fun steps(): List<Step> = listOf(
        Step("Microphone, contacts, calls", "Hear you, call people, read out who is calling", {
            granted(Manifest.permission.RECORD_AUDIO) && granted(Manifest.permission.READ_CONTACTS) &&
                granted(Manifest.permission.CALL_PHONE) && granted(Manifest.permission.READ_PHONE_STATE) &&
                granted(Manifest.permission.READ_CALL_LOG) && granted(Manifest.permission.ANSWER_PHONE_CALLS) &&
                (Build.VERSION.SDK_INT < 33 || granted(Manifest.permission.POST_NOTIFICATIONS))
        }) {
            val perms = mutableListOf(
                Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG, Manifest.permission.ANSWER_PHONE_CALLS
            )
            if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 31) perms.add(Manifest.permission.BLUETOOTH_CONNECT)
            requestPermissions(perms.toTypedArray(), 1)
        },
        Step("Lock screen", "Device admin, lets me lock your phone", {
            getSystemService(DevicePolicyManager::class.java).isAdminActive(ComponentName(this, AdminReceiver::class.java))
        }) {
            startActivity(Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this@MainActivity, AdminReceiver::class.java))
                putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Needed so ${AppInfo.NAME} can lock your screen.")
            })
        },
        Step("Display over other apps", "Lets me open apps and calls instantly", { Settings.canDrawOverlays(this) }) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        },
        Step("Run in background", "Keeps me listening with screen off", {
            (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
        }) {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        },
        Step("Silence the listening beep", "Do Not Disturb access, lets me mute the ding", {
            getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted
        }) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        },
        Step("Phone controls (close all apps, WhatsApp send)", "Accessibility: ${AppInfo.NAME}, On", { accessibilityOn() }) {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        },
        Step("Instant caller name", "Choose ${AppInfo.NAME} as call screening app: the name is spoken before the phone rings", { callScreeningOn() }) {
            requestCallScreening()
        }
    )

    private fun callScreeningOn(): Boolean {
        if (Build.VERSION.SDK_INT < 29) return true
        return try { getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING) } catch (e: Exception) { false }
    }

    private fun requestCallScreening() {
        if (Build.VERSION.SDK_INT < 29) return
        try {
            val rm = getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), 78)
            else Toast.makeText(this, "This phone does not offer call screening", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open the call screening request", Toast.LENGTH_LONG).show()
        }
    }

    private fun stepRow(index: Int, step: Step): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            isClickable = true
            setOnClickListener { step.action() }
        }
        val badge = TextView(this).apply {
            text = "$index"
            gravity = Gravity.CENTER
            textSize = 13f
            typeface = semi
            setTextColor(white)
            background = oval(purple)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) }
            addView(label(step.title, 15f, white, true))
            addView(label(step.sub, 12f, soft))
        }
        val status = TextView(this).apply { textSize = 13f; typeface = semi }
        row.addView(badge)
        row.addView(col)
        row.addView(status)
        statusViews.add(status to step)
        return row
    }

    private fun refreshSetup() {
        var done = 0
        for ((tv, step) in statusViews) {
            val ok = try { step.done() } catch (e: Exception) { false }
            tv.text = if (ok) "✓ Done" else "Tap"
            tv.setTextColor(if (ok) teal else amber)
            if (ok) done++
        }
        if (::setupSummary.isInitialized) {
            val total = statusViews.size
            setupSummary.text = if (done == total) "All set, everything is ready" else "$done of $total steps done"
            setupFill.animate().scaleX(if (total == 0) 0f else done.toFloat() / total).setDuration(500).start()
            homeSetupChip.text = if (done == total) "✅  Setup complete" else "⚡  Finish setup: $done/$total  ›"
            homeSetupChip.setTextColor(if (done == total) teal else amber)
            refreshFeatures()
        }
    }

    /** Short start-up animation: neon name, scanning bar and a few status lines, then it fades away. */
    private fun showBoot() {
        val boot = FrameLayout(this).apply {
            background = AuroraDrawable(resources.displayMetrics.density)
            isClickable = true
        }
        val nameStr = (prefs.getString("name", AppInfo.NAME) ?: AppInfo.NAME).uppercase()
        val morph = BirdToNameMorphView(this, nameStr) {
            boot.animate().alpha(0f).setDuration(420L)
                .withEndAction { (boot.parent as? ViewGroup)?.removeView(boot) }
                .start()
        }
        boot.addView(morph, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val line = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(186, 230, 253))
            letterSpacing = 0.16f
            typeface = Typeface.create("monospace", Typeface.NORMAL)
        }
        boot.addView(line, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = dp(84)
        })
        addContentView(boot, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val voiceOn = !prefs.getString("voice_print", "").isNullOrBlank() && prefs.getBoolean("voice_lock", false)
        val steps = listOf("AWAKENING RIYA", if (voiceOn) "VOICE MATCH LOCKED" else "SAY HEY RIYA", "READY")
        steps.forEachIndexed { i, s -> boot.postDelayed({ line.text = s }, 180L + i * 680L) }
    }

    private fun greeting(): String {
        val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return if (h < 5) "Hello" else if (h < 12) "Good morning" else if (h < 17) "Good afternoon" else if (h < 22) "Good evening" else "Hello"
    }

    // ---------- live assistant state (orb) ----------
    private fun applyState() {
        val st = RiyaService.state
        val mode = when (st) { "listening", "speaking", "thinking" -> st; else -> "idle" }
        if (::crystalOrb.isInitialized) crystalOrb.mode = mode
        bars.mode = mode
        val label = when {
            RiyaService.typing -> "Typing\u2026 say \u201cstop typing\u201d to finish"
            st == "listening" -> "Listening..."
            st == "speaking" -> "Speaking..."
            st == "thinking" -> "Thinking..."
            else -> greeting() + ", ready to help"
        }
        statusText.text = label
        if (::topSub.isInitialized) {
            topSub.text = when {
                st == "stopped" -> "not running"
                RiyaService.typing -> "typing for you"
                st == "listening" -> "listening"
                st == "speaking" -> "speaking"
                st == "thinking" -> "thinking"
                else -> "ready"
            }
            val dot = when (st) { "listening" -> teal; "speaking", "thinking" -> purple; "stopped" -> Color.parseColor("#8B5CF6"); else -> teal }
            (topDot.background as? GradientDrawable)?.setColor(dot)
            val q = NetQuality.level(this)
            netChip.text = when (q) {
                NetQuality.Level.GOOD -> "Online"
                NetQuality.Level.POOR -> "Weak \u00B7 fast mode"
                NetQuality.Level.NONE -> "Offline"
            }
            netChip.setTextColor(when (q) { NetQuality.Level.GOOD -> teal; NetQuality.Level.POOR -> amber; NetQuality.Level.NONE -> red })
        }
        fun show(tv: TextView, text: String) {
            if (text.isBlank()) { tv.visibility = View.GONE; return }
            if (tv.text.toString() != text) tv.text = text
            if (tv.visibility != View.VISIBLE) {
                tv.visibility = View.VISIBLE
                tv.alpha = 0f
                tv.translationY = dp(12).toFloat()
                tv.animate().alpha(1f).translationY(0f).setDuration(220).start()
            }
        }
        if (::halo.isInitialized && haloMode != mode) {
            haloMode = mode
            val rgb = when (mode) { "listening" -> intArrayOf(40, 210, 255); "thinking" -> intArrayOf(150, 70, 255); "speaking" -> intArrayOf(255, 55, 140); else -> intArrayOf(10, 132, 255) }
            halo.background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                gradientRadius = dp(190).toFloat()
                colors = intArrayOf(Color.argb(if (mode == "idle") 70 else 120, rgb[0], rgb[1], rgb[2]), Color.argb(0, rgb[0], rgb[1], rgb[2]))
            }
            halo.alpha = 0f
            halo.animate().alpha(0.95f).setDuration(350).start()
        }
        if (::micBtn.isInitialized) {
            micBtn.mode = if (st == "stopped") "stopped" else mode
            micHint.text = if (st == "stopped") "Tap to Speak" else "Tap to Stop"
        }
        if (::hudHear.isInitialized) {
            val info = RiyaService.engineInfo.lowercase()
            val hasGemini = prefs.getString("gemini_key", "").orEmpty().trim().isNotEmpty() && NetQuality.level(this) != NetQuality.Level.NONE
            hudHear.text = if (hasGemini) "GEMINI" else if (info.isEmpty()) "--" else if ("offline" in info) "OFFLINE" else "GOOGLE"
            val q = NetQuality.level(this)
            hudSignal.text = when (q) { NetQuality.Level.GOOD -> "STRONG"; NetQuality.Level.POOR -> "WEAK"; NetQuality.Level.NONE -> "NONE" }
            hudSignal.setTextColor(when (q) { NetQuality.Level.GOOD -> teal; NetQuality.Level.POOR -> amber; NetQuality.Level.NONE -> red })
            try {
                val pct = getSystemService(android.os.BatteryManager::class.java).getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                hudBattery.text = "$pct%"
                hudBattery.setTextColor(if (pct > 30) teal else if (pct > 15) amber else red)
            } catch (e: Exception) { hudBattery.text = "--" }
        }
        if (::homeVoiceTile.isInitialized) {
            val has = !prefs.getString("voice_print", "").isNullOrBlank()
            val on = has && prefs.getBoolean("voice_lock", false)
            homeVoiceTile.text = "\uD83D\uDD12  Voice Match\n" + (if (on) "Locked to your voice" else if (has) "Trained, lock is off" else "Tap to set up")
            val tips = listOf("\u201CHey ${AppInfo.NAME}, call Vinod\u201D", "\u201CHey ${AppInfo.NAME}, play next song\u201D",
                "\u201CHey ${AppInfo.NAME}, set a timer for five minutes\u201D", "\u201CHey ${AppInfo.NAME}, flashlight on\u201D", "\u201CHey ${AppInfo.NAME}, open Instagram\u201D")
            homeTipTile.text = "\uD83D\uDCA1  Try saying\n" + tips[(System.currentTimeMillis() / 3600000L % tips.size).toInt()]
        }
        show(heardText, RiyaService.lastHeard)
        val displayReply = RiyaService.lastReply.ifBlank { "How can I help you today?" }
        show(replyText, displayReply)
        errorText.text = if (RiyaService.lastError.isNotEmpty()) RiyaService.lastError else if (RiyaService.lastHint.isNotEmpty()) RiyaService.lastHint else RiyaService.engineInfo
    }

    // ---------- start / stop ----------
    private fun startRiya() {
        if (!granted(Manifest.permission.RECORD_AUDIO)) {
            Toast.makeText(this, "Allow the microphone first (step 1)", Toast.LENGTH_LONG).show()
            return
        }
        val name: String
        if (::nameBox.isInitialized) {   // Settings tab was opened: save what is typed there
            name = nameBox.text.toString().trim().ifEmpty { "${AppInfo.NAME}" }
            prefs.edit().putString("name", name).putString("owner", ownerBox.text.toString().trim())
                .putString("wake_reply", replyBox.text.toString().trim().ifEmpty { "చెప్పు చిన్నా" })
                .putString("ai_key", keyBox.text.toString().trim())
                .putString("gemini_key", geminiBox.text.toString().trim()).apply()
        } else name = prefs.getString("name", AppInfo.NAME) ?: AppInfo.NAME
        titleView.text = name
        val i = Intent(this, RiyaService::class.java)
        stopService(i)               // restart so the new name is used
        startForegroundService(i)
    }

    // =====================================================================================
    //  WhatsApp-style layout: top bar + 4 swipeable pages + bottom navigation
    //  Riya (live chat) | Features (stories + list) | Setup | Settings
    // =====================================================================================

    private class Feature(
        val emoji: String, val title: String, val sub: String,
        val c1: Int, val c2: Int, val tips: List<String>, val ready: (() -> Boolean)? = null
    )

    private var vmStatusRef: (() -> Unit)? = null
    private val pages = ArrayList<View>()
    private val navCells = ArrayList<LinearLayout>()
    private val navIcons = ArrayList<TabIconView>()
    private val navLabels = ArrayList<TextView>()
    private var curTab = 0
    private lateinit var pageHost: FrameLayout
    private lateinit var topSub: TextView
    private lateinit var topDot: View
    private lateinit var netChip: TextView
    private lateinit var setupSummary: TextView
    private lateinit var setupFill: View
    private lateinit var homeSetupChip: TextView
    private lateinit var homeVoiceTile: TextView
    private lateinit var halo: View
    private lateinit var micBtn: NeonMicView
    private lateinit var micHint: TextView
    private var haloMode = ""
    private lateinit var hudHear: TextView
    private lateinit var hudSignal: TextView
    private lateinit var hudBattery: TextView
    private lateinit var homeTipTile: TextView
    private lateinit var featuresScroll: ScrollView
    private lateinit var featuresList: LinearLayout
    private val featureRows = ArrayList<Triple<View, Feature, TextView>>()
    private val featureSearch = ArrayList<Pair<View, String>>()
    private val ringAnims = ArrayList<ObjectAnimator>()
    @Volatile private var blockSwipe = false

    private val teal2: Int get() = Fx.cyan
    private val green = Color.parseColor("#34D399")
    private val blue: Int get() = Themes.current.tint
    private val orange = Color.parseColor("#FBBF24")

    private fun styleSwitch(sw: android.widget.Switch) {
        try {
            fun pill(c: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(16).toFloat(); setSize(dp(51), dp(31)) }
            val track = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_checked), pill(teal))
                addState(intArrayOf(), pill(Color.parseColor("#362A73")))
            }
            val knob = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE); setSize(dp(27), dp(27)) }
            sw.trackTintList = null
            sw.thumbTintList = null
            sw.trackDrawable = track
            sw.thumbDrawable = InsetDrawable(knob, dp(2))
        } catch (e: Throwable) {
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            sw.thumbTintList = ColorStateList(states, intArrayOf(Color.WHITE, Color.WHITE))
            sw.trackTintList = ColorStateList(states, intArrayOf(teal, Color.parseColor("#362A73")))
        }
    }

    private fun toggle(text: String, key: String, def: Boolean, top: Int = 10, onChange: ((Boolean) -> Unit)? = null): android.widget.Switch =
        android.widget.Switch(this).apply {
            this.text = text
            setTextColor(white)
            textSize = 15f
            isChecked = prefs.getBoolean(key, def)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(key, on).apply(); onChange?.invoke(on) }
            layoutParams = params(top)
            styleSwitch(this)
        }

    private fun pageContent(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(4), dp(16), dp(24))
    }

    private fun pageScroll(content: LinearLayout): ScrollView = ScrollView(this).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
        isVerticalScrollBarEnabled = false
        addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun sectionTitle(c: LinearLayout, title: String, sub: String) {
        c.addView(label(title, 28f, white, true), params(8))
        c.addView(label(sub, 15f, soft), params(2))
    }

    /** iOS press feedback: the control dims while the finger is down. */
    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().alpha(0.6f).setDuration(60).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().alpha(1f).setDuration(200).start()
            }
            false
        }
    }

    // ---------- top bar ----------
    private fun buildTopBar(name: String): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(6))
        }
        titleView = TextView(this).apply {
            text = name
            textSize = 20f
            setTextColor(Color.argb(235, 248, 250, 252))
            typeface = Typeface.create("serif", Typeface.NORMAL)
            letterSpacing = 0.03f
        }
        netChip = label("", 12f, teal, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = rounded(Color.parseColor("#161133"), 12)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(titleView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(netChip)
            val owner = (prefs.getString("owner", "") ?: "").trim()
            addView(TextView(this@MainActivity).apply {
                text = (owner.firstOrNull() ?: AppInfo.NAME.first()).uppercase()
                textSize = 16f; typeface = semi; gravity = Gravity.CENTER; setTextColor(white)
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Themes.current.tint, Themes.current.hi)).apply {
                    shape = GradientDrawable.OVAL; setStroke(dp(2), Themes.glow(150))
                }
                isClickable = true
                contentDescription = "Profile"
                setOnClickListener { startActivity(Intent(this@MainActivity, ProfileActivity::class.java)) }
                pressable(this)
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { marginStart = dp(10) })
        }
        topDot = View(this).apply {
            background = oval(Color.parseColor("#8B5CF6"))
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) }
        }
        topSub = label("", 13f, soft)
        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(topDot)
            addView(topSub)
        }
        bar.addView(titleRow)
        bar.addView(subRow)
        return bar
    }

    // ---------- floating glass dock navigation ----------
    private fun buildNav(): View {
        val outer = FrameLayout(this).apply {
            setPadding(dp(18), dp(6), dp(18), dp(12))
        }
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(215, 22, 32, 58), Color.argb(235, 14, 20, 40))
            ).apply {
                cornerRadius = dp(28).toFloat()
                setStroke(maxOf(1, (1.2f * resources.displayMetrics.density).toInt()), Color.argb(95, 226, 232, 240))
            }
            elevation = dp(8).toFloat()
        }
        val tabs = listOf("Assistant", "Capabilities", "Setup", "Gemini & Prefs")
        tabs.forEachIndexed { i, title ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                isClickable = true
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { showTab(i) }
            }
            val ic = TabIconView(this, i)
            val lb = TextView(this).apply {
                text = title
                textSize = 11f
                typeface = semi
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(5), 0, 0, 0)
            }
            cell.addView(ic, LinearLayout.LayoutParams(dp(20), dp(20)))
            cell.addView(lb)
            navCells.add(cell); navIcons.add(ic); navLabels.add(lb)
            dock.addView(cell)
        }
        outer.addView(dock, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return outer
    }

    private var navPopped = -1

    private fun updateNav() {
        navCells.forEachIndexed { i, _ ->
            val sel = i == curTab
            val c = if (sel) Color.WHITE else Color.argb(175, 203, 213, 225)
            navLabels[i].setTextColor(c)
            navLabels[i].visibility = if (sel) View.VISIBLE else View.GONE
            navIcons[i].setTint(if (sel) Color.rgb(125, 211, 252) else c)
            navCells[i].background = if (sel) GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(135, 59, 130, 246), Color.argb(120, 99, 102, 241))
            ).apply {
                cornerRadius = dp(20).toFloat()
                setStroke(1, Color.argb(110, 255, 255, 255))
            } else null
            if (sel && navPopped != i) {
                navIcons[i].scaleX = 0.85f; navIcons[i].scaleY = 0.85f
                navIcons[i].animate().scaleX(1f).scaleY(1f).setInterpolator(OvershootInterpolator(2.6f)).setDuration(240).start()
            }
        }
        navPopped = curTab
    }

    /** iOS moves the whole page, not row by row: no cascade (smoother and far less work per tab change). */
    private fun staggerIn(page: View) { }

    private val iosEase = PathInterpolator(0.2f, 0f, 0f, 1f)

    private val lazyBuilders = HashMap<View, () -> View>()
    private fun lazyPage(build: () -> View): View = FrameLayout(this).also { lazyBuilders[it] = build }
    private fun ensureBuilt(page: View) {
        val b = lazyBuilders.remove(page) ?: return
        (page as FrameLayout).addView(b(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        try { refreshSetup() } catch (e: Exception) { }
    }

    private fun showTab(i: Int, fromUser: Boolean = true) {
        if (i == curTab || i !in pages.indices) return
        val dir = if (i > curTab) 1 else -1
        curTab = i
        for ((idx, p) in pages.withIndex()) if (idx != i) { p.animate().cancel(); p.visibility = View.GONE }
        val page = pages[i]
        ensureBuilt(page)
        page.animate().cancel()
        page.visibility = View.VISIBLE
        page.alpha = 0f
        page.translationX = dir * dp(28).toFloat()
        page.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        page.animate().alpha(1f).translationX(0f).setDuration(280).setStartDelay(0).setInterpolator(iosEase)
            .withEndAction { page.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
        staggerIn(page)
        updateNav()
        if (fromUser && prefs.getBoolean("haptics", true)) pageHost.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    private val swipe by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (abs(dx) > dp(90) && abs(dx) > abs(dy) * 1.6f && abs(velocityX) > 700f) {
                    if (dx < 0 && curTab < pages.size - 1) showTab(curTab + 1)
                    else if (dx > 0 && curTab > 0) showTab(curTab - 1)
                    return true
                }
                return false
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) blockSwipe = false
        val handled = super.dispatchTouchEvent(ev)
        if (!blockSwipe && pages.isNotEmpty()) swipe.onTouchEvent(ev)
        return handled
    }

    // ---------- page 1: Riya (live chat) ----------
    private fun bubble(isUser: Boolean): TextView {
        val r = dp(18).toFloat()
        val tail = dp(4).toFloat()
        val bg = if (isUser) {
            GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(59, 130, 246), Color.rgb(37, 99, 235))
            ).apply {
                cornerRadii = floatArrayOf(r, r, r, r, tail, tail, r, r)
                setStroke(1, Color.argb(110, 255, 255, 255))
            }
        } else {
            GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.argb(238, 248, 250, 252), Color.argb(226, 226, 232, 240))
            ).apply {
                cornerRadii = floatArrayOf(r, r, r, r, r, r, tail, tail)
                setStroke(1, Color.argb(180, 255, 255, 255))
            }
        }
        return TextView(this).apply {
            textSize = 17f
            setTextColor(if (isUser) white else Color.rgb(15, 23, 42))
            typeface = if (isUser) semi else Typeface.create("sans-serif", Typeface.NORMAL)
            setLineSpacing(0f, 1.15f)
            background = bg
            elevation = dp(4).toFloat()
            setPadding(dp(18), dp(11), dp(18), dp(11))
            maxWidth = (resources.displayMetrics.widthPixels * 0.84f).toInt()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                gravity = if (isUser) Gravity.END else Gravity.CENTER_HORIZONTAL
                topMargin = dp(10)
            }
        }
    }

    private fun animateEntrance(v: View, delayMs: Long) {
        v.alpha = 0f
        v.translationY = dp(14).toFloat()
        v.scaleX = 0.97f
        v.scaleY = 0.97f
        v.animate()
            .alpha(1f)
            .translationY(0f)
            .scaleX(1f)
            .scaleY(1f)
            .setStartDelay(delayMs)
            .setDuration(380L)
            .setInterpolator(android.view.animation.OvershootInterpolator(0.85f))
            .start()
    }

    private fun buildHome(name: String): View {
        val c = pageContent().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(18), dp(4), dp(18), dp(24))
        }

        // Floating glass status pill with subtle luminous accent
        val statusBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.argb(135, 15, 23, 42), Color.argb(110, 49, 46, 129))
            ).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(maxOf(1, (1.2f * resources.displayMetrics.density).toInt()), Color.argb(130, 125, 211, 252))
            }
            elevation = dp(4).toFloat()
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(6)
            }
        }
        statusBar.addView(label("✦ RIYA STUDIO · INSTANT VOICE", 11f, Color.rgb(186, 230, 253), true).apply {
            letterSpacing = 0.14f
        })
        c.addView(statusBar)
        animateEntrance(statusBar, 30L)

        // Hero Crystal Orb Stage
        val hero = FrameLayout(this)
        halo = View(this).apply { alpha = 0.92f }
        hero.addView(halo, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        bars = SiriWaveView(this).apply { alpha = 0.55f }
        hero.addView(bars, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(112), Gravity.CENTER))
        crystalOrb = CrystalOrbView(this).apply {
            isClickable = true
            setOnClickListener {
                if (prefs.getBoolean("haptics", true)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (RiyaService.state == "stopped") startRiya()
            }
        }
        hero.addView(crystalOrb, FrameLayout.LayoutParams(dp(212), dp(212), Gravity.CENTER))
        c.addView(hero, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(232)).apply { topMargin = dp(10) })
        animateEntrance(hero, 80L)

        // Multi-Style Animated Name Title (tap to cycle styles: Aurora Shimmer, Neon Pulse, Golden Glow, Holographic Prism)
        val styleNames = listOf("Aurora Shimmer", "Neon Pulse", "Golden Glow", "Holographic Prism")
        val heroName = AnimatedRiyaTitleView(this).apply {
            labelText = name
            styleMode = prefs.getInt("name_anim_style", 0)
            isClickable = true
            setOnClickListener {
                if (prefs.getBoolean("haptics", true)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                val next = (styleMode + 1) % 4
                styleMode = next
                prefs.edit().putInt("name_anim_style", next).apply()
                android.widget.Toast.makeText(this@MainActivity, "Name style: ${styleNames[next]}", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        c.addView(heroName, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)).apply { topMargin = dp(4) })
        animateEntrance(heroName, 140L)

        statusText = label("Listening...", 17f, Color.argb(238, 241, 245, 249), false).apply {
            gravity = Gravity.CENTER
        }
        c.addView(statusText, params(4))

        // Frosted Assistant & User Bubbles
        heardText = bubble(true)
        replyText = bubble(false)
        c.addView(replyText)
        c.addView(heardText)

        errorText = label("", 12f, amber).apply { gravity = Gravity.CENTER }
        c.addView(errorText, params(8))

        // Sculpted Metallic-Blue Acoustic Mic Button
        micBtn = NeonMicView(this).apply {
            isClickable = true
            setOnClickListener {
                if (prefs.getBoolean("haptics", true)) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                if (RiyaService.state == "stopped") startRiya() else stopService(Intent(this@MainActivity, RiyaService::class.java))
            }
            pressable(this)
        }
        c.addView(micBtn, LinearLayout.LayoutParams(dp(110), dp(110)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(22) })
        animateEntrance(micBtn, 190L)
        micHint = label("Tap to Speak", 14f, Color.argb(230, 226, 232, 240), true).apply { gravity = Gravity.CENTER }
        c.addView(micHint, params(6))

        // Quick-Command Pill Strip
        val promptScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) blockSwipe = true; false }
            layoutParams = params(20)
        }
        val promptRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "“Hey Riya, what's the time?”",
            "“Hey Riya, call Dwaraka”",
            "“$name, play next song”",
            "“$name, explain gravity in Telugu”"
        ).forEach { sample ->
            val chip = TextView(this).apply {
                text = sample
                textSize = 13f
                setTextColor(Color.rgb(248, 250, 252))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(Color.argb(105, 255, 255, 255), Color.argb(55, 226, 232, 240))
                ).apply {
                    cornerRadius = dp(18).toFloat()
                    setStroke(1, Color.argb(115, 255, 255, 255))
                }
                setPadding(dp(14), dp(9), dp(14), dp(9))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = dp(8)
                }
            }
            promptRow.addView(chip)
        }
        promptScroll.addView(promptRow)
        c.addView(promptScroll)
        animateEntrance(promptScroll, 240L)

        // Glass Telemetry Strip
        fun hudCol(title: String): Pair<LinearLayout, TextView> {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
            col.addView(label(title, 10f, Color.argb(190, 226, 232, 240), true).apply { letterSpacing = 0.14f; gravity = Gravity.CENTER })
            val v = TextView(this).apply {
                textSize = 13f; gravity = Gravity.CENTER; setTextColor(white)
                typeface = semi
                setPadding(0, dp(3), 0, 0)
            }
            col.addView(v)
            return Pair(col, v)
        }
        val hudCard = card().apply { layoutParams = params(16) }
        val hudRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val h1 = hudCol("ENGINE"); val h2 = hudCol("SIGNAL"); val h3 = hudCol("BATTERY")
        hudHear = h1.second; hudSignal = h2.second; hudBattery = h3.second
        hudRow.addView(h1.first); hudRow.addView(h2.first); hudRow.addView(h3.first)
        hudCard.addView(hudRow)
        c.addView(hudCard)
        animateEntrance(hudCard, 290L)

        // Bento Quick-Action Cards
        fun tile(): TextView = TextView(this).apply {
            textSize = 14f
            setTextColor(white)
            setLineSpacing(0f, 1.15f)
            background = rounded(Color.parseColor("#161133"), 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            minHeight = dp(84)
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) }
            pressable(this)
        }
        homeVoiceTile = tile().apply { setOnClickListener { startActivity(Intent(this@MainActivity, VoiceTrainActivity::class.java)) } }
        homeTipTile = tile().apply { setOnClickListener { showTab(1) } }
        val tileRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(12) }
        tileRow.addView(homeVoiceTile)
        tileRow.addView(homeTipTile)
        c.addView(tileRow)

        val histTile = tile().apply {
            text = "\uD83D\uDCAC  Chat History\nRecent voice logs"
            setOnClickListener { startActivity(Intent(this@MainActivity, HistoryActivity::class.java)) }
        }
        val setupTile = tile().apply {
            text = "\uD83D\uDEE1\uFE0F  Call Guard & Setup\nPermissions & screening"
            setOnClickListener { showTab(2) }
        }
        val tileRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        tileRow2.addView(histTile)
        tileRow2.addView(setupTile)
        c.addView(tileRow2)

        homeSetupChip = label("", 14f, amber, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = rounded(Color.parseColor("#161133"), 14)
            isClickable = true
            setOnClickListener { showTab(2) }
            layoutParams = params(12)
        }
        pressable(homeSetupChip)
        c.addView(homeSetupChip)

        return pageScroll(c)
    }

    // ---------- page 2: Features (like WhatsApp Status + chat list) ----------
    private fun features(name: String): List<Feature> = listOf(
        Feature("📞", "Instant caller name", "Says who is calling the moment the phone rings",
            teal, teal2, listOf(
                "I say the saved name first. If the number is saved in a different format, or only the call log knows the name, I use that likely name. If nobody knows it, I read the number digit by digit.",
                "Say “answer” or “reject” without touching the phone.",
                "Works with no internet. For the fastest start turn on Setup › Instant caller name."
            )) { callScreeningOn() && granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.READ_PHONE_STATE) },
        Feature("🧠", "Ask me anything", "Any question, any language, answers start in about a second",
            purple, pink, listOf(
                "“$name, why is the sky blue?”",
                "Speak Telugu, Hindi, English… I reply in the same language.",
                "Weather, news, scores and prices use live Google Search.",
                "Every answer comes from Google, spoken sentence by sentence."
            )) { prefs.getString("gemini_key", "").orEmpty().isNotBlank() },
        Feature("📶", "Weak-signal mode", "Stays fast and works properly even on a very slow connection",
            green, teal, listOf(
                "On a weak signal I hear you on the phone and speak with the on-phone voice, so only the Google answer waits for the network.",
                "When the signal is good again I switch back by myself. The chip at the top shows which mode is active.",
                "Answers always come from Google, so a good connection gives the fastest replies."
            ), null),
        Feature("▶️", "Inside YouTube and other apps", "$name understands the app you are in",
            red, amber, listOf(
                "In YouTube: “$name, go home” opens YouTube Home (the phone stays in YouTube), “go back” goes one step back, “phone home” leaves.",
                "“$name, search lofi music” searches YouTube. “play the second video” opens the 2nd video on the screen.",
                "“subscriptions”, “shorts”, “library”, “history”, “liked videos”, “downloads”, “notifications” jump to that tab.",
                "While watching: “full screen”, “skip ad”, “like”, “subscribe”, “captions”, “speed 1.5”, “forward 30 seconds”, “rewind 10 seconds”.",
                "In any app: “scroll down”, “scroll to top”, “tap Settings” (presses the button with that name), “search shoes” (uses the app’s own search box).",
                "Needs ${AppInfo.NAME} switched on in Accessibility. Never used inside banking and payment apps."
            ), null),
        Feature("🧮", "Notes, maths and quick tools", "Work with no internet, answered instantly",
            amber, pink, listOf(
                "“$name, take a note, buy milk”  then  “read my notes”  or  “delete my last note”.",
                "“$name, calculate 25 times 4”, “15 percent of 800”, “square root of 144”. Number words like twenty five and two lakh work too.",
                "“$name, flip a coin”, “roll a dice”, “pick a number between 1 and 50”.",
                "“$name, battery level” and “good morning” (time, date, battery and notes in one go).",
                "“$name, remind me to call mom at 6 pm”, “remind me in 10 minutes to drink water”, “remind me every day at 8 am to …”. Say “what are my reminders” or “cancel my reminders”. They ring as a notification even if the app is closed and survive a restart.",
                "“$name, find my phone” plays a loud alert for 10 seconds.",
                "Add the Notes tile to Quick Settings (swipe down twice, pencil icon) for one-tap notes.",
                "Open Home, tap your avatar, then Open notes to read, copy, share or delete notes."
            ), null),
        Feature("📲", "Call people", "“$name, call Vinod”",
            blue, purple, listOf(
                "“$name, call Vinod”",
                "Several people with the same name: I read them numbered, you say the number.",
                "Names the speech engine mishears are matched to your contacts."
            )) { granted(Manifest.permission.READ_CONTACTS) && granted(Manifest.permission.CALL_PHONE) },
        Feature("💬", "WhatsApp", "Messages, voice calls and video calls",
            green, teal, listOf(
                "“$name, send WhatsApp to Amma saying hello”",
                "“$name, open WhatsApp Business Ramu call” / “… Ramu video call”",
                "“$name, open WhatsApp Ramu”, then speak your message and say send."
            )) { accessibilityOn() },
        Feature("⌨️", "Type by voice", "Speak, and I type at the cursor, anywhere",
            amber, orange, listOf(
                "Put the cursor in any text box and say “$name, start typing”.",
                "Say: send · new line · delete that · clear text · stop typing.",
                "One sentence only: “$name, type I will be late today”.",
                "Smart auto-correct fixes spelling online (Settings)."
            )) { accessibilityOn() },
        Feature("☎️", "During a call", "Completely silent. Only her name + a call command works",
            teal, purple, listOf(
                "While you talk on a call I never speak and never answer ordinary talk. I only react when you say my name first.",
                "“$name, cut the call”  ·  “$name, speaker on”  ·  “$name, video call” (turn on video)",
                "“$name, turn on Wi-Fi” / “turn off Bluetooth”: I press the switch in Quick Settings for you.",
                "You get a small buzz instead of a spoken answer: one buzz = done, two buzzes = could not.",
                "Needs Accessibility ON and the Phone permission. Video works only if your phone, SIM or app supports video calling."
            )) { accessibilityOn() && granted(Manifest.permission.ANSWER_PHONE_CALLS) },
        Feature("🎵", "Music control", "Play, pause, next and previous in any music app",
            pink, purple, listOf(
                "“$name, play Kesariya” · “start playing music” · “stop music”",
                "“$name, play next song” · “play previous song”",
                "“$name, play music on JioSaavn” (Spotify, PLAYit, YouTube Music…).",
                "While music plays only “stop music”, “next song” and “previous song” are listened for, so noise cannot trigger anything else."
            )),
        Feature("🎬", "Reels & Shorts", "Hands-free next, previous, pause and mute",
            red, pink, listOf(
                "Say “$name, next” once, then just “next”, “previous”, “pause”, “play”, “mute”.",
                "With Voice Match on, no name is needed at all."
            )) { accessibilityOn() },
        Feature("💸", "Pay by voice", "PhonePe, Paytm, Google Pay, BHIM",
            teal, green, listOf(
                "“$name, open PhonePe send Vinod 500”",
                "I confirm the name and amount, fill everything and stop at the UPI PIN. You type the PIN, I never see it."
            )) { accessibilityOn() },
        Feature("🚀", "Open any app", "“$name, open Instagram”",
            blue, teal2, listOf("“$name, open Instagram” · “open Settings” · “open PhonePe”", "Every app on the phone works.")),
        Feature("🔦", "Phone controls", "Flashlight, volume, lock, camera, screenshots",
            orange, amber, listOf(
                "“$name, flashlight on” · “volume 60” · “lock screen” · “open camera”",
                "“go home” (phone home, in any app) · “go back” · “recent apps” · “take a screenshot” · “open notifications”",
                "“$name, silent” = stop talking and ignore everything until you say “Hey $name”",
                "“$name, close all apps”"
            )) { accessibilityOn() },
        Feature("⏰", "Alarms & timers", "“set alarm for seven thirty a m”",
            purple, blue, listOf("“$name, set alarm for seven thirty a m”", "“$name, set a timer for five minutes”")),
        Feature("🔒", "Voice Match", "Answers only to your voice",
            purple, pink, listOf(
                "Open Settings › Voice Match and say 8 short phrases, like Set Up Hey Riya.",
                "After that other people and crowd talk are ignored, even for “stop music”."
            )) { !prefs.getString("voice_print", "").isNullOrBlank() && prefs.getBoolean("voice_lock", false) },
        Feature("✋", "Say “stop” any time", "Cuts my reply instantly and I am ready again",
            red, orange, listOf("Say “stop” while I am talking and I go quiet at once.", "The next sentence works without my name for a few seconds.")),
        Feature("🎙", "Voice panel", "Glowing acoustic wave on the screen and the lock screen",
            blue, purple, listOf("A glowing blue, purple and pink wave follows your voice with a live transcript.", "Switch it in Settings.")),
        Feature("😄", "Small talk", "Time, date, battery, jokes",
            amber, pink, listOf("“$name, what's the time?”", "“$name, tell me a joke”", "“$name, battery”"))
    )

    /** iOS app-icon / Settings-icon shape: rounded square with a soft top-to-bottom gradient. */
    private fun squircle(c1: Int, c2: Int, radius: Int) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(c1, c2)).apply { cornerRadius = dp(radius).toFloat() }

    private fun featureRow(f: Feature): View {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.parseColor("#161133"), 16)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = params(10)
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val av = TextView(this).apply {
            text = f.emoji
            textSize = 20f
            gravity = Gravity.CENTER
            background = squircle(f.c1, f.c2, 10)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12); marginEnd = dp(8) }
            addView(label(f.title, 17f, white, true))
            addView(label(f.sub, 14f, soft).apply { maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END })
        }
        val chip = TextView(this).apply {
            textSize = 11f
            typeface = semi
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
        }
        head.addView(av); head.addView(col); head.addView(chip)
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        f.tips.forEach { tip ->
            details.addView(label("•  $tip", 14f, Color.parseColor("#F1F5F9")).apply { setPadding(0, dp(5), 0, 0); setLineSpacing(0f, 1.1f) })
        }
        wrap.addView(head)
        wrap.addView(details)
        wrap.setOnClickListener {
            TransitionManager.beginDelayedTransition(featuresList)
            details.visibility = if (details.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        chip.setOnClickListener { if (f.ready != null && !(try { f.ready.invoke() } catch (e: Exception) { false })) showTab(2) else wrap.performClick() }
        pressable(wrap)
        featureRows.add(Triple(wrap, f, chip))
        featureSearch.add(wrap to (f.title + " " + f.sub + " " + f.tips.joinToString(" ")).lowercase())
        return wrap
    }

    private fun refreshFeatures() {
        for ((_, f, chip) in featureRows) {
            val r = f.ready
            if (r == null) {
                chip.text = "Auto"
                chip.setTextColor(purple)
                chip.background = rounded(Color.parseColor("#3338BDF8"), 12)
            } else {
                val ok = try { r() } catch (e: Exception) { false }
                chip.text = if (ok) "Ready" else "Set up ›"
                chip.setTextColor(if (ok) teal else amber)
                chip.background = rounded(if (ok) Color.parseColor("#3334D399") else Color.parseColor("#33FBBF24"), 12)
            }
        }
    }

    private fun storyView(f: Feature, onClick: () -> Unit): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(76), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val icon = TextView(this).apply {
            text = f.emoji
            textSize = 28f
            gravity = Gravity.CENTER
            background = squircle(f.c1, f.c2, 15)
        }
        cell.addView(icon, LinearLayout.LayoutParams(dp(60), dp(60)))
        cell.addView(label(f.title, 11f, soft).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(dp(2), dp(6), dp(2), 0)
        })
        pressable(cell)
        return cell
    }

    private fun buildFeatures(name: String): View {
        val c = pageContent()
        sectionTitle(c, "Everything $name can do", "Tap a feature to see how to use it")

        val search = input("Search features…", "").apply {
            background = rounded(Color.parseColor("#161133"), 12)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            layoutParams = params(14)
        }
        c.addView(search)

        val list = features(name)
        featuresList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) blockSwipe = true; false }
        }
        val stories = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, dp(4)) }
        hs.addView(stories)
        c.addView(hs, params())

        list.forEach { featuresList.addView(featureRow(it)) }
        list.forEachIndexed { i, f ->
            stories.addView(storyView(f) {
                val row = featureRows[i].first
                featuresScroll.post {
                    featuresScroll.smoothScrollTo(0, (featuresList.top + row.top - dp(8)).coerceAtLeast(0))
                    val details = (row as ViewGroup).getChildAt(1)
                    if (details.visibility != View.VISIBLE) row.performClick()
                }
            })
        }
        c.addView(featuresList)

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c1: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c2: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty().trim().lowercase()
                TransitionManager.beginDelayedTransition(featuresList)
                for ((v, hay) in featureSearch) v.visibility = if (q.isEmpty() || hay.contains(q)) View.VISIBLE else View.GONE
            }
        })
        featuresScroll = pageScroll(c)
        return featuresScroll
    }

    // ---------- page 3: Setup ----------
    private fun buildSetup(): View {
        val c = pageContent()
        sectionTitle(c, "Setup", "Tap each step once. Green means done.")

        val prog = card()
        setupSummary = label("", 17f, white, true)
        prog.addView(setupSummary)
        val track = FrameLayout(this).apply { background = rounded(Color.parseColor("#261D56"), 5) }
        setupFill = View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(purple, purple)).apply { cornerRadius = dp(5).toFloat() }
            pivotX = 0f
            scaleX = 0f
        }
        track.addView(setupFill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        prog.addView(track, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(10)).apply { topMargin = dp(10) })
        c.addView(prog)

        val setup = card()
        statusViews.clear()
        steps().forEachIndexed { i, st -> setup.addView(stepRow(i + 1, st)) }
        c.addView(setup)

        return pageScroll(c)
    }

    // ---------- page 4: Settings ----------
    private fun buildSettings(name: String): View {
        val c = pageContent()
        sectionTitle(c, "Settings", "Make $name yours")

        val gemCard = card()
        gemCard.addView(label("✦ Gemini AI Engine (Primary Brain & Speech)", 17f, white, true))
        gemCard.addView(label("${AppInfo.NAME} runs exclusively on Google Gemini for voice transcription, natural Telugu/English responses, and live Google Search. Get your free key at aistudio.google.com/apikey.", 12f, soft))
        geminiBox = input("Paste Gemini API key", prefs.getString("gemini_key", "") ?: "", password = true)
        gemCard.addView(geminiBox)
        gemCard.addView(toggle("Speak replies in natural Telugu by default", "telugu_reply", true, 10))
        val lb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        lb.addView(bigButton("Languages I speak", teal, purple, false, 1f) { chooseLanguages() })
        gemCard.addView(lb)
        c.addView(gemCard)

        val nameCard = card()
        nameCard.addView(label("Assistant identity", 15f, white, true))
        nameCard.addView(label("Say \u201cHey $name\u201d before commands", 12f, soft))
        nameBox = input("e.g. ${AppInfo.NAME}, Jarvis, Maya", name)
        nameCard.addView(nameBox)
        nameCard.addView(label("Your name", 12f, soft).apply { setPadding(0, dp(10), 0, 0) })
        ownerBox = input("e.g. RK", prefs.getString("owner", "RK") ?: "RK")
        nameCard.addView(ownerBox)
        nameCard.addView(label("What I say when you call me (Telugu or English)", 12f, soft).apply { setPadding(0, dp(10), 0, 0) })
        replyBox = input("చెప్పు చిన్నా", prefs.getString("wake_reply", "చెప్పు చిన్నా") ?: "చెప్పు చిన్నా")
        nameCard.addView(replyBox)
        nameCard.addView(toggle("Only respond after wake word (\u201cHey $name\u201d)", "wake_required", true, 12))
        nameCard.addView(toggle("Floating voice panel (also on lock screen)", "voice_ui", true, 12))
        c.addView(nameCard)

        val aiCard = card()
        aiCard.addView(label("AI brain (optional)", 15f, white, true))
        aiCard.addView(label("Paste an Anthropic API key so I can chat and answer any question. Leave empty to use Gemini / offline chat.", 12f, soft))
        keyBox = input("API key", prefs.getString("ai_key", "") ?: "", password = true)
        aiCard.addView(keyBox)
        c.addView(aiCard)

        val typeCard = card()
        typeCard.addView(label("Type by voice", 17f, white, true))
        typeCard.addView(toggle("Smart auto-correct (online, uses your Gemini / AI key)", "smart_fix", true, 10))
        c.addView(typeCard)

        val vmCard = card()
        vmCard.addView(label("Voice Match (only my voice)", 17f, white, true))
        vmCard.addView(label("Train ${AppInfo.NAME} to know your voice, like Set Up Hey Riya. After that she ignores other people. You can test it, improve it and change how strict it is.", 12f, soft))
        val vmStatus = label("", 14f, teal).apply { setPadding(0, dp(10), 0, 0) }
        fun vmRefresh() {
            val has = !prefs.getString("voice_print", "").isNullOrBlank()
            vmStatus.text = if (has && prefs.getBoolean("voice_lock", false)) "\u2713 Voice locked: ${AppInfo.NAME} answers only to you"
                else if (has) "Voice trained but lock is OFF" else "No voice trained yet"
            refreshFeatures()
        }
        vmRefresh()
        vmStatusRef = { vmRefresh() }
        vmCard.addView(vmStatus)
        val vmRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        vmRow.addView(bigButton("Open Voice Match", teal, purple, false, 1f) {
            startActivity(Intent(this, VoiceTrainActivity::class.java))
        })
        vmCard.addView(vmRow)
        c.addView(vmCard)

        val unlockCard = card()
        unlockCard.addView(label("Phone unlock (PIN)", 17f, white, true))
        unlockCard.addView(label("When the phone is locked and a command needs it open (call, open an app, payment ...), ${AppInfo.NAME} wakes the screen, types your PIN, then does the task. In a payment app she also types it if the app asks to be unlocked. She NEVER types your UPI PIN: that one is always yours. The PIN is stored encrypted on this phone only. Needs Accessibility ON and a number-PIN lock screen.", 12f, soft))
        val pinStatus = label("", 14f, teal).apply { setPadding(0, dp(10), 0, 0) }
        fun pinRefresh() { pinStatus.text = if (PinVault.has(this)) "✓ PIN saved (encrypted)" else "No PIN saved yet" }
        pinRefresh()
        unlockCard.addView(pinStatus)
        val pinBox = input("Phone lock PIN (numbers only)", "")
        pinBox.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        unlockCard.addView(pinBox)
        unlockCard.addView(toggle("Unlock automatically for voice commands", "auto_unlock", true, 10))
        unlockCard.addView(toggle("Only my voice can unlock (needs Voice Match)", "unlock_voice_only", true, 10))
        unlockCard.addView(toggle("Unlock for every command, even volume and flashlight", "unlock_all", true, 10))
        unlockCard.addView(toggle("Gemini Live voice chat when the phone is locked (say ${AppInfo.NAME}, then talk)", "live_when_locked", true, 10))
        unlockCard.addView(label("Safety: with this ON, a stranger, a TV or a video saying the name cannot make ${AppInfo.NAME} type your PIN. If you switch it OFF, anyone who says the name near the phone can unlock it.", 12f, soft))
        val pinRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        pinRow.addView(bigButton("Save PIN", teal, purple, false, 1.5f) {
            val v = pinBox.text.toString().trim()
            if (v.length < 4 || !v.all { it.isDigit() }) Toast.makeText(this, "The PIN must be numbers only, at least 4 digits", Toast.LENGTH_LONG).show()
            else if (PinVault.save(this, v)) { pinBox.setText(""); pinRefresh(); Toast.makeText(this, "PIN saved", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(this, "Could not save the PIN on this phone", Toast.LENGTH_LONG).show()
        })
        pinRow.addView(bigButton("REMOVE", red, red, true, 1f) { PinVault.clear(this); pinRefresh() })
        unlockCard.addView(pinRow)
        c.addView(unlockCard)

        val payGuardCard = card()
        payGuardCard.addView(label("Payment app guard", 17f, white, true))
        payGuardCard.addView(label("Banks and payment apps block ${AppInfo.NAME} on purpose: an app that can read the screen is exactly what banking fraud malware uses, so they refuse to run while any such app is switched on, including ${AppInfo.NAME}. There is no safe way for ${AppInfo.NAME} to hide from that check or to switch herself off and on \u2014 Android does not allow an app to flip its own Accessibility switch, so this cannot be automatic. What ${AppInfo.NAME} CAN do: notice the moment a payment app opens, and show a notification that takes you straight to the Accessibility screen so turning ${AppInfo.NAME} off, and back on afterwards, is one tap instead of a search through Settings.", 12f, soft))
        payGuardCard.addView(toggle("Notify me when a payment or banking app opens or closes", "pay_guard", true, 10))
        val payExtraBox = input("Add another app's package name (e.g. com.something.bank)", prefs.getString("pay_watch_extra", "") ?: "")
        payGuardCard.addView(payExtraBox)
        payGuardCard.addView(bigButton("Add to watched apps", teal, purple, false, 1f) {
            val v = payExtraBox.text.toString().trim()
            if (v.isNotEmpty()) {
                val cur = prefs.getString("pay_watch_extra", "") ?: ""
                prefs.edit().putString("pay_watch_extra", if (cur.isEmpty()) v else "$cur,$v").apply()
                payExtraBox.setText("")
                Toast.makeText(this, "Added. ${AppInfo.NAME} will watch for it too.", Toast.LENGTH_SHORT).show()
            }
        })
        payGuardCard.addView(label("Paytm, PhonePe, Google Pay, BHIM and the common bank apps are already watched by default. Find a package name under the app's page in the Play Store, in the link after \u201cid=\u201d.", 12f, soft))
        payGuardCard.addView(label("Quicker: swipe down twice from the top of the screen (Quick Settings), tap the pencil / edit icon, and drag the \u201cRiya\u201d tile up next to Wi-Fi and Flashlight. Then switching ${AppInfo.NAME} off before a payment, and back on after, is a tap on that tile plus one real toggle, with no notification or search needed.", 12f, soft))
        c.addView(payGuardCard)

        val musicCard = card()
        musicCard.addView(label("Music by voice", 17f, white, true))
        musicCard.addView(label("${AppInfo.NAME} opens your music app (Spotify first) and controls it by voice. Turn on Voice Match so only YOUR voice can stop it in a crowd.", 12f, soft))
        musicCard.addView(toggle("Stay quiet while a video / movie / music plays (answer only after her name)", "quiet_media", true, 10))
        musicCard.addView(toggle("Hands-free guard while a video / reel / song plays (her name, next, previous, stop music, play next song)", "music_guard", true, 10))
        musicCard.addView(toggle("In Reels / Shorts, plain \u201cnext\u201d and \u201cprevious\u201d work without her name", "bare_media", true, 10))
        val mb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        mb.addView(bigButton("Choose music app", teal, purple, false, 1f) { chooseMusicApp() })
        musicCard.addView(mb)
        c.addView(musicCard)

        val voiceCard = card()
        voiceCard.addView(label("${AppInfo.NAME}'s voice", 17f, white, true))
        voiceCard.addView(label("${AppInfo.NAME} uses an Alexa-like voice automatically (and the on-phone voice when the signal is weak). Pick a different one below (★ = best natural voice). Restart ${AppInfo.NAME} after changing.", 12f, soft))
        val vb = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = params(10) }
        vb.addView(bigButton("Choose voice", teal, purple, false, 1f) { chooseVoice() })
        voiceCard.addView(vb)
        c.addView(voiceCard)

        val ears = card()
        ears.addView(label("Hearing", 17f, white, true))
        ears.addView(label("${AppInfo.NAME} switches to on-phone hearing by herself when the signal is weak. You can also force it on.", 12f, soft))
        ears.addView(toggle("Type my exact words only: nothing is added or changed (no AI correction, no automatic capital letters, full stops or contractions). Only spoken punctuation words like comma, full stop, question mark and new line become symbols. Turn off to get the full clean-up back.", "type_exact", true, 10))
        ears.addView(toggle("Online hearing first (Google speech, most accurate, also on a weak signal). ${AppInfo.NAME} uses on-phone hearing only where Google cannot hear: no internet, in a call, screen off or locked, or a video playing. Nothing is lost. Tap Start again after changing.", "online_only", true, 10))
        ears.addView(toggle("Offline hearing (always)", "offline_ears", false, 10))
        ears.addView(toggle("Hear from further away (boosts a quiet, distant voice automatically; turns on the phone's own automatic gain control too). Uses a little more battery and may react to background noise a bit more. Tap Start again after changing.", "far_mic", true, 10))
        ears.addView(toggle("Call guard: answer unknown callers for me, ask who and why, hang up on spam, robot and sales calls, and connect real people to me.", "call_guard", true, 10))
        ears.addView(toggle("If a saved contact calls and I do not answer, tell them I am busy and will call back.", "callback_msg", true, 10))
        ears.addView(toggle("Say answer or reject: swipe the call screen right to answer, left to reject.", "swipe_answer", true, 10))
        ears.addView(toggle("Silent listening: no start beep and no buzz from the microphone. Tap Start again after changing.", "silent_mic", true, 10))
        ears.addView(toggle("Google online hearing, silent: the phone's own microphone records you (no listening beep, music and videos keep playing at full sound, earbuds stay in music quality) and Google (Gemini) turns it into text online. Voice Match keeps working. Needs the Gemini key; with no internet the on-phone words are used. Tap Start again after changing.", "cloud_ears", true, 10))
        ears.addView(toggle("Use my earbuds microphone (Bluetooth music turns to call quality; wired earbuds are used automatically). Tap Start again after changing.", "earbud_mic", false, 10))
        val indianSwitch = android.widget.Switch(this).apply {
            text = "Indian-English hearing model"
            setTextColor(white)
            textSize = 14f
            isChecked = prefs.getString("vosk_model", "en-in") == "en-in"
            setOnCheckedChangeListener { _, on -> prefs.edit().putString("vosk_model", if (on) "en-in" else "en-us").apply() }
            layoutParams = params(8)
            styleSwitch(this)
        }
        ears.addView(indianSwitch)
        c.addView(ears)
        return pageScroll(c)
    }

    // ---------- lifecycle ----------
    private var themeAtCreate = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prevHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                getSharedPreferences("riya", Context.MODE_PRIVATE).edit()
                    .putString("last_crash", android.util.Log.getStackTraceString(throwable).take(1500))
                    .apply()
            } catch (_: Throwable) { }
            prevHandler?.uncaughtException(thread, throwable)
        }
        Themes.load(this); themeAtCreate = Themes.current.id
        prefs = getSharedPreferences("riya", Context.MODE_PRIVATE)
        if (!prefs.contains("name_v8")) prefs.edit().putString("name", AppInfo.NAME).putBoolean("name_v8", true).apply()   // the app is now called Dhawni
        Motion.apply(this)   // still background in Battery Saver or when the battery is low
        if (!prefs.contains("voice_v4")) prefs.edit().remove("tts_voice").putBoolean("voice_v4", true).apply()   // switch everyone to the Alexa-like default once
        if (!prefs.contains("voice_v3")) prefs.edit().remove("tts_voice").putBoolean("voice_v3", true).apply()   // switch everyone to the natural voice default once
        if (!prefs.contains("name_v7")) prefs.edit().putString("name", AppInfo.NAME).putBoolean("name_v7", true).apply()   // one app name for everyone
        if (!prefs.contains("wake_v5")) prefs.edit().putBoolean("wake_required", true).putBoolean("wake_v5", true).apply()   // Respond only after \u201cHey <name>\u201d
        if (!prefs.contains("name_v9_riya")) prefs.edit().putString("name", AppInfo.NAME).putBoolean("wake_required", true).putBoolean("name_v9_riya", true).apply()
        if (!prefs.contains("no_google_voice_v1")) prefs.edit().putBoolean("no_google_voice", true).putBoolean("no_google_voice_v1", true).apply()
        if (!prefs.contains("gemini_only_v9")) prefs.edit().putBoolean("offline_ears", false).putBoolean("online_only", true).putBoolean("cloud_ears", true).putBoolean("search_all", true).putBoolean("gemini_only_v9", true).apply()
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val name = prefs.getString("name", AppInfo.NAME) ?: AppInfo.NAME
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AuroraDrawable(resources.displayMetrics.density)   // deep-space gradient with glows
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insetTop(insets), 0, insetBottom(insets))
            insets
        }
        root.addView(buildTopBar(name), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        pageHost = FrameLayout(this)
        pages.clear()
        pages.add(buildHome(name))
        pages.add(lazyPage { buildFeatures(name) })   // heavy tabs are built the first time they are opened: faster start
        pages.add(buildSetup())                        // Setup stays eager: the Home chip needs its step status
        pages.add(lazyPage { buildSettings(name) })
        pages.forEachIndexed { i, p ->
            pageHost.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            p.visibility = if (i == 0) View.VISIBLE else View.GONE
        }
        root.addView(pageHost, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(buildNav(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        root.requestApplyInsets()
        if (!Boot.shown) { Boot.shown = true; if (!prefs.getBoolean("quick_start", false)) showBoot() }
        updateNav()
        staggerIn(pages[0])
    }

    @Suppress("DEPRECATION")
    private fun insetTop(i: WindowInsets): Int =
        if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).top else i.systemWindowInsetTop

    @Suppress("DEPRECATION")
    private fun insetBottom(i: WindowInsets): Int =
        if (Build.VERSION.SDK_INT >= 30) maxOf(i.getInsets(WindowInsets.Type.systemBars()).bottom, i.getInsets(WindowInsets.Type.ime()).bottom)
        else i.systemWindowInsetBottom

    override fun onResume() {
        super.onResume()
        Themes.load(this); if (themeAtCreate != Themes.current.id) { recreate(); return }
        Motion.apply(this)
        refreshSetup()
        applyState()
        try { vmStatusRef?.invoke() } catch (e: Exception) { }
        ringAnims.forEach { try { if (!it.isStarted) it.start() } catch (e: Exception) { } }
        RiyaService.listener = { runOnUiThread { applyState() } }
    }

    override fun onPause() {
        ChatLog.flushNow(this)
        RiyaService.listener = null
        ringAnims.forEach { try { it.cancel() } catch (e: Exception) { } }
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshSetup()
    }
}

/**
 * Line icons drawn in code (house, sparkle, check-circle, sliders) so they tint like iOS SF Symbols.
 * Paths are built once per size: nothing is allocated while drawing.
 */
class TabIconView(ctx: Context, private val kind: Int) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 1.9f
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF8E8E93.toInt()
    }
    private val path = Path()

    fun setTint(c: Int) { if (paint.color != c) { paint.color = c; invalidate() } }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        val u = min(w, h) / 24f
        val ox = (w - 24f * u) / 2f
        val oy = (h - 24f * u) / 2f
        fun x(v: Float) = ox + v * u
        fun y(v: Float) = oy + v * u
        path.reset()
        when (kind) {
            0 -> {   // house
                path.moveTo(x(3.5f), y(11f)); path.lineTo(x(12f), y(3.8f)); path.lineTo(x(20.5f), y(11f))
                path.moveTo(x(5.5f), y(9.6f)); path.lineTo(x(5.5f), y(20f)); path.lineTo(x(18.5f), y(20f)); path.lineTo(x(18.5f), y(9.6f))
                path.moveTo(x(10f), y(20f)); path.lineTo(x(10f), y(14.5f)); path.lineTo(x(14f), y(14.5f)); path.lineTo(x(14f), y(20f))
            }
            1 -> {   // sparkle
                path.moveTo(x(12f), y(3f))
                path.quadTo(x(12.8f), y(11.2f), x(21f), y(12f))
                path.quadTo(x(12.8f), y(12.8f), x(12f), y(21f))
                path.quadTo(x(11.2f), y(12.8f), x(3f), y(12f))
                path.quadTo(x(11.2f), y(11.2f), x(12f), y(3f))
                path.close()
            }
            2 -> {   // check in a circle
                path.addCircle(x(12f), y(12f), 9f * u, Path.Direction.CW)
                path.moveTo(x(8f), y(12.3f)); path.lineTo(x(11f), y(15.3f)); path.lineTo(x(16.2f), y(9.2f))
            }
            else -> {   // sliders
                path.moveTo(x(4f), y(7f)); path.lineTo(x(12.8f), y(7f)); path.moveTo(x(17.2f), y(7f)); path.lineTo(x(20f), y(7f))
                path.addCircle(x(15f), y(7f), 2.2f * u, Path.Direction.CW)
                path.moveTo(x(4f), y(12f)); path.lineTo(x(5.8f), y(12f)); path.moveTo(x(10.2f), y(12f)); path.lineTo(x(20f), y(12f))
                path.addCircle(x(8f), y(12f), 2.2f * u, Path.Direction.CW)
                path.moveTo(x(4f), y(17f)); path.lineTo(x(11.8f), y(17f)); path.moveTo(x(16.2f), y(17f)); path.lineTo(x(20f), y(17f))
                path.addCircle(x(14f), y(17f), 2.2f * u, Path.Direction.CW)
            }
        }
    }

    override fun onDraw(canvas: Canvas) { canvas.drawPath(path, paint) }
}
