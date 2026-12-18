package com.wyseterm

import com.jcraft.jsch.ChannelShell
import com.jcraft.jsch.Session
import com.wyseterm.core.Transport
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** SSH shell with a PTY whose TERM is the Wyse type, so the host sends Wyse escape sequences. */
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
        val s = SshSupport.openSession(host, port, user, password, legacyAlgorithms, knownHostsFile)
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
}
