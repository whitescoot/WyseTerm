package com.wyseterm.core

import java.util.concurrent.Executors

/**
 * Connects a [Transport] to a [WyseEmulator]: a reader thread feeds host output to the emulator and
 * a single writer thread sends keystrokes (Android forbids network I/O on the main thread).
 */
class TerminalSession(
    private val transport: Transport,
    val emulator: WyseEmulator,
) {
    /** Called after the screen changed. Runs on the reader thread. */
    @Volatile
    var onUpdate: (() -> Unit)? = null

    /** Called once when the connection ends; the argument is an error message, or null for a normal close. */
    @Volatile
    var onClosed: ((String?) -> Unit)? = null

    /** Called once the connection is up. */
    @Volatile
    var onConnected: (() -> Unit)? = null

    @Volatile
    var isOpen = false
        private set

    @Volatile
    private var closing = false

    private val logBuf = ByteArray(8192)
    private var logLen = 0

    /** The most recent bytes received from the host (after Telnet negotiation was removed), oldest first. */
    @Synchronized
    fun recentOutput(): ByteArray {
        val start = if (logLen > logBuf.size) logLen % logBuf.size else 0
        val n = minOf(logLen, logBuf.size)
        return ByteArray(n) { logBuf[(start + it) % logBuf.size] }
    }

    @Synchronized
    fun clearRecentOutput() {
        logLen = 0
    }

    @Synchronized
    private fun record(buf: ByteArray, n: Int) {
        for (i in 0 until n) logBuf[(logLen + i) % logBuf.size] = buf[i]
        logLen += n
        if (logLen > 1 shl 30) logLen = logBuf.size + logLen % logBuf.size // never overflow
    }

    private val writer = Executors.newSingleThreadExecutor { r -> Thread(r, "wyse-writer").apply { isDaemon = true } }

    fun start() {
        Thread({
            var error: String? = null
            try {
                transport.connect()
                isOpen = true
                onConnected?.invoke()
                val buf = ByteArray(8192)
                while (true) {
                    val n = transport.read(buf)
                    if (n < 0) break
                    record(buf, n)
                    emulator.feed(buf, 0, n)
                    onUpdate?.invoke()
                }
            } catch (e: Exception) {
                if (!closing) error = e.message ?: e.javaClass.simpleName
            } finally {
                isOpen = false
                emulator.finishPrint()
                writer.shutdown()
                transport.close()
                onClosed?.invoke(error)
            }
        }, "wyse-reader").apply { isDaemon = true }.start()
    }

    fun send(bytes: ByteArray) {
        emulator.noteSent(bytes)
        if (!isOpen || writer.isShutdown) return
        writer.execute {
            try {
                transport.write(bytes)
            } catch (_: Exception) {
                // The reader thread will notice the broken connection and report it.
            }
        }
    }

    fun resize(cols: Int, rows: Int) {
        emulator.resize(cols, rows)
        if (!isOpen || writer.isShutdown) return
        writer.execute {
            try {
                transport.resize(cols, rows)
            } catch (_: Exception) {
            }
        }
    }

    fun close() {
        closing = true
        transport.close()
    }
}
