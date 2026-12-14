package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.TrayState
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sonnik.pin.engine.Feature
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
        DarkTitleBar()
        PinTheme {
            App(
                window,
                visible = { visible },
                minimized = { windowState.isMinimized },
                onQuit = { instance.release(); exitApplication() },
            )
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

/** Уведомления Windows — через значок Pin в области уведомлений. */
object Notifier {
    var tray: TrayState? = null

    fun show(title: String, text: String) {
        val t = tray
        if (t != null) t.sendNotification(Notification(title, text, Notification.Type.Info)) else java.awt.Toolkit.getDefaultToolkit().beep()
    }
}

/**
 * [visible] — открыто ли окно (false — Pin в трее); [minimized] — свёрнуто ли; [onQuit] — выйти совсем, как через
 * «Выход» в меню значка.
 */
@Composable
private fun App(window: ComposeWindow, visible: () -> Boolean, minimized: () -> Boolean, onQuit: () -> Unit) {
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
    // Загрузка файла и каждая правка оставляют после себя мусор — уборка в фоне должна знать, что убирать снова.
    var activity by remember { mutableLongStateOf(0L) }
    LaunchedEffect(store) {
        snapshotFlow { store.loaded }.collect { activity++ }
    }
    // Лишняя память возвращается системе, когда программой не пользуются: в трее, свёрнуто или без фокуса.
    TrimWhenIdle(hidden = { !visible() || minimized() }, cards = { Alerts.items.isNotEmpty() }, activity = { activity })
    // Само окно с вкладками и окнами правки — отдельно: так его открывают в настоящем окне на пробных данных.
    PinMainWindow(window, store, scope, focusTimer, visible, onQuit)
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
            TextButton(onClick = onRetry) { Text("Повторить") }
            IconButton(onClick = onDismiss) { Text("✕", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
}
