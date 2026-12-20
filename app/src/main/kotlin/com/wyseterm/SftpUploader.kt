package com.wyseterm

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.Session
import com.jcraft.jsch.SftpException
import com.wyseterm.core.StripCrOutputStream
import com.wyseterm.core.TransferCancelledException
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Thrown when the target file exists and the user did not choose to replace it. */
class RemoteExistsException(val path: String) : IOException("exists: $path")

/** Uploads one file over SFTP (SSH). Call [upload] from a background thread; [cancel] from any. */
class SftpUploader {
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
     * Sends [input] to [remotePath]. If that is a directory, or ends with "/", the file is stored in it
     * under [localName]. In [ascii] mode CR LF becomes LF. An existing file is only replaced when
     * [overwrite] is true. Returns the path actually written. [onProgress] gets bytes read so far.
     */
    fun upload(
        host: String,
        port: Int,
        user: String,
        password: String,
        legacyAlgorithms: Boolean,
        knownHostsFile: File,
        remotePath: String,
        localName: String,
        ascii: Boolean,
        overwrite: Boolean,
        input: InputStream,
        onProgress: (Long) -> Unit,
    ): String {
        try {
            val s = SshSupport.openSession(host, port, user, password, legacyAlgorithms, knownHostsFile)
            session = s
            val ch = s.openChannel("sftp") as ChannelSftp
            ch.connect(10_000)

            var target = remotePath
            if (target.endsWith("/")) {
                target += localName
            } else {
                val isDir = try {
                    ch.stat(target).isDir
                } catch (_: SftpException) {
                    false
                }
                if (isDir) target = target.trimEnd('/') + "/" + localName
            }
            val exists = try {
                ch.stat(target)
                true
            } catch (_: SftpException) {
                false
            }
            if (exists && !overwrite) throw RemoteExistsException(target)

            val raw = BufferedOutputStream(ch.put(target, ChannelSftp.OVERWRITE), 64 * 1024)
            val sink: OutputStream = if (ascii) StripCrOutputStream(raw) else raw
            try {
                val buf = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    if (cancelled) throw TransferCancelledException()
                    val n = input.read(buf)
                    if (n < 0) break
                    sink.write(buf, 0, n)
                    total += n
                    onProgress(total)
                }
            } finally {
                sink.close()
            }
            return target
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
