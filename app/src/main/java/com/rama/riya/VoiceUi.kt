package com.rama.riya

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.sin

/**
 * Galaxy Plasma Wave: four luminous ribbons (Starlight Cyan, Cosmic Violet, Nova Magenta, Stardust Gold)
 * blended with SCREEN so intersections glow with white-violet starlight.
 */
class SiriWaveView(ctx: Context) : View(ctx) {
    @Volatile var mode = "idle"

    private val base = intArrayOf(0xFF60A5FA.toInt(), 0xFF38BDF8.toInt(), 0xFFFDE68A.toInt(), 0xFFF4A261.toInt())
    private val paints = Array(4) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
        }
    }
    private val path = Path()
    private val phase = floatArrayOf(0f, 1.3f, 2.6f, 3.9f)
    private val freq = floatArrayOf(1.35f, 1.85f, 2.35f, 1.05f)
    private val speed = floatArrayOf(1.25f, -1.55f, 1.95f, -0.95f)
    private val weight = floatArrayOf(1.00f, 0.88f, 0.75f, 0.90f)

    private var t = 0f
    private var lvl = 0f
    private var amp = 0.08f
    private var last = 0L
    private var running = false

    init { setLayerType(LAYER_TYPE_SOFTWARE, null) }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            t += dt
            val raw = RiyaService.level
            lvl += (raw - lvl) * minOf(1f, dt * 16f)
            RiyaService.level = raw * 0.82f
            val target = when (mode) {
                "listening" -> 0.12f + 0.90f * lvl
                "speaking" -> 0.36f + 0.24f * (0.5f + 0.5f * sin(t * 3.2f))
                "thinking" -> 0.18f + 0.08f * sin(t * 4.5f)
                else -> 0.08f + 0.025f * sin(t * 1.8f)
            }
            amp += (target - amp) * minOf(1f, dt * 10f)
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun start() { if (running) return; running = true; last = 0L; postOnAnimation(frame) }
    private fun stop() { running = false; removeCallbacks(frame) }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (windowVisibility == VISIBLE) start() }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) start() else stop()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (w <= 0 || h <= 0) return
        for (i in 0..3) {
            val c = base[i] and 0x00FFFFFF
            paints[i].shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(c or (0x00 shl 24), c or (0xE6 shl 24), c or (0x00 shl 24)),
                floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
            )
        }
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cy = h / 2f
        val maxA = h * 0.46f
        val steps = 72
        val dx = w / steps
        for (i in 0..3) {
            path.reset()
            for (s in 0..steps) {
                val x = s * dx
                val u = x / w
                val sn = sin(PI.toFloat() * u)
                val env = 0.06f + 0.94f * sn * sn
                val a = amp * weight[i] * maxA * env * (0.55f + 0.45f * sin(freq[i] * 2f * PI.toFloat() * u + phase[i] + t * speed[i]))
                val y = cy - a - 0.6f
                if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            for (s in steps downTo 0) {
                val x = s * dx
                val u = x / w
                val sn = sin(PI.toFloat() * u)
                val env = 0.06f + 0.94f * sn * sn
                val a = amp * weight[i] * maxA * env * (0.55f + 0.45f * sin(freq[i] * 2f * PI.toFloat() * u + phase[i] + t * speed[i]))
                path.lineTo(x, cy + a + 0.6f)
            }
            path.close()
            canvas.drawPath(path, paints[i])
        }
    }
}

/** Notices when nothing has happened for a while, so the voice panel can close itself. */
class IdleTracker {
    private var key = ""
    private var at = System.currentTimeMillis()

    fun touch() { at = System.currentTimeMillis() }

    fun idle(ms: Long): Boolean {
        val k = RiyaService.state + "|" + RiyaService.lastHeard + "|" + RiyaService.lastReply + "|" + (RiyaService.level > 0.3f)
        val now = System.currentTimeMillis()
        if (k != key || RiyaService.state == "thinking" || RiyaService.state == "speaking") { key = k; at = now }
        return now - at > ms
    }
}

/**
 * Cosmic Galaxy Voice Panel: translucent deep-space glass bottom sheet with violet-cyan border glow,
 * and floating cosmic capsule pill at the top while dictating.
 */
class VoicePanel(ctx: Context, private val pill: Boolean, private val onClose: () -> Unit) : LinearLayout(ctx) {
    private val density = ctx.resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val bars = SiriWaveView(ctx)
    private val status = TextView(ctx)
    private val heard = TextView(ctx)
    private val reply = TextView(ctx)
    private val hint = TextView(ctx)

    init {
        if (pill) buildPill() else buildSheet()
    }

    private fun buildSheet() {
        orientation = VERTICAL
        val r = dp(32).toFloat()
        background = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xF2122342.toInt(), 0xF525345C.toInt())
        ).apply {
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setStroke(maxOf(1, (1.2f * density).toInt()), 0x66E2E8F0)
        }
        setPadding(dp(24), dp(10), dp(24), dp(28))

        val handle = View(context).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF38BDF8.toInt(), 0xFFA855F7.toInt(), 0xFFF43F8E.toInt())
            ).apply { cornerRadius = dp(3).toFloat() }
        }
        addView(handle, LinearLayout.LayoutParams(dp(44), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL })

        val head = LinearLayout(context).apply { orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        status.apply { textSize = 13f; setTextColor(0xFF7DD3FC.toInt()); typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
        head.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val close = TextView(context).apply {
            text = "\u2715"; textSize = 13f; setTextColor(0xFFE2E8F0.toInt()); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x33A78BFA); setStroke(1, 0x55A78BFA) }
            setOnClickListener { onClose() }
        }
        head.addView(close, LinearLayout.LayoutParams(dp(30), dp(30)))
        addView(head, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        heard.apply {
            textSize = 24f; setTextColor(Color.WHITE)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 4; ellipsize = TextUtils.TruncateAt.END
        }
        addView(heard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        reply.apply {
            textSize = 17f; setTextColor(0xFFF1F5F9.toInt())
            maxLines = 6; ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.18f)
        }
        addView(reply, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })

        hint.apply { textSize = 13f; setTextColor(0xFFFDE68A.toInt()) }
        addView(hint, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        addView(bars, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(82)).apply { topMargin = dp(14) })
    }

    private fun buildPill() {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(0xF2080618.toInt(), 0xF2160C32.toInt())
        ).apply {
            cornerRadius = dp(30).toFloat()
            setStroke(maxOf(1, (1.3f * density).toInt()), 0x8838BDF8.toInt())
        }
        setPadding(dp(16), dp(10), dp(22), dp(10))
        addView(bars, LinearLayout.LayoutParams(dp(60), dp(30)))
        val col = LinearLayout(context).apply { orientation = VERTICAL }
        status.apply { textSize = 12f; setTextColor(0xFF7DD3FC.toInt()) }
        heard.apply {
            textSize = 15f; setTextColor(Color.WHITE); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(240)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        col.addView(status)
        col.addView(heard)
        addView(col, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12) })
        setOnClickListener { onClose() }
    }

    private var lastStatus = ""
    private var lastHeard = ""
    private var lastReply = ""
    private var lastHint = ""

    private fun put(tv: TextView, old: String, new: String): String {
        if (old != new) tv.text = new
        return new
    }

    fun refresh() {
        val st = RiyaService.state
        val typing = RiyaService.typing
        bars.mode = when {
            typing -> "listening"
            st == "listening" -> "listening"
            st == "thinking" -> "thinking"
            st == "speaking" -> "speaking"
            else -> "idle"
        }
        lastStatus = put(status, lastStatus, when {
            typing -> "Typing \u2022 say \u201cstop typing\u201d to finish"
            st == "listening" -> "Listening\u2026"
            st == "thinking" -> "Thinking\u2026"
            st == "speaking" -> "Speaking\u2026"
            else -> ""
        })
        val h = RiyaService.lastHeard
        lastHeard = put(heard, lastHeard, if (h.isEmpty()) (if (pill) "" else "Say something\u2026") else h)
        if (!pill) {
            val rp = RiyaService.lastReply
            lastReply = put(reply, lastReply, rp)
            reply.visibility = if (rp.isEmpty()) View.GONE else View.VISIBLE
            val hn = RiyaService.lastHint
            lastHint = put(hint, lastHint, hn)
            hint.visibility = if (hn.isEmpty()) View.GONE else View.VISIBLE
        }
    }
}

/** Shows [VoicePanel] over any app (unlocked phone). Never takes focus, so typing and other apps are not disturbed. */
class VoiceOverlay(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var view: VoicePanel? = null
    private var pillMode = false
    private val tracker = IdleTracker()
    private val density = ctx.resources.displayMetrics.density

    private val ticker = object : Runnable {
        override fun run() {
            val v = view ?: return
            v.refresh()
            if (!RiyaService.typing && tracker.idle(5500L)) { hideNow(); return }
            main.postDelayed(this, 120)
        }
    }

    fun show(pill: Boolean) { main.post { showNow(pill) } }

    fun hide() { main.post { hideNow() } }

    fun destroy() { main.post { removeNow() } }

    private fun showNow(pill: Boolean) {
        if (!Settings.canDrawOverlays(ctx)) return
        if (view != null && pillMode == pill) { tracker.touch(); return }
        removeNow()
        try {
            val wm = ctx.getSystemService(WindowManager::class.java)
            val p = VoicePanel(ctx, pill) { hideNow() }
            val lp = WindowManager.LayoutParams(
                if (pill) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = if (pill) (Gravity.TOP or Gravity.CENTER_HORIZONTAL) else Gravity.BOTTOM
                if (pill) y = (48 * density).toInt()
            }
            p.alpha = 0f
            p.translationY = (if (pill) -40 else 120) * density
            wm.addView(p, lp)
            p.animate().alpha(1f).translationY(0f).setDuration(300).setInterpolator(DecelerateInterpolator(2.2f)).start()
            view = p
            pillMode = pill
            tracker.touch()
            p.refresh()
            main.removeCallbacks(ticker)
            main.postDelayed(ticker, 120)
        } catch (e: Exception) { view = null }
    }

    private fun hideNow() {
        val v = view ?: return
        main.removeCallbacks(ticker)
        view = null
        v.animate().alpha(0f).translationY((if (pillMode) -40 else 120) * density).setDuration(220).setInterpolator(AccelerateInterpolator(1.4f)).withEndAction {
            try { ctx.getSystemService(WindowManager::class.java).removeView(v) } catch (e: Exception) { }
        }.start()
    }

    private fun removeNow() {
        val v = view ?: return
        main.removeCallbacks(ticker)
        view = null
        try { ctx.getSystemService(WindowManager::class.java).removeView(v) } catch (e: Exception) { }
    }
}

/** The same panel on the lock screen: wakes the screen and shows over the keyguard without unlocking. */
class LockVoiceActivity : Activity() {
    companion object {
        @Volatile var alive = false
        @Volatile var instance: LockVoiceActivity? = null
        fun dismiss() { try { instance?.finish() } catch (e: Exception) { } }
    }

    private val h = Handler(Looper.getMainLooper())
    private val tracker = IdleTracker()
    private var panel: VoicePanel? = null

    private val tick = object : Runnable {
        override fun run() {
            panel?.refresh()
            val kg = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (RiyaService.state == "stopped" || !kg.isKeyguardLocked || (!RiyaService.typing && tracker.idle(6500L))) {
                finish()
                return
            }
            h.postDelayed(this, 120)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        alive = true
        instance = this
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setBackgroundDrawable(ColorDrawable(0xB8040210.toInt()))

        val root = FrameLayout(this)
        root.setOnClickListener { finish() }
        val p = VoicePanel(this, false) { finish() }
        p.isClickable = true
        root.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
        setContentView(root)
        panel = p
        tracker.touch()
        p.refresh()
        h.postDelayed(tick, 120)
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        tracker.touch()
    }

    override fun onDestroy() {
        alive = false
        if (instance === this) instance = null
        h.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
