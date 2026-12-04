package com.rama.riya

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Advanced profile: who you are, your level and usage streak, a live "readiness" score with one-tap fixes,
 * quick preferences, and settings backup / restore / reset. Everything stays on this phone.
 * Secrets (API keys, PIN, voice print, chat history) are never part of a backup.
 */
class ProfileActivity : Activity() {

    private val cyan: Int get() = Fx.cyan
    private val blue: Int get() = Themes.current.tint
    private val green = Color.parseColor("#34D399")
    private val amber = Color.parseColor("#FBBF24")
    private val red = Color.parseColor("#FB7185")
    private val grey = Color.parseColor("#94A3B8")
    private val semi: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    private lateinit var prefs: SharedPreferences
    private lateinit var content: LinearLayout
    private var firstResume = true

    /** Settings that a backup may contain (no keys, PIN, voice print or history). */
    private val backupKeys = listOf(
        "name", "owner", "langs", "vosk_model", "theme", "bg_anim", "low_batt_still", "haptics", "quick_start", "search_all",
        "wake_required", "voice_ui", "smart_fix", "auto_unlock", "unlock_voice_only", "unlock_all", "live_when_locked",
        "pay_guard", "quiet_media", "music_guard", "bare_media", "type_exact", "online_only", "offline_ears", "far_mic", "earbud_mic", "cloud_ears"
    )

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = semi
    }

    private fun lp(top: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }

    private fun card(title: String? = null, sub: String? = null): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Fx.glass(dp(18).toFloat(), resources.displayMetrics.density)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        if (title != null) c.addView(tv(title, 17f, Color.WHITE, true))
        if (sub != null) c.addView(tv(sub, 12f, grey).apply { setPadding(0, dp(2), 0, dp(4)) })
        content.addView(c, lp(12))
        return c
    }

    private fun button(text: String, filled: Boolean, color: Int = blue, onClick: () -> Unit): TextView = tv(text, 15f, if (filled) Color.WHITE else color, true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(14), dp(11), dp(14), dp(11))
        background = if (filled) Fx.accent(dp(14).toFloat()) else GradientDrawable().apply {
            setColor(Color.argb(24, 255, 255, 255)); cornerRadius = dp(14).toFloat(); setStroke(dp(1), Color.argb(140, Color.red(color), Color.green(color), Color.blue(color)))
        }
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, value: String): EditText = EditText(this).apply {
        setText(value); this.hint = hint
        setTextColor(Color.WHITE); setHintTextColor(grey); textSize = 16f
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        isSingleLine = true
        background = Fx.inset(dp(12).toFloat())
        setPadding(dp(14), dp(10), dp(14), dp(10))
    }

    private fun switchRow(c: LinearLayout, text: String, key: String, def: Boolean, after: (() -> Unit)? = null) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(tv(text, 14f, Color.WHITE), LinearLayout.LayoutParams(0, -2, 1f))
        val sw = Switch(this).apply {
            isChecked = prefs.getBoolean(key, def)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            trackTintList = ColorStateList(arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()), intArrayOf(green, Color.parseColor("#362A73")))
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean(key, on).apply(); after?.invoke() }
        }
        row.addView(sw)
        c.addView(row, lp(10))
    }

    // ------------------------------------------------------------------ lifecycle
    private var themeAtCreate = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this); themeAtCreate = Themes.current.id
        prefs = getSharedPreferences("riya", Context.MODE_PRIVATE)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AuroraDrawable(resources.displayMetrics.density)
        }
        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { v, i ->
            val top = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).top else i.systemWindowInsetTop
            val bottom = if (Build.VERSION.SDK_INT >= 30)
                maxOf(i.getInsets(WindowInsets.Type.systemBars()).bottom, i.getInsets(WindowInsets.Type.ime()).bottom)
            else i.systemWindowInsetBottom
            v.setPadding(0, top, 0, bottom)
            i
        }
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), 0) }
        nav.addView(tv("\u2039 Back", 17f, blue, true).apply { isClickable = true; setOnClickListener { finish() } }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(nav)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(32)) }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(content) },
            LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    override fun onResume() {
        super.onResume()
        Themes.load(this); if (themeAtCreate != Themes.current.id) { recreate(); return }
        if (firstResume) firstResume = false else render()   // coming back from a fix screen: refresh the score
    }

    // ------------------------------------------------------------------ data
    private class Check(val title: String, val sub: String, val ok: Boolean, val fix: () -> Unit)

    private fun accessibilityOn(): Boolean =
        (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").contains(packageName)

    private fun batteryFree(): Boolean = try {
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
    } catch (e: Exception) { false }

    private fun checks(): List<Check> {
        val assistant = AppInfo.NAME
        val hasPrint = !prefs.getString("voice_print", "").isNullOrBlank()
        return listOf(
            Check("Microphone", "Needed to hear \u201cHey $assistant\u201d",
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            },
            Check("Accessibility", "Lets $assistant tap, type and open apps for you", accessibilityOn()) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            },
            Check("Voice Match", if (hasPrint) "Trained. Lock: " + (if (prefs.getBoolean("voice_lock", false)) "on" else "off") else "Train it so only your voice works",
                hasPrint && prefs.getBoolean("voice_lock", false)) {
                startActivity(Intent(this, VoiceTrainActivity::class.java))
            },
            Check("Phone unlock PIN", "Stored encrypted on this phone only", PinVault.has(this)) {
                startActivity(Intent(this, MainActivity::class.java))   // Settings tab holds the PIN box
            },
            Check("Gemini AI key", "Free key for answers in any language", !prefs.getString("gemini_key", "").isNullOrBlank()) {
                startActivity(Intent(this, MainActivity::class.java))
            },
            Check("Battery: always listening", "Stops Android from putting $assistant to sleep", batteryFree()) {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (e: Exception) { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
            }
        )
    }

    private fun levelFor(total: Long): Pair<String, Long> = when {
        total < 10L -> "Newcomer" to 10L
        total < 100L -> "Regular" to 100L
        total < 500L -> "Power user" to 500L
        total < 2000L -> "Commander" to 2000L
        else -> "Legend" to Long.MAX_VALUE
    }

    // ------------------------------------------------------------------ UI
    private fun render() {
        content.removeAllViews()
        val owner = (prefs.getString("owner", "") ?: "").trim()
        val assistant = (prefs.getString("name", AppInfo.NAME) ?: AppInfo.NAME).ifBlank { AppInfo.NAME }
        val total = prefs.getLong("stat_total", 0L)
        val today = if ((prefs.getString("stat_last_day", "") ?: "") == SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())) prefs.getInt("stat_today", 0) else 0
        val streak = prefs.getInt("stat_streak", 0)
        val best = prefs.getInt("stat_best_streak", 0)
        val (level, nextAt) = levelFor(total)
        val list = checks()
        val okCount = list.count { it.ok }
        val score = okCount * 100 / list.size

        // ---- header
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        head.addView(AvatarView(this, (owner.firstOrNull() ?: assistant.first()).uppercase(), score), LinearLayout.LayoutParams(dp(112), dp(112)))
        head.addView(tv(if (owner.isEmpty()) "Your profile" else owner, 28f, Color.WHITE, true).apply { gravity = Gravity.CENTER }, lp(10))
        head.addView(tv("$level  \u2022  assistant \u201c$assistant\u201d", 14f, cyan).apply { gravity = Gravity.CENTER }, lp(2))
        content.addView(head, lp(4))

        // ---- usage
        val stats = card("Your activity", "Counted on this phone since " + (
            if (prefs.contains("stat_since")) SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(prefs.getLong("stat_since", 0L))) else "you started"))
        val grid = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun stat(v: String, l: String) {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
            col.addView(tv(v, 24f, Color.WHITE, true).apply { gravity = Gravity.CENTER })
            col.addView(tv(l, 11f, grey).apply { gravity = Gravity.CENTER })
            grid.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        }
        stat(total.toString(), "commands"); stat(today.toString(), "today"); stat("$streak\uD83D\uDD25", "day streak"); stat(best.toString(), "best streak")
        stats.addView(grid, lp(8))
        if (nextAt != Long.MAX_VALUE) {
            stats.addView(tv("${nextAt - total} more commands to the next level", 12f, grey), lp(10))
        }

        // ---- readiness
        val ready = card("Readiness $score%", "$okCount of ${list.size} ready. Tap a row to fix it.")
        val bar = View(this).apply {
            background = GradientDrawable().apply { setColor(Color.argb(40, 255, 255, 255)); cornerRadius = dp(4).toFloat() }
        }
        val track = android.widget.FrameLayout(this)
        track.addView(bar, android.widget.FrameLayout.LayoutParams(-1, dp(6)))
        track.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(blue, Themes.current.hi)).apply { cornerRadius = dp(4).toFloat() }
        }, android.widget.FrameLayout.LayoutParams((resources.displayMetrics.widthPixels - dp(66)) * score / 100, dp(6)))
        ready.addView(track, lp(6))
        for (c in list) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(8), 0, dp(8)); isClickable = true
                setOnClickListener { try { c.fix() } catch (e: Exception) { Toast.makeText(this@ProfileActivity, "Could not open that screen", Toast.LENGTH_SHORT).show() } }
            }
            row.addView(tv(if (c.ok) "\u2713" else "\u25CB", 18f, if (c.ok) green else amber, true).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(28), -2))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            col.addView(tv(c.title, 15f, Color.WHITE, true))
            col.addView(tv(c.sub, 12f, grey))
            row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tv(if (c.ok) "Ready" else "Fix \u203A", 13f, if (c.ok) green else amber, true))
            ready.addView(row, lp(2))
        }

        // ---- identity
        val id = card("Identity", "How $assistant calls you, and what you call $assistant")
        id.addView(tv("Your name", 12f, grey), lp(6))
        val ownerBox = field("e.g. Rama", owner); id.addView(ownerBox, lp(4))
        id.addView(tv("Assistant name (say \u201cHey \u2026\u201d)", 12f, grey), lp(10))
        val nameBox = field(AppInfo.NAME, assistant); id.addView(nameBox, lp(4))
        id.addView(tv("Languages: " + languageSummary(), 12f, cyan), lp(10))
        id.addView(button("Save", true) {
            val o = ownerBox.text.toString().trim()
            val n = nameBox.text.toString().trim().ifEmpty { AppInfo.NAME }
            prefs.edit().putString("owner", o).putString("name", n).apply()
            Toast.makeText(this, "Saved. Tap Start again so \u201c$n\u201d is used.", Toast.LENGTH_LONG).show()
            render()
        }, lp(12))

        // ---- in-app voice control
        val inapp = card("Inside YouTube and other apps", "Say \u201CHey $assistant\u201D then:")
        inapp.addView(tv("\u2022 go home (YouTube Home)  /  go back  /  phone home\n\u2022 search lofi music  /  play the second video\n\u2022 subscriptions  /  shorts  /  library  /  history  /  liked videos\n\u2022 full screen  /  skip ad  /  like  /  subscribe  /  captions\n\u2022 speed 1.5  /  forward 30 seconds  /  rewind 10 seconds\n\u2022 In any app: scroll down  /  scroll to top  /  tap Settings  /  search shoes", 13f, Color.WHITE).apply { setLineSpacing(0f, 1.15f) }, lp(6))

        // ---- voice notes and quick tools
        val nc = Notes.all(this).size
        val tools = card("Voice notes and quick tools", "Work with no internet. Say \u201CHey $assistant\u201D then:")
        tools.addView(tv("\u2022 take a note, buy milk  /  read my notes  /  delete my last note\n\u2022 calculate 25 times 4  /  15 percent of 800  /  square root of 144\n\u2022 flip a coin  /  roll a dice  /  pick a number between 1 and 50\n\u2022 battery level  /  good morning (daily briefing)  /  find my phone\n\u2022 remind me to call mom at 6 pm  /  remind me in 10 minutes to drink water\n\u2022 remind me every day at 8 am to take my medicine  /  what are my reminders  /  cancel my reminders", 13f, Color.WHITE).apply { setLineSpacing(0f, 1.15f) }, lp(6))
        tools.addView(button(if (nc == 0) "Open notes" else "Open notes ($nc)", true) { startActivity(Intent(this, NotesActivity::class.java)) }, lp(12))

        // ---- themes
        val thc = card("Theme", "Pick the look you like. It applies to every screen.")
        Themes.all.forEachIndexed { i, t ->
            val sel = i == Themes.index
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = GradientDrawable().apply {
                    setColor(Color.argb(if (sel) 50 else 22, 255, 255, 255)); cornerRadius = dp(14).toFloat()
                    setStroke(dp(if (sel) 2 else 1), if (sel) Color.WHITE else Color.argb(40, 255, 255, 255))
                }
                isClickable = true
                setOnClickListener { Themes.save(this@ProfileActivity, i); recreate() }
            }
            val dot = View(this).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, t.swatch).apply {
                    shape = GradientDrawable.OVAL; setStroke(dp(1), Color.argb(120, 255, 255, 255))
                }
            }
            row.addView(dot, LinearLayout.LayoutParams(dp(34), dp(34)))
            row.addView(tv(t.label, 15f, Color.WHITE, true).apply { setPadding(dp(14), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
            if (sel) row.addView(tv("\u2713", 18f, Color.WHITE, true))
            thc.addView(row, lp(8))
        }

        // ---- quick preferences
        val qp = card("Quick preferences", "Same switches as Settings, one tap away")
        switchRow(qp, "Only respond after \u201cHey $assistant\u201d", "wake_required", true)
        switchRow(qp, "Voice panel on screen and lock screen", "voice_ui", true)
        switchRow(qp, "Online hearing first (most accurate)", "online_only", true)
        switchRow(qp, "Hear from further away", "far_mic", true)
        switchRow(qp, "Type my exact words only", "type_exact", true)
        switchRow(qp, "Stay quiet while a video or music plays", "quiet_media", true)
        switchRow(qp, "Unlock by voice only (needs Voice Match)", "unlock_voice_only", true)
        switchRow(qp, "Obey a lone \u201Cnext\u201D, \u201Cprevious\u201D, \u201Chang up\u201D without my name", "bare_media", true)
        switchRow(qp, "Animated background (turn off to save battery)", "bg_anim", true) {
            Motion.apply(this)
            recreate()
        }
        switchRow(qp, "Still background when battery is 15% or less", "low_batt_still", true) { Motion.apply(this) }
        switchRow(qp, "Search the web for every question", "search_all", true)
        switchRow(qp, "Vibrate lightly when I tap", "haptics", true)
        switchRow(qp, "Skip the start-up animation (opens faster)", "quick_start", false)
        qp.addView(tv("Hearing changes apply after you tap Start again.", 12f, grey), lp(10))

        // ---- backup
        val bk = card("Backup and reset", "Names, languages and switches only. Keys, PIN, voice print and history are never included.")
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r1.addView(button("Export", false, blue) { exportSettings() }, LinearLayout.LayoutParams(0, -2, 1f))
        r1.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        r1.addView(button("Import from clipboard", false, blue) { importSettings() }, LinearLayout.LayoutParams(0, -2, 1.4f))
        bk.addView(r1, lp(8))
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        r2.addView(button("Clear history", false, amber) {
            AlertDialog.Builder(this).setTitle("Clear history?").setMessage("Deletes the saved conversation from this phone. Your usage counters stay.")
                .setPositiveButton("Clear") { _, _ -> ChatLog.clear(this); Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show() }
                .setNegativeButton("Cancel", null).show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        r2.addView(View(this), LinearLayout.LayoutParams(dp(10), 1))
        r2.addView(button("Reset settings", false, red) {
            AlertDialog.Builder(this).setTitle("Reset all settings?").setMessage("Switches, names and languages go back to defaults. Your keys, PIN and voice print are kept.")
                .setPositiveButton("Reset") { _, _ ->
                    val e = prefs.edit(); backupKeys.forEach { e.remove(it) }; e.apply()
                    Toast.makeText(this, "Settings reset", Toast.LENGTH_SHORT).show(); render()
                }.setNegativeButton("Cancel", null).show()
        }, LinearLayout.LayoutParams(0, -2, 1f))
        bk.addView(r2, lp(10))

        // ---- about
        val about = card("About")
        val ver = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }
        about.addView(tv("${AppInfo.NAME} $ver", 14f, Color.WHITE), lp(4))
        about.addView(tv("Everything is stored on this phone. Nothing is uploaded except what you ask the AI.", 12f, grey), lp(2))
    }

    private fun languageSummary(): String {
        val codes = (prefs.getString("langs", "te-IN,hi-IN") ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (codes.isEmpty()) return "not set"
        return codes.joinToString(", ") { c ->
            try { Locale.forLanguageTag(c).getDisplayLanguage(Locale.getDefault()).ifBlank { c } } catch (e: Exception) { c }
        }
    }

    private fun exportSettings() {
        val o = JSONObject()
        val all = prefs.all
        for (k in backupKeys) { val v = all[k]; if (v is Boolean || v is String) o.put(k, v) }
        val text = o.toString(2)
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"; putExtra(Intent.EXTRA_SUBJECT, "${AppInfo.NAME} settings backup"); putExtra(Intent.EXTRA_TEXT, text)
            }, "Export settings"))
        } catch (e: Exception) {
            (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("settings", text))
            Toast.makeText(this, "Copied to the clipboard", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importSettings() {
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val raw = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString() ?: ""
            val o = JSONObject(raw.trim())
            val e = prefs.edit()
            var n = 0
            for (k in backupKeys) {
                if (!o.has(k)) continue
                val v = o.get(k)
                if (v is Boolean) { e.putBoolean(k, v); n++ } else if (v is String && v.length <= 200) { e.putString(k, v); n++ }
            }
            e.apply()
            Toast.makeText(this, if (n == 0) "Nothing to import" else "Imported $n settings", Toast.LENGTH_SHORT).show()
            render()
        } catch (ex: Exception) {
            Toast.makeText(this, "Copy a settings backup first, then tap Import", Toast.LENGTH_LONG).show()
        }
    }
}

/** Big avatar: gradient disc with the initial, wrapped in a ring that fills with the readiness score. */
class AvatarView(ctx: Context, private val initial: String, private val score: Int) : View(ctx) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f * d; color = Color.argb(50, 255, 255, 255) }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f * d; strokeCap = Paint.Cap.ROUND; color = Fx.cyan }
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD) }
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val rr = minOf(w, h) / 2f - 4f * d
        oval.set(cx - rr, cy - rr, cx + rr, cy + rr)
        canvas.drawArc(oval, 0f, 360f, false, track)
        canvas.drawArc(oval, -90f, 360f * score / 100f, false, arc)
        val ir = rr - 10f * d
        disc.shader = android.graphics.LinearGradient(cx - ir, cy - ir, cx + ir, cy + ir, Themes.current.tint, Themes.current.hi, android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, ir, disc)
        text.textSize = ir * 1.05f
        canvas.drawText(initial, cx, cy - (text.descent() + text.ascent()) / 2f, text)
    }
}
