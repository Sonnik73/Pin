package com.sonnik.pin.desktop

import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.primaryInk
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.sonnik.pin.ui.PinAssistChip
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.tr
import java.time.LocalDate

/** Важные даты и периоды: по годам, новые сверху, поиск; под каждой — счётчик «прошло…». */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MomentsPane(data: PinData, today: Long, store: PinStore?, initialGroup: String? = null) {
    var editing by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var group by remember { mutableStateOf(initialGroup) }
    val all = remember(data) { data.entries.filter { !it.deleted && it.entryType == EntryType.MOMENT && it.momentDay != null } }
    val groups = remember(all) { Moments.groups(all.map { it.momentGroup }) }
    val colors = remember(all) { Moments.groupColors(all.map { it.momentGroup }) }
    // Группа и поиск пересчитываются только при их смене, а не при каждой перерисовке вкладки.
    val inGroup = remember(all, group) { if (group == null) all else all.filter { Moments.sameGroup(it.momentGroup, group) } }
    val found = remember(inGroup, query) {
        inGroup.filter { Search.matchesAll(query, listOf(it.title, it.body, it.tagList.joinToString(" "), it.momentGroup)) }
            .sortedWith(compareByDescending<EntryEntity> { it.momentDay }.thenByDescending { it.createdAt })
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
            PaneHeader(tr("Важные даты"), tr("События и периоды — когда это было и сколько прошло"), tr("Дата")) { creating = true }
            if (all.isNotEmpty()) {
                OutlinedTextField(
                    query, { query = it },
                    placeholder = { Text(tr("Найти: отпуск, награда…")) },
                    textStyle = fieldTextStyle,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
            if (groups.isNotEmpty()) {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PinFilterChip(selected = group == null, onClick = { group = null }, label = { Text(tr("Все")) })
                    groups.forEach { g ->
                        PinFilterChip(
                            selected = Moments.sameGroup(group, g),
                            onClick = { group = if (Moments.sameGroup(group, g)) null else g },
                            label = { Text(g) },
                            leadingIcon = { com.sonnik.pin.ui.GroupDot(com.sonnik.pin.ui.groupColor(g, colors)) },
                        )
                    }
                }
            }
            if (group != null && inGroup.isNotEmpty()) {
                val s = Moments.summary(inGroup.map { Moments.Item(it.momentDay!!, it.momentEnd, it.momentOngoing) }, today)
                val name = groups.firstOrNull { Moments.sameGroup(it, group) } ?: group!!
                com.sonnik.pin.ui.GroupSummaryCard(name, s, Modifier.fillMaxWidth().padding(vertical = 8.dp), com.sonnik.pin.ui.groupColor(name, colors))
            }
        }
        LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxWidth().weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (all.isEmpty()) {
                item {
                    Hint(
                        tr("Отмечайте важное: «пришла награда», «начался отпуск на 17 дней», «переехали». Потом легко найти, когда это было, а под каждой датой видно, сколько прошло времени."),
                    )
                }
            } else if (found.isEmpty()) {
                item { Hint(tr("Ничего не нашлось.")) }
            }
            found.groupBy { LocalDate.ofEpochDay(it.momentDay!!).year }.forEach { (year, list) ->
                item(key = "y:$year") {
                    Text(
                        "$year · ${list.size}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 4.dp),
                    )
                }
                items(list, key = { it.id }) { m -> com.sonnik.pin.ui.MomentCard(m, today, onClick = { editing = m.id }, groupColors = colors) }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (store != null && (creating || editing != null)) {
        val id = editing
        EditDialog(if (id == null) tr("Новая важная дата") else tr("Важная дата"), 640, topic = HelpTopic.MOMENTS, onClose = { creating = false; editing = null }) {
            MomentContent(
                data, id, today,
                groups = groups,
                newGroup = group,
                onSave = { title, body, day, end, tags, g, ongoing, remind ->
                    // Записи уже нет (удалили на другом устройстве) — окно не закрывают: набранное ещё можно забрать.
                    if (store.commitEditOrNotice(id) { Edits.saveMoment(it, id, title, body, day, end, tags, System.currentTimeMillis(), g, ongoing, remind).first }) {
                        creating = false
                        editing = null
                    }
                },
                onDelete = {
                    id?.let { mid -> store.commit { Edits.delete(it, mid, System.currentTimeMillis()) } }
                    editing = null
                },
                onClose = { creating = false; editing = null },
            )
        }
    }
}

/** Набранное в окне важной даты — та же запись, что сохранена ([m]): сохранять нечего, «Сохранить» не нужен. */
internal fun momentUnchanged(
    m: EntryEntity?, title: String, body: String, day: Long?, end: Long?, tags: List<String>, group: String, ongoing: Boolean, remind: Moments.Remind?,
): Boolean {
    if (m == null || m.momentDay == null || day == null) return false
    return m.title == title.trim() && m.body == body && m.momentDay == day && m.momentEnd == end && m.tags == Tags.normalize(tags) &&
        m.momentGroup == Moments.groupName(group) && m.momentOngoing == ongoing && m.momentRemind == remind?.let(Moments::format)
}

/**
 * Проверка полей важной даты: null — всё верно, иначе текст ошибки. [endText] — поле «По»: конец периода считается по полю
 * «Дней», поэтому заполненное, но неверное «По» (опечатка, дата раньше начала) раньше только краснело, а сохраняли период
 * со старым концом. Теперь это ошибка — окно не закрывается.
 */
internal fun momentProblem(title: String, day: Long?, isPeriod: Boolean, ongoing: Boolean, days: Int?, endText: String, today: Long): String? {
    val end = DateText.parse(endText, today)
    return when {
        title.isBlank() -> tr("Напишите, что произошло")
        day == null -> tr("Проверьте дату: например, 10.11.2026")
        isPeriod && !ongoing && endText.isNotBlank() && end == null -> tr("Дата окончания — в виде {0}", DateText.format(today))
        isPeriod && !ongoing && end != null && end < day -> tr("Дата окончания раньше начала периода")
        isPeriod && !ongoing && days == null -> tr("Укажите, сколько дней длится период или по какое число")
        else -> null
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun MomentContent(
    data: PinData,
    id: String?,
    today: Long,
    groups: List<String> = emptyList(),
    newGroup: String? = null,
    onSave: (String, String, Long, Long?, List<String>, String?, Boolean, Moments.Remind?) -> Unit,
    onDelete: () -> Unit,
    onClose: () -> Unit,
) {
    val m = id?.let(data.byId::get)
    val oldEnd = m?.momentEnd?.takeIf { e -> m.momentDay?.let { e > it } == true }
    var title by remember(id) { mutableStateOf(m?.title ?: "") }
    var dateText by remember(id) { mutableStateOf(DateText.format(m?.momentDay ?: today)) }
    var ongoing by remember(id) { mutableStateOf(m?.momentOngoing == true) }
    var isPeriod by remember(id) { mutableStateOf(oldEnd != null || ongoing) }
    var daysText by remember(id) { mutableStateOf(oldEnd?.let { Moments.length(m.momentDay!!, it).toString() } ?: "") }
    var endText by remember(id) { mutableStateOf(oldEnd?.let(DateText::format) ?: "") }
    var tags by remember(id) { mutableStateOf(m?.tagList?.joinToString(", ") ?: "") }
    var group by remember(id) { mutableStateOf(if (m == null) newGroup.orEmpty() else m.momentGroup.orEmpty()) }
    var body by remember(id) { mutableStateOf(m?.body ?: "") }
    var remind by remember(id) { mutableStateOf(Moments.parseRemind(m?.momentRemind)) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val day = DateText.parse(dateText, today)
    val days = daysText.toIntOrNull()?.takeIf { it in 1..Moments.MAX_PERIOD_DAYS }
    val running = isPeriod && ongoing
    val end = if (isPeriod && !ongoing && day != null && days != null) Moments.endOf(day, days) else null
    val parsedTags = Tags.parse(tags)
    // «Сохранить» недоступен, пока ничего не менялось: пустое сохранение переписывало запись и весь файл.
    val unchanged = momentUnchanged(m, title, body, day, end, parsedTags, group, running, remind)
    val askDelete = rememberAsk(id) { m?.let { onDelete() } }
    // «Выход» спрашивает о набранном: окно отмечает себя, пока «Сохранить» есть чем нажать.
    val draftKey = remember { Any() }
    DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
    SideEffect { if (!unchanged) Drafts.set(draftKey) else Drafts.forget(draftKey) }

    DialogBody(
        buttons = {
            if (m != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить важную дату?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            // Ошибка проверки показывается по нажатию — строкой над кнопками, всегда на виду (раньше она была в конце полей,
            // за нижней кромкой окна, и «Сохранить» с пустым названием будто ничего не делал).
            PinButton(
                enabled = !unchanged,
                onClick = {
                    val problem = momentProblem(title, day, isPeriod, ongoing, days, endText, today)
                    if (problem != null) error = problem
                    else if (day != null) onSave(title, body, day, end, parsedTags, group, running, remind)
                },
            ) { Text(tr("Сохранить")) }
        },
        error = error,
    ) {
        OutlinedTextField(
            title, { title = it; error = null },
            label = { Text(tr("Что произошло")) }, textStyle = fieldTextStyle, singleLine = true,
            isError = error != null && title.isBlank(),
            modifier = Modifier.fillMaxWidth(),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                dateText,
                { t ->
                    dateText = t
                    error = null
                    // Сдвинули начало — конец едет следом, длина та же.
                    val s = DateText.parse(t, today)
                    val n = daysText.toIntOrNull()?.takeIf { it in 1..Moments.MAX_PERIOD_DAYS }
                    if (s != null && n != null) endText = DateText.format(Moments.endOf(s, n))
                },
                label = { Text(if (isPeriod) tr("С какого дня") else tr("Дата")) },
                textStyle = fieldTextStyle,
                singleLine = true, isError = day == null,
                modifier = Modifier.width(180.dp),
            )
            Row(Modifier.align(Alignment.CenterVertically).toggleable(isPeriod, role = Role.Switch) { isPeriod = it; error = null },
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Период"), modifier = Modifier.padding(end = 8.dp))
                Switch(checked = isPeriod, onCheckedChange = null)
            }
        }
        if (isPeriod) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.align(Alignment.CenterVertically).toggleable(ongoing, role = Role.Checkbox) { on ->
                    ongoing = on
                    error = null
                    // Сняли «по настоящее время» — значит, закончилось: по умолчанию сегодня.
                    if (!on && day != null && daysText.toIntOrNull() == null) {
                        daysText = maxOf(1L, today - day + 1).toString()
                        endText = DateText.format(maxOf(day, today))
                    }
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Checkbox(checked = ongoing, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                Text(tr("по настоящее время"))
            }
            if (!ongoing) {
                OutlinedTextField(
                    daysText,
                    { t ->
                        daysText = t.filter(Char::isDigit).take(Moments.DAYS_DIGITS)
                        error = null
                        val n = daysText.toIntOrNull()?.takeIf { it in 1..Moments.MAX_PERIOD_DAYS }
                        if (day != null && n != null) endText = DateText.format(Moments.endOf(day, n))
                    },
                    label = { Text(tr("Дней")) }, textStyle = fieldTextStyle, singleLine = true, isError = daysText.isNotEmpty() && days == null,
                    modifier = Modifier.width(90.dp),
                )
                OutlinedTextField(
                    endText,
                    { t ->
                        endText = t
                        error = null
                        val e = DateText.parse(t, today)
                        if (day != null && e != null && e >= day) daysText = Moments.length(day, Moments.range(day, e).second).toString()
                    },
                    label = { Text(tr("По")) }, textStyle = fieldTextStyle, singleLine = true,
                    isError = endText.isNotBlank() && DateText.parse(endText, today).let { it == null || (day != null && it < day) },
                    modifier = Modifier.width(150.dp),
                )
            }
        }
        if (running) Hint(tr("Когда закончится — снимите галочку и укажите дату окончания."))
        if (day != null) {
            val c = Moments.counter(day, end, today, running)
            Text(
                listOfNotNull(Moments.describe(day, end, running, today), c.main, c.detail).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primaryInk,
            )
        }
        if (day != null) {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(
                        checked = remind != null,
                        onCheckedChange = { on -> remind = if (on) Moments.Remind(Moments.Every.YEAR, LocalDate.ofEpochDay(day).dayOfWeek.value) else null },
                    )
                    Text(tr("Напоминать каждый…"))
                }
                remind?.let { r ->
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(Moments.Every.WEEK to tr("неделю"), Moments.Every.MONTH to tr("месяц"), Moments.Every.YEAR to tr("год")).forEach { (every, label) ->
                            PinFilterChip(selected = r.every == every, onClick = { remind = r.copy(every = every) }, label = { Text(label) })
                        }
                    }
                }
            }
            remind?.let { r ->
                if (r.every == Moments.Every.WEEK) {
                    @OptIn(ExperimentalLayoutApi::class)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Moments.WEEKDAYS_SHORT.forEachIndexed { i, name ->
                            PinFilterChip(selected = r.weekday == i + 1, onClick = { remind = r.copy(weekday = i + 1) }, label = { Text(name) })
                        }
                    }
                }
                Text(
                    tr("{0}, утром — вместе со сводкой", Moments.describeRemind(r, day)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 48.dp),
                )
            }
        }
        OutlinedTextField(group, { group = it }, label = { Text(tr("Группа — например, «Отпуска»")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        val others = groups.filterNot { Moments.sameGroup(it, group) }
        if (others.isNotEmpty()) {
            androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                others.forEach { g -> PinAssistChip(onClick = { group = g }, label = { Text(g) }) }
            }
        }
        OutlinedTextField(tags, { tags = it }, label = { Text(tr("Теги через запятую")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(body, { body = it }, label = { Text(tr("Заметка (markdown)")) }, minLines = 4, modifier = Modifier.fillMaxWidth())
    }
}
