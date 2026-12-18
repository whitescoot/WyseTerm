package com.wyseterm.core

import java.io.FilterOutputStream
import java.io.OutputStream

/**
 * Turns every bare LF into CR LF (existing CR LF pairs are left alone). This is what an FTP ASCII
 * transfer delivers, so SFTP downloads in "ASCII" mode match what FTP would have saved.
 * Wrap in a BufferedOutputStream: it writes byte by byte.
 */
class CrLfOutputStream(out: OutputStream) : FilterOutputStream(out) {
    private var lastWasCr = false

    override fun write(b: Int) {
        val v = b and 0xFF
        if (v == 0x0A && !lastWasCr) out.write(0x0D)
        out.write(v)
        lastWasCr = v == 0x0D
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        for (i in off until off + len) write(b[i].toInt())
    }
}
