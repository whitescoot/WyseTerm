package com.wyseterm

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.wyseterm.core.FtpClient
import com.wyseterm.core.FtpException
import com.wyseterm.core.TransferCancelledException
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** "Get File": downloads a report from the server over FTP or SFTP and saves it on this device. */
class GetFileActivity : BaseActivity() {
    private val prefs by lazy { getSharedPreferences("wyseterm", MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var protocol: Spinner
    private lateinit var host: AutoCompleteTextView
    private lateinit var useCurrentHost: CheckBox
    private lateinit var port: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var source: AutoCompleteTextView
    private lateinit var saveName: EditText
    private lateinit var folderText: TextView
    private lateinit var typeSeg: Segmented
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var getButton: Button
    private lateinit var closeButton: Button
    private lateinit var openButton: Button
    private lateinit var inputs: List<View>

    private var treeUri: Uri? = null
    private var lastAutoName = ""
    private var openUri: Uri? = null
    private var openMime = "*/*"
    private var currentHost: String = ""
    private var legacySsh = false

    private var ftp: FtpClient? = null
    private var sftp: SftpFetcher? = null

    @Volatile
    private var running = false
    private var lastProgressPost = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = SessionManager.currentTab()?.settings
        currentHost = cfg?.host ?: ""
        legacySsh = cfg?.legacySsh ?: false
        treeUri = restoreTreeUri()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(appBar("Get File", showBack = true))
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }

        // ---- Server
        form.addView(caption(tr("SERVER", "SERVER")))
        val serverCard = card()
        serverCard.addView(label(tr("Protokol pemindahan fail", "File transfer protocol")))
        protocol = spinner(listOf("FTP", tr("SFTP (melalui SSH)", "SFTP (over SSH)")), prefs.getInt("gf_proto", 0).coerceIn(0, 1))
        serverCard.addView(boxed(protocol), fieldParams())
        val ftpWarning = tv(
            tr(
                "FTP tidak disulitkan: nama pengguna dan kata laluan dihantar sebagai teks biasa. Guna SFTP jika server menyokong SSH.",
                "FTP is not encrypted: the username and password are sent as plain text. Use SFTP if the server supports SSH.",
            ),
            12f,
            0xFFB26A00.toInt(),
        ).apply { setPadding(dp(2), dp(8), 0, 0) }
        serverCard.addView(ftpWarning)

        serverCard.addView(label(tr("Nama hos jauh", "Remote host name")))
        host = autoComplete(tr("contoh: server.example.com", "e.g. server.example.com"), "", history("gf_hosts"))
        serverCard.addView(host, fieldParams())
        useCurrentHost = CheckBox(this).apply {
            text = tr("Guna hos semasa", "Use current host") + if (currentHost.isNotEmpty()) " ($currentHost)" else ""
            setTextColor(pal.text)
            isEnabled = currentHost.isNotEmpty()
            isChecked = currentHost.isNotEmpty() && prefs.getBoolean("gf_usecurrent", true)
        }
        serverCard.addView(useCurrentHost)

        serverCard.addView(label("Port"))
        port = input("", prefs.getString("gf_port", null) ?: "21", InputType.TYPE_CLASS_NUMBER)
        serverCard.addView(port, fieldParams())

        serverCard.addView(label(tr("Nama pengguna (kosong = anonymous untuk FTP)", "Username (empty = anonymous for FTP)")))
        user = input("", prefs.getString("gf_user", prefs.getString("user", "")) ?: "", TEXT_PLAIN)
        serverCard.addView(user, fieldParams())
        serverCard.addView(label(tr("Kata laluan (tidak disimpan)", "Password (not saved)")))
        password = input("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        serverCard.addView(password, fieldParams())
        form.addView(serverCard, cardParams().apply { topMargin = 0 })

        // ---- File
        form.addView(caption(tr("FAIL", "FILE")))
        val fileCard = card()
        fileCard.addView(label(tr("Fail sumber untuk diambil", "Source file to get")))
        source = autoComplete(tr("contoh: /path/laporan.txt", "e.g. /path/report.txt"), "", history("gf_sources"))
        fileCard.addView(source, fieldParams())

        fileCard.addView(label(tr("Simpan sebagai", "Save as")))
        saveName = input("", "", TEXT_PLAIN)
        fileCard.addView(saveName, fieldParams())

        fileCard.addView(label(tr("Folder simpanan", "Save folder")))
        folderText = tv("", 14f, pal.text)
        fileCard.addView(folderText)
        val folderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        folderRow.addView(button(tr("Pilih folder", "Choose folder"), BtnKind.TONAL) { pickFolder() })
        folderRow.addView(
            button(tr("Lalai (Muat Turun)", "Default (Downloads)"), BtnKind.TEXT) {
                treeUri = null
                prefs.edit().remove("gf_tree").apply()
                updateFolderText()
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) },
        )
        fileCard.addView(folderRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        fileCard.addView(label(tr("Jenis pemindahan", "Transfer type")))
        typeSeg = segmented(listOf(tr("ASCII (teks)", "ASCII (text)"), "Binary"), if (prefs.getBoolean("gf_ascii", false)) 0 else 1) { updateAutoName() }
        fileCard.addView(typeSeg.view, fieldParams())
        form.addView(fileCard, cardParams())

        // ---- Progress
        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = View.GONE
            progressTintList = android.content.res.ColorStateList.valueOf(pal.primary)
        }
        form.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        status = tv("", 14f, pal.text).apply { setPadding(dp(2), dp(8), 0, 0) }
        form.addView(status)

        root.addView(ScrollView(this).apply { addView(form) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ---- Bottom bar
        getButton = button("Get File", BtnKind.PRIMARY) { startTransfer() }
        openButton = button(tr("Buka", "Open"), BtnKind.TONAL) { openSaved() }.apply { visibility = View.GONE }
        closeButton = button(tr("Tutup", "Close"), BtnKind.TEXT) { onCloseClicked() }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.surface)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        bar.addView(closeButton)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(openButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) })
        bar.addView(getButton)
        root.addView(bar)

        inputs = listOf(protocol, host, useCurrentHost, port, user, password, source, saveName, typeSeg.view)

        // Initial state
        applyUseCurrentHost()
        updateFolderText()
        ftpWarning.visibility = if (protocol.selectedItemPosition == 0) View.VISIBLE else View.GONE

        protocol.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val current = port.text.toString()
                val other = if (pos == 0) "22" else "21"
                if (current == other || current.isEmpty()) port.setText(if (pos == 0) "21" else "22")
                ftpWarning.visibility = if (pos == 0) View.VISIBLE else View.GONE
            }

            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        useCurrentHost.setOnCheckedChangeListener { _, _ -> applyUseCurrentHost() }
        source.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) = updateAutoName()
        })
        updateAutoName()

        setContentView(root)
    }

    // ------------------------------------------------------------------ form helpers

    private fun label(text: String) = tv(text, 13f, pal.muted).apply { setPadding(dp(2), dp(12), 0, dp(6)) }

    private fun autoComplete(hint: String, value: String, items: List<String>) = AutoCompleteTextView(this).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        threshold = 1
        setAdapter(ArrayAdapter(this@GetFileActivity, android.R.layout.simple_dropdown_item_1line, items))
        setOnClickListener { if (items.isNotEmpty()) showDropDown() }
        styleField(this)
    }

    private fun history(key: String): List<String> =
        (prefs.getString(key, "") ?: "").split('\n').filter { it.isNotBlank() }

    private fun remember(key: String, value: String) {
        val list = listOf(value) + history(key).filter { it != value }
        prefs.edit().putString(key, list.take(20).joinToString("\n")).apply()
    }

    private fun applyUseCurrentHost() {
        if (useCurrentHost.isChecked) {
            host.setText(currentHost)
            host.isEnabled = false
        } else {
            host.isEnabled = !running
            if (host.text.toString() == currentHost) host.setText("")
        }
    }

    private fun suggestName(src: String): String {
        var n = src.trim().trimEnd('/').substringAfterLast('/').trim().trimEnd('.')
        if (n.isEmpty()) n = tr("laporan", "report")
        if (typeSeg.selected == 0 && '.' !in n) n += ".txt"
        return n
    }

    /** Keeps "Simpan sebagai" in step with the source file unless the user typed their own name. */
    private fun updateAutoName() {
        val auto = suggestName(source.text.toString())
        val current = saveName.text.toString()
        if (current.isEmpty() || current == lastAutoName) saveName.setText(auto)
        lastAutoName = auto
    }

    // ------------------------------------------------------------------ folder choice

    private fun restoreTreeUri(): Uri? {
        val saved = prefs.getString("gf_tree", null) ?: return null
        val uri = Uri.parse(saved)
        val stillGranted = contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
        return if (stillGranted) uri else null
    }

    private fun updateFolderText() {
        val t = treeUri
        folderText.text = if (t != null) FileSaver.describeTree(t) else tr("Muat Turun / WyseTerm (lalai)", "Downloads / WyseTerm (default)")
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
        try {
            startActivityForResult(intent, REQ_TREE)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, tr("Tiada aplikasi pemilih folder pada peranti ini", "No folder picker app on this device"), Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_TREE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
        }
        treeUri = uri
        prefs.edit().putString("gf_tree", uri.toString()).apply()
        updateFolderText()
    }

    // ------------------------------------------------------------------ transfer

    private fun startTransfer() {
        if (running) return
        val useSftp = protocol.selectedItemPosition == 1
        val hostText = host.text.toString().trim()
        if (hostText.isEmpty()) {
            host.error = tr("Wajib diisi", "Required")
            return
        }
        val src = source.text.toString().trim()
        if (src.isEmpty()) {
            source.error = tr("Wajib diisi", "Required")
            return
        }
        if ('\n' in src || '\r' in src) {
            source.error = tr("Laluan tidak boleh mengandungi baris baru", "The path cannot contain a line break")
            return
        }
        val userText = user.text.toString().trim()
        if (useSftp && userText.isEmpty()) {
            user.error = tr("Wajib untuk SFTP", "Required for SFTP")
            return
        }
        val name = saveName.text.toString().trim().ifEmpty { suggestName(src) }
        val portNum = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: if (useSftp) 22 else 21
        val isAscii = typeSeg.selected == 0
        val pass = password.text.toString()
        val mime = if (isAscii) "text/plain" else "application/octet-stream"
        val tree = treeUri
        val knownHosts = File(filesDir, "known_hosts")
        val legacy = legacySsh

        prefs.edit()
            .putInt("gf_proto", protocol.selectedItemPosition)
            .putString("gf_port", portNum.toString())
            .putString("gf_user", userText)
            .putBoolean("gf_ascii", isAscii)
            .putBoolean("gf_usecurrent", useCurrentHost.isChecked)
            .apply()
        if (!useCurrentHost.isChecked) remember("gf_hosts", hostText)
        remember("gf_sources", src)

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(window.decorView.windowToken, 0)
        openUri = null
        openButton.visibility = View.GONE
        status.text = tr("Menyambung ke $hostText...", "Connecting to $hostText...")
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        setRunning(true)

        val saver = FileSaver(this)
        Thread({
            var saved: FileSaver.Saved? = null
            var total = 0L
            try {
                val open: () -> OutputStream = {
                    val s = saver.create(tree, name, mime)
                    saved = s
                    s.out
                }
                if (!useSftp) {
                    val c = FtpClient(hostText, portNum)
                    ftp = c
                    try {
                        c.connect()
                        c.login(userText, pass)
                        c.setBinary(true)
                        val size = c.size(src)
                        if (isAscii) c.setBinary(false)
                        c.retrieve(src, open) { n ->
                            total = n
                            postProgress(n, size)
                        }
                        c.quit()
                    } finally {
                        c.close()
                    }
                } else {
                    val f = SftpFetcher()
                    sftp = f
                    f.download(hostText, portNum, userText, pass, legacy, knownHosts, src, isAscii, open) { n, size ->
                        total = n
                        postProgress(n, size)
                    }
                }
                val s = saved ?: throw IOException(tr("Tiada data diterima", "No data received"))
                val finalName = saver.finish(s)
                val doneBytes = total
                ui.post { showDone(s, finalName, mime, doneBytes) }
            } catch (e: Exception) {
                saved?.let { saver.discard(it) }
                ui.post { showError(e) }
            } finally {
                ftp = null
                sftp = null
                ui.post { setRunning(false) }
            }
        }, "wyse-getfile").apply { isDaemon = true }.start()
    }

    private fun setRunning(value: Boolean) {
        running = value
        for (v in inputs) v.isEnabled = !value
        if (!value) {
            useCurrentHost.isEnabled = currentHost.isNotEmpty()
            host.isEnabled = !useCurrentHost.isChecked
        } else {
            host.isEnabled = false
        }
        getButton.isEnabled = !value
        closeButton.text = if (value) tr("Batal", "Cancel") else tr("Tutup", "Close")
    }

    private fun postProgress(bytes: Long, size: Long?) {
        val now = System.currentTimeMillis()
        if (now - lastProgressPost < 100) return
        lastProgressPost = now
        ui.post {
            if (!running) return@post
            if (size != null && size > 0) {
                progress.isIndeterminate = false
                progress.progress = (bytes * 1000 / size).toInt().coerceIn(0, 1000)
                status.text = tr("Mengambil... ", "Fetching... ") + "${formatSize(bytes)} / ${formatSize(size)}"
            } else {
                progress.isIndeterminate = true
                status.text = tr("Mengambil... ", "Fetching... ") + formatSize(bytes)
            }
        }
    }

    private fun showDone(saved: FileSaver.Saved, finalName: String, mime: String, bytes: Long) {
        progress.visibility = View.GONE
        status.text = tr("Siap: ", "Done: ") + "$finalName (${formatSize(bytes)})\n" + tr("Disimpan di: ", "Saved in: ") + saved.folderDescription
        if (saved.uri != null) {
            openUri = saved.uri
            openMime = mime
            openButton.visibility = View.VISIBLE
        }
    }

    private fun showError(e: Exception) {
        progress.visibility = View.GONE
        status.text = if (e is TransferCancelledException) tr("Dibatalkan.", "Cancelled.") else tr("Gagal: ", "Failed: ") + friendly(e)
    }

    private fun friendly(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            e is FtpException && e.code == 530 -> tr("log masuk gagal (nama pengguna atau kata laluan salah)", "login failed (wrong username or password)")
            e is FtpException && e.code == 550 -> tr("fail tidak dijumpai atau tiada kebenaran ($msg)", "file not found or no permission ($msg)")
            e is UnknownHostException -> tr("hos tidak dijumpai", "host not found")
            e is ConnectException || e is NoRouteToHostException -> tr("tidak dapat bersambung ke hos (semak alamat, port dan rangkaian)", "cannot connect to the host (check the address, port and network)")
            e is SocketTimeoutException -> tr("masa tamat, server tidak menjawab", "timed out, the server did not answer")
            msg.contains("Auth fail", ignoreCase = true) -> tr("log masuk gagal (nama pengguna atau kata laluan salah)", "login failed (wrong username or password)")
            msg.contains("No such file", ignoreCase = true) -> tr("fail tidak dijumpai", "file not found")
            msg.contains("Permission denied", ignoreCase = true) -> tr("tiada kebenaran untuk membaca fail itu", "no permission to read that file")
            msg.contains("reject HostKey", ignoreCase = true) -> tr("kunci hos ditolak (kunci server berubah sejak sambungan lepas)", "host key rejected (the server key changed since the last connection)")
            msg.isNotEmpty() -> msg
            else -> e.javaClass.simpleName
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes " + tr("bait", "bytes")
    }

    private fun openSaved() {
        val uri = openUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, openMime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, tr("Tiada aplikasi untuk membuka fail ini", "No app can open this file"), Toast.LENGTH_LONG).show()
        }
    }

    private fun onCloseClicked() {
        if (running) {
            status.text = tr("Membatalkan...", "Cancelling...")
            ftp?.cancel()
            sftp?.cancel()
        } else {
            finish()
        }
    }

    override fun onDestroy() {
        ftp?.cancel()
        sftp?.cancel()
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        const val REQ_TREE = 42
    }
}
