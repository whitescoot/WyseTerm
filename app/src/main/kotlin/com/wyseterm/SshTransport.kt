package com.wyseterm

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import com.wyseterm.core.Transport
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * SSH shell with a PTY whose TERM is the Wyse type, so the host sends Wyse escape sequences.
 *
 * Host keys: trust on first use. An unknown host is remembered in [knownHostsFile]; a host whose key
 * changed is refused.
 */
class SshTransport(
    private val host: String,
    private val port: Int,
    private val user: String,
    private val password: String,
    private val termType: String,
    private val cols: Int,
    private val rows: Int,
    private val legacyAlgorithms: Boolean,
    private val knownHostsFile: File,
) : Transport {
    private var session: Session? = null
    private var channel: ChannelShell? = null
    private var input: InputStream? = null
    private var output: OutputStream? = null

    override fun connect() {
        val jsch = JSch()
        jsch.setKnownHosts(knownHostsFile.absolutePath)

        val s = jsch.getSession(user, host, port)
        s.setPassword(password)
        s.setUserInfo(TofuUserInfo(password))
        s.setConfig("StrictHostKeyChecking", "ask")
        s.setConfig("PreferredAuthentications", "password,keyboard-interactive")
        if (legacyAlgorithms) {
            // Old Unix servers (SCO, AIX, ...) often only offer algorithms that are disabled by default.
            // The "+" prefix appends to the default list (supported by the mwiede fork of JSch).
            s.setConfig("kex", "+diffie-hellman-group1-sha1,diffie-hellman-group-exchange-sha1")
            s.setConfig("server_host_key", "+ssh-rsa,ssh-dss")
            s.setConfig("cipher.s2c", "+3des-cbc,aes128-cbc,aes192-cbc,aes256-cbc")
            s.setConfig("cipher.c2s", "+3des-cbc,aes128-cbc,aes192-cbc,aes256-cbc")
        }
        s.setServerAliveInterval(30_000)
        s.connect(15_000)
        session = s

        val ch = s.openChannel("shell") as ChannelShell
        ch.setPtyType(termType, cols, rows, 0, 0)
        ch.setPty(true)
        // Streams must be obtained before connect().
        input = ch.inputStream
        output = ch.outputStream
        ch.connect(10_000)
        channel = ch
    }

    override fun read(buf: ByteArray): Int {
        val i = input ?: throw IOException("Not connected")
        return i.read(buf)
    }

    override fun write(data: ByteArray) {
        val o = output ?: return
        synchronized(o) {
            o.write(data)
            o.flush()
        }
    }

    override fun resize(cols: Int, rows: Int) {
        channel?.setPtySize(cols, rows, 0, 0)
    }

    override fun close() {
        try {
            channel?.disconnect()
        } catch (_: Exception) {
        }
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
    }

    private class TofuUserInfo(private val pw: String) : UserInfo, UIKeyboardInteractive {
        override fun getPassphrase(): String? = null
        override fun getPassword(): String = pw
        override fun promptPassword(message: String?) = true
        override fun promptPassphrase(message: String?) = false

        // JSch asks this for a new host ("... can't be established ...") and for a CHANGED key
        // ("WARNING: REMOTE HOST IDENTIFICATION HAS CHANGED"). Accept only the first.
        override fun promptYesNo(message: String?): Boolean = message?.contains("can't be established") == true

        override fun showMessage(message: String?) {}

        override fun promptKeyboardInteractive(
            destination: String?,
            name: String?,
            instruction: String?,
            prompt: Array<String>?,
            echo: BooleanArray?,
        ): Array<String>? = Array(prompt?.size ?: 0) { pw }
    }
}
