package com.sonnik.pin.desktop

import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.ui.motionShift
import com.sonnik.pin.ui.LocalPaneVisible
import com.sonnik.pin.ui.tertiaryInk
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.wallpaper
import com.sonnik.pin.ui.illustration
import com.sonnik.pin.ui.pushPin
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.navInk
import com.sonnik.pin.ui.navBackground
import com.sonnik.pin.ui.navIndicator
import com.sonnik.pin.ui.marker
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskEdits
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import com.sonnik.pin.ui.LocalStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.Printout
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.ui.LocalDocuments
import com.sonnik.pin.ui.DocumentAccess
import com.sonnik.pin.ui.LocalNotes
import com.sonnik.pin.ui.NoteNavigation
import com.sonnik.pin.ui.NotesPane
import com.sonnik.pin.ui.SupportInvitation
import com.sonnik.pin.ui.hasPersonalContent
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr
import com.sonnik.pin.ui.PinIcons
import java.awt.FileDialog
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Главное окно: панели вкладок и всё, что открывается поверх них, — окна правки, список задач человека, разбор перенесённых.
 * Отдельно от служебной части ([App]: значок в трее, напоминания, обновление, уборка мусора в фоне) — так его можно
 * открыть в настоящем окне на пробных данных и пройти как пользователя.
 *
 * [quitAsk] — просьбы выхода от значка и крестика: только здесь известно, что не сохранено (окна правки, строка быстрого
 * добавления), поэтому здесь и спрашивают «Закрыть Pin?».
 */
@Composable
internal fun PinMainWindow(
    window: ComposeWindow,
    store: PinStore,
    scope: CoroutineScope,
    focusTimer: FocusTimer,
    visible: () -> Boolean,
    onQuit: () -> Unit,
    quitAsk: QuitAsk,
) {
    var tab by remember { mutableStateOf(Tab.TODAY) }
    var today by remember { mutableLongStateOf(currentDay()) }
    /** Открыт архив ссылкой «Архив выполненных →»: он живёт во вкладке «Поиск», но своим состоянием — как на телефоне это отдельный экран. */
    var archive by remember { mutableStateOf(false) }
    var searchKey by remember { mutableIntStateOf(0) }
    // Задачи всех людей — одним проходом по записям на смену данных (сам проход — при первом обращении): счётчики строк
    // «Люди», карточка и окно списка берут из него готовое, а не перечитывают записи каждый сам.
    val assignments = remember(store.loaded?.data, today) {
        val d = store.loaded?.data
        Assignments.index(d?.people ?: emptyList(), d?.entries ?: emptyList(), today)
    }
    /** Окна правки, снизу вверх; пусто — закрыты. У каждого своя задача со своим недописанным: второе окно не заменяет первое. */
    var editors by remember { mutableStateOf<List<OpenEditor>>(emptyList()) }
    var editorKey by remember { mutableIntStateOf(0) }
    /** Окно правки записи, которой в файле уже нет: открыт разговор о нём (запись удалена на другом устройстве). */
    var goneKey by remember { mutableStateOf<Int?>(null) }
    var reviewing by remember { mutableStateOf(false) }
    var habitToOpen by remember(store.path) { mutableStateOf<String?>(null) }
    /** Человек, чью карточку открывают с другого экрана (метка «👤» у задачи): «Люди» → его окно. */
    var personToOpen by remember { mutableStateOf<String?>(null) }
    /** Какие списки задач открыты окном (TaskListsWindow), снизу вверх: задачи человека из карточки (строка «Задачи»), тег или список
     * из строки задачи; метка человека, тег или список в строке окна ведёт другим списком здесь же; пусто — окно закрыто. */
    var listStack by remember { mutableStateOf(listOf<String>()) }

    // «Выход» спрашивает, что потеряется: окна правки отмечают себя в Drafts, пока в них есть несохранённое; строка
    // быстрого добавления и фокус-таймер — здесь же.
    DisposableEffect(Unit) {
        quitAsk.probe = {
            val previousPending = store.previousCopyPending
            quitRisk(store.unsaved || previousPending, store.copyProblem != null || previousPending,
                Drafts.count, QuickAddLine.text.value.isNotBlank(), focusTimer.state != null)
                .takeIf { it.losses.isNotEmpty() }
        }
        onDispose { quitAsk.probe = null }
    }
    if (quitAsk.asking) {
        EditDialog(tr("Закрыть Pin?"), 320, onClose = { quitAsk.answer(false) }) {
            QuitContent(quitAsk.risk?.let(::quitLines).orEmpty(), onQuit = { quitAsk.answer(true) }, onStay = { quitAsk.answer(false) })
        }
    }

    // Новый логический день — без перезапуска программы.
    LaunchedEffect(Unit) { looping(pauseMs = 30_000) { delay(30_000); today = currentDay() } }
    // Сменили границу дня в настройках — «сегодня» пересчитывается сразу.
    LaunchedEffect(DesktopPrefs.boundaryMinutes) { today = currentDay() }
    // Файл на Google Диске меняется, когда телефон синхронизируется: перечитываем при каждом изменении.
    LaunchedEffect(Unit) { store.watch() }
    // Открыли другой файл: окна правки и списки прежнего закрываются — «Сохранить» для записи, которой в новом файле нет,
    // закрывало бы окно молча, а правка терялась.
    var lastPath by remember { mutableStateOf(store.path) }
    LaunchedEffect(store.path) {
        if (lastPath != store.path) {
            lastPath = store.path
            editors = emptyList()
            goneKey = null
            listStack = emptyList()
            reviewing = false
        }
    }

    /** Поставить готовое обновление: напоминания — с собой, программа закроется и откроется уже новой. */
    fun installUpdate(ready: UpdateFiles.Installer, inTray: Boolean) {
        scope.launch {
            Notifier.show(tr("Обновляю Pin"), tr("Ставлю версию {0} — программа на полминуты закроется и откроется снова.", ready.version.removePrefix("v")))
            if (Updater.install(ready, inTray)) onQuit()
        }
    }

    // Новая версия найдена — установщик достаём сразу и в фоне (свой, из общей папки, из интернета); установщик готов —
    // в спокойный момент (окно в трее, ничего не правится, все правки записаны) обновляемся сами. Всё одним циклом по таймеру,
    // а не реакцией на состояние: окно в трее не перерисовывается, и реакция ждала бы, пока его откроют.
    LaunchedEffect(Unit) {
        if (Portable.enabled) return@LaunchedEffect
        /** Спокойный момент — [canAutoUpdate]; набранная строка быстрого добавления — тоже начатая работа. */
        fun quiet() = canAutoUpdate(visible(), store.unsaved || store.previousCopyPending, editors.isNotEmpty(), reviewing, focusTimer.state != null, typing = QuickAddLine.text.value.isNotBlank())

        /** «Ставить самому» включено, и эту версию ещё не пробовали поставить безуспешно. */
        fun wanted(installer: UpdateFiles.Installer) = UpdatePrefs.auto && !UpdatePrefs.failedFor(installer.version)
        var quietSince = 0L
        var installing = false
        looping(pauseMs = 1_000) {
            // Установка запущена: программе осталось только закрыться.
            if (installing) awaitCancellation()
            // Уже достан той же версии или уже качаем — внутри ничего не делает.
            val release = UpdateCheck.available
            if (release != null) Updater.fetch(store.path)
            // Ставим только ту версию, что GitHub ещё предлагает: выключили проверку или пропустили версию — установщик ждёт своего часа или убран.
            val ready = release?.let { rel -> Updater.installer?.takeIf { it.version == rel.version } }
            if (ready != null && quiet() && wanted(ready)) {
                val now = System.currentTimeMillis()
                if (quietSince == 0L) quietSince = now
                // Спокойно непрерывно пять секунд: вдруг только что открыли окно.
                if (now - quietSince >= 5_000) {
                    installing = true
                    installUpdate(ready, inTray = true)
                }
            } else {
                quietSince = 0L
            }
            delay(1_000)
        }
    }

    /** Вкладка из левой колонки: поиск при этом общий — архив живёт своим состоянием и открывается ссылкой на «Сегодня». */
    fun select(t: Tab) {
        tab = t
        archive = false
    }

    /** Открыть окно правки поверх остальных. Эта задача уже открыта — ничего не происходит. */
    fun openEditor(target: EditTarget) {
        if (target.id != null && editors.any { it.target.id == target.id }) return
        editors = editors + OpenEditor(editorKey++, target)
    }

    /** Лист задачи — на принтер; [comments] — те, что попросили печатать (лист без них — по умолчанию). */
    fun printSheet(draft: Draft, listName: String?, attachments: List<Attachment>, comments: List<TaskComment> = emptyList()) =
        TaskPrinter.print(Printout.of(draft, listName, attachments, today, comments))

    // Лист с комментариями печатают после вопроса «печатать ли их»: без комментариев лист уходит на принтер сразу.
    val printChoice = remember { PrintChoice { job, comments -> printSheet(job.draft, job.listName, job.attachments, comments) } }
    fun askPrint(draft: Draft, listName: String?, attachments: List<Attachment>, comments: List<TaskComment>) =
        printChoice.submit(PrintJob(draft, listName,
            if (Feature.ATTACHMENTS.on()) attachments else emptyList(),
            if (Feature.COMMENTS.on()) comments else emptyList()))

    /** Закрыть окна правки с ключами [keys]. */
    fun closeEditors(keys: Collection<Int>) {
        editors = editors.filter { it.key !in keys }
    }

    var undo by remember(store.path) { mutableStateOf<(() -> Unit)?>(null) }
    var moveDay by remember(store.path) { mutableStateOf<Long?>(null) }
    val calendarJump = remember(store.path) { mutableStateOf<Long?>(null) }
    LaunchedEffect(undo) { if (undo != null) { kotlinx.coroutines.delay(7000); undo = null } }
    fun offerUndo(before: EntryEntity, after: EntryEntity, added: List<com.sonnik.pin.data.JournalEntity>, day: Long?) {
        moveDay = day
        undo = { store.commit { Edits.undoTask(it, before, after, added, System.currentTimeMillis()) }; undo = null }
    }
    fun reversible(id: String, edit: (PinData) -> PinData) {
        val data = store.loaded?.data ?: return
        val before = data.byId[id] ?: return
        if (!store.commit(edit)) return
        val result = store.loaded?.data ?: return
        val after = result.byId[id] ?: return
        val added = result.journal.filter { it.entryId == id && it !in data.journal }
        offerUndo(before, after, added, after.dueDay.takeIf { added.isEmpty() && it != before.dueDay })
    }

    val noteNav = remember(store.path) { NoteNavigation { select(Tab.NOTES) } }
    val shortcuts = LocalMainHelp.current
    val enabledNotes = Feature.NOTES.on() && store.loaded?.data != null
    DisposableEffect(store, noteNav) {
        store.flushEditor = { noteNav.flushEditor?.invoke() }
        onDispose { store.flushEditor = null }
    }
    androidx.compose.runtime.DisposableEffect(shortcuts, enabledNotes, noteNav) {
        shortcuts?.quickNote = if (enabledNotes) ({ noteNav.show() }) else null
        shortcuts?.switchNote = if (enabledNotes) noteNav::switch else null
        onDispose {
            shortcuts?.quickNote = null
            shortcuts?.switchNote = null
        }
    }
    val actions = remember(store, store.path) {
        Actions(
            duplicate = { draft -> store.commit { Edits.create(it, draft, System.currentTimeMillis()).first } },
            toggle = { e, done ->
                if (done) reversible(e.id) { Edits.setDone(it, e.id, true, currentDay(), System.currentTimeMillis()) }
                else { undo = null; store.commit { Edits.setDone(it, e.id, false, currentDay(), System.currentTimeMillis()) } }
            },
            open = { e ->
                // Задачи — в окне правки; остальное — на своей вкладке, как на телефоне.
                when (e.entryType) {
                    EntryType.ONE_TIME, EntryType.RECURRING -> openEditor(EditTarget(e.id, e.dueDay ?: currentDay()))
                    EntryType.NOTE -> noteNav.show(e.id)
                    EntryType.PLAN -> { noteNav.plan = e.id; tab = Tab.PLANS }
                    EntryType.MOMENT -> tab = Tab.MOMENTS
                    EntryType.HABIT -> habitToOpen = e.id
                    EntryType.BIRTHDAY, EntryType.GIFT -> tab = Tab.PEOPLE
                    EntryType.HOLIDAY -> tab = Tab.CALENDAR
                }
            },
            add = { day -> openEditor(EditTarget(null, day)) },
            quickAdd = { draft -> store.commit { Edits.quickAdd(it, draft, System.currentTimeMillis()).first } },
            reschedule = { e, day, minute, reason ->
                reversible(e.id) { Edits.reschedule(it, e.id, day, System.currentTimeMillis(), minute, currentDay(), reason) }
            },
            toPlans = { e -> store.commit { Edits.moveToPlans(it, e.id, System.currentTimeMillis()) } },
            skip = { e -> store.commit { Edits.skipOccurrence(it, e.id, currentDay(), System.currentTimeMillis()) } },
            fail = { e -> reversible(e.id) { Edits.fail(it, e.id, currentDay(), System.currentTimeMillis()) } },
            delete = { e -> store.commit { Edits.delete(it, e.id, System.currentTimeMillis()) } },
            setBody = { e, body -> store.commit { Edits.setBody(it, e.id, body, currentDay(), System.currentTimeMillis()) } },
            toggleHabit = { id, day -> store.commit { Edits.toggleHabit(it, id, day, currentDay(), System.currentTimeMillis()) } },
            review = { reviewing = true },
            reviewTask = { entry, action ->
                val edit = { data: PinData -> Edits.review(data, entry.id, action, currentDay(), System.currentTimeMillis()) }
                if (action is ReviewAction.Keep || action is ReviewAction.Done) reversible(entry.id, edit)
                else store.commit(edit)
            },
            search = { state -> archive = state == SearchState.DONE; searchKey++; tab = Tab.SEARCH },
            focus = { e -> focusTimer.start(e.id); tab = Tab.FOCUS },
            print = { e ->
                // Лист — по черновику, с которым открывалась бы правка: отставшая от переноса задача на сегодняшнем повторе.
                // Комментарии на листе — показанного повтора: прошедшие остаются в «Истории повторов».
                store.loaded?.data?.let { d ->
                    askPrint(Edits.draftOf(e, today), d.listsById[e.listId]?.name, Attachments.parse(e.attachments), Edits.rolled(e, today).shownComments())
                }
            },
            people = { if (com.sonnik.pin.engine.Feature.PEOPLE.on()) store.loaded?.data?.people ?: emptyList() else emptyList() },
            openPerson = { id ->
                if (com.sonnik.pin.engine.Feature.PEOPLE.on()) {
                    tab = Tab.PEOPLE
                    personToOpen = id
                }
            },
            // Тег, список, квадрант матрицы или день — окном списков; тот же список, что уже открыт наверху, вторым слоем не кладётся.
            openEntryList = { list ->
                val code = EntryList.encode(list)
                listStack = if (listStack.lastOrNull() == code) listStack else listStack + code
            },
            setImportant = { e, important ->
                store.commit { Edits.setPriority(it, e.id, if (important) Priority.HIGH else Priority.NORMAL, System.currentTimeMillis()) }
            },
            printPerson = { id -> store.loaded?.data?.let { d -> personSheet(d, id, today)?.let(TaskPrinter::print) } },
            addComment = { e, text, item, of -> store.commit { Edits.addComment(it, e.id, text, item, System.currentTimeMillis(), currentDay(), of) } },
            deleteComment = { e, gone -> store.commit { Edits.deleteComment(it, e.id, gone, System.currentTimeMillis()) } },
        )
    }

    val activeTab = if (tab.feature?.on() != false || (tab == Tab.SEARCH && archive && Feature.ARCHIVE.on())) tab
        else Tab.entries.first { it.feature?.on() != false }
    val dataForNotes = store.loaded?.data
    val hasContent = remember(dataForNotes) {
        dataForNotes != null && hasPersonalContent(dataForNotes.entries, dataForNotes.people, dataForNotes.lists)
    }
    if (hasContent) {
        SupportInvitation(ready = tab == Tab.TODAY && store.path != null && !store.unsaved &&
            store.problem == null && store.copyProblem == null && store.editNotice == null &&
            editors.isEmpty() && listStack.isEmpty() && !reviewing && goneKey == null && !quitAsk.asking &&
            !noteNav.switching && printChoice.pending == null && shortcuts?.open != true && undo == null &&
            focusTimer.state == null && QuickAddLine.text.value.isBlank() && UpdateCheck.available == null
        ) { openLink(it) == null }
    }
    val access = if (enabledNotes && dataForNotes != null) DocumentAccess(
        remember(dataForNotes.entries, dataForNotes.people, dataForNotes.lists, DesktopFeatures.disabled, today) {
            com.sonnik.pin.data.Documents(dataForNotes.entries, dataForNotes.people, dataForNotes.lists, DesktopFeatures.disabled, today = today)
        }
    ) { doc ->
        when (doc.kind) {
            "people" -> actions.openPerson(doc.id)
            "lists" -> actions.openEntryList(EntryList(EntryList.Kind.LIST, doc.id))
            else -> dataForNotes.byId[doc.id]?.let(actions.open)
        }
    } else null
    CompositionLocalProvider(
        com.sonnik.pin.ui.LocalNotePrinter provides if (Feature.PRINT.on()) ::previewNote else null,
        LocalNotes provides noteNav.takeIf { enabledNotes }, LocalDocuments provides access) {
    MainWindowLayout(
        activeTab, onTab = { select(it) }, offline = store.offline, unsaved = store.unsaved,
        archive = archive, welcome = store.path == null,
        notices = {
            undo?.let { action ->
                val day = moveDay
                if (day == null) PinTextButton(onClick = action) { Text("↶ " + tr("Отменить")) }
                else com.sonnik.pin.ui.MoveNotice(day, Feature.CALENDAR.on(), onCalendar = {
                    calendarJump.value = day
                    select(Tab.CALENDAR)
                }, onUndo = action)
            }
            store.problem?.let { ProblemBanner(it, onRetry = store::reload, onDismiss = store::dismissProblem) }
            if (activeTab == Tab.TODAY || activeTab == Tab.SETTINGS) store.loaded?.data?.let { data ->
                val conflicts = remember(data) { data.entries.flatMap(com.sonnik.pin.data.TaskMerge::conflicts) + com.sonnik.pin.data.RecordMerge.conflicts(data.people, data.lists) }
                com.sonnik.pin.ui.SyncConflicts(conflicts, data.people, data.lists) { conflict, index ->
                    store.commit { current ->
                        val saved = Edits.resolveConflict(current, conflict, index, System.currentTimeMillis())
                        require(saved !== current) { tr("Версии изменились. Сравните их ещё раз.") }
                        saved
                    }
                }
            }
            store.copyProblem?.let { ProblemBanner(it, onRetry = store::retryCopy, onDismiss = store::dismissCopyProblem) }
            // Правка, которая не применилась (правило отказало, данных ещё нет), — кратко и без «Повторить»: это не беда с файлом.
            store.editNotice?.let { EditNotice(it, onDismiss = store::dismissEditNotice) }
            UpdateCheck.available?.let { release ->
                UpdateBanner(
                    state = updateBannerState(release),
                    pageUrl = release.pageUrl,
                    // Кликнули в открытом окне — программа вернётся с окном; само ставит только из трея и туда же возвращает.
                    onInstall = { Updater.installer?.let { installUpdate(it, inTray = !visible()) } },
                    onRetry = { Updater.retry(store.path) },
                    onStop = { Updater.stop(tr("Загрузку остановили.")) },
                    onDownload = { openUrl(UpdateCheck.downloadUrl(release)) },
                    onSkip = {
                        UpdateCheck.skip()
                        Updater.forget(release.version)
                    },
                )
            }
        },
    ) {
        MainWindowPane(
            calendarJump = calendarJump,
            store = store,
            data = store.loaded?.data,
            today = today,
            tab = activeTab,
            archive = archive,
            searchKey = searchKey,
            onTab = { tab = it },
            actions = actions,
            assignments = assignments,
            personToOpen = personToOpen,
            onPersonOpened = { personToOpen = null },
            onOpenTasks = { id -> val code = PERSON_LAYER + id; listStack = if (listStack.lastOrNull() == code) listStack else listStack + code },
            focusTimer = focusTimer,
            onChoose = { chooseFile(window, store) },
            onCreate = { createNewFile(window, store) },
        )
    }

    habitToOpen?.let { id ->
        store.loaded?.data?.let { data ->
            androidx.compose.runtime.key(store.path, id) {
                HabitWindow(data, id, today, store) { habitToOpen = null }
            }
        }
    }

    // Разбор перенесённых, окно списков и окна правки — поверх главного окна.
    MainWindowWindows(
        onMoved = { before, after -> offerUndo(TaskEdits.beforeDateEdit(before, after), after, emptyList(), after.dueDay) },
        store = store,
        data = store.loaded?.data,
        today = today,
        actions = actions,
        assignments = assignments,
        reviewing = reviewing,
        onReviewed = { reviewing = false },
        listStack = listStack,
        onListStack = { listStack = it },
        editors = editors,
        onEditors = { editors = it },
        print = ::askPrint,
        goneKey = goneKey,
        onGone = { goneKey = it },
        closeEditors = ::closeEditors,
    )
    }

    // «Печать листа задачи»: лист с комментариями печатают после выбора, печатать ли их; выбор помнят до конца работы.
    printChoice.pending?.let { job ->
        PrintChoiceDialog(
            job,
            withComments = printChoice.withComments,
            onComments = { printChoice.withComments = it },
            onPrint = printChoice::confirm,
            onClose = printChoice::cancel,
        )
    }
}

/** Справка остаётся в правом верхнем углу при прокрутке вкладок и появлении уведомлений. */
@Composable
internal fun MainWindowLayout(
    tab: Tab, onTab: (Tab) -> Unit, offline: Boolean, unsaved: Boolean,
    archive: Boolean = false, welcome: Boolean = false,
    notices: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val help = LocalMainHelp.current ?: remember { WindowHelp() }
    val notes = LocalNotes.current?.takeIf { tab == Tab.NOTES && it.editorOpen && !welcome }
    val hidden = notes?.fullScreen == true
    val toggle = remember(notes) { notes?.let { nav -> { nav.fullScreen = !nav.fullScreen } } }
    DisposableEffect(help, toggle, notes?.switching) {
        help.toggleNotePanels = toggle.takeUnless { notes?.switching == true }
        onDispose { help.toggleNotePanels = null }
    }
    Row(Modifier.fillMaxSize()) {
        if (!hidden) MainWindowRail(tab, onTab, offline, unsaved)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            help.Bar(tab.helpTopic(archive, welcome, help.appearance)) {
                notices()
                if (toggle != null) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        if (hidden) FileStatus(offline, unsaved, inRail = false)
                    }
                    // Щелчок не забирает курсор у заголовка или текста заметки. С клавиатуры доступен F11.
                    PinTextButton(toggle, Modifier.height(40.dp).focusProperties { canFocus = false }, enabled = notes?.switching != true) {
                        Icon(if (hidden) Icons.AutoMirrored.Filled.KeyboardArrowRight else Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            null, Modifier.size(20.dp))
                        Text(if (hidden) tr("Показать панели") else tr("Скрыть панели"))
                        Text("F11", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().motionShift(tab.ordinal.toLong())) { content() }
        }
    }
}

/** Левая колонка главного окна — вкладки; под ними тихие отметки о файле. */
@Composable
private fun MainWindowRail(tab: Tab, onTab: (Tab) -> Unit, offline: Boolean, unsaved: Boolean) {
    val style = LocalStyle.current
    val scheme = MaterialTheme.colorScheme
    NavigationRail(containerColor = scheme.navBackground(style)) {
        @Composable
        fun item(t: Tab) {
            NavigationRailItem(
                selected = tab == t,
                colors = if (style != PinStyle.CLASSIC) NavigationRailItemDefaults.colors(
                    selectedIconColor = scheme.navInk(style),
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = scheme.navIndicator(style),
                ) else NavigationRailItemDefaults.colors(),
                onClick = { onTab(t) },
                icon = {
                    Icon(
                        when (t) {
                            Tab.TODAY -> Icons.Default.Home
                            Tab.CALENDAR -> Icons.Default.DateRange
                            Tab.NOTES -> Icons.AutoMirrored.Filled.List
                            Tab.PLANS -> Icons.AutoMirrored.Filled.List
                            Tab.MOMENTS -> Icons.Default.Star
                            Tab.HABITS -> Icons.Default.CheckCircle
                            Tab.PEOPLE -> Icons.Default.Person
                            Tab.STATS -> PinIcons.Chart
                            Tab.MATRIX -> PinIcons.Matrix
                            Tab.FOCUS -> Icons.Default.PlayArrow
                            Tab.SEARCH -> Icons.Default.Search
                            Tab.SETTINGS -> Icons.Default.Settings
                        },
                        null, Modifier.marker(tab == t, icon = true),
                    )
                },
                label = { Text(t.title) },
            )
        }
        Box(Modifier.padding(vertical = 6.dp).size(40.dp), contentAlignment = Alignment.Center) {
            if (style.illustrated) {
                Canvas(Modifier.size(30.dp)) {
                    illustration(70f, 76f, 36f) { pushPin(scheme.primary, note = false) }
                }
            } else Text("📌", style = MaterialTheme.typography.headlineSmall)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            com.sonnik.pin.ui.ordered(Tab.entries, Appearance.planner["tabs"]) { it.name }.filter { it != Tab.SETTINGS && it.feature?.on() != false }.forEach { item(it) }
        }
        item(Tab.SETTINGS)
        FileStatus(offline, unsaved, inRail = true)
        Spacer(Modifier.padding(bottom = 12.dp))
    }
}

/** При скрытой навигации состояние файла остаётся в верхней строке. */
@Composable
private fun FileStatus(offline: Boolean, unsaved: Boolean, inRail: Boolean) {
    @Composable fun label(text: String) {
        Text(if (inRail) text else text.replace('\n', ' '), Modifier.padding(horizontal = if (inRail) 0.dp else 12.dp),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiaryInk, textAlign = TextAlign.Center)
    }
    if (offline) {
        label(tr("● нет связи\nс файлом"))
        if (inRail) Spacer(Modifier.padding(top = 4.dp))
    }
    if (unsaved) label(tr("● не\nсохранено"))
}

/**
 * Область вкладки: поиск и архив — два разных состояния одной вкладки «Поиск» (на телефоне это два экрана). Из левой
 * колонки открывают поиск, ссылкой «Архив выполненных →» — архив; вернувшись из другой вкладки, каждое держит свои
 * запрос и фильтры.
 */
internal enum class Pane(val tab: Tab, val archive: Boolean = false) {
    TODAY(Tab.TODAY), CALENDAR(Tab.CALENDAR), PEOPLE(Tab.PEOPLE), PLANS(Tab.PLANS), NOTES(Tab.NOTES), MOMENTS(Tab.MOMENTS), HABITS(Tab.HABITS),
    STATS(Tab.STATS), MATRIX(Tab.MATRIX), SEARCH(Tab.SEARCH), ARCHIVE(Tab.SEARCH, archive = true);

    companion object {
        /** Что открывает вкладка [tab] из левой колонки; null — у вкладки нет сохраняемого состояния («Фокус»). */
        fun of(tab: Tab): Pane? = entries.firstOrNull { it.tab == tab && !it.archive }
    }
}

/** То, что вкладка получает снаружи. Скрытая вкладка держит те входы, с которыми ушла с экрана, — пока не вернётся. */
internal class PaneInputs(
    val data: PinData,
    val today: Long,
    val searchKey: Int,
    val assignments: Assignments.Index,
    val personToOpen: String?,
    val actions: Actions,
    val onPersonOpened: () -> Unit,
    val onOpenTasks: (String) -> Unit,
    val onFocus: () -> Unit,
)

/**
 * Вкладки помнят состояние, пока открыта другая (как на телефоне): каждая открытая хоть раз остаётся в композиции —
 * её запрос, фильтры, месяц и свёрнутость разделов никуда не деваются. Чтобы при каждой правке не пересчитывать все
 * вкладки сразу, скрытая получает те же входы, что были при уходе, и не пересчитывается вовсе; вернувшись на экран,
 * получает свежие данные.
 */
internal class PaneKeeper {
    private val last = HashMap<Pane, PaneInputs>()

    /** Для вкладки на экране — [fresh], для скрытой — то, что было при уходе с экрана; null — вкладку ещё не открывали. */
    fun inputs(pane: Pane, selected: Pane?, fresh: () -> PaneInputs): PaneInputs? {
        if (pane != selected) last[pane]?.let { return it }
        return fresh().also { last[pane] = it }
    }
}

/**
 * Скрытая вкладка: остаётся в композиции, но её не измеряют и не ставят на место — не рисуется и не ловит щелчки.
 * Снять с места мало, чтобы отнять фокус: непоставленный узел всё же берёт его по просьбе, поэтому внутри ничего
 * не должно быть пригодно для фокуса.
 */
internal val UNPLACED: Modifier = Modifier
    .focusProperties { canFocus = false }
    .layout { _, _ -> layout(0, 0) {} }

/**
 * Содержимое вкладки главного окна — под плашками. Действия с задачами — [actions]; настройки, приветствие и панели вкладок
 * те же, что были в теле окна. [onOpenTasks] — строка «Задачи» карточки человека открывает его список следующим слоем
 * окна списков: тот же человек, что уже верхний слой, вторым не кладётся. [archive] — во вкладке «Поиск» открыт архив.
 */
@Composable
private fun MainWindowPane(
    calendarJump: androidx.compose.runtime.MutableState<Long?>,
    store: PinStore,
    data: PinData?,
    today: Long,
    tab: Tab,
    archive: Boolean,
    searchKey: Int,
    onTab: (Tab) -> Unit,
    actions: Actions,
    assignments: Assignments.Index,
    personToOpen: String?,
    onPersonOpened: () -> Unit,
    onOpenTasks: (String) -> Unit,
    focusTimer: FocusTimer,
    onChoose: () -> Unit,
    onCreate: () -> Unit,
) {
    CompositionLocalProvider(LocalActions provides actions) {
        // Вкладки с данными — в композиции, пока открыты «Настройки»: иначе их состояние терялось бы, как раньше при
        // уходе на любую другую вкладку. Настройки рисуются поверх, все вкладки на это время сняты с места.
        val shown = data
        val panes = store.path != null && shown != null
        if (panes) {
            // Архив живёт во вкладке «Поиск»; ссылка из другой вкладки (план, привычка, человек) ведёт уже в неё, не в архив.
            val selected = if (tab == Tab.SEARCH && archive) Pane.ARCHIVE else Pane.of(tab)
            if (selected == null) {
                // «Фокус» своего состояния не держит: таймер перерисовывается каждые полсекунды.
                if (tab == Tab.FOCUS) Box(Modifier.fillMaxSize().wallpaper()) { FocusPane(shown, today, focusTimer) }
            } else {
                // Другой файл — вкладки с чистого листа: запрос и месяц прежнего файла новому ни к чему.
                key(store.path) {
                    val kept = remember { PaneKeeper() }
                    Pane.entries.forEach { pane ->
                        val inputs = kept.inputs(pane, selected) {
                            PaneInputs(shown, today, searchKey, assignments, personToOpen, actions, onPersonOpened, onOpenTasks) { onTab(Tab.FOCUS) }
                        } ?: return@forEach
                        key(pane) {
                            val panel = when {
                                pane != selected -> UNPLACED
                                pane == Pane.TODAY -> Modifier.fillMaxSize()
                                else -> Modifier.fillMaxSize().wallpaper()
                            }
                            CompositionLocalProvider(LocalPaneVisible provides (pane == selected)) {
                                Box(panel) { PaneBody(pane, inputs, store, calendarJump) }
                            }
                        }
                    }
                }
            }
        }
        when {
            tab == Tab.SETTINGS -> SettingsPane(
                store.path, onChoose = onChoose, onCreate = onCreate, modified = store.loaded?.modified,
                data = data, store = store, today = today, offlineSince = store.offlineSince,
            )
            store.path == null -> Welcome(onChoose = onChoose, onCreate = onCreate)
            // Копия на этом компьютере читается в фоне (на большом файле — секунды): говорят, что именно читается.
            !panes -> Centered(store.problem ?: if (store.readingCopy) tr("Читаю копию на этом компьютере…") else tr("Читаю файл…"))
        }
    }
}

@Composable
private fun PaneBody(pane: Pane, i: PaneInputs, store: PinStore, calendarJump: androidx.compose.runtime.MutableState<Long?>) {
    when (pane) {
        Pane.TODAY -> TodayPane(i.data, i.today)
        Pane.CALENDAR -> CalendarPane(i.data, i.today, calendarJump)
        Pane.PEOPLE -> PeoplePane(i.data, i.today, store, openId = i.personToOpen, onOpened = i.onPersonOpened, onOpenTasks = i.onOpenTasks, index = i.assignments)
        Pane.NOTES -> NotesPane(i.data.entries, i.data.people, i.data.journal, i.today, true,
            folderKey = remember(store.path) {
                val path = store.path.orEmpty()
                val profile = Portable.home?.storePath(path) ?: path
                "noteFolders." + java.util.UUID.nameUUIDFromBytes(profile.toByteArray())
            },
            save = remember(store, store.path) {
                val path = store.path
                val write: (com.sonnik.pin.data.NoteEdit) -> Unit = { edit ->
                    if (store.path == path) store.commit { Edits.saveNote(it, edit, System.currentTimeMillis()) }
                }
                write
            },
            back = { _, _ -> },
            chatTemplate = { onAdded ->
                val path = store.path
                androidx.compose.runtime.key(path) {
                    com.sonnik.pin.ui.ChatNotesButton(i.data.entries, i.data.journal, { notes ->
                        var added: Int? = null
                        store.commit { current ->
                            check(store.path == path)
                            val (data, count) = Edits.importChatNotes(current, notes, System.currentTimeMillis())
                            added = count
                            data
                        }
                        checkNotNull(added)
                    }, onAdded) { picked ->
                        { pickFile(tr("Выбрать ZIP с заметками"))?.let { file -> picked { file.inputStream() } } }
                    }
                }
            },
            files = { e ->
                var problem by remember { mutableStateOf<String?>(null) }
                if (Feature.ATTACHMENTS.on()) AttachmentsFields(e, i.data, pickFile = {
                    val dialog = FileDialog(null as java.awt.Frame?, tr("Приложить файл"), FileDialog.LOAD).apply { isVisible = true }
                    dialog.file?.let { File(dialog.directory, it) }
                }, onAttach = { id, name, bytes -> store.commit { Edits.addAttachment(it, id, name, bytes, System.currentTimeMillis()) } },
                    onRemoveAttachment = { id, aid -> store.commit { Edits.removeAttachment(it, id, aid, System.currentTimeMillis()) } },
                    onError = { problem = it })
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            })
        Pane.PLANS -> PlansPane(i.data, i.today, store)
        Pane.MOMENTS -> MomentsPane(i.data, i.today, store)
        Pane.STATS -> StatsPane(i.data, i.today, onFocus = i.onFocus)
        Pane.MATRIX -> MatrixPane(i.data, i.today, onImportant = { id, important -> i.data.byId[id]?.let { i.actions.setImportant(it, important) } })
        // Поиск из левой колонки — общий; архив — только выполненные и с фильтром по дате.
        Pane.SEARCH -> SearchPane(i.data, i.today, SearchState.ALL, 0)
        Pane.ARCHIVE -> SearchPane(i.data, i.today, SearchState.DONE, i.searchKey)
        Pane.HABITS -> HabitsPane(i.data, i.today, store)
    }
}

/** Лист человека: те же задачи, что в списке и в счётчике карточки, — досчитанные до сегодня: отставшая от переноса задача на листе с чистым списком своего повтора и сегодняшней датой. */
internal fun personSheet(data: PinData, personId: String, today: Long): Printout.Sheet? {
    val person = data.people.firstOrNull { it.id == personId } ?: return null
    return Printout.forPerson(person, Assignments.of(person, data.people, data.entries.map { Edits.rolled(it, today) }), today)
}

/**
 * Окна поверх главного окна: разбор перенесённых, окно списков задач и окна правки — у каждого окна правки своя задача
 * со своим недописанным. Окна правки пишут в файл через [store] и закрываются сами ([onEditors] — новый список открытых);
 * записи, которой в файле уже нет, — окно остаётся с разговором ([goneKey], [onGone]).
 */
@Composable
private fun MainWindowWindows(
    onMoved: (EntryEntity, EntryEntity) -> Unit,
    store: PinStore,
    data: PinData?,
    today: Long,
    actions: Actions,
    assignments: Assignments.Index,
    reviewing: Boolean,
    onReviewed: () -> Unit,
    listStack: List<String>,
    onListStack: (List<String>) -> Unit,
    editors: List<OpenEditor>,
    onEditors: (List<OpenEditor>) -> Unit,
    /** Лист задачи на печать: черновик, список, вложения и комментарии записи — с комментариями сперва спрашивают ([PrintChoice]). */
    print: (Draft, String?, List<Attachment>, List<TaskComment>) -> Unit,
    goneKey: Int?,
    onGone: (Int?) -> Unit,
    closeEditors: (Collection<Int>) -> Unit,
) {
    if (reviewing && data != null) {
        CompositionLocalProvider(LocalActions provides actions) {
            ReviewWindow(data, today, onClose = onReviewed)
        }
    }
    // Человека могли удалить, пока окно открыто (правка с другого устройства), — его список пропускается; когда закрыть
    // стало нечего, окно закрывается само и не возвращается, если запись вернётся.
    val shownLists = listStack.filter { layer ->
        EntryList.decode(layer) != null || data?.people?.any { it.id == layer.removePrefix(PERSON_LAYER) && !it.deleted } == true
    }
    if (shownLists.isNotEmpty() && data != null) {
        CompositionLocalProvider(LocalActions provides actions) {
            TaskListsWindow(data, shownLists, today, show = onListStack, index = assignments)
        }
    } else if (listStack.isNotEmpty() && data != null) {
        SideEffect { onListStack(emptyList()) }
    }
    // Окна правки — каждое своё, новое поверх прежних; закрыть верхнее — активным становится нижнее с его недописанным.
    editors.forEach { open ->
        val target = open.target
        if (data != null) {
            key(open.key) {
                CompositionLocalProvider(LocalActions provides actions) {
                    EditorWindow(
                        data = data,
                        target = target,
                        today = today,
                        onClose = { onEditors(editors - open) },
                        onSave = { draft ->
                            val now = System.currentTimeMillis()
                            // Записи уже нет (удалена на другом устройстве) — окно не закрывают: набранное ещё можно забрать.
                            val before = target.id?.let { store.loaded?.data?.byId?.get(it) }
                            val saved = store.commitEdit(target.id) {
                                if (target.id == null) Edits.create(it, draft, now).first else Edits.update(it, target.id, draft, currentDay(), now)
                            }
                            if (saved && before != null) {
                                val after = store.loaded?.data?.byId?.get(before.id)
                                if (after?.dueDay != null && after.entryStatus == com.sonnik.pin.engine.TaskStatus.OPEN &&
                                    (before.dueDay != after.dueDay || TaskEdits.isReschedule(before, after.dueDay, after.timeMinutes))) {
                                    onMoved(before, after)
                                }
                            }
                            if (saved) onEditors(editors - open) else onGone(open.key)
                        },
                        onSaveAndToggle = { draft, done ->
                            val now = System.currentTimeMillis()
                            val day = currentDay()
                            val saved = store.commitEdit(target.id) { current ->
                                val id = target.id ?: return@commitEdit current
                                Edits.saveAndToggle(current, id, draft, done, day, now)
                            }
                            if (saved) onEditors(editors - open) else onGone(open.key)
                        },
                        onDelete = { id -> store.commit { Edits.delete(it, id, System.currentTimeMillis()) }; onEditors(editors - open) },
                        onAttach = { id, name, bytes -> store.commit { Edits.addAttachment(it, id, name, bytes, System.currentTimeMillis()) } },
                        onRemoveAttachment = { id, aid -> store.commit { Edits.removeAttachment(it, id, aid, System.currentTimeMillis()) } },
                        onCreateList = { name -> store.commit { Edits.listIdFor(it, name, System.currentTimeMillis()).first } },
                        onPrint = { draft, list, attachments, comments -> print(draft, list, attachments, comments) },
                        onOpenPerson = { actions.openPerson(it) },
                        // Комментарии меняют запись сразу, минуя черновик окна: правка приходится по текущей записи в файле.
                        onAddComment = { text, item, of -> data.byId[target.id]?.let { actions.addComment(it, text, item, of) } },
                        onDeleteComment = { gone -> data.byId[target.id]?.let { actions.deleteComment(it, gone) } },
                    )
                }
            }
        }
    }
    // «Сохранить» по записи, которой в файле уже нет: правка не применена, окно остаётся открытым — текст можно скопировать.
    if (goneKey != null) {
        EditDialog(tr("Записи больше нет"), 230, onClose = { onGone(null) }) {
            DialogBody(
                buttons = {
                    PinTextButton(onClick = { onGone(null) }) { Text(tr("Оставить окно")) }
                    PinButton(onClick = { closeEditors(listOfNotNull(goneKey)); onGone(null) }) { Text(tr("Закрыть окно")) }
                },
            ) {
                Hint(tr("Этой записи нет в файле — её удалили на другом устройстве или она из прежнего файла. Изменения не сохранены. Скопируйте нужный текст, прежде чем закрыть окно."))
            }
        }
    }
}

/** Диалог «выбрать Pin.zip»: открывается в папке нынешнего файла, если он есть; выбор — в [store]. */
private fun chooseFile(window: ComposeWindow, store: PinStore) {
    val dialog = FileDialog(window, tr("Выберите Pin.zip"), FileDialog.LOAD).apply {
        file = "*.zip"
        setFilenameFilter { _, name -> name.endsWith(".zip", ignoreCase = true) }
        (store.path?.let(::File)?.parentFile ?: Portable.home?.data)?.let { directory = it.path }
        isVisible = true
    }
    val name = dialog.file ?: return
    store.choose(File(dialog.directory, name).path)
}

/** Как Google Диск называет свою папку на корне диска — по-русски и по-английски: это имена настоящих папок, их не переводят. */
private val DRIVE_FOLDERS = listOf("Мой диск", "My Drive")

/**
 * Где предлагать новый Pin.zip: папка Google Диска на любом из дисков ([roots] — как [File.listRoots]: Диск ставят
 * не только на G:), затем «Документы» и домашняя папка. Первый из тех, что есть на диске; ничего нет — null.
 */
internal fun newFileFolder(roots: Array<File>, home: File): File? =
    roots.asSequence().flatMap { root -> DRIVE_FOLDERS.asSequence().map { File(root, it) } }
        .plus(File(home, "Documents"))
        .plus(home)
        .firstOrNull { it.isDirectory }

/** Диалог «где хранить задачи»: новый Pin.zip. */
private fun createNewFile(window: ComposeWindow, store: PinStore) {
    // Лучше сразу в папку Google Диска: тогда этот же файл потом подключит телефон.
    val suggested = Portable.home?.data ?: newFileFolder(File.listRoots(), File(System.getProperty("user.home")))
    val dialog = FileDialog(window, tr("Где хранить задачи — новый Pin.zip"), FileDialog.SAVE).apply {
        file = "Pin.zip"
        suggested?.let { directory = it.path }
        isVisible = true
    }
    var name = dialog.file ?: return
    if (!name.endsWith(".zip", ignoreCase = true)) name += ".zip"
    val target = File(dialog.directory, name)
    // Windows у файла с таким именем спрашивает «Заменить?», но программа ничего не заменяет: файл с данными открывается,
    // каким он есть. Чтобы ответ «Заменить» не остался недоразумением, говорим прямо, что произошло.
    if (target.isFile && target.length() > 0L) {
        Notifier.show(tr("Файл уже существует"), tr("«{0}» уже есть — открываю его, ничего не стираю. Для нового файла выберите другое имя.", name))
    }
    store.create(target.path)
}

/** Открытое окно правки: [key] отличает друг от друга два окна новой задачи, [target] — что в нём правят. */
private class OpenEditor(val key: Int, val target: EditTarget)
