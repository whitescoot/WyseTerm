package com.wyseterm

import android.app.Activity
import android.content.Intent
import android.content.SharedPreferences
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
import com.wyseterm.core.TelnetTransport
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.Transport
import com.wyseterm.core.WyseEmulator
import com.wyseterm.core.WyseMode
import java.io.File

/** Connection form. Everything except the password is remembered between launches. */
class MainActivity : Activity() {
    private lateinit var prefs: SharedPreferences

    private lateinit var host: EditText
    private lateinit var port: EditText
    private lateinit var telnet: RadioButton
    private lateinit var ssh: RadioButton
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var emulation: Spinner
    private lateinit var termName: EditText
    private lateinit var size: Spinner
    private lateinit var colour: Spinner
    private lateinit var legacy: CheckBox
    private lateinit var backspaceMode: Spinner
    private lateinit var sshOnly: List<View>

    private val sizes = listOf(80 to 24, 132 to 24, 80 to 25, 132 to 25)
    private val emulations = listOf("Wyse 60", "Wyse 50", "Wyse 50 (cookie)")
    private val defaultTermNames = setOf("wyse60", "wyse50", "wy60", "wy50", "wyse50-mc", "wy50-mc")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("wyseterm", MODE_PRIVATE)

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        form.addView(
            TextView(this).apply {
                text = "WyseTerm"
                textSize = 26f
            },
        )
        form.addView(label("Hos / alamat IP"))
        host = edit("contoh: 192.168.1.10", prefs.getString("host", "") ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        form.addView(host)

        form.addView(label("Protokol"))
        val protocol = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        telnet = RadioButton(this).apply { text = "Telnet"; id = View.generateViewId() }
        ssh = RadioButton(this).apply { text = "SSH"; id = View.generateViewId() }
        protocol.addView(telnet)
        protocol.addView(ssh)
        form.addView(protocol)

        form.addView(label("Port"))
        port = edit("", prefs.getString("port", "23") ?: "23", InputType.TYPE_CLASS_NUMBER)
        form.addView(port)

        val userLabel = label("Nama pengguna (SSH)")
        user = edit("", prefs.getString("user", "") ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val passLabel = label("Kata laluan (SSH)")
        password = edit("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        legacy = CheckBox(this).apply {
            text = "Algoritma SSH lama (untuk server lama)"
            isChecked = prefs.getBoolean("legacy", false)
        }
        sshOnly = listOf(userLabel, user, passLabel, password, legacy)
        for (v in sshOnly) form.addView(v)

        form.addView(label("Emulasi"))
        emulation = spinner(emulations, prefs.getInt("emulation", 0))
        form.addView(emulation)

        form.addView(label("Nama terminal (TERM / jenis terminal telnet)"))
        termName = edit("wyse60", prefs.getString("term", "wyse60") ?: "wyse60", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        form.addView(termName)

        form.addView(label("Saiz skrin"))
        size = spinner(sizes.map { "${it.first} x ${it.second}" }, prefs.getInt("size", 0))
        form.addView(size)

        form.addView(label("Warna teks"))
        colour = spinner(COLOR_NAMES.toList(), prefs.getInt("colour", 1))
        form.addView(colour)

        form.addView(label("Kekunci Backspace"))
        backspaceMode = spinner(
            listOf(
                "Automatik (padam dalam borang 4GL, biasa di shell)",
                "Padam aksara sentiasa (^H lalu ^X, Informix 4GL)",
                "BS sahaja (^H)",
                "DEL (0x7F)",
            ),
            prefs.getInt("bsmode2", 0),
        )
        form.addView(backspaceMode)

        val connect = Button(this).apply {
            text = "Sambung"
            setOnClickListener { connect() }
        }
        form.addView(connect, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })

        // Reactions
        val wasSsh = prefs.getBoolean("ssh", false)
        protocol.setOnCheckedChangeListener { _, checkedId ->
            val useSsh = checkedId == ssh.id
            val current = port.text.toString()
            if (current == "23" || current == "22" || current.isEmpty()) port.setText(if (useSsh) "22" else "23")
            for (v in sshOnly) v.visibility = if (useSsh) View.VISIBLE else View.GONE
        }
        (if (wasSsh) ssh else telnet).isChecked = true

        var firstSelection = true // Spinner fires once on startup; don't touch a remembered TERM name then
        emulation.setOnItemSelectedListener(object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (firstSelection) {
                    firstSelection = false
                    return
                }
                if (termName.text.toString().trim().lowercase() in defaultTermNames) {
                    termName.setText(if (pos == 0) "wyse60" else if (pos == 1) "wyse50" else "wyse50-mc")
                }
            }

            override fun onNothingSelected(p: android.widget.AdapterView<*>?) {}
        })

        setContentView(ScrollView(this).apply { addView(form) })
    }

    private fun connect() {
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
        val (cols, rows) = sizes[size.selectedItemPosition]
        val mode = when (emulation.selectedItemPosition) {
            0 -> WyseMode.WYSE60
            1 -> WyseMode.WYSE50
            else -> WyseMode.WYSE50_COOKIE
        }
        val term = termName.text.toString().trim().ifEmpty { if (mode == WyseMode.WYSE60) "wyse60" else "wyse50" }

        prefs.edit()
            .putString("host", hostText)
            .putString("port", portNum.toString())
            .putBoolean("ssh", useSsh)
            .putString("user", userText)
            .putInt("emulation", emulation.selectedItemPosition)
            .putString("term", term)
            .putInt("size", size.selectedItemPosition)
            .putInt("colour", colour.selectedItemPosition)
            .putBoolean("legacy", legacy.isChecked)
            .putInt("bsmode2", backspaceMode.selectedItemPosition)
            .apply()

        val transport: Transport = if (useSsh) {
            SshTransport(
                host = hostText,
                port = portNum,
                user = userText,
                password = password.text.toString(),
                termType = term,
                cols = cols,
                rows = rows,
                legacyAlgorithms = legacy.isChecked,
                knownHostsFile = File(filesDir, "known_hosts"),
            )
        } else {
            TelnetTransport(hostText, portNum, term, cols, rows)
        }

        val session = TerminalSession(transport, WyseEmulator(cols, rows, mode))
        SessionHolder.set(
            session,
            ConnectionSettings(
                host = hostText,
                port = portNum,
                ssh = useSsh,
                mode = mode,
                colorScheme = colour.selectedItemPosition,
                backspaceMode = backspaceMode.selectedItemPosition,
                legacySsh = legacy.isChecked,
            ),
        )
        password.setText("")
        startActivity(Intent(this, TerminalActivity::class.java))
    }

    private fun label(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setPadding(0, dp(12), 0, 0)
    }

    private fun edit(hint: String, value: String, type: Int) = EditText(this).apply {
        this.hint = hint
        setText(value)
        inputType = type // (no setSingleLine(): it would reveal the password field's text)
    }

    private fun spinner(items: List<String>, selected: Int) = Spinner(this).apply {
        adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, items)
        setSelection(selected.coerceIn(0, items.lastIndex))
    }
}
