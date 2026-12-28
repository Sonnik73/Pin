package com.sonnik.pin.data

import com.sonnik.pin.engine.Markdown

/** Один снимок заметки для предпросмотра и печати. Размеры в типографских пунктах. */
class NotePrint(val title: String, private val lines: List<Line>) {
    data class Line(val text: String, val size: Int = 11)
    data class Row(val text: String, val size: Int, val baseline: Int)

    /** Ширину строки измеряет тот же шрифт, которым платформа будет её печатать. */
    fun pages(width: Int, height: Int, measure: (String, Int) -> Double): List<List<Row>> {
        require(width > 0 && height >= 24)
        val pages = mutableListOf<List<Row>>()
        var page = mutableListOf<Row>()
        var y = 0
        for ((text, size) in lines) {
            val step = size + 6
            if (text.isBlank()) {
                if (y > 0) y += step
                continue
            }
            var start = 0
            while (start < text.length) {
                if (y + step > height) {
                    pages.add(page)
                    page = mutableListOf()
                    y = 0
                }
                // Не измеряем весь остаток длинной строки на каждом переносе.
                var low = start
                var high = minOf(text.length, start + width + 1)
                while (low < high) {
                    val mid = (low + high + 1) ushr 1
                    if (measure(text.substring(start, mid), size) <= width) low = mid else high = mid - 1
                }
                var end = low
                if (end < text.length && text[end].isLowSurrogate()) end--
                if (end <= start) end = text.offsetByCodePoints(start, 1)
                if (end < text.length && !text[end].isWhitespace()) {
                    val space = start + text.substring(start, end).lastIndexOf(' ')
                    if (space > start) end = space
                }
                page.add(Row(text.substring(start, end), size, y + size + 1))
                y += step
                start = end
                while (start < text.length && text[start].isWhitespace()) start++
            }
        }
        if (page.isNotEmpty() || pages.isEmpty()) pages.add(page)
        return pages
    }

    companion object {
        fun from(note: NoteDraft, docs: Documents): NotePrint {
            val title = note.title.ifBlank { com.sonnik.pin.engine.tr("Без названия") }
            val lines = mutableListOf(Line(title, 18))
            val body = DocumentRef.readableLinks(DocumentRef.previewBody(note.body), docs)
            var fence = ""
            for (row in body.lineSequence()) {
                val raw = row.trimStart()
                if (fence.isNotEmpty()) {
                    if (raw.startsWith(fence)) fence = "" else lines.add(Line(row.replace("\t", "    ")))
                    continue
                }
                if (raw.startsWith("~~~") || raw.startsWith("```")) {
                    fence = raw.take(3)
                    continue
                }
                val indent = " ".repeat((row.length - raw.length).coerceAtMost(12))
                lines += when (val b = Markdown.parse(row).firstOrNull()) {
                    is Markdown.Block.Heading -> Line(Markdown.plain(b.inlines), 14)
                    is Markdown.Block.Item -> Line(indent + b.marker + " " + Markdown.plain(b.inlines))
                    is Markdown.Block.Task -> Line(indent + (b.number?.plus(" ") ?: "") +
                        (if (b.checked) "[x] " else "[ ] ") + Markdown.plain(b.inlines))
                    is Markdown.Block.Paragraph -> Line(Markdown.plain(b.inlines))
                    is Markdown.Block.Quote -> Line("    " + Markdown.plain(b.inlines))
                    else -> Line(row)
                }
            }
            return NotePrint(title, lines)
        }
    }
}
