package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.NoteDraft
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

/** У пустого пути снимаем папку, у null открываем создание новой. Вне строки цели нет. */
internal data class NoteDrop(val path: String?) {
    val title get() = when (path) {
        null -> tr("Новая папка")
        "" -> tr("Без папки")
        else -> path
    }
}

internal class NoteDrag {
    var pane: LayoutCoordinates? = null
    private val rows = mutableMapOf<NoteDrop, LayoutCoordinates>()
    var id by mutableStateOf<String?>(null)
        private set
    var position by mutableStateOf(Offset.Zero)
        private set
    var hover by mutableStateOf<NoteDrop?>(null)
        private set
    // Прокрутка может уже изменить координаты строки, пока кадр с новой подсветкой ещё не показан.
    var displayed: NoteDrop? = null
    var atTop = false
    var touch = false
    private var folder = ""

    fun start(id: String, folder: String, down: Offset, touch: Boolean) {
        this.folder = folder
        this.touch = touch
        atTop = pane?.takeIf { it.isAttached }?.let { it.windowToLocal(down).y > it.size.height / 2f } == true
        position = down
        this.id = id
    }

    private fun hit(to: NoteDrop, row: LayoutCoordinates) =
        to.path != folder && row.isAttached && row.boundsInWindow().contains(position)

    fun register(to: NoteDrop, row: LayoutCoordinates) {
        rows[to] = row
        if (id == null) return
        if (hit(to, row)) hover = to else if (hover == to) hover = null
    }

    fun unregister(to: NoteDrop) {
        rows.remove(to)
        if (hover == to) hover = null
    }

    fun update(point: Offset) {
        val moved = point != position
        position = point
        // Используем только видимую часть строк, включая частично прокрученные.
        hover = rows.entries.firstOrNull { (to, row) -> hit(to, row) }?.key
        if (moved && hover != displayed) displayed = null
    }

    fun release(point: Offset): NoteDrop? {
        val shown = displayed
        if (point == position && shown != null) return shown.takeIf { rows[it]?.isAttached == true }
        update(point)
        return hover
    }

    fun clear() {
        id = null
        hover = null
        displayed = null
    }
}

/** До удержания пальцем карточка прокручивается вместе со списком. Мыши достаточно сдвига. */
@Composable
internal fun Modifier.dragNote(
    drag: NoteDrag, id: String, folder: String, label: String, menu: () -> Unit, drop: (NoteDrop) -> Unit,
): Modifier {
    var source by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val onDrop by rememberUpdatedState(drop)
    val haptic = LocalHapticFeedback.current
    return onGloballyPositioned { source = it }
        .graphicsLayer { alpha = if (drag.id == id) .32f else 1f }
        .semantics { onLongClick(label) { menu(); true } }
        .pointerInput(drag, id, folder) {
            awaitEachGesture {
                // В Main вложенная кнопка ⋮ получает нажатие первой.
                val down = awaitFirstDown()
                val touch = down.type != PointerType.Mouse
                if (!touch && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                val slop = if (touch) viewConfiguration.touchSlop else 4.dp.toPx()
                val origin = source?.takeIf { it.isAttached }?.localToWindow(down.position) ?: return@awaitEachGesture
                var moved = false
                try {
                    if (touch) {
                        awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                        drag.start(id, folder, origin, true)
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        if (!touch && change.pressed && !event.buttons.isPrimaryPressed) break
                        val point = source?.takeIf { it.isAttached }?.localToWindow(change.position) ?: break
                        if (!moved && (point - origin).getDistance() >= slop) {
                            moved = true
                            if (!touch && change.pressed) drag.start(id, folder, origin, false)
                        }
                        if (!touch && !moved) {
                            if (!change.pressed) break
                            continue
                        }
                        change.consume()
                        if (drag.id != id) break
                        if (!change.pressed) {
                            if (!moved) menu() else drag.release(point)?.let(onDrop)
                            break
                        }
                        drag.update(point)
                    }
                } finally {
                    if (drag.id == id) drag.clear()
                }
            }
        }
}

@Composable
internal fun Modifier.noteDropTarget(drag: NoteDrag?, to: NoteDrop): Modifier {
    if (drag == null) return this
    DisposableEffect(drag, to) { onDispose { drag.unregister(to) } }
    val primary = MaterialTheme.colorScheme.primary
    return onGloballyPositioned { drag.register(to, it) }
        .then(if (drag.hover == to) Modifier.background(primary.copy(alpha = .16f), MaterialTheme.shapes.medium)
            .border(2.dp, primary, MaterialTheme.shapes.medium) else Modifier)
}

/** Пока палец или курсор у края списка папок, показываем следующие строки. */
@Composable
internal fun Modifier.scrollNoteFolders(drag: NoteDrag, state: ScrollableState): Modifier {
    var viewport by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val edge = with(LocalDensity.current) { 24.dp.toPx() }
    LaunchedEffect(drag, drag.id, state, edge) {
        if (drag.id == null) return@LaunchedEffect
        snapshotFlow {
            val bounds = viewport?.takeIf { it.isAttached }?.boundsInWindow()
            val point = drag.position
            when {
                bounds == null || !bounds.contains(point) -> 0
                point.y < bounds.top + edge -> -1
                point.y > bounds.bottom - edge -> 1
                else -> 0
            }
        }.collectLatest { direction ->
            if (direction == 0) return@collectLatest
            delay(300)
            while (state.scrollBy(direction * edge / 4) != 0f) delay(24)
        }
    }
    return onGloballyPositioned { viewport = it }
}

@Composable
internal fun BoxWithConstraintsScope.NoteDragOverlay(
    drag: NoteDrag, note: NoteDraft, folders: Map<String, NoteDraft>, sidebar: Boolean, split: Boolean,
) {
    val colors = MaterialTheme.colorScheme
    if (!sidebar) {
        val scroll = rememberLazyListState()
        val alignment = if (drag.atTop) Alignment.TopStart else Alignment.BottomStart
        Surface(Modifier.align(alignment).width(if (split) 304.dp else maxWidth).heightIn(max = maxHeight * .46f)
            .padding(8.dp), shape = MaterialTheme.shapes.large, shadowElevation = 10.dp, color = colors.surfaceContainerHigh) {
            Column(Modifier.padding(8.dp)) {
                Text(tr("Перетащите в папку"), Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.titleSmall, color = colors.onSurface)
                LazyColumn(Modifier.scrollNoteFolders(drag, scroll), state = scroll) {
                    items(folders.keys.toList(), key = { it }) { path ->
                        DropRow(drag, NoteDrop(path), path == note.folder, folders.getValue(path).color)
                    }
                    if (note.folder.isNotEmpty()) item { DropRow(drag, NoteDrop("")) }
                    item { DropRow(drag, NoteDrop(null)) }
                }
            }
        }
    }
    val target = drag.hover
    SideEffect { drag.displayed = target }
    var size by remember { mutableStateOf(IntSize.Zero) }
    Surface(Modifier.widthIn(max = 232.dp).onSizeChanged { size = it }.offset {
        val point = drag.pane?.takeIf { it.isAttached }?.windowToLocal(drag.position) ?: Offset.Zero
        val x = if (drag.touch) point.x - size.width / 2 else point.x + 14.dp.toPx()
        val gap = if (drag.touch) 36.dp.toPx() else 24.dp.toPx()
        val y = if (point.y >= size.height + gap) point.y - size.height - gap else point.y + gap
        IntOffset(x.roundToInt().coerceIn(0, (constraints.maxWidth - size.width).coerceAtLeast(0)),
            y.roundToInt().coerceIn(0, (constraints.maxHeight - size.height).coerceAtLeast(0)))
    }, shape = MaterialTheme.shapes.medium, shadowElevation = 8.dp,
        color = if (target == null) colors.surfaceContainerHighest else colors.primaryContainer) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(PinIcons.Sheet, null, Modifier.size(20.dp))
            Column {
                Text(note.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Text(if (target != null) "→ " + target.title else tr("Перетащите в папку"),
                    maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun DropRow(drag: NoteDrag, to: NoteDrop, current: Boolean = false, color: Int = 0) {
    Row(Modifier.fillMaxWidth().noteDropTarget(drag, to).heightIn(min = 48.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(PinIcons.Folder, null, Modifier.size(20.dp), tint = folderColor(color))
        Text(to.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        if (current) Text("✓")
    }
}
