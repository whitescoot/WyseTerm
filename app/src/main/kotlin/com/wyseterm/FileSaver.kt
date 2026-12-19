package com.wyseterm

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Creates the file a download is written to, without needing storage permissions:
 *  - a folder chosen by the user (Storage Access Framework), or else
 *  - Download/WyseTerm (Android 10+), or else
 *  - the app's own Downloads folder (Android 8 and 9).
 */
class FileSaver(private val context: Context) {
    class Saved(
        val out: OutputStream,
        /** Content URI of the new file, or null when it is a plain file (Android 8 and 9). */
        val uri: Uri?,
        private val file: File?,
        val pendingMediaStore: Boolean,
        val folderDescription: String,
    ) {
        internal val plainFile: File? get() = file
    }

    fun create(treeUri: Uri?, name: String, mime: String): Saved {
        val cr = context.contentResolver
        val safe = sanitize(name)

        if (treeUri != null) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
            val doc = DocumentsContract.createDocument(cr, parent, mime, safe)
                ?: throw IOException(tr("Gagal mencipta fail dalam folder yang dipilih", "Could not create a file in the chosen folder"))
            val out = cr.openOutputStream(doc) ?: throw IOException(tr("Gagal membuka fail untuk ditulis", "Could not open the file for writing"))
            return Saved(out, doc, null, false, describeTree(treeUri))
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, safe)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/WyseTerm")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException(tr("Gagal mencipta fail dalam Muat Turun", "Could not create a file in Downloads"))
            val out = cr.openOutputStream(uri)
            if (out == null) {
                cr.delete(uri, null, null)
                throw IOException(tr("Gagal membuka fail untuk ditulis", "Could not open the file for writing"))
            }
            return Saved(out, uri, null, true, "Download/WyseTerm")
        }

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        dir.mkdirs()
        val base = safe.substringBeforeLast('.', safe)
        val ext = if ('.' in safe) "." + safe.substringAfterLast('.') else ""
        var target = File(dir, safe)
        var n = 1
        while (target.exists()) {
            target = File(dir, "$base ($n)$ext")
            n++
        }
        return Saved(FileOutputStream(target), null, target, false, dir.absolutePath)
    }

    /** Makes a finished download visible to other apps. Returns the name the file ended up with. */
    fun finish(saved: Saved): String {
        val cr = context.contentResolver
        val uri = saved.uri
        if (saved.pendingMediaStore && uri != null) {
            cr.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
        }
        return when {
            uri != null -> displayName(uri) ?: "fail"
            else -> saved.plainFile?.name ?: "fail"
        }
    }

    /** Removes a half-written file after a failed or cancelled transfer. */
    fun discard(saved: Saved) {
        try {
            saved.out.close()
        } catch (_: IOException) {
        }
        val cr = context.contentResolver
        try {
            val uri = saved.uri
            if (uri != null) {
                if (saved.pendingMediaStore) cr.delete(uri, null, null) else DocumentsContract.deleteDocument(cr, uri)
            }
            saved.plainFile?.delete()
        } catch (_: Exception) {
        }
    }

    private fun displayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().ifEmpty { "fail" }

    companion object {
        /** Readable form of a chosen folder, e.g. "primary:Download/Laporan". */
        fun describeTree(tree: Uri): String = Uri.decode(tree.lastPathSegment ?: tree.toString())
    }
}
