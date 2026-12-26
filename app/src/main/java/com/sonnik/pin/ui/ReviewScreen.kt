package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.data.ReviewAction
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr

private const val DAY_MS = 24L * 60 * 60 * 1000

/** Пауза после действия в разборе: за неё карточка успевает смениться, а двойное нажатие не доходит до следующей задачи. */
internal const val REVIEW_ACT_GAP_MS = 400L

/**
 * «Разбор дня»: перенесённые задачи по одной. Для каждой — оставить на сегодня, перенести на дату, сделано,
 * в планы (или пропустить повтор у периодической), удалить. Очередь фиксируется при открытии.
 */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(ui: PinUi, onAction: (String, ReviewAction) -> Unit, onClose: () -> Unit) {
    val queue = rememberSaveable { ArrayList(ui.board.rolledOver.map { it.id }) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(onBack = onClose)

    // Пропускаем то, что уже не нужно разбирать: удалили в другом месте, выполнили или увели на дату — задачи больше нет
    // среди перенесённых (одной записи мало: закрытая где-то ещё всё ещё предлагалась со всеми кнопками).
    val rolled = remember(ui) { ui.board.rolledOver.mapTo(HashSet()) { it.id } }
    val position = (index until queue.size).firstOrNull { queue[it] in rolled } ?: queue.size
    val id = queue.getOrNull(position)
    val entry = id?.let { ui.entries[it] }

    // Защита от двойного нажатия: после первого карточка сменяется на следующем кадре, а кнопки стоят на месте — второе
    // нажатие попадало в ту же кнопку и действовало на задачу, которую пользователь ещё не видел. Действия и «Не сейчас» —
    // не чаще, чем раз в [REVIEW_ACT_GAP_MS].
    var acting by remember { mutableStateOf(false) }
    LaunchedEffect(acting) {
        if (acting) {
            kotlinx.coroutines.delay(REVIEW_ACT_GAP_MS)
            acting = false
        }
    }
    var reason by androidx.compose.runtime.key(id, entry?.commentOccurrence) {
        rememberSaveable { mutableStateOf("") }
    }
    var pickDate by androidx.compose.runtime.key(id, entry?.commentOccurrence) {
        rememberSaveable { mutableStateOf(false) }
    }
    fun act(action: ReviewAction?) {
        if (acting) return
        acting = true
        if (action != null && id != null) onAction(id, action)
        index = position + 1
    }

    fun keep(day: Long) {
        if (entry != null) act(ReviewAction.Keep(day, reason.trim()))
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                actions = { HelpButton(HelpTopic.REVIEW) },
                title = { Text(tr("Разбор перенесённых"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, tr("Закрыть")) } },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)) {
            if (queue.isNotEmpty()) {
                LinearProgressIndicator(
                    progress = { position.toFloat() / queue.size },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                )
                Text(
                    if (entry != null) tr("{0} из {1}", position + 1, queue.size) else tr("Разобрано: {0}", queue.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (entry == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("📌", style = MaterialTheme.typography.displayMedium)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (queue.isEmpty()) tr("Перенесённых задач нет.") else tr("Готово! Хвосты разобраны."),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        PinButton(onClick = onClose) { Text(tr("К задачам")) }
                    }
                }
                return@Column
            }
            val recurring = entry.rule != null
            val card: @Composable (Modifier) -> Unit = { bounds ->
                androidx.compose.runtime.key(entry.id, entry.commentOccurrence) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = RoundedCornerShape(20.dp),
                        modifier = bounds.fillMaxWidth().padding(vertical = 8.dp).softCard(20.dp),
                    ) {
                        ReviewCardContent(entry, reason, { reason = it }, Modifier.padding(12.dp)) {
                            Text(entry.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                            val meta = buildList {
                                add(RuText.rollovers(entry.rollovers))
                                entry.originalDay?.let { add(tr("изначально на {0}", RuText.relativeDayWithDate(it, ui.today))) }
                                entry.rule?.let { add("↻ " + RepeatRule.describe(it)) }
                                entry.timeMinutes?.let { add(tr("в {0}", RuText.time(it))) }
                            }
                            Text(meta.joinToString(" · "), color = MaterialTheme.colorScheme.tertiaryInk, style = MaterialTheme.typography.bodyMedium)
                            if (entry.tagList.isNotEmpty()) {
                                Text(entry.tagList.joinToString(" ") { "#$it" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (entry.body.isNotBlank()) MarkdownView(entry.body)
                            Markdown.checklist(entry.body).takeIf { it.second > 0 }?.let { (d, t) ->
                                Text(tr("Подпункты: {0} из {1}", d, t), style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val actionHeight = maxHeight * 0.62f
                val sideBySide = maxHeight < 365.dp && maxWidth >= 460.dp
                val width = if (sideBySide) maxWidth / 2 else maxWidth
                val stack = width < 285.dp * LocalDensity.current.fontScale
                val actions: @Composable (Modifier) -> Unit = { bounds ->
                    Column(bounds.verticalScroll(rememberScrollState())) {
                        PinButton(onClick = { keep(ui.today) }, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Сделаю сегодня"))
                        }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            PinTonalButton(onClick = { keep(ui.today + 1) }, modifier = if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)) { Text(tr("Завтра")) }
                            PinTonalButton(onClick = { pickDate = true }, modifier = if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)) { Text(tr("На дату…")) }
                        }
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                            PinOutlinedButton(onClick = { act(ReviewAction.Done(reason.trim())) }, modifier = if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)) { Text(tr("Уже сделано"), textAlign = TextAlign.Center) }
                            if (recurring) {
                                PinOutlinedButton(onClick = { act(ReviewAction.SkipOccurrence(reason.trim())) }, modifier = if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)) { Text(tr("Пропустить"), textAlign = TextAlign.Center) }
                            } else {
                                PinOutlinedButton(onClick = { act(ReviewAction.ToPlans(reason.trim())) }, modifier = if (stack) Modifier.fillMaxWidth() else Modifier.weight(1f)) { Text(tr("В планы"), textAlign = TextAlign.Center) }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            PinTextButton(onClick = { act(ReviewAction.Delete) }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) }
                            PinTextButton(onClick = { act(null) }) { Text(tr("Не сейчас →")) }
                        }
                    }
                }
                if (sideBySide) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        card(Modifier.weight(1f))
                        actions(Modifier.weight(1f))
                    }
                } else {
                    Column {
                        card(Modifier.weight(1f, fill = false).heightIn(min = 120.dp))
                        actions(Modifier.heightIn(max = actionHeight))
                    }
                }
            }
        }
    }

    if (pickDate && entry != null) {
        // Годы для выбора — обычный диапазон, расширенный, если предложенный день выходит за него (иначе выбор даты падает на нём).
        val state = rememberDatePickerState(initialSelectedDateMillis = (ui.today + 2) * DAY_MS, yearRange = pickerYears(ui.today + 2))
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                PinTextButton(onClick = {
                    state.selectedDateMillis?.let { keep(Math.floorDiv(it, DAY_MS)) }
                    pickDate = false
                }) { Text(tr("Перенести")) }
            },
            dismissButton = { PinTextButton(onClick = { pickDate = false }) { Text(tr("Отмена")) } },
        ) { UiLanguage { PlannerDatePicker(state = state, showModeToggle = false) } }
    }
}
