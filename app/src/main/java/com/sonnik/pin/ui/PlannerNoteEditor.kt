package com.sonnik.pin.ui

import androidx.compose.ui.platform.LocalDensity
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.util.UUID

internal val LocalNotePrinter = staticCompositionLocalOf<((NotePrint) -> Unit)?> { null }

private enum class EditMode { WRITE, PREVIEW, OPTIONS, HISTORY, TASK, FILES }

private const val NOTE_AUTOSAVE_DELAY_MS = 800L

internal class NoteBuffer(val id: String, initial: NoteDraft, val save: (NoteEdit) -> Unit) {
    var base = initial
    var value by mutableStateOf(initial)
    var text by mutableStateOf(TextFieldValue(initial.body))
    var pending: NoteDraft? = null
    // Автосохранение и переход в просмотр могут совпасть. Подтверждаем только отправленный снимок.
    @Synchronized fun flush(check: NoteCheck? = null) {
        val draft = value
        if (draft == base) return
        save(NoteEdit(id, base, draft, check = check))
        pending = draft
        base = draft
    }
    fun replace(next: NoteDraft) {
        text = TextFieldValue(next.body, TextRange(next.body.length))
        value = next
    }
    @Synchronized fun accept(stored: NoteDraft) {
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
    id: String, stored: NoteDraft, buffer: NoteBuffer, action: (NoteCommand) -> Unit,
    entry: EntryEntity?, notes: Map<String, NoteDraft>, folders: Map<String, NoteDraft>,
    entries: Collection<EntryEntity>, people: List<PersonEntity>, today: Long, desktop: Boolean,
    heading: String, headingLine: Int?, sourceLine: Int?, clearHeading: () -> Unit, goBack: () -> Unit, close: () -> Unit, graph: () -> Unit, save: (NoteEdit) -> Unit,
    voice: @Composable ((String) -> Unit) -> Unit, files: @Composable (EntryEntity) -> Unit,
    back: @Composable (Boolean, () -> Unit) -> Unit, positions: MutableMap<String, Int>, hasPrevious: Boolean, split: Boolean,
) {
    val access = LocalDocuments.current ?: return
    val docs = access.documents
    val printNote = LocalNotePrinter.current
    val note = buffer.value
    val field = buffer.text
    var mode by remember {
        // У пустой сводной заметки список обратных ссылок уже служит содержимым.
        val preview = heading.isNotBlank() || note.trashed || note.body.isNotBlank() ||
            docs.related("notes/$id", incoming = true).isNotEmpty()
        mutableStateOf(if (preview) EditMode.PREVIEW else EditMode.WRITE)
    }
    LaunchedEffect(heading, note.trashed) {
        if (heading.isNotBlank() || note.trashed) mode = EditMode.PREVIEW
    }
    val scroll = rememberScrollState(positions[id].takeIf { heading.isBlank() } ?: 0)
    var pendingLine by remember(sourceLine) { mutableStateOf(sourceLine) }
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
        if (mode == EditMode.WRITE) buffer.flush()
        clearHeading()
        mode = if (mode == EditMode.WRITE) EditMode.PREVIEW else EditMode.WRITE
    }
    back(LocalPaneVisible.current && !main, ::done)
    DisposableEffect(scroll, heading, main) {
        onDispose { if (main && heading.isBlank()) positions[id] = scroll.value }
    }
    LaunchedEffect(stored) { buffer.accept(stored) }
    LaunchedEffect(note) {
        delay(NOTE_AUTOSAVE_DELAY_MS)
        buffer.flush()
    }
    val active = LocalPaneVisible.current
    LaunchedEffect(active) { if (!active) buffer.flush() }
    val navigation = LocalNotes.current
    DisposableEffect(buffer, navigation) {
        val flush = { buffer.flush() }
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
    fun insert(raw: String, after: String) {
        val start = field.selection.min
        val end = field.selection.max
        bodyFocus.requestFocus()
        val selected = if (after.isBlank()) "" else field.text.substring(start, end)
        update(TextFieldValue(field.text.replaceRange(start, end, raw + selected + after), TextRange(start + raw.length + selected.length)))
    }
    val at = field.selection.min
    val end = field.selection.max
    val item = if (mode == EditMode.TASK) Markdown.itemText(field.text, field.text.take(at).count { it == '\n' }) else null
    val title = if (mode == EditMode.TASK) field.text.substring(at, end).ifBlank { item.orEmpty() } else ""
    val input = if (mode == EditMode.WRITE) field.wikiInput() else null
    val query = input?.query
    var hide by remember(query, input?.start) { mutableStateOf(false) }
    val choices = remember(docs, query, id, input?.embed) {
        if (input == null) emptyList() else docs.suggestions(input.query, id, input.embed)
    }
    val labels = choices.map { (it.typeName + " · " + it.title) to it.note?.folder.orEmpty() }.toMutableList()
    if (!query.isNullOrBlank() && '#' !in query && '|' !in query && choices.none {
            it.note != null && Markdown.sameName(it.title, query) }) {
        labels.add(("+ " + tr("Заметка") + " · " + query) to "")
    }
    var find by remember { mutableStateOf<NoteFind?>(null) }
    val suggesting = find == null && !hide && labels.isNotEmpty()
    var index by remember(query, choices) { mutableIntStateOf(0) }
    val pick: (Int) -> Unit = pick@{ i ->
        if (i !in labels.indices || input == null) return@pick
        val link = choices.getOrNull(i)?.link() ?: run {
            val newId = UUID.randomUUID().toString()
            save(NoteEdit(newId, null, NoteDraft(input.query.trim())))
            DocumentRef.link("notes", newId, input.query.trim())
        }
        bodyFocus.requestFocus()
        update(input.replace(field, link))
    }
    var selecting by remember(field.text, mode, active) { mutableStateOf<WikiInput?>(null) }
    var invalidSelection by remember(field, mode) { mutableStateOf(false) }
    fun attach(selection: WikiInput, target: String) {
        bodyFocus.requestFocus()
        update(selection.replace(field, "[[notes/$target|${selection.query}]]"))
    }
    fun link(embed: Boolean = false) {
        if (!embed && !field.selection.collapsed) {
            val selection = field.selectedNoteLink()
            if (selection == null) {
                invalidSelection = true
                return
            }
            val exact = docs.quickNotes(selection.query, emptyList(), id)
                .singleOrNull { Markdown.sameName(it.title, selection.query) }
            if (exact == null) selecting = selection else attach(selection, exact.id)
            return
        }
        bodyFocus.requestFocus()
        hide = false
        update(field.insertWikiLink(embed))
    }
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography
    val outline = remember(note.body, heading) {
        if (heading.isBlank()) DocumentRef.outline(note.body) else emptyList()
    }
    val pageFocus = remember { FocusRequester() }
    var restoreFocus by remember { mutableStateOf<FocusRequester?>(null) }
    fun startFind() {
        find?.let { it.focus.requestFocus(); return }
        val selected = if (mode == EditMode.WRITE && !field.selection.collapsed) {
            val visible = NoteMarkup(colors.primary, docs).filter(AnnotatedString(field.text))
            val map = visible.offsetMapping
            visible.text.text.substring(map.originalToTransformed(at), map.originalToTransformed(end))
                .takeIf { '\n' !in it && '\r' !in it }.orEmpty()
        } else ""
        if (heading.isNotBlank()) clearHeading()
        find = NoteFind(selected)
    }
    fun closeFind() {
        val hit = find?.current
        find = null
        if (mode == EditMode.WRITE && hit != null && hit.part.line == 0) {
            val map = NoteMarkup(colors.primary, docs).filter(AnnotatedString(field.text)).offsetMapping
            val cursor = map.transformedToOriginal(hit.start)
            buffer.text = field.copy(selection = TextRange(cursor))
        }
        restoreFocus = when {
            mode == EditMode.WRITE -> if (hit?.part?.line == -1) titleFocus else bodyFocus
            desktop -> pageFocus
            else -> null
        }
    }
    // Поле ввода возвращается в композицию после закрытия строки поиска.
    restoreFocus?.let { target ->
        LaunchedEffect(target) {
            target.requestFocus()
            restoreFocus = null
        }
    }
    back(active && find != null, ::closeFind)
    // В Windows узел фокуса страницы должен оставаться на месте, пока исчезает
    // активное поле ввода. Меняем только доступность страницы для фокуса.
    val pageModifier = if (desktop) Modifier.focusRequester(pageFocus)
        .focusProperties { canFocus = mode == EditMode.PREVIEW }.focusable() else Modifier
    LaunchedEffect(mode) { if (desktop && mode == EditMode.PREVIEW) pageFocus.requestFocus() }
    Column(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
        when {
            main && key.isCtrlPressed && key.key == Key.F && key.type == KeyEventType.KeyDown -> { startFind(); true }
            find != null && key.key == Key.Escape && key.type == KeyEventType.KeyDown -> { closeFind(); true }
            find != null -> false
            suggesting && key.chooseNote(labels.size, index, { index = it }, { hide = true }, pick) -> true
            key.type != KeyEventType.KeyDown -> false
            key.key == Key.Escape && !main -> { done(); true }
            main && key.isCtrlPressed && key.key == Key.E && !note.trashed -> { toggleMode(); true }
            else -> false
        }
    }.then(pageModifier)) {
        val search = find
        if (search != null) NoteFindBar(search, ::closeFind)
        else BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            val scale = maxOf(1f, LocalDensity.current.fontScale)
            val compact = maxWidth < 440.dp * scale
            val tight = maxWidth < 280.dp + 90.dp * (scale - 1f)
            val jumpInMenu = tight && !split && outline.isNotEmpty()
            val findInMenu = maxWidth < (if (split || outline.isEmpty()) 300.dp else 342.dp) + 90.dp * (scale - 1f) ||
                (!compact && maxWidth < 504.dp * scale)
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
                        if (!tight) NoteAction(Icons.Default.Search, tr("Найти в заметке"), ::startFind)
                        PinButton({ action(NoteCommand.RESTORE) }) { Text(tr("Восстановить")) }
                        NoteAction(Icons.Default.Delete, tr("Удалить навсегда")) { action(NoteCommand.DELETE) }
                    } else {
                        if (!split && !jumpInMenu) NoteAction(PinIcons.Jump, tr("Быстрый переход")) { navigation?.switch() }
                        if (outline.isNotEmpty()) NoteOutline(outline) { h ->
                            if (mode == EditMode.WRITE) {
                                bodyFocus.requestFocus()
                                update(field.copy(selection = TextRange(h.offset)))
                            } else anchors[h.line]?.let { scope.launch { scroll.scrollTo(it) } }
                        }
                        Spacer(Modifier.weight(1f))
                        if (!findInMenu) NoteAction(Icons.Default.Search, tr("Найти в заметке"), ::startFind)
                        if (!compact) {
                            IconButton({ buffer.value = note.copy(pinned = !note.pinned) }) {
                                Icon(Icons.Default.Star, if (note.pinned) tr("Открепить") else tr("Закрепить"),
                                    tint = if (note.pinned) colors.primary else colors.onSurfaceVariant)
                            }
                            PinTextButton({ panel(EditMode.OPTIONS) }) { Text(tr("Свойства")) }
                        }
                        PinOutlinedButton(::toggleMode, contentPadding = PaddingValues(horizontal = if (tight) 6.dp else 12.dp)) {
                            Text(if (mode == EditMode.WRITE) tr("Просмотр") else tr("Править"))
                        }
                        var help by remember { mutableStateOf(false) }
                        if (help) HelpDialog(HelpTopic.NOTES, desktop) { help = false }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            NoteAction(Icons.Default.MoreVert, tr("Ещё")) { menu = true }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (findInMenu) DropdownMenuItem({ Text(tr("Найти в заметке")) }, { menu = false; startFind() })
                                if (jumpInMenu) DropdownMenuItem({ Text(tr("Быстрый переход")) }, {
                                    menu = false
                                    navigation?.switch()
                                })
                                if (compact) {
                                    DropdownMenuItem({ Text(tr("Свойства")) }, { menu = false; panel(EditMode.OPTIONS) })
                                    DropdownMenuItem({ Text(if (note.pinned) tr("Открепить") else tr("Закрепить")) },
                                        { menu = false; buffer.value = note.copy(pinned = !note.pinned) })
                                }
                                if (hasPrevious) DropdownMenuItem({ Text(tr("К списку заметок")) }, { menu = false; close() })
                                if (entry != null && docs.attachments) DropdownMenuItem({
                                    Text(tr("Вложения") + " · " + Attachments.parse(entry.attachments).size)
                                }, { menu = false; panel(EditMode.FILES) })
                                if (printNote != null) DropdownMenuItem({ Text(tr("Предпросмотр печати")) }, {
                                    menu = false
                                    printNote(NotePrint.from(buffer.value, docs))
                                })
                                DropdownMenuItem({ Text(tr("Граф")) }, { menu = false; graph() })
                                DropdownMenuItem({ Text(tr("История")) }, { menu = false; panel(EditMode.HISTORY) })
                                if (!desktop) DropdownMenuItem({ Text(tr("Справка")) }, { menu = false; help = true })
                                HorizontalDivider()
                                DropdownMenuItem({ Text(tr("Переместить в папку")) }, { menu = false; action(NoteCommand.MOVE) })
                                DropdownMenuItem({ Text(archiveTitle) }, { menu = false; action(NoteCommand.ARCHIVE) })
                                DropdownMenuItem({ Text(tr("В корзину"), color = colors.error) },
                                    { menu = false; action(NoteCommand.TRASH) })
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        val pageWidth = if (desktop && navigation?.fullScreen == true) Modifier else Modifier.widthIn(max = 800.dp)
        Column(Modifier.weight(1f).align(Alignment.CenterHorizontally).then(pageWidth).fillMaxWidth()
            .verticalScroll(scroll).padding(horizontal = if (desktop) 26.dp else 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (main) {
                val parts = listOfNotNull(if (note.archived) tr("Архив") else null,
                    note.folder.takeIf { it.isNotBlank() }?.replace("/", "  /  "),
                    Tags.parse(note.tags).joinToString("  ") { "#" + it }.takeIf { docs.tags && it.isNotBlank() })
                if (parts.isNotEmpty() || note.pinned) Row(Modifier.fillMaxWidth().then(if (note.trashed) Modifier else
                    Modifier.clickable(enabled = search == null) { panel(EditMode.OPTIONS) }), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(if (note.pinned) Icons.Default.Star else PinIcons.Folder, null, Modifier.size(16.dp), folderColor(note.color))
                    Text(parts.joinToString("   ·   ").ifBlank { tr("Закреплено") }, style = style.labelLarge,
                        color = folderColor(note.color), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            if (mode != EditMode.WRITE || search != null) NoteFindText(AnnotatedString(note.title), search, -1,
                style = style.headlineSmall, fontWeight = FontWeight.Bold)
            when (mode) {
                EditMode.WRITE -> {
                    if (search != null) {
                        val visible = remember(field.text, docs, colors.primary) {
                            NoteMarkup(colors.primary, docs).filter(AnnotatedString(field.text)).text
                        }
                        NoteFindText(visible, search, 0, Modifier.fillMaxWidth(), style = style.bodyLarge)
                    } else NoteFields(note, field, titleFocus, bodyFocus, { buffer.value = note.copy(title = it) }) { next ->
                        update(buffer.text.markdownChange(next))
                    }
                    if (search == null && note.body.isBlank()) {
                        val templates = remember(notes) { notes.values.filter { it.template && !it.archived && !it.trashed } }
                        if (templates.isNotEmpty()) NoteWrap {
                            for (template in templates) PinAssistChip({ buffer.replace(note.copy(body = template.body, tags = template.tags)) },
                                { Text(template.title) })
                        }
                    }
                }
                EditMode.PREVIEW -> {
                    if (heading.isNotBlank()) PinTextButton(clearHeading) { Text("§ " + heading + " · " + tr("Показать целиком")) }
                    val shown = remember(note.body, heading, headingLine) { DocumentRef.sectionWithPosition(note.body, heading, headingLine) }
                    val jump = pendingLine?.minus(shown.firstLine)
                    NotePreview(shown.text, setOf("notes/" + id), focusLine = jump, find = search, anchor = { line, y ->
                        anchors[line] = y
                        if (line == jump) {
                            pendingLine = null
                            scope.launch { scroll.scrollTo(y) }
                        }
                    }, toggle = if (note.trashed) null else { line ->
                        Notebook.toggle(id, buffer.value, shown.firstLine + line, entries)?.let { edit ->
                            buffer.replace(edit.after)
                            buffer.flush(edit.check)
                        }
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
                        val ranked = remember(entries) { Tags.ranked(entries.filter { !it.deleted && it.inOrdinarySearch }.flatMap { it.tagList }).take(40) }
                        val selected = remember(note.tags) { Tags.selected(note.tags) }
                        for (tag in ranked) PinFilterChip(tag in selected,
                            { buffer.value = note.copy(tags = Tags.toggle(note.tags, tag)) }, { Text("#" + tag) })
                    }
                    PinTextButton({ action(NoteCommand.TRASH) }) { Text(tr("В корзину"), color = colors.error) }
                }
                EditMode.HISTORY -> {
                    val versions = remember(entry) { entry?.let(Notebook::history).orEmpty() }
                    if (versions.isEmpty()) Text(tr("Здесь появятся предыдущие версии"))
                    for (v in versions) {
                        HorizontalDivider()
                        Text(RuText.doneTime(v.at, today, java.time.ZoneId.systemDefault()), style = MaterialTheme.typography.labelSmall)
                        Text(v.title, style = MaterialTheme.typography.titleMedium)
                        NoteSnapshotText(remember(v.body, docs) {
                            DocumentRef.readableLinks(DocumentRef.previewBody(v.body), docs)
                        })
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
            if (!note.trashed && main) {
                NoteBacklinks("notes/$id", heading)
                if (mode == EditMode.PREVIEW) DocumentLinks("notes/$id")
            }
            Spacer(Modifier.height(10.dp))
        }
        if (mode == EditMode.WRITE && search == null) {
            if (invalidSelection) Text(tr("Выделите обычный текст в одной строке без ссылок и квадратных скобок."),
                Modifier.padding(horizontal = 12.dp), style = style.bodySmall)
            if (suggesting) NoteChoices(labels, index, Modifier.fillMaxWidth().heightIn(max = 144.dp).padding(horizontal = 6.dp), pick)
            NoteTools({ link() }, { panel(EditMode.TASK) }, { check ->
                bodyFocus.requestFocus()
                val line = Markdown.insertListItem(field.text, at, check)
                update(TextFieldValue(line.first, TextRange(line.second)))
            }, { before, after -> if (before == "![[") link(embed = true) else insert(before, after) }, voice)
        }
    }
    selecting?.let { selection ->
        fun dismiss() {
            selecting = null
            bodyFocus.requestFocus()
        }
        back(true, ::dismiss)
        val preferred = remember(docs, selection) {
            docs.quickNotes(selection.query, emptyList(), id).map { it.id }
        }
        NoteSwitcher(docs, preferred, ::dismiss, { attach(selection, it) }, { title ->
            val newId = UUID.randomUUID().toString()
            save(NoteEdit(newId, null, NoteDraft(title)))
            attach(selection, newId)
        }, linkFrom = id, label = selection.query)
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
    val input = field.wikiInput() ?: return
    NoteWrap {
        for (doc in access.documents.suggestions(input.query, embed = input.embed)) PinAssistChip({
            val link = if (doc.kind == "people") "[[" + doc.title + "]]" else doc.link()
            update(input.replace(field, link))
        }, { Text(doc.typeName + " · " + doc.title) })
    }
}
