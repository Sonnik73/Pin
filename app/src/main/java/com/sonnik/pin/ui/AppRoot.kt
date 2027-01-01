package com.sonnik.pin.ui

import com.sonnik.pin.engine.focusMinutes
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHostState
import androidx.activity.compose.BackHandler
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.LaunchRequest
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.tr

/** Ключ редактора — вид записи и её id. Пустой id означает создание. */
private const val TASK_EDITOR = "task:"
private const val PLAN_EDITOR = "plan:"

/** Название вкладки — на языке интерфейса, поэтому оно геттер, а не поле перечисления. */
internal enum class Tab(val icon: ImageVector, val feature: com.sonnik.pin.engine.Feature? = null) {
    TODAY(Icons.Filled.Home, com.sonnik.pin.engine.Feature.TODAY),
    CALENDAR(Icons.Filled.DateRange, com.sonnik.pin.engine.Feature.CALENDAR),
    PEOPLE(Icons.Filled.Person, com.sonnik.pin.engine.Feature.PEOPLE),
    NOTES(Icons.AutoMirrored.Filled.List, com.sonnik.pin.engine.Feature.NOTES),
    PLANS(Icons.Filled.Star, com.sonnik.pin.engine.Feature.PLANS),
    STATS(PinIcons.Chart, com.sonnik.pin.engine.Feature.STATS),
    /** Встаёт на место «Итогов», когда их выключили, а привычки — нет. */
    HABITS(Icons.Filled.CheckCircle, com.sonnik.pin.engine.Feature.HABITS),
    ;

    val title: String get() = when (this) {
        TODAY -> tr("Сегодня")
        CALENDAR -> tr("Календарь")
        PEOPLE -> tr("Люди")
        NOTES -> tr("Заметки")
        PLANS -> tr("Планы")
        STATS -> tr("Итоги")
        HABITS -> tr("Привычки")
    }

    fun visible(disabled: Set<com.sonnik.pin.engine.Feature>): Boolean = when (this) {
        HABITS -> com.sonnik.pin.engine.Feature.STATS in disabled && com.sonnik.pin.engine.Feature.HABITS !in disabled
        // На вкладке «Планы» живут и важные даты: она нужна, пока включено хоть что-то из двух.
        PLANS -> com.sonnik.pin.engine.Feature.PLANS !in disabled || com.sonnik.pin.engine.Feature.MOMENTS !in disabled
        else -> feature == null || feature !in disabled
    }

    /** Подпись на панели: без планов вкладка — только «Даты». */
    fun label(disabled: Set<com.sonnik.pin.engine.Feature>): String =
        if (this == PLANS && com.sonnik.pin.engine.Feature.PLANS in disabled) tr("Даты") else title
}

private const val SCREEN_SETTINGS = "settings"
private const val SCREEN_HOLIDAYS = "holidays"
private const val SCREEN_CHANGELOG = "changelog"
private const val SCREEN_LISTS = "lists"
private const val SCREEN_MATRIX = "matrix"
private const val SCREEN_ARCHIVE = "archive"
private const val SCREEN_FEATURES = "features"
private const val SCREEN_SEARCH = "search"
const val SCREEN_REVIEW = "review"
private const val SCREEN_HABIT = "habit:"
/** Экран фокуса: на него же открывает уведомление таймера (см. [LaunchRequest]). */
internal const val SCREEN_FOCUS = "focus"
private const val SCREEN_PERSON = "person:"

/** Ключ, под которым держатель помнит состояние поиска или архива ([SearchState.DONE]). */
internal fun searchKey(initial: com.sonnik.pin.engine.SearchState): String =
    if (initial == com.sonnik.pin.engine.SearchState.DONE) "archive" else "search"

/**
 * Стопка слоёв списков после просьбы открыть [code]: нового нет — кладётся сверху; он же верхний — ничего не меняется;
 * он уже есть глубже (тег → список → снова тот же тег) — возвращаемся к нему, а не кладём второй, иначе «назад» проходит
 * тот же список дваждо. Возвращается та же стопка, если менять нечего.
 */
internal fun layerStack(lists: List<String>, code: String): List<String> {
    val at = lists.indexOf(code)
    return when {
        at < 0 -> lists + code
        at == lists.lastIndex -> lists
        else -> lists.take(at + 1)
    }
}

@Composable
fun AppRoot(viewModel: PinViewModel) {
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.sonnik.pin.PinApp
    // Замок приложения (настройки → «Защита»): пока заперто — экран с замком вместо данных.
    LockGate(app.appLock, rememberSystemUnlock(app.appLock)) { AppContent(viewModel, app) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppContent(viewModel: PinViewModel, app: com.sonnik.pin.PinApp) {
    val features = app.featureSettings
    val disabled by features.disabled.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDisabledFeatures provides disabled,
        LocalOpenAttachment provides viewModel::openAttachment,
    ) {
    PinTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ui by viewModel.ui.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            val appContext = context.applicationContext
            var editorId by rememberSaveable { mutableStateOf<String?>(null) }
            // Быстрая правка разовой задачи — панель снизу поверх экрана.
            var quickEditId by rememberSaveable { mutableStateOf<String?>(null) }
            var newDay by rememberSaveable { mutableLongStateOf(Long.MIN_VALUE) }
            var tab by rememberSaveable { mutableStateOf(Tab.TODAY) }
            var plansSection by rememberSaveable { mutableStateOf(PlansSection.PLANS) }
            // Состояние каждой вкладки переживает уход с неё — на другую вкладку или на экран поверх (задача,
            // настройки): прокрутка, свёрнутые разделы, месяц календаря и запрос поиска остаются, пока открыто окно.
            val tabState = rememberSaveableStateHolder()
            // null — вкладки; "settings", "holidays", "person:<id>" ("person:" — новый человек).
            var screen by rememberSaveable { mutableStateOf<String?>(null) }
            // Откуда открыли журнал изменений — туда вернёт «назад»: из «Настроек» в настройки, после обновления — на экран, что был.
            var changelogBack by rememberSaveable { mutableStateOf<String?>(SCREEN_SETTINGS) }
            // Списки, открытые из строк задач (тег, список, метка человека в таком списке) — слоями над тем, что открыто
            // (ListStack): тег и список — своим кодом, человек — «person:<id>»; пусто — закрыты. Экран под ними остаётся
            // в композиции, а состояние слоёв (прокрутка, раскрытые описания) держит отдельный держатель — на то время,
            // пока слой закрыт другим слоем или задачей из списка.
            var lists by rememberSaveable { mutableStateOf(listOf<String>()) }
            val listState = rememberSaveableStateHolder()
            // Состояние полей редактора и экрана поиска: их держат, пока поверх открыт другой экран (см. taskEditor, allEntries).
            val editorState = rememberSaveableStateHolder()
            val screenState = rememberSaveableStateHolder()
            // Редактор и списки, снятые, чтобы открыть экран поверх по просьбе извне или журнал изменений; «назад» возвращает их.
            var coveredEditor by rememberSaveable { mutableStateOf<String?>(null) }
            var coveredLists by rememberSaveable { mutableStateOf(listOf<String>()) }
            // Чьё состояние держит screenState прямо сейчас («search» / «archive»); null — никого.
            var heldSearch by remember { mutableStateOf<String?>(null) }
            val state = ui
            if (state == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Surface
            }

            /**
             * Снять редактор со списками, чтобы открыть экран поверх, — не выбрасывая набранное: [restoreCovered] вернёт их.
             * Раньше экран по просьбе извне просто закрывал редактор, и текст, набранный в нём, пропадал.
             */
            fun coverEditor() {
                if (editorId == null && lists.isEmpty()) return
                coveredEditor = editorId
                coveredLists = lists
                editorId = null
                lists = emptyList()
            }

            val noteNav = remember {
                NoteNavigation {
                    coverEditor()
                    quickEditId = null
                    screen = null
                    tab = Tab.NOTES
                }
            }
            androidx.lifecycle.compose.LifecycleResumeEffect(noteNav) {
                onPauseOrDispose { noteNav.flushEditor?.invoke() }
            }
            fun restoreCovered() {
                coveredEditor?.let { editorId = it }
                lists = coveredLists
                coveredEditor = null
                coveredLists = emptyList()
            }

            /** Закрыть редактор: набранное не сохраняется, и состояние его полей больше не нужно. */
            fun closeEditor() {
                val closing = editorId ?: return
                editorId = null
                runCatching { editorState.removeState(closing) }
            }

            /** Закрыть экран поверх вкладок; под ним ждал редактор с черновиком — вернуть его вместе со списками. */
            fun closeScreen() {
                screen = null
                restoreCovered()
            }

            /**
             * Открыть журнал изменений: экран, что был открыт, запоминается — в него вернёт «назад»; редактор закрывается,
             * списки над экраном — тоже, но с сохранением набранного (см. [coverEditor]).
             */
            fun showChangelog() {
                changelogBack = screen
                coverEditor()
                screen = SCREEN_CHANGELOG
            }

            // Экран, о котором попросили извне (кнопка «Разобрать» в утренней сводке, день в виджете календаря, фокус из уведомления).
            val pending by viewModel.pendingScreen.collectAsStateWithLifecycle()
            LaunchedEffect(pending) {
                pending?.let { target ->
                    viewModel.pendingScreen.value = null
                    when (val request = LaunchRequest.parse(target)) {
                        // Экран открывается поверх редактора: набранное останется, «назад» с него вернёт редактор.
                        is LaunchRequest.Screen -> { coverEditor(); screen = request.name }
                        is LaunchRequest.CalendarDay -> { coverEditor(); screen = null; tab = Tab.CALENDAR; viewModel.calendarJump.value = request.day }
                        // Неизвестный экран (прислали сторонним приложением) — ничего не открывают.
                        null -> {}
                    }
                }
            }
            // «Выполнено · Отменить» и «Не выполнено · Вернуть»: случайную отметку снимают сразу, не ища задачу (UndoBars).
            val snackbar = remember { SnackbarHostState() }
            val moved by viewModel.movedTask.collectAsStateWithLifecycle()
            LaunchedEffect(moved) {
                val pair = moved ?: return@LaunchedEffect
                kotlinx.coroutines.delay(7000)
                if (viewModel.movedTask.value == pair) viewModel.movedTask.value = null
            }
            moved?.let { pair ->
                val day = pair.second.dueDay ?: return@let
                androidx.compose.ui.window.Popup(alignment = Alignment.BottomCenter) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.padding(bottom = 84.dp)) {
                        MoveNotice(day, com.sonnik.pin.engine.Feature.CALENDAR.on(), onCalendar = {
                            coverEditor()
                            screen = null
                            lists = emptyList()
                            tab = Tab.CALENDAR
                            viewModel.calendarJump.value = day
                            viewModel.movedTask.value = null
                        }, onUndo = {
                            viewModel.movedTask.value = null
                            viewModel.undoMove(pair.first, pair.second)
                        })
                    }
                }
            }
            val undo by viewModel.undoDone.collectAsStateWithLifecycle()
            val undoFail by viewModel.undoFail.collectAsStateWithLifecycle()
            UndoBars(
                done = undo?.let { Undo(it.first, it.second) },
                failed = undoFail?.let { Undo(it.first, it.second) },
                snackbar = snackbar,
                onUndoDone = { viewModel.setDone(it.id, false) },
                onUndoFailed = { viewModel.unfail(it.id) },
                onShown = { if (it) viewModel.undoDone.value = null else viewModel.undoFail.value = null },
            )
            val focusState by viewModel.focus.collectAsStateWithLifecycle()
            val dialogOpen = AppDialogs(viewModel, state) { showChangelog() }

            val id = editorId
            val current = screen
            // Записи без обычного редактора открываются в своих экранах.
            fun open(entryId: String) {
                // Записи нет (удалили, пока нажимали) — открывать нечего: иначе редактор открылся бы «Новой задачей».
                val e = state.entries[entryId] ?: return
                when (e.entryType) {
                    EntryType.BIRTHDAY, EntryType.GIFT -> screen = SCREEN_PERSON + (e.personId ?: "")
                    EntryType.HOLIDAY -> screen = SCREEN_HOLIDAYS
                    EntryType.NOTE -> noteNav.show(entryId)
                    EntryType.PLAN -> { tab = Tab.PLANS; plansSection = PlansSection.PLANS; screen = null }
                    EntryType.MOMENT -> { tab = Tab.PLANS; plansSection = PlansSection.MOMENTS; screen = null }
                    EntryType.HABIT -> screen = SCREEN_HABIT + entryId
                    EntryType.ONE_TIME -> quickEditId = entryId
                    else -> editorId = TASK_EDITOR + entryId
                }
            }
            // Люди — разметке описания («[[Имя]]») и карточке задачи: метка человека открывает его карточку.
            // Открыватель читается через состояние, поэтому lookup меняется только со сменой людей, а не при каждой перерисовке.
            val openPerson by androidx.compose.runtime.rememberUpdatedState { id: String ->
                // Ссылка из описания плана открывает карточку поверх черновика.
                if (editorId?.startsWith(PLAN_EDITOR) == true) coverEditor()
                screen = SCREEN_PERSON + id
            }
            val lookup = remember(state.people) { PeopleLookup(state.people) { id -> openPerson(id) } }
            // Тег и список в строке просят открыть свои задачи; тот же список, что уже открыт наверху, вторым слоем не кладётся.
            // Открываемый заново слой начинают с начала: запасённое состояние (прокрутку) стирают до того, как слой соберётся, —
            // потом его не убрать: уходя из композиции, слой записывает состояние обратно.
            val openList = remember {
                { code: String ->
                    val next = layerStack(lists, code)
                    if (next !== lists) {
                        if (code !in lists) listState.removeState(code)
                        lists = next
                    }
                }
            }
            // Человека могли удалить, пока список открыт (правка с другого устройства), — его слой пропускается.
            val openLists = lists.filter { code -> com.sonnik.pin.data.EntryList.decode(code) != null || state.people.any { it.id == code.removePrefix(PERSON_LAYER) } }
            LaunchedEffect(openLists) { if (openLists.size < lists.size) lists = openLists }
            // Комментарии — из строки задачи и из редактора; правки идут моделью, правило общее с Windows.
            val commentActions = remember(viewModel) {
                CommentActions(add = { e, text, item, of -> viewModel.addComment(e.id, text, item, of) }, delete = { e, gone -> viewModel.deleteComment(e.id, gone) })
            }
            val moves = rememberMovePrompt(state.today)
            val notice by viewModel.pendingMove.collectAsStateWithLifecycle()
            LaunchedEffect(notice, moves.pending) {
                val request = notice ?: return@LaunchedEffect
                if (moves.pending != null || !viewModel.pendingMove.compareAndSet(request, null)) return@LaunchedEffect
                val tomorrow = state.today + 1
                request.ask(state.entries[request.id], tomorrow, moves) { reason ->
                    viewModel.moveTask(request.id, tomorrow, null, reason, expected = request.revision)
                }
            }
            val quickActions = QuickActions({ viewModel.save(null, it) }) { entry, day, minute ->
                moves.ask(entry, day, minute ?: entry.timeMinutes) { reason ->
                    viewModel.moveTask(entry.id, day, minute, reason)
                }
            }
            val hasContent = remember(state.entries, state.people, state.lists) {
                hasPersonalContent(state.entries.values, state.people, state.lists)
            }
            if (hasContent) {
                SupportInvitation(
                    ready = tab == Tab.TODAY && current == null && id == null && quickEditId == null &&
                        openLists.isEmpty() && coveredEditor == null && pending == null && notice == null && moves.pending == null &&
                        moved == null && undo == null && undoFail == null && focusState == null && !dialogOpen &&
                        !noteNav.switching && snackbar.currentSnackbarData == null && !WindowInsets.isImeVisible,
                    open = context::openFeedbackLink,
                )
            }
            androidx.compose.runtime.CompositionLocalProvider(
                LocalNotePrinter provides if (com.sonnik.pin.engine.Feature.PRINT in disabled) null else context::previewNote,
                LocalNotes provides noteNav.takeIf { Tab.NOTES.visible(disabled) },
                LocalDocuments provides if (!Tab.NOTES.visible(disabled)) null else DocumentAccess(
                    remember(state.entries, state.people, state.lists, disabled, state.today) {
                        com.sonnik.pin.data.Documents(state.entries.values, state.people, state.lists, disabled, today = state.today)
                    }
                ) { doc ->
                    quickEditId = null
                    when (doc.kind) {
                        "notes" -> noteNav.show(doc.id)
                        "people" -> openPerson(doc.id)
                        "lists" -> openList(com.sonnik.pin.data.EntryList(com.sonnik.pin.data.EntryList.Kind.LIST, doc.id).code())
                        "plans" -> editorId = PLAN_EDITOR + doc.id
                        else -> open(doc.id)
                    }
                },
                LocalMovePrompt provides moves, LocalQuickActions provides quickActions,
                LocalPeople provides lookup, LocalEntryLists provides openList, LocalToday provides state.today, LocalComments provides commentActions,
            ) {
                quickEditId?.let { qid ->
                    val entry = state.entries[qid]
                    if (entry == null) {
                        quickEditId = null
                    } else {
                        QuickEditSheet(
                            entry,
                            state.today,
                            onSave = { viewModel.save(qid, it) },
                            onExpand = { draft ->
                                // Полный редактор начинает с набранного в панели, а не с сохранённой записи.
                                viewModel.editorDraft = draft
                                quickEditId = null
                                editorId = TASK_EDITOR + qid
                            },
                            onDismiss = { quickEditId = null },
                        )
                    }
                }
                /** Задача в редакторе — экраном над тем, откуда её открыли. */
                @Composable
                fun taskEditor(editorKey: String) {
                    val id = editorKey.removePrefix(TASK_EDITOR).ifEmpty { null }
                    val entry = id?.let(state.entries::get)
                    // Черновик панели быстрой правки («Развернуть») читается один раз — поля редактора начинают с него.
                    val start = remember(id) { viewModel.editorDraft.also { viewModel.editorDraft = null } }
                    if (id != null && entry == null) {
                        // Запись удалили, пока редактор открыт (синхронизация с другого устройства). Без этого экран стал бы
                        // «Новой задачей», и «Сохранить» создал бы дубль.
                        LaunchedEffect(id) { closeEditor() }
                        return
                    }
                    // История повторов нужна только периодической задаче.
                    val history = remember(entry?.id, entry?.rule) { entry?.takeIf { it.rule != null }?.let { e -> viewModel.history(e.id) } }
                    key(id) {
                        // Состояние полей держит держатель: экран, открытый поверх по просьбе извне, не выбрасывает черновик.
                        editorState.SaveableStateProvider(editorKey) {
                            EditorScreen(
                                entry = entry,
                                untimedMinutes = state.settings.untimedMinutes,
                                history = history?.collectAsStateWithLifecycle()?.value,
                                today = state.today,
                                newDay = if (newDay == Long.MIN_VALUE) state.today else newDay,
                                allTags = state.rankedTags,
                                lists = state.lists,
                                people = state.people,
                                draft = start,
                                onSave = { viewModel.save(entry?.id, it) },
                                onAttach = entry?.let { e -> { uri -> viewModel.addAttachment(e.id, uri) } },
                                onRemoveAttachment = { aid -> entry?.let { viewModel.removeAttachment(it.id, aid) } },
                                onDelete = { entry?.let { viewModel.delete(it.id) } },
                                // Отметка из редактора: сперва сохраняет набранное, затем отмечает — как в Windows.
                                onSaveAndToggle = { draft, done -> entry?.let { e -> viewModel.saveAndToggle(e.id, draft, done) } },
                                onClose = { closeEditor() },
                                // Экран фокуса открывают на месте всего, что было, — стопку списков закрывают; набранное сохраняется.
                                onFocus = entry?.let { e ->
                                    { draft ->
                                        draft?.let { viewModel.save(e.id, it) }
                                        closeEditor()
                                        viewModel.focusTask.value = e.id
                                        lists = emptyList()
                                        screen = SCREEN_FOCUS
                                    }
                                },
                            )
                        }
                    }
                }
                /** Поиск, «Все записи» и архив выполненных: задачи — теми же строками, что на «Сегодня», с теми же действиями и плашками. */
                @Composable
                fun allEntries(initial: com.sonnik.pin.engine.SearchState) {
                    // Запрос, фильтры и прокрутку держит держатель: пока поверх открыт полный редактор периодической задачи,
                    // экран уходит из композиции — раньше его состояние выбрасывалось, и «назад» возвращал на пустой поиск.
                    val key = searchKey(initial)
                    screenState.SaveableStateProvider(key) {
                        androidx.compose.runtime.SideEffect { heldSearch = key }
                        AllEntriesScreen(
                            state,
                            onOpen = ::open,
                            onClose = { heldSearch = null; runCatching { screenState.removeState(key) }; screen = null },
                            initialState = initial,
                            onReopen = { viewModel.setDone(it, false) },
                            onToggle = viewModel::setDone,
                            onBodyChange = viewModel::setBody,
                            onTomorrow = quickActions.tomorrow(state),
                            onFail = viewModel::fail,
                            snackbar = snackbar,
                        )
                    }
                }
                // Состояние поиска держится, только пока поверх него открыт редактор: ушли с поиска иначе (открыли человека
                // из результатов, попросили экран извне), — запрос и фильтры больше не нужны, следующий поиск начнётся с начала.
                LaunchedEffect(current, id) {
                    val held = heldSearch ?: return@LaunchedEffect
                    if (current != SCREEN_SEARCH && current != SCREEN_ARCHIVE && id == null) {
                        heldSearch = null
                        runCatching { screenState.removeState(held) }
                    }
                }
                // Экран, закрытый стопкой списков, не виден ни TalkBack, ни клавиатурой — как карточка под списком в PersonStack.
                // Пока на месте экрана стоит полный редактор задачи из списка (стопка в это время не собрана), закрывать нечего —
                // иначе закрытым оказался бы сам редактор.
                val listsShown = openLists.isNotEmpty() && id == null
                Box(Modifier.fillMaxSize().covered(listsShown)) {
                when {
                    // Карточка человека и всё, что открывают из неё, — слоями: «назад» поднимается на уровень выше,
                    // а написанное в карточке без «Сохранить» не пропадает (PersonStack).
                    current != null && current.startsWith(SCREEN_PERSON) -> {
                        val personId = current.removePrefix(SCREEN_PERSON).ifEmpty { null }
                        // Записи читаются один раз на смену данных — и для карточки, и для списка задач над ней. Индекс держат
                        // здесь, а не в корне: он нужен, лишь пока открыты «Люди», карточка или список.
                        val peopleIndex = remember(state) { PeopleIndex(state) }
                        PersonStack(
                            personId = personId,
                            alive = { id -> state.people.any { it.id == id } },
                            snackbar = snackbar,
                            editor = id?.let { { taskEditor(it) } },
                            card = { onOpenTasks ->
                                var saving by remember(personId) { mutableStateOf(false) }
                                PersonScreen(
                                    saving = saving,
                                    ui = state,
                                    personId = personId,
                                    onSave = { name, relation, note, birthday, remind, contacts ->
                                        if (!saving) {
                                            saving = true
                                            viewModel.savePerson(personId, name, relation, note, birthday, remind, contacts) { saved ->
                                                saving = false
                                                if (saved && screen == current) closeScreen()
                                            }
                                        }
                                    },
                                    onDelete = { personId?.let(viewModel::deletePerson) },
                                    onSaveGift = viewModel::saveGift,
                                    onGiftStatus = viewModel::setGiftStatus,
                                    onDeleteEntry = viewModel::delete,
                                    onClose = ::closeScreen,
                                    onOpenTasks = onOpenTasks,
                                    index = peopleIndex,
                                )
                            },
                            list = { pid, back ->
                                PersonTasksScreen(
                                    ui = state,
                                    personId = pid,
                                    onBack = back,
                                    onOpen = ::open,
                                    onToggle = viewModel::setDone,
                                    onBodyChange = viewModel::setBody,
                                    onTomorrow = quickActions.tomorrow(state),
                                    onFail = viewModel::fail,
                                    index = peopleIndex,
                                )
                            },
                        )
                    }
                    id != null && id.startsWith(PLAN_EDITOR) -> {
                        val planId = id.removePrefix(PLAN_EDITOR).ifEmpty { null }
                        val plan = planId?.let(state.entries::get)
                        // После синхронизации план мог исчезнуть или уже стать задачей.
                        if (planId != null && plan?.entryType != EntryType.PLAN) {
                            LaunchedEffect(id) { closeEditor() }
                        } else editorState.SaveableStateProvider(id) {
                            PlanEditorScreen(
                                plan = plan,
                                today = state.today,
                                allTags = state.allTags,
                                onSave = { title, body, scope, tags ->
                                    viewModel.savePlan(planId, title, body, scope, tags)
                                    closeEditor()
                                },
                                onToTask = { day, time, title, body, scope, tags ->
                                    planId?.let { viewModel.planToTask(it, day, time, title, body, scope, tags) }
                                    closeEditor()
                                },
                                onDelete = { planId?.let(viewModel::delete); closeEditor() },
                                onClose = ::closeEditor,
                            )
                        }
                    }
                    id != null -> taskEditor(id)
                    current == SCREEN_SETTINGS -> SettingsScreen(
                        settings = state.settings,
                        syncConflicts = { SyncConflicts(state.syncConflicts, state.people, state.lists, viewModel::resolveConflict) },
                        onDayBoundary = viewModel::setDayBoundary,
                        onChange = viewModel::updateSettings,
                        onHolidays = { screen = SCREEN_HOLIDAYS },
                        onExport = viewModel::exportTo,
                        onImport = viewModel::importFrom,
                        onDriveConnected = viewModel::driveConnected,
                        onDriveDisconnect = viewModel::driveDisconnect,
                        onSyncNow = viewModel::syncNow,
                        onMessage = { viewModel.message.value = it },
                        onChangelog = { showChangelog() },
                        onClose = ::closeScreen,
                        onLists = { screen = SCREEN_LISTS },
                        onFeatures = { screen = SCREEN_FEATURES },
                        onCheckUpdates = viewModel::checkUpdatesNow,
                        onWidgetsChanged = viewModel::refreshWidgets,
                        listsCount = state.lists.size,
                    )
                    current == SCREEN_FEATURES -> FeaturesScreen(
                        disabled,
                        onSet = { f, on ->
                            features.set(f, on)
                            if (f == com.sonnik.pin.engine.Feature.HABITS) viewModel.rescheduleNotifications()
                        },
                        onClose = { screen = SCREEN_SETTINGS },
                    )
                    current == SCREEN_LISTS -> ListsScreen(
                        lists = state.lists,
                        counts = state.entries.values.filter { it.listId != null && it.completedDay == null }.groupingBy { it.listId!! }.eachCount(),
                        onSave = viewModel::saveList,
                        onDelete = viewModel::deleteList,
                        onClose = { screen = SCREEN_SETTINGS },
                    )
                    current != null && current.startsWith(SCREEN_HABIT) -> {
                        val habitId = current.removePrefix(SCREEN_HABIT).ifEmpty { null }
                        key(current) {
                            HabitScreen(
                                ui = state,
                                habitId = habitId,
                                onStyledSave = { title, rule, time, design -> viewModel.saveHabit(habitId, title, rule, time, design) },
                                onSave = { title, rule, remindAt -> viewModel.saveHabit(habitId, title, rule, remindAt) },
                                onToggle = { day -> habitId?.let { viewModel.toggleHabit(it, day) } },
                                onPause = { days -> habitId?.let { viewModel.pauseHabit(it, days) } },
                                onDelete = { habitId?.let(viewModel::delete) },
                                onClose = ::closeScreen,
                            )
                        }
                    }
                    current == SCREEN_FOCUS -> {
                        val events by viewModel.statEvents.collectAsStateWithLifecycle()
                        val chosen by viewModel.focusTask.collectAsStateWithLifecycle()
                        val taskId = focusState?.taskId ?: chosen
                        FocusScreen(
                            state = focusState,
                            taskTitle = taskId?.let { state.entries[it]?.title },
                            todayMinutes = focusMinutes(events, state.today),
                            onStart = { viewModel.startFocus(taskId) },
                            onStop = viewModel::stopFocus,
                            onClose = ::closeScreen,
                        )
                    }
                    current == SCREEN_REVIEW -> ReviewScreen(state, onAction = viewModel::review, onClose = ::closeScreen)
                    current == SCREEN_MATRIX -> MatrixScreen(
                        state,
                        onOpen = ::open,
                        onToggle = viewModel::setDone,
                        onImportant = viewModel::setImportant,
                        onClose = ::closeScreen,
                        snackbar = snackbar,
                    )
                    current == SCREEN_ARCHIVE -> allEntries(com.sonnik.pin.engine.SearchState.DONE)
                    current == SCREEN_SEARCH -> allEntries(com.sonnik.pin.engine.SearchState.ALL)
                    current == SCREEN_CHANGELOG -> ChangelogScreen(onClose = { screen = changelogBack; restoreCovered() })
                    current == SCREEN_HOLIDAYS -> HolidaysScreen(
                        ui = state,
                        onSave = viewModel::saveHoliday,
                        onEnabled = { hid, on -> viewModel.setDisabled(hid, !on) },
                        onDelete = viewModel::delete,
                        onClose = ::closeScreen,
                    )
                else -> TabScreens(
                    viewModel, state, tab, disabled, tabState, plansSection,
                    onPlansSection = { plansSection = it },
                    focusState = focusState, snackbar = snackbar, appContext = appContext,
                    open = ::open,
                    onAdd = { newDay = it; editorId = TASK_EDITOR },
                    onSettings = { screen = SCREEN_SETTINGS },
                    onSearch = { screen = SCREEN_SEARCH },
                    onReview = { screen = SCREEN_REVIEW },
                    onFocus = { screen = SCREEN_FOCUS },
                    onMatrix = { screen = SCREEN_MATRIX },
                    onArchive = { screen = SCREEN_ARCHIVE },
                    onHabitOpen = { screen = SCREEN_HABIT + (it ?: "") },
                    onPlanOpen = { editorId = PLAN_EDITOR + it.orEmpty() },
                    onPerson = { id -> screen = if (id == null) SCREEN_PERSON else SCREEN_PERSON + id },
                    onTab = { tab = it },
                )
                }
                }
                // Стопка списков над экраном. Пока открыта задача из списка (полный редактор занимает место экрана под
                // стопкой), стопка не собирается — иначе встала бы над редактором; состояние слоёв за это время держит listState.
                if (listsShown) {
                    ListStack(
                        layers = openLists,
                        ui = state,
                        snackbar = snackbar,
                        state = listState,
                        onBack = { lists = openLists.dropLast(1) },
                        onOpen = ::open,
                        onToggle = viewModel::setDone,
                        onBodyChange = viewModel::setBody,
                        onTomorrow = quickActions.tomorrow(state),
                        onFail = viewModel::fail,
                        onImportant = viewModel::setImportant,
                    )
                }
                // Редактор с черновиком ждёт под вкладками (так выходит, когда виджет открыл день календаря): «назад» возвращает к нему.
                // Регистрируется позже экранов — и получает «назад» первым.
                BackHandler(enabled = coveredEditor != null && current == null && id == null && openLists.isEmpty()) { restoreCovered() }
            }
        }
    }
    }
}

/** Android 13+: один раз спросить разрешение на уведомления (сводка и напоминания). */
@Composable
private fun NotificationPermission(asked: Boolean, onAsked: () -> Unit) {
    if (Build.VERSION.SDK_INT < 33 || asked) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAsked() }
    LaunchedEffect(Unit) { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/**
 * Диалоги поверх всего: сообщение, обновление, импорт людей, предложение проверить обновления; журнал изменений после
 * обновления и один раз вопрос разрешения на уведомления (Android 13+).
 */
@Composable
private fun AppDialogs(viewModel: PinViewModel, state: PinUi, showChangelog: () -> Unit): Boolean {
    val message by viewModel.message.collectAsStateWithLifecycle()
    message?.let { text ->
        AlertDialog(
            onDismissRequest = { viewModel.message.value = null },
            text = { Text(text) },
            confirmButton = { PinTextButton(onClick = { viewModel.message.value = null }) { Text("OK") } },
        )
    }

    val update by viewModel.update.collectAsStateWithLifecycle()
    update?.let { release ->
        val download by viewModel.updateDownload.collectAsStateWithLifecycle()
        UpdateDialog(
            release,
            current = viewModel.currentVersion,
            download = download,
            onDownload = { viewModel.downloadUpdate(release) },
            onInstall = { viewModel.installUpdate(release) },
            onSkip = { viewModel.skipUpdate(release) },
            onLater = { viewModel.update.value = null },
        )
    }
    val peopleImport by viewModel.peopleImport.collectAsStateWithLifecycle()
    peopleImport?.let { plan ->
        ImportPeopleDialog(plan, onImport = viewModel::importPeople, onDismiss = { viewModel.peopleImport.value = null })
    }
    val updateCheck by viewModel.updateCheck.collectAsStateWithLifecycle()
    updateCheck?.let { check ->
        UpdateCheckDialog(
            check,
            today = state.today,
            onRetry = viewModel::checkUpdatesNow,
            onChangelog = { viewModel.dismissUpdateCheck(); showChangelog() },
            onDismiss = viewModel::dismissUpdateCheck,
        )
    }

    val whatsNew = WhatsNewOnUpdate(openChangelog = { showChangelog() })

    NotificationPermission(asked = state.settings.notificationsAsked) {
        viewModel.updateSettings { it.copy(notificationsAsked = true) }
    }
    return message != null || update != null || peopleImport != null || updateCheck != null || whatsNew ||
        (Build.VERSION.SDK_INT >= 33 && !state.settings.notificationsAsked)
}
