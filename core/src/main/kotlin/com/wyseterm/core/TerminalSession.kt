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
                    emulator.feed(buf, 0, n)
                    onUpdate?.invoke()
                }
            } catch (e: Exception) {
                if (!closing) error = e.message ?: e.javaClass.simpleName
            } finally {
                isOpen = false
                writer.shutdown()
                transport.close()
                onClosed?.invoke(error)
            }
        }, "wyse-reader").apply { isDaemon = true }.start()
    }

    fun send(bytes: ByteArray) {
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
