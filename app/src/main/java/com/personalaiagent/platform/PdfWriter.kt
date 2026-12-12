package com.personalaiagent.platform

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.TypefaceSpan
import com.personalaiagent.core.PdfBlock
import com.personalaiagent.core.PdfStyle
import java.io.ByteArrayOutputStream
import javax.inject.Inject

/**
 * A real PDF, written on the phone.
 *
 * Text is laid out with [StaticLayout], the same engine that shapes Arabic and
 * mixed Arabic/Latin lines on screen, so an RTL paragraph wraps and orders its
 * words correctly instead of printing as disconnected letters. Pages are A4 in
 * points (595 × 842), content is paginated line by line, and every page carries
 * a page number.
 *
 * This exists because PDF is binary and every other file tool writes text: with
 * no renderer, "make me a PDF" could only ever produce an HTML file.
 */
class PdfWriter @Inject constructor() {

    data class Result(val bytes: ByteArray, val pages: Int)

    fun render(title: String, blocks: List<PdfBlock>): Result = Session(title).render(blocks)

    /**
     * All mutable state lives here, so one injected [PdfWriter] can serve a
     * single-agent run and a team run at the same time without mixing pages.
     */
    private class Session(private val title: String) {

        private companion object {
            const val PAGE_WIDTH = 595
            const val PAGE_HEIGHT = 842
            const val MARGIN = 56f
            const val PAGE_BOTTOM = PAGE_HEIGHT - MARGIN - 18f
            const val CONTENT_WIDTH = PAGE_WIDTH - 2 * MARGIN
        }

        private val document = PdfDocument()
        private val body = TextPaint().apply {
            isAntiAlias = true
            color = Color.BLACK
        }
        private val heading = TextPaint().apply {
            isAntiAlias = true
            color = Color.BLACK
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        private val rule = Paint().apply {
            isAntiAlias = true
            color = Color.argb(255, 190, 190, 190)
            strokeWidth = 0.8f
        }
        private val codeCard = Paint().apply { color = Color.argb(255, 244, 246, 248) }

        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        private var y = MARGIN
        private var pageNumber = 0

        fun render(blocks: List<PdfBlock>): Result {
            try {
                startPage()
                if (title.isNotBlank()) {
                    draw(PdfBlock(PdfStyle.TITLE, title), styleOf(PdfStyle.TITLE, 0))
                }
                blocks.forEach { block -> draw(block, styleOf(block.style, block.level)) }
                finishPage()

                val output = ByteArrayOutputStream()
                document.writeTo(output)
                return Result(output.toByteArray(), pageNumber)
            } finally {
                page = null
                canvas = null
                document.close()
            }
        }

        private data class Style(
            val size: Float,
            val bold: Boolean = false,
            val mono: Boolean = false,
            val before: Float = 0f,
            val after: Float = 6f,
            val indent: Float = 0f,
        )

        private fun styleOf(style: PdfStyle, level: Int): Style = when (style) {
            PdfStyle.TITLE -> Style(size = 21f, bold = true, after = 16f)
            PdfStyle.HEADING1 -> Style(size = 16f, bold = true, before = 14f, after = 7f)
            PdfStyle.HEADING2 -> Style(size = 13.5f, bold = true, before = 11f, after = 5f)
            PdfStyle.HEADING3 -> Style(size = 12f, bold = true, before = 9f, after = 4f)
            PdfStyle.BODY -> Style(size = 11f, after = 6f, indent = level * 12f)
            PdfStyle.BULLET, PdfStyle.NUMBERED ->
                Style(size = 11f, after = 3f, indent = 12f + level * 14f)
            PdfStyle.CODE -> Style(size = 9.5f, mono = true, after = 3f, indent = 10f)
            PdfStyle.RULE -> Style(size = 1f, before = 4f, after = 8f)
        }

        private fun startPage() {
            finishPage()
            pageNumber += 1
            val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            val started = document.startPage(info)
            page = started
            canvas = started.canvas
            started.canvas.drawColor(Color.WHITE)
            y = MARGIN
        }

        private fun finishPage() {
            val current = page ?: return
            canvas?.let { drawFooter(it) }
            document.finishPage(current)
            page = null
            canvas = null
        }

        private fun drawFooter(target: Canvas) {
            val footer = TextPaint(body)
            footer.textSize = 8f
            footer.color = Color.argb(255, 130, 130, 130)
            footer.textAlign = Paint.Align.CENTER
            target.drawText(pageNumber.toString(), PAGE_WIDTH / 2f, PAGE_HEIGHT - MARGIN / 2f, footer)
        }

        private fun draw(block: PdfBlock, style: Style) {
            val target = canvas ?: return
            y += style.before

            if (block.style == PdfStyle.RULE) {
                target.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, rule)
                y += style.after
                return
            }

            val text = if (block.style == PdfStyle.BULLET) "•  ${block.text}" else block.text
            if (text.isBlank()) return

            val paint = TextPaint(if (style.bold) heading else body)
            paint.textSize = style.size
            paint.color = Color.BLACK
            paint.typeface = when {
                style.mono -> Typeface.create("monospace", Typeface.NORMAL)
                style.bold -> Typeface.create("sans-serif", Typeface.BOLD)
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }

            val rtl = isRtl(text)
            val width = (CONTENT_WIDTH - style.indent).toInt().coerceAtLeast(60)
            val spannable = styled(text)
            if (rtl) spannable.insert(0, "\u200F")
            if (style.indent > 0f) {
                spannable.setSpan(
                    LeadingMarginSpan.Standard(0, (style.indent - 8f).toInt().coerceAtLeast(0)),
                    0,
                    spannable.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }

            val layout = StaticLayout.Builder
                .obtain(spannable, 0, spannable.length, paint, width)
                .setAlignment(if (rtl) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(
                    if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR,
                )
                .setLineSpacing(1.5f, 1.18f)
                .setIncludePad(false)
                .build()

            // A heading is never left stranded at the bottom of a page.
            if (style.bold && y + layout.height + 36f > PAGE_BOTTOM && y > MARGIN + 1f) {
                startPage()
            }

            var firstLine = 0
            var drewCard = false
            while (firstLine < layout.lineCount) {
                val available = PAGE_BOTTOM - y
                val lineHeight = layout.getLineBottom(firstLine) - layout.getLineTop(firstLine)
                if (available < lineHeight) {
                    startPage()
                    drewCard = false
                    continue
                }
                var lastLine = firstLine
                while (lastLine < layout.lineCount &&
                    layout.getLineBottom(lastLine) - layout.getLineTop(firstLine) <= available
                ) {
                    lastLine += 1
                }
                if (lastLine == firstLine) lastLine = firstLine + 1

                if (block.style == PdfStyle.CODE && !drewCard) {
                    val cardHeight = (layout.getLineBottom(lastLine - 1) - layout.getLineTop(firstLine))
                    canvas?.drawRect(
                        MARGIN - 6f,
                        y - 3f,
                        PAGE_WIDTH - MARGIN + 6f,
                        y + cardHeight + 3f,
                        codeCard,
                    )
                    drewCard = true
                }

                val sliceTop = layout.getLineTop(firstLine)
                val height = layout.getLineBottom(lastLine - 1) - sliceTop
                val current = canvas ?: return
                current.save()
                current.clipRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + height)
                current.translate(MARGIN, y - sliceTop)
                layout.draw(current)
                current.restore()

                y += height + 1.5f
                firstLine = lastLine
                if (firstLine < layout.lineCount) {
                    startPage()
                    drewCard = false
                }
            }
            y += style.after
        }

        /**
         * `**bold**` and `` `code` `` become spans; the markers themselves are
         * removed so a printed page does not show asterisks.
         */
        private fun styled(text: String): SpannableStringBuilder {
            val out = SpannableStringBuilder()
            var index = 0
            while (index < text.length) {
                when {
                    text.startsWith("**", index) -> {
                        val end = text.indexOf("**", index + 2)
                        if (end < 0) {
                            out.append(text, index, text.length)
                            index = text.length
                        } else {
                            val start = out.length
                            out.append(text, index + 2, end)
                            out.setSpan(
                                StyleSpan(Typeface.BOLD),
                                start,
                                out.length,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                            )
                            index = end + 2
                        }
                    }
                    text[index] == '`' -> {
                        val end = text.indexOf('`', index + 1)
                        if (end < 0) {
                            out.append(text, index, text.length)
                            index = text.length
                        } else {
                            val start = out.length
                            out.append(text, index + 1, end)
                            out.setSpan(
                                TypefaceSpan("monospace"),
                                start,
                                out.length,
                                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                            )
                            index = end + 1
                        }
                    }
                    else -> {
                        out.append(text[index])
                        index += 1
                    }
                }
            }
            return out
        }

        /** Arabic/Hebrew paragraphs are the common case in this app's documents. */
        private fun isRtl(text: String): Boolean {
            var rtl = 0
            var ltr = 0
            for (char in text.take(240)) {
                when {
                    char in '\u0590'..'\u08FF' -> rtl += 1
                    char in 'A'..'Z' || char in 'a'..'z' || char in '\u00C0'..'\u024F' -> ltr += 1
                }
            }
            return rtl > ltr
        }
    }

}
