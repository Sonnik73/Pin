package com.sonnik.pin.desktop

import com.sonnik.pin.ui.readableInk
import com.sonnik.pin.ui.habitInk
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.streakMotion
import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.pauseLabel
import com.sonnik.pin.ui.HabitDetails
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.data.habitDesign
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.tr
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle

// ---------- Привычки ----------

@Composable
internal fun HabitsPane(data: PinData, today: Long, store: PinStore?) {
    val open = LocalActions.current.open
    var creating by remember { mutableStateOf(false) }
    val habits = remember(data) { data.entries.filter { !it.deleted && it.entryType == EntryType.HABIT }.sortedBy { it.createdAt } }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
            PaneHeader(tr("Привычки"), tr("Отмечайте дни — щелчок по кружку"), tr("Привычка")) { creating = true }
        }
        LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxWidth().weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (habits.isEmpty()) item { Hint(tr("Привычек пока нет. Например: «Зарядка», «Читать 20 страниц».")) }
            items(habits, key = { it.id }) { h ->
                val info = data.habitInfo(h, today)
                HabitCard(h, info, today, onOpen = { open(h) }, onToggle = { day ->
                    store?.commit { Edits.toggleHabit(it, h.id, day, today, System.currentTimeMillis()) }
                })
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (creating && store != null) HabitWindow(data, null, today, store) { creating = false }
}

@Composable
internal fun HabitWindow(data: PinData, id: String?, today: Long, store: PinStore, close: () -> Unit) {
    EditDialog(if (id == null) tr("Новая привычка") else tr("Привычка"), 760, topic = HelpTopic.HABITS, onClose = close) {
        HabitContent(
            data, id, today,
            onSave = { title, rule, remind, design ->
                store.commitEditOrNotice(id) { Edits.saveHabit(it, id, title, rule, remind, today, System.currentTimeMillis(), design).first }
            },
            onToggle = { day -> if (id != null) store.commit { Edits.toggleHabit(it, id, day, today, System.currentTimeMillis()) } },
            onPause = { days ->
                if (id != null) store.commitEditOrNotice(id) { Edits.pauseHabit(it, id, days, today, System.currentTimeMillis()) }
            },
            onDelete = { hid -> store.commit { Edits.delete(it, hid, System.currentTimeMillis()) }; close() },
            onClose = close,
        )
    }
}

@Composable
internal fun HabitContent(
    data: PinData, id: String?, today: Long,
    onSave: (String, RepeatRule?, Int?, HabitDesign) -> Boolean,
    onToggle: (Long) -> Unit, onDelete: (String) -> Unit, onClose: () -> Unit,
    onPause: (Int) -> Unit,
) {
    var editing by remember(id) { mutableStateOf(id == null) }
    fun back() {
        if (id == null) onClose() else editing = false
    }
    if (editing) {
        HabitEditor(data, id, today, onSave = { title, rule, remind, design ->
            // Оставляем черновик открытым при ошибке записи или удалении с другого устройства.
            if (onSave(title, rule, remind, design)) back()
        }, onDelete = onDelete, onClose = ::back)
        return
    }
    val habit = id?.let(data.byId::get)?.takeUnless { it.deleted }
    DialogBody(buttons = {
        Spacer(Modifier.weight(1f))
        PinOutlinedButton(onClick = onClose) { Text(tr("Закрыть")) }
        if (habit != null) PinButton(onClick = { editing = true }) { Text(tr("Редактировать")) }
    }) {
        if (habit == null) Text(tr("Записи больше нет"))
        else HabitDetails(habit.title, data.habitInfo(habit, today), today, habit.timeMinutes, onToggle, onPause, fieldTextStyle)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitCard(h: EntryEntity, info: HabitInfo, today: Long, onOpen: () -> Unit, onToggle: (Long) -> Unit) {
    val stats = Habits.stats(info, today)
    Card(onClick = onOpen) {
        PaneLine(496.dp, text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(listOf(info.icon, h.title).filter { it.isNotBlank() }.joinToString(" "), color = MaterialTheme.colorScheme.readableInk(habitInk(info.color)), style = MaterialTheme.typography.bodyLarge)
                    val parts = buildList {
                        info.pauseLabel(today)?.let { add(it) }
                        add(h.rule?.let(RepeatRule::describe) ?: tr("каждый день"))
                        h.timeMinutes?.let { add("⏰ " + RuText.time(it)) }
                        if (stats.best > stats.current) add(tr("лучшее {0}", stats.best))
                        stats.rate30?.let { add(tr("{0}% за 30 дней", (it * 100).toInt())) }
                    }
                    Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val flame = streakMotion(stats.current)
                if (stats.current > 0) Text("🔥 ${stats.current}", flame.padding(horizontal = 6.dp), style = MaterialTheme.typography.titleSmall)
            }
        }) {
            // Неделя: семь дней до сегодня включительно.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (day in today - 6..today) {
                    val scheduled = Habits.isScheduled(info, day)
                    val tracked = day >= info.startDay
                    val isDone = tracked && day in info.doneDays
                    val scheme = MaterialTheme.colorScheme
                    Column(
                        Modifier.semantics { contentDescription = RuText.dateWithYear(day) }
                            .toggleable(isDone, enabled = tracked, role = Role.Checkbox) { onToggle(day) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            LocalDate.ofEpochDay(day).dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, Strings.locale()),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (day == today) scheme.primary else scheme.onSurfaceVariant,
                        )
                        Box(
                            Modifier.size(28.dp).clip(CircleShape)
                                .background(if (isDone) scheme.primary else Color.Transparent)
                                .border(2.dp, if (isDone) scheme.primary else if (scheduled) scheme.outline else scheme.outlineVariant, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isDone) Text("✓", color = scheme.onPrimary, style = MaterialTheme.typography.labelMedium)
                        }
                        Text(info.markMinutes[day]?.takeIf { isDone }?.let(RuText::time).orEmpty(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

/** null в выборе дней означает, что пользователь не менял расписание из файла. */
internal fun habitRuleAfterEdit(stored: RepeatRule?, picked: Set<DayOfWeek>?): RepeatRule? = when {
    picked == null -> stored
    picked.isEmpty() || picked.size == 7 -> null
    else -> RepeatRule.Weekly(picked)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitEditor(
    data: PinData,
    id: String?,
    today: Long,
    onSave: (String, RepeatRule?, Int?, HabitDesign) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    val habit = id?.let(data.byId::get)
    val initial = habit?.habitDesign() ?: HabitDesign()
    var design by remember(id) { mutableStateOf(initial) }
    val stored = habit?.rule
    var picked by remember(id) { mutableStateOf<Set<DayOfWeek>?>(null) }
    val days = picked ?: when (stored) {
        null, RepeatRule.Daily -> DayOfWeek.entries.toSet()
        is RepeatRule.Weekly -> stored.days
        else -> emptySet()
    }
    var title by remember(id) { mutableStateOf(habit?.title ?: "") }
    var remind by remember(id) { mutableStateOf(habit?.timeMinutes?.let(RuText::time) ?: "") }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val time = if (remind.isBlank()) null else DateText.parseTime(remind)
    val rule = habitRuleAfterEdit(stored, picked)
    // «Сохранить» недоступен, пока ничего не менялось; удаление привычки с её историей — в два шага.
    val unchanged = design == initial && habit != null && habit.title == title.trim() && stored == rule && picked?.isEmpty() != true && habit.timeMinutes == time
    val askDelete = rememberAsk(id) { habit?.let { onDelete(it.id) } }
    // «Выход» спрашивает о набранном: окно отмечает себя, пока «Сохранить» есть чем нажать.
    val draftKey = remember { Any() }
    DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
    SideEffect { if (!unchanged) Drafts.set(draftKey) else Drafts.forget(draftKey) }
    DialogBody(
        buttons = {
            if (habit != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить привычку?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            // Ошибка проверки показывается по нажатию — строкой над кнопками, всегда на виду.
            PinButton(enabled = !unchanged, onClick = {
                when {
                    title.isBlank() -> error = tr("Напишите привычку")
                    picked?.isEmpty() == true -> error = tr("Выберите хотя бы один день")
                    remind.isNotBlank() && time == null -> error = tr("Время — в виде 8:30")
                    else -> onSave(title, rule, time, design)
                }
            }) { Text(tr("Сохранить")) }
        },
        error = error,
    ) {
        OutlinedTextField(title, { title = it; error = null }, label = { Text(tr("Привычка")) }, textStyle = fieldTextStyle, singleLine = true, isError = error != null && title.isBlank(), modifier = Modifier.fillMaxWidth())
        FieldLabel(tr("По каким дням"))
        if (picked == null && stored != null && days.isEmpty()) {
            Text(RepeatRule.describe(stored), color = MaterialTheme.colorScheme.primaryInk)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { dow ->
                PinFilterChip(
                    selected = dow in days,
                    onClick = { picked = if (dow in days) days - dow else days + dow },
                    label = { Text(dow.getDisplayName(TextStyle.SHORT_STANDALONE, Strings.locale())) },
                )
            }
        }
        com.sonnik.pin.ui.HabitOptions(design, today, fieldTextStyle) { design = it }
        OutlinedTextField(
            remind, { remind = it; error = null },
            label = { Text(tr("Напомнить в")) },
            textStyle = fieldTextStyle,
            singleLine = true,
            isError = remind.isNotBlank() && time == null,
            supportingText = { Text(if (remind.isNotBlank() && time == null) tr("например, 8:30") else tr("напоминание придёт в это время; пусто — без напоминания")) },
            modifier = Modifier.width(260.dp),
        )
    }
}
