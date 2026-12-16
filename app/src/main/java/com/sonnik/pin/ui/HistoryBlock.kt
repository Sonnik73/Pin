package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.Occurrence
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr
import java.time.ZoneId

/** Сколько повторов показано, пока список не развёрнут. */
private const val HISTORY_PREVIEW = 5

/**
 * «История повторов» периодической задачи: итог и сами повторы, новые сверху. Общая для телефона и Windows,
 * как карточки важных дат. Пустая история ничего не рисует.
 *
 * Комментарии принадлежат повтору: [notes] — записанное за прошедшие повторы, по дням повтора ([TaskComment.of]); под строкой
 * повтора стоят его комментарии. [onNote] — добавить комментарий к повтору (его день); null — комментарии только читают.
 * [onRemove] — убрать комментарий (день повтора и его номер среди комментариев дня); null — убрать нельзя, убирают в два шага.
 * Дни с комментариями, но без строки повтора (о них не знает журнал), идут после повторов — с датой и комментариями.
 */
@Composable
fun HistoryBlock(
    history: OccurrenceHistory,
    today: Long,
    modifier: Modifier = Modifier,
    notes: Map<Long, List<TaskComment>> = emptyMap(),
    onNote: ((Long) -> Unit)? = null,
    onRemove: ((Long, Int) -> Unit)? = null,
) {
    if (history.occurrences.isEmpty() && notes.isEmpty()) return
    // Развёрнутость — сохраняемое состояние: после поворота или смены темы (телефон) развёрнутая история не сворачивается.
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll) history.occurrences else history.occurrences.take(HISTORY_PREVIEW)
    val known = history.occurrences.map { it.day }.toSet()
    val extra = notes.keys.filter { it !in known }.sortedDescending()
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            if (history.occurrences.isEmpty()) tr("История повторов") else tr("История повторов · {0}", History.summary(history)),
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
        )
        shown.forEach { o -> OccurrenceLine(History.describe(o, today), o.day, notes[o.day].orEmpty(), today, onNote, onRemove) }
        extra.forEach { day -> OccurrenceLine(RuText.date(day, today), day, notes.getValue(day), today, onNote, onRemove) }
        if (history.occurrences.size > shown.size) {
            TextButton(onClick = { showAll = true }) { Text(tr("Ещё {0}", history.occurrences.size - shown.size)) }
        } else if (showAll) {
            TextButton(onClick = { showAll = false }) { Text(tr("Свернуть")) }
        }
    }
}

/** Строка повтора с его комментариями под ней; [onNote] = null — знака «💬» нет, [onRemove] = null — убрать нельзя. */
@Composable
private fun OccurrenceLine(line: String, day: Long, notes: List<TaskComment>, today: Long, onNote: ((Long) -> Unit)?, onRemove: ((Long, Int) -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(line, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant, modifier = Modifier.weight(1f))
        if (onNote != null) {
            // Комментарий к повтору: «💬» в конце строки — в том числе к только что выполненному, которого на экранах уже нет.
            Text(
                "💬",
                style = MaterialTheme.typography.bodySmall,
                color = colors.primary,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = tr("Комментарий к повтору")) { onNote(day) }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
    notes.forEachIndexed { index, c ->
        NoteRow(c, today, onRemove?.let { remove -> { remove(day, index) } })
    }
}

/** Комментарий повтора: когда, к какому пункту и что записано; убрать — в два шага («×» → «Да, удалить» / «Нет»). */
@Composable
private fun NoteRow(c: TaskComment, today: Long, onRemove: (() -> Unit)?) {
    // По комментарию: убрали один — вопрос «удалить?» не переходит на соседний.
    var asking by remember(c) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val zone = remember { ZoneId.systemDefault() }
    Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                RuText.commentedAt(c.at, today, zone) + (c.item?.let { " · " + tr("к пункту «{0}»", it) } ?: ""),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(c.text, style = MaterialTheme.typography.bodyMedium)
        }
        if (asking) {
            TextButton(onClick = onRemove ?: {}) { Text(tr("Да, удалить"), color = colors.error) }
            TextButton(onClick = { asking = false }) { Text(tr("Нет")) }
        } else if (onRemove != null) {
            Text(
                "×",
                style = MaterialTheme.typography.titleMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable(onClickLabel = tr("Удалить комментарий")) { asking = true }
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}
