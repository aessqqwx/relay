package app.relay.printing

import android.content.Context
import android.graphics.Paint
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.pdf.PrintedPdfDocument
import android.graphics.text.LineBreaker
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.*

/** A snapshot for Android's print spooler. No temporary file or network access in Relay. */
internal class TextDocument(
    private val context: Context,
    private val text: String,
) : PrintDocumentAdapter() {
    private val scope = MainScope()
    private var plan: Plan? = null

    private class Plan(
        val attributes: PrintAttributes,
        val layout: StaticLayout,
        val starts: List<Int>,
    )

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal,
        callback: LayoutResultCallback,
        extras: Bundle?,
    ) {
        plan = null
        scope.launch {
            val result = try {
                withContext(Dispatchers.Default) { paginate(newAttributes, cancellationSignal) }
            } catch (e: Exception) {
                if (cancellationSignal.isCanceled || !isActive) callback.onLayoutCancelled()
                else callback.onLayoutFailed("Проверь формат бумаги или сократи текст")
                return@launch
            }
            if (cancellationSignal.isCanceled) {
                callback.onLayoutCancelled()
                return@launch
            }
            plan = result
            val info = PrintDocumentInfo.Builder("Relay.pdf")
                .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                .setPageCount(result.starts.size)
                .build()
            callback.onLayoutFinished(info, oldAttributes != newAttributes)
        }
    }

    private inline fun <T> withPdf(attributes: PrintAttributes, block: (PrintedPdfDocument) -> T): T {
        val pdf = PrintedPdfDocument(context, attributes)
        return try {
            block(pdf)
        } finally {
            pdf.close()
        }
    }

    private fun paginate(attributes: PrintAttributes, signal: CancellationSignal): Plan {
        signal.throwIfCanceled()
        // PrintedPdfDocument uses points, independent of screen density and printer DPI.
        val rect = withPdf(attributes) { it.pageContentRect }
        val width = rect.width() - 2 * INSET
        val height = rect.height() - 2 * INSET
        require(width >= 24 && height >= 24)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 12f }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setBreakStrategy(LineBreaker.BREAK_STRATEGY_SIMPLE)
            .setLineSpacing(1.5f, 1f)
            .build()
        val starts = mutableListOf(0)
        for (line in 0 until layout.lineCount) {
            signal.throwIfCanceled()
            if (layout.getLineBottom(line) - layout.getLineTop(starts.last()) > height) {
                require(line > starts.last() && starts.size < MAX_PAGES)
                starts.add(line)
            }
        }
        return Plan(attributes, layout, starts)
    }

    override fun onWrite(
        pages: Array<out PageRange>,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal,
        callback: WriteResultCallback,
    ) {
        val current = plan
        scope.launch {
            val written = try {
                ParcelFileDescriptor.AutoCloseOutputStream(destination).use { output ->
                    withContext(Dispatchers.IO) {
                        val document = checkNotNull(current)
                        val selected = document.starts.indices.filter { index ->
                            pages.any { index in it.start..it.end }
                        }
                        require(selected.isNotEmpty())
                        withPdf(document.attributes) { pdf ->
                            for (index in selected) {
                                ensureActive()
                                cancellationSignal.throwIfCanceled()
                                val page = pdf.startPage(index)
                                try {
                                    val layout = document.layout
                                    val top = layout.getLineTop(document.starts[index])
                                    val next = document.starts.getOrNull(index + 1) ?: layout.lineCount
                                    val bottom = layout.getLineBottom(next - 1)
                                    val canvas = page.canvas
                                    canvas.translate(INSET.toFloat(), INSET.toFloat())
                                    canvas.clipRect(0, 0, layout.width, bottom - top)
                                    canvas.translate(0f, -top.toFloat())
                                    layout.draw(canvas)
                                } finally {
                                    pdf.finishPage(page)
                                }
                            }
                            cancellationSignal.throwIfCanceled()
                            pdf.writeTo(output)
                        }
                        selected.map { PageRange(it, it) }.toTypedArray()
                    }
                }
            } catch (e: Exception) {
                if (cancellationSignal.isCanceled || !isActive) callback.onWriteCancelled()
                else callback.onWriteFailed("Не удалось подготовить документ")
                return@launch
            }
            if (cancellationSignal.isCanceled) callback.onWriteCancelled()
            else callback.onWriteFinished(written)
        }
    }

    override fun onFinish() {
        scope.cancel()
        plan = null
    }

    private companion object {
        const val INSET = 18
        const val MAX_PAGES = 250
    }
}
