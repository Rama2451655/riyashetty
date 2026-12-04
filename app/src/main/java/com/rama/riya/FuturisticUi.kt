package com.rama.riya

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

class AppTheme(
    val id: String, val label: String,
    val base: IntArray,
    val glow: Array<IntArray>,
    val wave: Array<IntArray>,
    val particle: IntArray,
    val edge: IntArray,
    val accent: IntArray,
    val swatch: IntArray
) {
    val tint: Int get() = when (id) {
        "twilight" -> Color.rgb(56, 189, 248)
        "aurora" -> Color.rgb(45, 212, 191)
        "velvet" -> Color.rgb(192, 132, 252)
        "solstice" -> Color.rgb(251, 146, 60)
        "emerald" -> Color.rgb(52, 211, 153)
        "obsidian" -> Color.rgb(148, 163, 184)
        else -> Color.rgb(56, 189, 248)
    }
    val hi: Int get() = when (id) {
        "twilight" -> Color.rgb(244, 114, 182)
        "aurora" -> Color.rgb(129, 140, 248)
        "velvet" -> Color.rgb(244, 114, 182)
        "solstice" -> Color.rgb(253, 224, 71)
        "emerald" -> Color.rgb(125, 211, 252)
        "obsidian" -> Color.rgb(226, 232, 240)
        else -> Color.rgb(244, 114, 182)
    }
}

object Motion {
    fun apply(ctx: android.content.Context) {
        val p = ctx.applicationContext.getSharedPreferences("riya", android.content.Context.MODE_PRIVATE)
        val saver = try { ctx.getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode ?: false } catch (e: Exception) { false }
        var low = false
        if (p.getBoolean("low_batt_still", true)) {
            try {
                val i = ctx.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED))
                if (i != null) {
                    val lv = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    val sc = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
                    val st = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
                    val charging = st == android.os.BatteryManager.BATTERY_STATUS_CHARGING || st == android.os.BatteryManager.BATTERY_STATUS_FULL
                    low = lv >= 0 && sc > 0 && lv * 100 / sc <= 15 && !charging
                }
            } catch (e: Exception) { }
        }
        AuroraDrawable.animate = p.getBoolean("bg_anim", true) && !saver && !low
    }
}

object Themes {
    val all = listOf(
        AppTheme("twilight", "Twilight Glass",
            intArrayOf(Color.rgb(8, 15, 34), Color.rgb(24, 38, 82), Color.rgb(88, 48, 86)),
            arrayOf(intArrayOf(56, 189, 248), intArrayOf(244, 114, 182), intArrayOf(129, 140, 248), intArrayOf(253, 224, 130)),
            arrayOf(intArrayOf(56, 189, 248), intArrayOf(168, 85, 247), intArrayOf(244, 114, 182)),
            intArrayOf(255, 248, 231), intArrayOf(226, 232, 240),
            intArrayOf(Color.rgb(14, 165, 233), Color.rgb(99, 102, 241), Color.rgb(236, 72, 153)),
            intArrayOf(Color.rgb(15, 29, 58), Color.rgb(88, 48, 86), Color.rgb(244, 114, 182))),
        AppTheme("aurora", "Polar Aurora",
            intArrayOf(Color.rgb(6, 20, 36), Color.rgb(14, 52, 76), Color.rgb(24, 86, 102)),
            arrayOf(intArrayOf(45, 212, 191), intArrayOf(56, 189, 248), intArrayOf(129, 140, 248), intArrayOf(167, 243, 208)),
            arrayOf(intArrayOf(45, 212, 191), intArrayOf(56, 189, 248), intArrayOf(129, 140, 248)),
            intArrayOf(204, 251, 241), intArrayOf(165, 243, 252),
            intArrayOf(Color.rgb(20, 184, 166), Color.rgb(14, 165, 233), Color.rgb(99, 102, 241)),
            intArrayOf(Color.rgb(6, 20, 36), Color.rgb(24, 86, 102), Color.rgb(45, 212, 191))),
        AppTheme("velvet", "Velvet Nebula",
            intArrayOf(Color.rgb(15, 9, 34), Color.rgb(46, 20, 76), Color.rgb(98, 36, 94)),
            arrayOf(intArrayOf(192, 132, 252), intArrayOf(244, 114, 182), intArrayOf(99, 102, 241), intArrayOf(253, 224, 170)),
            arrayOf(intArrayOf(192, 132, 252), intArrayOf(244, 114, 182), intArrayOf(99, 102, 241)),
            intArrayOf(250, 232, 255), intArrayOf(233, 213, 255),
            intArrayOf(Color.rgb(168, 85, 247), Color.rgb(236, 72, 153), Color.rgb(99, 102, 241)),
            intArrayOf(Color.rgb(15, 9, 34), Color.rgb(98, 36, 94), Color.rgb(244, 114, 182))),
        AppTheme("solstice", "Amber Solstice",
            intArrayOf(Color.rgb(26, 14, 22), Color.rgb(78, 34, 34), Color.rgb(148, 76, 44)),
            arrayOf(intArrayOf(251, 146, 60), intArrayOf(244, 63, 94), intArrayOf(250, 204, 21), intArrayOf(254, 243, 199)),
            arrayOf(intArrayOf(251, 146, 60), intArrayOf(244, 63, 94), intArrayOf(250, 204, 21)),
            intArrayOf(254, 249, 195), intArrayOf(254, 215, 170),
            intArrayOf(Color.rgb(249, 115, 22), Color.rgb(236, 72, 153), Color.rgb(234, 179, 8)),
            intArrayOf(Color.rgb(26, 14, 22), Color.rgb(148, 76, 44), Color.rgb(251, 191, 36))),
        AppTheme("emerald", "Emerald Horizon",
            intArrayOf(Color.rgb(7, 22, 20), Color.rgb(15, 52, 46), Color.rgb(28, 82, 64)),
            arrayOf(intArrayOf(52, 211, 153), intArrayOf(45, 212, 191), intArrayOf(125, 211, 252), intArrayOf(209, 250, 229)),
            arrayOf(intArrayOf(52, 211, 153), intArrayOf(45, 212, 191), intArrayOf(125, 211, 252)),
            intArrayOf(209, 250, 229), intArrayOf(167, 243, 208),
            intArrayOf(Color.rgb(16, 185, 129), Color.rgb(20, 184, 166), Color.rgb(14, 165, 233)),
            intArrayOf(Color.rgb(7, 22, 20), Color.rgb(28, 82, 64), Color.rgb(52, 211, 153))),
        AppTheme("obsidian", "Obsidian Pro",
            intArrayOf(Color.rgb(7, 10, 18), Color.rgb(16, 22, 36), Color.rgb(28, 36, 54)),
            arrayOf(intArrayOf(125, 211, 252), intArrayOf(168, 85, 247), intArrayOf(148, 163, 184), intArrayOf(226, 232, 240)),
            arrayOf(intArrayOf(125, 211, 252), intArrayOf(168, 85, 247), intArrayOf(148, 163, 184)),
            intArrayOf(226, 232, 240), intArrayOf(148, 163, 184),
            intArrayOf(Color.rgb(56, 189, 248), Color.rgb(139, 92, 246), Color.rgb(71, 85, 105)),
            intArrayOf(Color.rgb(7, 10, 18), Color.rgb(28, 36, 54), Color.rgb(148, 163, 184)))
    )

    @Volatile var index = 0
    fun glow(alpha: Int): Int = Color.argb(alpha, current.edge[0], current.edge[1], current.edge[2])
    val current: AppTheme get() = all[index.coerceIn(0, all.size - 1)]

    fun load(ctx: android.content.Context) {
        val sp = ctx.applicationContext.getSharedPreferences("riya", android.content.Context.MODE_PRIVATE)
        if (!sp.contains("realistic_theme_v2")) {
            sp.edit().putString("theme", "twilight").putBoolean("realistic_theme_v2", true).apply()
        }
        val id = sp.getString("theme", "twilight")
        index = all.indexOfFirst { it.id == id }.let { if (it < 0) 0 else it }
    }

    fun save(ctx: android.content.Context, i: Int) {
        index = i
        ctx.applicationContext.getSharedPreferences("riya", android.content.Context.MODE_PRIVATE).edit().putString("theme", all[i].id).apply()
    }
}

class AuroraDrawable(private val density: Float) : Drawable() {
    private val th = Themes.current
    companion object { @Volatile var animate = true }

    private class Glow(val shader: RadialGradient, val fx: Float, val fy: Float, val r: Float,
                       val ax: Float, val ay: Float, val sp: Float, val ph: Float, val alpha: Int)

    private var w = 0f
    private var h = 0f
    private var t = 5f
    private var t0 = 0L
    private var lastInv = 0L
    private var anim: android.animation.ValueAnimator? = null
    private var baseShader: LinearGradient? = null
    private var horizonGlow: RadialGradient? = null
    private var vignette: RadialGradient? = null
    private val waveShader = arrayOfNulls<LinearGradient>(3)

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val screen = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    private val path = Path()

    private fun unit(r: Int, g: Int, b: Int) = RadialGradient(0f, 0f, 1f,
        intArrayOf(Color.argb(225, r, g, b), Color.argb(95, r, g, b), Color.argb(0, r, g, b)),
        floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP)

    private val glows = listOf(
        Glow(unit(th.glow[0][0], th.glow[0][1], th.glow[0][2]), 0.18f, 0.14f, 0.94f, 0.08f, 0.04f, 0.15f, 0.0f, 120),
        Glow(unit(th.glow[1][0], th.glow[1][1], th.glow[1][2]), 0.85f, 0.44f, 0.88f, 0.07f, 0.05f, 0.13f, 2.1f, 100),
        Glow(unit(th.glow[2][0], th.glow[2][1], th.glow[2][2]), 0.34f, 0.76f, 0.92f, 0.08f, 0.04f, 0.16f, 4.0f, 95),
        Glow(unit(th.glow[3][0], th.glow[3][1], th.glow[3][2]), 0.72f, 0.22f, 0.44f, 0.10f, 0.05f, 0.20f, 1.2f, 75)
    )

    private val starRnd = java.util.Random(24L)
    private val starN = 48
    private val sx = FloatArray(starN) { starRnd.nextFloat() }
    private val sy = FloatArray(starN) { starRnd.nextFloat() * 0.58f }
    private val sr = FloatArray(starN) { (0.65f + starRnd.nextFloat() * 1.3f) * density }
    private val sph = FloatArray(starN) { starRnd.nextFloat() * 6.28f }
    private val ssp = FloatArray(starN) { 1.15f + starRnd.nextFloat() * 1.85f }

    private val rnd = java.util.Random(5L)
    private val partN = 32
    private val px = FloatArray(partN) { rnd.nextFloat() }
    private val pph = FloatArray(partN) { rnd.nextFloat() }
    private val psp = FloatArray(partN) { 0.011f + rnd.nextFloat() * 0.022f }
    private val pr = FloatArray(partN) { 0.85f + rnd.nextFloat() * 1.8f }
    private val psw = FloatArray(partN) { 5f + rnd.nextFloat() * 12f }

    override fun onBoundsChange(b: Rect) {
        w = b.width().toFloat()
        h = b.height().toFloat()
        if (w <= 0f || h <= 0f) { baseShader = null; horizonGlow = null; vignette = null; return }
        baseShader = LinearGradient(0f, 0f, 0f, h,
            th.base, floatArrayOf(0f, 0.54f, 1f), Shader.TileMode.CLAMP)
        horizonGlow = RadialGradient(w * 0.55f, h * 0.86f, max(w, h) * 0.70f,
            intArrayOf(Color.argb(115, th.glow[1][0], th.glow[1][1], th.glow[1][2]), Color.argb(0, th.glow[1][0], th.glow[1][1], th.glow[1][2])),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP)
        vignette = RadialGradient(w * 0.5f, h * 0.45f, hypot(w.toDouble(), h.toDouble()).toFloat() * 0.72f,
            intArrayOf(Color.argb(0, 0, 0, 0), Color.argb(0, 0, 0, 0), Color.argb(105, 6, 10, 18)),
            floatArrayOf(0f, 0.58f, 1f), Shader.TileMode.CLAMP)
        val top = h * 0.58f
        val cols = th.wave
        for (i in 0..2) {
            val c = cols[i]
            waveShader[i] = LinearGradient(0f, top, 0f, h,
                intArrayOf(Color.argb(82 - i * 14, c[0], c[1], c[2]), Color.argb(12, c[0], c[1], c[2])),
                null, Shader.TileMode.CLAMP)
        }
    }

    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (visible) startAnim() else stopAnim()
        return changed
    }

    private fun startAnim() {
        if (!animate || anim != null) return
        val a = android.animation.ValueAnimator.ofFloat(0f, 1f)
        a.duration = 1000L
        a.repeatCount = android.animation.ValueAnimator.INFINITE
        a.interpolator = android.view.animation.LinearInterpolator()
        t0 = android.os.SystemClock.uptimeMillis() - (t * 1000f).toLong()
        a.addUpdateListener {
            if (!animate) { stopAnim(); invalidateSelf() }
            else {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastInv >= 32L) { lastInv = now; t = (now - t0) / 1000f; invalidateSelf() }
            }
        }
        anim = a
        a.start()
    }

    private fun stopAnim() { anim?.cancel(); anim = null }

    override fun draw(canvas: Canvas) {
        if (w <= 0f || h <= 0f) return
        val tt = t
        paint.xfermode = null
        paint.shader = baseShader
        paint.alpha = 255
        canvas.drawRect(0f, 0f, w, h, paint)

        starPaint.shader = null
        starPaint.color = Color.rgb(th.particle[0], th.particle[1], th.particle[2])
        for (i in 0 until starN) {
            val tw = 0.5f + 0.5f * sin((tt * ssp[i] + sph[i]).toDouble()).toFloat()
            val alpha = (45 + 130 * tw).toInt().coerceIn(0, 255)
            starPaint.alpha = alpha
            canvas.drawCircle(sx[i] * w, sy[i] * h, sr[i], starPaint)
        }

        paint.xfermode = screen
        val big = max(w, h)
        for (g in glows) {
            val cx = w * (g.fx + g.ax * sin((tt * g.sp + g.ph).toDouble()).toFloat())
            val cy = h * (g.fy + g.ay * cos((tt * g.sp * 0.9f + g.ph).toDouble()).toFloat())
            val r = g.r * big
            canvas.save()
            canvas.translate(cx, cy)
            canvas.scale(r, r)
            paint.shader = g.shader
            paint.alpha = g.alpha
            canvas.drawCircle(0f, 0f, 1f, paint)
            canvas.restore()
        }
        if (horizonGlow != null) {
            paint.shader = horizonGlow
            paint.alpha = 190
            canvas.drawRect(0f, h * 0.42f, w, h, paint)
        }

        for (i in 0..2) {
            val baseY = h * (0.71f + 0.065f * i)
            val amp = h * (0.022f + 0.008f * i)
            val k = (2.0 * PI / (w * (0.96f - 0.16f * i))).toFloat()
            val sp = 0.46f + 0.18f * i
            val ph = i * 1.7f
            path.reset()
            path.moveTo(0f, h)
            var x = 0f
            val step = max(10f, w / 34f)
            while (x <= w + step) {
                val y = baseY + amp * sin((k * x + tt * sp + ph).toDouble()).toFloat() +
                    amp * 0.45f * sin((k * 1.8f * x - tt * sp * 0.65f).toDouble()).toFloat()
                path.lineTo(x, y)
                x += step
            }
            path.lineTo(w + step, h)
            path.close()
            paint.shader = waveShader[i]
            paint.alpha = 255
            canvas.drawPath(path, paint)
        }

        paint.shader = null
        for (i in 0 until partN) {
            val f = (tt * psp[i] + pph[i]) % 1f
            val y = h * (1.04f - 1.08f * f)
            val x = px[i] * w + sin((tt * 0.5f + pph[i] * 6.28f).toDouble()).toFloat() * psw[i] * density
            val fade = sin((f * PI)).toFloat()
            paint.color = Color.argb((130 * fade).toInt().coerceIn(0, 255), th.particle[0], th.particle[1], th.particle[2])
            canvas.drawCircle(x, y, pr[i] * density, paint)
        }

        paint.xfermode = null
        paint.shader = vignette
        paint.alpha = 255
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}

object Fx {
    val cyan: Int get() = Color.rgb(125, 211, 252)

    fun glass(radius: Float, density: Float): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.argb(106, 255, 255, 255), Color.argb(42, 226, 232, 240))
        ).apply {
            cornerRadius = radius
            setStroke(maxOf(1, (density * 1.4f).toInt()), Color.argb(145, Themes.current.edge[0], Themes.current.edge[1], Themes.current.edge[2]))
        }

    fun inset(radius: Float): GradientDrawable = GradientDrawable().apply {
        setColor(Color.argb(74, 255, 255, 255))
        cornerRadius = radius
        setStroke(1, Color.argb(95, 255, 255, 255))
    }

    fun accent(radius: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            Themes.current.accent).apply {
            cornerRadius = radius
            setStroke(1, Color.argb(155, 255, 255, 255))
        }
}

object Boot { @Volatile var shown = false }

class NeonMicView(ctx: android.content.Context) : android.view.View(ctx) {
    @Volatile var mode = "stopped"
        set(v) { if (field != v) { field = v; if (v == "stopped") stopLoop() else startLoop(); invalidate() } }

    private val d = resources.displayMetrics.density
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3.2f * d }
    private val disk = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.8f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val wavePath = Path()
    private var diskGrad: RadialGradient? = null
    private var sweep: SweepGradient? = null
    private var haze: RadialGradient? = null
    private var angle = 0f
    private var pulseT = 0f
    private var last = 0L
    private var looping = false
    private val frame = object : Runnable {
        override fun run() {
            if (!looping) return
            val now = System.nanoTime()
            if (last != 0L) {
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
                val spd = when (mode) { "listening" -> 145f; "thinking" -> 105f; "speaking" -> 85f; else -> 32f }
                angle = (angle + dt * spd) % 360f
                pulseT += dt * (if (mode == "listening") 4.2f else 2.1f)
            }
            last = now
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun startLoop() { if (looping || windowVisibility != VISIBLE || !isAttachedToWindow) return; looping = true; last = 0L; postOnAnimation(frame) }
    private fun stopLoop() { looping = false; removeCallbacks(frame) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); if (mode != "stopped") startLoop() }
    override fun onDetachedFromWindow() { stopLoop(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) { if (mode != "stopped") startLoop() } else stopLoop()
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f; val cy = h / 2f; val rad = minOf(w, h) / 2f
        val acc = Themes.current.accent
        sweep = SweepGradient(cx, cy, intArrayOf(acc[0], acc[1], acc[2], Color.rgb(253, 230, 138), acc[0]), null)
        haze = RadialGradient(cx, cy, rad,
            intArrayOf(Color.argb(150, 96, 165, 250), Color.argb(0, 96, 165, 250)), null, Shader.TileMode.CLAMP)
        diskGrad = RadialGradient(cx, cy - rad * 0.25f, rad * 0.95f,
            intArrayOf(Color.rgb(125, 211, 252), Color.rgb(37, 99, 235), Color.rgb(30, 27, 75)),
            floatArrayOf(0f, 0.60f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val cx = w / 2f; val cy = h / 2f
        val pulse = if (mode == "stopped") 0f else (sin(pulseT.toDouble()).toFloat() * 2.2f * d)
        val r = minOf(w, h) / 2f - 8f * d + pulse * 0.35f
        val on = mode != "stopped"
        if (on) { glow.shader = haze; canvas.drawCircle(cx, cy, minOf(w, h) / 2f, glow) }
        disk.shader = if (on) diskGrad else null
        if (!on) disk.color = Color.argb(190, 22, 33, 54)
        canvas.drawCircle(cx, cy, r, disk)

        if (on) {
            ring.shader = sweep
            canvas.save(); canvas.rotate(angle, cx, cy); canvas.drawCircle(cx, cy, r, ring); canvas.restore()
        } else {
            ring.shader = null; ring.color = Color.argb(135, 148, 163, 184)
            canvas.drawCircle(cx, cy, r, ring)
        }

        icon.color = if (on) Color.WHITE else Color.rgb(148, 163, 184)
        val u = r / 10f
        wavePath.reset()
        val amp = if (mode == "listening") (2.6f + 2.5f * sin(pulseT.toDouble()).toFloat()) * u else 2.2f * u
        wavePath.moveTo(cx - 5.2f * u, cy)
        wavePath.cubicTo(cx - 3.2f * u, cy - amp, cx - 1.5f * u, cy + amp, cx, cy)
        wavePath.cubicTo(cx + 1.5f * u, cy - amp, cx + 3.2f * u, cy + amp, cx + 5.2f * u, cy)
        canvas.drawPath(wavePath, icon)
    }
}

class CrystalOrbView(ctx: android.content.Context) : android.view.View(ctx) {
    @Volatile var mode = "idle"
        set(v) { if (field != v) { field = v; invalidate() } }

    private val d = resources.displayMetrics.density
    private val spherePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.0f * d }
    private val facetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val goldWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 6.8f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        color = Color.rgb(253, 230, 138)
    }
    private val blueWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 4.0f * d; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val facetPath = Path()
    private val wavePath = Path()
    private var sphereGrad: RadialGradient? = null
    private var rimGrad: LinearGradient? = null
    private var waveGrad: LinearGradient? = null
    private var hazeGrad: RadialGradient? = null
    private var t = 0f
    private var lvl = 0f
    private var last = 0L
    private var running = false

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            val now = System.nanoTime()
            val dt = if (last == 0L) 0.016f else ((now - last) / 1_000_000_000f).coerceIn(0f, 0.05f)
            last = now
            t += dt
            val raw = RiyaService.level
            lvl += (raw - lvl) * minOf(1f, dt * 18f)
            invalidate()
            postOnAnimation(this)
        }
    }

    private fun start() { if (running || windowVisibility != VISIBLE || !isAttachedToWindow) return; running = true; last = 0L; postOnAnimation(frame) }
    private fun stop() { running = false; removeCallbacks(frame) }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); start() }
    override fun onDetachedFromWindow() { stop(); super.onDetachedFromWindow() }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); if (visibility == VISIBLE) start() else stop() }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        val cx = w / 2f; val cy = h / 2f; val r = minOf(w, h) * 0.40f
        hazeGrad = RadialGradient(cx, cy, minOf(w, h) * 0.50f,
            intArrayOf(Color.argb(155, 224, 242, 254), Color.argb(72, 147, 197, 253), Color.argb(0, 147, 197, 253)),
            floatArrayOf(0.45f, 0.78f, 1f), Shader.TileMode.CLAMP)
        sphereGrad = RadialGradient(cx - r * 0.25f, cy - r * 0.28f, r * 1.25f,
            intArrayOf(Color.argb(250, 248, 250, 252), Color.argb(226, 203, 213, 225), Color.argb(202, 148, 163, 184), Color.argb(228, 71, 85, 105)),
            floatArrayOf(0f, 0.48f, 0.82f, 1f), Shader.TileMode.CLAMP)
        rimGrad = LinearGradient(cx - r, cy - r, cx + r, cy + r,
            intArrayOf(Color.WHITE, Color.argb(195, 186, 230, 253), Color.argb(150, 253, 230, 138)), null, Shader.TileMode.CLAMP)
        waveGrad = LinearGradient(cx - r, cy, cx + r, cy,
            intArrayOf(Color.rgb(56, 189, 248), Color.rgb(37, 99, 235), Color.rgb(168, 85, 247)), null, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w / 2f; val cy = h / 2f
        val breath = sin((t * 2.1f).toDouble()).toFloat() * 2.0f * d
        val r = minOf(w, h) * 0.40f + breath

        glowPaint.shader = hazeGrad
        canvas.drawCircle(cx, cy, minOf(w, h) * 0.50f, glowPaint)

        spherePaint.shader = sphereGrad
        canvas.drawCircle(cx, cy, r, spherePaint)

        canvas.save()
        facetPath.reset()
        facetPath.addCircle(cx, cy, r, Path.Direction.CW)
        canvas.clipPath(facetPath)

        facetPaint.color = Color.argb(78, 255, 255, 255)
        facetPath.reset()
        facetPath.moveTo(cx, cy - r); facetPath.lineTo(cx + r * 0.55f, cy - r * 0.35f)
        facetPath.lineTo(cx, cy); facetPath.lineTo(cx - r * 0.55f, cy - r * 0.35f); facetPath.close()
        canvas.drawPath(facetPath, facetPaint)

        facetPaint.color = Color.argb(56, 125, 211, 252)
        facetPath.reset()
        facetPath.moveTo(cx - r, cy); facetPath.lineTo(cx - r * 0.45f, cy - r * 0.55f)
        facetPath.lineTo(cx, cy); facetPath.lineTo(cx - r * 0.45f, cy + r * 0.55f); facetPath.close()
        canvas.drawPath(facetPath, facetPaint)

        facetPaint.color = Color.argb(62, 253, 230, 138)
        facetPath.reset()
        facetPath.moveTo(cx, cy); facetPath.lineTo(cx + r, cy)
        facetPath.lineTo(cx + r * 0.48f, cy + r * 0.72f); facetPath.close()
        canvas.drawPath(facetPath, facetPaint)
        canvas.restore()

        rimPaint.shader = rimGrad
        canvas.drawCircle(cx, cy, r, rimPaint)

        // Animated outer aura ring that expands gently when listening or speaking
        val auraBoost = when (mode) {
            "listening" -> 0.04f + 0.07f * lvl + 0.02f * sin((t * 5.0f).toDouble()).toFloat()
            "speaking" -> 0.05f + 0.03f * sin((t * 4.8f).toDouble()).toFloat()
            "thinking" -> 0.02f + 0.02f * sin((t * 6.0f).toDouble()).toFloat()
            else -> 0.015f * sin((t * 2.2f).toDouble()).toFloat()
        }
        glowPaint.shader = null
        glowPaint.color = Color.argb(
            ((if (mode == "stopped") 30 else 85) + (90 * lvl)).toInt().coerceIn(0, 200),
            Themes.current.edge[0], Themes.current.edge[1], Themes.current.edge[2]
        )
        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeWidth = 1.6f * d
        canvas.drawCircle(cx, cy, r * (1.10f + auraBoost), glowPaint)
        glowPaint.style = Paint.Style.FILL
        glowPaint.shader = hazeGrad

        val baseAmp = when (mode) {
            "listening" -> r * (0.30f + 0.42f * lvl)
            "speaking" -> r * (0.38f + 0.17f * sin((t * 4.8f).toDouble()).toFloat())
            "thinking" -> r * (0.25f + 0.11f * sin((t * 5.6f).toDouble()).toFloat())
            else -> r * (0.27f + 0.06f * sin((t * 2.3f).toDouble()).toFloat())
        }
        val phaseShift = sin((t * 2.8f).toDouble()).toFloat() * r * 0.09f
        wavePath.reset()
        wavePath.moveTo(cx - r * 0.82f, cy + r * 0.08f)
        wavePath.cubicTo(
            cx - r * 0.52f, cy - baseAmp * 1.45f + phaseShift,
            cx - r * 0.24f, cy - baseAmp * 1.25f - phaseShift,
            cx, cy
        )
        wavePath.cubicTo(
            cx + r * 0.24f, cy + baseAmp * 1.25f + phaseShift,
            cx + r * 0.52f, cy + baseAmp * 1.45f - phaseShift,
            cx + r * 0.82f, cy - r * 0.08f
        )
        canvas.drawPath(wavePath, goldWavePaint)
        blueWavePaint.shader = waveGrad
        canvas.drawPath(wavePath, blueWavePaint)
    }
}


/**
 * Launch animation view: luminous particles form a soaring hummingbird silhouette with flapping wings,
 * then burst into swirling stardust particles that coalesce into the crisp "RIYA" wordmark.
 */
class BirdToNameMorphView(
    ctx: android.content.Context,
    private val word: String = AppInfo.NAME.uppercase(),
    private val onDone: () -> Unit
) : android.view.View(ctx) {

    private val d = resources.displayMetrics.density
    private val count = 340
    private val bx = FloatArray(count)
    private val by = FloatArray(count)
    private val bWing = FloatArray(count) // -1 = upper wing, 1 = lower wing, 0 = body/beak/tail
    private val tx = FloatArray(count)
    private val ty = FloatArray(count)
    private val sx = FloatArray(count)
    private val sy = FloatArray(count)
    private val pr = FloatArray(count)
    private val pCol = IntArray(count)
    private val rnd = java.util.Random(42L)

    private var progress = 0f
    private var wingPhase = 0f
    private var built = false
    private val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
    }

    private var anim: android.animation.ValueAnimator? = null

    private fun buildPoints(w: Float, h: Float) {
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f
        val cy = h * 0.44f
        val scale = minOf(w, h) * 0.24f

        // 1. Sample target points from rendered "RIYA" wordmark bitmap
        val label = word.ifBlank { "RIYA" }
        val bmpW = max(120, (w * 0.78f).toInt())
        val bmpH = max(60, (96f * d).toInt())
        val bmp = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ALPHA_8)
        val c = Canvas(bmp)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
            letterSpacing = 0.22f
            textSize = 54f * d
        }
        while (tp.measureText(label) > bmpW * 0.88f && tp.textSize > 18f * d) {
            tp.textSize -= 2f * d
        }
        val fm = tp.fontMetrics
        val baseline = bmpH * 0.5f - (fm.ascent + fm.descent) * 0.5f
        c.drawText(label, bmpW * 0.5f, baseline, tp)

        val textPts = ArrayList<Pair<Float, Float>>()
        val step = maxOf(2, (2.2f * d).toInt())
        for (py in 0 until bmpH step step) {
            for (px in 0 until bmpW step step) {
                if (Color.alpha(bmp.getPixel(px, py)) > 90) {
                    textPts.add(Pair(cx - bmpW * 0.5f + px, cy - bmpH * 0.5f + py))
                }
            }
        }
        bmp.recycle()

        val palette = intArrayOf(
            Color.WHITE,
            Color.rgb(125, 211, 252),
            Color.rgb(192, 132, 252),
            Color.rgb(244, 114, 182),
            Color.rgb(253, 230, 138)
        )

        for (i in 0 until count) {
            // Bird silhouette parametric coordinates around (cx, cy)
            val part = i.toFloat() / count
            when {
                part < 0.34f -> {
                    // Upper soaring wing
                    val u = rnd.nextFloat()
                    val v = rnd.nextFloat()
                    bx[i] = cx - scale * (0.10f + 0.92f * u)
                    by[i] = cy - scale * (0.06f + 0.88f * u * (0.45f + 0.55f * v))
                    bWing[i] = -1f
                }
                part < 0.54f -> {
                    // Secondary lower wing
                    val u = rnd.nextFloat()
                    val v = rnd.nextFloat()
                    bx[i] = cx - scale * (0.14f + 0.68f * u)
                    by[i] = cy - scale * (0.02f + 0.42f * u * v - 0.14f * v)
                    bWing[i] = 1f
                }
                part < 0.78f -> {
                    // Streamlined hummingbird body & head
                    val u = rnd.nextFloat() * 2f - 1f
                    val thick = (1f - u * u) * 0.24f * (rnd.nextFloat() * 2f - 1f)
                    bx[i] = cx + scale * (0.34f * u)
                    by[i] = cy + scale * (-0.18f * u + thick)
                    bWing[i] = 0f
                }
                part < 0.90f -> {
                    // Long slender beak pointing right-upward
                    val u = rnd.nextFloat()
                    bx[i] = cx + scale * (0.32f + 0.66f * u)
                    by[i] = cy - scale * (0.18f + 0.08f * u + (1f - u) * 0.03f * (rnd.nextFloat() - 0.5f))
                    bWing[i] = 0f
                }
                else -> {
                    // Swept tail feathers
                    val u = rnd.nextFloat()
                    val spread = (rnd.nextFloat() - 0.5f) * 0.26f * u
                    bx[i] = cx - scale * (0.30f + 0.52f * u)
                    by[i] = cy + scale * (0.20f + 0.58f * u + spread)
                    bWing[i] = 0f
                }
            }

            // Scatter swirl midpoint
            val ang = rnd.nextFloat() * 6.283f
            val rad = scale * (0.55f + rnd.nextFloat() * 1.15f)
            sx[i] = cx + cos(ang.toDouble()).toFloat() * rad
            sy[i] = cy + sin(ang.toDouble()).toFloat() * rad

            // Target text point
            if (textPts.isNotEmpty()) {
                val tpPt = textPts[(i * 7 + rnd.nextInt(textPts.size)) % textPts.size]
                tx[i] = tpPt.first
                ty[i] = tpPt.second
            } else {
                tx[i] = cx + (rnd.nextFloat() - 0.5f) * scale * 1.4f
                ty[i] = cy + (rnd.nextFloat() - 0.5f) * scale * 0.4f
            }

            pr[i] = (1.35f + rnd.nextFloat() * 1.95f) * d
            pCol[i] = palette[i % palette.size]
        }
        built = true
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        if (!built) buildPoints(w.toFloat(), h.toFloat())
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val a = android.animation.ValueAnimator.ofFloat(0f, 1f)
        a.duration = 2350L
        a.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
        a.addUpdateListener { va ->
            progress = va.animatedValue as Float
            wingPhase += 0.28f
            invalidate()
        }
        a.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                onDone()
            }
        })
        anim = a
        a.start()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        if (!built) buildPoints(w, h)

        val cx = w * 0.5f
        val cy = h * 0.44f
        val p = progress

        // Phase 1 (0.00..0.34): Bird hovers & flaps wings gracefully
        // Phase 2 (0.34..0.66): Bird dissolves into swirling luminous stardust
        // Phase 3 (0.66..1.00): Stardust particles snap cleanly into "RIYA" + crisp glowing title reveal
        val flap = sin(wingPhase.toDouble()).toFloat() * 14f * d * (1f - (p / 0.45f).coerceIn(0f, 1f))

        for (i in 0 until count) {
            val x0 = bx[i]
            val y0 = by[i] + bWing[i] * flap
            val x: Float
            val y: Float
            if (p < 0.34f) {
                val enter = (p / 0.16f).coerceIn(0f, 1f)
                val e = 1f - (1f - enter) * (1f - enter)
                x = cx + (x0 - cx) * e
                y = cy + (y0 - cy) * e
            } else if (p < 0.66f) {
                val u = (p - 0.34f) / 0.32f
                val s = u * u * (3f - 2f * u)
                x = x0 + (sx[i] - x0) * s
                y = y0 + (sy[i] - y0) * s
            } else {
                val u = (p - 0.66f) / 0.34f
                val s = 1f - (1f - u) * (1f - u) * (1f - u)
                x = sx[i] + (tx[i] - sx[i]) * s
                y = sy[i] + (ty[i] - sy[i]) * s
            }

            val alpha = when {
                p < 0.12f -> ((p / 0.12f) * 255).toInt().coerceIn(0, 255)
                p > 0.86f -> (((1f - p) / 0.14f) * 210 + 45).toInt().coerceIn(0, 255)
                else -> 240
            }
            glowPaint.color = Color.argb((alpha * 0.28f).toInt(), Color.red(pCol[i]), Color.green(pCol[i]), Color.blue(pCol[i]))
            canvas.drawCircle(x, y, pr[i] * 2.1f, glowPaint)

            pPaint.color = Color.argb(alpha, Color.red(pCol[i]), Color.green(pCol[i]), Color.blue(pCol[i]))
            canvas.drawCircle(x, y, pr[i], pPaint)
        }

        // Crisp glowing wordmark fades in as particles lock into place (p >= 0.72)
        if (p >= 0.72f) {
            val tAlpha = (((p - 0.72f) / 0.28f) * 255f).toInt().coerceIn(0, 255)
            textPaint.textSize = 54f * d
            textPaint.letterSpacing = 0.22f
            val label = word.ifBlank { "RIYA" }
            while (textPaint.measureText(label) > w * 0.74f && textPaint.textSize > 20f * d) {
                textPaint.textSize -= 2f * d
            }
            textPaint.shader = LinearGradient(
                cx - 130f * d, cy, cx + 130f * d, cy,
                intArrayOf(Color.WHITE, Color.rgb(125, 211, 252), Color.rgb(244, 114, 182), Color.WHITE),
                null, Shader.TileMode.CLAMP
            )
            textPaint.alpha = tAlpha
            textPaint.setShadowLayer(18f * d, 0f, 0f, Color.argb((tAlpha * 0.75f).toInt(), 56, 189, 248))
            val fm = textPaint.fontMetrics
            val baseline = cy - (fm.ascent + fm.descent) * 0.5f
            canvas.drawText(label, cx, baseline, textPaint)
        }
    }
}

/**
 * Multi-style animated "Riya" title view on the Home screen.
 * Cycles smoothly or lets the user tap to switch between 4 animated styles:
 * 0 = Aurora Shimmer, 1 = Neon Cyber Pulse, 2 = Golden Silk Wave, 3 = Holographic Prism
 */
class AnimatedRiyaTitleView(ctx: android.content.Context) : android.view.View(ctx) {
    private val d = resources.displayMetrics.density
    var labelText: String = AppInfo.NAME
        set(v) { field = v; invalidate() }
    var styleMode: Int = 0
        set(v) { field = v % 4; invalidate() }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = 44f * d
    }
    private var phase = 0f
    private var anim: android.animation.ValueAnimator? = null

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (anim != null) return
        val a = android.animation.ValueAnimator.ofFloat(0f, 1f)
        a.duration = 2800L
        a.repeatCount = android.animation.ValueAnimator.INFINITE
        a.interpolator = android.view.animation.LinearInterpolator()
        a.addUpdateListener {
            phase = it.animatedValue as Float
            invalidate()
        }
        anim = a
        a.start()
    }

    override fun onDetachedFromWindow() {
        anim?.cancel()
        anim = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val cx = w * 0.5f
        val cy = h * 0.54f
        val shift = (phase - 0.5f) * w * 1.4f
        val pulse = 0.5f + 0.5f * sin((phase * 6.283f).toDouble()).toFloat()

        when (styleMode) {
            0 -> {
                // Style 0: Aurora Editorial Shimmer
                paint.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.BOLD)
                paint.letterSpacing = 0.04f + 0.015f * pulse
                paint.shader = LinearGradient(
                    cx - 120f * d + shift, cy, cx + 120f * d + shift, cy,
                    intArrayOf(Color.WHITE, Color.rgb(125, 211, 252), Color.rgb(244, 114, 182), Color.WHITE),
                    null, Shader.TileMode.MIRROR
                )
                paint.setShadowLayer((12f + 6f * pulse) * d, 0f, 2f * d, Color.argb(165, 56, 189, 248))
            }
            1 -> {
                // Style 1: Neon Cyber Pulse
                paint.typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.BOLD)
                paint.letterSpacing = 0.22f
                paint.shader = LinearGradient(
                    cx - 140f * d + shift, cy, cx + 140f * d + shift, cy,
                    intArrayOf(Color.rgb(56, 189, 248), Color.WHITE, Color.rgb(168, 85, 247), Color.rgb(56, 189, 248)),
                    null, Shader.TileMode.MIRROR
                )
                paint.setShadowLayer((16f + 10f * pulse) * d, 0f, 0f, Color.argb(210, 14, 165, 233))
            }
            2 -> {
                // Style 2: Golden Champagne Glow
                paint.typeface = android.graphics.Typeface.create("serif", android.graphics.Typeface.ITALIC)
                paint.letterSpacing = 0.06f
                paint.shader = LinearGradient(
                    cx - 110f * d + shift, cy, cx + 110f * d + shift, cy,
                    intArrayOf(Color.rgb(254, 243, 199), Color.rgb(251, 191, 36), Color.WHITE, Color.rgb(251, 146, 60)),
                    null, Shader.TileMode.MIRROR
                )
                paint.setShadowLayer((14f + 6f * pulse) * d, 0f, 2f * d, Color.argb(175, 245, 158, 11))
            }
            else -> {
                // Style 3: Holographic Prism
                paint.typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.BOLD)
                paint.letterSpacing = 0.14f
                paint.shader = LinearGradient(
                    cx - 130f * d + shift, cy, cx + 130f * d + shift, cy,
                    intArrayOf(Color.rgb(45, 212, 191), Color.rgb(129, 140, 248), Color.rgb(244, 114, 182), Color.rgb(253, 224, 71)),
                    null, Shader.TileMode.MIRROR
                )
                paint.setShadowLayer((15f + 7f * pulse) * d, 0f, 0f, Color.argb(180, 168, 85, 247))
            }
        }
        val fm = paint.fontMetrics
        val baseline = cy - (fm.ascent + fm.descent) * 0.5f
        canvas.drawText(labelText, cx, baseline, paint)
    }
}
