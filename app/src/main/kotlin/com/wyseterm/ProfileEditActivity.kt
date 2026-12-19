package com.wyseterm

import android.app.Activity
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.util.UUID

/** Create or edit one saved profile. Pass the profile's id as the "id" extra to edit it. */
class ProfileEditActivity : Activity() {
    private lateinit var store: ProfileStore
    private var editing: Profile? = null

    private lateinit var name: EditText
    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var telnet: RadioButton
    private lateinit var ssh: RadioButton
    private lateinit var user: EditText
    private lateinit var emulation: Spinner
    private lateinit var termName: EditText
    private lateinit var size: Spinner
    private lateinit var colour: Spinner
    private lateinit var legacy: CheckBox
    private lateinit var backspaceMode: Spinner
    private lateinit var printMode: Spinner
    private lateinit var sshOnly: List<View>

    private val defaultTermNames = setOf("wyse60", "wyse50", "wy60", "wy50", "wyse50-mc", "wy50-mc")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileStore(this)
        editing = intent.getStringExtra("id")?.let { store.find(it) }
        val p = editing

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        form.addView(
            TextView(this).apply {
                text = if (p == null) "Profil baharu" else "Sunting profil"
                textSize = 26f
            },
        )

        form.addView(label("Nama profil"))
        name = edit("contoh: Sistem Kewangan", p?.name ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS)
        form.addView(name)

        form.addView(label("Hos / alamat IP"))
        host = edit("contoh: 192.168.1.10", p?.host ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        form.addView(host)

        form.addView(label("Protokol"))
        val protocol = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        telnet = RadioButton(this).apply { text = "Telnet"; id = View.generateViewId() }
        ssh = RadioButton(this).apply { text = "SSH"; id = View.generateViewId() }
        protocol.addView(telnet)
        protocol.addView(ssh)
        form.addView(protocol)

        form.addView(label("Port"))
        port = edit("", (p?.port ?: 23).toString(), InputType.TYPE_CLASS_NUMBER)
        form.addView(port)

        val userLabel = label("Nama pengguna (SSH). Kata laluan ditanya setiap kali menyambung.")
        user = edit("", p?.user ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        legacy = CheckBox(this).apply {
            text = "Algoritma SSH lama (untuk server lama)"
            isChecked = p?.legacy ?: false
        }
        sshOnly = listOf(userLabel, user, legacy)
        for (v in sshOnly) form.addView(v)

        form.addView(label("Emulasi"))
        emulation = spinner(EMULATION_NAMES, p?.emulation ?: 1)
        form.addView(emulation)

        form.addView(label("Nama terminal (TERM / jenis terminal telnet)"))
        val startEmulation = p?.emulation ?: 1
        termName = edit(
            defaultTermFor(startEmulation),
            p?.term?.ifBlank { defaultTermFor(startEmulation) } ?: defaultTermFor(startEmulation),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        )
        form.addView(termName)

        form.addView(label("Saiz skrin"))
        size = spinner(SCREEN_SIZES.map { "${it.first} x ${it.second}" }, p?.size ?: 0)
        form.addView(size)

        form.addView(label("Warna teks"))
        colour = spinner(COLOR_NAMES.toList(), p?.colour ?: 1)
        form.addView(colour)

        form.addView(label("Kekunci Backspace"))
        backspaceMode = spinner(
            listOf(
                "Automatik (padam dalam borang 4GL, biasa di shell)",
                "Padam aksara sentiasa (^H lalu ^X, Informix 4GL)",
                "BS sahaja (^H)",
                "DEL (0x7F)",
            ),
            p?.backspaceMode ?: 0,
        )
        form.addView(backspaceMode)

        form.addView(label("Bila server hantar cetakan"))
        printMode = spinner(PRINT_MODE_NAMES, p?.printMode ?: 0)
        form.addView(printMode)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buttons.addView(
            Button(this).apply {
                text = "Batal"
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        buttons.addView(
            Button(this).apply {
                text = "Simpan"
                setOnClickListener { save() }
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        form.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        protocol.setOnCheckedChangeListener { _, checkedId ->
            val useSsh = checkedId == ssh.id
            val current = port.text.toString()
            if (current == "23" || current == "22" || current.isEmpty()) port.setText(if (useSsh) "22" else "23")
            for (v in sshOnly) v.visibility = if (useSsh) View.VISIBLE else View.GONE
        }
        (if (p?.ssh == true) ssh else telnet).isChecked = true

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

        setContentView(ScrollView(this).apply { addView(form) })
    }

    private fun save() {
        val hostText = host.text.toString().trim()
        if (hostText.isEmpty()) {
            host.error = "Wajib diisi"
            return
        }
        val useSsh = ssh.isChecked
        val portNum = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: if (useSsh) 22 else 23
        val userText = user.text.toString().trim()
        if (useSsh && userText.isEmpty()) {
            user.error = "Wajib untuk SSH"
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
            colour = colour.selectedItemPosition,
            legacy = legacy.isChecked,
            backspaceMode = backspaceMode.selectedItemPosition,
            printMode = printMode.selectedItemPosition,
        )
        store.save(profile)
        setResult(RESULT_OK)
        finish()
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setPadding(0, dp(12), 0, 0)
    }

    private fun edit(hint: String, value: String, type: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type
    }

    private fun spinner(items: List<String>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@ProfileEditActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceIn(0, items.lastIndex))
    }
}
