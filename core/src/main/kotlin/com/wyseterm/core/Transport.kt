package com.wyseterm.core

import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket

/** A byte pipe to the host. All methods block, so call them from a background thread. */
interface Transport {
    /** Opens the connection. Throws on failure. */
    fun connect()

    /** Reads terminal data. Returns the number of bytes read, or -1 at end of stream. */
    fun read(buf: ByteArray): Int

    fun write(data: ByteArray)

    fun resize(cols: Int, rows: Int)

    fun close()
}

class TelnetTransport(
    private val host: String,
    private val port: Int,
    termType: String,
    cols: Int,
    rows: Int,
) : Transport {
    private val filter = TelnetFilter(termType, cols, rows)
    private val raw = ByteArray(2048)
    private var socket: Socket? = null
    private var output: OutputStream? = null

    override fun connect() {
        val s = Socket()
        s.connect(InetSocketAddress(host, port), 15_000)
        s.tcpNoDelay = true
        s.keepAlive = true
        socket = s
        output = s.getOutputStream()
        writeRaw(filter.initialOffers())
    }

    /** Never returns 0: it keeps reading until real data arrives (negotiation bytes are consumed). */
    override fun read(buf: ByteArray): Int {
        val input = socket?.getInputStream() ?: throw IOException("Not connected")
        while (true) {
            val n = input.read(raw)
            if (n < 0) return -1
            val data = filter.process(raw, n)
            writeRaw(filter.drainResponses())
            if (data.isNotEmpty()) {
                val m = minOf(data.size, buf.size)
                System.arraycopy(data, 0, buf, 0, m)
                return m
            }
        }
    }

    override fun write(data: ByteArray) = writeRaw(filter.encode(data))

    override fun resize(cols: Int, rows: Int) = writeRaw(filter.resize(cols, rows))

    override fun close() {
        try {
            socket?.close()
        } catch (_: IOException) {
        }
    }

    private fun writeRaw(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val o = output ?: return
        synchronized(o) {
            o.write(bytes)
            o.flush()
        }
    }
}
