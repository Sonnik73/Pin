package com.sonnik.pin.desktop

import com.sonnik.pin.ui.insertWikiLink
import com.sonnik.pin.ui.markdownChange
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.chipShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.tr
import java.time.LocalDate

// ---------- Планы ----------

@Composable
internal fun PlansPane(data: PinData, today: Long, store: PinStore?) {
    var editing by remember { mutableStateOf<String?>(null) }
    var creating by remember { mutableStateOf(false) }
    val nav = com.sonnik.pin.ui.LocalNotes.current
    val visible = com.sonnik.pin.ui.LocalPaneVisible.current
    androidx.compose.runtime.LaunchedEffect(nav?.plan, visible) {
        if (visible && nav?.plan != null && editing == null && !creating) {
            editing = nav.plan
            nav.plan = null
        }
    }
    val plans = remember(data) {
        data.entries.filter { !it.deleted && it.entryType == EntryType.PLAN }
            .groupBy { PlanScope.parse(it.planScope) }
            .toSortedMap(compareBy { PlanScope.sortKey(it) })
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 20.dp)) {
            PaneHeader(tr("Планы"), tr("Без точной даты: на месяц, год или когда-нибудь"), tr("План")) { creating = true }
        }
        LazyColumn(Modifier.widthIn(max = 820.dp).fillMaxWidth().weight(1f).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (plans.isEmpty()) item { Hint(tr("Планов пока нет. Запишите то, что хочется сделать, но без даты.")) }
            plans.forEach { (scope, list) ->
                item(key = "h:" + PlanScope.format(scope)) {
                    Text(
                        PlanScope.describe(scope).replaceFirstChar { it.uppercase() } + " · ${list.size}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 4.dp),
                    )
                }
                items(list.sortedBy { it.createdAt }, key = { it.id }) { plan -> PlanCard(plan) { editing = plan.id } }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
    if (store != null && (creating || editing != null)) {
        val id = editing
        EntryEditorWindow(if (id == null) tr("Новый план") else tr("План"), topic = HelpTopic.PLANS, onClose = { creating = false; editing = null }) {
            PlanContent(
                data, id, today,
                onSave = { title, body, scope, tags ->
                    // Записи уже нет (удалили на другом устройстве) — окно не закрывают: набранное ещё можно забрать.
                    if (store.commitEditOrNotice(id) { Edits.savePlan(it, id, title, body, scope, tags, System.currentTimeMillis()).first }) {
                        creating = false
                        editing = null
                    }
                },
                // Сначала — набранное в окне (как «Сохранить»), затем план → задача, одной записью и на одних данных.
                // Раньше задача собиралась из сохранённого плана: дописанное в окне пропадало, а окно закрывалось.
                onToTask = { pid, day, time, draft ->
                    val now = System.currentTimeMillis()
                    if (store.commitEditOrNotice(pid) { Edits.planToTask(Edits.savePlan(it, pid, draft.title, draft.body, draft.scope, draft.tags, now).first, pid, day, time, now) }) {
                        creating = false
                        editing = null
                    }
                },
                onDelete = { pid -> store.commit { Edits.delete(it, pid, System.currentTimeMillis()) }; editing = null },
                onClose = { creating = false; editing = null },
            )
        }
    }
}

/** Что набрано в окне плана: название, описание, горизонт и теги — их забирают и «Сохранить», и «В задачи». */
internal data class PlanDraft(val title: String, val body: String, val scope: PlanScope, val tags: List<String>)

@Composable
internal fun PlanCard(plan: EntryEntity, onClick: () -> Unit) {
    var expanded by remember(plan.id) { mutableStateOf(false) }
    Card(onClick = onClick) {
        Column {
            Text(plan.title, style = MaterialTheme.typography.bodyLarge)
            val meta = plan.tagList.joinToString("  ") { "#$it" }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (meta.isNotEmpty()) Text(meta, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (plan.body.isNotBlank()) {
                    Text(
                        (if (expanded) "▾ " else "▸ ") + tr("описание"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primaryInk,
                        modifier = Modifier.clip(chipShape()).clickable { expanded = !expanded }.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (expanded) {
                Spacer(Modifier.height(6.dp))
                MarkdownText(plan.body)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlanContent(
    data: PinData,
    id: String?,
    today: Long,
    onSave: (String, String, PlanScope, List<String>) -> Unit,
    /** План → задача на день и время; [PlanDraft] — что набрано в окне, оно уходит в задачу вместе с планом. */
    onToTask: (String, Long, Int?, PlanDraft) -> Unit,
    onDelete: (String) -> Unit,
    onClose: () -> Unit,
) {
    val plan = id?.let(data.byId::get)
    var title by remember(id) { mutableStateOf(plan?.title ?: "") }
    var body by remember(id) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(plan?.body ?: "")) }
    var scope by remember(id) { mutableStateOf(PlanScope.parse(plan?.planScope)) }
    var tags by remember(id) { mutableStateOf(plan?.tagList?.joinToString(", ") ?: "") }
    var taskDate by remember(id) { mutableStateOf(DateText.format(PlanScope.suggestedDay(scope, today))) }
    var taskTime by remember(id) { mutableStateOf("") }
    var error by remember(id) { mutableStateOf<String?>(null) }
    val d = LocalDate.ofEpochDay(today)
    // Сравнение с сохранённым — по тем же правилам, какими запись пишет «Сохранить» (название без краевых пробелов).
    val draft = PlanDraft(title.trim(), body.text, scope, Tags.parse(tags))
    val initial = plan?.let { PlanDraft(it.title, it.body, PlanScope.parse(it.planScope), it.tagList) }
    // Удаление плана — в два шага: отмены в Windows-версии нет.
    val askDelete = rememberAsk(id) { plan?.let { onDelete(it.id) } }
    // «Выход» спрашивает о набранном: окно отмечает себя, пока «Сохранить» есть чем нажать.
    val draftKey = remember { Any() }
    DisposableEffect(draftKey) { onDispose { Drafts.forget(draftKey) } }
    SideEffect { if (title.isNotBlank() && (plan == null || draft != initial)) Drafts.set(draftKey) else Drafts.forget(draftKey) }

    DialogBody(
        buttons = {
            if (plan != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить план?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            // «Сохранить» недоступен, пока ничего не менялось: пустое сохранение переписывало запись и весь файл.
            PinButton(enabled = title.isNotBlank() && (plan == null || draft != initial), onClick = {
                if (draft.title.isBlank()) error = tr("Напишите, что запланировано") else onSave(draft.title, draft.body, draft.scope, draft.tags)
            }) { Text(tr("Сохранить")) }
        },
        error = error,
    ) {
        OutlinedTextField(title, { title = it; error = null }, label = { Text(tr("Что запланировано")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        FieldLabel(tr("Когда"))
        val next = d.plusMonths(1)
        val options = listOf(
            PlanScope.Month(d.year, d.monthValue),
            PlanScope.Month(next.year, next.monthValue),
            PlanScope.Year(d.year),
            PlanScope.Year(d.year + 1),
            PlanScope.Someday,
        ).let { if (scope in it) it else it + scope }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { s -> PinFilterChip(selected = scope == s, onClick = { scope = s }, label = { Text(PlanScope.describe(s)) }) }
        }
        OutlinedTextField(tags, { tags = it }, label = { Text(tr("Теги через запятую")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        val bodyFocus = remember { FocusRequester() }
        PinOutlinedButton(onClick = { body = body.insertWikiLink(); bodyFocus.requestFocus() }) { Text(tr("Ссылка Pin")) }
        OutlinedTextField(
            value = body,
            onValueChange = { new -> body = body.markdownChange(new) },
            label = { Text(tr("Описание (markdown)")) },
            // У нового плана свободно место, которое при правке занимают дата и время перевода в задачу.
            minLines = if (plan == null) 11 else 6,
            modifier = Modifier.fillMaxWidth().focusRequester(bodyFocus),
        )
        com.sonnik.pin.ui.WikiSuggestions(body, { body = it })
        if (plan != null) {
            com.sonnik.pin.ui.DocumentLinks("plans/" + plan.id)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            FieldLabel(tr("Сделать задачей"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val day = DateText.parse(taskDate, today)
                val time = if (taskTime.isBlank()) null else DateText.parseTime(taskTime)
                OutlinedTextField(taskDate, { taskDate = it }, label = { Text(tr("Дата")) }, textStyle = fieldTextStyle, singleLine = true, isError = day == null, modifier = Modifier.width(160.dp))
                OutlinedTextField(taskTime, { taskTime = it }, label = { Text(tr("Время")) }, textStyle = fieldTextStyle, singleLine = true, isError = taskTime.isNotBlank() && time == null, modifier = Modifier.width(120.dp))
                PinOutlinedButton(
                    onClick = {
                        when {
                            draft.title.isBlank() -> error = tr("Напишите, что запланировано")
                            day != null && (taskTime.isBlank() || time != null) -> onToTask(plan.id, day, time, draft)
                            else -> error = tr("Проверьте дату и время")
                        }
                    },
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text(tr("В задачи")) }
            }
        }
    }
}
