package com.sonnik.pin.ui

import com.sonnik.pin.engine.focusMinutes
import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.engine.averageMark
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.StatsPeriod
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.Stats
import androidx.compose.ui.text.style.TextOverflow
import com.sonnik.pin.engine.tr

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    ui: PinUi,
    events: List<StatEvent>,
    onOpen: (String) -> Unit,
    onSettings: () -> Unit,
    onHabitOpen: (String?) -> Unit = {},
    onHabitToggle: (String) -> Unit = {},
    onFocus: () -> Unit = {},
) {
    var period by rememberSaveable { mutableStateOf(StatsPeriod.WEEK) }
    val today = ui.today
    val from = period.start(today)
    val openToday = ui.board.openCount
    val history = remember { Stats.History() }
    val summary = remember(events, from, today, ui.entries, openToday) {
        history.summary(events, from, today, today, { ui.entries[it]?.tagList.orEmpty() }, mapOf(today to openToday))
    }
    val buckets = remember(summary.days, period, Strings.lang) { Stats.buckets(summary.days, period == StatsPeriod.YEAR) }
    val stuck = Stats.stuck(ui.board)

    androidx.compose.material3.Scaffold(
        modifier = Modifier.wallpaper(),
        containerColor = tabCanvasColor(),
        topBar = {
            TopAppBar(
                title = { Text(tr("Статистика"), fontWeight = FontWeight.SemiBold) },
                actions = {
                    HelpButton(HelpTopic.STATS)
                    IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = tr("Настройки")) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 310.dp * LocalDensity.current.fontScale) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatsPeriod.entries.forEach { p ->
                            PinFilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.title) })
                        }
                    }
                } else {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        StatsPeriod.entries.forEachIndexed { i, p ->
                            SegmentedButton(selected = p == period, onClick = { period = p }, shape = segmentShape(i, StatsPeriod.entries.size)) {
                                Text(p.title, maxLines = 1)
                            }
                        }
                    }
                }
            }
            StatsTiles(summary) { title, value, caption, modifier -> Tile(title, value, caption, modifier) }
            // Пункты списков («- [ ]» в описании) — только если ими вообще пользовались в этот период.
            if (summary.itemsDone > 0) {
                Tile(tr("Подпункты"), "${summary.itemsDone}", tr("пунктов списков в выполненных задачах"), Modifier.fillMaxWidth())
            }
            // «Не получилось выполнить» — только если нажимали.
            if (summary.failed > 0) {
                Tile(tr("Не получилось"), "${summary.failed}", tr("раз нажали «Не получилось выполнить»"), Modifier.fillMaxWidth())
            }

            if (com.sonnik.pin.engine.Feature.FOCUS.on()) Card(tr("Фокус")) {
                val week = focusMinutes(events, today - 6, today)
                Text(
                    tr("Сегодня {0} мин · за 7 дней {1} мин", focusMinutes(events, today), week),
                    style = MaterialTheme.typography.bodyLarge,
                )
                PinTextButton(onClick = onFocus) { Text(tr("⏱ Начать фокус")) }
            }

            if (com.sonnik.pin.engine.Feature.HABITS.on()) Card(tr("Привычки")) {
                if (ui.habits.isEmpty()) {
                    Text(
                        tr("Ежедневные действия с сериями: зарядка, вода, чтение. Отмечаются на «Сегодня»."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                ui.habits.forEach { h ->
                    HabitRow(ui.entries[h.id]?.title ?: "", h, ui.today, onToggle = { onHabitToggle(h.id) }, onOpen = { onHabitOpen(h.id) }, card = false)
                    h.averageMark(from, today, ui.dayBoundaryMinutes)?.let {
                        Text(tr("Среднее время отметки: {0}", RuText.time(it)), style = MaterialTheme.typography.bodySmall)
                    }
                }
                PinTextButton(onClick = { onHabitOpen(null) }) { Text(tr("+ Привычка")) }
            }

            if (com.sonnik.pin.engine.Feature.MOMENTS.on()) {
                val moments = remember(ui.entries) { ui.entries.values.mapNotNull { it.toMoment() } }
                if (moments.isNotEmpty()) Card(tr("Важные даты")) { MomentStatsBlock(moments, ui.today, onOpen) }
            }

            Card(tr("Выполнено и долги")) {
                com.sonnik.pin.ui.ChartDetails(buckets, events, ui.entries, ui.board, onOpen) { modifier ->
                    StatsBarChart(buckets, modifier.fillMaxWidth().height(180.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Legend(MaterialTheme.colorScheme.primary, tr("выполнено"))
                    Legend(MaterialTheme.colorScheme.tertiary, tr("не сделано в свой день"))
                }
                com.sonnik.pin.ui.Trends(events, today, summary.days,
                    if (com.sonnik.pin.engine.Feature.HABITS.on()) ui.habits else emptyList(), ui.entries)
            }

            if (summary.byKind.isNotEmpty()) {
                Card(tr("По типам")) {
                    StatsBars(summary.byKind.map { Stats.kindTitle(it.first) to it.second })
                }
            }
            if (summary.byTag.isNotEmpty()) {
                Card(tr("По тегам")) {
                    StatsBars(summary.byTag.take(Stats.TAGS_SHOWN).map { (tag, n) -> (if (tag.isEmpty()) tr("без тега") else "#$tag") to n })
                }
            }
            if (stuck.isNotEmpty()) {
                Card(tr("Самые «зависшие»")) {
                    stuck.forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(e.id) }.padding(vertical = 6.dp)) {
                            Text(e.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(RuText.rollovers(e.rollovers), color = MaterialTheme.colorScheme.tertiaryInk, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (events.none(Stats::isTaskEvent)) {
                Text(
                    tr("Статистика появится, когда вы начнёте отмечать задачи: каждое выполнение и перенос попадают в журнал."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Tile(title: String, value: String, caption: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(18.dp), modifier = modifier.softCard(18.dp)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Text(
                value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Card(title: String, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().softCard(22.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 10.dp))
            content()
        }
    }
}

@Composable
private fun Legend(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).background(color, CircleShape))
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
    }
}
