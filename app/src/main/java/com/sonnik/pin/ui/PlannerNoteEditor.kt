package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.UUID

private enum class EditMode { WRITE, PREVIEW, OPTIONS, HISTORY, TASK, FILES }

private class NoteBuffer(val id: String, initial: NoteDraft, val save: (NoteEdit) -> Unit) {
    var base = initial
    var value by mutableStateOf(initial)
    var text by mutableStateOf(TextFieldValue(initial.body))
    var pending: NoteDraft? = null
    fun flush() {
        if (value == base) return
        save(NoteEdit(id, base, value))
        pending = value
        base = value
    }
    fun replace(next: NoteDraft) {
        text = TextFieldValue(next.body, TextRange(next.body.length))
        value = next
    }
    fun accept(stored: NoteDraft) {
        if (pending != null) {
            val p = requireNotNull(pending)
            if (stored.body != p.body || stored.title != p.title.trim().ifBlank { tr("Без названия") } ||
                stored.tags != Tags.normalize(Tags.parse(p.tags)) || stored.metadata() != p.metadata()) return
            // До окончания ввода оставляем пробел в конце названия и разделитель тегов.
            pending = null
            return
        }
        if (value == base && base != stored) {
            if (value.body != stored.body) replace(stored) else value = stored
            base = stored
        }
    }
}

@Composable
internal fun NoteEditor(
    id: String, stored: NoteDraft, entry: EntryEntity?, notes: Map<String, NoteDraft>, folders: Map<String, NoteDraft>,
    entries: Collection<EntryEntity>, people: List<PersonEntity>, today: Long, desktop: Boolean,
    heading: String, clearHeading: () -> Unit, close: () -> Unit, graph: () -> Unit, save: (NoteEdit) -> Unit,
    voice: @Composable ((String) -> Unit) -> Unit, files: @Composable (EntryEntity) -> Unit,
) {
    val access = LocalDocuments.current ?: return
    val docs = access.documents
    val buffer = remember(id) { NoteBuffer(id, stored, save) }
    val note = buffer.value
    val field = buffer.text
    var mode by remember { mutableStateOf(if (heading.isNotBlank() || note.trashed || note.body.isNotBlank()) EditMode.PREVIEW else EditMode.WRITE) }
    LaunchedEffect(heading, note.trashed) {
        if (heading.isNotBlank() || note.trashed) mode = EditMode.PREVIEW
    }
    val scroll = rememberScrollState()
    LaunchedEffect(stored) { buffer.accept(stored) }
    LaunchedEffect(note) { delay(400); buffer.flush() }
    val active = LocalPaneVisible.current
    LaunchedEffect(active) { if (!active) buffer.flush() }
    val navigation = LocalNotes.current
    DisposableEffect(buffer, navigation) {
        val flush = buffer::flush
        navigation?.flushEditor = flush
        onDispose {
            if (navigation != null && navigation.flushEditor === flush) navigation.flushEditor = null
            buffer.flush()
        }
    }
    LaunchedEffect(mode, heading) { scroll.scrollTo(0) }
    fun update(next: TextFieldValue) {
        buffer.text = next
        buffer.value = buffer.value.copy(body = next.text)
    }
    fun insert(raw: String, after: String = "", start: Int = field.selection.min, end: Int = field.selection.max) {
        val selected = if (after.isBlank()) "" else field.text.substring(start, end)
        update(TextFieldValue(field.text.replaceRange(start, end, raw + selected + after), TextRange(start + raw.length + selected.length)))
    }
    fun leave(next: NoteDraft) {
        buffer.value = next
        buffer.flush()
        close()
    }
    val templates = remember(notes) { notes.values.filter { it.template && !it.archived && !it.trashed } }
    val ranked = remember(entries) { Tags.ranked(entries.filter { !it.deleted && it.inOrdinarySearch }.flatMap { it.tagList }) }
    val at = field.selection.min
    val end = field.selection.max
    val item = if (mode == EditMode.TASK) Markdown.itemText(field.text, field.text.take(at).count { it == '\n' }) else null
    val title = if (mode == EditMode.TASK) field.text.substring(at, end).ifBlank { item.orEmpty() } else ""
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 560.dp
            val archiveTitle = if (note.archived) tr("Из архива") else tr("В архив")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                PinTextButton({ buffer.flush(); close() }) { Text("‹ " + tr("Заметки")) }
                if (note.trashed) {
                    PinButton({ leave(note.copy(trashed = false)) }) { Text(tr("Восстановить")) }
                } else {
                    PinTextButton({ clearHeading(); mode = if (mode == EditMode.WRITE) EditMode.PREVIEW else EditMode.WRITE }) {
                        Text(if (mode == EditMode.WRITE) tr("Просмотр") else tr("Править"))
                    }
                    if (compact) {
                        Spacer(Modifier.weight(1f))
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            PinTextButton({ menu = true }) { Text(tr("Ещё")) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem({ Text(tr("Свойства")) }, { menu = false; mode = EditMode.OPTIONS })
                                DropdownMenuItem({ Text(tr("История")) }, { menu = false; mode = EditMode.HISTORY })
                                DropdownMenuItem({ Text(archiveTitle) }, { menu = false; leave(note.copy(archived = !note.archived)) })
                            }
                        }
                    } else {
                        PinTextButton({ mode = EditMode.OPTIONS }) { Text(tr("Свойства")) }
                        PinTextButton({ mode = EditMode.HISTORY }) { Text(tr("История")) }
                        PinTextButton({ leave(note.copy(archived = !note.archived)) }) { Text(archiveTitle) }
                    }
                }
            }
        }
        if (note.archived) Text(tr("Архив") + " · " + note.folder, color = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mode != EditMode.WRITE) Text(note.title, style = MaterialTheme.typography.titleLarge)
            when (mode) {
                EditMode.WRITE -> {
                    OutlinedTextField(if (note.title == tr("Без названия")) "" else note.title,
                        { buffer.value = note.copy(title = it) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(tr("Название")) }, textStyle = MaterialTheme.typography.titleLarge)
                    OutlinedTextField(field, { next ->
                        val continued = if (next.selection.collapsed) Markdown.continueList(buffer.text.text, next.text, next.selection.start) else null
                        update(if (continued == null) next else TextFieldValue(continued.first, TextRange(continued.second)))
                    }, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 420.dp), placeholder = { Text(tr("Текст заметки · [[ для ссылки")) })
                    if (templates.isNotEmpty() && note.body.isBlank()) NoteStrip {
                        for (template in templates) PinAssistChip({ buffer.replace(note.copy(body = template.body, tags = template.tags)) },
                            { Text(template.title) })
                    }
                }
                EditMode.PREVIEW -> {
                    if (heading.isNotBlank()) PinTextButton(clearHeading) { Text("§ " + heading + " · " + tr("Показать целиком")) }
                    val shown = DocumentRef.section(note.body, heading)
                    NotePreview(shown, setOf("notes/" + id), toggle = if (note.trashed || heading.isNotBlank()) null else { line ->
                        val row = note.body.lines().getOrNull(line).orEmpty()
                        val task = DocumentRef.parse(row).firstOrNull { it.target.startsWith("tasks/") }?.let { docs.resolve(it.target) }
                        if (task != null) access.open(task) else buffer.replace(note.copy(body = Markdown.toggleTask(note.body, line)))
                    })
                }
                EditMode.OPTIONS -> {
                    NoteStrip {
                        PinFilterChip(note.pinned, { buffer.value = note.copy(pinned = !note.pinned) }, { Text("★ " + tr("Закреплено")) })
                        PinFilterChip(note.template, { buffer.value = note.copy(template = !note.template) }, { Text(tr("Шаблон")) })
                    }
                    OutlinedTextField(note.folder, { buffer.value = note.copy(folder = it) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(tr("Папка · например, Дом/Ремонт")) }, textStyle = MaterialTheme.typography.bodyLarge)
                    NoteStrip {
                        PinAssistChip({ buffer.value = note.copy(folder = "", icon = "", color = 0) }, { Text(tr("Входящие")) })
                        folders.forEach { (name, f) ->
                            PinAssistChip({ buffer.value = note.copy(folder = name, icon = f.icon, color = f.color) }, { Text(f.icon + " " + name) })
                        }
                    }
                    if (note.folder.isNotBlank()) {
                        NoteStrip {
                            for (icon in listOf("▸", "★", "⌂", "☀", "♥", "✎", "⚑")) {
                                PinFilterChip(note.icon == icon, { buffer.value = note.copy(icon = icon) }, { Text(icon) })
                            }
                        }
                        NoteStrip {
                            for (index in 0..3) PinFilterChip(note.color == index, { buffer.value = note.copy(color = index) },
                                { Text("●", color = folderColor(index)) })
                        }
                    }
                    if (docs.tags) OutlinedTextField(note.tags, { buffer.value = note.copy(tags = it) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(tr("Теги")) }, textStyle = MaterialTheme.typography.bodyLarge)
                    if (docs.tags) NoteStrip {
                        for (tag in ranked.take(40)) PinFilterChip(tag in Tags.selected(note.tags),
                            { buffer.value = note.copy(tags = Tags.toggle(note.tags, tag)) }, { Text("#" + tag) })
                    }
                    PinTextButton({ leave(note.copy(trashed = true)) }) { Text(tr("В корзину"), color = MaterialTheme.colorScheme.error) }
                }
                EditMode.HISTORY -> {
                    val versions = remember(entry) { entry?.let(Notebook::history).orEmpty() }
                    if (versions.isEmpty()) Text(tr("Здесь появятся предыдущие версии"))
                    for (v in versions) {
                        HorizontalDivider()
                        Text(MdDoc.formatInstant(v.at), style = MaterialTheme.typography.labelSmall)
                        Text(v.title, style = MaterialTheme.typography.titleMedium)
                        Text(v.body)
                        PinOutlinedButton({
                            buffer.replace(note.copy(title = v.title, body = v.body, tags = v.tags))
                            buffer.flush()
                            mode = EditMode.WRITE
                        }) { Text(tr("Восстановить")) }
                    }
                }
                EditMode.TASK -> if (title.isBlank()) Text(tr("Выделите фразу или поставьте курсор в пункт списка."))
                else NoteTaskForm(title, today, people) { draft ->
                    buffer.flush()
                    val edit = Notebook.task(id, note, at, end, draft, UUID.randomUUID().toString())
                    save(edit)
                    buffer.replace(edit.after)
                    buffer.base = edit.after
                    buffer.pending = edit.after
                    mode = EditMode.WRITE
                }
                EditMode.FILES -> if (entry != null) files(entry)
            }
            if (!note.trashed) DocumentLinks("notes/" + id)
            Spacer(Modifier.height(10.dp))
        }
        if (mode == EditMode.WRITE) {
            val start = field.text.lastIndexOf("[[", at - 2)
            val query = if (start >= 0 && field.selection.collapsed) field.text.substring(start + 2, at).takeIf { it.none { c -> c == ']' || c == '\n' || c == '[' } } else null
            if (query != null) NoteStrip {
                val choices = docs.suggestions(query)
                val stop = if (field.text.startsWith("]]", end)) end + 2 else end
                for (doc in choices) PinAssistChip({ insert(doc.link(), start = start, end = stop) },
                    { Text(doc.typeName + " · " + doc.title + (doc.note?.folder?.takeIf { it.isNotBlank() }?.let { " · " + it } ?: "")) })
                if (query.isNotBlank() && '#' !in query && '|' !in query) PinAssistChip({
                    val newId = UUID.randomUUID().toString()
                    save(NoteEdit(newId, null, NoteDraft(query.trim())))
                    insert(DocumentRef.link("notes", newId, query.trim()), start = start, end = stop)
                }, { Text("+ " + tr("Заметка") + " · " + query) })
            }
            HorizontalDivider()
            NoteStrip {
                PinTextButton({ if (at == end) insert("[[") else insert("[[", "]]") }) { Text("[[ ]]") }
                PinTextButton({ mode = EditMode.TASK }) { Text(tr("В задачу")) }
                for (check in listOf(true, false)) PinTextButton({
                    val line = Markdown.insertListItem(field.text, at, check)
                    update(TextFieldValue(line.first, TextRange(line.second)))
                }) { Text(if (check) "☑" else "•") }
                PinTextButton({ insert("**", "**") }) { Text("B") }
                PinTextButton({ insert("*", "*") }) { Text("I") }
                PinTextButton({ insert("## ") }) { Text("H2") }
                PinTextButton({ insert("> ") }) { Text("❝") }
                PinTextButton({ insert("| A | B |\n| --- | --- |\n|  |  |\n") }) { Text(tr("Таблица")) }
                PinTextButton({ insert("![[") }) { Text("![[ ]]") }
                voice { insert(it) }
                if (!desktop) HelpButton(HelpTopic.NOTES)
            }
        }
        if (!note.trashed && entry != null && mode != EditMode.TASK) NoteStrip {
            if (mode == EditMode.WRITE || mode == EditMode.PREVIEW) {
                if (docs.attachments) PinTextButton({ mode = EditMode.FILES }) { Text(tr("Вложения") + " · " + Attachments.parse(entry.attachments).size) }
                PinTextButton({ graph() }) { Text(tr("Граф")) }
                PinTextButton({ buffer.flush(); close() }) { Text(tr("Готово")) }
            } else PinButton({ mode = EditMode.WRITE }) { Text(tr("Готово")) }
        }
    }
}

@Composable
private fun NoteTaskForm(title: String, today: Long, people: List<PersonEntity>, apply: (TaskDraft) -> Unit) {
    var name by remember { mutableStateOf(title.trim().replace('\n', ' ')) }
    var day by remember { mutableStateOf(MdDoc.formatDay(today)) }
    var person by remember { mutableStateOf<String?>(null) }
    var advance by remember { mutableStateOf<Int?>(null) }
    val date = runCatching { LocalDate.parse(day).toEpochDay() }.getOrNull()
    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr("Задача")) }, textStyle = MaterialTheme.typography.bodyLarge)
    OutlinedTextField(day, { day = it }, singleLine = true, label = { Text("YYYY-MM-DD") }, isError = date == null,
        textStyle = MaterialTheme.typography.bodyLarge)
    NoteStrip {
        for (personCard in people.filterNot { it.deleted }) PinFilterChip(personCard.id == person, {
            person = personCard.id.takeUnless { person == it }
        }, { Text(personCard.name) })
    }
    NoteStrip {
        for (minutes in listOf(null, 0, 1440, 4320)) PinFilterChip(minutes == advance, { advance = minutes },
            { Text(minutes?.let(Reminders::describeAdvance) ?: tr("Без напоминания")) })
    }
    PinButton({ date?.let { apply(TaskDraft(name.trim(), day = it, personIds = listOfNotNull(person), reminders = listOfNotNull(advance))) } },
        enabled = date != null && name.isNotBlank()) { Text(tr("Создать задачу")) }
}

/** Общее для описаний задач, планов и карточек. На строке поручения по-прежнему пишем имя. */
@Composable
internal fun WikiSuggestions(field: TextFieldValue, update: (TextFieldValue) -> Unit) {
    val access = LocalDocuments.current ?: return
    if (!field.selection.collapsed) return
    val cursor = field.selection.start
    val start = field.text.lastIndexOf("[[", cursor - 2)
    if (start < 0 || start + 2 > cursor) return
    val query = field.text.substring(start + 2, cursor)
    if (query.any { it == ']' || it == '\n' || it == '[' }) return
    NoteStrip {
        for (doc in access.documents.suggestions(query)) PinAssistChip({
            val link = if (doc.kind == "people") "[[" + doc.title + "]]" else doc.link()
            val stop = if (field.text.startsWith("]]", cursor)) cursor + 2 else cursor
            update(TextFieldValue(field.text.replaceRange(start, stop, link), TextRange(start + link.length)))
        }, { Text(doc.typeName + " · " + doc.title) })
    }
}
