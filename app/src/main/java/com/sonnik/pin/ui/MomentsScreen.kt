package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.Tags
import java.time.LocalDate
import com.sonnik.pin.engine.tr

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Важные даты по годам, новые сверху; поиск по названию, заметке и тегам. Под каждой — счётчик «прошло…». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MomentsScreen(
    ui: PinUi,
    onSave: (
        id: String?, title: String, body: String, day: Long, end: Long?, tags: List<String>, group: String?, ongoing: Boolean,
        remind: Moments.Remind?,
    ) -> Unit,
    onDelete: (String) -> Unit,
    onSettings: () -> Unit,
    /** Переключатель «Планы / Важные даты» вместо заголовка. */
    switcher: (@Composable () -> Unit)? = null,
    /** Какая группа открыта сразу (для скриншотов). */
    initialGroup: String? = null,
) {
    // null — диалог закрыт; "" — новая дата.
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var group by rememberSaveable { mutableStateOf(initialGroup) }
    val all = remember(ui.entries) { ui.entries.values.filter { it.entryType == EntryType.MOMENT && it.momentDay != null } }
    val groups = remember(all) { Moments.groups(all.map { it.momentGroup }) }
    val colors = remember(all) { Moments.groupColors(all.map { it.momentGroup }) }
    // Сохранённый фильтр мог остаться от группы, которой больше нет (последнюю запись удалили или перенесли в другую):
    // тогда показываются все записи с отмеченным «Все», а не пустой список без единого отмеченного чипа.
    val activeGroup = group?.takeIf { g -> groups.any { Moments.sameGroup(it, g) } }
    // Группа и поиск пересчитываются только при их смене, а не при каждой перерисовке экрана.
    val inGroup = remember(all, activeGroup) { if (activeGroup == null) all else all.filter { Moments.sameGroup(it.momentGroup, activeGroup) } }
    val found = remember(inGroup, query) {
        inGroup.filter { Search.matchesAll(query, listOf(it.title, it.body, it.tagList.joinToString(" "), it.momentGroup)) }
            .sortedWith(compareByDescending<EntryEntity> { it.momentDay }.thenByDescending { it.createdAt })
    }
    Scaffold(
        modifier = Modifier.cityBackdrop(),
        containerColor = tabCanvasColor(),
        topBar = {
            TopAppBar(
                title = { switcher?.invoke() ?: Text(tr("Важные даты"), fontWeight = FontWeight.SemiBold) },
                actions = { IconButton(onClick = onSettings) { Icon(Icons.Filled.Settings, contentDescription = tr("Настройки")) } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { editing = "" }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(tr("Дата")) })
        },
    ) { padding ->
        if (all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    tr("Отмечайте здесь важное: «пришла награда», «начался отпуск на 17 дней», «переехали». Потом легко найти, когда это было, а под каждой датой видно, сколько прошло времени."),
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "search") {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(tr("Найти: отпуск, награда…"), maxLines = 1) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, tr("Очистить")) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            if (groups.isNotEmpty()) {
                item(key = "groups") {
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        ChipRow {
                            androidx.compose.material3.FilterChip(selected = activeGroup == null, onClick = { group = null }, label = { Text(tr("Все")) })
                            groups.forEach { g ->
                                androidx.compose.material3.FilterChip(
                                    selected = Moments.sameGroup(activeGroup, g),
                                    onClick = { group = if (Moments.sameGroup(activeGroup, g)) null else g },
                                    label = { Text(g) },
                                    leadingIcon = { GroupDot(groupColor(g, colors)) },
                                )
                            }
                        }
                    }
                }
            }
            if (activeGroup != null && inGroup.isNotEmpty()) {
                item(key = "summary") {
                    val s = Moments.summary(inGroup.map { Moments.Item(it.momentDay!!, it.momentEnd, it.momentOngoing) }, ui.today)
                    val name = groups.firstOrNull { Moments.sameGroup(it, activeGroup) } ?: activeGroup!!
                    GroupSummaryCard(name, s, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), groupColor(name, colors))
                }
            }
            if (found.isEmpty()) {
                item(key = "none") {
                    Text(tr("Ничего не нашлось."), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(20.dp))
                }
            }
            found.groupBy { LocalDate.ofEpochDay(it.momentDay!!).year }.forEach { (year, list) ->
                item(key = "y-$year") {
                    Text(
                        year.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 22.dp, top = 18.dp, bottom = 6.dp),
                    )
                }
                items(list, key = { it.id }) { m ->
                    MomentCard(m, ui.today, onClick = { editing = m.id }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp), groupColors = colors)
                }
            }
        }
    }

    val id = editing
    if (id != null) {
        MomentDialog(
            moment = if (id.isEmpty()) null else ui.entries[id],
            today = ui.today,
            allTags = ui.allTags,
            groups = groups,
            newGroup = activeGroup,
            onSave = { title, body, day, end, tags, g, ongoing, remind ->
                onSave(id.ifEmpty { null }, title, body, day, end, tags, g, ongoing, remind)
                editing = null
            },
            onDelete = { onDelete(id); editing = null },
            onDismiss = { editing = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MomentDialog(
    moment: EntryEntity?,
    today: Long,
    allTags: Collection<String>,
    groups: List<String>,
    newGroup: String?,
    onSave: (String, String, Long, Long?, List<String>, String?, Boolean, Moments.Remind?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(moment?.title ?: "") }
    var body by rememberSaveable { mutableStateOf(moment?.body ?: "") }
    var tags by rememberSaveable { mutableStateOf(moment?.tagList?.joinToString(", ") ?: "") }
    var day by rememberSaveable { mutableStateOf(moment?.momentDay ?: today) }
    // Новая дата из открытой группы — сразу в эту группу.
    var group by rememberSaveable { mutableStateOf(if (moment == null) newGroup.orEmpty() else moment.momentGroup.orEmpty()) }
    val oldEnd = moment?.momentEnd?.takeIf { e -> moment.momentDay?.let { e > it } == true }
    var ongoing by rememberSaveable { mutableStateOf(moment?.momentOngoing == true) }
    var isPeriod by rememberSaveable { mutableStateOf(oldEnd != null || ongoing) }
    var daysText by rememberSaveable { mutableStateOf(oldEnd?.let { e -> Moments.length(moment.momentDay!!, e).toString() } ?: "") }
    var pickDay by rememberSaveable { mutableStateOf(false) }
    var pickEnd by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    // «Напоминать каждый…»: «year», «month», «week:2»; пусто — не напоминать.
    var remindText by rememberSaveable { mutableStateOf(moment?.momentRemind.orEmpty()) }
    val remind = Moments.parseRemind(remindText)
    val days = daysText.toIntOrNull()?.takeIf { it in 1..Moments.MAX_PERIOD_DAYS }
    val running = isPeriod && ongoing
    val end = if (isPeriod && !ongoing && days != null) Moments.endOf(day, days) else null
    val canSave = title.isNotBlank() && (!isPeriod || ongoing || days != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (moment == null) tr("Новая важная дата") else tr("Важная дата")) },
        // Окно учитывает клавиатуру: сжимается над ней, а поле прокручивается к курсору.
        properties = KeyboardAwareDialog,
        modifier = Modifier.keyboardAware(),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text(tr("Что произошло")) }, modifier = Modifier.fillMaxWidth(), keyboardOptions = SENTENCES)
                OutlinedButton(onClick = { pickDay = true }, modifier = Modifier.fillMaxWidth()) {
                    // «С 10 ноября 2026» / «10 ноября 2026 (сегодня)»; по-английски дату с запятой перед годом даёт само ядро.
                    Text((if (isPeriod) tr("С") + " " else "") + Moments.describe(day, null) + if (day == today) " " + tr("(сегодня)") else "")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Период — несколько дней"), modifier = Modifier.weight(1f))
                    Switch(checked = isPeriod, onCheckedChange = { isPeriod = it })
                }
                if (isPeriod) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            ongoing = !ongoing
                            // Сняли «по настоящее время» — значит, закончилось: по умолчанию сегодня.
                            if (!ongoing && daysText.toIntOrNull() == null) daysText = maxOf(1L, today - day + 1).toString()
                        },
                    ) {
                        androidx.compose.material3.Checkbox(checked = ongoing, onCheckedChange = null)
                        Text(tr("По настоящее время"), modifier = Modifier.padding(start = 8.dp))
                    }
                }
                if (isPeriod && ongoing) {
                    Text(
                        tr("Когда закончится — снимите галочку и укажите дату окончания."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (isPeriod && !ongoing) {
                    OutlinedTextField(
                        daysText,
                        { t -> daysText = t.filter(Char::isDigit).take(Moments.DAYS_DIGITS) },
                        label = { Text(tr("Сколько дней")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        supportingText = { Text(tr("Например, 17 — или выберите дату окончания ниже")) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedButton(onClick = { pickEnd = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(end?.let { tr("По {0}", Moments.describe(it, null)) } ?: tr("По какое число…"))
                    }
                }
                Text(
                    Moments.counter(day, end, today, running).let { c -> listOfNotNull(c.main, c.detail).joinToString(" · ") },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                RemindPicker(remind, day) { remindText = it?.let(Moments::format).orEmpty() }
                OutlinedTextField(
                    group, { group = it },
                    label = { Text(tr("Группа — например, «Отпуска»")) },
                    singleLine = true,
                    keyboardOptions = SENTENCES,
                    modifier = Modifier.fillMaxWidth(),
                )
                val others = groups.filterNot { Moments.sameGroup(it, group) }
                if (others.isNotEmpty()) {
                    ChipRow {
                        others.forEach { g ->
                            androidx.compose.material3.AssistChip(onClick = { group = g }, label = { Text(g) })
                        }
                    }
                }
                TagField(tags, { tags = it }, allTags, Modifier.fillMaxWidth())
                MarkdownField(body = body, onChange = { body = it }, modifier = Modifier.fillMaxWidth(), label = tr("Заметка"))
                if (moment != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canSave, onClick = { onSave(title, body, day, end, Tags.parse(tags), Moments.groupName(group), running, remind) }) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )

    // Годы для выбора — обычный диапазон, расширенный, если дата записи выходит за него (иначе выбор даты падает на начальной дате).
    if (pickDay) {
        val state = rememberDatePickerState(initialSelectedDateMillis = day * DAY_MS, yearRange = pickerYears(day))
        DatePickerDialog(
            onDismissRequest = { pickDay = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { day = Math.floorDiv(it, DAY_MS) }
                    pickDay = false
                }) { Text(tr("Готово")) }
            },
            dismissButton = { TextButton(onClick = { pickDay = false }) { Text(tr("Отмена")) } },
        ) { UiLanguage { DatePicker(state = state, showModeToggle = true) } }
    }

    if (pickEnd) {
        val state = rememberDatePickerState(initialSelectedDateMillis = (end ?: day) * DAY_MS, yearRange = pickerYears(end ?: day))
        DatePickerDialog(
            onDismissRequest = { pickEnd = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val (s, e) = Moments.range(day, Math.floorDiv(ms, DAY_MS))
                        day = s
                        daysText = Moments.length(s, e).toString()
                    }
                    pickEnd = false
                }) { Text(tr("Готово")) }
            },
            dismissButton = { TextButton(onClick = { pickEnd = false }) { Text(tr("Отмена")) } },
        ) {
            // Окно диалога даёт пикеру локаль системы — внутри нужна локаль интерфейса.
            UiLanguage { DatePicker(state = state, showModeToggle = true, title = { Text(tr("По какое число"), Modifier.padding(start = 24.dp, top = 16.dp)) }) }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(tr("Удалить «{0}»?", title.trim())) },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(tr("Отмена")) } },
        )
    }
}

/** «Напоминать каждый…»: галочка, затем неделя / месяц / год, для недели — день. */
@Composable
private fun RemindPicker(remind: Moments.Remind?, start: Long, onChange: (Moments.Remind?) -> Unit) {
    val startWeekday = LocalDate.ofEpochDay(start).dayOfWeek.value
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable { onChange(if (remind == null) Moments.Remind(Moments.Every.YEAR, startWeekday) else null) },
    ) {
        androidx.compose.material3.Checkbox(checked = remind != null, onCheckedChange = null)
        Text(tr("Напоминать каждый…"), modifier = Modifier.padding(start = 8.dp))
    }
    if (remind == null) return
    ChipRow {
        listOf(Moments.Every.WEEK to tr("неделю"), Moments.Every.MONTH to tr("месяц"), Moments.Every.YEAR to tr("год")).forEach { (every, label) ->
            androidx.compose.material3.FilterChip(
                selected = remind.every == every,
                onClick = { onChange(remind.copy(every = every)) },
                label = { Text(label) },
            )
        }
    }
    if (remind.every == Moments.Every.WEEK) {
        ChipRow {
            Moments.WEEKDAYS_SHORT.forEachIndexed { i, name ->
                androidx.compose.material3.FilterChip(
                    selected = remind.weekday == i + 1,
                    onClick = { onChange(remind.copy(weekday = i + 1)) },
                    label = { Text(name) },
                )
            }
        }
    }
    Text(
        tr("{0}, утром — вместе со сводкой", Moments.describeRemind(remind, start)),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
