package com.sonnik.pin.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.sonnik.pin.data.DocumentRef
import com.sonnik.pin.data.Documents
import com.sonnik.pin.engine.Markdown

/** Скрываем и разделитель, даже если пользователь временно стёр всю подпись. */
internal fun DocumentRef.addressIn(text: String, docs: Documents?): IntRange? {
    if ('/' !in target) return null
    val start = range.first + if (embed) 3 else 2
    val end = range.last - 1
    val pipe = text.substring(start, end).indexOf('|')
    // Обычное имя с косой чертой должно оставаться доступным для ввода.
    if (pipe < 0 && docs?.byKey?.containsKey(target) != true && displayLabel(null) == label) return null
    return start until if (pipe < 0) end else start + pipe + 1
}

/** Стрелки обходят скрытый адрес. При разрушении скобок оставляем только видимый текст. */
internal fun TextFieldValue.noteLinkChange(next: TextFieldValue, docs: Documents? = null): TextFieldValue {
    if ("[[" !in text) return next
    val links = DocumentRef.parse(text)
    if (text == next.text) {
        fun skip(at: Int, from: Int): Int {
            for (ref in links) {
                val gap = ref.addressIn(text, docs) ?: continue
                if (at in gap) {
                    if (text[gap.last] != '|') return if (at == gap.first || at <= from) gap.first else gap.last + 1
                    return if (at < from) gap.first - 1 else gap.last + 1
                }
            }
            return at
        }
        val s = next.selection
        return next.copy(selection = TextRange(skip(s.start, selection.start), skip(s.end, selection.end)))
    }
    if (links.isEmpty()) return next
    val delta = next.text.length - text.length
    var first = 0
    while (first < minOf(text.length, next.text.length) && text[first] == next.text[first]) first++
    var end = text.length
    while (end > first && end + delta > first && text[end - 1] == next.text[end + delta - 1]) end--
    // При вставке поверх выделения два разных адреса могут иметь общий префикс «[[notes/».
    if (!selection.collapsed && first >= selection.min && end <= selection.max) {
        first = selection.min
        end = selection.max
    }
    val typed = next.text.substring(first, end + delta)
    var result = next
    fun removeHidden(start: Int, stop: Int) {
        if (start >= stop) return
        fun adjust(pos: Int) = pos - (pos - start).coerceIn(0, stop - start)
        val s = result.selection
        result = TextFieldValue(result.text.removeRange(start, stop), TextRange(adjust(s.start), adjust(s.end)))
    }
    for (ref in links.asReversed()) {
        val gap = ref.addressIn(text, docs) ?: continue
        if (first > ref.range.last || end <= gap.first - 2) continue
        val label = gap.last + 1
        if (first >= gap.first && end <= label && text[gap.last] == '|' && delta < 0) {
            // Backspace перед подписью не должен отвязывать адрес от заметки.
            return copy(selection = TextRange(gap.first - 1))
        }
        if (typed.none { it in "[]\r\n" }) {
            if (first >= label && end <= ref.range.last - 1 && text[gap.last] == '|') continue
            if (text[gap.last] != '|' && first >= gap.first && end <= label) {
                // У старой ссылки название подставлено для показа. При правке создаём явную подпись.
                val title = ref.displayLabel(docs?.byKey?.get(ref.target))
                val before = if (first == label) title else ""
                val after = if (end == gap.first) title else ""
                val alias = "|" + before + typed + after
                return TextFieldValue(text.replaceRange(label, label, alias), TextRange(label + alias.length - after.length))
            }
        }
        // Удаляем только уцелевшие части адреса. Правка может пересекать несколько ссылок.
        removeHidden(maxOf(gap.first, end) + delta, label + delta)
        removeHidden(gap.first, minOf(first, label))
    }
    return result
}

/** Диапазон включает уже набранные скобки и остаток названия справа от курсора. */
internal data class WikiInput(val start: Int, val end: Int, val query: String, val embed: Boolean) {
    fun replace(field: TextFieldValue, link: String) =
        TextFieldValue(field.text.replaceRange(start, end, link), TextRange(start + link.length))
}

internal fun TextFieldValue.wikiInput(): WikiInput? {
    val at = selection.start
    if (!selection.collapsed || at < 2) return null
    val start = text.lastIndexOf("[[", at - 2)
    if (start < 0) return null
    for (i in start + 2 until at) if (text[i] in "[]\r\n|") return null
    if (!DocumentRef.canLink(text, start)) return null
    val query = text.substring(start + 2, at)
    val close = text.indexOfAny(charArrayOf('[', ']', '\r', '\n'), at)
    val end = if (close >= 0 && text.startsWith("]]", close)) close + 2 else at
    // При попадании в старый адрес подсказка «+ Заметка» не должна показывать UUID.
    if ('/' in query && end > at) {
        val link = text.substring(start, end)
        if (DocumentRef.parse(link).singleOrNull()?.addressIn(link, null) != null) return null
    }
    return WikiInput(start, end, query, text.getOrNull(start - 1) == '!')
}

/** Вынесенные за скобки пробелы сохраняют границы слов при выделении двойным касанием. */
internal fun TextFieldValue.selectedNoteLink(): WikiInput? {
    var start = selection.min
    var end = selection.max
    while (start < end && text[start].isWhitespace()) start++
    while (end > start && text[end - 1].isWhitespace()) end--
    // Перед [[ восклицательный знак превратил бы ссылку во вставку содержимого.
    if (start == end || text.getOrNull(start - 1) == '!' || !DocumentRef.canLink(text, start)) return null
    val label = text.substring(start, end)
    if (label.any { it in "[]\r\n" } || DocumentRef.parse(text).any { it.range.first < end && it.range.last >= start }) return null
    return WikiInput(start, end, label, false)
}

/** Кнопка оборачивает выделение или ставит курсор между скобками, не дублируя открытую ссылку. */
internal fun TextFieldValue.insertWikiLink(embed: Boolean = false): TextFieldValue {
    if (wikiInput() != null) return this
    val left = if (embed) "![[" else "[["
    val body = text.substring(selection.min, selection.max)
    return TextFieldValue(text.replaceRange(selection.min, selection.max, left + body + "]]"),
        TextRange(selection.min + left.length + body.length))
}

/** Общий ввод для заметок и описаний. Перемещение курсора, составной ввод и вставку готового текста не меняем. */
internal fun TextFieldValue.markdownChange(next: TextFieldValue): TextFieldValue {
    if (!next.selection.collapsed || next.text == text || next.composition != null) return next
    val at = next.selection.start
    Markdown.continueList(text, next.text, at)?.let { return TextFieldValue(it.first, TextRange(it.second)) }
    if (!selection.collapsed) return next
    val before = selection.start
    val delta = at - before
    if (delta !in -1..2 || delta != next.text.length - text.length) return next
    if (delta == -1 && before >= 2 && text.startsWith("[[]]", before - 2) &&
        next.text == text.removeRange(at, before) && DocumentRef.canLink(text, before - 2)) {
        return TextFieldValue(text.removeRange(before - 2, before + 2), TextRange(before - 2))
    }
    if (delta <= 0 || next.text[at - 1] !in "[]" ||
        !next.text.regionMatches(0, text, 0, before) ||
        !next.text.regionMatches(at, text, before, text.length - before)) return next
    if (at >= 2 && next.text.startsWith("[[", at - 2) && !next.text.startsWith("]]", at) &&
        DocumentRef.canLink(next.text, at - 2)) {
        return TextFieldValue(next.text.replaceRange(at, at, "]]"), TextRange(at))
    }
    // При ручном вводе закрывающих скобок проходим через уже вставленные.
    if (text.getOrNull(before) == ']' && next.text.substring(before, at) == "]".repeat(delta)) {
        val close = if (text.startsWith("]]", before)) before else before - 1
        if (close >= 0 && text.startsWith("]]", close) && at <= close + 2 &&
            copy(selection = TextRange(close)).wikiInput() != null) return copy(selection = TextRange(at))
    }
    return next
}
