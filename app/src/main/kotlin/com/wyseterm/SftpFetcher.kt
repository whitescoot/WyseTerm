package com.wyseterm

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpProgressMonitor
import com.wyseterm.core.CrLfOutputStream
import com.wyseterm.core.TransferCancelledException
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** Downloads one file over SFTP (SSH). Call [download] from a background thread; [cancel] from any. */
class SftpFetcher {
    @Volatile
    private var cancelled = false

    @Volatile
    private var session: Session? = null

    fun cancel() {
        cancelled = true
        try {
            session?.disconnect()
        } catch (_: Exception) {
        }
    }

    /**
     * [openOutput] is called once the file is known to exist, so a wrong path leaves nothing behind.
     * In [ascii] mode every LF is written as CR LF, to match what an FTP ASCII transfer delivers.
     * [onProgress] receives bytes so far and the total size.
     */
    fun download(
        host: String,
        port: Int,
        user: String,
        password: String,
        legacyAlgorithms: Boolean,
        knownHostsFile: File,
        path: String,
        ascii: Boolean,
        openOutput: () -> OutputStream,
        onProgress: (Long, Long) -> Unit,
    ) {
        try {
            val s = SshSupport.openSession(host, port, user, password, legacyAlgorithms, knownHostsFile)
            session = s
            val ch = s.openChannel("sftp") as ChannelSftp
            ch.connect(10_000)

            val attrs = ch.stat(path)
            if (attrs.isDir) throw IOException("\"$path\" ialah direktori, bukan fail")
            val size = attrs.size

            val buffered = BufferedOutputStream(openOutput(), 64 * 1024)
            val sink: OutputStream = if (ascii) CrLfOutputStream(buffered) else buffered
            try {
                var total = 0L
                ch.get(
                    path,
                    sink,
                    object : SftpProgressMonitor {
                        override fun init(op: Int, src: String?, dest: String?, max: Long) {}

                        override fun count(count: Long): Boolean {
                            total += count
                            onProgress(total, size)
                            return !cancelled
                        }

                        override fun end() {}
                    },
                )
            } finally {
                sink.close()
            }
        } catch (e: Exception) {
            if (cancelled) throw TransferCancelledException()
            throw e
        } finally {
            try {
                session?.disconnect()
            } catch (_: Exception) {
            }
        }
    }
}
