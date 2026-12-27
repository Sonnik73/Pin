package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.doneLabel
import com.sonnik.pin.data.inOrdinarySearch
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.SearchFilter
import com.sonnik.pin.engine.SearchItem
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.ZoneId

/** Записи в виде, удобном для поиска: с именем человека и названием повода. */
fun PinUi.searchItems(): List<SearchItem> {
    val names = people.associate { it.id to it.name }
    return entries.values.filter { !it.deleted && !it.disabled && it.inOrdinarySearch }.map { e ->
        val extra = listOfNotNull(
            e.personIdList.mapNotNull(names::get).joinToString(" ").takeIf { it.isNotEmpty() },
            e.occasionId?.let { entries[it]?.title },
            e.price,
            e.listId?.let { listsById[it]?.name },
            e.commentsText().takeIf { it.isNotEmpty() },
        ).joinToString(" ")
        SearchItem(e.id, e.entryType, e.title, e.body, e.tagList, e.entryPriority, e.entryStatus, e.dueDay ?: e.momentDay, extra, e.completedDay, e.updatedAt)
    }
}

/** Поиск и «Все записи» с фильтрами по типу, тегу, важности и состоянию. Задачи здесь — теми же строками, что на «Сегодня» ([TaskLine]). */
@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AllEntriesScreen(
    ui: PinUi,
    onOpen: (String) -> Unit,
    onClose: () -> Unit,
    initialState: SearchState = SearchState.ALL,
    onReopen: (String) -> Unit = {},
    onToggle: (String, Boolean) -> Unit = { _, _ -> },
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
    /** Хост плашек («Выполнено · Отменить» после отметки в строке) — общий с «Сегодня». */
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    var query by rememberSaveable { mutableStateOf("") }
    var types by rememberSaveable { mutableStateOf(emptySet<EntryType>()) }
    var tag by rememberSaveable { mutableStateOf<String?>(null) }
    var important by rememberSaveable { mutableStateOf(false) }
    var state by rememberSaveable { mutableStateOf(initialState) }
    var list by rememberSaveable { mutableStateOf<String?>(null) }
    // Фильтрация на большой базе тяжёлая — гоняем её не на каждую букву, а когда ввод приостановился.
    var settledQuery by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(query) {
        kotlinx.coroutines.delay(250)
        settledQuery = query
    }
    val filter = SearchFilter(settledQuery, types, if (com.sonnik.pin.engine.Feature.TAGS.on()) tag else null, important, state)
    val disabled = LocalDisabledFeatures.current
    val all = remember(ui, disabled) { ui.searchItems().filter { com.sonnik.pin.engine.Feature.visible(it.type, disabled) } }
    val results = remember(all, filter, ui.today, list) {
        Search.filter(all, filter, ui.today) { ui.entries[it]?.rollovers ?: 0 }
            .let { found -> if (list == null) found else found.filter { ui.entries[it.id]?.listId == list } }
    }
    // После отметки список ещё мгновение показывает данные, какие были на нажатии ([ListHold]): строку с галочкой видно
    // (в плоском списке она никуда не уезжает — без задержки галочка мигнула бы и снялась у периодической, вставшей на следующий повтор).
    // Сама отметка уходит в базу сразу.
    val hold = remember { ListHold() }
    val requestHold = remember { { hold.hold() } }
    val (shown, shownUi) = hold.settled(results to ui)
    // Сброс возвращает к тому, с чем экран открыли: в архиве это «Выполнено», в поиске — «Все»; кнопка нужна, лишь когда
    // что-то от этого отличается (в архиве фильтр состояния неявный — иначе «Сбросить» стоял там сразу и ничего не делал).
    val resettable = query.isNotEmpty() || types.isNotEmpty() || tag != null || important || list != null || state != initialState
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { if (types.isEmpty()) runCatching { focus.requestFocus() } }
    val fail = failWithConfirm(onFail)
    BackHandler(onBack = onClose)

    Scaffold(
        topBar = {
            TopAppBar(
                // Заголовок — по тому, что показано: «Сбросить» или чип состояния уводили из архива во «Все записи», а заголовок оставался прежним.
                title = { Text(if (state == SearchState.DONE) tr("Архив выполненных") else tr("Все записи")) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
                actions = {
                    HelpButton(if (state == SearchState.DONE) HelpTopic.ARCHIVE else HelpTopic.SEARCH)
                    if (resettable) {
                        PinTextButton(onClick = { query = ""; settledQuery = ""; types = emptySet(); tag = null; important = false; state = initialState; list = null }) {
                            Text(tr("Сбросить"))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            CompositionLocalProvider(LocalRowHold provides requestHold) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item(key = "search") {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text(tr("Название, описание, тег, человек"), maxLines = 1) },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, tr("Очистить")) }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                    TaskTypeRow(types, onChange = { types = it; focusManager.clearFocus() }) {
                        Search.otherFilterTypes.forEach { t ->
                            val selected = t in types
                            PinFilterChip(selected = selected, onClick = {
                                types = if (selected) emptySet() else setOf(t)
                                focusManager.clearFocus()
                            }, label = { Text(Search.typeTitle(t)) })
                        }
                    }
                    ChipRow {
                        PinFilterChip(selected = important, onClick = { important = !important }, label = { Text(tr("Важные")) })
                        SearchState.entries.forEach { s ->
                            PinFilterChip(selected = state == s, onClick = { state = s }, label = { Text(s.title) })
                        }
                    }
                    if (ui.lists.isNotEmpty() && com.sonnik.pin.engine.Feature.LISTS.on()) {
                        ChipRow {
                            ui.lists.forEach { l ->
                                PinFilterChip(
                                    selected = list == l.id,
                                    onClick = { list = if (list == l.id) null else l.id },
                                    label = { Text(l.name) },
                                    leadingIcon = { ListDot(l) },
                                )
                            }
                        }
                    }
                    if (com.sonnik.pin.engine.Feature.TAGS.on() && ui.allTags.isNotEmpty()) {
                        ChipRow {
                            ui.allTags.forEach { t ->
                                PinFilterChip(selected = tag == t, onClick = { tag = if (tag == t) null else t }, label = { Text("#$t") })
                            }
                        }
                    }
                    Text(
                        tr("Найдено: {0}", shown.size),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (shown.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyIllustration(EmptyArt.SEARCH, Modifier.padding(bottom = 12.dp), size = 110.dp)
                            Text(tr("Ничего не найдено"), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { item ->
                val entry = shownUi.entries[item.id] ?: return@items
                val task = taskRowOf(entry)
                if (task != null) {
                    // Открытая или выполненная задача — той же строкой, что на «Сегодня»: галочка (у выполненной возвращает
                    // в работу), свайпы, «Не получилось», нажимаемые тег, список и метки людей; когда выполнена — строка
                    // пишет сама. День — при каждой: список не разделён по дням (у записи без дня строка его не покажет).
                    // Без дня написано «без даты».
                    TaskLine(
                        task,
                        shownUi,
                        showDay = true,
                        modifier = if (LocalPlanner.current.motion) Modifier.animateItem() else Modifier,
                        onOpen = onOpen,
                        onToggle = onToggle,
                        onBodyChange = onBodyChange,
                        onTomorrow = onTomorrow,
                        onFail = fail,
                        notes = buildList {
                            if (entry.dueDay == null) add(tr("без даты"))
                        },
                    )
                } else {
                    // Закрытой как «не получилось» — путь назад: снова в работе на сегодня.
                    EntryResultRow(
                        entry,
                        shownUi,
                        onClick = { onOpen(item.id) },
                        onReopen = if (entry.entryStatus == TaskStatus.FAILED) ({ onReopen(entry.id) }) else null,
                    )
                }
            }
            }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Какую запись показывает строка задачи ([TaskLine]): открытая или выполненная разовая и периодическая. Прочее — планы,
 *  даты, привычки, праздники и закрытые как «не получилось» — остаётся обычной строкой результата. */
private fun taskRowOf(e: EntryEntity): TaskSnapshot? =
    if ((e.entryType == EntryType.ONE_TIME || e.entryType == EntryType.RECURRING) && e.entryStatus != TaskStatus.FAILED) Assignments.snapshotOf(e) else null

@Composable
internal fun ChipRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

/** Подпись типа в строке результата. */
private fun typeLabel(e: EntryEntity): String = when (e.entryType) {
    EntryType.ONE_TIME -> tr("задача")
    EntryType.RECURRING -> tr("повтор")
    EntryType.BIRTHDAY -> tr("🎂 день рождения")
    EntryType.HOLIDAY -> tr("🎉 праздник")
    EntryType.PLAN -> tr("план · {0}", PlanScope.describe(PlanScope.parse(e.planScope)))
    EntryType.GIFT -> tr("🎁 подарок · {0}", GiftStatus.parse(e.giftStatus).title)
    EntryType.HABIT -> tr("🔥 привычка")
    EntryType.NOTE -> tr("Заметки")
    EntryType.MOMENT -> "📍 " + (e.momentDay?.let { com.sonnik.pin.engine.Moments.describe(it, e.momentEnd, e.momentOngoing) } ?: tr("важная дата"))
}

@Composable
private fun EntryResultRow(e: EntryEntity, ui: PinUi, onClick: () -> Unit, onReopen: (() -> Unit)? = null) {
    // Закрытая — выполнена или «Не получилось»: зачёркнута, в списках задач не появляется.
    val failed = e.entryStatus == TaskStatus.FAILED
    val closed = e.entryStatus == TaskStatus.DONE || failed
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp)) {
        Text(
            (if (e.entryPriority == Priority.HIGH && !closed) "❗ " else "") + e.title,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textDecoration = if (closed) TextDecoration.LineThrough else null,
            color = if (closed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        val meta = buildList {
            add(typeLabel(e))
            e.listId?.let { ui.listsById[it] }?.let { add("● " + it.name) }
            e.dueDay?.let { add(RuText.relativeDayWithDate(it, ui.today)) }
            e.timeMinutes?.let { add(RuText.time(it)) }
            if (e.rollovers > 0 && !closed) add(RuText.rollovers(e.rollovers))
            e.doneLabel(Assignments.snapshotOf(e), ui.today, ZoneId.systemDefault())?.let(::add)
            if (failed) add(tr("не выполнено"))
            if (com.sonnik.pin.engine.Feature.TAGS.on()) e.tagList.forEach { add("#$it") }
        }
        Text(
            meta.joinToString(" · "),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (onReopen != null) {
            PinTextButton(onClick = onReopen, contentPadding = PaddingValues(0.dp)) { Text("↺ " + tr("Вернуть в работу")) }
        }
    }
}
