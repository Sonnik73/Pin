package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*

@Composable
internal fun NoteAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    IconButton(onClick) { Icon(icon, label, Modifier.size(21.dp)) }
}

@Composable
internal fun NoteSearch(value: String, hint: String, modifier: Modifier = Modifier,
    submit: (() -> Unit)? = null, change: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.bodyMedium
    BasicTextField(value, change, modifier.fillMaxWidth(), singleLine = true,
        cursorBrush = SolidColor(colors.primary), textStyle = style.copy(color = colors.onSurface),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit?.invoke() ?: defaultKeyboardAction(ImeAction.Search) }),
        decorationBox = { input ->
            Row(Modifier.background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium)
                .heightIn(min = 48.dp).padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, null, Modifier.size(20.dp), colors.onSurfaceVariant)
                Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    if (value.isEmpty()) Text(hint, color = colors.onSurfaceVariant, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
                if (value.isNotEmpty()) NoteAction(Icons.Default.Close, tr("Очистить поиск")) { change("") }
            }
        })
}

/** Один способ выбрать строку мышью, касанием или с клавиатуры, в поиске и при наборе [[. */
@Composable
internal fun NoteChoices(labels: List<Pair<String, String>>, selected: Int, modifier: Modifier = Modifier, choose: (Int) -> Unit) {
    val currentChoice by rememberUpdatedState(choose)
    val state = rememberLazyListState()
    LaunchedEffect(selected, labels) {
        if (labels.isNotEmpty() && state.layoutInfo.visibleItemsInfo.none { it.index == selected &&
                it.offset >= 0 && it.offset + it.size <= state.layoutInfo.viewportEndOffset }) {
            state.scrollToItem(selected.coerceIn(labels.indices))
        }
    }
    LazyColumn(modifier, state) {
        itemsIndexed(labels) { index, (title, folder) ->
            val colors = MaterialTheme.colorScheme
            val bg = if (index == selected) colors.secondaryContainer else colors.surface
            Row(Modifier.fillMaxWidth().background(bg, MaterialTheme.shapes.small).clickable { currentChoice(index) }
                .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (title.startsWith("+ ")) Icons.Default.Add else PinIcons.Sheet, null,
                    Modifier.size(18.dp), tint = colors.primary)
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (folder.isNotEmpty()) Text(folder, style = MaterialTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

internal fun KeyEvent.chooseNote(size: Int, index: Int, move: (Int) -> Unit, dismiss: () -> Unit, pick: (Int) -> Unit): Boolean {
    if (type != KeyEventType.KeyDown || isCtrlPressed || isShiftPressed || isAltPressed) return false
    when {
        key == Key.Escape -> dismiss()
        size == 0 -> return false
        key == Key.DirectionDown -> move((index + 1) % size)
        key == Key.DirectionUp -> move((index + size - 1) % size)
        key == Key.Enter || key == Key.NumPadEnter -> pick(index)
        else -> return false
    }
    return true
}

@Composable
internal fun NoteSwitcher(docs: Documents, recent: List<String>, dismiss: () -> Unit,
    open: (String) -> Unit, create: (String) -> Unit, linkFrom: String? = null, label: String = "") {
    var query by remember { mutableStateOf("") }
    val matches = remember(docs, query, recent, linkFrom) { docs.quickNotes(query, recent, linkFrom) }
    val newTitle = query.trim().ifEmpty { label }
    val labels = remember(matches, query, docs) {
        matches.map { doc ->
            val note = requireNotNull(doc.note)
            val term = note.bodyTerm(query, doc.aliases)
            val detail = term?.let { DocumentRef.excerpt(doc.body, it, docs) }.orEmpty()
            doc.title to listOf(note.folder, detail).filter { it.isNotBlank() }.joinToString(" · ")
        }
    }.toMutableList()
    if (newTitle.isNotBlank() && matches.none { Markdown.sameName(it.title, newTitle) }) {
        labels.add(("+ " + tr("Заметка") + " · " + newTitle) to "")
    }
    var selected by remember(query, matches) { mutableIntStateOf(0) }
    // Строка с тем же индексом после фильтрации может вести к другому документу.
    val choose: (Int) -> Unit = { i ->
        if (i in labels.indices) {
            val match = matches.getOrNull(i)
            dismiss()
            if (match != null) open(match.id) else create(newTitle)
        }
    }
    // Остаёмся в том же окне и сохраняем редактор под поиском, в том числе незавершённый ввод.
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = .46f))
            .clickable(onClickLabel = tr("Закрыть"), onClick = dismiss))
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        // Высота окна не зависит от числа совпадений, в том числе при показе клавиатуры.
        Surface(Modifier.padding(10.dp).widthIn(max = 540.dp).fillMaxWidth().heightIn(max = 460.dp).fillMaxHeight(),
            shape = MaterialTheme.shapes.large, shadowElevation = 6.dp) {
            Column(Modifier.padding(12.dp).onPreviewKeyEvent {
                it.chooseNote(labels.size, selected, { selected = it }, dismiss, choose)
            }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (linkFrom == null) tr("Быстрый переход") else tr("Ссылка на заметку"), Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
                    NoteAction(Icons.Default.Close, tr("Закрыть"), dismiss)
                }
                NoteSearch(query, tr("Название, текст или папка"), Modifier.focusRequester(focus), { choose(selected) }) { query = it }
                if (linkFrom == null && query.isBlank()) Text(if (labels.isEmpty()) tr("Здесь пока нет заметок") else tr("Недавние"),
                    Modifier.padding(10.dp), style = MaterialTheme.typography.labelLarge)
                else Spacer(Modifier.height(8.dp))
                NoteChoices(labels, selected, Modifier.weight(1f).fillMaxWidth(), choose)
            }
        }
    }
}
