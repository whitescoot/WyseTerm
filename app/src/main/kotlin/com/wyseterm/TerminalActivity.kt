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
import android.print.PrintAttributes
import android.print.PrintManager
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
import com.wyseterm.core.WyseKeys
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TerminalActivity : Activity() {
    private lateinit var term: TerminalView
    private lateinit var status: TextView
    private lateinit var bsButton: Button
    private lateinit var tabStrip: LinearLayout
    private var ctrlButton: Button? = null
    private var shiftButton: Button? = null

    private val ui = Handler(Looper.getMainLooper())
    private val bsLabels = arrayOf("BS: Auto", "BS: 4GL", "BS: Shell", "BS: DEL")

    private val refreshStatus = Runnable { updateStatus() }
    private var printBusy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        term.foreground = COLOR_VALUES[tab.settings.colorScheme.coerceIn(0, COLOR_VALUES.lastIndex)]
        bsButton.text = bsLabels[tab.backspaceMode.coerceIn(0, 3)]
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
            val label = TextView(this).apply {
                text = if (tab.closed) tab.title + " \u2715" else tab.title
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setTextColor(if (active) Color.WHITE else 0xFF999999.toInt())
                setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                setBackgroundColor(if (active) 0xFF404040.toInt() else 0xFF202020.toInt())
                setOnClickListener { selectTab(i) }
            }
            tabStrip.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply { rightMargin = dp(2) })
        }
    }

    private fun buildUi() {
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
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        bar.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bsButton = smallButton(bsLabels[0]) { }
        bsButton.setOnClickListener {
            val tab = SessionManager.currentTab() ?: return@setOnClickListener
            tab.backspaceMode = when (tab.backspaceMode) { 0 -> 1; 1 -> 2; else -> 0 }
            term.backspaceMode = tab.backspaceMode
            bsButton.text = bsLabels[tab.backspaceMode]
            term.requestFocus()
        }
        bar.addView(bsButton)
        bar.addView(smallButton("Get File") { startActivity(Intent(this, GetFileActivity::class.java)) })
        bar.addView(smallButton("Kekunci") { term.requestFocus(); term.showKeyboard() })
        bar.addView(smallButton("Log") { showLog() })
        bar.addView(smallButton("Tutup") { closeCurrentTab() })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))

        // Tab strip: one tab per open session, "+" opens the profile list to start another.
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF101010.toInt())
        }
        tabStrip = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabRow.addView(
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(tabStrip)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
        )
        tabRow.addView(
            smallButton("+") {
                startActivity(Intent(this, ProfileListActivity::class.java).putExtra("pick", true))
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        root.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)))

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
        val tab = SessionManager.currentTab() ?: return
        val message = tab.session.emulator.statusText()
        status.text = buildString {
            append(tab.settings.host).append(" \u00B7 ").append(tab.state)
            if (message.isNotBlank()) append(" \u00B7 ").append(message.trim())
        }
    }

    private fun showLog() {
        val sess = SessionManager.currentTab()?.session ?: return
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

    /** Ends the visible session. Leaving the screen with Back keeps every session running. */
    private fun closeCurrentTab() {
        val tab = SessionManager.currentTab() ?: return
        if (tab.closed || !tab.session.isOpen) {
            doClose(tab)
            return
        }
        AlertDialog.Builder(this)
            .setMessage("Putuskan sambungan \"${tab.title}\"?")
            .setPositiveButton("Ya") { _, _ -> doClose(tab) }
            .setNegativeButton("Tidak", null)
            .show()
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
            Toast.makeText(this, "Gagal menyediakan cetakan: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }
        printBusy = true
        val name = "Laporan ${tab.title} " + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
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
                .setTitle("Cetakan diterima")
                .setMessage(
                    "\"${tab.title}\" menghantar cetakan ${rendered.pages} muka surat.\n\n" +
                        "Cetak: pilih printer, atau pilih Simpan sebagai PDF dalam dialog cetak Android.\n" +
                        "Simpan PDF: terus simpan ke Download/WyseTerm.",
                )
                .setCancelable(false)
                .setPositiveButton("Cetak") { _, _ ->
                    sendToPrinter(name, rendered)
                    endPrintStep()
                }
                .setNeutralButton("Simpan PDF") { _, _ ->
                    savePdf(name, rendered)
                    endPrintStep()
                }
                .setNegativeButton("Buang") { _, _ -> endPrintStep() }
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
            Toast.makeText(this, "Gagal membuka dialog cetak: ${e.message}", Toast.LENGTH_LONG).show()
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
            Toast.makeText(this, "PDF disimpan: ${saved.folderDescription}/$finalName", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyimpan PDF: ${e.message}", Toast.LENGTH_LONG).show()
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
