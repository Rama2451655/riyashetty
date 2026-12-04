package com.rama.riya

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/**
 * Galaxy Voice Match Studio:
 *  - Cosmic glass cards, animated orbital voice orb, live Galaxy plasma waveform,
 *    constellation step tracker with spring pulse animations, and 150cm far-field voice training.
 */
class VoiceTrainActivity : Activity() {

    private val blue: Int get() = Themes.current.tint
    private val green = Color.parseColor("#34D399")
    private val red = Color.parseColor("#FB7185")
    private val orange = Color.parseColor("#FBBF24")
    private val grey = Color.parseColor("#94A3B8")
    private val cell = Color.parseColor("#1C1C1E")
    private val sep = Color.parseColor("#33A78BFA")
    private val semi: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private lateinit var homePage: ScrollView
    private lateinit var runPage: LinearLayout

    // home widgets
    private lateinit var heroRingOuter: View
    private lateinit var heroDot: TextView
    private lateinit var heroTitle: TextView
    private lateinit var heroSub: TextView
    private lateinit var lockSwitch: Switch
    private lateinit var trainRowTitle: TextView
    private val segViews = ArrayList<TextView>()
    private var settingSwitch = false
    private var orbitAnim: ObjectAnimator? = null

    // run widgets
    private lateinit var topBtn: TextView
    private lateinit var stepBadge: TextView
    private lateinit var bigText: TextView
    private lateinit var subText: TextView
    private lateinit var wave: SiriWaveView
    private lateinit var dots: LinearLayout
    private lateinit var meterBox: LinearLayout
    private lateinit var meterFill: View
    private lateinit var meterRest: View
    private lateinit var scoreText: TextView
    private lateinit var heardText: TextView
    private lateinit var actions: LinearLayout
    private var dotsFor = -1
    private var lastBig = ""
    private var runShowing = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int): GradientDrawable {
        val r = dp(radius).toFloat()
        return when (color) {
            cell -> Fx.glass(r, resources.displayMetrics.density)
            Color.parseColor("#2C2C2E") -> Fx.inset(r)
            blue -> Fx.accent(r)
            else -> GradientDrawable().apply { setColor(color); cornerRadius = r }
        }
    }

    private fun text(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) typeface = semi
    }

    private fun pressable(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).alpha(0.75f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220).setInterpolator(OvershootInterpolator(1.6f)).start()
            }
            false
        }
    }

    private fun hasPrint() = !prefs.getString("voice_print", "").isNullOrBlank()
    private fun sampleCount() = prefs.getString("voice_prints", "").orEmpty().split(";").count { it.isNotBlank() }
    private fun serviceUp() = RiyaService.state != "stopped" && RiyaService.instance != null
    private fun name() = prefs.getString("name", AppInfo.NAME) ?: AppInfo.NAME

    // ---------------------------------------------------------------- build
    private var themeAtCreate = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this); themeAtCreate = Themes.current.id
        prefs = getSharedPreferences("riya", Context.MODE_PRIVATE)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        root = FrameLayout(this).apply { background = AuroraDrawable(resources.displayMetrics.density) }
        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { v, i ->
            val top = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).top else i.systemWindowInsetTop
            val bottom = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).bottom else i.systemWindowInsetBottom
            v.setPadding(0, top, 0, bottom)
            i
        }
        homePage = buildHome()
        runPage = buildRun()
        runPage.visibility = View.GONE
        root.addView(homePage, FrameLayout.LayoutParams(-1, -1))
        root.addView(runPage, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        refreshHome()
    }

    private fun group(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(cell, 18)
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18); marginStart = dp(16); marginEnd = dp(16) }
    }

    private fun footer(t: String) = text(t, 13f, grey).apply {
        setPadding(dp(28), dp(8), dp(28), 0)
        layoutParams = LinearLayout.LayoutParams(-1, -2)
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(sep)
        layoutParams = LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(16); marginEnd = dp(16) }
    }

    private fun row(title: String, sub: String?, color: Int, chevron: Boolean, onClick: () -> Unit): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            minimumHeight = dp(56)
            isClickable = true
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        val t = text(title, 17f, color, true)
        col.addView(t)
        if (sub != null) col.addView(text(sub, 13f, grey).apply { setPadding(0, dp(3), 0, 0) })
        r.addView(col)
        if (chevron) r.addView(text("\u203A", 24f, Color.parseColor("#7DD3FC")))
        pressable(r)
        r.tag = t
        return r
    }

    private fun buildHome(): ScrollView {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(40)) }

        val nav = LinearLayout(this).apply { gravity = Gravity.END; setPadding(dp(20), dp(10), dp(20), 0) }
        nav.addView(text("Done", 17f, blue, true).apply {
            isClickable = true
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = Fx.inset(dp(16).toFloat())
            setOnClickListener { finish() }
            pressable(this)
        })
        c.addView(nav)

        c.addView(text("Galaxy Voice Studio", 32f, Color.WHITE, true).apply { setPadding(dp(20), dp(6), dp(20), 0) })

        // Cosmic Hero Orb
        val hero = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(24), dp(20), dp(24), dp(4)) }
        val orbBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(116), dp(116))
        }
        heroRingOuter = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0x6638BDF8, 0x668B5CF6, 0x66F43F8E)
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(dp(2), 0xAA38BDF8.toInt())
            }
        }
        orbBox.addView(heroRingOuter, FrameLayout.LayoutParams(-1, -1))
        heroDot = TextView(this).apply {
            text = "\uD83C\uDF99"; textSize = 36f; gravity = Gravity.CENTER
        }
        orbBox.addView(heroDot, FrameLayout.LayoutParams(dp(92), dp(92), Gravity.CENTER))
        orbitAnim = ObjectAnimator.ofFloat(heroRingOuter, "rotation", 0f, 360f).apply {
            duration = 9000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            start()
        }
        hero.addView(orbBox)
        heroTitle = text("", 22f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(14), 0, 0) }
        heroSub = text("", 14f, grey).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0); setLineSpacing(0f, 1.15f) }
        hero.addView(heroTitle); hero.addView(heroSub)
        c.addView(hero)

        // switch + strictness
        val g1 = group()
        val sw = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(12)); minimumHeight = dp(56) }
        sw.addView(text("Only respond to my voice", 17f, Color.WHITE, true).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        lockSwitch = Switch(this).apply {
            val st = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(st, intArrayOf(Color.WHITE, Color.WHITE))
            trackTintList = ColorStateList(st, intArrayOf(green, Color.parseColor("#312659")))
            setOnCheckedChangeListener { _, on -> if (!settingSwitch) onLockToggled(on) }
        }
        sw.addView(lockSwitch)
        g1.addView(sw)
        g1.addView(divider())
        val sensWrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(12), dp(18), dp(16)) }
        sensWrap.addView(text("Voice Match Sensitivity", 13f, Color.parseColor("#7DD3FC"), true))
        val seg = LinearLayout(this).apply {
            background = rounded(Color.parseColor("#2C2C2E"), 12)
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LinearLayout.LayoutParams(-1, dp(40)).apply { topMargin = dp(8) }
        }
        arrayOf("Strict", "Balanced", "Far-Field").forEachIndexed { i, n ->
            val v = text(n, 14f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
                setOnClickListener { prefs.edit().putInt("voice_sens", i).apply(); refreshSeg() }
            }
            segViews.add(v); seg.addView(v)
        }
        sensWrap.addView(seg)
        g1.addView(sensWrap)
        c.addView(g1)
        c.addView(footer("Choose Far-Field to wake ${name()} effortlessly from 150 cm away, or Strict to block other voices."))

        // actions
        val g2 = group()
        g2.addView(row("Quick Cosmic Calibration", "6 phrases, 15 seconds (includes Hey Riya)", blue, true) { begin("quick") })
        g2.addView(divider())
        val train = row("Full Studio Training", null, blue, true) { begin("start") }
        trainRowTitle = train.tag as TextView
        g2.addView(train)
        g2.addView(divider())
        g2.addView(row("Boost 150 cm Far-Field", "Add 6 distance & room samples for instant response", Color.WHITE, true) {
            if (!hasPrint()) Toast.makeText(this, "Set up Voice Match first", Toast.LENGTH_SHORT).show() else begin("append")
        })
        g2.addView(divider())
        g2.addView(row("Live Voice Match Radar", "Speak to verify your voice print score", Color.WHITE, true) {
            if (!hasPrint()) Toast.makeText(this, "Set up Voice Match first", Toast.LENGTH_SHORT).show() else begin("test")
        })
        c.addView(g2)

        val g3 = group()
        g3.addView(row("Reset Voice Print", null, red, false) { confirmRemove() })
        c.addView(g3)

        c.addView(footer("Your voice signature is encrypted locally on this device and never uploaded."))

        return ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(c) }
    }

    private fun buildRun(): LinearLayout {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isClickable = true }

        val nav = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), 0) }
        topBtn = text("Cancel", 16f, blue, true).apply {
            isClickable = true
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = Fx.inset(dp(16).toFloat())
            setOnClickListener { endRun() }
            pressable(this)
        }
        nav.addView(topBtn)
        nav.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        stepBadge = text("", 13f, Color.parseColor("#FDE68A"), true).apply {
            setPadding(dp(12), dp(5), dp(12), dp(5))
            background = Fx.inset(dp(14).toFloat())
        }
        nav.addView(stepBadge)
        c.addView(nav)

        c.addView(View(this), LinearLayout.LayoutParams(-1, 0, 0.5f))

        bigText = text("", 30f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(dp(26), 0, dp(26), 0) }
        subText = text("", 16f, grey).apply { gravity = Gravity.CENTER; setPadding(dp(30), dp(12), dp(30), 0); setLineSpacing(0f, 1.18f) }
        c.addView(bigText); c.addView(subText)

        wave = SiriWaveView(this)
        c.addView(wave, LinearLayout.LayoutParams(-1, dp(200)).apply { topMargin = dp(12) })

        dots = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) }
        c.addView(dots, LinearLayout.LayoutParams(-1, -2))

        meterBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; weightSum = 100f; background = rounded(Color.parseColor("#2C2C2E"), 8) }
        meterFill = View(this).apply { background = Fx.accent(dp(8).toFloat()) }
        meterRest = View(this)
        meterBox.addView(meterFill, LinearLayout.LayoutParams(0, -1, 0f))
        meterBox.addView(meterRest, LinearLayout.LayoutParams(0, -1, 100f))
        c.addView(meterBox, LinearLayout.LayoutParams(-1, dp(14)).apply { marginStart = dp(44); marginEnd = dp(44); topMargin = dp(14) })
        scoreText = text("", 20f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        c.addView(scoreText)

        heardText = text("", 15f, Color.parseColor("#7DD3FC")).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(10), dp(32), 0); setTypeface(typeface, Typeface.ITALIC) }
        c.addView(heardText)

        c.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))

        actions = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), 0, dp(24), dp(24)) }
        c.addView(actions)
        return c
    }

    private fun button(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 17f, if (filled) Color.WHITE else blue, true).apply {
        gravity = Gravity.CENTER
        background = rounded(if (filled) blue else Color.parseColor("#2C2C2E"), 16)
        isClickable = true
        setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(54)).apply { topMargin = dp(10) }
        pressable(this)
    }

    // ---------------------------------------------------------------- home state
    private fun refreshSeg() {
        val cur = prefs.getInt("voice_sens", 2) // default Far-Field (2) for effortless 150cm pickup
        segViews.forEachIndexed { i, v ->
            v.background = if (i == cur) Fx.accent(dp(9).toFloat()) else null
            v.setTextColor(if (i == cur) Color.WHITE else grey)
        }
    }

    private fun refreshHome() {
        val has = hasPrint()
        val on = has && prefs.getBoolean("voice_lock", false)
        val ringColor = if (on) green else if (has) orange else blue
        heroDot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(65, Color.red(ringColor), Color.green(ringColor), Color.blue(ringColor)))
            setStroke(dp(2), ringColor)
        }
        heroTitle.text = if (on) "Galaxy Voice Lock Active" else if (has) "Voice Signature Ready" else "Calibrate Your Voice"
        val q = prefs.getInt("voice_quality", 0)
        val qLine = if (has && q > 0) "\nSignature clarity " + q + "%  \u00B7  " + (if (q >= 80) "stellar" else if (q >= 60) "strong" else "use Boost 150 cm") else ""
        heroSub.text = if (on) "${name()} responds exclusively to your voice.\n" + sampleCount() + " cosmic voice prints saved" + qLine
            else if (has) "Enable the switch above so ${name()} answers only to you."
            else "Train ${name()} for instant 150 cm far-field recognition."
        settingSwitch = true
        lockSwitch.isChecked = on
        settingSwitch = false
        trainRowTitle.text = if (has) "Re-calibrate Full Studio (14 phrases)" else "Full Studio Training (14 phrases)"
        refreshSeg()
    }

    private fun onLockToggled(on: Boolean) {
        if (on && !hasPrint()) {
            Toast.makeText(this, "Set up Voice Match first", Toast.LENGTH_SHORT).show()
            refreshHome()
            return
        }
        prefs.edit().putBoolean("voice_lock", on).apply()
        restartService()
        refreshHome()
    }

    private fun confirmRemove() {
        if (!hasPrint()) { Toast.makeText(this, "Nothing to remove", Toast.LENGTH_SHORT).show(); return }
        AlertDialog.Builder(this)
            .setTitle("Reset voice signature?")
            .setMessage("${name()} will answer to anyone until you calibrate again.")
            .setPositiveButton("Reset") { _, _ ->
                prefs.edit().remove("voice_print").remove("voice_prints").remove("voice_thresh")
                    .putBoolean("voice_lock", false).putBoolean("voice_enroll", false).apply()
                restartService()
                refreshHome()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun restartService() {
        if (!serviceUp()) return
        val i = Intent(this, RiyaService::class.java)
        stopService(i)
        startForegroundService(i)
    }

    // ---------------------------------------------------------------- training / test run
    private fun begin(cmd: String) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 11)
            Toast.makeText(this, "Allow the microphone, then tap again", Toast.LENGTH_LONG).show()
            return
        }
        VoiceTrain.reset()
        VoiceTrain.uiOpen = true
        VoiceTrain.phase = VoiceTrain.WAIT
        VoiceTrain.total = when (cmd) { "append", "quick" -> 6; else -> 14 }
        lastBig = ""
        dotsFor = -1
        runShowing = true
        homePage.visibility = View.GONE
        runPage.visibility = View.VISIBLE
        runPage.alpha = 0f
        runPage.translationY = dp(24).toFloat()
        runPage.animate().alpha(1f).translationY(0f).setDuration(280).setInterpolator(DecelerateInterpolator(2f)).start()
        render()

        val svc = RiyaService.instance
        if (svc != null && serviceUp() && svc.canTrain()) {
            svc.trainCommand(cmd)
        } else {
            VoiceTrain.pending = cmd
            val i = Intent(this, RiyaService::class.java)
            stopService(i)
            startForegroundService(i)
        }
        ui.postDelayed({
            if (runShowing && VoiceTrain.phase == VoiceTrain.WAIT) {
                VoiceTrain.phase = VoiceTrain.ERROR
                VoiceTrain.message = "The microphone did not start. Check that ${name()} has microphone permission, then try again."
                render()
            }
        }, 20000L)
    }

    private fun endRun() {
        if (!runShowing) return
        runShowing = false
        VoiceTrain.pending = null
        VoiceTrain.uiOpen = false
        try { RiyaService.instance?.trainCommand("cancel") } catch (e: Exception) { }
        VoiceTrain.reset()
        runPage.visibility = View.GONE
        homePage.visibility = View.VISIBLE
        refreshHome()
    }

    private fun buildDots(total: Int) {
        dots.removeAllViews()
        for (i in 0 until total) {
            val d = View(this).apply { background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.parseColor("#3B315E")) } }
            dots.addView(d, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginStart = dp(5); marginEnd = dp(5) })
        }
        dotsFor = total
    }

    private fun paintDots(step: Int, active: Boolean, all: Boolean) {
        for (i in 0 until dots.childCount) {
            val v = dots.getChildAt(i)
            val col = when {
                all || i < step -> green
                i == step && active -> blue
                else -> Color.parseColor("#3B315E")
            }
            (v.background as? GradientDrawable)?.setColor(col)
            val sc = if (i == step && active) 1.35f else 1.0f
            v.animate().scaleX(sc).scaleY(sc).setDuration(180).start()
        }
    }

    private fun pulseDot(index: Int) {
        if (index < 0 || index >= dots.childCount) return
        dots.getChildAt(index).animate().scaleX(1.85f).scaleY(1.85f).setDuration(140).withEndAction {
            dots.getChildAt(index)?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(200)?.setInterpolator(OvershootInterpolator(2f))?.start()
        }.start()
    }

    private fun setMeter(score: Int, color: Int) {
        if (color != green) (meterFill.background as? GradientDrawable)?.setColor(color)
        (meterFill.layoutParams as LinearLayout.LayoutParams).weight = score.toFloat()
        (meterRest.layoutParams as LinearLayout.LayoutParams).weight = (100 - score).toFloat()
        meterBox.requestLayout()
    }

    private fun setBig(t: String, color: Int) {
        if (t != lastBig) {
            lastBig = t
            bigText.alpha = 0f
            bigText.scaleX = 0.94f
            bigText.scaleY = 0.94f
            bigText.translationY = dp(12).toFloat()
            bigText.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
        }
        bigText.text = t
        bigText.setTextColor(color)
    }

    private fun render() {
        if (!runShowing) return
        val ph = VoiceTrain.phase
        val testMode = ph == VoiceTrain.TEST || ph == VoiceTrain.TEST_YES || ph == VoiceTrain.TEST_NO
        if (!testMode && ph != VoiceTrain.ERROR && dotsFor != VoiceTrain.total) buildDots(VoiceTrain.total)

        dots.visibility = if (testMode || ph == VoiceTrain.ERROR || ph == VoiceTrain.WAIT && dotsFor < 0) View.GONE else View.VISIBLE
        meterBox.visibility = if (ph == VoiceTrain.TEST_YES || ph == VoiceTrain.TEST_NO || ph == VoiceTrain.DONE) View.VISIBLE else View.GONE
        scoreText.visibility = meterBox.visibility
        heardText.text = if (VoiceTrain.heard.isNotBlank() && (testMode || ph == VoiceTrain.RETRY)) "\u201C" + VoiceTrain.heard + "\u201D" else ""
        actions.removeAllViews()
        topBtn.text = if (ph == VoiceTrain.DONE || ph == VoiceTrain.ERROR) "Done" else "Cancel"
        stepBadge.visibility = if (!testMode && ph != VoiceTrain.ERROR && ph != VoiceTrain.DONE && ph != VoiceTrain.WAIT) View.VISIBLE else View.GONE
        stepBadge.text = "STAR " + (VoiceTrain.step + 1) + " / " + VoiceTrain.total

        when (ph) {
            VoiceTrain.WAIT -> {
                setBig("Aligning Cosmos\u2026", Color.WHITE)
                subText.text = "Initializing far-field microphone array"
                wave.mode = "thinking"
            }
            VoiceTrain.LISTEN -> {
                setBig("\u201C" + VoiceTrain.prompt + "\u201D", Color.WHITE)
                subText.text = "Speak naturally  \u00B7  " + (if (VoiceTrain.tip.isNotBlank()) VoiceTrain.tip else "150 cm ready")
                subText.setTextColor(Color.parseColor("#CBD5E1"))
                paintDots(VoiceTrain.step, true, false)
                wave.mode = "listening"
            }
            VoiceTrain.GOOD -> {
                subText.text = "\u2728 Captured"
                subText.setTextColor(green)
                paintDots(VoiceTrain.step, false, false)
                pulseDot(VoiceTrain.step - 1)
                wave.mode = "speaking"
                root.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP)
            }
            VoiceTrain.RETRY -> {
                subText.text = VoiceTrain.message
                subText.setTextColor(orange)
                wave.mode = "idle"
                root.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.KEYBOARD_TAP)
            }
            VoiceTrain.DONE -> {
                setBig("Voice Constellation Ready", green)
                subText.text = VoiceTrain.message
                subText.setTextColor(grey)
                paintDots(VoiceTrain.total, false, true)
                val qc = if (VoiceTrain.score >= 60) green else orange
                setMeter(VoiceTrain.score, qc)
                scoreText.text = "Signature Clarity " + VoiceTrain.score + "%"
                scoreText.setTextColor(qc)
                wave.mode = "speaking"
                actions.addView(button("Test Live Radar", true) { begin("test") })
                actions.addView(button("Done", false) { endRun() })
            }
            VoiceTrain.TEST -> {
                setBig("Say anything", Color.WHITE)
                subText.text = VoiceTrain.message
                subText.setTextColor(grey)
                wave.mode = "listening"
            }
            VoiceTrain.TEST_YES -> {
                setBig("\u2713 Verified: You", green)
                subText.text = VoiceTrain.message + " Try speaking from 150 cm away."
                subText.setTextColor(grey)
                setMeter(VoiceTrain.score, green)
                scoreText.text = VoiceTrain.score.toString() + "% Match"
                scoreText.setTextColor(green)
                wave.mode = "speaking"
            }
            VoiceTrain.TEST_NO -> {
                setBig("\u2715 Voice Mismatch", red)
                subText.text = VoiceTrain.message
                subText.setTextColor(grey)
                setMeter(VoiceTrain.score, red)
                scoreText.text = VoiceTrain.score.toString() + "% Match"
                scoreText.setTextColor(red)
                wave.mode = "thinking"
            }
            VoiceTrain.ERROR -> {
                setBig("Couldn\u2019t continue", red)
                subText.text = VoiceTrain.message
                subText.setTextColor(grey)
                wave.mode = "idle"
                actions.addView(button("Close", false) { endRun() })
            }
        }
    }

    // ---------------------------------------------------------------- lifecycle
    override fun onResume() {
        super.onResume()
        Themes.load(this); if (themeAtCreate != Themes.current.id) { recreate(); return }
        VoiceTrain.listener = { runOnUiThread { render() } }
        refreshHome()
    }

    override fun onPause() {
        VoiceTrain.listener = null
        super.onPause()
    }

    override fun onStop() {
        if (runShowing) endRun()
        super.onStop()
    }

    override fun onDestroy() {
        orbitAnim?.cancel()
        VoiceTrain.uiOpen = false
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (runShowing) endRun() else super.onBackPressed()
    }
}
