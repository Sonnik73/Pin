package com.sonnik.pin.desktop

import com.sonnik.pin.ui.readableInk
import androidx.compose.ui.graphics.compositeOver
import com.sonnik.pin.ui.tertiaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.chipShape
import com.sonnik.pin.ui.softCard

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.sonnik.pin.ui.StatsBars
import com.sonnik.pin.ui.MomentStatsBlock
import com.sonnik.pin.ui.StatsBarChart
import com.sonnik.pin.ui.StatsTiles
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.engine.focusMinutes
import com.sonnik.pin.data.toStatEvent
import com.sonnik.pin.data.matrixItems
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.Focus
import com.sonnik.pin.engine.FocusPhase
import com.sonnik.pin.engine.FocusState
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Matrix
import com.sonnik.pin.engine.MatrixItem
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.averageMark
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.StatsPeriod
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.delay

// ---------- Итоги ----------

internal fun PinData.statEvents(): List<StatEvent> = journal.map { it.toStatEvent() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatsPane(data: PinData, today: Long, onFocus: () -> Unit = {}) {
    val actions = LocalActions.current
    var period by remember { mutableStateOf(StatsPeriod.WEEK) }
    val from = period.start(today)
    val events = remember(data) { data.statEvents() }
    val currentBoard = remember(data, today) { data.board(today) }
    val openToday = currentBoard.openCount
    val history = remember { Stats.History() }
    val summary = remember(events, from, today, data.byId, openToday) {
        history.summary(events, from, today, today, { data.byId[it]?.tagList.orEmpty() }, mapOf(today to openToday))
    }
    val buckets = remember(summary.days, period, Strings.lang) { Stats.buckets(summary.days, period == StatsPeriod.YEAR) }
    val stuck = Stats.stuck(currentBoard)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 900.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val narrow = maxWidth < 440.dp * LocalDensity.current.fontScale
                FlowRow(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Итоги"), style = MaterialTheme.typography.headlineLarge,
                        modifier = if (narrow) Modifier.fillMaxWidth() else Modifier.weight(1f).align(Alignment.CenterVertically))
                    StatsPeriod.entries.forEach { p ->
                        PinFilterChip(selected = p == period, onClick = { period = p }, label = { Text(p.title) })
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
            if (Feature.HABITS.on()) {
                val habits = data.entries.filter { !it.deleted && !it.disabled && it.entryType == EntryType.HABIT }
                if (habits.isNotEmpty()) StatCard(tr("Привычки")) {
                    val open = LocalActions.current.open
                    habits.forEach { habit ->
                        val average = data.habitInfo(habit, today).averageMark(from, today, DesktopPrefs.boundaryMinutes)
                        Text(habit.title + " · " + tr("Среднее время отметки: {0}", average?.let(RuText::time) ?: "—"),
                            Modifier.fillMaxWidth().clickable { open(habit) }.padding(vertical = 6.dp))
                    }
                }
            }
            if (Feature.MOMENTS.on()) {
                val moments = remember(data) { data.entries.mapNotNull { it.toMoment() } }
                if (moments.isNotEmpty()) StatCard(tr("Важные даты")) { MomentStatsBlock(moments, today) { id -> data.byId[id]?.let(actions.open) } }
            }
            StatCard(tr("Выполнено и долги")) {
                com.sonnik.pin.ui.ChartDetails(buckets, events, data.byId, currentBoard, { id -> data.byId[id]?.let(actions.open) }) { modifier ->
                    StatsBarChart(buckets, modifier.fillMaxWidth().height(200.dp))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Legend(MaterialTheme.colorScheme.primary, tr("выполнено"))
                    Legend(MaterialTheme.colorScheme.tertiary, tr("не сделано в свой день"))
                }
                com.sonnik.pin.ui.Trends(events, today, summary.days,
                    if (Feature.HABITS.on()) data.entries.filter { !it.deleted && !it.disabled && it.entryType == EntryType.HABIT }.map { data.habitInfo(it, today) } else emptyList(), data.byId)
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                FlowRow(maxItemsInEachRow = if (maxWidth < 500.dp * LocalDensity.current.fontScale) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (Feature.FOCUS.on()) StatCard(tr("Фокус")) {
                            val week = focusMinutes(events, today - 6, today)
                            Text(tr("Сегодня {0} мин · за 7 дней {1} мин", focusMinutes(events, today), week), style = MaterialTheme.typography.bodyLarge)
                            PinTextButton(onClick = onFocus) { Text(tr("⏱ Начать фокус")) }
                        }
                        if (summary.byKind.isNotEmpty()) StatCard(tr("По типам")) { StatsBars(summary.byKind.map { Stats.kindTitle(it.first) to it.second }) }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        if (summary.byTag.isNotEmpty()) StatCard(tr("По тегам")) {
                            StatsBars(summary.byTag.take(Stats.TAGS_SHOWN).map { (tag, n) -> (if (tag.isEmpty()) tr("без тега") else "#$tag") to n })
                        }
                        if (stuck.isNotEmpty()) StatCard(tr("Самые «зависшие»")) {
                            stuck.forEach { e ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { data.byId[e.id]?.let(actions.open) }.padding(vertical = 6.dp)) {
                                    Text(e.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(RuText.rollovers(e.rollovers), color = MaterialTheme.colorScheme.tertiaryInk, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                        }
                    }
                }
            }
            if (events.none(Stats::isTaskEvent)) {
                Text(
                    tr("Итоги появятся, когда вы начнёте отмечать задачи: каждое выполнение и перенос попадают в журнал."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Tile(title: String, value: String, caption: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp), modifier = modifier.softCard(16.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, minLines = 2)
        }
    }
}

@Composable
private fun StatCard(title: String, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().softCard(16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 10.dp))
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

// ---------- Матрица Эйзенхауэра ----------

/** Открытые задачи и планы для матрицы — с досчитанным переносом. Отбор общий с телефоном и со списком квадранта ([matrixItems]). */
internal fun PinData.matrixItems(today: Long): List<MatrixItem> = matrixItems(entries.map { Edits.rolled(it, today) }, today)

/** Матрица: срочно — сегодня, завтра и перенесённое; важно — высокий приоритет. Звёздочка меняет важность, заголовок поля открывает его задачи списком. */
@Composable
internal fun MatrixPane(data: PinData, today: Long, onImportant: (String, Boolean) -> Unit) {
    val board = remember(data, today) { Matrix.build(data.matrixItems(today), today) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val compact = maxWidth < 560.dp * scale || maxHeight < 520.dp * scale
        val panel = if (compact) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxSize().then(panel).padding(if (compact) 16.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Матрица Эйзенхауэра"), style = MaterialTheme.typography.headlineLarge)
            Text(
                tr("Срочно — на сегодня, завтра или перенесённое. Важно — высокий приоритет: ☆ делает задачу важной. Заголовок поля открывает его задачи списком."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val rows = listOf(Quadrant.DO to Quadrant.SCHEDULE, Quadrant.QUICK to Quadrant.LATER)
            for ((left, right) in rows) {
                if (compact) {
                    for (q in listOf(left, right)) {
                        val height = if (board.getValue(q).isEmpty()) 116.dp else 210.dp
                        QuadrantCard(q, board.getValue(q), data, today, onImportant, Modifier.fillMaxWidth().height(height * scale))
                    }
                } else {
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuadrantCard(left, board.getValue(left), data, today, onImportant, Modifier.weight(1f))
                        QuadrantCard(right, board.getValue(right), data, today, onImportant, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun QuadrantCard(q: Quadrant, items: List<MatrixItem>, data: PinData, today: Long, onImportant: (String, Boolean) -> Unit, modifier: Modifier) {
    val actions = LocalActions.current
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val base = when (q) {
        Quadrant.DO -> ListColor.RED
        Quadrant.SCHEDULE -> ListColor.BLUE
        Quadrant.QUICK -> ListColor.AMBER
        Quadrant.LATER -> ListColor.GRAY
    }.let { Color(if (dark) it.dark else it.light) }
    val colors = MaterialTheme.colorScheme
    val background = base.copy(alpha = if (dark) 0.16f else 0.10f).compositeOver(colors.surface)
    val ink = colors.readableInk(base, background)
    Surface(color = background, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxHeight().softCard(16.dp)) {
        Column(Modifier.padding(top = 12.dp)) {
            // Заголовок поля — вход в окно списка его задач строками «Сегодня»: счётчик в нём тот же, что и в списке.
            Row(
                Modifier.fillMaxWidth().clickable { actions.openEntryList(EntryList(EntryList.Kind.QUADRANT, q.name)) }.padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(q.title, style = MaterialTheme.typography.titleMedium, color = ink, modifier = Modifier.weight(1f))
                Text("${items.count { !it.done }}", style = MaterialTheme.typography.titleMedium, color = ink)
                Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
            }
            Text(q.hint, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 14.dp))
            if (items.isEmpty()) {
                Text(if (q == Quadrant.DO) tr("Пусто — хорошо.") else "—", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(14.dp))
            }
            LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
                items(items, key = { it.id }) { item ->
                    val entry = data.byId[item.id] ?: return@items
                    Row(
                        Modifier.fillMaxWidth().clickable { actions.open(entry) }.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (item.type == EntryType.PLAN) {
                            Text("💡", modifier = Modifier.padding(horizontal = 4.dp))
                        } else {
                            Box(
                                Modifier.size(18.dp).clip(RoundedCornerShape(4.dp))
                                    .background(if (item.done) base else Color.Transparent)
                                    .then(if (item.done) Modifier else Modifier.background(Color.Transparent))
                                    .clickable { actions.toggle(entry, !item.done) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(if (item.done) "✓" else "☐", color = if (item.done) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textDecoration = if (item.done) TextDecoration.LineThrough else null,
                            )
                            val meta = listOfNotNull(
                                item.day?.let { RuText.relativeDay(it, today) },
                                item.timeMinutes?.let { RuText.time(it) },
                                item.rollovers.takeIf { it > 0 }?.let { RuText.rollovers(it) },
                                entry.listId?.let { data.listsById[it]?.name },
                            )
                            if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Text(
                            if (q.important) "★" else "☆",
                            style = MaterialTheme.typography.titleMedium,
                            color = ink,
                            modifier = Modifier.clip(chipShape()).clickable { onImportant(item.id, !q.important) }.padding(6.dp),
                        )
                    }
                }
            }
        }
    }
}

// ---------- Фокус-таймер ----------

/**
 * Помодоро на компьютере: состояние — в реестре (переживает закрытие программы), конец фазы — уведомление Windows.
 * Минуты рабочей фазы пишутся в журнал Pin.zip (событие FOCUS), как на телефоне.
 */
class FocusTimer(private val onWorked: (taskId: String?, minutes: Int, startedAt: Long) -> Unit) {
    private val prefs = pinPreferences("focus")
    var state by mutableStateOf(load())
        private set

    private fun load(): FocusState? {
        val phase = prefs.get("phase", null)?.let { p -> FocusPhase.entries.firstOrNull { it.name == p } } ?: return null
        return FocusState(phase, prefs.getLong("started", 0), prefs.getLong("ends", 0), prefs.getInt("round", 0), prefs.get("task", null))
    }

    private fun save(s: FocusState?, finished: FocusState? = null) {
        if (s == null) {
            prefs.clear()
            if (finished != null) {
                prefs.putInt("round", finished.round)
                prefs.putLong("started", finished.startedAt)
            }
        } else {
            prefs.put("phase", s.phase.name)
            prefs.putLong("started", s.startedAt)
            prefs.putLong("ends", s.endsAt)
            prefs.putInt("round", s.round)
            if (s.taskId != null) prefs.put("task", s.taskId) else prefs.remove("task")
        }
        runCatching { prefs.flush() }
        state = s
    }

    fun start(taskId: String?) {
        val now = System.currentTimeMillis()
        val round = Focus.nextRound(state, prefs.getInt("round", 0), prefs.getLong("started", 0L), now)
        save(Focus.start(now, taskId ?: state?.taskId, round))
    }

    fun stop() {
        val s = state ?: return
        val step = Focus.finish(s, System.currentTimeMillis())
        if (s.phase == FocusPhase.WORK) onWorked(s.taskId, step.workedMinutes, s.startedAt)
        save(null)
    }

    /** Проверка конца фазы: вызывать раз в секунду. Возвращает текст для уведомления, если фаза закончилась. */
    fun tick(now: Long = System.currentTimeMillis()): String? {
        val s = state ?: return null
        if (now < s.endsAt) return null
        val step = Focus.finish(s, now)
        if (s.phase == FocusPhase.WORK) onWorked(s.taskId, step.workedMinutes, s.startedAt)
        save(step.next, s)
        return when (step.next?.phase) {
            FocusPhase.BREAK -> tr("Отрезок закончен — перерыв 5 минут")
            FocusPhase.LONG_BREAK -> tr("Отрезок закончен — длинный перерыв 15 минут")
            else -> tr("Перерыв закончен — можно начинать следующий отрезок")
        }
    }

    companion object {
        fun dayOf(at: Long): Long = DesktopPrefs.logicalDay().dayOf(at)
    }
}

@Composable
internal fun FocusPane(data: PinData, today: Long, timer: FocusTimer?) {
    val state = timer?.state
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(state) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }
    val events = remember(data) { data.statEvents() }
    val taskTitle = state?.taskId?.let { data.byId[it]?.title }
    com.sonnik.pin.ui.PlannerFocusLayout(
        modifier = Modifier,
        title = {
            Text(tr("Фокус"), style = MaterialTheme.typography.headlineLarge)
            Text(
                taskTitle ?: tr("Без задачи — выберите «⏱ Фокус» в меню задачи"),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        clock = { compact ->
            val total = state?.let { it.endsAt - it.startedAt } ?: (25 * 60_000L)
            val remaining = state?.remainingMs(now) ?: total
            val ring = if (state == null || state.phase == FocusPhase.WORK) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
            val track = MaterialTheme.colorScheme.surfaceVariant
            Box(Modifier.size(if (compact) 192.dp else 280.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 14.dp.toPx()
                    val inset = stroke / 2
                    val arc = Size(size.width - stroke, size.height - stroke)
                    drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
                    drawArc(ring, -90f, 360f * (remaining.toFloat() / total), false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(Focus.format(remaining), style = if (compact) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displayLarge, fontWeight = FontWeight.Light)
                    Text(state?.phase?.title ?: tr("25 минут"), style = if (compact) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium, color = ring)
                }
            }
        },
        controls = {
            if (state == null) {
                PinButton(onClick = { timer?.start(null) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Начать 25 минут")) }
            } else {
                PinOutlinedButton(onClick = { timer.stop() }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.phase == FocusPhase.WORK) tr("Остановить (минуты засчитываются)") else tr("Закончить перерыв"))
                }
                if (state.phase != FocusPhase.WORK) {
                    PinButton(onClick = { timer.start(state.taskId) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Сразу следующий отрезок")) }
                }
            }
            Text(
                tr("Сегодня в фокусе: {0} мин", focusMinutes(events, today)) + (state?.round?.takeIf { it > 0 }?.let { tr(" · отрезков подряд: {0}", it) } ?: ""),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                tr("25 минут работы, 5 минут перерыв, каждый четвёртый перерыв — 15 минут. Конец отрезка — уведомлением Windows."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        },
    )
}
