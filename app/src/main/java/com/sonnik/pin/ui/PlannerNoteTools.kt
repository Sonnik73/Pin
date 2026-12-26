package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteWrap(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
internal fun NoteOutline(items: List<DocumentRef.Companion.Heading>, jump: (DocumentRef.Companion.Heading) -> Unit) {
    var show by remember { mutableStateOf(false) }
    Box {
        NoteAction(PinIcons.Outline, tr("Оглавление")) { show = true }
        DropdownMenu(show, { show = false }, Modifier.widthIn(max = 300.dp)) {
            for (item in items) DropdownMenuItem({
                Text(item.title, Modifier.padding(start = ((item.level - 1) * 10).dp), maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }, { show = false; jump(item) })
        }
    }
}

@Composable
internal fun NoteFields(note: NoteDraft, field: TextFieldValue, titleFocus: FocusRequester, bodyFocus: FocusRequester,
    title: (String) -> Unit, change: (TextFieldValue) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography
    val titleStyle = style.headlineSmall.copy(color = colors.onSurface, fontWeight = FontWeight.Bold)
    val titleHint = tr("Название")
    val hint = tr("Текст заметки · [[ для ссылки")
    val cursor = SolidColor(colors.primary)
    BasicTextField(if (note.title == tr("Без названия")) "" else note.title, title,
        Modifier.fillMaxWidth().focusRequester(titleFocus).semantics { contentDescription = titleHint },
        textStyle = titleStyle, cursorBrush = cursor, singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { bodyFocus.requestFocus() }),
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                if (note.title.isEmpty() || note.title == tr("Без названия")) Text(titleHint,
                    style = titleStyle, color = colors.onSurfaceVariant)
                input()
            }
        })
    val transform = remember(colors.primary, field.selection) { NoteMarkup(colors.primary, field.selection) }
    BasicTextField(field, change, Modifier.fillMaxWidth().focusRequester(bodyFocus).semantics { contentDescription = hint },
        textStyle = style.bodyLarge.copy(color = colors.onSurface), cursorBrush = cursor, visualTransformation = transform,
        decorationBox = { input ->
            Box(Modifier.fillMaxWidth().heightIn(min = 140.dp)) {
                if (field.text.isEmpty()) Text(hint, style = style.bodyLarge, color = colors.onSurfaceVariant)
                input()
            }
        })
}

/**
 * [[notes/идентификатор|Смета]] выглядит как [[Смета]], пока курсор снаружи.
 * В буфере, копировании и синхронизации остаётся исходный Markdown. Ссылки в коде не меняем.
 */
internal class NoteMarkup(private val ink: Color, private val selection: TextRange) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val refs = DocumentRef.parse(text.text)
        val hidden = refs.mapNotNull { ref ->
            val start = ref.range.first + if (ref.embed) 3 else 2
            val label = ref.range.last - 1 - ref.label.length
            if (label <= start || text.text[label - 1] != '|' || '/' !in ref.target ||
                selection.min <= ref.range.last && selection.max > ref.range.first) null
            else start until label
        }
        val offsets = if (hidden.isEmpty()) OffsetMapping.Identity else LinkOffsets(hidden)
        val formatted = buildAnnotatedString {
            var next = 0
            for (gap in hidden) {
                append(text.subSequence(next, gap.first))
                next = gap.last + 1
            }
            append(text.subSequence(next, text.length))
            for (h in DocumentRef.outline(text.text)) {
                val end = text.text.indexOfAny(charArrayOf('\r', '\n'), h.offset)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), offsets.originalToTransformed(h.offset),
                    if (end < 0) length else offsets.originalToTransformed(end))
            }
            for (ref in refs) addStyle(SpanStyle(color = ink), offsets.originalToTransformed(ref.range.first),
                offsets.originalToTransformed(ref.range.last + 1))
        }
        return TransformedText(formatted, offsets)
    }

    private class LinkOffsets(gaps: List<IntRange>) : OffsetMapping {
        private val starts = IntArray(gaps.size)
        private val shown = IntArray(gaps.size)
        private val removed = IntArray(gaps.size)

        init {
            var count = 0
            for ((i, gap) in gaps.withIndex()) {
                starts[i] = gap.first
                shown[i] = gap.first - count
                count += gap.last + 1 - gap.first
                removed[i] = count
            }
        }

        // Номер последнего скрытого фрагмента, начало которого не правее курсора.
        private fun IntArray.previous(at: Int) = binarySearch(at).let { if (it < 0) -it - 2 else it }

        override fun originalToTransformed(offset: Int): Int {
            val i = starts.previous(offset)
            return if (i < 0) offset else maxOf(shown[i], offset - removed[i])
        }

        override fun transformedToOriginal(offset: Int): Int {
            val i = shown.previous(offset)
            return if (i < 0) offset else offset + removed[i]
        }
    }
}

@Composable
internal fun NoteTools(link: () -> Unit, task: () -> Unit, list: (Boolean) -> Unit, insert: (String, String) -> Unit,
    voice: @Composable ((String) -> Unit) -> Unit) {
    var extra by remember { mutableStateOf(false) }
    val commands = listOf(
        tr("Полужирный") to ("**" to "**"), tr("Курсив") to ("*" to "*"),
        tr("Заголовок") to ("## " to ""), tr("Цитата") to ("> " to ""),
        tr("Таблица") to ("| A | B |\n| --- | --- |\n|  |  |\n" to ""),
        tr("Встроить заметку") to ("![[" to ""),
    )
    HorizontalDivider()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 480.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (compact) Arrangement.SpaceEvenly else Arrangement.Center) {
            val label = tr("Ссылка")
            IconButton(link, Modifier.semantics { contentDescription = label }) {
                Text("[[ ]]", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            }
            NoteAction(PinIcons.Check, tr("Пункт с флажком")) { list(true) }
            if (!compact) {
                NoteAction(PinIcons.Outline, tr("Маркированный список")) { list(false) }
                for ((i, symbol) in listOf("B", "I", "H2").withIndex()) {
                    val (name, value) = commands[i]
                    IconButton({ insert(value.first, value.second) }, Modifier.semantics { contentDescription = name }) {
                        Text(symbol, fontWeight = FontWeight.Bold)
                    }
                }
            }
            PinTextButton(task, contentPadding = PaddingValues(horizontal = 4.dp)) {
                Text(tr("В задачу"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            voice { insert(it, "") }
            Box {
                NoteAction(Icons.Default.Add, tr("Форматирование")) { extra = true }
                DropdownMenu(extra, { extra = false }) {
                    if (compact) DropdownMenuItem({ Text(tr("Маркированный список")) }, { extra = false; list(false) })
                    for ((name, value) in commands.drop(if (compact) 0 else 3)) {
                        DropdownMenuItem({ Text(name) }, { extra = false; insert(value.first, value.second) })
                    }
                }
            }
        }
    }
}
