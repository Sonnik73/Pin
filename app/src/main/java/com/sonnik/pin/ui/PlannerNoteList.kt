package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import java.time.Instant
import java.time.ZoneId

internal enum class Shelf { ALL, INBOX, PINNED, DAILY, TEMPLATES, ARCHIVE, TRASH, FOLDER }
internal enum class NoteOrder { EDITED, CREATED, TITLE }

internal class NoteLibrary(
    page: Shelf = Shelf.ALL, path: String = "", query: String = "", archive: Boolean = false,
    order: NoteOrder = NoteOrder.EDITED, grid: Boolean = false, showFolders: Boolean = true,
) {
    var page by mutableStateOf(page)
    var path by mutableStateOf(path)
    var query by mutableStateOf(query)
    var archive by mutableStateOf(archive)
    var order by mutableStateOf(order)
    var grid by mutableStateOf(grid)
    var showFolders by mutableStateOf(showFolders)

    fun select(item: NoteShelf) {
        page = item.page
        path = item.path
    }

    companion object {
        val saver = listSaver<NoteLibrary, Any>(
            save = { listOf(it.page.name, it.path, it.query, it.archive, it.order.name, it.grid, it.showFolders) },
            restore = { NoteLibrary(Shelf.valueOf(it[0] as String), it[1] as String, it[2] as String, it[3] as Boolean,
                NoteOrder.valueOf(it[4] as String), it[5] as Boolean, it[6] as Boolean) },
        )
    }
}

private fun Shelf.title() = when (this) {
    Shelf.ALL -> tr("Все заметки")
    Shelf.INBOX -> tr("Входящие")
    Shelf.PINNED -> tr("Закреплено")
    Shelf.DAILY -> tr("Дневник")
    Shelf.TEMPLATES -> tr("Шаблоны")
    Shelf.ARCHIVE -> tr("Архив")
    Shelf.TRASH -> tr("Корзина")
    Shelf.FOLDER -> tr("Папка")
}

internal fun NoteDraft.visible(page: Shelf, path: String, includeArchive: Boolean): Boolean {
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

internal data class NoteShelf(val page: Shelf, val count: Int, val path: String = "", val icon: String = "", val color: Int = 0)

internal fun noteShelves(notes: Collection<NoteDraft>, folders: Map<String, NoteDraft>) = buildList {
    for (s in Shelf.entries.dropLast(1)) add(NoteShelf(s, notes.count { it.visible(s, "", false) }))
    val counts = mutableMapOf<String, Int>()
    for (n in notes) if (!n.trashed && !n.archived) {
        var path = n.folder
        while (path.isNotEmpty()) {
            counts[path] = counts.getOrDefault(path, 0) + 1
            path = path.substringBeforeLast('/', "")
        }
    }
    for ((path, n) in folders) add(NoteShelf(Shelf.FOLDER, counts[path] ?: 0, path, n.icon, n.color))
}

@Composable
internal fun NoteShelves(shelves: List<NoteShelf>, page: Shelf, path: String, drag: NoteDrag?, select: (NoteShelf) -> Unit) {
    val colors = MaterialTheme.colorScheme
    for ((index, item) in shelves.withIndex()) {
        val folder = item.page == Shelf.FOLDER
        val current = page == item.page && (!folder || path == item.path)
        if (folder && shelves[index - 1].page != Shelf.FOLDER) {
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Text(tr("Папки"), Modifier.padding(10.dp), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
        }
        val icon = when (item.page) {
            Shelf.ALL -> PinIcons.Sheet
            Shelf.INBOX -> Icons.Default.Email
            Shelf.PINNED -> Icons.Default.Star
            Shelf.DAILY -> Icons.Default.DateRange
            Shelf.TEMPLATES -> PinIcons.Matrix
            Shelf.ARCHIVE -> PinIcons.Archive
            Shelf.TRASH -> Icons.Default.Delete
            Shelf.FOLDER -> PinIcons.Folder
        }
        val unfile = item.page == Shelf.INBOX && drag?.id != null
        val target = when {
            folder -> Modifier.noteDropTarget(drag, NoteDrop(item.path))
            unfile -> Modifier.noteDropTarget(drag, NoteDrop(""))
            else -> Modifier
        }
        Row(Modifier.fillMaxWidth().then(target).background(if (current) colors.primary.copy(alpha = .13f) else Color.Transparent,
            MaterialTheme.shapes.medium).clickable { select(item) }.semantics { selected = current }
            .heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tint = when { current -> colors.primary; folder -> folderColor(item.color); else -> colors.onSurfaceVariant }
            val depth = item.path.count { it == '/' }.coerceAtMost(3)
            if (depth > 0) Spacer(Modifier.width((depth * 10 - 8).dp))
            if (item.icon.isBlank() || item.icon == "▸") Icon(icon, null, Modifier.size(19.dp), tint)
            else Text(item.icon, Modifier.width(19.dp), color = tint)
            Text(if (folder) item.path.substringAfterLast('/') else if (unfile) tr("Без папки") else item.page.title(), Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!unfile && item.count > 0) Text(item.count.toString(), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun NoteList(
    modifier: Modifier, library: NoteLibrary, shelves: List<NoteShelf>,
    desktop: Boolean, split: Boolean, wide: Boolean, state: LazyGridState,
    entries: List<EntryEntity>, notes: Map<String, NoteDraft>,
    selected: String?, today: Long, open: (String) -> Unit, create: () -> Unit,
    graph: () -> Unit, journal: () -> Unit, jump: () -> Unit, newFolder: () -> Unit,
    removeFolder: (() -> Unit)?, action: (String, NoteCommand) -> Unit, drag: NoteDrag, drop: (String, NoteDrop) -> Unit,
    chatTemplate: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val sidebar = wide && library.showFolders
    val page = library.page
    val path = library.path
    val query = library.query
    val order = library.order
    val grid = library.grid
    val archive = library.archive
    var choose by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    val tags = LocalDocuments.current?.documents?.tags == true
    Column(modifier.fillMaxHeight().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
            if (wide && !sidebar) NoteAction(Icons.Default.Menu, tr("Показать папки")) { library.showFolders = true }
            Box(Modifier.weight(1f)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (sidebar) Modifier else
                    Modifier.clickable { choose = true }.semantics { contentDescription = tr("Разделы и папки") }),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(if (page == Shelf.FOLDER) path else if (page == Shelf.ALL && !sidebar) tr("Заметки") else page.title(),
                        Modifier.weight(1f, fill = false), style = if (split) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!sidebar) Icon(Icons.Default.ArrowDropDown, null, tint = colors.primary)
                }
                DropdownMenu(choose, { choose = false }, Modifier.width(242.dp)) {
                    Column(Modifier.padding(horizontal = 8.dp)) {
                        NoteShelves(shelves, page, path, drag = null) { choose = false; library.select(it) }
                    }
                }
            }
            NoteAction(PinIcons.Jump, tr("Быстрый переход"), jump)
            NoteAction(Icons.Default.DateRange, tr("Дневник"), journal)
            if (!desktop) HelpButton(HelpTopic.NOTES)
        }
        NoteSearch(query, tr("Поиск по заметкам"), submit = { entries.firstOrNull()?.let { open(it.id) } }, change = { library.query = it })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(Modifier.heightIn(min = 48.dp).clickable { options = true }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(PinIcons.Sort, tr("Сортировка"), Modifier.size(19.dp), colors.onSurfaceVariant)
                    Text(when (order) {
                        NoteOrder.EDITED -> tr("По изменению")
                        NoteOrder.CREATED -> tr("По созданию")
                        NoteOrder.TITLE -> tr("По названию")
                    } + " · " + entries.size, color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelLarge,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                DropdownMenu(options, { options = false }) {
                    for ((key, name) in listOf(NoteOrder.EDITED to tr("По изменению"), NoteOrder.CREATED to tr("По созданию"),
                        NoteOrder.TITLE to tr("По названию"))) {
                        DropdownMenuItem({ Text(name) }, { options = false; library.order = key },
                            trailingIcon = { if (key == order) Icon(Icons.Default.Check, null) })
                    }
                }
            }
            PinTextButton(graph, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(tr("Граф")) }
            NoteAction(if (grid) PinIcons.Outline else PinIcons.Matrix, if (grid) tr("Список") else tr("Плитки")) { library.grid = !grid }
        }
        if (query.isNotBlank() && page != Shelf.ARCHIVE && page != Shelf.TRASH) Row(
            Modifier.fillMaxWidth().clickable { library.archive = !archive }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(archive, { library.archive = it })
            Text(tr("Искать и в архиве"), style = MaterialTheme.typography.bodyMedium)
        }
        if (page == Shelf.TEMPLATES) chatTemplate()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (entries.isEmpty() && (page != Shelf.TEMPLATES || query.isNotBlank())) {
                Column(Modifier.align(Alignment.Center).verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (query.isBlank()) tr("Здесь пока нет заметок") else tr("Ничего не найдено"), color = colors.onSurfaceVariant)
                    if (removeFolder != null && query.isBlank()) {
                        PinTextButton(removeFolder) { Text(tr("Удалить пустую папку")) }
                    }
                }
            } else LazyVerticalGrid(if (grid) GridCells.Adaptive(130.dp) else GridCells.Fixed(1), state = state,
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(entries, key = { it.id }) { e ->
                    NoteCard(e, notes.getValue(e.id), query, today, e.id == selected, tags, grid, drag, { drop(e.id, it) },
                        { open(e.id) }, { action(e.id, it) })
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PinAddButton(create, Modifier.weight(1.3f), contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("+ " + tr("Заметка"))
            }
            PinOutlinedButton(newFolder, Modifier.weight(1f).noteDropTarget(if (sidebar) drag else null, NoteDrop(null)),
                contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text("+ " + tr("Папка"))
            }
        }
    }
}

/** Если запрос содержит и название, и текст, показываем фрагмент по слову из текста. */
internal fun NoteDraft.bodyTerm(query: String, aliases: List<String> = emptyList()): String? =
    Search.normalize(query).split(' ').firstOrNull {
        it.isNotBlank() && !Search.matchesAll(it, listOf(title, folder) + aliases)
    }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NoteCard(e: EntryEntity, note: NoteDraft, query: String, today: Long, active: Boolean, tags: Boolean,
    grid: Boolean, drag: NoteDrag, drop: (NoteDrop) -> Unit, open: () -> Unit, action: (NoteCommand) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val docs = LocalDocuments.current?.documents
    var menu by remember(e.id) { mutableStateOf(false) }
    val actionsLabel = tr("Действия с заметкой")
    val term = remember(query, note.title, note.folder) {
        val words = Search.normalize(query.trim().removePrefix("#"))
        if (words.isEmpty()) "" else note.bodyTerm(words) ?: words.substringBefore(' ')
    }
    val detail = remember(note.body, term, docs) {
        docs?.excerpt(note.body, term) ?: DocumentRef.excerpt(note.body, term)
    }
    fun highlight(text: String) = buildAnnotatedString {
        append(text)
        val index = if (term.isBlank()) -1 else text.replace('ё', 'е', ignoreCase = true).indexOf(term, ignoreCase = true)
        if (index >= 0) addStyle(SpanStyle(background = colors.primary.copy(alpha = .24f)), index, index + term.length)
    }
    Surface(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
        border = if (active) BorderStroke(1.dp, colors.primary.copy(alpha = .65f)) else null,
        color = if (active) colors.primary.copy(alpha = .10f) else colors.surfaceContainer) {
        val gestures = if (note.trashed) Modifier.combinedClickable(onClick = open,
            onLongClickLabel = actionsLabel, onLongClick = { menu = true })
        else Modifier.clickable(onClick = open).dragNote(drag, e.id, note.folder, actionsLabel, { menu = true }, drop)
        Column(Modifier.fillMaxWidth().noteContextMenu { menu = true }.then(gestures)
            .semantics { selected = active }.padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (note.pinned) Icon(Icons.Default.Star, tr("Закреплено"), Modifier.size(17.dp), colors.primary)
                Text(highlight(note.title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Default.MoreVert, actionsLabel, Modifier.size(20.dp), colors.onSurfaceVariant)
                    }
                    if (menu) NoteMenu(note, { menu = false }, open, action)
                }
            }
            if (detail.isNotBlank()) Text(highlight(detail), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                maxLines = if (grid) 4 else 2, overflow = TextOverflow.Ellipsis)
            val date = Instant.ofEpochMilli(e.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
            val info = listOfNotNull(if (note.archived) tr("Архив") else null, note.folder.takeIf { it.isNotBlank() },
                e.tagList.joinToString(" ") { "#" + it }.takeIf { tags && it.isNotBlank() })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(info.joinToString(" · "), Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium, color = folderColor(note.color))
                if (!grid || info.isEmpty()) Text(RuText.date(date, today), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        }
    }
}
