package com.wyseterm

import android.app.Activity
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
import android.widget.RadioButton
import android.widget.RadioGroup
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
class GetFileActivity : Activity() {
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
    private lateinit var ascii: RadioButton
    private lateinit var binary: RadioButton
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

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
        }
        form.addView(TextView(this).apply { text = "Get File"; textSize = 24f })

        form.addView(label("Protokol pemindahan fail"))
        protocol = Spinner(this).apply {
            adapter = ArrayAdapter(this@GetFileActivity, android.R.layout.simple_spinner_dropdown_item, listOf("FTP", "SFTP (melalui SSH)"))
            setSelection(prefs.getInt("gf_proto", 0).coerceIn(0, 1))
        }
        form.addView(protocol)
        val ftpWarning = TextView(this).apply {
            text = "FTP tidak disulitkan: nama pengguna dan kata laluan dihantar sebagai teks biasa. Guna SFTP jika server menyokong SSH."
            textSize = 12f
            setTextColor(0xFF8A5A00.toInt())
        }
        form.addView(ftpWarning)

        form.addView(label("Nama hos jauh"))
        host = autoComplete("contoh: 192.168.1.10", "", history("gf_hosts"))
        form.addView(host)
        useCurrentHost = CheckBox(this).apply {
            text = "Guna hos semasa" + if (currentHost.isNotEmpty()) " ($currentHost)" else ""
            isEnabled = currentHost.isNotEmpty()
            isChecked = currentHost.isNotEmpty() && prefs.getBoolean("gf_usecurrent", true)
        }
        form.addView(useCurrentHost)

        form.addView(label("Port"))
        port = edit("", prefs.getString("gf_port", null) ?: "21", InputType.TYPE_CLASS_NUMBER)
        form.addView(port)

        form.addView(label("Nama pengguna (kosong = anonymous untuk FTP)"))
        user = edit("", prefs.getString("gf_user", prefs.getString("user", "")) ?: "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        form.addView(user)
        form.addView(label("Kata laluan (tidak disimpan)"))
        password = edit("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        form.addView(password)

        form.addView(label("Fail sumber untuk diambil"))
        source = autoComplete("contoh: /reports/SA.", "", history("gf_sources"))
        form.addView(source)

        form.addView(label("Simpan sebagai"))
        saveName = edit("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        form.addView(saveName)

        form.addView(label("Folder simpanan"))
        folderText = TextView(this).apply { textSize = 14f }
        form.addView(folderText)
        val folderRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        folderRow.addView(Button(this).apply {
            text = "Pilih folder"
            setAllCaps(false)
            setOnClickListener { pickFolder() }
        })
        folderRow.addView(Button(this).apply {
            text = "Lalai (Muat Turun)"
            setAllCaps(false)
            setOnClickListener {
                treeUri = null
                prefs.edit().remove("gf_tree").apply()
                updateFolderText()
            }
        })
        form.addView(folderRow)

        form.addView(label("Jenis pemindahan"))
        val typeGroup = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        ascii = RadioButton(this).apply { text = "ASCII (teks)"; id = View.generateViewId() }
        binary = RadioButton(this).apply { text = "Binary"; id = View.generateViewId() }
        typeGroup.addView(ascii)
        typeGroup.addView(binary)
        form.addView(typeGroup)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            visibility = View.GONE
        }
        form.addView(progress, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(16) })
        status = TextView(this).apply { textSize = 14f }
        form.addView(status)

        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        getButton = Button(this).apply {
            text = "Get File"
            setAllCaps(false)
            setOnClickListener { startTransfer() }
        }
        openButton = Button(this).apply {
            text = "Buka"
            setAllCaps(false)
            visibility = View.GONE
            setOnClickListener { openSaved() }
        }
        closeButton = Button(this).apply {
            text = "Tutup"
            setAllCaps(false)
            setOnClickListener { onCloseClicked() }
        }
        buttons.addView(getButton)
        buttons.addView(openButton)
        buttons.addView(closeButton)
        form.addView(buttons)

        inputs = listOf(protocol, host, useCurrentHost, port, user, password, source, saveName, ascii, binary)

        // Initial state
        (if (prefs.getBoolean("gf_ascii", false)) ascii else binary).isChecked = true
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
        typeGroup.setOnCheckedChangeListener { _, _ -> updateAutoName() }
        updateAutoName()

        setContentView(ScrollView(this).apply { addView(form) })
    }

    // ------------------------------------------------------------------ form helpers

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

    private fun autoComplete(hint: String, value: String, items: List<String>) = AutoCompleteTextView(this).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        threshold = 1
        setAdapter(ArrayAdapter(this@GetFileActivity, android.R.layout.simple_dropdown_item_1line, items))
        setOnClickListener { if (items.isNotEmpty()) showDropDown() }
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
        if (n.isEmpty()) n = "laporan"
        if (ascii.isChecked && '.' !in n) n += ".txt"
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
        folderText.text = if (t != null) FileSaver.describeTree(t) else "Muat Turun / WyseTerm (lalai)"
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
            Toast.makeText(this, "Tiada aplikasi pemilih folder pada peranti ini", Toast.LENGTH_LONG).show()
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
            host.error = "Wajib diisi"
            return
        }
        val src = source.text.toString().trim()
        if (src.isEmpty()) {
            source.error = "Wajib diisi"
            return
        }
        if ('\n' in src || '\r' in src) {
            source.error = "Laluan tidak boleh mengandungi baris baru"
            return
        }
        val userText = user.text.toString().trim()
        if (useSftp && userText.isEmpty()) {
            user.error = "Wajib untuk SFTP"
            return
        }
        val name = saveName.text.toString().trim().ifEmpty { suggestName(src) }
        val portNum = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: if (useSftp) 22 else 21
        val isAscii = ascii.isChecked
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
        status.text = "Menyambung ke $hostText..."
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
                val s = saved ?: throw IOException("Tiada data diterima")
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
        closeButton.text = if (value) "Batal" else "Tutup"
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
                status.text = "Mengambil... ${formatSize(bytes)} / ${formatSize(size)}"
            } else {
                progress.isIndeterminate = true
                status.text = "Mengambil... ${formatSize(bytes)}"
            }
        }
    }

    private fun showDone(saved: FileSaver.Saved, finalName: String, mime: String, bytes: Long) {
        progress.visibility = View.GONE
        status.text = "Siap: $finalName (${formatSize(bytes)})\nDisimpan di: ${saved.folderDescription}"
        if (saved.uri != null) {
            openUri = saved.uri
            openMime = mime
            openButton.visibility = View.VISIBLE
        }
    }

    private fun showError(e: Exception) {
        progress.visibility = View.GONE
        status.text = if (e is TransferCancelledException) "Dibatalkan." else "Gagal: " + friendly(e)
    }

    private fun friendly(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            e is FtpException && e.code == 530 -> "log masuk gagal (nama pengguna atau kata laluan salah)"
            e is FtpException && e.code == 550 -> "fail tidak dijumpai atau tiada kebenaran ($msg)"
            e is UnknownHostException -> "hos tidak dijumpai"
            e is ConnectException || e is NoRouteToHostException -> "tidak dapat bersambung ke hos (semak alamat, port dan rangkaian)"
            e is SocketTimeoutException -> "masa tamat, server tidak menjawab"
            msg.contains("Auth fail", ignoreCase = true) -> "log masuk gagal (nama pengguna atau kata laluan salah)"
            msg.contains("No such file", ignoreCase = true) -> "fail tidak dijumpai"
            msg.contains("Permission denied", ignoreCase = true) -> "tiada kebenaran untuk membaca fail itu"
            msg.contains("reject HostKey", ignoreCase = true) -> "kunci hos ditolak (kunci server berubah sejak sambungan lepas)"
            msg.isNotEmpty() -> msg
            else -> e.javaClass.simpleName
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> String.format("%.1f MB", bytes / 1048576.0)
        bytes >= 1024 -> String.format("%.1f KB", bytes / 1024.0)
        else -> "$bytes bait"
    }

    private fun openSaved() {
        val uri = openUri ?: return
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, openMime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Tiada aplikasi untuk membuka fail ini", Toast.LENGTH_LONG).show()
        }
    }

    private fun onCloseClicked() {
        if (running) {
            status.text = "Membatalkan..."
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
