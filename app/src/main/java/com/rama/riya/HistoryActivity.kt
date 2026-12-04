package com.rama.riya

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Conversation history: glass chat bubbles, newest at the bottom, kept on this phone only. */
class HistoryActivity : Activity() {
    private val cyan: Int get() = Fx.cyan
    private val grey = Color.parseColor("#94A3B8")
    private val semi: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private lateinit var list: LinearLayout
    private lateinit var scroll: ScrollView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = semi
    }

    private var themeAtCreate = ""
    override fun onResume() { super.onResume(); Themes.load(this); if (themeAtCreate != Themes.current.id) { recreate(); return } }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this); themeAtCreate = Themes.current.id
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = AuroraDrawable(resources.displayMetrics.density)
        }
        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { v, i ->
            val top = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).top else i.systemWindowInsetTop
            val bottom = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).bottom else i.systemWindowInsetBottom
            v.setPadding(0, top, 0, bottom)
            i
        }
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), 0) }
        nav.addView(tv("Clear", 17f, Color.parseColor("#FB7185"), true).apply {
            isClickable = true
            setOnClickListener {
                AlertDialog.Builder(this@HistoryActivity).setTitle("Clear history?").setMessage("This deletes the saved conversation from this phone.")
                    .setPositiveButton("Clear") { _, _ -> ChatLog.clear(this@HistoryActivity); render() }
                    .setNegativeButton("Cancel", null).show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(tv("Done", 17f, Color.parseColor("#38BDF8"), true).apply { isClickable = true; setOnClickListener { finish() } })
        root.addView(nav)
        root.addView(tv("History", 34f, Color.WHITE, true).apply {
            setPadding(dp(20), dp(6), dp(20), dp(8))
            paint.shader = android.graphics.LinearGradient(0f, 0f, dp(160).toFloat(), 0f, intArrayOf(Color.WHITE, cyan, Themes.current.hi), null, android.graphics.Shader.TileMode.CLAMP)
            setShadowLayer(dp(12).toFloat(), 0f, 0f, Themes.glow(140))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(24)) }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun bubble(m: ChatLog.Msg): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(-2, -2).apply { gravity = if (m.user) Gravity.END else Gravity.START; topMargin = dp(10) }
        }
        val r = dp(20).toFloat(); val tail = dp(5).toFloat()
        val bg = if (m.user) GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, Themes.current.accent).apply {
            cornerRadii = floatArrayOf(r, r, r, r, tail, tail, r, r)
        } else Fx.glass(r, resources.displayMetrics.density).apply { cornerRadii = floatArrayOf(r, r, r, r, r, r, tail, tail) }
        val b = tv(m.text, 16f, Color.WHITE).apply {
            background = bg
            setLineSpacing(0f, 1.1f)
            setPadding(dp(15), dp(10), dp(15), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
        }
        col.addView(b)
        col.addView(tv(SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(m.time)), 11f, grey).apply {
            setPadding(dp(6), dp(3), dp(6), 0)
            gravity = if (m.user) Gravity.END else Gravity.START
        })
        return col
    }

    private fun render() {
        list.removeAllViews()
        val msgs = ChatLog.all(this)
        if (msgs.isEmpty()) {
            list.addView(tv("\uD83D\uDCAC", 44f, Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(0, dp(80), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
            list.addView(tv("No conversations yet", 20f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
            list.addView(tv("Say \u201CHey ${AppInfo.NAME}\u201D and ask something. Your chat shows up here.", 15f, grey).apply { gravity = Gravity.CENTER; setPadding(dp(30), dp(6), dp(30), 0) }, LinearLayout.LayoutParams(-1, -2))
            return
        }
        for (m in msgs) list.addView(bubble(m))
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }
}
