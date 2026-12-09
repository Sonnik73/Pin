package com.sonnik.pin.desktop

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.Printout
import com.sonnik.pin.data.revived
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.ui.PinIcons
import java.awt.FileDialog
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Tab(val title: String, val feature: Feature? = null) {
    TODAY("Сегодня"),
    CALENDAR("Календарь"),
    PEOPLE("Люди", Feature.PEOPLE),
    PLANS("Планы", Feature.PLANS),
    MOMENTS("Даты", Feature.MOMENTS),
    HABITS("Привычки", Feature.HABITS),
    STATS("Итоги", Feature.STATS),
    MATRIX("Матрица", Feature.MATRIX),
    FOCUS("Фокус", Feature.FOCUS),
    SEARCH("Поиск"),
    SETTINGS("Настройки"),
}

fun main(args: Array<String>) {
    // Одна копия Pin: повторный запуск показывает окно уже работающей и выходит.
    val instance = SingleInstance()
    if (!instance.acquire()) {
        if ("--tray" !in args) instance.requestShow()
        return
    }
    // Временные файлы локальной копии от прерванной записи больше не нужны — новая запись их не переиспользает.
    // Копия задач переехала из папки программы в свою: установщик обновления папку программы вычищает дочиста.
    LocalCopy.leaveProgramFolder()
    LocalCopy.cleanOrphanedTemp()
    runApp(args, instance)
}

private fun runApp(args: Array<String>, instance: SingleInstance) = application {
    val icon = remember {
        Thread.currentThread().contextClassLoader.getResourceAsStream("pin.png")?.use { stream ->
            javax.imageio.ImageIO.read(stream)?.let { BitmapPainter(it.toComposeImageBitmap()) }
        }
    }
    val trayState = rememberTrayState()
    // «--tray» — запуск вместе с Windows: сразу в трей, без окна.
    var visible by remember { mutableStateOf("--tray" !in args) }
    val windowState = rememberWindowState(width = 1180.dp, height = 860.dp)
    // Главное окно: разворачивают прямо из трея — свёрнутое окно не перерисовывается и на состояние само не отзовётся.
    var mainWindow by remember { mutableStateOf<ComposeWindow?>(null) }
    // Просьба показать окно: от второй копии Pin или из окна напоминаний.
    var showTick by remember { mutableIntStateOf(0) }

    /** Открыть главное окно: было в трее — показать, свёрнуто — развернуть, заслонено другими — поднять наверх. */
    fun openWindow() {
        visible = true
        showTick++
        mainWindow?.let(::bringToFront)
    }

    Alerts.onOpen = { openWindow() }
    LaunchedEffect(Unit) {
        var since = System.currentTimeMillis()
        while (true) {
            instance.showRequestedAfter(since)?.let {
                since = it
                openWindow()
            }
            delay(700)
        }
    }
    Notifier.tray = trayState
    if (icon != null) {
        Tray(
            icon = icon,
            state = trayState,
            tooltip = "Pin",
            onAction = { openWindow() },
            menu = {
                Item("Открыть Pin", onClick = { openWindow() })
                Item("Выход", onClick = { instance.release(); exitApplication() })
            },
        )
        // Java в Windows сообщает о «действии» значка только по двойному щелчку; одиночный щелчок виден лишь слушателю мыши,
        // которого Compose не открывает — слушаем сам значок Java.
        // Значок здесь один, только что добавленный; его подсказка ставится позже, поэтому не ищем его по имени.
        DisposableEffect(Unit) {
            val listener = trayClickListener { openWindow() }
            val icons = if (java.awt.SystemTray.isSupported()) java.awt.SystemTray.getSystemTray().trayIcons.toList() else emptyList()
            icons.forEach { it.addMouseListener(listener) }
            onDispose { icons.forEach { it.removeMouseListener(listener) } }
        }
    }
    Window(
        onCloseRequest = {
            if (TrayMode.onClose && icon != null) {
                // Закрытие окна — в трей: напоминания и фокус-таймер продолжают работать.
                visible = false
                if (!TrayMode.hinted) {
                    TrayMode.hinted = true
                    Notifier.show("Pin работает в трее", "Напоминания будут приходить. Выйти — правой кнопкой по значку Pin.")
                }
            } else {
                instance.release()
                exitApplication()
            }
        },
        title = "Pin",
        icon = icon,
        visible = visible,
        state = windowState,
    ) {
        SideEffect { mainWindow = window }
        // Окно только что показали из трея — поднять наверх и дать фокус, когда оно готово.
        LaunchedEffect(showTick) {
            if (showTick > 0) bringToFront(window)
        }
        PinTheme { App(window, visible = { visible }, onQuit = { instance.release(); exitApplication() }) }
    }
    AlertsWindow(icon)
}

/** Состояние окна после разворачивания: снять «свёрнуто», остальное — например, «на весь экран» — оставить. */
internal fun restoredState(extendedState: Int): Int = extendedState and java.awt.Frame.ICONIFIED.inv()

/** Щелчок левой кнопкой по значку в трее — открыть окно. Правая кнопка не тронута: она показывает меню значка. */
internal fun trayClickListener(open: () -> Unit): java.awt.event.MouseListener =
    object : java.awt.event.MouseAdapter() {
        override fun mouseClicked(e: java.awt.event.MouseEvent) {
            if (e.button == java.awt.event.MouseEvent.BUTTON1) open()
        }
    }

/**
 * Показать окно на первый план: развернуть свёрнутое, поднять наверх и дать фокус. Прямо через AWT, мимо состояния Compose:
 * свёрнутое окно не перерисовывается и на смену состояния может не отозваться.
 */
internal fun bringToFront(window: java.awt.Window) {
    if (window is java.awt.Frame) window.extendedState = restoredState(window.extendedState)
    window.toFront()
    window.requestFocus()
}

/** Уведомления Windows — через значок Pin в области уведомлений. */
object Notifier {
    var tray: TrayState? = null

    fun show(title: String, text: String) {
        val t = tray
        if (t != null) t.sendNotification(Notification(title, text, Notification.Type.Info)) else java.awt.Toolkit.getDefaultToolkit().beep()
    }
}

/** [visible] — открыто ли окно (false — Pin в трее); [onQuit] — выйти совсем, как через «Выход» в меню значка. */
@Composable
private fun App(window: ComposeWindow, visible: () -> Boolean, onQuit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val store = remember { PinStore(scope) }
    val zone = ZoneId.systemDefault()
    val focusTimer = remember {
        FocusTimer { taskId, minutes, startedAt ->
            store.commit { Edits.logFocus(it, taskId, minutes, startedAt, FocusTimer.dayOf(startedAt)) }
        }
    }
    // Кнопка окна напоминаний «Готово» / «Отметить».
    DisposableEffect(store) {
        Alerts.onDone = { a ->
            a.taskId?.let { id ->
                val now = System.currentTimeMillis()
                val day = currentDay()
                store.commit { if (a.kind == Alert.Kind.HABIT) Edits.toggleHabit(it, id, day, day, now) else Edits.setDone(it, id, true, day, now) }
            }
        }
        onDispose {
            Alerts.onDone = null
        }
    }
    // Напоминания о задачах, привычках и утренняя сводка — уведомлениями Windows.
    LaunchedEffect(Unit) {
        while (true) {
            var wakeAt: Long? = null
            val data = store.loaded?.data
            if (data != null) {
                val now = System.currentTimeMillis()
                // check() и nextAt() читают и пишут реестр — не на UI-потоке, чтобы окно не подмерзало.
                val alerts = withContext(Dispatchers.IO) { DesktopReminders.check(data, currentDay(), now, zone, DesktopPrefs.boundaryMinutes) }.take(6)
                // Настойчивые — своё окно, пока не нажмёшь; иначе — обычные уведомления Windows.
                if (DesktopReminders.sticky) Alerts.push(alerts) else alerts.forEach { Notifier.show(it.title, it.text) }
                Alerts.push(Alerts.dueSnoozed(now))
                // Задачу отметили в окне Pin или на телефоне — её карточка больше не нужна.
                Alerts.items.removeAll { a ->
                    a.kind == Alert.Kind.TASK && a.taskId != null &&
                        data.byId[a.taskId].let { it == null || it.deleted || it.entryStatus != com.sonnik.pin.engine.TaskStatus.OPEN }
                }
                // Спим до ближайшего события (задача, привычка, сводка, граница дня, отложенная карточка),
                // но просыпаемся хотя бы раз в 5 минут — данные могли прийти с телефона или правкой в окне.
                wakeAt = listOfNotNull(
                    withContext(Dispatchers.IO) { DesktopReminders.nextAt(data, currentDay(), now, zone, DesktopPrefs.boundaryMinutes) },
                    Alerts.nextSnoozeAt(now),
                ).minOrNull()
            }
            val wake = wakeAt ?: (System.currentTimeMillis() + 30_000)
            delay((wake - System.currentTimeMillis()).coerceIn(1_000, 5 * 60_000))
        }
    }
    // Обновление, запущенное в прошлый раз: чем кончилось — уведомлением, напоминания — обратно на экран; после неудачи
    // версия снова предлагается кнопкой.
    LaunchedEffect(Unit) {
        val (report, alerts) = withContext(Dispatchers.IO) { Updater.takeReport() to Updater.takeAlerts() }
        Alerts.putBack(alerts)
        if (report != null) {
            Notifier.show(report.title, report.text)
            if (!report.ok && UpdateCheck.enabled) withContext(Dispatchers.IO) { UpdateCheck.check(force = true) }
        }
    }
    // Новая версия на GitHub: сама спрашивает не чаще раза в 6 часов; в остальное время раз в минуту смотрит,
    // не принёс ли соседний компьютер установщик в общую папку.
    LaunchedEffect(Unit) {
        while (true) {
            withContext(Dispatchers.IO) { UpdateCheck.check(lanFolder = UpdatePrefs.folder(store.path)) }?.let {
                Notifier.show(
                    "Вышла Pin ${it.version.removePrefix("v")}",
                    if (Updater.canInstall) "Обновление приготовится само — кнопка вверху окна." else "Скачать можно в программе: плашка вверху окна.",
                )
            }
            delay(60_000)
        }
    }
    // Конец фазы фокуса — уведомление Windows, даже если окно свёрнуто.
    LaunchedEffect(Unit) {
        while (true) {
            focusTimer.tick()?.let { Notifier.show("Pin — фокус", it) }
            delay(1_000)
        }
    }
    // Само окно с вкладками и окнами правки — отдельно: так его открывают в настоящем окне на пробных данных.
    PinMainWindow(window, store, scope, focusTimer, visible, onQuit)
}

/** Какой сегодня логический день — по границе дня из настроек; берётся заново при каждом обращении. */
private fun currentDay(): Long = DesktopPrefs.logicalDay().today()

/**
 * Главное окно: панели вкладок и всё, что открывается поверх них, — окна правки, список задач человека, разбор перенесённых.
 * Отдельно от служебной части ([App]: значок в трее, напоминания, обновление) — так его можно открыть в настоящем окне
 * на пробных данных и пройти как пользователь.
 */
@Composable
internal fun PinMainWindow(
    window: ComposeWindow,
    store: PinStore,
    scope: CoroutineScope,
    focusTimer: FocusTimer,
    visible: () -> Boolean,
    onQuit: () -> Unit,
) {
    var tab by remember { mutableStateOf(Tab.TODAY) }
    var today by remember { mutableLongStateOf(currentDay()) }
    // Задачи всех людей — одним проходом по записям на смену данных (сам проход — при первом обращении): счётчики строк
    // «Люди», карточка и окно списка берут из него готовое, а не перечитывают записи каждый сам.
    val assignments = remember(store.loaded?.data, today) {
        val d = store.loaded?.data
        Assignments.index(d?.people ?: emptyList(), d?.entries ?: emptyList(), today)
    }
    /** Окна правки, снизу вверх; пусто — закрыты. У каждого своя задача со своим недописанным: второе окно не заменяет первое. */
    var editors by remember { mutableStateOf<List<OpenEditor>>(emptyList()) }
    var editorKey by remember { mutableIntStateOf(0) }
    var reviewing by remember { mutableStateOf(false) }
    /** Человек, чью карточку открывают с другого экрана (метка «👤» у задачи): «Люди» → его окно. */
    var personToOpen by remember { mutableStateOf<String?>(null) }
    /** Какие списки задач открыты окном (TaskListsWindow), снизу вверх: задачи человека из карточки (строка «Задачи»), тег или список
     * из строки задачи; метка человека, тег или список в строке окна ведёт другим списком здесь же; пусто — окно закрыто. */
    var listStack by remember { mutableStateOf(listOf<String>()) }
    var searchState by remember { mutableStateOf(SearchState.ALL) }
    var searchKey by remember { mutableIntStateOf(0) }

    // Новый логический день — без перезапуска программы.
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            today = currentDay()
        }
    }
    // Сменили границу дня в настройках — «сегодня» пересчитывается сразу.
    LaunchedEffect(DesktopPrefs.boundaryMinutes) {
        today = currentDay()
    }
    // Файл на Google Диске меняется, когда телефон синхронизируется: перечитываем при каждом изменении.
    LaunchedEffect(Unit) { store.watch() }

    /** Поставить готовое обновление: напоминания — с собой, программа закроется и откроется уже новой. */
    fun installUpdate(ready: UpdateFiles.Installer, inTray: Boolean) {
        scope.launch {
            Notifier.show("Обновляю Pin", "Ставлю версию ${ready.version.removePrefix("v")} — программа на полминуты закроется и откроется снова.")
            if (Updater.install(ready, inTray)) onQuit()
        }
    }

    // Новая версия найдена — установщик достаём сразу и в фоне (свой, из общей папки, из интернета); установщик готов —
    // в спокойный момент (окно в трее, ничего не правится, все правки записаны) обновляемся сами. Всё одним циклом по таймеру,
    // а не реакцией на состояние: окно в трее не перерисовывается, и реакция ждала бы, пока его откроют.
    LaunchedEffect(Unit) {
        /** Спокойный момент — [canAutoUpdate]; набранная строка быстрого добавления — тоже начатая работа. */
        fun quiet() = canAutoUpdate(visible(), store.unsaved, editors.isNotEmpty(), reviewing, focusTimer.state != null, typing = QuickAddLine.text.value.isNotBlank())

        /** «Ставить самому» включено, и эту версию ещё не пробовали поставить безуспешно. */
        fun wanted(installer: UpdateFiles.Installer) = UpdatePrefs.auto && !UpdatePrefs.failedFor(installer.version)
        var quietSince = 0L
        while (true) {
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
                    installUpdate(ready, inTray = true)
                    break
                }
            } else {
                quietSince = 0L
            }
            delay(1_000)
        }
    }

    fun choose() {
        val dialog = FileDialog(window, "Выберите Pin.zip", FileDialog.LOAD).apply {
            file = "*.zip"
            setFilenameFilter { _, name -> name.endsWith(".zip", ignoreCase = true) }
            store.path?.let(::File)?.parentFile?.let { directory = it.path }
            isVisible = true
        }
        val name = dialog.file ?: return
        store.choose(File(dialog.directory, name).path)
    }

    /** Открыть окно правки поверх остальных. Эта задача уже открыта — ничего не происходит. */
    fun openEditor(target: EditTarget) {
        if (target.id != null && editors.any { it.target.id == target.id }) return
        editors = editors + OpenEditor(editorKey++, target)
    }

    fun createNew() {
        // Лучше сразу в папку Google Диска: тогда этот же файл потом подключит телефон.
        val home = File(System.getProperty("user.home"))
        val suggested = listOf(File("G:\\Мой диск"), File("G:\\My Drive"), File(home, "Documents"), home).firstOrNull { it.isDirectory }
        val dialog = FileDialog(window, "Где хранить задачи — новый Pin.zip", FileDialog.SAVE).apply {
            file = "Pin.zip"
            suggested?.let { directory = it.path }
            isVisible = true
        }
        var name = dialog.file ?: return
        if (!name.endsWith(".zip", ignoreCase = true)) name += ".zip"
        store.create(File(dialog.directory, name).path)
    }

    /** Лист задачи — на принтер. */
    fun printSheet(draft: Draft, listName: String?, attachments: List<Attachment>) = TaskPrinter.print(Printout.of(draft, listName, attachments, today))

    val actions = remember(store) {
        Actions(
            toggle = { e, done -> store.commit { Edits.setDone(it, e.id, done, currentDay(), System.currentTimeMillis()) } },
            open = { e ->
                // Задачи — в окне правки; остальное — на своей вкладке, как на телефоне.
                when (e.entryType) {
                    EntryType.ONE_TIME, EntryType.RECURRING -> openEditor(EditTarget(e.id, e.dueDay ?: currentDay()))
                    EntryType.PLAN -> tab = Tab.PLANS
                    EntryType.MOMENT -> tab = Tab.MOMENTS
                    EntryType.HABIT -> tab = Tab.HABITS
                    EntryType.BIRTHDAY, EntryType.GIFT -> tab = Tab.PEOPLE
                    EntryType.HOLIDAY -> tab = Tab.CALENDAR
                }
            },
            add = { day -> openEditor(EditTarget(null, day)) },
            quickAdd = { draft -> store.commit { Edits.quickAdd(it, draft, System.currentTimeMillis()).first } },
            reschedule = { e, day -> store.commit { Edits.reschedule(it, e.id, day, System.currentTimeMillis()) } },
            toPlans = { e -> store.commit { Edits.moveToPlans(it, e.id, System.currentTimeMillis()) } },
            skip = { e -> store.commit { Edits.skipOccurrence(it, e.id, currentDay(), System.currentTimeMillis()) } },
            fail = { e -> store.commit { Edits.fail(it, e.id, currentDay(), System.currentTimeMillis()) } },
            delete = { e -> store.commit { Edits.delete(it, e.id, System.currentTimeMillis()) } },
            setBody = { e, body -> store.commit { Edits.setBody(it, e.id, body, currentDay(), System.currentTimeMillis()) } },
            toggleHabit = { id, day -> store.commit { Edits.toggleHabit(it, id, day, currentDay(), System.currentTimeMillis()) } },
            review = { reviewing = true },
            search = { state -> searchState = state; searchKey++; tab = Tab.SEARCH },
            focus = { e -> focusTimer.start(e.id); tab = Tab.FOCUS },
            print = { e ->
                // Лист — по черновику, с которым открывалась бы правка: отставшая от переноса задача на сегодняшнем повторе.
                store.loaded?.data?.let { d -> printSheet(Edits.draftOf(e, today), d.listsById[e.listId]?.name, Attachments.parse(e.attachments)) }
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
            printPerson = { id ->
                // Лист — по данным на момент нажатия: что ушло на принтер, то и на бумаге. Те же задачи, что в списке
                // и в счётчике карточки, — с переносом отставших от ночного переноса.
                store.loaded?.data?.let { d ->
                    d.people.firstOrNull { it.id == id }?.let { p -> TaskPrinter.print(Printout.forPerson(p, Assignments.of(p, d.people, d.entries.map { it.revived(today) }), today)) }
                }
            },
        )
    }

    Row(Modifier.fillMaxSize()) {
        NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
            Spacer(Modifier.padding(top = 12.dp))
            Text("📌", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.padding(top = 12.dp))
            Tab.entries.filter { it.feature?.on() != false }.forEach { t ->
                if (t == Tab.SETTINGS) Spacer(Modifier.weight(1f))
                NavigationRailItem(
                    selected = tab == t,
                    onClick = { tab = t },
                    icon = {
                        Icon(
                            when (t) {
                                Tab.TODAY -> Icons.Default.Home
                                Tab.CALENDAR -> Icons.Default.DateRange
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
                            null,
                        )
                    },
                    label = { Text(t.title) },
                )
            }
            // Правки ещё не легли в файл (Google Диск держит его) — тихая отметка вместо плашки.
            if (store.offline) {
                Text("● нет связи\nс файлом", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, textAlign = TextAlign.Center)
                Spacer(Modifier.padding(top = 4.dp))
            }
            if (store.unsaved) {
                Text("● не\nсохранено", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.padding(bottom = 12.dp))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            store.problem?.let { ProblemBanner(it, onRetry = store::reload, onDismiss = store::dismissProblem) }
            UpdateCheck.available?.let { release ->
                UpdateBanner(
                    state = updateBannerState(release),
                    pageUrl = release.pageUrl,
                    // Кликнули в открытом окне — программа вернётся с окном; само ставит только из трея и туда же возвращает.
                    onInstall = { Updater.installer?.let { installUpdate(it, inTray = !visible()) } },
                    onRetry = { Updater.retry(store.path) },
                    onStop = { Updater.stop("Загрузку остановили.") },
                    onDownload = { openUrl(UpdateCheck.msiUrl ?: release.pageUrl) },
                    onSkip = {
                        UpdateCheck.skip()
                        Updater.forget(release.version)
                    },
                )
            }
            val data = store.loaded?.data
            Box(Modifier.weight(1f).fillMaxWidth()) {
                CompositionLocalProvider(LocalActions provides actions) {
                    when {
                        tab == Tab.SETTINGS -> SettingsPane(
                            store.path, onChoose = ::choose, onCreate = ::createNew, modified = store.loaded?.modified,
                            data = data, store = store, today = today, offlineSince = store.offlineSince,
                        )
                        store.path == null -> Welcome(onChoose = ::choose, onCreate = ::createNew)
                        data == null -> Centered(store.problem ?: "Читаю файл…")
                        tab == Tab.TODAY -> TodayPane(data, today)
                        tab == Tab.CALENDAR -> CalendarPane(data, today)
                        tab == Tab.PLANS -> PlansPane(data, today, store)
                        tab == Tab.MOMENTS -> MomentsPane(data, today, store)
                        tab == Tab.SEARCH -> SearchPane(data, today, searchState, searchKey)
                        tab == Tab.STATS -> StatsPane(data, today, onFocus = { tab = Tab.FOCUS })
                        tab == Tab.MATRIX -> MatrixPane(data, today, onImportant = { id, important -> data.byId[id]?.let { actions.setImportant(it, important) } })
                        tab == Tab.FOCUS -> FocusPane(data, today, focusTimer)
                        tab == Tab.HABITS -> HabitsPane(data, today, store)
                        // Карточка уже открыта и просят другого человека — его список ложится следующим слоем того же окна;
                        // этот человек уже верхний слой — ничего не меняется.
                        else -> PeoplePane(data, today, store, openId = personToOpen, onOpened = { personToOpen = null }, onOpenTasks = { id -> val code = PERSON_LAYER + id; listStack = if (listStack.lastOrNull() == code) listStack else listStack + code }, index = assignments)
                    }
                }
            }
        }
    }

    if (reviewing && store.loaded?.data != null) {
        CompositionLocalProvider(LocalActions provides actions) {
            ReviewWindow(store.loaded!!.data!!, today, onClose = { reviewing = false })
        }
    }

    val data = store.loaded?.data
    // Человека могли удалить, пока окно открыто (правка с другого устройства), — его список пропускается; когда закрыть
    // стало нечего, окно закрывается само и не возвращается, если запись вернётся.
    val shownLists = listStack.filter { layer ->
        EntryList.decode(layer) != null || data?.people?.any { it.id == layer.removePrefix(PERSON_LAYER) && !it.deleted } == true
    }
    if (shownLists.isNotEmpty() && data != null) {
        CompositionLocalProvider(LocalActions provides actions) {
            TaskListsWindow(data, shownLists, today, show = { listStack = it }, index = assignments)
        }
    } else if (listStack.isNotEmpty() && data != null) {
        SideEffect { listStack = emptyList() }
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
                        onClose = { editors = editors - open },
                        onSave = { draft ->
                            val now = System.currentTimeMillis()
                            store.commit {
                                if (target.id == null) Edits.create(it, draft, now).first else Edits.update(it, target.id, draft, currentDay(), now)
                            }
                            editors = editors - open
                        },
                        onSaveAndToggle = { draft, done ->
                            val now = System.currentTimeMillis()
                            val day = currentDay()
                            store.commit { current ->
                                val id = target.id ?: return@commit current
                                Edits.saveAndToggle(current, id, draft, done, day, now)
                            }
                            editors = editors - open
                        },
                        onDelete = { id -> store.commit { Edits.delete(it, id, System.currentTimeMillis()) }; editors = editors - open },
                        onAttach = { id, name, bytes -> store.commit { Edits.addAttachment(it, id, name, bytes, System.currentTimeMillis()) } },
                        onRemoveAttachment = { id, aid -> store.commit { Edits.removeAttachment(it, id, aid, System.currentTimeMillis()) } },
                        onCreateList = { name -> store.commit { Edits.listIdFor(it, name, System.currentTimeMillis()).first } },
                        onPrint = { draft, list, attachments -> printSheet(draft, list, attachments) },
                        onOpenPerson = { actions.openPerson(it) },
                    )
                }
            }
        }
    }
}

/** Открытое окно правки: [key] отличает друг от друга два окна новой задачи, [target] — что в нём правят. */
private class OpenEditor(val key: Int, val target: EditTarget)

/** Что показать в плашке «Вышла новая версия» и какие кнопки дать — снимок состояния обновления на этот момент. */
internal data class UpdateBannerState(
    val version: String,
    /** Размер установщика в байтах, если GitHub его назвал. */
    val bytes: Long? = null,
    /** Программа установлена и умеет ставить обновление сама; иначе — только ссылка на установщик. */
    val installed: Boolean = true,
    val installing: Boolean = false,
    /** Установщик скачан и сверен; откуда он — в значении. */
    val ready: UpdateSource? = null,
    /** Не удалось достать установщик — чем именно. */
    val failure: String? = null,
    /** Установщик на месте, но установка сама не пошла. */
    val installFailed: Boolean = false,
    /** Скачано байт на этот момент; null — сейчас не качаем. */
    val received: Long? = null,
    /** Эту версию уже пробовали поставить самой — и не вышло. */
    val failedBefore: Boolean = false,
    /** Ставить самому в спокойный момент. */
    val auto: Boolean = true,
    /** Папка, где лежит установщик, — для случая, когда ставить приходится руками. */
    val folder: String = "",
) {
    val downloading: Boolean get() = received != null
}

internal fun updateBannerState(release: ReleaseInfo): UpdateBannerState = UpdateBannerState(
    version = release.version.removePrefix("v"),
    bytes = release.apkBytes,
    installed = Updater.canInstall,
    installing = Updater.installing,
    ready = Updater.installer?.takeIf { it.version == release.version }?.source,
    failure = Updater.failure,
    installFailed = Updater.installFailed,
    received = Updater.received,
    failedBefore = UpdatePrefs.failedFor(release.version),
    auto = UpdatePrefs.auto,
    folder = Updater.dir().path,
)

/** Текст плашки: что происходит с обновлением и что от человека нужно. */
internal fun updateBannerText(s: UpdateBannerState): String {
    val version = s.version
    val size = s.bytes?.let(Updates::size)
    return when {
        !s.installed -> "Вышла Pin $version" + (size?.let { " · $it" } ?: "") + ". Скачайте установщик и запустите — он заменит эту версию, задачи останутся."
        s.installing -> "Ставлю Pin $version: программа сейчас закроется и откроется уже новой."
        s.installFailed -> "Не удалось запустить установку — Windows не дал выполнить сценарий. Закройте Pin и запустите установщик из папки ${s.folder}."
        s.ready != null ->
            "Обновление до Pin $version готово" + (if (s.ready == UpdateSource.SHARED_FOLDER) " — установщик взял из общей папки" else "") + "." + when {
                s.failedBefore -> " Само не поставилось — обновите кнопкой «Обновить»."
                s.auto -> " Поставлю само, как только вы отойдёте: окно в трее и все правки записаны."
                else -> " «Обновить» закроет программу и откроет её уже новой."
            }
        s.failure != null -> "${s.failure}. " + (size?.let { "Проверьте интернет (нужно $it)" } ?: "Попробуйте ещё раз") + " или скачайте вручную."
        s.received != null ->
            "Скачиваю Pin $version — " + (s.bytes?.let { total -> "${Updates.size(s.received)} из ${Updates.size(total)}" } ?: Updates.size(s.received)) + "…"
        else -> "Готовлю обновление до Pin $version…"
    }
}

/**
 * Плашка «Вышла новая версия». У установленной программы установщик достаётся сам (свой → общая папка → интернет) и «Обновить»
 * закрывает Pin и откроет её уже новой; у запуска из сборки — ссылка на установщик. Версию можно пропустить.
 */
@Composable
internal fun UpdateBanner(
    state: UpdateBannerState,
    pageUrl: String,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                updateBannerText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            when {
                !state.installed -> Button(onClick = onDownload) { Text("Скачать") }
                state.installing -> {}
                state.installFailed -> Button(onClick = { Updater.openFolder() }) { Text("Папка с установщиком") }
                state.ready != null -> Button(onClick = onInstall) { Text("Обновить") }
                state.failure != null -> Button(onClick = onRetry) { Text("Ещё раз") }
                state.downloading -> TextButton(onClick = onStop) { Text("Остановить") }
            }
            TextButton(onClick = { openUrl(pageUrl) }) { Text("Что нового") }
            TextButton(onClick = onSkip) { Text("Пропустить") }
        }
    }
}

internal fun openUrl(url: String?) {
    if (url == null) return
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(url)) }
}

/** Плашка о беде с файлом: появляется, только если беда не проходит сама; закрывается крестиком. */
@Composable
private fun ProblemBanner(text: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            TextButton(onClick = onRetry) { Text("Повторить") }
            IconButton(onClick = onDismiss) { Text("✕", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}

@Composable
internal fun Welcome(onChoose: () -> Unit, onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 600.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Pin на компьютере", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Задачи хранятся в одном файле Pin.zip. Его можно завести прямо здесь или взять тот, что уже ведёт телефон.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Начать с чистого листа", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Программа создаст пустой Pin.zip — телефон не нужен. Если положить файл в папку Google Диска " +
                            "(«Google Диск для компьютера», обычно диск G:), позже его можно подключить на телефоне: " +
                            "Настройки → «Google Диск — файлом» → «Подключить существующий файл» — задачи сольются.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onCreate) { Text("Создать новый Pin.zip…") }
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Уже есть задачи на телефоне", style = MaterialTheme.typography.titleMedium)
                    Step("1", "На телефоне: Pin → Настройки → «Google Диск — файлом» → «Создать файл на Диске».")
                    Step("2", "На компьютере установите «Google Диск для компьютера» — диск появится в проводнике.")
                    Step("3", "Выберите этот Pin.zip в папке Диска. Программа запомнит файл.")
                    OutlinedButton(onClick = onChoose) { Text("Открыть Pin.zip…") }
                }
            }
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(28.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(n, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
