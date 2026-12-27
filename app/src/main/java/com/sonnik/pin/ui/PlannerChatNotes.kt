package com.sonnik.pin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Markdown.Block
import com.sonnik.pin.engine.Markdown.Inline
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream

/** Обе платформы выбирают файл своим диалогом. Поток открывается в фоне и только для чтения. */
@Composable
internal fun ChatNotesButton(
    entries: Collection<EntryEntity>, events: List<JournalEntity>,
    save: suspend (List<ChatNote>) -> Int, onAdded: () -> Unit,
    filePicker: @Composable (picked: (openStream: () -> InputStream) -> Unit) -> () -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    val title = tr("Заметки из переписки")
    PinOutlinedButton({ open = true }, Modifier.fillMaxWidth()) { Text(title) }
    if (!open) return
    val scope = rememberCoroutineScope()
    var batch by remember { mutableStateOf<List<ChatNote>>(emptyList()) }
    var linked by remember { mutableStateOf<List<ChatNote>>(emptyList()) }
    var include by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf<Int?>(null) }
    val choose = filePicker { stream ->
        busy = true
        problem = null
        scope.launch {
            try {
                val notes = withContext(Dispatchers.IO) { stream().use(ChatNotes::read) }
                linked = try {
                    withContext(Dispatchers.Default) { ChatNotes.withTasks(notes, entries, events) }
                } catch (_: ChatNotes.TooLarge) {
                    problem = tr("Слишком много связанных дел. Заметки можно добавить без ссылок на задачи.")
                    notes
                }
                batch = notes
            } catch (e: CancellationException) {
                throw e
            } catch (_: ChatNotes.TooLarge) {
                problem = tr("В ZIP допустимо до 100 заметок, до 256 КБ каждая и до 4 МБ текста всего.")
            } catch (_: Exception) {
                problem = tr("Не удалось прочитать ZIP. Нужны только файлы .md в Pin/notes/ с первой строкой «# Название», в UTF-8 и без пароля.")
            } finally { busy = false }
        }
    }
    fun close() {
        if (busy) return
        open = false
        if ((added ?: 0) > 0) onAdded()
    }
    val notes = if (include) linked else batch
    val result = added
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(title) },
        text = {
            Column(Modifier.width(400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                when {
                    result != null -> Text(tr("Добавлено заметок: {0}. Пропущено совпадений: {1}.", result, notes.size - result))
                    notes.isEmpty() -> ChatInstructions()
                    else -> ChatPreview(notes, linked != batch, include) { include = it }
                }
            }
        },
        dismissButton = {
            if (result == null) PinTextButton(::close, enabled = !busy) { Text(tr("Отмена")) }
        },
        confirmButton = {
            when {
                result != null -> PinButton(::close) { Text(tr("Готово")) }
                notes.isEmpty() -> PinButton({
                    try { choose() } catch (_: Exception) { problem = tr("Не удалось прочитать файл") }
                }, enabled = !busy) { Text(tr("Выбрать ZIP")) }
                else -> PinButton({
                    busy = true
                    problem = null
                    scope.launch {
                        try { added = save(notes) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { problem = tr("Не удалось сохранить заметку") }
                        finally { busy = false }
                    }
                }, enabled = !busy) { Text(tr("Добавить заметки")) }
            }
        },
    )
}

@Composable
private fun ChatInstructions() {
    var show by remember { mutableStateOf(false) }
    val prompt = ChatNotes.prompt
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(tr("Вставьте запрос в чат с нейросетью, которая умеет создавать ZIP. В заметки войдут итоги, история по дням и выполненные дела.")) }
        item { CopyExample(tr("Скопировать запрос"), prompt) }
        item { Text(tr("Pin копирует только шаблон. Не отправляйте нейросети свой Pin.zip. Перед передачей переписки уберите личные данные.")) }
        item { Text(tr("Скачайте полученный ZIP, выберите его здесь и проверьте заметки перед добавлением.")) }
        item { PinTextButton({ show = !show }) { Text(if (show) tr("Скрыть запрос") else tr("Показать запрос")) } }
        if (show) item { Text(prompt, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun ChatPreview(notes: List<ChatNote>, canLink: Boolean, include: Boolean, toggle: (Boolean) -> Unit) {
    val bodies = remember(notes) { notes.map { DocumentRef.readableLinks(DocumentRef.previewBody(it.draft.body)) } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text(tr("Заметок в ZIP: {0}. Существующие записи останутся без изменений.", notes.size)) }
        if (canLink) item {
            Row(Modifier.fillMaxWidth().toggleable(include, role = Role.Checkbox, onValueChange = toggle)
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(include, onCheckedChange = null)
                Spacer(Modifier.width(10.dp))
                Text(tr("Добавить ссылки на все задачи, выполненные в Pin в эти дни"))
            }
        }
        for ((index, note) in notes.withIndex()) {
            item {
                HorizontalDivider()
                Text(note.draft.title, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
                if (note.draft.folder.isNotEmpty()) Text(note.draft.folder, style = MaterialTheme.typography.labelMedium)
            }
            // Ограничиваем высоту отдельных блоков текста, сохраняя границы абзацев.
            val body = bodies[index]
            var start = 0
            while (start < body.length) {
                val cut = minOf(body.length, start + 3000)
                val end = if (cut == body.length) cut else {
                    val newline = body.lastIndexOf('\n', cut)
                    when {
                        newline > start -> newline + 1
                        body[cut].isLowSurrogate() -> cut - 1
                        else -> cut
                    }
                }
                val from = start
                item { NoteSnapshotText(body.substring(from, end)) }
                start = end
            }
        }
    }
}

/** В предпросмотре нет активных ссылок, встраивания и действий с задачами. */
@Composable
internal fun NoteSnapshotText(body: String) {
    val ink = MaterialTheme.colorScheme.primaryInk
    val text = remember(body, ink) {
        buildAnnotatedString {
            fun render(spans: List<Inline>) {
                for (span in spans) when (span) {
                    is Inline.Mention -> append(span.label)
                    is Inline.Bold, is Inline.BoldItalic -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(span.text) }
                    is Inline.Link -> append(if (span.text == span.url) span.text else span.text + " (" + span.url + ")")
                    else -> append(span.text)
                }
            }
            for (block in Markdown.parse(body)) {
                if (length > 0) append('\n')
                when (block) {
                    is Block.Heading -> withStyle(SpanStyle(color = ink, fontWeight = FontWeight.Bold)) {
                        if (length > 0) append('\n')
                        render(block.inlines)
                    }
                    is Block.Paragraph -> render(block.inlines)
                    is Block.Item -> { append(block.marker + " "); render(block.inlines) }
                    is Block.Task -> { append(if (block.checked) "☑ " else "☐ "); render(block.inlines) }
                    is Block.Quote -> { append("│ "); render(block.inlines) }
                    is Block.Code -> append(block.text)
                    Block.Rule -> append("────")
                }
            }
        }
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}
