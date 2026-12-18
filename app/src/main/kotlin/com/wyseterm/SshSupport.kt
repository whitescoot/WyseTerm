package com.wyseterm

import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UIKeyboardInteractive
import com.jcraft.jsch.UserInfo
import java.io.File

/** SSH session setup shared by the terminal (shell) and the file download (SFTP). */
object SshSupport {
    /**
     * Opens and authenticates a session with a password.
     *
     * Host keys: trust on first use. An unknown host is remembered in [knownHostsFile]; a host whose
     * key changed is refused.
     */
    fun openSession(
        host: String,
        port: Int,
        user: String,
        password: String,
        legacyAlgorithms: Boolean,
        knownHostsFile: File,
        connectTimeoutMs: Int = 15_000,
    ): Session {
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
        s.connect(connectTimeoutMs)
        return s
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
