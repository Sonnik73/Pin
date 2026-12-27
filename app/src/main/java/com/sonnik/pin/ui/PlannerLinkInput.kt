package com.sonnik.pin.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.sonnik.pin.data.DocumentRef
import com.sonnik.pin.engine.Markdown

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
    return WikiInput(start, end, query, text.getOrNull(start - 1) == '!')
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
