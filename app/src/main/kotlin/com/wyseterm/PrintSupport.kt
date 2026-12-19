package com.wyseterm

import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream

/** Turns the text a host sends to its "printer" into a PDF that Android can print or save. */
object PrintSupport {
    class Rendered(val pdf: ByteArray, val pages: Int)

    private const val PAGE_W = 595 // A4 in points
    private const val PAGE_H = 842
    private const val MARGIN = 28f
    private const val LINES_PER_PAGE = 66 // the host pads its pages to 66 lines
    private const val MAX_FONT = 11f
    private const val MIN_FONT = 4f

    // Printer control codes the host may include (PCL such as ESC (s16.67H, and two-character ESC codes).
    private val pcl = Regex("\u001B[&()*][0-9a-z.+\\-#]*[A-Z@]")
    private val esc2 = Regex("\u001B.")

    /** Cleans the raw bytes and splits them into pages of lines. */
    fun paginate(bytes: ByteArray): List<List<String>> {
        var t = String(bytes, Charsets.ISO_8859_1)
        t = pcl.replace(t, "")
        t = esc2.replace(t, "")
        t = t.replace("\r\n", "\n").replace("\r", "")
        val sb = StringBuilder()
        var col = 0
        for (c in t) {
            when {
                c == '\n' || c == '\u000C' -> {
                    sb.append(c)
                    col = 0
                }
                c == '\t' -> {
                    val n = 8 - col % 8
                    repeat(n) { sb.append(' ') }
                    col += n
                }
                c < ' ' || c == '\u007F' -> Unit
                else -> {
                    sb.append(c)
                    col++
                }
            }
        }
        val pages = mutableListOf<List<String>>()
        for (segment in sb.toString().split('\u000C')) {
            val lines = segment.split('\n').toMutableList()
            while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.lastIndex)
            if (lines.isEmpty()) continue
            for (chunk in lines.chunked(LINES_PER_PAGE)) {
                if (chunk.any { it.isNotBlank() }) pages.add(chunk)
            }
        }
        return pages
    }

    fun render(bytes: ByteArray): Rendered {
        val pages = paginate(bytes)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            color = 0xFF000000.toInt()
        }
        paint.textSize = 100f
        val advance = paint.measureText("0") / 100f
        val widest = maxOf(80, pages.maxOfOrNull { p -> p.maxOf { it.length } } ?: 80)
        val availW = PAGE_W - 2 * MARGIN
        val availH = PAGE_H - 2 * MARGIN
        val font = minOf(availW / (advance * widest), availH / (LINES_PER_PAGE * 1.15f), MAX_FONT).coerceAtLeast(MIN_FONT)
        paint.textSize = font
        val lineHeight = font * 1.15f

        val doc = PdfDocument()
        try {
            for ((i, lines) in pages.withIndex()) {
                val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, i + 1).create())
                var y = MARGIN + font
                for (line in lines) {
                    if (line.isNotEmpty()) page.canvas.drawText(line, MARGIN, y, paint)
                    y += lineHeight
                }
                doc.finishPage(page)
            }
            if (pages.isEmpty()) doc.finishPage(doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, 1).create()))
            val out = ByteArrayOutputStream()
            doc.writeTo(out)
            return Rendered(out.toByteArray(), maxOf(pages.size, 1))
        } finally {
            doc.close()
        }
    }

    /** Hands an already rendered PDF to the Android print system. */
    class PdfAdapter(private val name: String, private val rendered: Rendered) : PrintDocumentAdapter() {
        override fun onLayout(
            oldAttributes: PrintAttributes?,
            newAttributes: PrintAttributes?,
            cancellationSignal: CancellationSignal?,
            callback: LayoutResultCallback,
            extras: Bundle?,
        ) {
            if (cancellationSignal?.isCanceled == true) {
                callback.onLayoutCancelled()
                return
            }
            val info = PrintDocumentInfo.Builder(name)
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(rendered.pages)
                .build()
            callback.onLayoutFinished(info, true)
        }

        override fun onWrite(
            pages: Array<out PageRange>?,
            destination: ParcelFileDescriptor,
            cancellationSignal: CancellationSignal?,
            callback: WriteResultCallback,
        ) {
            try {
                FileOutputStream(destination.fileDescriptor).use { it.write(rendered.pdf) }
                callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: Exception) {
                callback.onWriteFailed(e.message)
            }
        }
    }
}
