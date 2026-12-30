package com.sonnik.pin.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.tr

/** Вставка разметки у курсора: в начало строки (заголовок) или вокруг выделения (жирный, курсив). */
private fun TextFieldValue.linePrefix(prefix: String): TextFieldValue {
    val start = text.lastIndexOf('\n', (selection.start - 1).coerceAtLeast(0)).let { if (selection.start == 0) 0 else it + 1 }
    val newText = text.substring(0, start) + prefix + text.substring(start)
    return copy(text = newText, selection = TextRange(selection.start + prefix.length, selection.end + prefix.length))
}

private fun TextFieldValue.wrap(left: String, right: String, placeholder: String): TextFieldValue {
    val sel = selection
    val inner = if (sel.collapsed) placeholder else text.substring(sel.min, sel.max)
    val newText = text.substring(0, sel.min) + left + inner + right + text.substring(sel.max)
    return copy(text = newText, selection = TextRange(sel.min + left.length, sel.min + left.length + inner.length))
}

/**
 * Описание в markdown: правка с панелью разметки и предпросмотр, где чекбоксы отмечаются нажатием.
 * Есть [people] — строке можно поручить человека: кнопка «👤 кому» — строке под курсором (не чекбокс — станет им),
 * «Кому» у строки в предпросмотре — этой строке; в текст пишется «[[Имя]]».
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MarkdownField(
    body: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = tr("Описание"),
    people: List<com.sonnik.pin.data.PersonEntity> = emptyList(),
    listButtonsInPreview: Boolean = false,
) {
    var preview by rememberSaveable { mutableStateOf(body.isNotBlank()) }
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) { mutableStateOf(TextFieldValue(body)) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    var focusAfterInsert by remember { mutableStateOf(false) }
    // Кому поручаем: строка под курсором (-2) или строка предпросмотра (номер строки); -1 — окно закрыто.
    var assignLine by rememberSaveable { mutableIntStateOf(-1) }
    if (value.text != body) value = value.copy(text = body, selection = TextRange(body.length))
    fun update(v: TextFieldValue) {
        value = v
        onChange(v.text)
    }

    fun insertItem(checkbox: Boolean) {
        val (text, cursor) = Markdown.insertListItem(value.text, if (preview) null else value.selection.min, checkbox)
        update(TextFieldValue(text, TextRange(cursor)))
        preview = false
        focusAfterInsert = true
    }

    val docs = LocalDocuments.current?.documents
    // Набор с клавиатуры: Enter после пункта списка продолжает список.
    fun typed(v: TextFieldValue) {
        update(value.markdownChange(value.noteLinkChange(v, docs)))
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // Если подпись и переключатель не помещаются в строку (крупный шрифт), переключатель уходит ниже.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.padding(top = 8.dp, end = 8.dp),
            )
            // Без галочки в кнопках — так они уже и подпись слева не переносится по слогам.
            SingleChoiceSegmentedButtonRow {
                SegmentedButton(selected = !preview, onClick = { preview = false }, shape = segmentShape(0, 2), icon = {}) {
                    Text(tr("Текст"), maxLines = 1, softWrap = false)
                }
                SegmentedButton(selected = preview, onClick = { preview = true }, shape = segmentShape(1, 2), icon = {}) {
                    Text(tr("Просмотр"), maxLines = 1, softWrap = false)
                }
            }
        }
        if (!preview || listButtonsInPreview) {
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                ToolButton(tr("☐ пункт")) { insertItem(checkbox = true) }
                ToolButton(tr("• список")) { insertItem(checkbox = false) }
                if (!preview) {
                    if (LocalDocuments.current != null) ToolButton(tr("Ссылка Pin")) {
                        update(value.insertWikiLink())
                        focusAfterInsert = true
                    }
                    ToolButton(tr("Заголовок")) { update(value.linePrefix("## ")) }
                    ToolButton(tr("Ж"), bold = true) { update(value.wrap("**", "**", tr("жирный"))) }
                    ToolButton(tr("К")) { update(value.wrap("*", "*", tr("курсив"))) }
                    ToolButton(tr("Ссылка")) { update(value.wrap("[", "](https://)", tr("текст"))) }
                    if (people.isNotEmpty()) ToolButton(tr("👤 кому")) { assignLine = -2 }
                }
            }
        }
        if (preview) {
            MarkdownView(
                text = body,
                onToggle = { line -> update(TextFieldValue(Markdown.toggleTask(body, line))) },
                onAssign = if (people.isEmpty()) null else { line -> assignLine = line },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 96.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                    .clickable(enabled = body.isBlank()) { preview = false }
                    .padding(12.dp),
            )
        } else {
            OutlinedTextField(
                value = value,
                onValueChange = ::typed,
                visualTransformation = NoteMarkup(MaterialTheme.colorScheme.primary, docs),
                placeholder = { Text(tr("- [ ] подпункт\n**жирный**, *курсив*, [ссылка](https://…)")) },
                minLines = 5,
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            WikiSuggestions(value, ::update)
            if (focusAfterInsert) LaunchedEffect(Unit) {
                focus.requestFocus()
                keyboard?.show()
                focusAfterInsert = false
            }
        }
    }
    if (assignLine != -1) {
        val line = assignLine
        val lookup = LocalPeople.current
        fun isPerson(name: String) = people.any { !it.deleted && Markdown.sameName(it.name, name) }
        PersonPickerDialog(
            people = people,
            title = if (line >= 0) tr("Кто выполняет") else tr("Кому поручить строку"),
            selected = if (line >= 0) lookup.assignedOn(body, line) else null,
            onPick = { id ->
                val name = people.firstOrNull { it.id == id }?.let(com.sonnik.pin.data.Assignments::mention)
                if (line >= 0) {
                    update(TextFieldValue(Markdown.setMention(body, line, name, ::isPerson)))
                } else {
                    // Строка под курсором; курсор — сразу после имени.
                    Markdown.insertMention(value.text, value.selection.end, name.orEmpty(), ::isPerson)?.let { (text, cursor) ->
                        update(TextFieldValue(text, TextRange(cursor)))
                    }
                }
                assignLine = -1
            },
            onDismiss = { assignLine = -1 },
        )
    }
}

@Composable
private fun ToolButton(label: String, bold: Boolean = false, onClick: () -> Unit) {
    PinTextButton(onClick = onClick) { Text(label, fontWeight = if (bold) FontWeight.Bold else null) }
}

/**
 * Свойства окна правки с полями ввода. Обычное окно поверх экрана не уменьшается под клавиатуру,
 * и набираемый текст уходит за неё; без «decorFitsSystemWindows» окно получает размеры клавиатуры.
 */
val KeyboardAwareDialog = androidx.compose.ui.window.DialogProperties(decorFitsSystemWindows = false)

/** Отступы окна от клавиатуры и системных панелей — к [KeyboardAwareDialog]. */
fun Modifier.keyboardAware(): Modifier = this.safeDrawingPadding().padding(vertical = 8.dp)
