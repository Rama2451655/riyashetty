package com.rama.riya

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Voice notes: say "take a note, buy milk" and it appears here. Add, copy, share and delete notes by hand too. */
class NotesActivity : Activity() {
    private val cyan: Int get() = Fx.cyan
    private val grey = Color.parseColor("#94A3B8")
    private val blue: Int get() = Themes.current.tint
    private val red = Color.parseColor("#FB7185")
    private val semi: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private lateinit var list: LinearLayout
    private lateinit var input: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun tv(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = semi
    }

    private var themeAtCreate = ""
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Themes.load(this); themeAtCreate = Themes.current.id
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = AuroraDrawable(resources.displayMetrics.density) }
        @Suppress("DEPRECATION")
        root.setOnApplyWindowInsetsListener { v, i ->
            val top = if (Build.VERSION.SDK_INT >= 30) i.getInsets(WindowInsets.Type.systemBars()).top else i.systemWindowInsetTop
            val bottom = if (Build.VERSION.SDK_INT >= 30) maxOf(i.getInsets(WindowInsets.Type.systemBars()).bottom, i.getInsets(WindowInsets.Type.ime()).bottom) else i.systemWindowInsetBottom
            v.setPadding(0, top, 0, bottom)
            i
        }
        val nav = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(20), dp(12), dp(20), 0) }
        nav.addView(tv("Clear all", 17f, red, true).apply {
            isClickable = true
            setOnClickListener {
                if (Notes.all(this@NotesActivity).isEmpty()) return@setOnClickListener
                AlertDialog.Builder(this@NotesActivity).setTitle("Delete all notes?").setMessage("This cannot be undone.")
                    .setPositiveButton("Delete") { _, _ -> Notes.clear(this@NotesActivity); render() }
                    .setNegativeButton("Cancel", null).show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        nav.addView(tv("Share", 17f, blue, true).apply { isClickable = true; setPadding(0, 0, dp(22), 0); setOnClickListener { shareAll() } })
        nav.addView(tv("Done", 17f, blue, true).apply { isClickable = true; setOnClickListener { finish() } })
        root.addView(nav)
        root.addView(tv("Notes", 34f, Color.WHITE, true).apply {
            setPadding(dp(20), dp(6), dp(20), dp(8))
            paint.shader = android.graphics.LinearGradient(0f, 0f, dp(140).toFloat(), 0f, intArrayOf(Color.WHITE, cyan, Themes.current.hi), null, android.graphics.Shader.TileMode.CLAMP)
            setShadowLayer(dp(12).toFloat(), 0f, 0f, Themes.glow(140))
        })
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(16), dp(16)) }
        root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(12)) }
        input = EditText(this).apply {
            hint = "Write a note\u2026"; setHintTextColor(grey); setTextColor(Color.WHITE); textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 3
            background = Fx.inset(dp(18).toFloat())
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        bar.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(tv("Add", 16f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = Fx.accent(dp(18).toFloat())
            setPadding(dp(20), dp(11), dp(20), dp(11))
            isClickable = true
            setOnClickListener {
                val t = input.text.toString().trim()
                if (t.isNotEmpty()) { Notes.add(this@NotesActivity, t); input.setText(""); render() }
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(10) })
        root.addView(bar)
        setContentView(root)
        render()
    }

    override fun onResume() { super.onResume(); Themes.load(this); if (themeAtCreate != Themes.current.id) { recreate(); return }; render() }

    private fun shareAll() {
        val all = Notes.all(this)
        if (all.isEmpty()) { Toast.makeText(this, "No notes to share", Toast.LENGTH_SHORT).show(); return }
        val text = all.reversed().joinToString("\n\n") { "\u2022 " + it.text }
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }, "Share notes"))
        } catch (e: Exception) { Toast.makeText(this, "Could not share", Toast.LENGTH_SHORT).show() }
    }

    private fun render() {
        list.removeAllViews()
        val all = Notes.all(this)
        if (all.isEmpty()) {
            list.addView(tv("\uD83D\uDCDD", 44f, Color.WHITE).apply { gravity = Gravity.CENTER; setPadding(0, dp(60), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
            list.addView(tv("No notes yet", 20f, Color.WHITE, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }, LinearLayout.LayoutParams(-1, -2))
            list.addView(tv("Say \u201CHey ${AppInfo.NAME}, take a note, buy milk\u201D or type below.", 15f, grey).apply { gravity = Gravity.CENTER; setPadding(dp(30), dp(6), dp(30), 0) }, LinearLayout.LayoutParams(-1, -2))
            return
        }
        val fmt = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault())
        // newest first
        for (idx in all.indices.reversed()) {
            val n = all[idx]
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Fx.glass(dp(16).toFloat(), resources.displayMetrics.density)
                setPadding(dp(16), dp(12), dp(16), dp(10))
            }
            card.addView(tv(n.text, 16f, Color.WHITE).apply { setLineSpacing(0f, 1.1f) })
            val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, 0) }
            row.addView(tv(fmt.format(Date(n.time)), 11f, grey), LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(tv("Copy", 13f, blue, true).apply {
                isClickable = true; setPadding(dp(8), dp(2), dp(14), dp(2))
                setOnClickListener {
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("note", n.text))
                    Toast.makeText(this@NotesActivity, "Copied", Toast.LENGTH_SHORT).show()
                }
            })
            row.addView(tv("Delete", 13f, red, true).apply { isClickable = true; setPadding(dp(8), dp(2), 0, dp(2)); setOnClickListener { Notes.removeAt(this@NotesActivity, idx); render() } })
            card.addView(row)
            list.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
    }
}
