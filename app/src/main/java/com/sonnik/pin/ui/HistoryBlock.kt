package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.tr

/** Сколько повторов показано, пока список не развёрнут. */
private const val HISTORY_PREVIEW = 5

/**
 * «История повторов» периодической задачи: итог и сами повторы, новые сверху. Общая для телефона и Windows,
 * как карточки важных дат. Пустая история ничего не рисует.
 */
@Composable
fun HistoryBlock(history: OccurrenceHistory, today: Long, modifier: Modifier = Modifier) {
    if (history.occurrences.isEmpty()) return
    // Развёрнутость — сохраняемое состояние: после поворота или смены темы (телефон) развёрнутая история не сворачивается.
    var showAll by rememberSaveable { mutableStateOf(false) }
    val shown = if (showAll) history.occurrences else history.occurrences.take(HISTORY_PREVIEW)
    val colors = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            tr("История повторов · {0}", History.summary(history)),
            style = MaterialTheme.typography.labelLarge,
            color = colors.primary,
        )
        shown.forEach { o ->
            Text(History.describe(o, today), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (history.occurrences.size > shown.size) {
            TextButton(onClick = { showAll = true }) { Text(tr("Ещё {0}", history.occurrences.size - shown.size)) }
        } else if (showAll) {
            TextButton(onClick = { showAll = false }) { Text(tr("Свернуть")) }
        }
    }
}
