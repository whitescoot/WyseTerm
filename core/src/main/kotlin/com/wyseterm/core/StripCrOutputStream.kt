package com.wyseterm.core

import java.io.FilterOutputStream
import java.io.OutputStream

/**
 * Turns every CR LF into LF (a CR on its own is kept). Used when an SFTP upload is sent as text, so a
 * Windows file arrives with the Unix line endings the server expects. Call [close] (or flush then
 * close) at the end so a trailing CR is not lost. Wrap in a BufferedOutputStream: it writes byte by byte.
 */
class StripCrOutputStream(out: OutputStream) : FilterOutputStream(out) {
    private var pendingCr = false

    override fun write(b: Int) {
        val v = b and 0xFF
        if (pendingCr) {
            pendingCr = false
            if (v != 0x0A) out.write(0x0D)
        }
        if (v == 0x0D) pendingCr = true else out.write(v)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        for (i in off until off + len) write(b[i].toInt())
    }

    override fun close() {
        try {
            if (pendingCr) {
                pendingCr = false
                out.write(0x0D)
            }
        } finally {
            super.close()
        }
    }
}
