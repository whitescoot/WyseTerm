package com.wyseterm

import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import java.util.UUID

/** Create or edit one saved profile. Pass the profile's id as the "id" extra to edit it. */
class ProfileEditActivity : BaseActivity() {
    private lateinit var store: ProfileStore
    private var editing: Profile? = null

    private lateinit var name: EditText
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var protocol: Segmented
    private lateinit var user: EditText
    private lateinit var emulation: Spinner
    private lateinit var termName: EditText
    private lateinit var size: Spinner
    private var fgColor = 0xFF33FF66.toInt()
    private var bgColor = 0xFF000000.toInt()
    private lateinit var fgName: android.widget.TextView
    private lateinit var bgName: android.widget.TextView
    private lateinit var fgSwatch: android.widget.FrameLayout
    private lateinit var bgSwatch: android.widget.FrameLayout
    private lateinit var colourPreview: android.widget.TextView
    private lateinit var legacy: CheckBox
    private lateinit var backspaceMode: Spinner
    private lateinit var printMode: Spinner
    private lateinit var sshCard: LinearLayout

    private val defaultTermNames = setOf("wyse60", "wyse50", "wy60", "wy50", "wyse50-mc", "wy50-mc")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileStore(this)
        editing = intent.getStringExtra("id")?.let { store.find(it) }
        val p = editing

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(appBar(if (p == null) tr("Profil baharu", "New profile") else tr("Sunting profil", "Edit profile"), showBack = true))

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }

        // ---- Connection
        form.addView(caption(tr("SAMBUNGAN", "CONNECTION")))
        val conn = card()
        conn.addView(label(tr("Nama profil", "Profile name")))
        name = input(tr("contoh: Server Utama", "e.g. Main server"), p?.name ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        conn.addView(name, fieldParams())
        conn.addView(label(tr("Hos / alamat IP", "Host / IP address")))
        host = input("server.example.com", p?.host ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        conn.addView(host, fieldParams())
        conn.addView(label(tr("Protokol", "Protocol")))
        port = input("", (p?.port ?: 23).toString(), InputType.TYPE_CLASS_NUMBER)
        sshCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        protocol = segmented(listOf("Telnet", "SSH"), if (p?.ssh == true) 1 else 0) { applyProtocol(it == 1, adjustPort = true) }
        conn.addView(protocol.view, fieldParams())
        conn.addView(label(tr("Port", "Port")))
        conn.addView(port, fieldParams())
        form.addView(conn, cardParams().apply { topMargin = 0 })

        // ---- SSH only
        sshCard.apply {
            background = shape(pal.surface, 16, pal.outline)
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        sshCard.addView(label(tr("Nama pengguna SSH (kata laluan ditanya setiap kali menyambung)", "SSH username (the password is asked each time you connect)")))
        user = input("", p?.user ?: "", TEXT_PLAIN)
        sshCard.addView(user, fieldParams())
        legacy = CheckBox(this).apply {
            text = tr("Algoritma SSH lama (untuk server lama)", "Legacy SSH algorithms (for old servers)")
            setTextColor(pal.text)
            isChecked = p?.legacy ?: false
        }
        sshCard.addView(legacy)
        form.addView(sshCard, cardParams())

        // ---- Terminal
        form.addView(caption(tr("TERMINAL", "TERMINAL")))
        val term = card()
        term.addView(label(tr("Emulasi", "Emulation")))
        emulation = spinner(EMULATION_NAMES, p?.emulation ?: 1)
        term.addView(boxed(emulation), fieldParams())
        val startEmulation = p?.emulation ?: 1
        term.addView(label(tr("Nama terminal (TERM / jenis terminal telnet)", "Terminal name (TERM / telnet terminal type)")))
        termName = input(
            defaultTermFor(startEmulation),
            p?.term?.ifBlank { defaultTermFor(startEmulation) } ?: defaultTermFor(startEmulation),
            TEXT_PLAIN,
        )
        term.addView(termName, fieldParams())
        term.addView(label(tr("Saiz skrin", "Screen size")))
        size = spinner(SCREEN_SIZES.map { "${it.first} x ${it.second}" }, p?.size ?: 0)
        term.addView(boxed(size), fieldParams())
        fgColor = p?.fgColor ?: fgColor
        bgColor = p?.bgColor ?: bgColor
        term.addView(label(tr("Warna teks (depan)", "Text colour (foreground)")))
        term.addView(colorRow(true), fieldParams())
        term.addView(label(tr("Warna latar (belakang)", "Background colour")))
        term.addView(colorRow(false), fieldParams())
        colourPreview = tv("", 14f, fgColor, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
            setPadding(dp(8), dp(16), dp(8), dp(16))
        }
        term.addView(colourPreview, fieldParams().apply { topMargin = dp(10) })
        term.addView(
            tv(
                tr(
                    "Warna ini juga ditunjukkan pada tab dan senarai profil, supaya mudah dibezakan.",
                    "These colours also appear on the tab and in the profile list, so you can tell them apart.",
                ),
                12f,
                pal.muted,
            ).apply { setPadding(dp(2), dp(6), 0, 0) },
        )
        refreshColours()
        term.addView(label(tr("Kekunci Backspace", "Backspace key")))
        backspaceMode = spinner(
            listOf(
                tr("Automatik (padam dalam borang 4GL, biasa di shell)", "Automatic (erase in 4GL forms, plain at the shell)"),
                tr("Padam aksara sentiasa (^H lalu ^X, Informix 4GL)", "Always erase (^H then ^X, Informix 4GL)"),
                tr("BS sahaja (^H)", "BS only (^H)"),
                "DEL (0x7F)",
            ),
            p?.backspaceMode ?: 0,
        )
        term.addView(boxed(backspaceMode), fieldParams())
        form.addView(term, cardParams())

        // ---- Printing
        form.addView(caption(tr("CETAKAN", "PRINTING")))
        val print = card()
        print.addView(label(tr("Bila server hantar cetakan", "When the server sends a print job")))
        printMode = spinner(printModeNames(), p?.printMode ?: 0)
        print.addView(boxed(printMode), fieldParams())
        form.addView(print, cardParams().apply { topMargin = 0 })

        root.addView(ScrollView(this).apply { addView(form) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- Bottom bar
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(pal.surface)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        bar.addView(button(tr("Batal", "Cancel"), BtnKind.TEXT) { finish() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(
            button(tr("Simpan", "Save"), BtnKind.PRIMARY) { save() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f).apply { leftMargin = dp(8) },
        )
        root.addView(bar)

        applyProtocol(p?.ssh == true, adjustPort = false)

        var firstSelection = true // Spinner fires once on startup; don't touch a remembered TERM name then
        emulation.setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (firstSelection) {
                    firstSelection = false
                    return
                }
                if (termName.text.toString().trim().lowercase() in defaultTermNames) {
                    termName.setText(defaultTermFor(pos))
                }
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        })

        setContentView(root)
    }

    /** A tappable field showing a colour swatch and the colour's name; opens the picker. */
    private fun colorRow(isText: Boolean): View {
        val swatch = android.widget.FrameLayout(this)
        val nameView = tv("", 15f, pal.text)
        if (isText) {
            fgSwatch = swatch
            fgName = nameView
        } else {
            bgSwatch = swatch
            bgName = nameView
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = withRipple(shape(pal.field, 12, pal.outline), 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            addView(swatch, LinearLayout.LayoutParams(dp(30), dp(30)).apply { rightMargin = dp(12) })
            addView(nameView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(tv("\u25BE", 14f, pal.muted))
            setOnClickListener {
                pickColor(
                    if (isText) tr("Warna teks", "Text colour") else tr("Warna latar", "Background colour"),
                    if (isText) fgColor else bgColor,
                    if (isText) bgColor else fgColor,
                    isText,
                ) { picked ->
                    if (isText) fgColor = picked else bgColor = picked
                    refreshColours()
                }
            }
        }
    }

    private fun refreshColours() {
        fun dot(box: android.widget.FrameLayout, color: Int) {
            box.removeAllViews()
            box.addView(swatch(color, 30))
        }
        dot(fgSwatch, fgColor)
        dot(bgSwatch, bgColor)
        fgName.text = colorName(fgColor)
        bgName.text = colorName(bgColor)
        colourPreview.setTextColor(fgColor)
        colourPreview.text = tr("Contoh teks 4GL  ABC 123", "Sample 4GL text  ABC 123") +
            if (contrastRatio(fgColor, bgColor) < 3.0) "\n" + tr("(sukar dibaca)", "(hard to read)") else ""
        colourPreview.background = android.graphics.drawable.GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), pal.outline)
        }
    }

    private fun label(text: String) = tv(text, 13f, pal.muted).apply { setPadding(dp(2), dp(12), 0, dp(6)) }

    private fun applyProtocol(useSsh: Boolean, adjustPort: Boolean) {
        sshCard.visibility = if (useSsh) View.VISIBLE else View.GONE
        if (adjustPort) {
            val current = port.text.toString()
            if (current == "23" || current == "22" || current.isEmpty()) port.setText(if (useSsh) "22" else "23")
        }
    }

    private fun save() {
        val hostText = host.text.toString().trim()
        if (hostText.isEmpty()) {
            host.error = tr("Wajib diisi", "Required")
            return
        }
        val useSsh = protocol.selected == 1
        val portNum = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: if (useSsh) 22 else 23
        val userText = user.text.toString().trim()
        if (useSsh && userText.isEmpty()) {
            user.error = tr("Wajib untuk SSH", "Required for SSH")
            return
        }
        val emu = emulation.selectedItemPosition
        val profile = Profile(
            id = editing?.id ?: UUID.randomUUID().toString(),
            name = name.text.toString().trim().ifEmpty { hostText },
            host = hostText,
            port = portNum,
            ssh = useSsh,
            user = userText,
            emulation = emu,
            term = termName.text.toString().trim().ifEmpty { defaultTermFor(emu) },
            size = size.selectedItemPosition,
            colour = editing?.colour ?: 1,
            fgColor = fgColor,
            bgColor = bgColor,
            legacy = legacy.isChecked,
            backspaceMode = backspaceMode.selectedItemPosition,
            printMode = printMode.selectedItemPosition,
        )
        store.save(profile)
        setResult(RESULT_OK)
        finish()
    }
}
