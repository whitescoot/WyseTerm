package com.wyseterm

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/** App-wide settings: language and light/dark theme. Changes apply at once. */
class AppSettingsActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(appBar(tr("Tetapan", "Settings"), showBack = true))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }

        body.addView(caption(tr("BAHASA", "LANGUAGE")))
        val langCard = card()
        val languages = listOf(
            AppPrefs.LANG_MS to "Bahasa Melayu",
            AppPrefs.LANG_EN to "English",
            AppPrefs.LANG_SYSTEM to tr("Ikut sistem", "Follow system"),
        )
        for ((value, name) in languages) {
            langCard.addView(choiceRow(name, AppPrefs.language == value) { apply(value, AppPrefs.theme) })
        }
        body.addView(langCard, cardParams().apply { topMargin = 0 })

        body.addView(caption(tr("TEMA", "THEME")))
        val themeCard = card()
        val themes = listOf(
            AppPrefs.THEME_LIGHT to tr("Terang", "Light"),
            AppPrefs.THEME_DARK to tr("Gelap", "Dark"),
            AppPrefs.THEME_SYSTEM to tr("Ikut sistem", "Follow system"),
        )
        for ((value, name) in themes) {
            themeCard.addView(choiceRow(name, AppPrefs.theme == value) { apply(AppPrefs.language, value) })
        }
        body.addView(themeCard, cardParams().apply { topMargin = 0 })

        val version = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (_: Exception) {
            ""
        }
        body.addView(caption(tr("TENTANG", "ABOUT")))
        val about = card()
        about.addView(tv("WyseTerm $version", 16f, pal.text, bold = true).apply { setPadding(0, dp(8), 0, 0) })
        about.addView(
            tv(
                tr("Emulator terminal Wyse 50 / Wyse 60 dengan Telnet, SSH, Get File dan cetakan.", "Wyse 50 / Wyse 60 terminal emulator with Telnet, SSH, Get File and printing."),
                13f,
                pal.muted,
            ).apply { setPadding(0, dp(4), 0, 0) },
        )
        body.addView(about, cardParams().apply { topMargin = 0 })

        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    private fun apply(language: Int, theme: Int) {
        if (language == AppPrefs.language && theme == AppPrefs.theme) return
        AppPrefs.set(this, language, theme)
        recreate()
    }

    private fun choiceRow(name: String, selected: Boolean, onClick: () -> Unit): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(12), 0, dp(12))
        background = withRipple(shape(Color.TRANSPARENT, 8), 8)
        addView(tv(name, 16f, pal.text, bold = selected), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (selected) addView(tv("\u2713", 18f, pal.primary, bold = true))
        setOnClickListener { onClick() }
    }
}
