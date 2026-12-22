package com.wyseterm

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.util.Locale

/** Language and theme chosen in the app's settings screen. */
object AppPrefs {
    const val LANG_SYSTEM = 0
    const val LANG_MS = 1
    const val LANG_EN = 2
    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

    @Volatile
    var language = LANG_MS
        private set

    @Volatile
    var theme = THEME_SYSTEM
        private set

    /** Bumped when language or theme changes so open screens know to rebuild themselves. */
    @Volatile
    var generation = 0
        private set

    @Volatile
    var isMalay = true
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("wyseterm", Context.MODE_PRIVATE)
        language = p.getInt("ui_lang", LANG_MS)
        theme = p.getInt("ui_theme", THEME_SYSTEM)
        isMalay = when (language) {
            LANG_MS -> true
            LANG_EN -> false
            else -> Locale.getDefault().language == "ms"
        }
    }

    fun set(context: Context, language: Int, theme: Int) {
        context.getSharedPreferences("wyseterm", Context.MODE_PRIVATE).edit()
            .putInt("ui_lang", language)
            .putInt("ui_theme", theme)
            .apply()
        init(context)
        generation++
    }

    fun isDark(context: Context): Boolean = when (theme) {
        THEME_LIGHT -> false
        THEME_DARK -> true
        else -> (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }
}

/** Picks the Malay or English text for the current language setting. */
fun tr(ms: String, en: String): String = if (AppPrefs.isMalay) ms else en

class Palette(val dark: Boolean) {
    val bg = if (dark) 0xFF0F1115.toInt() else 0xFFF6F7FB.toInt()
    val surface = if (dark) 0xFF1A1D24.toInt() else 0xFFFFFFFF.toInt()
    val field = if (dark) 0xFF232731.toInt() else 0xFFF1F3F8.toInt()
    val chip = if (dark) 0xFF2A2F3A.toInt() else 0xFFE9ECF3.toInt()
    val text = if (dark) 0xFFE8EAF0.toInt() else 0xFF1B1F2A.toInt()
    val muted = if (dark) 0xFF9AA3B2.toInt() else 0xFF6B7280.toInt()
    val outline = if (dark) 0xFF2B303B.toInt() else 0xFFDDE1EA.toInt()
    val primary = if (dark) 0xFF7AA2FF.toInt() else 0xFF2F6BFF.toInt()
    val onPrimary = if (dark) 0xFF0B1020.toInt() else 0xFFFFFFFF.toInt()
    val primaryContainer = if (dark) 0xFF22304F.toInt() else 0xFFE3EBFF.toInt()
    val onPrimaryContainer = if (dark) 0xFFC9D8FF.toInt() else 0xFF1B3A8A.toInt()
    val danger = if (dark) 0xFFFF6B6B.toInt() else 0xFFD93025.toInt()
    val ripple = if (dark) 0x33FFFFFF else 0x22000000
}

enum class BtnKind { PRIMARY, TONAL, TEXT, DANGER }

/** A two or three way switch drawn as a rounded row of options. */
class Segmented(val view: LinearLayout, private val cells: List<TextView>, private val paint: (Int) -> Unit, selected: Int) {
    var selected = selected
        private set

    fun select(index: Int) {
        selected = index.coerceIn(0, cells.lastIndex)
        paint(selected)
    }
}

/** Base for every screen: applies the chosen theme and language, and offers the shared look. */
abstract class BaseActivity : Activity() {
    lateinit var pal: Palette
    private var uiGeneration = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        AppPrefs.init(this)
        pal = Palette(AppPrefs.isDark(this))
        setTheme(if (pal.dark) R.style.AppDark else R.style.AppLight)
        super.onCreate(savedInstanceState)
        uiGeneration = AppPrefs.generation
        styleSystemBars(pal.bg)
    }

    override fun onResume() {
        super.onResume()
        if (uiGeneration != AppPrefs.generation) recreate()
    }

    @Suppress("DEPRECATION")
    protected fun styleSystemBars(color: Int) {
        window.statusBarColor = color
        window.navigationBarColor = color
        val lightBar = Color.luminance(color) > 0.5f
        window.decorView.systemUiVisibility = if (lightBar) {
            View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
        } else {
            0
        }
    }


    // ------------------------------------------------------------------ colour picker

    /** A rounded swatch of [color]; used by the colour picker and its preview. */
    fun swatch(color: Int, sizeDp: Int, selected: Boolean = false): View = View(this).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke(dp(if (selected) 3 else 1), if (selected) pal.primary else pal.muted)
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    /**
     * Opens a dialog with the named colours as a grid of swatches. Tapping one shows its name and a
     * preview; OK keeps it. [otherColor] is the colour of the other half of the pair (text vs background),
     * used for the preview and to warn when the two are hard to tell apart.
     */
    fun pickColor(title: String, current: Int, otherColor: Int, isText: Boolean, onPicked: (Int) -> Unit) {
        var chosen = current
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val preview = tv("", 15f, Color.WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setPadding(dp(8), dp(14), dp(8), dp(14))
        }
        val nameLine = tv("", 16f, pal.text, bold = true).apply { setPadding(0, dp(10), 0, 0) }
        val warn = tv("", 12f, 0xFFB26A00.toInt()).apply { setPadding(0, dp(4), 0, dp(8)) }
        body.addView(preview, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(nameLine)
        body.addView(warn)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val cells = ArrayList<Pair<NamedColor, LinearLayout>>()

        fun refresh() {
            val fg = if (isText) chosen else otherColor
            val bg = if (isText) otherColor else chosen
            preview.setTextColor(fg)
            preview.text = tr("Contoh teks 4GL  ABC 123", "Sample 4GL text  ABC 123")
            preview.background = GradientDrawable().apply {
                setColor(bg)
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), pal.outline)
            }
            nameLine.text = colorName(chosen)
            warn.text = if (contrastRatio(fg, bg) < 3.0) {
                tr("Teks dan latar terlalu serupa, sukar dibaca.", "Text and background are too similar; hard to read.")
            } else {
                ""
            }
            for ((c, cell) in cells) {
                cell.removeViewAt(0)
                cell.addView(swatch(c.value, 36, c.value == chosen), 0)
            }
        }

        val perRow = 4
        NAMED_COLORS.chunked(perRow).forEach { rowColors ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in rowColors) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(2), dp(6), dp(2), dp(6))
                    background = withRipple(shape(Color.TRANSPARENT, 10), 10)
                    setOnClickListener {
                        chosen = c.value
                        refresh()
                    }
                }
                cell.addView(swatch(c.value, 36))
                cell.addView(tv(c.name, 11f, pal.muted).apply { gravity = Gravity.CENTER; maxLines = 1 })
                cells.add(c to cell)
                row.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            repeat(perRow - rowColors.size) { row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }
            grid.addView(row)
        }
        body.addView(grid)
        refresh()

        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("OK") { _, _ -> onPicked(chosen) }
            .setNegativeButton(tr("Batal", "Cancel"), null)
            .show()
    }

    // ------------------------------------------------------------------ building blocks

    fun shape(color: Int, radiusDp: Int, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    fun withRipple(content: Drawable, radiusDp: Int): Drawable =
        RippleDrawable(ColorStateList.valueOf(pal.ripple), content, shape(Color.BLACK, radiusDp))

    fun tv(text: String, sp: Float = 14f, color: Int = pal.text, bold: Boolean = false) = TextView(this).apply {
        this.text = text
        textSize = sp
        setTextColor(color)
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    fun caption(text: String) = tv(text, 12f, pal.muted, bold = true).apply { setPadding(dp(2), dp(14), 0, dp(6)) }

    fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = shape(pal.surface, 16, pal.outline)
        setPadding(dp(16), dp(8), dp(16), dp(16))
    }

    fun cardParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }

    fun button(text: String, kind: BtnKind = BtnKind.TONAL, onClick: () -> Unit): Button = Button(this).apply {
        this.text = text
        setAllCaps(false)
        textSize = 14f
        setTypeface(null, Typeface.BOLD)
        stateListAnimator = null
        minHeight = dp(44)
        minimumHeight = dp(44)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(18), 0, dp(18), 0)
        val (bg, fg) = when (kind) {
            BtnKind.PRIMARY -> pal.primary to pal.onPrimary
            BtnKind.TONAL -> pal.chip to pal.text
            BtnKind.TEXT -> Color.TRANSPARENT to pal.primary
            BtnKind.DANGER -> Color.TRANSPARENT to pal.danger
        }
        background = withRipple(shape(bg, 22), 22)
        setTextColor(fg)
        setOnClickListener { onClick() }
    }

    fun styleField(e: EditText) {
        e.textSize = 15f
        e.setTextColor(pal.text)
        e.setHintTextColor(pal.muted)
        e.background = shape(pal.field, 12, pal.outline)
        e.setPadding(dp(14), dp(12), dp(14), dp(12))
    }

    fun input(hint: String, value: String, type: Int): EditText = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type // no setSingleLine(): it would reveal password fields
        styleField(this)
    }

    fun fieldParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun spinner(items: List<String>, selected: Int): Spinner = Spinner(this).apply {
        adapter = ArrayAdapter(this@BaseActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceIn(0, items.lastIndex))
        setBackgroundColor(Color.TRANSPARENT)
    }

    /** Puts a spinner in a rounded box with a drop-down arrow. */
    fun boxed(s: Spinner): View = FrameLayout(this).apply {
        background = shape(pal.field, 12, pal.outline)
        addView(s, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))
        addView(
            tv("\u25BE", 16f, pal.muted),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(14) },
        )
    }

    fun segmented(options: List<String>, selected: Int, onChange: (Int) -> Unit): Segmented {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = shape(pal.field, 12, pal.outline)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val cells = options.map { label ->
            TextView(this).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                minHeight = dp(40)
            }
        }
        val paint = { sel: Int ->
            cells.forEachIndexed { i, c ->
                c.background = if (i == sel) shape(pal.primary, 10) else null
                c.setTextColor(if (i == sel) pal.onPrimary else pal.muted)
                c.setTypeface(null, if (i == sel) Typeface.BOLD else Typeface.NORMAL)
            }
        }
        val seg = Segmented(box, cells, paint, selected)
        cells.forEachIndexed { i, c ->
            c.setOnClickListener {
                if (!box.isEnabled) return@setOnClickListener
                seg.select(i)
                onChange(i)
            }
            box.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        paint(selected)
        return seg
    }

    /** Title row with an optional back arrow and action views on the right. */
    fun appBar(title: String, showBack: Boolean, vararg actions: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(10), dp(12), dp(6))
        if (showBack) {
            addView(
                tv("\u2190", 24f, pal.text).apply {
                    gravity = Gravity.CENTER
                    background = withRipple(shape(Color.TRANSPARENT, 24), 24)
                    setOnClickListener { finish() }
                },
                LinearLayout.LayoutParams(dp(48), dp(48)),
            )
        } else {
            addView(View(this@BaseActivity), LinearLayout.LayoutParams(dp(8), 1))
        }
        addView(tv(title, 22f, pal.text, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        for (a in actions) addView(a)
    }

    companion object {
        const val TEXT_PLAIN = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    }
}
