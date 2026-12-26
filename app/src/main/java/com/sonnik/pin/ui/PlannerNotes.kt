package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import java.util.UUID

/** Одноразовые запросы из поиска, календаря, быстрых действий и ссылок. */
internal class NoteNavigation(val activate: () -> Unit) {
    // Сброс задержки автосохранения до остановки Activity или смены общего файла.
    var flushEditor: (() -> Unit)? = null
    var plan by mutableStateOf<String?>(null)
    var fullScreen by mutableStateOf(false)
    var request by mutableStateOf<NoteRequest?>(null)
    fun show(id: String? = null, day: Long? = null, draft: NoteDraft? = null, heading: String = "", graph: String? = null) {
        request = NoteRequest(id, day, draft, heading, graph)
        activate()
    }
}
internal class NoteRequest(val id: String?, val day: Long?, val draft: NoteDraft?, val heading: String, val graph: String?)
internal val LocalNotes = compositionLocalOf<NoteNavigation?> { null }
internal class DocumentAccess(val documents: Documents, val open: (PinDocument) -> Unit)
internal val LocalDocuments = compositionLocalOf<DocumentAccess?> { null }

@Composable
internal fun JournalButton(day: Long) {
    val nav = LocalNotes.current ?: return
    PinTextButton({ nav.show(day = day) }) { Text(tr("Дневник")) }
}

@Composable
internal fun DocumentLinks(key: String) {
    val access = LocalDocuments.current ?: return
    val docs = access.documents
    val incoming = remember(key, docs) { docs.related(key, true) }
    val outgoing = remember(key, docs) { docs.related(key, false) }
    if (incoming.isEmpty() && outgoing.isEmpty()) return
    val nav = LocalNotes.current
    var expanded by remember(key) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        NoteStrip {
            PinTextButton({ expanded = !expanded }) {
                Text((if (expanded) "▾ " else "▸ ") + tr("Связи") + " · " + (incoming.size + outgoing.size))
            }
            if (nav != null && !key.startsWith("notes/")) PinTextButton({ nav.show(graph = key) }) { Text(tr("Граф")) }
        }
        if (expanded) for ((direction, items) in listOf("↙ " to incoming, "↗ " to outgoing)) {
            for (doc in items) PinTextButton({ access.open(doc) }) {
                Text(direction + doc.typeName + " · " + doc.title + if (doc.archived) " · " + tr("Архив") else "")
            }
        }
    }
}

@Composable
internal fun NoteStrip(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
}

private enum class Shelf { ALL, INBOX, PINNED, DAILY, TEMPLATES, ARCHIVE, TRASH, FOLDER }

private fun Shelf.title() = when (this) {
    Shelf.ALL -> tr("Все")
    Shelf.INBOX -> tr("Входящие")
    Shelf.PINNED -> tr("Закреплено")
    Shelf.DAILY -> tr("Дневник")
    Shelf.TEMPLATES -> tr("Шаблоны")
    Shelf.ARCHIVE -> tr("Архив")
    Shelf.TRASH -> tr("Корзина")
    Shelf.FOLDER -> tr("Папка")
}

private fun NoteDraft.visible(page: Shelf, path: String, includeArchive: Boolean): Boolean {
    if (trashed) return page == Shelf.TRASH
    if (archived && !includeArchive) return page == Shelf.ARCHIVE
    return when (page) {
        Shelf.ALL -> true
        Shelf.INBOX -> folder.isBlank() && journalDay == null && !template
        Shelf.PINNED -> pinned
        Shelf.DAILY -> journalDay != null
        Shelf.TEMPLATES -> template
        Shelf.ARCHIVE -> archived
        Shelf.TRASH -> false
        Shelf.FOLDER -> folder == path || folder.startsWith(path + "/")
    }
}

@Composable
internal fun folderColor(index: Int): Color = with(MaterialTheme.colorScheme) {
    when (index) { 1 -> secondary; 2 -> tertiary; 3 -> error; else -> primary }
}

@Composable
internal fun NotesPane(
    entries: Collection<EntryEntity>, people: List<PersonEntity>, journal: List<JournalEntity>, today: Long,
    desktop: Boolean, save: (NoteEdit) -> Unit, back: @Composable (Boolean, () -> Unit) -> Unit,
    voice: @Composable ((String) -> Unit) -> Unit = {}, files: @Composable (EntryEntity) -> Unit,
) {
    val access = LocalDocuments.current ?: return
    val nav = LocalNotes.current ?: return
    val docs = access.documents
    val notes = remember(entries) { entries.filter { !it.deleted && it.entryType == EntryType.NOTE }.associate { it.id to NoteDraft.of(it) } }
    val folders = remember(notes) {
        buildMap<String, NoteDraft> {
            for (n in notes.values.filterNot { it.trashed || it.folder.isBlank() }) {
                var path = n.folder
                put(path, n)
                while ('/' in path) {
                    path = path.substringBeforeLast('/')
                    putIfAbsent(path, NoteDraft(folder = path))
                }
            }
        }.toSortedMap()
    }
    var page by rememberSaveable { mutableStateOf(Shelf.ALL) }
    var path by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var includeArchive by rememberSaveable { mutableStateOf(false) }
    var grid by rememberSaveable { mutableStateOf(false) }
    var foldersShown by rememberSaveable { mutableStateOf(true) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var heading by rememberSaveable { mutableStateOf("") }
    var graph by rememberSaveable { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<Long?>(null) }
    var pending by remember { mutableStateOf<Pair<String, NoteDraft>?>(null) }
    fun open(id: String?, section: String = "") {
        selected = id
        heading = section
        graph = null
    }
    fun create(draft: NoteDraft) {
        val id = UUID.randomUUID().toString()
        val initial = draft.copy(title = draft.title.ifBlank { tr("Без названия") })
        pending = id to initial
        save(NoteEdit(id, null, initial))
        open(id)
    }
    fun day(date: Long) {
        val existing = notes.entries.firstOrNull { it.value.journalDay == date && !it.value.trashed }
        if (existing != null) open(existing.key) else choosing = date
    }
    val active = LocalPaneVisible.current
    LaunchedEffect(nav.request, active) {
        val req = nav.request ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        nav.request = null
        when {
            req.graph != null -> graph = req.graph
            req.day != null -> day(req.day)
            req.id != null -> open(req.id, req.heading)
            else -> create(req.draft ?: NoteDraft())
        }
    }
    LaunchedEffect(notes) { if (pending?.first in notes) pending = null }
    choosing?.let { date ->
        fun start(fill: Boolean) {
            choosing = null
            create(NoteDraft(RuText.dateWithYear(date), if (fill) Notebook.journal(date, entries, journal) else "", journalDay = date))
        }
        AlertDialog(onDismissRequest = { choosing = null }, title = { Text(RuText.dateWithYear(date)) },
            text = { Text(tr("Добавить выполненные дела, переносы, привычки и события дня?")) },
            confirmButton = { PinButton({ start(true) }) { Text(tr("Заполнить")) } },
            dismissButton = { PinTextButton({ start(false) }) { Text(tr("Чистый лист")) } })
    }
    if (!desktop) {
        DisposableEffect(nav, selected != null || graph != null) {
            nav.fullScreen = selected != null || graph != null
            onDispose { nav.fullScreen = false }
        }
    }
    back(graph != null || selected != null) { if (graph != null) graph = null else open(null) }
    if (graph != null) {
        NoteGraph(docs, graph.orEmpty(), { graph = null }) { doc ->
            graph = null
            if (doc.note != null) open(doc.id) else access.open(doc)
        }
        return
    }
    val filtered = remember(notes, page, query, path, includeArchive) {
        notes.filter { (_, n) -> n.visible(page, path, includeArchive && query.isNotBlank()) &&
            (query.isBlank() || Search.matchesAll(query.removePrefix("#"), listOf(n.title, n.body, n.folder, n.tags))) }
            .keys.let { ids -> entries.filter { it.id in ids } }
            .sortedWith(compareByDescending<EntryEntity> { notes[it.id]?.pinned }.thenByDescending { it.updatedAt })
    }
    val id = selected
    val current = entries.firstOrNull { it.id == id && !it.deleted && it.entryType == EntryType.NOTE }
    val note = notes[id] ?: pending?.takeIf { it.first == id }?.second
    BoxWithConstraints(Modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp)) {
        val split = desktop && maxWidth >= 740.dp
        val wide = split && maxWidth >= 960.dp
        val sidebar = wide && foldersShown
        val shelves: @Composable () -> Unit = {
            for (s in Shelf.entries.dropLast(1)) {
                PinFilterChip(page == s, { page = s }, { Text(s.title()) })
            }
            folders.forEach { (folder, n) ->
                PinFilterChip(page == Shelf.FOLDER && path == folder, { page = Shelf.FOLDER; path = folder },
                    { Text(n.icon.ifBlank { "▸" } + " " + folder, color = folderColor(n.color), maxLines = 2) })
            }
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sidebar) Column(Modifier.width(166.dp).verticalScroll(rememberScrollState())) {
                Text(tr("Заметки"), style = MaterialTheme.typography.titleLarge)
                shelves()
            }
            if (split || id == null) Column(if (split) Modifier.width(310.dp) else Modifier.weight(1f)) {
                NoteStrip {
                    if (!sidebar) Text(tr("Заметки"), style = MaterialTheme.typography.titleLarge)
                    if (wide) PinTextButton({ foldersShown = !foldersShown }) { Text(tr("Папки")) }
                    PinTextButton({ graph = "" }) { Text(tr("Граф")) }
                    PinTextButton({ day(today) }) { Text(tr("Дневник")) }
                    if (!desktop) HelpButton(HelpTopic.NOTES)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f), singleLine = true,
                        label = { Text(tr("Поиск по заметкам")) }, textStyle = MaterialTheme.typography.bodyLarge)
                    PinTextButton({ grid = !grid }) { Text(if (grid) tr("Список") else tr("Плитки")) }
                }
                if (!sidebar) NoteStrip { shelves() }
                if (query.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(includeArchive, { includeArchive = it })
                    Text(tr("Искать и в архиве"))
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    if (filtered.isEmpty()) Text(if (query.isEmpty()) tr("Здесь пока нет заметок") else tr("Ничего не найдено"),
                        Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyVerticalGrid(GridCells.Fixed(if (grid) 2 else 1), contentPadding = PaddingValues(top = 8.dp, bottom = 80.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.id }) { e ->
                            val n = notes.getValue(e.id)
                            Surface(onClick = { open(e.id) }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                                color = if (id == e.id) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text((if (n.pinned) "★ " else "") + n.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (n.body.isNotBlank()) Text(remember(n.body) { DocumentRef.excerpt(n.body) }, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                    val info = listOfNotNull(if (n.archived) tr("Архив") else null, n.folder.takeIf { it.isNotBlank() },
                                        e.tagList.joinToString(" ") { "#" + it }.takeIf { docs.tags && it.isNotBlank() })
                                    if (info.isNotEmpty()) Text(info.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium, color = folderColor(n.color))
                                }
                            }
                        }
                    }
                    PinAddButton({
                        val folder = if (page == Shelf.FOLDER) path else ""
                        create(NoteDraft(folder = folder, icon = folders[folder]?.icon.orEmpty(), color = folders[folder]?.color ?: 0,
                            template = page == Shelf.TEMPLATES))
                    }, Modifier.align(Alignment.BottomEnd).padding(10.dp)) { Text("+ " + tr("Заметка")) }
                }
            }
            if (split || id != null) Box(Modifier.weight(1f).fillMaxHeight()) {
                if (id == null || note == null) {
                    PinTextButton({ open(null) }, Modifier.align(Alignment.Center)) { Text(tr("Выберите заметку")) }
                } else key(id) {
                    NoteEditor(id, note, current, notes, folders, entries, people, today, desktop,
                        heading, { heading = "" }, { open(null) }, { graph = "notes/" + id }, save, voice, files)
                }
            }
        }
    }
}
