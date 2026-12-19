package com.wyseterm

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.wyseterm.core.TelnetTransport
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.Transport
import com.wyseterm.core.WyseEmulator
import java.io.File

/**
 * Home screen: the saved profiles. Tap one to open a session in a new tab, "+" to add a profile.
 * With the "pick" extra it is used from the terminal's "+" tab button and closes itself after connecting.
 */
class ProfileListActivity : Activity() {
    private lateinit var store: ProfileStore
    private lateinit var list: LinearLayout
    private lateinit var sessionsButton: Button
    private var pick = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileStore(this)
        pick = intent.getBooleanExtra("pick", false)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            TextView(this).apply {
                text = if (pick) "Sesi baharu" else "WyseTerm"
                textSize = 26f
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        header.addView(
            Button(this).apply {
                text = "+"
                textSize = 22f
                setAllCaps(false)
                setOnClickListener { startActivity(Intent(this@ProfileListActivity, ProfileEditActivity::class.java)) }
            },
        )
        root.addView(header)

        sessionsButton = Button(this).apply {
            setAllCaps(false)
            setOnClickListener { showTerminal() }
        }
        root.addView(sessionsButton)

        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        val open = SessionManager.tabs.size
        sessionsButton.visibility = if (open > 0 && !pick) android.view.View.VISIBLE else android.view.View.GONE
        sessionsButton.text = "Kembali ke sesi aktif ($open)"
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val profiles = store.all()
        if (profiles.isEmpty()) {
            list.addView(
                TextView(this).apply {
                    text = "Tiada profil lagi. Tekan + untuk menambah."
                    textSize = 16f
                    setPadding(0, dp(24), 0, 0)
                },
            )
            return
        }
        for (p in profiles) list.addView(row(p), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
    }

    private fun row(p: Profile): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFFF0F0F0.toInt())
            setPadding(dp(14), dp(10), dp(6), dp(10))
            setOnClickListener { connect(p) }
            setOnLongClickListener {
                showMenu(p)
                true
            }
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply { text = p.name; textSize = 18f })
        texts.addView(
            TextView(this).apply {
                text = "${p.host}:${p.port} \u00B7 ${if (p.ssh) "SSH" else "Telnet"} \u00B7 ${EMULATION_NAMES.getOrElse(p.emulation) { "?" }}"
                textSize = 12f
                setTextColor(0xFF666666.toInt())
            },
        )
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(
            Button(this).apply {
                text = "\u22EE"
                minWidth = 0
                minimumWidth = dp(40)
                setOnClickListener { showMenu(p) }
            },
        )
        return row
    }

    private fun showMenu(p: Profile) {
        AlertDialog.Builder(this)
            .setTitle(p.name)
            .setItems(arrayOf("Sambung", "Edit", "Duplikat", "Padam")) { _, which ->
                when (which) {
                    0 -> connect(p)
                    1 -> startActivity(Intent(this, ProfileEditActivity::class.java).putExtra("id", p.id))
                    2 -> {
                        store.save(p.copy(id = java.util.UUID.randomUUID().toString(), name = p.name + " (salinan)"))
                        refresh()
                    }
                    3 -> confirmDelete(p)
                }
            }
            .show()
    }

    private fun confirmDelete(p: Profile) {
        AlertDialog.Builder(this)
            .setMessage("Padam profil \"${p.name}\"? Sesi yang sedang terbuka tidak terjejas.")
            .setPositiveButton("Padam") { _, _ ->
                store.delete(p.id)
                refresh()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun connect(p: Profile) {
        if (!p.ssh) {
            open(p, "")
            return
        }
        val input = EditText(this).apply {
            hint = "Kata laluan"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("${p.user}@${p.host}")
            .setView(input)
            .setPositiveButton("Sambung") { _, _ -> open(p, input.text.toString()) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun open(p: Profile, password: String) {
        val (cols, rows) = SCREEN_SIZES[p.size.coerceIn(0, SCREEN_SIZES.lastIndex)]
        val mode = modeFor(p.emulation)
        val term = p.term.ifBlank { defaultTermFor(p.emulation) }
        val transport: Transport = if (p.ssh) {
            SshTransport(
                host = p.host,
                port = p.port,
                user = p.user,
                password = password,
                termType = term,
                cols = cols,
                rows = rows,
                legacyAlgorithms = p.legacy,
                knownHostsFile = File(filesDir, "known_hosts"),
            )
        } else {
            TelnetTransport(p.host, p.port, term, cols, rows)
        }
        val session = TerminalSession(transport, WyseEmulator(cols, rows, mode))
        SessionManager.open(
            p.name,
            ConnectionSettings(
                host = p.host,
                port = p.port,
                ssh = p.ssh,
                mode = mode,
                colorScheme = p.colour,
                backspaceMode = p.backspaceMode,
                legacySsh = p.legacy,
                printMode = p.printMode,
            ),
            session,
        )
        showTerminal()
        if (pick) finish()
    }

    private fun showTerminal() {
        startActivity(Intent(this, TerminalActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }
}
