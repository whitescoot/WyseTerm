package com.wyseterm.core

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.Socket

/** The server refused something. [code] is the FTP reply code (0 if not applicable). */
class FtpException(message: String, val code: Int = 0) : IOException(message)

/** Thrown when the transfer was stopped with [FtpClient.cancel]. */
class TransferCancelledException : IOException("Cancelled")

/**
 * Minimal FTP client for downloading one file at a time (passive mode, plain text).
 *
 * Call from a background thread. [cancel] may be called from any thread.
 */
class FtpClient(
    private val host: String,
    private val port: Int = 21,
    private val timeoutMs: Int = 20_000,
) : Closeable {
    private class Reply(val code: Int, val text: String)

    private var control: Socket? = null
    private var reader: BufferedReader? = null
    private var writer: BufferedWriter? = null

    @Volatile
    private var data: Socket? = null

    @Volatile
    private var cancelled = false

    fun connect() {
        val s = Socket()
        control = s
        s.connect(InetSocketAddress(host, port), timeoutMs)
        s.soTimeout = timeoutMs
        reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.ISO_8859_1))
        writer = BufferedWriter(OutputStreamWriter(s.getOutputStream(), Charsets.ISO_8859_1))
        expect(readReply(), 220)
    }

    /** An empty [user] logs in as "anonymous". */
    fun login(user: String, password: String) {
        val name = user.ifEmpty { "anonymous" }
        val pass = if (user.isEmpty() && password.isEmpty()) "wyseterm@" else password
        var r = command("USER $name")
        if (r.code == 331 || r.code == 332) r = command("PASS $pass")
        expect(r, 230)
    }

    fun setBinary(binary: Boolean) {
        expect(command(if (binary) "TYPE I" else "TYPE A"), 200)
    }

    /** File size in bytes, or null if the server does not say. Call in binary mode. */
    fun size(path: String): Long? {
        val r = command("SIZE $path")
        if (r.code != 213) return null
        return r.text.substring(3).trim().toLongOrNull()
    }

    /**
     * Downloads [path]. [openOutput] is called only once the server has accepted the request, so a
     * missing file never leaves an empty file behind. The stream is closed when the transfer ends.
     */
    fun retrieve(path: String, openOutput: () -> OutputStream, onProgress: (Long) -> Unit) {
        val ds = openPassive()
        try {
            val start = command("RETR $path")
            if (start.code != 150 && start.code != 125) throw FtpException(clean(start), start.code)
            ds.soTimeout = timeoutMs
            val out = openOutput()
            try {
                val input = ds.getInputStream()
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    total += n
                    onProgress(total)
                }
            } finally {
                out.close()
            }
            ds.close()
            val done = readReply()
            if (done.code != 226 && done.code != 250) throw FtpException(clean(done), done.code)
        } catch (e: IOException) {
            if (cancelled) throw TransferCancelledException()
            throw e
        } finally {
            try {
                ds.close()
            } catch (_: IOException) {
            }
            data = null
        }
    }

    /**
     * Uploads [input] to [path], replacing any existing file. In [ascii] mode every LF is sent as
     * CR LF (the FTP text format) and the server turns it into its own line ending; the TYPE must be
     * set to match with [setBinary] first. [onProgress] receives the bytes read from [input] so far.
     */
    fun store(path: String, input: InputStream, ascii: Boolean, onProgress: (Long) -> Unit) {
        val ds = openPassive()
        try {
            val start = command("STOR $path")
            if (start.code != 150 && start.code != 125) throw FtpException(clean(start), start.code)
            ds.soTimeout = timeoutMs
            val raw = BufferedOutputStream(ds.getOutputStream(), 64 * 1024)
            val out: OutputStream = if (ascii) CrLfOutputStream(raw) else raw
            val buf = ByteArray(32 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                total += n
                onProgress(total)
            }
            out.flush()
            ds.close() // closing the data connection tells the server the file is complete
            val done = readReply()
            if (done.code != 226 && done.code != 250) throw FtpException(clean(done), done.code)
        } catch (e: IOException) {
            if (cancelled) throw TransferCancelledException()
            throw e
        } finally {
            try {
                ds.close()
            } catch (_: IOException) {
            }
            data = null
        }
    }

    fun quit() {
        try {
            command("QUIT")
        } catch (_: IOException) {
        }
    }

    /** Stops a running transfer by closing the sockets. */
    fun cancel() {
        cancelled = true
        close()
    }

    override fun close() {
        try {
            data?.close()
        } catch (_: IOException) {
        }
        try {
            control?.close()
        } catch (_: IOException) {
        }
    }

    // ------------------------------------------------------------------ protocol

    private fun openPassive(): Socket {
        var r = command("PASV")
        val dataPort: Int
        if (r.code == 227) {
            val m = Regex("(\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)").find(r.text)
                ?: throw FtpException("Cannot understand PASV reply: ${r.text}", 227)
            dataPort = m.groupValues[5].toInt() * 256 + m.groupValues[6].toInt()
        } else {
            r = command("EPSV")
            expect(r, 229)
            val m = Regex("\\|\\|\\|(\\d+)\\|").find(r.text)
                ?: throw FtpException("Cannot understand EPSV reply: ${r.text}", 229)
            dataPort = m.groupValues[1].toInt()
        }
        val s = Socket()
        data = s
        // Always connect to the host we logged in to, not the address in the reply: servers behind
        // NAT or with several network cards often announce an address we cannot reach.
        s.connect(InetSocketAddress(host, dataPort), timeoutMs)
        return s
    }

    private fun command(cmd: String): Reply {
        require('\r' !in cmd && '\n' !in cmd) { "Aksara baris baru tidak dibenarkan dalam arahan FTP" }
        val w = writer ?: throw IOException("Not connected")
        w.write(cmd)
        w.write("\r\n")
        w.flush()
        return readReply()
    }

    private fun readReply(): Reply {
        val r = reader ?: throw IOException("Not connected")
        val first = r.readLine() ?: throw IOException("Server closed the connection")
        if (first.length < 3 || !first.substring(0, 3).all { it.isDigit() }) {
            throw FtpException("Unrecognised server reply: $first")
        }
        val code = first.substring(0, 3).toInt()
        val sb = StringBuilder(first)
        if (first.length > 3 && first[3] == '-') {
            // Multi-line reply: ends with "NNN " (or a bare "NNN").
            val prefix = first.substring(0, 3)
            while (true) {
                val line = r.readLine() ?: throw IOException("Server closed the connection")
                sb.append('\n').append(line)
                if (line == prefix || (line.length >= 4 && line.startsWith(prefix) && line[3] == ' ')) break
            }
        }
        return Reply(code, sb.toString())
    }

    private fun expect(r: Reply, vararg codes: Int) {
        if (r.code !in codes) throw FtpException(clean(r), r.code)
    }

    /** Text of the last line of the reply, which holds the message that matters. */
    private fun clean(r: Reply): String = r.text.lines().last().trim()
}
