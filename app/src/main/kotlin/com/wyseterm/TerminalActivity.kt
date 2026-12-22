package com.wyseterm

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ScrollView
import android.widget.Toast
import com.wyseterm.core.ByteDump
import com.wyseterm.core.WyseKeys
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TerminalActivity : BaseActivity() {
    private lateinit var term: TerminalView
    private lateinit var status: TextView
    private lateinit var tabStrip: LinearLayout
    private lateinit var reconnectBar: LinearLayout
    private lateinit var reconnectText: TextView
    private var ctrlButton: TextView? = null
    private var shiftButton: TextView? = null

    private val ui = Handler(Looper.getMainLooper())
    private fun bsName(mode: Int) = listOf("Auto", "4GL", "Shell", "DEL")[mode.coerceIn(0, 3)]

    private val refreshStatus = Runnable { updateStatus() }
    private var printBusy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        styleSystemBars(pal.surface)
        buildUi()
        term.onModifiersChanged = { updateModifierButtons() }
        term.onSend = { bytes -> SessionManager.currentTab()?.session?.send(bytes) }
    }

    override fun onResume() {
        super.onResume()
        if (SessionManager.tabs.isEmpty()) {
            finish()
            return
        }
        for (tab in SessionManager.tabs) attach(tab)
        selectTab(SessionManager.current)
        handlePrint()
    }

    override fun onPause() {
        for (tab in SessionManager.tabs) {
            tab.onScreen = null
            tab.onState = null
            tab.onBell = null
            tab.onPrint = null
        }
        ui.removeCallbacks(refreshStatus)
        super.onPause()
    }

    /** Connect a tab's events to this screen; only the visible tab redraws the terminal. */
    private fun attach(tab: Tab) {
        tab.onScreen = {
            if (tab === SessionManager.currentTab()) {
                term.postInvalidateOnAnimation()
                ui.removeCallbacks(refreshStatus)
                ui.postDelayed(refreshStatus, 150)
            }
        }
        tab.onState = {
            ui.post {
                rebuildTabs()
                updateStatus()
                term.postInvalidateOnAnimation()
            }
        }
        tab.onBell = { if (tab === SessionManager.currentTab()) term.flash() }
        tab.onPrint = { ui.post { handlePrint() } }
    }

    private fun selectTab(index: Int) {
        if (SessionManager.tabs.isEmpty()) {
            finish()
            return
        }
        SessionManager.current = index.coerceIn(0, SessionManager.tabs.lastIndex)
        val tab = SessionManager.currentTab() ?: return
        term.emulator = tab.session.emulator
        term.backspaceMode = tab.backspaceMode
        term.foreground = tab.settings.fgColor
        term.screenBg = tab.settings.bgColor
        rebuildTabs()
        updateStatus()
        term.postInvalidateOnAnimation()
        term.requestFocus()
        handlePrint()
    }

    private fun rebuildTabs() {
        tabStrip.removeAllViews()
        for ((i, tab) in SessionManager.tabs.withIndex()) {
            val active = i == SessionManager.current
            val fg = if (active) pal.onPrimary else pal.text
            val dot = when {
                tab.closed -> 0xFFFF5C5C.toInt()
                tab.stateCode == 1 -> 0xFF2EC27E.toInt()
                else -> 0xFFF5A524.toInt()
            }
            val text = SpannableStringBuilder()
            text.append("\u25CF ")
            text.setSpan(ForegroundColorSpan(dot), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val titleStart = text.length
            text.append(tab.title)
            if (active) text.setSpan(StyleSpan(Typeface.BOLD), titleStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val tagStart = text.length
            text.append("  " + tab.protocolName.uppercase())
            text.setSpan(RelativeSizeSpan(0.7f), tagStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(if (active) pal.onPrimary else pal.muted), tagStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

            val pill = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = withRipple(shape(if (active) pal.primary else pal.chip, 16), 16)
                setPadding(dp(12), 0, 0, 0)
                setOnClickListener { selectTab(i) }
            }
            // Colour chip: shows the profile's own text and background colours, to tell tabs apart.
            pill.addView(
                tv("Aa", 10f, tab.settings.fgColor, bold = true).apply {
                    gravity = Gravity.CENTER
                    typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        setColor(tab.settings.bgColor)
                        cornerRadius = dp(5).toFloat()
                        setStroke(dp(1), if (active) pal.onPrimary else pal.muted)
                    }
                },
                LinearLayout.LayoutParams(dp(26), dp(18)).apply { rightMargin = dp(6) },
            )
            pill.addView(TextView(this).apply {
                this.text = text
                textSize = 13f
                setTextColor(fg)
            })
            pill.addView(
                tv("\u2715", 14f, fg).apply {
                    gravity = Gravity.CENTER
                    setOnClickListener { closeTab(tab) }
                },
                LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT),
            )
            tabStrip.addView(
                pill,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply { rightMargin = dp(6) },
            )
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // Top bar: back to the profile list, connection state, and the main actions.
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.surface)
            setPadding(dp(4), 0, dp(8), 0)
        }
        bar.addView(
            tv("\u2190", 22f, pal.text).apply {
                gravity = Gravity.CENTER
                background = withRipple(shape(Color.TRANSPARENT, 22), 22)
                setOnClickListener { finish() }
            },
            LinearLayout.LayoutParams(dp(44), dp(44)),
        )
        status = tv("", 13f, pal.muted).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        bar.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(pill("\u2193 Get") { startActivity(Intent(this, GetFileActivity::class.java)) }, pillParams())
        bar.addView(pill("\u2191 Send") { startActivity(Intent(this, SendFileActivity::class.java)) }, pillParams())
        bar.addView(pill(tr("Kekunci", "Keyboard")) { term.requestFocus(); term.showKeyboard() }, pillParams())
        bar.addView(
            tv("\u22EE", 22f, pal.text).apply {
                gravity = Gravity.CENTER
                background = withRipple(shape(Color.TRANSPARENT, 22), 22)
                setOnClickListener { showMenu() }
            },
            LinearLayout.LayoutParams(dp(40), dp(44)),
        )
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        // Tab strip: one tab per open session, "+" opens the profile list to start another.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.surface)
            setPadding(dp(8), 0, dp(8), dp(6))
        }
        tabStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabRow.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabStrip)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        tabRow.addView(
            tv("+", 20f, pal.primary, bold = true).apply {
                gravity = Gravity.CENTER
                background = withRipple(shape(pal.primaryContainer, 16), 16)
                setOnClickListener { startActivity(Intent(this@TerminalActivity, ProfileListActivity::class.java).putExtra("pick", true)) }
            },
            LinearLayout.LayoutParams(dp(40), dp(32)),
        )
        root.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        reconnectText = tv("", 13f, pal.text).apply { maxLines = 2 }
        reconnectBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(if (pal.dark) 0xFF3A1F22.toInt() else 0xFFFDE8E8.toInt())
            setPadding(dp(14), dp(8), dp(10), dp(8))
            visibility = android.view.View.GONE
        }
        reconnectBar.addView(reconnectText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        reconnectBar.addView(
            button(tr("Sambung semula", "Reconnect"), BtnKind.PRIMARY) { reconnectCurrent() }.apply { minHeight = dp(36); minimumHeight = dp(36) },
        )
        root.addView(reconnectBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        term = TerminalView(this)
        root.addView(term, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(keyRow(specialKeys()))
        root.addView(keyRow(functionKeys()))
        setContentView(root)
        updateModifierButtons()
    }

    private fun pill(label: String, onClick: () -> Unit) = tv(label, 13f, pal.text, bold = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = withRipple(shape(pal.chip, 16), 16)
        setOnClickListener { onClick() }
    }

    private fun pillParams() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply { leftMargin = dp(6) }

    /** Less used actions live in the overflow menu. */
    private fun showMenu() {
        val tab = SessionManager.currentTab() ?: return
        val items = arrayOf(
            tr("Backspace: ", "Backspace: ") + bsName(tab.backspaceMode) + tr("  (ketik untuk tukar)", "  (tap to change)"),
            tr("Sambung semula", "Reconnect"),
            tr("Log diagnostik", "Diagnostic log"),
            tr("Tutup sesi ini", "Close this session"),
        )
        AlertDialog.Builder(this)
            .setTitle(tab.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        tab.backspaceMode = when (tab.backspaceMode) { 0 -> 1; 1 -> 2; else -> 0 }
                        term.backspaceMode = tab.backspaceMode
                        Toast.makeText(this, "Backspace: " + bsName(tab.backspaceMode), Toast.LENGTH_SHORT).show()
                        term.requestFocus()
                    }
                    1 -> reconnectCurrent()
                    2 -> showLog()
                    3 -> closeTab(tab)
                }
            }
            .show()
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
            Key("\u2191") { term.navKey(WyseKeys.UP, 1) },
            Key("\u2193") { term.navKey(WyseKeys.DOWN, -1) },
            raw("\u2190", WyseKeys.LEFT),
            raw("\u2192", WyseKeys.RIGHT),
            raw("Home", WyseKeys.HOME),
            Key("PgUp") { term.navKey(WyseKeys.PAGE_PREV, term.pageLines()) },
            Key("PgDn") { term.navKey(WyseKeys.PAGE_NEXT, -term.pageLines()) },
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
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        for (k in keys) {
            val b = tv(k.label, 13f, pal.text, bold = true).apply {
                gravity = Gravity.CENTER
                minWidth = dp(44)
                setPadding(dp(12), 0, dp(12), 0)
                background = withRipple(shape(pal.chip, 10), 10)
                setOnClickListener { k.action() }
            }
            if (k.label == "Ctrl") ctrlButton = b
            if (k.label == "Shift") shiftButton = b
            row.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)).apply { leftMargin = dp(3); rightMargin = dp(3) })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setBackgroundColor(pal.surface)
            addView(row)
        }
    }

    private fun updateModifierButtons() {
        ctrlButton?.let { styleToggle(it, term.ctrlArmed) }
        shiftButton?.let { styleToggle(it, term.shiftArmed) }
    }

    private fun styleToggle(b: TextView, on: Boolean) {
        b.background = withRipple(shape(if (on) pal.primary else pal.chip, 10), 10)
        b.setTextColor(if (on) pal.onPrimary else pal.text)
    }

    // ------------------------------------------------------------------ status / lifecycle

    private fun updateStatus() {
        val tab = SessionManager.currentTab() ?: return
        reconnectBar.visibility = if (tab.closed) android.view.View.VISIBLE else android.view.View.GONE
        reconnectText.text = tab.stateText()
        val message = tab.session.emulator.statusText()
        status.text = buildString {
            append(tab.protocolName).append(" \u00B7 ").append(tab.settings.host).append(" \u00B7 ").append(tab.stateText())
            if (message.isNotBlank()) append(" \u00B7 ").append(message.trim())
        }
    }

    private fun showLog() {
        val sess = SessionManager.currentTab()?.session ?: return
        val text = StringBuilder()
        val unknown = sess.emulator.unknownSequences()
        text.append(tr("Kod ESC tidak dikenali: ", "Unrecognised ESC codes: ")).append(if (unknown.isEmpty()) tr("tiada", "none") else unknown.joinToString(", ")).append("\n\n")
        text.append(tr("Bait terakhir dari server:\n", "Latest bytes from the server:\n")).append(ByteDump.describe(sess.recentOutput()))
        val body = TextView(this).apply {
            this.text = text.toString()
            textSize = 12f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        AlertDialog.Builder(this)
            .setTitle(tr("Log diagnostik", "Diagnostic log"))
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton(tr("Salin", "Copy")) { _, _ ->
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("WyseTerm log", text.toString()))
                Toast.makeText(this, tr("Disalin", "Copied"), Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(tr("Kosongkan", "Clear")) { _, _ -> sess.clearRecentOutput() }
            .setNegativeButton(tr("Tutup", "Close"), null)
            .show()
    }

    /** Ends a session. Leaving the screen with Back keeps every session running. */
    private fun closeTab(tab: Tab) {
        if (tab.closed || !tab.session.isOpen) {
            doClose(tab)
            return
        }
        AlertDialog.Builder(this)
            .setMessage(tr("Putuskan sambungan \"${tab.title}\"?", "Disconnect \"${tab.title}\"?"))
            .setPositiveButton(tr("Ya", "Yes")) { _, _ -> doClose(tab) }
            .setNegativeButton(tr("Tidak", "No"), null)
            .show()
    }

    /** Connects the visible session again. SSH asks for the password again; it is never stored. */
    private fun reconnectCurrent() {
        val tab = SessionManager.currentTab() ?: return
        if (!tab.settings.ssh) {
            doReconnect(tab, "")
            return
        }
        val input = EditText(this).apply {
            hint = tr("Kata laluan", "Password")
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        AlertDialog.Builder(this)
            .setTitle("${tab.profile.user}@${tab.settings.host}")
            .setView(input)
            .setPositiveButton(tr("Sambung", "Connect")) { _, _ -> doReconnect(tab, input.text.toString()) }
            .setNegativeButton(tr("Batal", "Cancel"), null)
            .show()
    }

    private fun doReconnect(tab: Tab, password: String) {
        SessionManager.reconnect(this, tab, password)
        attach(tab)
        selectTab(SessionManager.tabs.indexOf(tab))
    }

    // ------------------------------------------------------------------ printing

    /** Handles print jobs the host sent (ESC d # ... ^T) to the visible session, one at a time. */
    private fun handlePrint() {
        if (printBusy) return
        val tab = SessionManager.currentTab() ?: return
        val bytes = tab.nextPrintJob() ?: return
        val rendered = try {
            PrintSupport.render(bytes)
        } catch (e: Exception) {
            Toast.makeText(this, tr("Gagal menyediakan cetakan: ", "Could not prepare the print job: ") + e.message, Toast.LENGTH_LONG).show()
            return
        }
        printBusy = true
        val name = tr("Laporan", "Report") + " ${tab.title} " + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        when (tab.settings.printMode) {
            1 -> {
                sendToPrinter(name, rendered)
                endPrintStep()
            }
            2 -> {
                savePdf(name, rendered)
                endPrintStep()
            }
            else -> AlertDialog.Builder(this)
                .setTitle(tr("Cetakan diterima", "Print job received"))
                .setMessage(
                    tr(
                        "\"${tab.title}\" menghantar cetakan ${rendered.pages} muka surat.\n\n" +
                            "Cetak: pilih printer, atau pilih Simpan sebagai PDF dalam dialog cetak Android.\n" +
                            "Simpan PDF: terus simpan ke Download/WyseTerm.",
                        "\"${tab.title}\" sent a print job of ${rendered.pages} page(s).\n\n" +
                            "Print: choose a printer, or choose Save as PDF in the Android print dialog.\n" +
                            "Save PDF: save straight to Download/WyseTerm.",
                    ),
                )
                .setCancelable(false)
                .setPositiveButton(tr("Cetak", "Print")) { _, _ ->
                    sendToPrinter(name, rendered)
                    endPrintStep()
                }
                .setNeutralButton(tr("Simpan PDF", "Save PDF")) { _, _ ->
                    savePdf(name, rendered)
                    endPrintStep()
                }
                .setNegativeButton(tr("Buang", "Discard")) { _, _ -> endPrintStep() }
                .show()
        }
    }

    private fun endPrintStep() {
        printBusy = false
        handlePrint()
    }

    private fun sendToPrinter(name: String, rendered: PrintSupport.Rendered) {
        try {
            val pm = getSystemService(Context.PRINT_SERVICE) as PrintManager
            pm.print(
                name,
                PrintSupport.PdfAdapter(name, rendered),
                PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build(),
            )
        } catch (e: Exception) {
            Toast.makeText(this, tr("Gagal membuka dialog cetak: ", "Could not open the print dialog: ") + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun savePdf(name: String, rendered: PrintSupport.Rendered) {
        val saver = FileSaver(this)
        try {
            val saved = saver.create(null, "$name.pdf", "application/pdf")
            try {
                saved.out.use { it.write(rendered.pdf) }
            } catch (e: Exception) {
                saver.discard(saved)
                throw e
            }
            val finalName = saver.finish(saved)
            Toast.makeText(this, tr("PDF disimpan: ", "PDF saved: ") + "${saved.folderDescription}/$finalName", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, tr("Gagal menyimpan PDF: ", "Could not save the PDF: ") + e.message, Toast.LENGTH_LONG).show()
        }
    }

    private fun doClose(tab: Tab) {
        SessionManager.close(tab)
        if (SessionManager.tabs.isEmpty()) {
            finish()
        } else {
            for (t in SessionManager.tabs) attach(t)
            selectTab(SessionManager.current)
        }
    }

    override fun onDestroy() {
        ui.removeCallbacks(refreshStatus)
        super.onDestroy()
    }
}
