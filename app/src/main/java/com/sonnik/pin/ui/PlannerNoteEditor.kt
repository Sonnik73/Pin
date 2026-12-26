package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.focus.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.launch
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
    heading: String, clearHeading: () -> Unit, goBack: () -> Unit, close: () -> Unit, graph: () -> Unit, save: (NoteEdit) -> Unit,
    voice: @Composable ((String) -> Unit) -> Unit, files: @Composable (EntryEntity) -> Unit,
    back: @Composable (Boolean, () -> Unit) -> Unit, positions: MutableMap<String, Int>, hasPrevious: Boolean, split: Boolean,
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
    val scroll = rememberScrollState(positions[id].takeIf { heading.isBlank() } ?: 0)
    val anchors = remember { mutableMapOf<Int, Int>() }
    val scope = rememberCoroutineScope()
    val titleFocus = remember { FocusRequester() }
    val bodyFocus = remember { FocusRequester() }
    var previous by remember { mutableStateOf(mode) }
    val main = mode == EditMode.PREVIEW || mode == EditMode.WRITE
    fun panel(next: EditMode) {
        previous = mode
        mode = next
    }
    fun done() { mode = previous }
    fun toggleMode() {
        clearHeading()
        mode = if (mode == EditMode.WRITE) EditMode.PREVIEW else EditMode.WRITE
    }
    back(LocalPaneVisible.current && !main, ::done)
    DisposableEffect(scroll, heading, main) {
        onDispose { if (main && heading.isBlank()) positions[id] = scroll.value }
    }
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
    LaunchedEffect(mode, heading) {
        if (!main || heading.isNotBlank()) scroll.scrollTo(0)
        else positions[id]?.let { scroll.scrollTo(it) }
        if (mode == EditMode.WRITE && !note.trashed) {
            if (note.title.isEmpty() || note.title == tr("Без названия")) titleFocus.requestFocus()
            else bodyFocus.requestFocus()
        }
    }
    fun update(next: TextFieldValue) {
        buffer.text = next
        buffer.value = buffer.value.copy(body = next.text)
    }
    fun insert(raw: String, after: String = "", start: Int = field.selection.min, end: Int = field.selection.max) {
        bodyFocus.requestFocus()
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
    val start = if (mode == EditMode.WRITE && field.selection.collapsed) field.text.lastIndexOf("[[", at - 2) else -1
    val query = if (start >= 0 && start + 2 <= at) field.text.substring(start + 2, at)
        .takeIf { it.none { c -> c == ']' || c == '\n' || c == '[' } } else null
    var hide by remember(query, start) { mutableStateOf(false) }
    val choices = remember(docs, query) { if (query == null) emptyList() else docs.suggestions(query) }
    val labels = choices.map { (it.typeName + " · " + it.title) to it.note?.folder.orEmpty() }.toMutableList()
    if (!query.isNullOrBlank() && '#' !in query && '|' !in query && choices.none {
            it.note != null && Markdown.sameName(it.title, query) }) {
        labels.add(("+ " + tr("Заметка") + " · " + query) to "")
    }
    val suggesting = !hide && labels.isNotEmpty()
    var index by remember(query, choices) { mutableIntStateOf(0) }
    val pick: (Int) -> Unit = pick@{ i ->
        if (i !in labels.indices || query == null) return@pick
        val link = choices.getOrNull(i)?.link() ?: run {
            val newId = UUID.randomUUID().toString()
            save(NoteEdit(newId, null, NoteDraft(query.trim())))
            DocumentRef.link("notes", newId, query.trim())
        }
        insert(link, start = start, end = if (field.text.startsWith("]]", end)) end + 2 else end)
    }
    fun link() { if (at == end) insert("[[") else insert("[[", "]]") }
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography
    val outline = remember(note.body, heading) {
        if (heading.isBlank()) DocumentRef.outline(note.body) else emptyList()
    }
    val pageFocus = remember { FocusRequester() }
    LaunchedEffect(mode) { if (desktop && mode == EditMode.PREVIEW) pageFocus.requestFocus() }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
        when {
            suggesting && key.chooseNote(labels.size, index, { index = it }, { hide = true }, pick) -> true
            key.type != KeyEventType.KeyDown -> false
            key.key == Key.Escape && !main -> { done(); true }
            main && key.isCtrlPressed && key.key == Key.E && !note.trashed -> { toggleMode(); true }
            else -> false
        }
    }.focusRequester(pageFocus).focusable(desktop && mode == EditMode.PREVIEW)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            val compact = maxWidth < 440.dp
            val archiveTitle = if (note.archived) tr("Из архива") else tr("В архив")
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                if (!main) {
                    NoteAction(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад"), ::done)
                    Text(when (mode) {
                        EditMode.OPTIONS -> tr("Свойства")
                        EditMode.HISTORY -> tr("История")
                        EditMode.FILES -> tr("Вложения")
                        else -> tr("В задачу")
                    }, Modifier.weight(1f), style = style.titleMedium)
                    PinTextButton(::done) { Text(if (mode == EditMode.TASK) tr("Отмена") else tr("Готово")) }
                } else {
                    NoteAction(Icons.AutoMirrored.Filled.ArrowBack, if (hasPrevious) tr("Назад") else tr("К списку заметок")) {
                        buffer.flush()
                        goBack()
                    }
                    if (note.trashed) {
                        Spacer(Modifier.weight(1f))
                        PinButton({ leave(note.copy(trashed = false)) }) { Text(tr("Восстановить")) }
                    } else {
                        if (!split) NoteAction(PinIcons.Jump, tr("Быстрый переход")) { navigation?.switch() }
                        if (outline.isNotEmpty()) NoteOutline(outline) { h ->
                            if (mode == EditMode.WRITE) {
                                bodyFocus.requestFocus()
                                update(field.copy(selection = TextRange(h.offset)))
                            } else anchors[h.line]?.let { scope.launch { scroll.scrollTo(it) } }
                        }
                        Spacer(Modifier.weight(1f))
                        if (!compact) {
                            IconButton({ buffer.value = note.copy(pinned = !note.pinned) }) {
                                Icon(Icons.Default.Star, if (note.pinned) tr("Открепить") else tr("Закрепить"),
                                    tint = if (note.pinned) colors.primary else colors.onSurfaceVariant)
                            }
                            PinTextButton({ panel(EditMode.OPTIONS) }) { Text(tr("Свойства")) }
                        }
                        PinOutlinedButton(::toggleMode, contentPadding = PaddingValues(horizontal = 12.dp)) {
                            Text(if (mode == EditMode.WRITE) tr("Просмотр") else tr("Править"))
                        }
                        var help by remember { mutableStateOf(false) }
                        if (help) HelpDialog(HelpTopic.NOTES, desktop) { help = false }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            NoteAction(Icons.Default.MoreVert, tr("Ещё")) { menu = true }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (compact) {
                                    DropdownMenuItem({ Text(tr("Свойства")) }, { menu = false; panel(EditMode.OPTIONS) })
                                    DropdownMenuItem({ Text(if (note.pinned) tr("Открепить") else tr("Закрепить")) },
                                        { menu = false; buffer.value = note.copy(pinned = !note.pinned) })
                                }
                                if (hasPrevious) DropdownMenuItem({ Text(tr("К списку заметок")) }, { menu = false; close() })
                                if (entry != null && docs.attachments) DropdownMenuItem({
                                    Text(tr("Вложения") + " · " + Attachments.parse(entry.attachments).size)
                                }, { menu = false; panel(EditMode.FILES) })
                                DropdownMenuItem({ Text(tr("Граф")) }, { menu = false; graph() })
                                DropdownMenuItem({ Text(tr("История")) }, { menu = false; panel(EditMode.HISTORY) })
                                if (!desktop) DropdownMenuItem({ Text(tr("Справка")) }, { menu = false; help = true })
                                HorizontalDivider()
                                DropdownMenuItem({ Text(archiveTitle) }, { menu = false; leave(note.copy(archived = !note.archived)) })
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).widthIn(max = 800.dp).fillMaxWidth()
            .verticalScroll(scroll).padding(horizontal = if (desktop) 26.dp else 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (main) {
                val parts = listOfNotNull(if (note.archived) tr("Архив") else null,
                    note.folder.takeIf { it.isNotBlank() }?.replace("/", "  /  "),
                    Tags.parse(note.tags).joinToString("  ") { "#" + it }.takeIf { docs.tags && it.isNotBlank() })
                if (parts.isNotEmpty() || note.pinned) Row(Modifier.fillMaxWidth().then(if (note.trashed) Modifier else
                    Modifier.clickable { panel(EditMode.OPTIONS) }), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (note.pinned) Icons.Default.Star else PinIcons.Folder, null, Modifier.size(16.dp), folderColor(note.color))
                    Text(parts.joinToString("   ·   ").ifBlank { tr("Закреплено") }, style = style.labelLarge,
                        color = folderColor(note.color), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (mode != EditMode.WRITE) Text(note.title, style = style.headlineSmall, fontWeight = FontWeight.Bold)
            when (mode) {
                EditMode.WRITE -> {
                    NoteFields(note, field, titleFocus, bodyFocus, { buffer.value = note.copy(title = it) }) { next ->
                        val continued = if (next.selection.collapsed) Markdown.continueList(buffer.text.text, next.text, next.selection.start) else null
                        update(if (continued == null) next else TextFieldValue(continued.first, TextRange(continued.second)))
                    }
                    if (templates.isNotEmpty() && note.body.isBlank()) NoteWrap {
                        for (template in templates) PinAssistChip({ buffer.replace(note.copy(body = template.body, tags = template.tags)) },
                            { Text(template.title) })
                    }
                }
                EditMode.PREVIEW -> {
                    if (heading.isNotBlank()) PinTextButton(clearHeading) { Text("§ " + heading + " · " + tr("Показать целиком")) }
                    val shown = DocumentRef.section(note.body, heading)
                    NotePreview(shown, setOf("notes/" + id), anchor = { line, y -> anchors[line] = y }, toggle = if (note.trashed || heading.isNotBlank()) null else { line ->
                        val row = note.body.lines().getOrNull(line).orEmpty()
                        val task = DocumentRef.parse(row).firstOrNull { it.target.startsWith("tasks/") }?.let { docs.resolve(it.target) }
                        if (task != null) access.open(task) else buffer.replace(note.copy(body = Markdown.toggleTask(note.body, line)))
                    })
                }
                EditMode.OPTIONS -> {
                    NoteWrap {
                        PinFilterChip(note.pinned, { buffer.value = note.copy(pinned = !note.pinned) }, { Text("★ " + tr("Закреплено")) })
                        PinFilterChip(note.template, { buffer.value = note.copy(template = !note.template) }, { Text(tr("Шаблон")) })
                    }
                    OutlinedTextField(note.folder, { buffer.value = note.copy(folder = it) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(tr("Папка · например, Дом/Ремонт")) }, textStyle = MaterialTheme.typography.bodyLarge)
                    NoteWrap {
                        PinAssistChip({ buffer.value = note.copy(folder = "", icon = "", color = 0) }, { Text(tr("Входящие")) })
                        folders.forEach { (name, f) ->
                            PinAssistChip({ buffer.value = note.copy(folder = name, icon = f.icon, color = f.color) }, { Text(f.icon + " " + name) })
                        }
                    }
                    if (note.folder.isNotBlank()) {
                        NoteWrap {
                            for (icon in listOf("▸", "★", "⌂", "☀", "♥", "✎", "⚑")) {
                                PinFilterChip(note.icon == icon, { buffer.value = note.copy(icon = icon) }, { Text(icon) })
                            }
                        }
                        NoteWrap {
                            for (index in 0..3) PinFilterChip(note.color == index, { buffer.value = note.copy(color = index) },
                                { Text("●", color = folderColor(index)) })
                        }
                    }
                    if (docs.tags) OutlinedTextField(note.tags, { buffer.value = note.copy(tags = it) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(tr("Теги")) }, textStyle = MaterialTheme.typography.bodyLarge)
                    if (docs.tags) NoteWrap {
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
            if (!note.trashed && mode == EditMode.PREVIEW) DocumentLinks("notes/" + id)
            Spacer(Modifier.height(10.dp))
        }
        if (mode == EditMode.WRITE) {
            if (suggesting) NoteChoices(labels, index, Modifier.fillMaxWidth().heightIn(max = 144.dp).padding(horizontal = 6.dp), pick)
            NoteTools(::link, { panel(EditMode.TASK) }, { check ->
                bodyFocus.requestFocus()
                val line = Markdown.insertListItem(field.text, at, check)
                update(TextFieldValue(line.first, TextRange(line.second)))
            }, { before, after -> insert(before, after) }, voice)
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
    NoteWrap {
        for (personCard in people.filterNot { it.deleted }) PinFilterChip(personCard.id == person, {
            person = personCard.id.takeUnless { person == it }
        }, { Text(personCard.name) })
    }
    NoteWrap {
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
    NoteWrap {
        for (doc in access.documents.suggestions(query)) PinAssistChip({
            val link = if (doc.kind == "people") "[[" + doc.title + "]]" else doc.link()
            val stop = if (field.text.startsWith("]]", cursor)) cursor + 2 else cursor
            update(TextFieldValue(field.text.replaceRange(start, stop, link), TextRange(start + link.length)))
        }, { Text(doc.typeName + " · " + doc.title) })
    }
}
