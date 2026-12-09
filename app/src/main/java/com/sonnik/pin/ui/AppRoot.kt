package com.sonnik.pin.ui

import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import com.sonnik.pin.engine.EntryType

/** Значение editorId для новой задачи. */
private const val NEW = ""

internal enum class Tab(val title: String, val icon: ImageVector, val feature: com.sonnik.pin.engine.Feature? = null) {
    TODAY("Сегодня", Icons.Filled.Home),
    CALENDAR("Календарь", Icons.Filled.DateRange),
    PEOPLE("Люди", Icons.Filled.Person, com.sonnik.pin.engine.Feature.PEOPLE),
    PLANS("Планы", Icons.Filled.Star, com.sonnik.pin.engine.Feature.PLANS),
    STATS("Итоги", PinIcons.Chart, com.sonnik.pin.engine.Feature.STATS),
    /** Встаёт на место «Итогов», когда их выключили, а привычки — нет. */
    HABITS("Привычки", Icons.Filled.CheckCircle, com.sonnik.pin.engine.Feature.HABITS),
    ;

    fun visible(disabled: Set<com.sonnik.pin.engine.Feature>): Boolean = when (this) {
        HABITS -> com.sonnik.pin.engine.Feature.STATS in disabled && com.sonnik.pin.engine.Feature.HABITS !in disabled
        // На вкладке «Планы» живут и важные даты: она нужна, пока включено хоть что-то из двух.
        PLANS -> com.sonnik.pin.engine.Feature.PLANS !in disabled || com.sonnik.pin.engine.Feature.MOMENTS !in disabled
        else -> feature == null || feature !in disabled
    }

    /** Подпись на панели: без планов вкладка — только «Даты». */
    fun label(disabled: Set<com.sonnik.pin.engine.Feature>): String =
        if (this == PLANS && com.sonnik.pin.engine.Feature.PLANS in disabled) "Даты" else title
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
private const val SCREEN_FOCUS = "focus"
private const val SCREEN_PERSON = "person:"

@Composable
fun AppRoot(viewModel: PinViewModel) {
    val features = (androidx.compose.ui.platform.LocalContext.current.applicationContext as com.sonnik.pin.PinApp).featureSettings
    val disabled by features.disabled.collectAsStateWithLifecycle()
    androidx.compose.runtime.CompositionLocalProvider(
        LocalDisabledFeatures provides disabled,
        LocalOpenAttachment provides viewModel::openAttachment,
    ) {
    PinTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val ui by viewModel.ui.collectAsStateWithLifecycle()
            val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
            // null — открыт список; "" — новая задача; иначе id редактируемой.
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
            val state = ui
            if (state == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Surface
            }

            /** Открыть журнал изменений: экран, что был открыт, запоминается — в него вернёт «назад»; редактор закрывается, списки над экраном — тоже. */
            fun showChangelog() {
                changelogBack = screen
                editorId = null
                lists = emptyList()
                screen = SCREEN_CHANGELOG
            }

            // Экран, о котором попросили извне (кнопка «Разобрать» в утренней сводке).
            val pending by viewModel.pendingScreen.collectAsStateWithLifecycle()
            LaunchedEffect(pending) {
                pending?.let { target ->
                    editorId = null
                    lists = emptyList()
                    viewModel.pendingScreen.value = null
                    // Виджет календаря: «calendar:<день>» — вкладка «Календарь» с этим днём.
                    val day = target.removePrefix("calendar:").takeIf { target.startsWith("calendar:") }?.toLongOrNull()
                    if (day != null) {
                        screen = null
                        tab = Tab.CALENDAR
                        viewModel.calendarJump.value = day
                    } else {
                        screen = target
                    }
                }
            }
            val message by viewModel.message.collectAsStateWithLifecycle()
            // «Выполнено · Отменить» и «Не выполнено · Вернуть»: случайную отметку снимают сразу, не ища задачу (UndoBars).
            val snackbar = remember { SnackbarHostState() }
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
            message?.let { text ->
                AlertDialog(
                    onDismissRequest = { viewModel.message.value = null },
                    text = { Text(text) },
                    confirmButton = { TextButton(onClick = { viewModel.message.value = null }) { Text("OK") } },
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
                    onChangelog = { viewModel.updateCheck.value = null; showChangelog() },
                    onDismiss = { viewModel.updateCheck.value = null },
                )
            }

            WhatsNewOnUpdate(openChangelog = { showChangelog() })

            NotificationPermission(asked = state.settings.notificationsAsked) {
                viewModel.updateSettings { it.copy(notificationsAsked = true) }
            }

            val id = editorId
            val current = screen
            // Записи без обычного редактора открываются в своих экранах.
            fun open(entryId: String) {
                val e = state.entries[entryId]
                when (e?.entryType) {
                    EntryType.BIRTHDAY, EntryType.GIFT -> screen = SCREEN_PERSON + (e?.personId ?: "")
                    EntryType.HOLIDAY -> screen = SCREEN_HOLIDAYS
                    EntryType.PLAN -> { tab = Tab.PLANS; plansSection = PlansSection.PLANS; screen = null }
                    EntryType.MOMENT -> { tab = Tab.PLANS; plansSection = PlansSection.MOMENTS; screen = null }
                    EntryType.HABIT -> screen = SCREEN_HABIT + entryId
                    EntryType.ONE_TIME -> quickEditId = entryId
                    else -> editorId = entryId
                }
            }
            quickEditId?.let { qid ->
                val entry = state.entries[qid]
                if (entry == null) {
                    quickEditId = null
                } else {
                    QuickEditSheet(
                        entry,
                        state.today,
                        onSave = { viewModel.save(qid, it) },
                        onExpand = { quickEditId = null; editorId = qid },
                        onDismiss = { quickEditId = null },
                    )
                }
            }
            // Люди — разметке описания («[[Имя]]») и карточке задачи: метка человека открывает его карточку.
            // Открыватель читается через состояние, поэтому lookup меняется только со сменой людей, а не при каждой перерисовке.
            val openPerson by androidx.compose.runtime.rememberUpdatedState { id: String -> screen = SCREEN_PERSON + id }
            val lookup = remember(state.people) { PeopleLookup(state.people) { id -> openPerson(id) } }
            // Тег и список в строке просят открыть свои задачи; тот же список, что уже открыт наверху, вторым слоем не кладётся.
            // Открываемый заново слой начинают с начала: запасённое состояние (прокрутка) стирают до того, как слой соберётся, —
            // потом его не убрать: уходя из композиции, слой записывает состояние обратно.
            val openList = remember {
                { code: String ->
                    if (lists.lastOrNull() != code) {
                        listState.removeState(code)
                        lists = lists + code
                    }
                }
            }
            // Человека могли удалить, пока список открыт (правка с другого устройства), — его слой пропускается.
            val openLists = lists.filter { code -> com.sonnik.pin.data.EntryList.decode(code) != null || state.people.any { it.id == code.removePrefix(PERSON_LAYER) } }
            LaunchedEffect(openLists) { if (openLists.size < lists.size) lists = openLists }
            androidx.compose.runtime.CompositionLocalProvider(LocalPeople provides lookup, LocalEntryLists provides openList) {
                /** Задача в редакторе — экраном над тем, откуда её открыли. */
                @Composable
                fun taskEditor(id: String) {
                    val entry = if (id == NEW) null else state.entries[id]
                    // История повторов нужна только периодической задаче.
                    val history = remember(entry?.id, entry?.rule) { entry?.takeIf { it.rule != null }?.let { e -> viewModel.history(e.id) } }
                    key(id) {
                        EditorScreen(
                            entry = entry,
                            history = history?.collectAsStateWithLifecycle()?.value,
                            today = state.today,
                            newDay = if (newDay == Long.MIN_VALUE) state.today else newDay,
                            allTags = state.allTags,
                            lists = state.lists,
                            people = state.people,
                            onSave = { viewModel.save(entry?.id, it) },
                            onAttach = entry?.let { e -> { uri -> viewModel.addAttachment(e.id, uri) } },
                            onRemoveAttachment = { aid -> entry?.let { viewModel.removeAttachment(it.id, aid) } },
                            onDelete = { entry?.let { viewModel.delete(it.id) } },
                            onToggleDone = { done -> entry?.let { viewModel.setDone(it.id, done) } },
                            onClose = { editorId = null },
                            // Экран фокуса открывают на месте всего, что было, — стопку списков закрывают.
                            onFocus = entry?.let { e -> { viewModel.focusTask.value = e.id; editorId = null; lists = emptyList(); screen = SCREEN_FOCUS } },
                        )
                    }
                }
                /** Поиск, «Все записи» и архив выполненных: задачи — теми же строками, что на «Сегодня», с теми же действиями и плашками. */
                @Composable
                fun allEntries(initial: com.sonnik.pin.engine.SearchState) {
                    AllEntriesScreen(
                        state,
                        onOpen = ::open,
                        onClose = { screen = null },
                        initialState = initial,
                        onReopen = { viewModel.setDone(it, false) },
                        onToggle = viewModel::setDone,
                        onBodyChange = viewModel::setBody,
                        onTomorrow = { viewModel.review(it, ReviewAction.Keep(state.today + 1)) },
                        onFail = viewModel::fail,
                        snackbar = snackbar,
                    )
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
                                PersonScreen(
                                    ui = state,
                                    personId = personId,
                                    onSave = { name, relation, note, birthday, remind ->
                                        viewModel.savePerson(personId, name, relation, note, birthday, remind)
                                    },
                                    onDelete = { personId?.let(viewModel::deletePerson) },
                                    onSaveGift = viewModel::saveGift,
                                    onGiftStatus = viewModel::setGiftStatus,
                                    onDeleteEntry = viewModel::delete,
                                    onClose = { screen = null },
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
                                    onTomorrow = { viewModel.review(it, ReviewAction.Keep(state.today + 1)) },
                                    onFail = viewModel::fail,
                                    index = peopleIndex,
                                )
                            },
                        )
                    }
                    id != null -> taskEditor(id)
                    current == SCREEN_SETTINGS -> SettingsScreen(
                        settings = state.settings,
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
                        onClose = { screen = null },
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
                                onSave = { title, rule, remindAt -> viewModel.saveHabit(habitId, title, rule, remindAt) },
                                onToggle = { day -> habitId?.let { viewModel.toggleHabit(it, day) } },
                                onDelete = { habitId?.let(viewModel::delete) },
                                onClose = { screen = null },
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
                            onClose = { screen = null },
                        )
                    }
                    current == SCREEN_REVIEW -> ReviewScreen(state, onAction = viewModel::review, onClose = { screen = null })
                    current == SCREEN_MATRIX -> MatrixScreen(
                        state,
                        onOpen = ::open,
                        onToggle = viewModel::setDone,
                        onImportant = viewModel::setImportant,
                        onClose = { screen = null },
                        snackbar = snackbar,
                    )
                    current == SCREEN_ARCHIVE -> allEntries(com.sonnik.pin.engine.SearchState.DONE)
                    current == SCREEN_SEARCH -> allEntries(com.sonnik.pin.engine.SearchState.ALL)
                    current == SCREEN_CHANGELOG -> ChangelogScreen(onClose = { screen = changelogBack })
                    current == SCREEN_HOLIDAYS -> HolidaysScreen(
                        ui = state,
                        onSave = viewModel::saveHoliday,
                        onEnabled = { hid, on -> viewModel.setDisabled(hid, !on) },
                        onDelete = viewModel::delete,
                        onClose = { screen = null },
                    )
                    else -> Column(Modifier.fillMaxSize()) {
                        // Вкладку выключили в «Функциях» — показываем «Сегодня».
                        val activeTab = when {
                            tab.visible(disabled) -> tab
                            // «Итоги» выключили — на их место встают «Привычки», и наоборот.
                            tab == Tab.STATS && Tab.HABITS.visible(disabled) -> Tab.HABITS
                            tab == Tab.HABITS && Tab.STATS.visible(disabled) -> Tab.STATS
                            else -> Tab.TODAY
                        }
                        Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.navigationBars)) {
                            // Состояние вкладки держится отдельным держателем над экранами: вкладки уходят из композиции и при открытии
                            // экрана поверх, а вернуться нужно туда же — на тот же месяц, с тем же запросом поиска.
                            tabState.SaveableStateProvider(activeTab.name) {
                                when (activeTab) {
                                    Tab.TODAY -> TodayScreen(
                                        ui = state,
                                        onOpen = ::open,
                                        onAdd = { newDay = state.today; editorId = NEW },
                                        onToggle = viewModel::setDone,
                                        onSettings = { screen = SCREEN_SETTINGS },
                                        onQuickAdd = viewModel::quickAdd,
                                        onSearch = { screen = SCREEN_SEARCH },
                                        onReview = { screen = SCREEN_REVIEW },
                                        onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                                        onHabitOpen = { screen = SCREEN_HABIT + it },
                                        focus = focusState,
                                        onFocus = { screen = SCREEN_FOCUS },
                                        onMatrix = { screen = SCREEN_MATRIX },
                                        onArchive = { screen = SCREEN_ARCHIVE },
                                        onTomorrow = { viewModel.review(it, ReviewAction.Keep(state.today + 1)) },
                                        onFail = viewModel::fail,
                                        onBodyChange = viewModel::setBody,
                                    )
                                    Tab.CALENDAR -> CalendarScreen(
                                        ui = state,
                                        doneBetween = viewModel::doneBetween,
                                        onOpen = ::open,
                                        onAdd = { newDay = it; editorId = NEW },
                                        onToggle = viewModel::setDone,
                                        onSettings = { screen = SCREEN_SETTINGS },
                                        phoneEvents = { from, to -> com.sonnik.pin.data.PhoneCalendar.between(appContext, from, to) },
                                        onPhoneEvent = { com.sonnik.pin.data.PhoneCalendar.open(appContext, it) },
                                        onBodyChange = viewModel::setBody,
                                        jumpTo = viewModel.calendarJump.collectAsStateWithLifecycle().value,
                                        onJumped = { viewModel.calendarJump.value = null },
                                    )
                                    Tab.PEOPLE -> PeopleScreen(
                                        ui = state,
                                        onOpen = { screen = SCREEN_PERSON + it },
                                        onAdd = { screen = SCREEN_PERSON },
                                        onSettings = { screen = SCREEN_SETTINGS },
                                        onShare = viewModel::sharePeople,
                                        onImportFile = viewModel::loadPeopleFile,
                                    )
                                    Tab.STATS -> {
                                        val events by viewModel.statEvents.collectAsStateWithLifecycle()
                                        StatsScreen(
                                            state,
                                            events,
                                            onOpen = ::open,
                                            onSettings = { screen = SCREEN_SETTINGS },
                                            onHabitOpen = { screen = SCREEN_HABIT + (it ?: "") },
                                            onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                                            onFocus = { viewModel.focusTask.value = null; screen = SCREEN_FOCUS },
                                        )
                                    }
                                    Tab.HABITS -> HabitsTabScreen(
                                        state,
                                        onHabitOpen = { screen = SCREEN_HABIT + (it ?: "") },
                                        onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                                        onFocus = { viewModel.focusTask.value = null; screen = SCREEN_FOCUS },
                                        onSettings = { screen = SCREEN_SETTINGS },
                                    )
                                    Tab.PLANS -> {
                                        val plansOn = com.sonnik.pin.engine.Feature.PLANS !in disabled
                                        val momentsOn = com.sonnik.pin.engine.Feature.MOMENTS !in disabled
                                        val section = when {
                                            !momentsOn -> PlansSection.PLANS
                                            !plansOn -> PlansSection.MOMENTS
                                            else -> plansSection
                                        }
                                        val switcher: (@Composable () -> Unit)? =
                                            if (plansOn && momentsOn) ({ PlansSwitcher(section) { plansSection = it } }) else null
                                        if (section == PlansSection.MOMENTS) {
                                            MomentsScreen(
                                                ui = state,
                                                onSave = viewModel::saveMoment,
                                                onDelete = viewModel::delete,
                                                onSettings = { screen = SCREEN_SETTINGS },
                                                switcher = switcher,
                                            )
                                        } else {
                                            PlansScreen(
                                                ui = state,
                                                onSave = viewModel::savePlan,
                                                onToTask = viewModel::planToTask,
                                                onBodyChange = viewModel::setBody,
                                                onDelete = viewModel::delete,
                                                onSettings = { screen = SCREEN_SETTINGS },
                                                switcher = switcher,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        SnackbarHost(snackbar, Modifier.fillMaxWidth())
                        PinNavigationBar(activeTab) { tab = it }
                    }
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
                        onTomorrow = { viewModel.review(it, ReviewAction.Keep(state.today + 1)) },
                        onFail = viewModel::fail,
                        onImportant = viewModel::setImportant,
                    )
                }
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
 * Нижняя панель. Подписи — в одну строку: при крупном системном шрифте «Календарь» иначе переносится
 * на две строки и сдвигает значок.
 */
@Composable
internal fun PinNavigationBar(tab: Tab, onSelect: (Tab) -> Unit) {
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    // Подпись не растёт с системным шрифтом: пять вкладок на узком экране иначе не помещаются.
    val labelSize = 12.sp / fontScale
    NavigationBar {
        val disabled = LocalDisabledFeatures.current
        Tab.entries.filter { it.visible(disabled) }.forEach { t ->
            NavigationBarItem(
                selected = tab == t,
                onClick = { onSelect(t) },
                icon = { Icon(t.icon, contentDescription = null) },
                label = { FitText(t.label(disabled), labelSize) },
            )
        }
    }
}


/**
 * Подпись в одну строку, которая уменьшается, пока не поместится в отведённую ширину
 * (на узких экранах «Календарь» иначе обрезался), но не мельче 9 sp.
 */
@Composable
private fun FitText(text: String, maxSize: androidx.compose.ui.unit.TextUnit) {
    androidx.compose.foundation.layout.BoxWithConstraints(contentAlignment = Alignment.Center) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val style = MaterialTheme.typography.labelMedium
        val width = constraints.maxWidth
        val density = androidx.compose.ui.platform.LocalDensity.current
        val size = androidx.compose.runtime.remember(text, width, maxSize, density) {
            var s = maxSize.value
            val min = 9f / density.fontScale
            while (s > min && measurer.measure(text, style.copy(fontSize = s.sp), maxLines = 1, softWrap = false).size.width > width) {
                s -= 0.5f
            }
            s.sp
        }
        Text(text, fontSize = size, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
    }
}

/** Что показано на вкладке «Планы». */
internal enum class PlansSection { PLANS, MOMENTS }

/** «Планы | Важные даты» в заголовке вкладки. */
@Composable
internal fun PlansSwitcher(section: PlansSection, onSelect: (PlansSection) -> Unit) {
    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        androidx.compose.material3.FilterChip(
            selected = section == PlansSection.PLANS,
            onClick = { onSelect(PlansSection.PLANS) },
            label = { Text("Планы") },
        )
        androidx.compose.material3.FilterChip(
            selected = section == PlansSection.MOMENTS,
            onClick = { onSelect(PlansSection.MOMENTS) },
            label = { Text("Важные даты") },
        )
    }
}
