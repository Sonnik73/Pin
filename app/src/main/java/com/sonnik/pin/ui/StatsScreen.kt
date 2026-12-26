package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.averageMark
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.StatBucket
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import kotlin.math.roundToInt

/** Название периода — геттер, а не поле конструктора: язык меняется при работающем приложении. */
private enum class Period {
    WEEK, MONTH, YEAR;

    val title: String get() = when (this) {
        WEEK -> tr("Неделя")
        MONTH -> tr("Месяц")
        YEAR -> tr("Год")
    }
}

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
    var period by rememberSaveable { mutableStateOf(Period.WEEK) }
    val today = ui.today
    val from = when (period) {
        Period.WEEK -> today - 6
        Period.MONTH -> today - 29
        Period.YEAR -> LocalDate.ofEpochDay(today).withDayOfMonth(1).minusMonths(11).toEpochDay()
    }
    val openToday = ui.board.openCount
    val summary = remember(events, from, today, ui.entries, openToday) {
        Stats.summary(events, from, today, today, { ui.entries[it]?.tagList.orEmpty() }, mapOf(today to openToday))
    }
    val buckets = remember(summary, period) { Stats.buckets(summary.days, byMonth = period == Period.YEAR) }
    val stuck = ui.entries.values
        .filter { it.entryStatus == TaskStatus.OPEN && it.rollovers > 0 && it.dueDay != null }
        .sortedByDescending { it.rollovers }
        .take(Stats.STUCK_SHOWN)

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
                        Period.entries.forEach { p ->
                            PinFilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.title) })
                        }
                    }
                } else {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        Period.entries.forEachIndexed { i, p ->
                            SegmentedButton(selected = p == period, onClick = { period = p }, shape = segmentShape(i, Period.entries.size)) {
                                Text(p.title, maxLines = 1)
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                FlowRow(
                    maxItemsInEachRow = if (maxWidth < 265.dp * LocalDensity.current.fontScale) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Tile(tr("Выполнено"), "${summary.done}", tr("из {0} запланированных", summary.planned), Modifier.weight(1f))
                    Tile(tr("Вовремя"), summary.onTimeShare?.let { "${(it * 100).roundToInt()}%" } ?: "—", tr("не позже исходного дня"), Modifier.weight(1f))
                    Tile(tr("Переносы"), "${summary.rolledOver}", tr("пропущено повторов: {0}", summary.missed), Modifier.weight(1f))
                    Tile(
                        tr("Серия"),
                        "${summary.currentStreak}",
                        // Двумя строками: в половине экрана телефона подпись одной строкой рвётся посередине («лучшая» без числа).
                        tr("{0} без долгов\nлучшая серия: {1}", RuText.plural(summary.currentStreak, "день", "дня", "дней"), summary.bestStreak),
                        Modifier.weight(1f),
                    )
                }
            }
            // Пункты списков («- [ ]» в описании) — только если ими вообще пользовались в этот период.
            if (summary.itemsDone > 0) {
                Tile(tr("Подпункты"), "${summary.itemsDone}", tr("пунктов списков в выполненных задачах"), Modifier.fillMaxWidth())
            }
            // «Не получилось выполнить» — только если нажимали.
            if (summary.failed > 0) {
                Tile(tr("Не получилось"), "${summary.failed}", tr("раз нажали «Не получилось выполнить»"), Modifier.fillMaxWidth())
            }

            if (com.sonnik.pin.engine.Feature.FOCUS.on()) Card(tr("Фокус")) {
                val week = (today - 6..today).sumOf { focusMinutes(events, it) }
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
                    BarChart(buckets, modifier.fillMaxWidth().height(180.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Legend(MaterialTheme.colorScheme.primary, tr("выполнено"))
                    Legend(MaterialTheme.colorScheme.tertiary, tr("не сделано в свой день"))
                }
                com.sonnik.pin.ui.Trends(events, today, summary.days,
                    if (com.sonnik.pin.engine.Feature.HABITS.on()) ui.habits else emptyList(), ui.entries)
            }

            if (summary.byKind.isNotEmpty()) {
                Card(tr("По типам")) {
                    HBars(summary.byKind.map { Stats.kindTitle(it.first) to it.second })
                }
            }
            if (summary.byTag.isNotEmpty()) {
                Card(tr("По тегам")) {
                    HBars(summary.byTag.take(Stats.TAGS_SHOWN).map { (tag, n) -> (if (tag.isEmpty()) tr("без тега") else "#$tag") to n })
                }
            }
            if (stuck.isNotEmpty()) {
                Card(tr("Самые «зависшие»")) {
                    stuck.forEach { e ->
                        Row(Modifier.fillMaxWidth().clickable { onOpen(e.id) }.padding(vertical = 6.dp)) {
                            Text(e.title, modifier = Modifier.weight(1f), maxLines = 1)
                            Text(RuText.rollovers(e.rollovers), color = MaterialTheme.colorScheme.tertiaryInk, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
            if (events.none { it.kind != EntryType.HOLIDAY }) {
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

/** Столбики: снизу выполненное, сверху долги. Подписи — не чаще, чем помещаются. */
@Composable
private fun BarChart(buckets: List<StatBucket>, modifier: Modifier) {
    val done = MaterialTheme.colorScheme.primary
    val debt = MaterialTheme.colorScheme.tertiary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
    val measurer = rememberTextMeasurer()
    Canvas(modifier) {
        if (buckets.isEmpty()) return@Canvas
        val labelHeight = 18.dp.toPx()
        val chartHeight = size.height - labelHeight
        val max = maxOf(1, buckets.maxOf { it.done + it.debts })
        val step = size.width / buckets.size
        val barWidth = (step * 0.62f).coerceAtMost(28.dp.toPx())
        // Сетка: 0, половина, максимум.
        listOf(0f, 0.5f, 1f).forEach { f ->
            val y = chartHeight - chartHeight * f
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        drawGridLabel(measurer, "$max", Offset(0f, 0f), labelColor)
        val labelEvery = when {
            buckets.size <= 12 -> 1
            buckets.size <= 31 -> 5
            else -> 10
        }
        buckets.forEachIndexed { i, b ->
            val x = step * i + (step - barWidth) / 2
            val doneH = chartHeight * b.done / max
            val debtH = chartHeight * b.debts / max
            val radius = CornerRadius(4.dp.toPx())
            if (b.done > 0) drawRoundRect(done, Offset(x, chartHeight - doneH), Size(barWidth, doneH), radius)
            if (b.debts > 0) drawRoundRect(debt, Offset(x, chartHeight - doneH - debtH), Size(barWidth, debtH), radius)
            if (i % labelEvery == 0 || i == buckets.lastIndex) {
                val layout = measurer.measure(b.label, TextStyle(fontSize = 10.sp, color = labelColor))
                drawText(layout, topLeft = Offset(step * i + (step - layout.size.width) / 2, chartHeight + 3.dp.toPx()))
            }
        }
    }
}

private fun DrawScope.drawGridLabel(measurer: TextMeasurer, text: String, at: Offset, color: Color) {
    val layout = measurer.measure(text, TextStyle(fontSize = 10.sp, color = color))
    drawText(layout, topLeft = at)
}

/** Горизонтальные полосы с подписями. */
@Composable
private fun HBars(items: List<Pair<String, Int>>) {
    val max = maxOf(1, items.maxOfOrNull { it.second } ?: 1)
    val color = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (label, n) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.width(120.dp), maxLines = 1)
                Canvas(Modifier.weight(1f).height(12.dp)) {
                    drawRoundRect(track, size = size, cornerRadius = CornerRadius(size.height / 2))
                    drawRoundRect(color, size = Size(size.width * n / max, size.height), cornerRadius = CornerRadius(size.height / 2))
                }
                Text("$n", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(40.dp).padding(start = 8.dp))
            }
        }
    }
}

/** Строки блока «Важные даты» в «Итогах» — одинаковые на телефоне и в Windows (раскладка своя). */
private object MomentStatsText {
    fun ago(e: com.sonnik.pin.engine.Moments.Entry, today: Long): String =
        if (e.start == today) tr("сегодня") else tr("{0} назад", com.sonnik.pin.engine.Moments.span(e.start, today))

    fun ahead(e: com.sonnik.pin.engine.Moments.Entry, today: Long): String = tr("через {0}", com.sonnik.pin.engine.Moments.span(today, e.start))

    // Пояснение идущего периода ядро отдаёт уже без приставки «идёт: » и хвоста « · по настоящее время» (Moments.Counter.detailShort).
    fun activeDetail(e: com.sonnik.pin.engine.Moments.Entry, today: Long): String =
        com.sonnik.pin.engine.Moments.counter(e.start, e.end, today, e.ongoing).detailShort.orEmpty()

    fun year(y: com.sonnik.pin.engine.Moments.YearRow): String =
        listOfNotNull(
            y.count.takeIf { it > 0 }?.let { "$it " + com.sonnik.pin.engine.RuText.plural(it, "запись", "записи", "записей") },
            y.periodDays.takeIf { it > 0 }?.let { tr("{0} в периодах", com.sonnik.pin.engine.Moments.days(it)) },
        ).joinToString(" · ")
}

@Composable
private fun MomentStatsBlock(moments: List<com.sonnik.pin.engine.Moments.Entry>, today: Long, onOpen: (String) -> Unit) {
    val stats = remember(moments, today) { com.sonnik.pin.engine.Moments.stats(moments, today) }
    @Composable
    fun Section(title: String) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primaryInk, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
    }
    @Composable
    fun Line(left: String, right: String, id: String? = null) {
        Row(
            Modifier.fillMaxWidth().then(if (id != null) Modifier.clickable { onOpen(id) } else Modifier).padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(left, modifier = Modifier.weight(1f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(right, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp))
        }
    }
    Text(stats.total.text, style = MaterialTheme.typography.bodyLarge)
    if (stats.active.isNotEmpty()) {
        Section(tr("Сейчас идёт"))
        stats.active.forEach { Line(it.title, MomentStatsText.activeDetail(it, today), it.id) }
    }
    if (stats.last != null || stats.next != null) Section(tr("Последнее и ближайшее"))
    stats.last?.let { Line(it.title, MomentStatsText.ago(it, today), it.id) }
    stats.next?.let { Line(it.title, MomentStatsText.ahead(it, today), it.id) }
    if (stats.groups.isNotEmpty()) {
        Section(tr("По группам"))
        stats.groups.forEach { (name, s) ->
            Text(name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
            Text(s.text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (stats.years.isNotEmpty()) {
        Section(tr("По годам"))
        stats.years.take(Stats.YEARS_SHOWN).forEach { Line(it.year.toString(), MomentStatsText.year(it)) }
    }
}
