package com.wyseterm

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.InputType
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
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** "Send File": uploads a file from this device to the server over FTP or SFTP. */
class SendFileActivity : BaseActivity() {
    private val prefs by lazy { getSharedPreferences("wyseterm", MODE_PRIVATE) }
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var protocol: Spinner
    private lateinit var host: AutoCompleteTextView
    private lateinit var useCurrentHost: CheckBox
    private lateinit var port: EditText
    private lateinit var user: EditText
    private lateinit var password: EditText
    private lateinit var fileText: TextView
    private lateinit var chooseButton: Button
    private lateinit var dest: AutoCompleteTextView
    private lateinit var typeSeg: Segmented
    private lateinit var overwriteBox: CheckBox
    private lateinit var status: TextView
    private lateinit var progress: ProgressBar
    private lateinit var sendButton: Button
    private lateinit var closeButton: Button
    private lateinit var inputs: List<View>

    private var localUri: Uri? = null
    private var localName = ""
    private var localSize: Long? = null
    private var currentHost = ""
    private var legacySsh = false

    private var ftp: FtpClient? = null
    private var sftp: SftpUploader? = null

    @Volatile
    private var running = false
    private var lastProgressPost = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = SessionManager.currentTab()?.settings
        currentHost = cfg?.host ?: ""
        legacySsh = cfg?.legacySsh ?: false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(pal.bg)
        }
        root.addView(appBar("Send File", showBack = true))
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), dp(24))
        }

        // ---- Server (shares its saved values with Get File)
        form.addView(caption("SERVER"))
        val serverCard = card()
        serverCard.addView(label(tr("Protokol pemindahan fail", "File transfer protocol")))
        protocol = spinner(listOf("FTP", tr("SFTP (melalui SSH)", "SFTP (over SSH)")), prefs.getInt("gf_proto", 0).coerceIn(0, 1))
        serverCard.addView(boxed(protocol), fieldParams())
        val ftpWarning = tv(
            tr(
                "FTP tidak disulitkan: nama pengguna, kata laluan dan kandungan fail dihantar sebagai teks biasa. Guna SFTP jika server menyokong SSH.",
                "FTP is not encrypted: the username, password and file contents are sent as plain text. Use SFTP if the server supports SSH.",
            ),
            12f,
            0xFFB26A00.toInt(),
        ).apply { setPadding(dp(2), dp(8), 0, 0) }
        serverCard.addView(ftpWarning)

        serverCard.addView(label(tr("Nama hos jauh", "Remote host name")))
        host = autoComplete(tr("contoh: server.example.com", "e.g. server.example.com"), history("gf_hosts"))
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
        serverCard.addView(label(tr("Nama pengguna", "Username")))
        user = input("", prefs.getString("gf_user", prefs.getString("user", "")) ?: "", TEXT_PLAIN)
        serverCard.addView(user, fieldParams())
        serverCard.addView(label(tr("Kata laluan (tidak disimpan)", "Password (not saved)")))
        password = input("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        serverCard.addView(password, fieldParams())
        form.addView(serverCard, cardParams().apply { topMargin = 0 })

        // ---- File
        form.addView(caption(tr("FAIL", "FILE")))
        val fileCard = card()
        fileCard.addView(label(tr("Fail dari peranti ini", "File from this device")))
        fileText = tv(tr("Belum dipilih", "None chosen"), 14f, pal.text)
        fileCard.addView(fileText)
        chooseButton = button(tr("Pilih fail", "Choose file"), BtnKind.TONAL) { pickFile() }
        fileCard.addView(chooseButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })

        fileCard.addView(label(tr("Simpan di server (laluan fail, atau folder berakhir dengan /)", "Save on the server (file path, or a folder ending with /)")))
        dest = autoComplete(tr("contoh: /home/user/ atau /tmp/fail.txt", "e.g. /home/user/ or /tmp/file.txt"), history("sf_dests"))
        fileCard.addView(dest, fieldParams())
        fileCard.addView(
            tv(
                tr("Kosong = folder log masuk, dengan nama fail yang sama.", "Empty = your login folder, using the same file name."),
                12f,
                pal.muted,
            ).apply { setPadding(dp(2), dp(6), 0, 0) },
        )

        fileCard.addView(label(tr("Jenis pemindahan", "Transfer type")))
        typeSeg = segmented(listOf(tr("ASCII (teks)", "ASCII (text)"), "Binary"), if (prefs.getBoolean("sf_ascii", false)) 0 else 1) {}
        fileCard.addView(typeSeg.view, fieldParams())
        fileCard.addView(
            tv(
                tr(
                    "ASCII menukar hujung baris Windows (CR LF) kepada gaya Unix. Guna Binary untuk fail lain.",
                    "ASCII converts Windows line endings (CR LF) to Unix style. Use Binary for any other file.",
                ),
                12f,
                pal.muted,
            ).apply { setPadding(dp(2), dp(6), 0, 0) },
        )
        overwriteBox = CheckBox(this).apply {
            text = tr("Timpa jika fail sudah wujud di server", "Replace the file if it already exists on the server")
            setTextColor(pal.text)
            isChecked = false
        }
        fileCard.addView(overwriteBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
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
        sendButton = button("Send File", BtnKind.PRIMARY) { startTransfer() }
        closeButton = button(tr("Tutup", "Close"), BtnKind.TEXT) { onCloseClicked() }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(pal.surface)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        bar.addView(closeButton)
        bar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bar.addView(sendButton)
        root.addView(bar)

        inputs = listOf(protocol, host, useCurrentHost, port, user, password, chooseButton, dest, typeSeg.view, overwriteBox)

        applyUseCurrentHost()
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

        setContentView(root)
    }

    // ------------------------------------------------------------------ form helpers

    private fun label(text: String) = tv(text, 13f, pal.muted).apply { setPadding(dp(2), dp(12), 0, dp(6)) }

    private fun autoComplete(hint: String, items: List<String>) = AutoCompleteTextView(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
        threshold = 1
        setAdapter(ArrayAdapter(this@SendFileActivity, android.R.layout.simple_dropdown_item_1line, items))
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

    // ------------------------------------------------------------------ choosing the local file

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_FILE)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, tr("Tiada aplikasi pemilih fail pada peranti ini", "No file picker app on this device"), Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_FILE || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        var name = ""
        var size: Long? = null
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (_: Exception) {
        }
        if (name.isBlank()) name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
        localUri = uri
        localName = serverSafeName(name)
        localSize = size
        val shown = if (localName != name) "$name  \u2192  $localName" else name
        fileText.text = shown + (size?.let { "  (${formatSize(it)})" } ?: "")
        status.text = ""
    }

    /** A file name that is safe on a Unix server: spaces become "_" and odd characters are dropped. */
    private fun serverSafeName(name: String): String {
        val cleaned = name.trim().replace(Regex("\\s+"), "_").filter { it.isLetterOrDigit() || it in "._-+@%,=~" }.trimStart('.')
        return cleaned.ifEmpty { "file" }
    }

    // ------------------------------------------------------------------ transfer

    private fun startTransfer() {
        if (running) return
        val uri = localUri
        if (uri == null) {
            Toast.makeText(this, tr("Pilih fail dahulu", "Choose a file first"), Toast.LENGTH_SHORT).show()
            return
        }
        val useSftp = protocol.selectedItemPosition == 1
        val hostText = host.text.toString().trim()
        if (hostText.isEmpty()) {
            host.error = tr("Wajib diisi", "Required")
            return
        }
        val destText = dest.text.toString().trim()
        if ('\n' in destText || '\r' in destText) {
            dest.error = tr("Laluan tidak boleh mengandungi baris baru", "The path cannot contain a line break")
            return
        }
        val userText = user.text.toString().trim()
        if (userText.isEmpty()) {
            user.error = tr("Wajib diisi", "Required")
            return
        }
        val portNum = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: if (useSftp) 22 else 21
        val isAscii = typeSeg.selected == 0
        val overwrite = overwriteBox.isChecked
        val pass = password.text.toString()
        val name = localName
        val size = localSize
        val knownHosts = File(filesDir, "known_hosts")
        val legacy = legacySsh

        prefs.edit()
            .putInt("gf_proto", protocol.selectedItemPosition)
            .putString("gf_port", portNum.toString())
            .putString("gf_user", userText)
            .putBoolean("sf_ascii", isAscii)
            .putBoolean("gf_usecurrent", useCurrentHost.isChecked)
            .apply()
        if (!useCurrentHost.isChecked) remember("gf_hosts", hostText)
        if (destText.isNotEmpty()) remember("sf_dests", destText)

        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(window.decorView.windowToken, 0)
        status.text = tr("Menyambung ke $hostText...", "Connecting to $hostText...")
        progress.visibility = View.VISIBLE
        progress.isIndeterminate = true
        setRunning(true)

        Thread({
            try {
                val input = contentResolver.openInputStream(uri) ?: throw IOException(tr("Tidak dapat membuka fail itu", "Cannot open that file"))
                var written = ""
                input.use { stream ->
                    if (!useSftp) {
                        val target = when {
                            destText.isEmpty() -> name
                            destText.endsWith("/") -> destText + name
                            else -> destText
                        }
                        written = target
                        val c = FtpClient(hostText, portNum)
                        ftp = c
                        try {
                            c.connect()
                            c.login(userText, pass)
                            c.setBinary(true)
                            if (!overwrite && c.size(target) != null) throw RemoteExistsException(target)
                            if (isAscii) c.setBinary(false)
                            c.store(target, stream, isAscii) { n -> postProgress(n, size) }
                            c.quit()
                        } finally {
                            c.close()
                        }
                    } else {
                        val u = SftpUploader()
                        sftp = u
                        written = u.upload(
                            hostText, portNum, userText, pass, legacy, knownHosts,
                            destText.ifEmpty { name }, name, isAscii, overwrite, stream,
                        ) { n -> postProgress(n, size) }
                    }
                }
                val finalPath = written
                ui.post { showDone(finalPath, size) }
            } catch (e: Exception) {
                ui.post { showError(e) }
            } finally {
                ftp = null
                sftp = null
                ui.post { setRunning(false) }
            }
        }, "wyse-sendfile").apply { isDaemon = true }.start()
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
        sendButton.isEnabled = !value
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
                status.text = tr("Menghantar... ", "Sending... ") + "${formatSize(bytes)} / ${formatSize(size)}"
            } else {
                progress.isIndeterminate = true
                status.text = tr("Menghantar... ", "Sending... ") + formatSize(bytes)
            }
        }
    }

    private fun showDone(path: String, size: Long?) {
        progress.visibility = View.GONE
        status.text = tr("Siap dihantar: ", "Sent: ") + path + (size?.let { " (${formatSize(it)})" } ?: "")
    }

    private fun showError(e: Exception) {
        progress.visibility = View.GONE
        status.text = if (e is TransferCancelledException) tr("Dibatalkan.", "Cancelled.") else tr("Gagal: ", "Failed: ") + friendly(e)
    }

    private fun friendly(e: Exception): String {
        val msg = e.message.orEmpty()
        return when {
            e is RemoteExistsException -> tr(
                "fail ${e.path} sudah wujud di server. Tandakan \"Timpa\" jika mahu menggantikannya",
                "${e.path} already exists on the server. Tick \"Replace\" to overwrite it",
            )
            e is FtpException && e.code == 530 -> tr("log masuk gagal (nama pengguna atau kata laluan salah)", "login failed (wrong username or password)")
            e is FtpException && (e.code == 550 || e.code == 553) -> tr("tidak boleh menulis di sana: folder tidak wujud atau tiada kebenaran ($msg)", "cannot write there: the folder does not exist or no permission ($msg)")
            e is FtpException && (e.code == 452 || e.code == 552) -> tr("ruang server penuh ($msg)", "the server is out of space ($msg)")
            e is UnknownHostException -> tr("hos tidak dijumpai", "host not found")
            e is ConnectException || e is NoRouteToHostException -> tr("tidak dapat bersambung ke hos (semak alamat, port dan rangkaian)", "cannot connect to the host (check the address, port and network)")
            e is SocketTimeoutException -> tr("masa tamat, server tidak menjawab", "timed out, the server did not answer")
            msg.contains("Auth fail", ignoreCase = true) -> tr("log masuk gagal (nama pengguna atau kata laluan salah)", "login failed (wrong username or password)")
            msg.contains("Permission denied", ignoreCase = true) -> tr("tiada kebenaran menulis di lokasi itu", "no permission to write there")
            msg.contains("No such file", ignoreCase = true) -> tr("folder di server tidak wujud", "the folder does not exist on the server")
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
        const val REQ_FILE = 43
    }
}
