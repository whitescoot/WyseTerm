package com.wyseterm

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import com.wyseterm.core.ByteDump
import com.wyseterm.core.TerminalSession
import com.wyseterm.core.WyseKeys

class TerminalActivity : Activity() {
    private lateinit var term: TerminalView
    private lateinit var status: TextView
    private var ctrlButton: Button? = null
    private var shiftButton: Button? = null

    private val ui = Handler(Looper.getMainLooper())
    private var session: TerminalSession? = null
    private var settings: ConnectionSettings? = null
    private var state = "Menyambung..."

    private val refreshStatus = Runnable { updateStatus() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val s = SessionHolder.session
        val cfg = SessionHolder.settings
        if (s == null || cfg == null) {
            finish()
            return
        }
        session = s
        settings = cfg

        buildUi(cfg)

        term.emulator = s.emulator
        term.backspaceMode = cfg.backspaceMode
        term.foreground = COLOR_VALUES[cfg.colorScheme.coerceIn(0, COLOR_VALUES.lastIndex)]
        term.onSend = { bytes -> s.send(bytes) }
        term.onModifiersChanged = { updateModifierButtons() }

        s.emulator.onBell = { term.flash() }
        s.onUpdate = {
            term.postInvalidateOnAnimation()
            ui.removeCallbacks(refreshStatus)
            ui.postDelayed(refreshStatus, 150)
        }
        s.onConnected = {
            ui.post {
                state = "Bersambung"
                updateStatus()
            }
        }
        s.onClosed = { error ->
            ui.post {
                state = if (error == null) "Sambungan ditutup" else "Ralat: $error"
                updateStatus()
                term.postInvalidateOnAnimation()
            }
        }

        updateStatus()
        if (!SessionHolder.started) {
            SessionHolder.started = true
            s.start()
        }
        term.requestFocus()
    }

    private fun buildUi(cfg: ConnectionSettings) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // Top bar: connection state + keyboard / close buttons.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF202020.toInt())
            setPadding(dp(8), 0, dp(4), 0)
        }
        status = TextView(this).apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 13f
            maxLines = 1
        }
        bar.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val bsLabels = arrayOf("BS: Auto", "BS: 4GL", "BS: Shell", "BS: DEL")
        val bsButton = smallButton(bsLabels[cfg.backspaceMode.coerceIn(0, 3)]) { }
        bsButton.setOnClickListener {
            term.backspaceMode = when (term.backspaceMode) { 0 -> 1; 1 -> 2; else -> 0 }
            bsButton.text = bsLabels[term.backspaceMode]
            term.requestFocus()
        }
        bar.addView(bsButton)
        bar.addView(smallButton("Get File") { startActivity(Intent(this, GetFileActivity::class.java)) })
        bar.addView(smallButton("Kekunci") { term.requestFocus(); term.showKeyboard() })
        bar.addView(smallButton("Log") { showLog() })
        bar.addView(smallButton("Tutup") { confirmClose() })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        term = TerminalView(this)
        root.addView(term, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(keyRow(specialKeys()))
        root.addView(keyRow(functionKeys()))
        setContentView(root)
        updateModifierButtons()
    }

    // ------------------------------------------------------------------ key bars

    private class Key(val label: String, val action: () -> Unit)

    private fun specialKeys(): List<Key> {
        fun raw(label: String, bytes: ByteArray) = Key(label) { term.onSend?.invoke(bytes) }
        return listOf(
            raw("Esc", WyseKeys.ESCAPE),
            raw("Tab", WyseKeys.TAB),
            raw("BackTab", WyseKeys.BACK_TAB),
            Key("Ctrl") {
                term.ctrlArmed = !term.ctrlArmed
                updateModifierButtons()
            },
            Key("Shift") {
                term.shiftArmed = !term.shiftArmed
                updateModifierButtons()
            },
            raw("\u2191", WyseKeys.UP),
            raw("\u2193", WyseKeys.DOWN),
            raw("\u2190", WyseKeys.LEFT),
            raw("\u2192", WyseKeys.RIGHT),
            raw("Home", WyseKeys.HOME),
            raw("PgUp", WyseKeys.PAGE_PREV),
            raw("PgDn", WyseKeys.PAGE_NEXT),
            raw("Ins", WyseKeys.INSERT),
            raw("Del", WyseKeys.DELETE_CHAR),
            raw("InsLn", WyseKeys.INSERT_LINE),
            raw("DelLn", WyseKeys.DELETE_LINE),
            raw("ClrLn", WyseKeys.CLEAR_LINE),
            raw("ClrScr", WyseKeys.CLEAR_SCREEN),
            raw("Enter", WyseKeys.ENTER),
        )
    }

    private fun functionKeys(): List<Key> = (1..16).map { n -> Key("F$n") { term.sendFunctionKey(n) } }

    private fun keyRow(keys: List<Key>): HorizontalScrollView {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (k in keys) {
            val b = Button(this).apply {
                text = k.label
                setAllCaps(false)
                minWidth = 0
                minimumWidth = dp(44)
                minHeight = 0
                minimumHeight = dp(40)
                setPadding(dp(10), 0, dp(10), 0)
                textSize = 13f
                setOnClickListener { k.action() }
            }
            if (k.label == "Ctrl") ctrlButton = b
            if (k.label == "Shift") shiftButton = b
            row.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setAllCaps(false)
        minWidth = 0
        minimumWidth = 0
        textSize = 12f
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { onClick() }
    }

    private fun updateModifierButtons() {
        ctrlButton?.let { styleToggle(it, term.ctrlArmed) }
        shiftButton?.let { styleToggle(it, term.shiftArmed) }
    }

    private fun styleToggle(b: Button, on: Boolean) {
        b.setTextColor(if (on) 0xFFFF6D00.toInt() else Color.BLACK)
        b.setTypeface(null, if (on) Typeface.BOLD else Typeface.NORMAL)
    }

    // ------------------------------------------------------------------ status / lifecycle

    private fun updateStatus() {
        val host = settings?.host ?: ""
        val message = session?.emulator?.statusText().orEmpty()
        status.text = buildString {
            append(host).append(" \u00B7 ").append(state)
            if (message.isNotBlank()) append(" \u00B7 ").append(message.trim())
        }
    }

    private fun showLog() {
        val sess = session ?: return
        val text = StringBuilder()
        val unknown = sess.emulator.unknownSequences()
        text.append("Kod ESC tidak dikenali: ").append(if (unknown.isEmpty()) "tiada" else unknown.joinToString(", ")).append("\n\n")
        text.append("Bait terakhir dari server:\n").append(ByteDump.describe(sess.recentOutput()))
        val body = TextView(this).apply {
            this.text = text.toString()
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle("Log diagnostik")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Salin") { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("WyseTerm log", text.toString()))
                Toast.makeText(this, "Disalin", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Kosongkan") { _, _ -> sess.clearRecentOutput() }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun confirmClose() {
        if (session?.isOpen != true) {
            finish()
            return
        }
        AlertDialog.Builder(this)
            .setMessage("Putuskan sambungan?")
            .setPositiveButton("Ya") { _, _ -> finish() }
            .setNegativeButton("Tidak", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        confirmClose()
    }

    override fun onDestroy() {
        ui.removeCallbacks(refreshStatus)
        if (isFinishing) {
            session?.let {
                it.onUpdate = null
                it.onConnected = null
                it.onClosed = null
                it.emulator.onBell = null
            }
            SessionHolder.clear()
        }
        super.onDestroy()
    }
}
