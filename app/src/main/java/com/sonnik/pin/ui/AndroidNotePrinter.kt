package com.sonnik.pin.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.*
import android.print.pdf.PrintedPdfDocument
import android.widget.Toast
import com.sonnik.pin.data.NotePrint
import com.sonnik.pin.engine.tr
import android.graphics.pdf.PdfDocument
import android.graphics.Rect
import java.io.OutputStream

internal fun Context.previewNote(note: NotePrint) {
    try {
        val manager = getSystemService(PrintManager::class.java) ?: error("PrintManager")
        val defaults = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()
        manager.print(note.title, AndroidNotePrinter(this, note), defaults)
    } catch (e: Exception) {
        Toast.makeText(this, tr("Не удалось открыть печать"), Toast.LENGTH_LONG).show()
    }
}

/** Системный диалог запрашивает разметку повторно при смене бумаги или ориентации. */
internal class AndroidNotePrinter(private val context: Context, private val note: NotePrint) : PrintDocumentAdapter() {
    private var width = 0
    private var height = 0
    private val area = Rect()
    private var pages = emptyList<List<NotePrint.Row>>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun font(size: Int): Paint = paint.apply {
        textSize = size.toFloat()
        typeface = if (size > 11) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    internal fun layout(attributes: PrintAttributes): Int {
        val paper = PrintedPdfDocument(context, attributes)
        try {
            width = paper.pageWidth
            height = paper.pageHeight
            area.set(paper.pageContentRect)
        } finally {
            paper.close()
        }
        area.inset(24, 24)
        pages = note.pages(area.width(), area.height() - 18) { text, size ->
            font(size).measureText(text).toDouble()
        }
        return pages.size
    }

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, signal: CancellationSignal,
                          callback: LayoutResultCallback, extras: android.os.Bundle?) {
        if (signal.isCanceled) return callback.onLayoutCancelled()
        val count = try {
            layout(new)
        } catch (e: Exception) {
            return callback.onLayoutFailed(tr("Не удалось открыть печать"))
        }
        if (signal.isCanceled) return callback.onLayoutCancelled()
        val info = PrintDocumentInfo.Builder("Pin.pdf").setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(count).build()
        callback.onLayoutFinished(info, old != new)
    }

    internal fun selectedPages(ranges: Array<out PageRange>) =
        pages.indices.filter { index -> ranges.any { index in it.start..it.end } }

    internal fun drawPage(canvas: android.graphics.Canvas, index: Int) {
        canvas.save()
        try {
            canvas.translate(area.left.toFloat(), area.top.toFloat())
            for (row in pages[index]) canvas.drawText(row.text, 0f, row.baseline.toFloat(), font(row.size))
            canvas.drawText("${index + 1} / ${pages.size}", 0f, area.height().toFloat(), font(9))
        } finally {
            canvas.restore()
        }
    }

    private fun write(ranges: Array<out PageRange>, output: OutputStream, signal: CancellationSignal): Array<PageRange> {
        val written = mutableListOf<PageRange>()
        val pdf = PdfDocument()
        try {
            for (i in selectedPages(ranges)) {
                signal.throwIfCanceled()
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, i).create())
                try {
                    drawPage(page.canvas, i)
                } finally {
                    pdf.finishPage(page)
                }
                written.add(PageRange(i, i))
            }
            signal.throwIfCanceled()
            pdf.writeTo(output)
        } finally {
            pdf.close()
        }
        return written.toTypedArray()
    }

    override fun onWrite(ranges: Array<out PageRange>, destination: ParcelFileDescriptor, signal: CancellationSignal,
                         callback: WriteResultCallback) {
        kotlin.concurrent.thread(name = "pin-note-pdf") {
            val written = try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { write(ranges, it, signal) }
            } catch (e: android.os.OperationCanceledException) {
                return@thread callback.onWriteCancelled()
            } catch (e: Exception) {
                return@thread callback.onWriteFailed(tr("Не удалось напечатать заметку"))
            }
            if (signal.isCanceled) callback.onWriteCancelled() else callback.onWriteFinished(written)
        }
    }
}
