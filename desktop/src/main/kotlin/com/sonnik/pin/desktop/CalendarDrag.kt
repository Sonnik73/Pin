package com.sonnik.pin.desktop

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import kotlin.math.roundToInt

/** Переносится открытый экземпляр задачи, включая досчитанный после ночного переноса. */
internal fun movableTask(entry: EntryEntity, day: Long, today: Long): Boolean {
    if (entry.deleted || entry.disabled) return false
    if (entry.entryType != EntryType.ONE_TIME && entry.entryType != EntryType.RECURRING) return false
    val current = Edits.rolled(entry, today)
    return current.entryStatus == TaskStatus.OPEN && current.dueDay == day
}

/** Координаты мыши и видимой части клеток сравниваем в одном окне, в том числе после прокрутки. */
internal class CalendarDrag(val today: Long, val move: (EntryEntity, Long) -> Unit) {
    val cells = mutableMapOf<Long, LayoutCoordinates>()
    var pane: LayoutCoordinates? = null
    var task by mutableStateOf<EntryEntity?>(null)
    var position by mutableStateOf(Offset.Zero)
    var target by mutableStateOf<Long?>(null)

    fun dayAt(point: Offset, from: Long): Long? = cells.entries.firstOrNull { (day, cell) ->
        day >= today && day != from && cell.isAttached && cell.boundsInWindow().contains(point)
    }?.key

    fun clear() {
        target = null
        task = null
    }
}

/** До сдвига мыши оставляем обычный щелчок по дню или карточке, в том числе по её кнопкам. */
@Composable
internal fun Modifier.dragCalendarTask(drag: CalendarDrag, entry: EntryEntity, day: Long): Modifier {
    if (!remember(entry, day, drag.today) { movableTask(entry, day, drag.today) }) return this
    var source by remember { mutableStateOf<LayoutCoordinates?>(null) }
    return onGloballyPositioned { source = it }
        .pointerHoverIcon(PointerIcon.Hand)
        .pointerInput(drag, entry, day) {
            val threshold = 4.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (down.type != PointerType.Mouse || !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
                var moving = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (change.isConsumed) break
                        if (!moving) {
                            if (!change.pressed) break
                            if ((change.position - down.position).getDistance() < threshold) continue
                            moving = true
                            drag.task = entry
                        }
                        change.consume()
                        val layout = source?.takeIf { it.isAttached } ?: break
                        val point = layout.localToWindow(change.position)
                        val to = drag.dayAt(point, day)
                        if (!change.pressed) {
                            if (to != null) drag.move(entry, to)
                            break
                        }
                        if (!event.buttons.isPrimaryPressed) break
                        drag.position = point
                        drag.target = to
                    }
                } finally {
                    if (moving) drag.clear()
                }
            }
        }
}

@Composable
internal fun BoxWithConstraintsScope.CalendarDragPreview(drag: CalendarDrag) {
    val task = drag.task ?: return
    val to = drag.target
    var size by remember { mutableStateOf(IntSize.Zero) }
    Surface(
        modifier = Modifier.widthIn(max = 248.dp).onSizeChanged { size = it }.offset {
            val point = drag.pane?.takeIf { it.isAttached }?.windowToLocal(drag.position) ?: Offset.Zero
            val x = (point.x + 14.dp.toPx()).roundToInt()
            val y = (point.y - size.height - 12.dp.toPx()).roundToInt()
            IntOffset(x.coerceIn(0, (constraints.maxWidth - size.width).coerceAtLeast(0)),
                y.coerceIn(0, (constraints.maxHeight - size.height).coerceAtLeast(0)))
        },
        shape = RoundedCornerShape(12.dp),
        color = if (to != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 6.dp,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (to != null) "→ " + RuText.date(to, drag.today) else tr("Перетащите на сегодня или будущий день"),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
