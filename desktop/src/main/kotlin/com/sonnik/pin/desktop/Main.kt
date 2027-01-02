package com.sonnik.pin.desktop

import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.LocalWindowExceptionHandlerFactory
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowExceptionHandler
import androidx.compose.ui.window.WindowExceptionHandlerFactory
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.tr
import java.awt.GraphicsEnvironment
import java.time.ZoneId
import java.util.TimeZone
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Tab(val feature: Feature? = null) {
    TODAY(Feature.TODAY),
    CALENDAR(Feature.CALENDAR),
    PEOPLE(Feature.PEOPLE),
    PLANS(Feature.PLANS),
    NOTES(Feature.NOTES),
    MOMENTS(Feature.MOMENTS),
    HABITS(Feature.HABITS),
    STATS(Feature.STATS),
    MATRIX(Feature.MATRIX),
    FOCUS(Feature.FOCUS),
    SEARCH(Feature.SEARCH),
    SETTINGS;

    /** Название вкладки — геттер, а не параметр конструктора: язык меняется при работающей программе. */
    val title: String get() = when (this) {
        TODAY -> tr("Сегодня")
        CALENDAR -> tr("Календарь")
        PEOPLE -> tr("Люди")
        NOTES -> tr("Заметки")
        PLANS -> tr("Планы")
        MOMENTS -> tr("Даты")
        HABITS -> tr("Привычки")
        STATS -> tr("Итоги")
        MATRIX -> tr("Матрица")
        FOCUS -> tr("Фокус")
        SEARCH -> tr("Поиск")
        SETTINGS -> tr("Настройки")
    }
}

/** Сколько вторая копия ждёт квитанции первой, прежде чем работать самой. */
internal const val ANSWER_WAIT_MS = 5_000L

/** Сколько «Выход» ждёт окончания записи файла. */
internal const val QUIT_WAIT_MS = 10_000L

private fun portableError(message: String, detail: String? = null) {
    javax.swing.JOptionPane.showMessageDialog(null, listOfNotNull(message, detail).joinToString("\n"),
        "Pin Portable", javax.swing.JOptionPane.ERROR_MESSAGE)
}

fun main(args: Array<String>) {
    // Установленный Pin должен представиться Windows до создания первого окна или значка в трее.
    if (!Portable.enabled && !System.getProperty("jpackage.app-path").isNullOrBlank()) setWindowsAppId()
    if (Portable.enabled) {
        try {
            Portable.home?.let {
                it.prepare()
                System.setProperty("skiko.data.path", it.data.resolve("skiko").path)
            }
        } catch (failure: Exception) {
            portableError(tr("Не удаётся открыть папку data. Распакуйте Pin Portable в папку с правом записи."), failure.message)
            return
        }
    }
    // Момент запуска: просьбы, пришедшие раньше, — устаревший файл от прошлого запуска, их не читают.
    val bootAt = System.currentTimeMillis()
    // Одна копия Pin: повторный запуск показывает окно уже работающей и выходит.
    val instance = SingleInstance()
    var first = instance.acquire()
    if (!first) {
        val inTray = "--tray" in args
        // Первая не ответит (замок держит не Pin или она повисла) — молчание вышло бы в «щёлкнул по ярлыку — ничего не происходит»:
        // тогда работаем сами, пусть и без замка.
        if (inTray) instance.ping() else instance.requestShow()
        first = !instance.answered(ANSWER_WAIT_MS)
        if (!first) return
        if (Portable.enabled) {
            portableError(tr("Папка data занята. Закройте другие копии Pin Portable и повторите запуск."))
            return
        }
    }
    Appearance.applyLanguage()
    // Временные файлы локальной копии от прерванной записи больше не нужны — новая запись их не переиспользует.
    // Копия задач переехала из папки программы в свою: установщик обновления папку программы вычищает дочиста.
    LocalCopy.leaveProgramFolder()
    LocalCopy.cleanOrphanedTemp()
    // Пароль общего файла читается полсекунды (защита учётной записи Windows) — начать чтение в фоне, до первого сохранения.
    if (DesktopPrefs.path != null) SharedFilePassword.preload()
    // Загружаем Skia и готовим вызовы DWM одновременно с запуском Compose.
    // Дескриптор и сама рамка остаются в потоке окна.
    kotlin.concurrent.thread(isDaemon = true, name = "pin-window-resources") {
        appIcon.value
        if (System.getProperty("os.name").startsWith("Windows")) NativeFrame.available
    }
    runApp(args, instance, bootAt)
}

// Первое обращение — после выбора каталога Skia для Portable и проверки второй копии.
private val appIcon = lazy {
    Thread.currentThread().contextClassLoader.getResourceAsStream("pin.png")?.use {
        org.jetbrains.skia.Image.makeFromEncoded(it.readBytes()).toComposeImageBitmap()
    }
}

@OptIn(ExperimentalComposeUiApi::class)
private fun runApp(args: Array<String>, instance: SingleInstance, bootAt: Long) = application {
    val icon = remember { appIcon.value?.let { BitmapPainter(it) } }
    val trayState = rememberTrayState()
    // «--tray» — запуск вместе с Windows: сразу в трей, без окна.
    var visible by remember { mutableStateOf("--tray" !in args) }
    val scope = rememberCoroutineScope()
    val store = remember { PinStore(scope, zoneNow = ::systemZone) }
    // Размер и положение — как оставили в прошлый раз, но не выше рабочей области экрана: иначе на ноутбуке 1366×768
    // или при масштабе 150 % окно выходило низом за экран.
    val place = remember { openingPlace(DesktopPrefs.window, screens()) }
    val windowState = rememberWindowState(position = WindowPosition(place.x.dp, place.y.dp), size = DpSize(place.width.dp, place.height.dp))
    var quitting by remember { mutableStateOf(false) }
    // «Выход» спрашивает, что будет потеряно; что не сохранено, знает главное окно — оно задаёт [QuitAsk.probe].
    val quitAsk = remember { QuitAsk() }

    /** Выйти сейчас: сначала хранилищу дают закончить запись — правка, сделанная за секунду до выхода, не теряется, а общий файл не остаётся наполовину переписанным. */
    fun quitNow() {
        if (quitting) return
        quitting = true
        scope.launch {
            store.drain(QUIT_WAIT_MS)
            instance.release()
            exitApplication()
        }
    }

    // Главное окно: разворачивают прямо из трея — свёрнутое окно не перерисовывается и на состояние само не отзовётся.
    var mainWindow by remember { mutableStateOf<ComposeWindow?>(null) }
    // Просьба показать окно: от второй копии Pin или из окна напоминаний.
    var showTick by remember { mutableIntStateOf(0) }

    /** Открыть главное окно: было в трей — показать, свёрнуто — развернуть, заслонено другими — поднять наверх. */
    fun openWindow() {
        visible = true
        showTick++
        mainWindow?.let(::bringToFront)
    }

    /**
     * Выйти: есть что терять (набранное в окне правки, строка быстрого добавления…) — спрашивают в главном окне, и его
     * показывают: могло быть в трее. Терять нечего — сразу. Выход после установки обновления идёт минуя вопрос ([quitNow]):
     * обновление уже подтверждено и ставится, только когда ничего не открыто.
     */
    fun quit() {
        if (quitting) return
        if (quitAsk.ask()) openWindow() else quitNow()
    }
    quitAsk.onAnswer = { if (it) quitNow() }

    Alerts.onOpen = { openWindow() }
    LaunchedEffect(Unit) {
        var since = bootAt
        looping(pauseMs = 700) {
            // Вторая копия в трее спрашивает, жива ли эта: ответ — забрать вопрос. Окно она не просит.
            instance.takePing(since)
            instance.takeShowRequest(since)?.let {
                since = it
                openWindow()
            }
        }
    }
    Notifier.tray = trayState
    if (icon != null) {
        Tray(
            icon = icon,
            state = trayState,
            tooltip = if (Portable.enabled) "Pin Portable" else "Pin",
            onAction = { openWindow() },
            menu = {
                // Меню значка живёт в своей композиции, вне «темы» главного окна: ключ — язык, иначе после его смены в настройках
                // пункты оставались бы на прежнем, пока значок не пересоздадут.
                key(Appearance.language) {
                    Item(tr("Открыть Pin"), onClick = { openWindow() })
                    Item(tr("Выход"), onClick = { quit() })
                }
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
    // «На весь экран» — после показа: сначала окно встаёт на запомненное место обычным размером, потом разворачивается.
    LaunchedEffect(Unit) {
        if (place.maximized) windowState.placement = WindowPlacement.Maximized
    }
    val help = remember { WindowHelp() }
    CompositionLocalProvider(
        LocalMainHelp provides help,
        // Без своего обработчика ошибка в окне уходит в никуда (в установленной программе нет консоли). Здесь ошибка
        // хотя бы видна — и окно продолжает работать.
        LocalWindowExceptionHandlerFactory provides WindowExceptionHandlerFactory { _ ->
            WindowExceptionHandler { e -> showFailure(tr("окно программы"), e) }
        },
    ) {
        Window(
            onPreviewKeyEvent = help::onKey,
            onCloseRequest = {
                if (TrayMode.onClose && icon != null) {
                    // Закрытие окна — в трей: напоминания и фокус-таймер продолжают работать.
                    visible = false
                    if (!TrayMode.hinted) {
                        TrayMode.hinted = true
                        Notifier.show(tr("Pin работает в трее"), tr("Напоминания будут приходить. Выйти — правой кнопкой по значку Pin."))
                    }
                } else {
                    quit()
                }
            },
            title = if (Portable.enabled) "Pin Portable" else "Pin",
            icon = icon,
            visible = visible,
            state = windowState,
        ) {
            SideEffect { mainWindow = window }
            // Окно только что показали из трея — поднять наверх и дать фокус, когда оно готово.
            LaunchedEffect(showTick) {
                if (showTick > 0) bringToFront(window)
            }
            DarkTitleBar()
            PinTheme(active = visible && !windowState.isMinimized) {
                App(
                    window,
                    store,
                    place,
                    visible = { visible },
                    minimized = { windowState.isMinimized },
                    // Сюда приходит выход после установки обновления — без вопроса.
                    onQuit = { quitNow() },
                    quitAsk,
                )
            }
        }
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

// ---------- Размер и положение главного окна ----------

/** Рабочая область экрана (без панели задач) в пикселях AWT — в Compose Desktop они равны dp. */
internal data class Screen(val x: Int, val y: Int, val width: Int, val height: Int)

/** Где и каким стоит главное окно: [x], [y], [width] и [height] — обычного (не развёрнутого) окна; [maximized] — «на весь экран». */
internal data class WindowPlace(val x: Int, val y: Int, val width: Int, val height: Int, val maximized: Boolean = false) {
    fun format(): String = "$x,$y,$width,$height,${if (maximized) 1 else 0}"

    companion object {
        /** Из настроек; null — там не то, что ждали (настройки правили руками, формат изменился). */
        fun parse(text: String?): WindowPlace? {
            val p = text?.split(',')?.map { it.trim().toIntOrNull() } ?: return null
            if (p.size != 5 || p.any { it == null } || p[2]!! <= 0 || p[3]!! <= 0) return null
            return WindowPlace(p[0]!!, p[1]!!, p[2]!!, p[3]!!, p[4] == 1)
        }
    }
}

/** Размер, которым главное окно задавали всегда. */
private val DEFAULT_WIDTH = 1180
private val DEFAULT_HEIGHT = 860

/** Меньше этого окно не сохраняют: иначе случайным перетаскиванием края его сжимают в точку. */
private const val MIN_SAVED = 320

/** Рабочие области экранов; пусто — экранов нет или графическая среда недоступна. */
internal fun screens(): List<Screen> = runCatching {
    val toolkit = java.awt.Toolkit.getDefaultToolkit()
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapNotNull { d ->
        val config = runCatching { d.defaultConfiguration }.getOrNull() ?: return@mapNotNull null
        val b = config.bounds
        val i = toolkit.getScreenInsets(config)
        Screen(b.x + i.left, b.y + i.top, b.width - i.left - i.right, b.height - i.top - i.bottom)
    }.filter { it.width > 0 && it.height > 0 }
}.getOrDefault(emptyList())

/**
 * Каким открыть главное окно. [saved] — как его оставили в прошлый раз; [screens] — рабочие области экранов (без панели
 * задач). Запомненное берётся, только когда окно попадает на какой-нибудь экран (монитор могли отключить), и не больше
 * рабочей области: иначе на ноутбуке 1366×768 или при масштабе 150 % окно выходит низом за экран. Без экранов (не узнать
 * размеров) — как запомнено или как задавали всегда.
 */
internal fun openingPlace(saved: WindowPlace?, screens: List<Screen>): WindowPlace {
    val main = screens.firstOrNull() ?: return saved ?: WindowPlace(0, 0, DEFAULT_WIDTH, DEFAULT_HEIGHT)
    fun Screen.default() = WindowPlace(
        x + (width - minOf(DEFAULT_WIDTH, width)) / 2,
        y + (height - minOf(DEFAULT_HEIGHT, height)) / 2,
        minOf(DEFAULT_WIDTH, width),
        minOf(DEFAULT_HEIGHT, height),
        saved?.maximized == true,
    )
    if (saved == null) return main.default()
    // Экран, на котором окну больше всего места; вовсе вне экранов — начинаем с главного.
    val on: Screen? = screens.maxByOrNull { s -> overlap(saved.x, saved.y, saved.width, saved.height, s) }
    if (on == null || overlap(saved.x, saved.y, saved.width, saved.height, on) == 0L) return main.default()
    val width = saved.width.coerceIn(minOf(MIN_SAVED, on.width), on.width)
    val height = saved.height.coerceIn(minOf(MIN_SAVED, on.height), on.height)
    // Окно целиком внутри рабочей области: торчащее наружу пододвигаем, строка заголовка — в пределах экрана.
    return WindowPlace(
        saved.x.coerceIn(on.x, on.x + on.width - width),
        saved.y.coerceIn(on.y, on.y + on.height - height),
        width,
        height,
        saved.maximized,
    )
}

private fun overlap(x: Int, y: Int, width: Int, height: Int, s: Screen): Long =
    (minOf(x + width, s.x + s.width) - maxOf(x, s.x)).coerceAtLeast(0).toLong() *
        (minOf(y + height, s.y + s.height) - maxOf(y, s.y)).coerceAtLeast(0).toLong()

/**
 * Где окно стоит сейчас; null — окно свёрнуто (его координаты — минус тысячи, их не запоминают). У развёрнутого
 * границы — во весь экран: обычные размеры для него берут записанными до разворачивания.
 */
internal fun placeOf(window: java.awt.Window): WindowPlace? = runCatching {
    if (window is java.awt.Frame && window.extendedState and java.awt.Frame.ICONIFIED != 0) return null
    val full = window is java.awt.Frame && window.extendedState and java.awt.Frame.MAXIMIZED_BOTH != 0
    val b = window.bounds
    WindowPlace(b.x, b.y, b.width, b.height, full)
}.getOrNull()

// ---------- Служебное ----------

/**
 * Бесконечный цикл, который переживает ошибку в теле. Без защиты одна ошибка в данных или реестре выключала напоминания,
 * смену дня или обновление до перезапуска — и следа не оставалось. После ошибки — пауза [pauseMs], чтобы не кружить.
 */
internal suspend fun looping(pauseMs: Long = 5_000, body: suspend () -> Unit): Nothing {
    while (true) {
        try {
            body()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            showFailure(tr("фоновая работа"), e)
        }
        delay(pauseMs)
    }
}

/** Ошибка, которую больше некому показать: уведомлением Windows и в консоль (окно разработки). */
internal fun showFailure(where: String, e: Throwable) {
    e.printStackTrace()
    runCatching { Notifier.show(tr("Pin — что-то пошло не так"), tr("Сбой в {0}: {1}. Если программа ведёт себя странно, перезапустите её.", where, e.reason())) }
}

/** Часовой пояс сейчас. JDK запоминает системный пояс на весь запуск, а программа живёт в трее днями: кэш сбрасываем. */
internal fun systemZone(): ZoneId {
    runCatching { TimeZone.setDefault(null) }
    return ZoneId.systemDefault()
}

/** Уведомления Windows — через значок Pin в области уведомлений. */
object Notifier {
    var tray: TrayState? = null

    fun show(title: String, text: String) {
        val t = tray
        if (t != null) t.sendNotification(Notification(title, text, Notification.Type.Info)) else java.awt.Toolkit.getDefaultToolkit().beep()
    }
}

/**
 * [visible] — открыто ли окно (false — Pin в трее); [minimized] — свёрнуто ли; [onQuit] — выйти совсем (так выходят после
 * установки обновления, без вопроса); [quitAsk] — просьбы выхода от значка и крестика: главное окно оценивает потери и спрашивает.
 */
@Composable
private fun App(
    window: ComposeWindow,
    store: PinStore,
    opening: WindowPlace,
    visible: () -> Boolean,
    minimized: () -> Boolean,
    onQuit: () -> Unit,
    quitAsk: QuitAsk,
) {
    val scope = rememberCoroutineScope()
    val focusTimer = remember {
        // Минуты отрезка не теряются, если данные ещё не прочитаны (старт программы, большой файл): правка ждёт их.
        FocusTimer { taskId, minutes, startedAt ->
            store.commitWhenRead { Edits.logFocus(it, taskId, minutes, startedAt, FocusTimer.dayOf(startedAt)) }
        }
    }
    // Положение, размер и «на весь экран» главного окна — в настройках: в следующий раз оно откроется как оставили.
    // Свёрнутое окно не запоминают (его координаты — минус тысячи), развёрнутому запоминают обычные размеры.
    var lastNormal by remember { mutableStateOf(WindowPlace(opening.x, opening.y, opening.width, opening.height)) }
    var lastSaved by remember { mutableStateOf<WindowPlace?>(null) }
    LaunchedEffect(store) {
        looping(pauseMs = 2_000) {
            val now = placeOf(window) ?: return@looping
            val keep = if (now.maximized) lastNormal.copy(maximized = true) else WindowPlace(now.x, now.y, now.width, now.height).also { lastNormal = it }
            if (keep != lastSaved) {
                lastSaved = keep
                DesktopPrefs.window = keep
            }
        }
    }
    // Кнопка окна напоминаний «Готово» / «Отметить».
    DisposableEffect(store) {
        Alerts.onDone = { a ->
            val now = System.currentTimeMillis()
            val day = currentDay()
            // Пока отметки ещё нет: по устаревшей карточке «Отметить» снимало отметку привычки, а «Готово» закрывало
            // следующий повтор периодической задачи.
            fun PinData.mark(id: String): PinData = when {
                a.staleIn(this, day) -> this
                a.kind == Alert.Kind.HABIT -> Edits.toggleHabit(this, id, a.stamp?.day ?: day, day, now)
                else -> Edits.setDone(this, id, true, day, now)
            }
            // Данных ещё нет (файл и копия читаются): правку применить не к чему — карточка остаётся на экране, а почему не вышло,
            // говорят уведомлением: главного окна может не быть на экране.
            val waiting = a.taskId != null && !store.commit { it.mark(a.taskId) } && !store.hasData
            if (waiting) store.editNotice?.let { Notifier.show("Pin", it) }
            !waiting
        }
        // «Через 10 мин»: у задачи — время, до которого о ней не напоминают (как «+15 мин» в уведомлении телефона).
        // Карточка, отложенная лишь в окне, возвращалась бы и из следующего прохода напоминаний.
        // Данных ещё нет — правка ждёт их: молча потерять её нельзя.
        Alerts.onSnooze = { id, until -> store.commitWhenRead { Edits.snooze(it, id, until) } }
        onDispose {
            Alerts.onDone = null
            Alerts.onSnooze = null
        }
    }
    // Запись изменилась (отметили в окне, правка пришла с телефона, запись удалена) — её карточка неактуальна сию же минуту,
    // а не в следующий проход напоминаний. Сообщение (сводка, повод) уходит, когда из данных получается уже другое:
    // сводку пересобирают из всей доски задач, поэтому сверка — не в потоке интерфейса.
    LaunchedEffect(store) {
        snapshotFlow { store.loaded?.data }.collect { data ->
            if (data != null) {
                val stale = withContext(Dispatchers.Default) { Alerts.stale(data, currentDay()) }
                if (stale.isNotEmpty()) Alerts.items.removeAll(stale.toSet())
            }
        }
    }
    // Напоминания о задачах, привычках и утренняя сводка — уведомлениями Windows.
    LaunchedEffect(DesktopReminders.untimedMinutes) {
        looping {
            var wakeAt: Long? = null
            val data = store.loaded?.data
            if (data != null) {
                // Пояс — на этот проход: программа живёт днями, и после переезда или смены пояса в Windows напоминания
                // иначе приходили по старому времени.
                val zone = systemZone()
                val now = System.currentTimeMillis()
                val day = currentDay()
                // check() и nextAt() читают и пишут реестр — не на UI-потоке, чтобы окно не подмерзало.
                val alerts = withContext(Dispatchers.IO) { DesktopReminders.check(data, day, now, zone, DesktopPrefs.boundaryMinutes) }
                // Настойчивые — своё окно, пока не нажмёшь; иначе — обычные уведомления Windows. Показываем всё наступившее:
                // окно рисует три карточки и «Ещё N», а раньше седьмое и следующие за один проход терялись навсегда.
                if (DesktopReminders.sticky) Alerts.push(alerts) else alerts.forEach { Notifier.show(it.title, it.text) }
                Alerts.push(Alerts.readySnoozed(now, data, day, alerts))
                // Наступила другая ночь — вчерашние сводка и поводы не в силе, даже если данные не менялись.
                Alerts.dropOtherDay(day)
                // Сообщения, которые по данным не проверить (вернулись после обновления), не копятся в трее днями.
                Alerts.dropStaleInfo(now)
                // Спим до ближайшего события (задача, привычка, сводка, граница дня, отложенная карточка),
                // но просыпаемся хотя бы раз в 5 минут — данные могли прийти с телефона или правкой в окне.
                wakeAt = listOfNotNull(
                    withContext(Dispatchers.IO) { DesktopReminders.nextAt(data, day, now, zone, DesktopPrefs.boundaryMinutes) },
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
        runCatching {
            val (report, alerts) = withContext(Dispatchers.IO) { Updater.takeReport() to Updater.takeAlerts() }
            Alerts.putBack(alerts)
            if (report != null) {
                Notifier.show(report.title, report.text)
                if (!report.ok && UpdateCheck.enabled) withContext(Dispatchers.IO) { UpdateCheck.check(force = true) }
            }
        }.onFailure { showFailure(tr("обновлении"), it) }
    }
    // Новая версия на GitHub: сама спрашивает не чаще раза в 6 часов; в остальное время раз в минуту смотрит,
    // не принёс ли соседний компьютер установщик в общую папку (и о каждом таком файле спрашивает один раз).
    LaunchedEffect(Unit) {
        // Можно ли ставить самому — из реестра, один раз и в фоне: плашка обновления читает это на каждой перерисовке.
        runCatching { Updater.loadCanInstall() }
        looping(pauseMs = 60_000) {
            withContext(Dispatchers.IO) { UpdateCheck.check(lanFolder = UpdatePrefs.folder(store.path)) }?.let {
                Notifier.show(
                    tr("Вышла Pin {0}", it.version.removePrefix("v")),
                    if (Updater.canInstall) tr("Обновление приготовится само — кнопка вверху окна.") else tr("Скачать можно в программе: плашка вверху окна."),
                )
            }
            delay(60_000)
        }
    }
    // Конец фазы фокуса — уведомление Windows, даже если окно свёрнуто.
    LaunchedEffect(Unit) {
        looping(pauseMs = 1_000) {
            focusTimer.tick()?.let { Notifier.show(tr("Pin — фокус"), it) }
            delay(1_000)
        }
    }
    // Загрузка файла и каждая правка оставляют после себя мусор — уборка в фоне должна знать, что убирать снова.
    var activity by remember { mutableLongStateOf(0L) }
    LaunchedEffect(store) {
        snapshotFlow { store.loaded }.collect { activity++ }
    }
    // Лишняя память возвращается системе, когда программой не пользуются: в трее, свёрнуто или без фокуса.
    TrimWhenIdle(hidden = { !visible() || minimized() }, cards = { Alerts.items.isNotEmpty() }, activity = { activity })
    // Само окно с вкладками и окнами правки — отдельно: так его открывают в настоящем окне на пробных данных.
    PinMainWindow(window, store, scope, focusTimer, visible, onQuit, quitAsk)
}

/** Какой сегодня логический день — по границе дня из настроек; берётся заново при каждом обращении. Нужен и запуску программы ([App]), и главному окну ([PinMainWindow]). */
internal fun currentDay(): Long = DesktopPrefs.logicalDay().today()

/** Плашка о беде с файлом: появляется, только если беда не проходит сама; закрывается крестиком. Её показывают и запуск программы ([App]), и главное окно ([PinMainWindow]). */
@Composable
internal fun ProblemBanner(text: String, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            PinTextButton(onClick = onRetry) { Text(tr("Повторить")) }
            IconButton(onClick = onDismiss) { Text("✕", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}

/** Сколько висит краткое сообщение о правке, которое никто не закрыл, — потом уходит само. */
internal const val EDIT_NOTICE_MS = 8_000L

/**
 * Краткое сообщение о правке, которая не применилась (правило отказало, данных ещё нет), — не о беде с файлом. Без
 * «Повторить»: повторять нечего. Уходит само, при следующем действии или крестиком.
 */
@Composable
internal fun EditNotice(text: String, onDismiss: () -> Unit) {
    LaunchedEffect(text) {
        delay(EDIT_NOTICE_MS)
        onDismiss()
    }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
            IconButton(onClick = onDismiss) { Text("✕", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}
