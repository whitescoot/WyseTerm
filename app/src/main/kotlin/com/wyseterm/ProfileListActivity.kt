package com.wyseterm

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.wyseterm.core.TelnetTransport
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.Transport
import com.wyseterm.core.WyseEmulator
import java.io.File
import java.util.UUID

/**
 * Home screen: the saved profiles. Tap one to open a session in a new tab, "+" to add a profile.
 * With the "pick" extra it is used from the terminal's "+" tab button and closes itself after connecting.
 */
class ProfileListActivity : BaseActivity() {
    private lateinit var store: ProfileStore
    private lateinit var list: LinearLayout
    private lateinit var sessionsCard: LinearLayout
    private lateinit var sessionsText: TextView
    private var pick = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProfileStore(this)
        pick = intent.getBooleanExtra("pick", false)

        val frame = FrameLayout(this).apply { setBackgroundColor(pal.bg) }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val settingsButton = tv("\u2699", 22f, pal.muted).apply {
            gravity = Gravity.CENTER
            background = withRipple(shape(Color.TRANSPARENT, 24), 24)
            setOnClickListener { startActivity(Intent(this@ProfileListActivity, AppSettingsActivity::class.java)) }
        }
        content.addView(
            if (pick) {
                appBar(tr("Sesi baharu", "New session"), showBack = true)
            } else {
                appBar("WyseTerm", false, settingsButton.also { it.layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)) })
            },
        )

        sessionsText = tv("", 14f, pal.onPrimaryContainer, bold = true)
        sessionsCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = withRipple(shape(pal.primaryContainer, 16), 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showTerminal() }
            addView(sessionsText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(tv(tr("Kembali \u203A", "Resume \u203A"), 14f, pal.onPrimaryContainer, bold = true))
        }
        content.addView(
            sessionsCard,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(16)
                rightMargin = dp(16)
                topMargin = dp(4)
            },
        )

        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(96))
        }
        content.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        frame.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val fab = tv("+", 30f, pal.onPrimary).apply {
            gravity = Gravity.CENTER
            background = withRipple(oval(pal.primary), 28)
            elevation = dp(6).toFloat()
            setOnClickListener { startActivity(Intent(this@ProfileListActivity, ProfileEditActivity::class.java)) }
        }
        frame.addView(
            fab,
            FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                rightMargin = dp(20)
                bottomMargin = dp(24)
            },
        )
        setContentView(frame)
    }

    private fun oval(color: Int) = android.graphics.drawable.GradientDrawable().apply {
        shape = android.graphics.drawable.GradientDrawable.OVAL
        setColor(color)
    }

    override fun onResume() {
        super.onResume()
        val open = SessionManager.tabs.size
        sessionsCard.visibility = if (open > 0 && !pick) View.VISIBLE else View.GONE
        sessionsText.text = tr("$open sesi aktif", if (open == 1) "1 active session" else "$open active sessions")
        refresh()
    }

    private fun refresh() {
        list.removeAllViews()
        val profiles = store.all()
        if (profiles.isEmpty()) {
            list.addView(emptyState())
            return
        }
        for (p in profiles) {
            list.addView(
                row(p),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) },
            )
        }
    }

    private fun emptyState(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(24), dp(72), dp(24), 0)
        addView(tv(">_", 44f, pal.primary, bold = true).apply { typeface = android.graphics.Typeface.MONOSPACE })
        addView(tv(tr("Belum ada profil", "No profiles yet"), 20f, pal.text, bold = true).apply { setPadding(0, dp(12), 0, 0) })
        addView(
            tv(
                tr("Tambah sambungan ke server Wyse anda untuk bermula.", "Add a connection to your Wyse server to get started."),
                14f,
                pal.muted,
            ).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(20))
            },
        )
        addView(button(tr("Tambah profil", "Add profile"), BtnKind.PRIMARY) { startActivity(Intent(this@ProfileListActivity, ProfileEditActivity::class.java)) })
    }

    private fun row(p: Profile): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = withRipple(shape(pal.surface, 16, pal.outline), 16)
            setPadding(dp(14), dp(12), dp(6), dp(12))
            setOnClickListener { connect(p) }
            setOnLongClickListener {
                showMenu(p)
                true
            }
        }
        val initial = p.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
        card.addView(
            tv(initial, 18f, pal.onPrimaryContainer, bold = true).apply {
                gravity = Gravity.CENTER
                background = oval(pal.primaryContainer)
            },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(14) },
        )
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(tv(p.name, 16f, pal.text, bold = true).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        texts.addView(tv("${p.host}:${p.port}", 13f, pal.muted).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        texts.addView(
            tv("${if (p.ssh) "SSH" else "Telnet"} \u00B7 ${EMULATION_NAMES.getOrElse(p.emulation) { "?" }}", 12f, pal.primary, bold = true)
                .apply { setPadding(0, dp(2), 0, 0) },
        )
        card.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(
            tv("\u22EE", 22f, pal.muted).apply {
                gravity = Gravity.CENTER
                background = withRipple(shape(Color.TRANSPARENT, 22), 22)
                setOnClickListener { showMenu(p) }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        return card
    }

    private fun showMenu(p: Profile) {
        AlertDialog.Builder(this)
            .setTitle(p.name)
            .setItems(arrayOf(tr("Sambung", "Connect"), tr("Sunting", "Edit"), tr("Duplikat", "Duplicate"), tr("Padam", "Delete"))) { _, which ->
                when (which) {
                    0 -> connect(p)
                    1 -> startActivity(Intent(this, ProfileEditActivity::class.java).putExtra("id", p.id))
                    2 -> {
                        store.save(p.copy(id = UUID.randomUUID().toString(), name = p.name + tr(" (salinan)", " (copy)")))
                        refresh()
                    }
                    3 -> confirmDelete(p)
                }
            }
            .show()
    }

    private fun confirmDelete(p: Profile) {
        AlertDialog.Builder(this)
            .setMessage(tr("Padam profil \"${p.name}\"? Sesi yang sedang terbuka tidak terjejas.", "Delete profile \"${p.name}\"? Sessions that are already open are not affected."))
            .setPositiveButton(tr("Padam", "Delete")) { _, _ ->
                store.delete(p.id)
                refresh()
            }
            .setNegativeButton(tr("Batal", "Cancel"), null)
            .show()
    }

    private fun connect(p: Profile) {
        if (!p.ssh) {
            open(p, "")
            return
        }
        val input = EditText(this).apply {
            hint = tr("Kata laluan", "Password")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("${p.user}@${p.host}")
            .setView(input)
            .setPositiveButton(tr("Sambung", "Connect")) { _, _ -> open(p, input.text.toString()) }
            .setNegativeButton(tr("Batal", "Cancel"), null)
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
