package com.sonnik.pin.ui

import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import com.sonnik.pin.engine.RuText
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.TimePicker
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.RepeatRule
import java.time.DayOfWeek
import kotlin.math.roundToInt
import com.sonnik.pin.engine.tr

/** Дни недели — на языке интерфейса, поэтому список геттер, а не значение: язык меняется при работающем приложении. */
private val WEEK: List<Pair<DayOfWeek, String>>
    get() = listOf(
        DayOfWeek.MONDAY to tr("пн"), DayOfWeek.TUESDAY to tr("вт"), DayOfWeek.WEDNESDAY to tr("ср"), DayOfWeek.THURSDAY to tr("чт"),
        DayOfWeek.FRIDAY to tr("пт"), DayOfWeek.SATURDAY to tr("сб"), DayOfWeek.SUNDAY to tr("вс"),
    )

/** Строка привычки: кружок-отметка за сегодня, название, серия. */
@Composable
internal fun HabitRow(title: String, habit: HabitInfo, today: Long, onToggle: () -> Unit, onOpen: () -> Unit, card: Boolean = true, part: TodayPart? = null) {
    val stats = remember(habit, today) { Habits.stats(habit, today) }
    val week = remember(habit, today) { Habits.week(habit, today) }
    val colors = MaterialTheme.colorScheme
    // Внутри другой карточки («Итоги») — без своей подложки.
    PinCard(
        if (card) Modifier.padding(horizontal = 16.dp, vertical = if (part == null) 4.dp else 0.dp) else Modifier,
        part = part,
        onClick = onOpen,
        color = if (card) colors.surfaceContainer else androidx.compose.ui.graphics.Color.Transparent,
    ) {
    Column {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = if (card) 12.dp else 0.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Кольцо — неделя (отмечено из запланированного), внутри — отметка за сегодня (зелёная: успех).
        val (doneFill, doneMark) = doneColors(colors.background.luminance() < 0.5f)
        val toggle = guardToggle(habit.doneDays) { onToggle() }
        ProgressRing(
            fraction = if (week.second == 0) 0f else week.first.toFloat() / week.second,
            size = 44.dp,
            stroke = 4.dp,
            color = habitInk(habit.color),
            track = colors.tertiary.copy(alpha = 0.15f),
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .background(if (stats.doneToday) doneFill else colors.surface, CircleShape)
                    .border(2.dp, if (stats.scheduledToday || stats.doneToday) doneFill else colors.outlineVariant, CircleShape)
                    .clickable { toggle(!stats.doneToday) },
                contentAlignment = Alignment.Center,
            ) {
                if (stats.doneToday) Icon(Icons.Filled.Check, contentDescription = tr("Отмечено"), tint = doneMark, modifier = Modifier.size(18.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(listOf(habit.icon, title).filter { it.isNotBlank() }.joinToString(" "), style = MaterialTheme.typography.bodyLarge)
            if (habit.breaks.any { today in it }) Text(tr("Пауза"))
            Text(
                buildList {
                    habit.markMinutes[today]?.let { add("✓ " + RuText.time(it)) }
                    if (week.second > 0) add(tr("неделя {0}/{1}", week.first, week.second))
                    if (!stats.scheduledToday) add(tr("сегодня не по плану"))
                    stats.rate30?.let { add(tr("{0}% за 30 дней", (it * 100).roundToInt())) }
                }.joinToString(" · "),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        if (stats.current > 0) {
            Text("🔥 ${stats.current}", style = MaterialTheme.typography.titleSmall, color = colors.tertiary)
        }
    }
    if (card) HabitWeek(habit, today)
    }
    }
}

/** Карточка привычки: название, расписание, серии, тепловая карта года. [habitId] = null — новая. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun HabitScreen(
    ui: PinUi,
    habitId: String?,
    onSave: (title: String, rule: RepeatRule?, remindAt: Int?) -> Unit,
    onToggle: (day: Long) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
    onStyledSave: ((String, RepeatRule?, Int?, com.sonnik.pin.data.HabitDesign) -> Unit)? = null,
) {
    val entry = habitId?.let { ui.entries[it] }
    var designFields by rememberSaveable(habitId) { mutableStateOf(entry?.extra) }
    val design = remember(designFields) { com.sonnik.pin.data.decodeHabitDesign(designFields) }
    val habit = ui.habits.firstOrNull { it.id == habitId }
    var title by rememberSaveable { mutableStateOf(entry?.title ?: "") }
    val stored = entry?.rule
    val initialMask = (stored as? RepeatRule.Weekly)?.days?.fold(0) { acc, d -> acc or (1 shl d.ordinal) } ?: 0x7f
    var mask by rememberSaveable { mutableIntStateOf(initialMask) }
    // Правило привычки могло прийти из файла или из Windows другого вида («каждые 3 дня», «каждый месяц»), а карточка умеет
    // только «каждый день» и дни недели. Пока дни не выбирали, сохраняется прежнее правило — иначе оно молча становилось «каждый день».
    var keepRule by rememberSaveable { mutableStateOf(stored != null) }
    // Чипы показывают только то, что карточка умеет: «чужое» правило не выглядит выбранным «каждый день».
    val foreignRule = stored?.takeIf { it !is RepeatRule.Weekly && it != RepeatRule.Daily }
    val foreign = keepRule && foreignRule != null
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var remindAt by rememberSaveable { mutableStateOf(entry?.timeMinutes) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val rule: RepeatRule? = when {
        keepRule -> stored
        mask == 0x7f || mask == 0 -> null
        else -> RepeatRule.Weekly(DayOfWeek.entries.filter { mask and (1 shl it.ordinal) != 0 }.toSet())
    }
    BackHandler(onBack = onClose)
    fun save() {
        if (title.isBlank()) return
        if (onStyledSave == null) onSave(title, rule, remindAt) else onStyledSave(title, rule, remindAt, design)
        onClose()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (entry == null) tr("Новая привычка") else tr("Привычка")) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
                actions = {
                    if (entry != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, tr("Удалить")) }
                    TextButton(onClick = ::save, enabled = title.isNotBlank()) { Text(tr("Сохранить")) }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text(tr("Привычка")) },
                placeholder = { Text(tr("Зарядка, 2 литра воды, читать 20 минут")) },
                singleLine = true,
                keyboardOptions = SENTENCES,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(tr("По каким дням"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            foreignRule?.let {
                Text(
                    tr("Расписание привычки — «{0}», его задали вне телефона. Здесь можно выбрать только «каждый день» или дни недели; пока дни не выбраны, остаётся прежнее расписание.", RepeatRule.describe(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !foreign && mask == 0x7f, onClick = { keepRule = false; mask = 0x7f }, label = { Text(tr("Каждый день")) })
                WEEK.forEach { (d, label) ->
                    val bit = 1 shl d.ordinal
                    FilterChip(selected = !foreign && mask != 0x7f && mask and bit != 0, onClick = {
                        keepRule = false
                        mask = if (mask == 0x7f) bit else (mask xor bit).takeIf { it != 0 } ?: 0x7f
                    }, label = { Text(label) })
                }
            }
            HabitOptions(design, ui.today) { designFields = it.encode(null) }
            Text(tr("Напоминание"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = remindAt != null,
                    onClick = { pickTime = true },
                    label = { Text(remindAt?.let { tr("🔔 в {0}", RuText.time(it)) } ?: tr("🔔 Выбрать время")) },
                )
                if (remindAt != null) {
                    FilterChip(selected = false, onClick = { remindAt = null }, label = { Text(tr("Без напоминания")) })
                }
            }
            if (remindAt != null) {
                Text(
                    tr("Придёт в выбранные дни, если привычка ещё не отмечена. В уведомлении — кнопка «Отмечено»."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (habit != null) {
                val stats = Habits.stats(habit, ui.today)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatTile(tr("Серия"), "🔥 ${stats.current}", Modifier.weight(1f))
                    StatTile(tr("Лучшая"), "${stats.best}", Modifier.weight(1f))
                    StatTile(tr("30 дней"), stats.rate30?.let { "${(it * 100).roundToInt()}%" } ?: "—", Modifier.weight(1f))
                }
                Text(tr("Год"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Heatmap(habit, ui.today)
                // Пояснение «сегодняшний день — кружком, прошлые — кружками ниже» убрано: оно описывает то, что видно под ним.
                LastWeek(habit, ui.today, onToggle)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (pickTime) {
        val initial = remindAt ?: (8 * 60)
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(tr("Когда напомнить")) },
            // Окно диалога даёт пикеру локаль системы — внутри нужна локаль интерфейса.
            text = { UiLanguage { TimePicker(state = state) } },
            confirmButton = { TextButton(onClick = { remindAt = state.hour * 60 + state.minute; pickTime = false }) { Text(tr("Готово")) } },
            dismissButton = { TextButton(onClick = { remindAt = null; pickTime = false }) { Text(tr("Без напоминания")) } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить привычку?")) },
            text = { Text(tr("Отметки останутся в журнале, но привычка пропадёт из списков.")) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(); onClose() }) { Text(tr("Удалить")) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена")) } },
        )
    }
}

@Composable
private fun StatTile(title: String, value: String, modifier: Modifier) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp), modifier = modifier.softCard(14.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Кружок привычки не отправляет одно и то же дважды. Быстрое двойное нажатие приходило, пока база ещё не ответила: «отметить»
 * и следом «снять» отменяли друг друга — визуально ничего не происходило. Теперь, пока ответ не пришёл (не изменились
 * [key] — отметки привычки), то же желаемое состояние повторно не уходит; ответ так и не пришёл — кружок снова нажимается.
 */
@Composable
private fun guardToggle(vararg key: Any?, onToggle: () -> Unit): (Boolean) -> Unit {
    var pending by remember(*key) { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(pending) {
        if (pending != null) {
            kotlinx.coroutines.delay(REJECT_RESET_MS)
            pending = null
        }
    }
    return { want: Boolean ->
        if (pending != want) {
            pending = want
            onToggle()
        }
    }
}

/** Последние 7 дней: отметить или снять отметку за прошедший день. */
@Composable
private fun LastWeek(habit: HabitInfo, today: Long, onToggle: (Long) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        // Неделя привычки: отмеченные дни — зелёные (успех), обводка плана — акцентом.
        val (doneFill, doneMark) = doneColors(colors.background.luminance() < 0.5f)
        for (d in today - 6..today) {
            // Дни до того, как привычку начали вести, не нажимаются и не красятся: правило такую отметку не ставит, серия
            // и кольцо её не считают — а раньше здесь светились зелёные кружки, которых в счёте не было.
            val tracked = d >= habit.startDay
            val done = tracked && d in habit.doneDays
            val scheduled = Habits.isScheduled(habit, d)
            val toggle = guardToggle(habit.doneDays, d) { onToggle(d) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val dow = java.time.LocalDate.ofEpochDay(d).dayOfWeek
                Text(
                    WEEK.first { it.first == dow }.second,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (d == today) colors.primary else colors.onSurfaceVariant,
                )
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .size(36.dp)
                        .background(if (done) doneFill else colors.surface, CircleShape)
                        .border(1.5.dp, if (scheduled) colors.primary else colors.outlineVariant, CircleShape)
                        .then(if (tracked) Modifier.clickable { toggle(!done) } else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        java.time.LocalDate.ofEpochDay(d).dayOfMonth.toString(),
                        color = if (done) doneMark else if (tracked) colors.onSurface else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
                habit.markMinutes[d]?.let { Text(RuText.time(it), style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}

/** Тепловая карта года: столбец — неделя, строка — день недели. */
@Composable
private fun Heatmap(habit: HabitInfo, today: Long) {
    val cells = remember(habit, today) { Habits.heatmap(habit, today) }
    // Отмеченные дни — зелёные, как отметки привычки.
    val done = doneColors(MaterialTheme.colorScheme.background.luminance() < 0.5f).first
    val missed = MaterialTheme.colorScheme.surfaceVariant
    val off = MaterialTheme.colorScheme.surfaceContainer
    Canvas(Modifier.fillMaxWidth().aspectRatio(cells.size / 7f)) {
        val weeks = cells.size
        val gap = 2.dp.toPx()
        val cell = minOf((size.width - gap * (weeks - 1)) / weeks, (size.height - gap * 6) / 7)
        cells.forEachIndexed { w, week ->
            week.forEachIndexed { i, c ->
                if (c.future) return@forEachIndexed
                // Дни до начала привычки — как выходные: отметка за них (могла остаться от прежних версий) не считается и не светится.
                val color = when {
                    c.day < habit.startDay -> off
                    c.done -> done
                    c.scheduled -> missed
                    else -> off
                }
                drawRoundRect(color, Offset(w * (cell + gap), i * (cell + gap)), Size(cell, cell), CornerRadius(cell / 4))
            }
        }
    }
}

/** Вкладка «Привычки» — вместо «Итогов», когда статистика выключена в «Функциях». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HabitsTabScreen(
    ui: PinUi,
    onHabitOpen: (String?) -> Unit,
    onHabitToggle: (String) -> Unit,
    onFocus: () -> Unit,
    onSettings: () -> Unit,
) {
    Scaffold(
        modifier = Modifier.cityBackdrop(),
        containerColor = tabCanvasColor(),
        topBar = {
            TopAppBar(
                title = { Text(tr("Привычки"), fontWeight = FontWeight.SemiBold) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = tr("Настройки")) } },
            )
        },
        floatingActionButton = {
            androidx.compose.material3.ExtendedFloatingActionButton(
                onClick = { onHabitOpen(null) },
                icon = { Icon(Icons.Filled.Add, null) },
                text = { Text(tr("Привычка")) },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(bottom = 96.dp)) {
            if (ui.habits.isEmpty()) {
                Text(
                    tr("Ежедневные действия с сериями: зарядка, вода, чтение. Отмечаются кружком здесь и на «Сегодня»; можно поставить напоминание."),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            }
            ui.habits.forEach { h ->
                HabitRow(ui.entries[h.id]?.title ?: "", h, ui.today, onToggle = { onHabitToggle(h.id) }, onOpen = { onHabitOpen(h.id) })
            }
            if (com.sonnik.pin.engine.Feature.FOCUS.on()) {
                TextButton(onClick = onFocus, modifier = Modifier.padding(start = 8.dp, top = 8.dp)) { Text(tr("⏱ Начать фокус")) }
            }
        }
    }
}
