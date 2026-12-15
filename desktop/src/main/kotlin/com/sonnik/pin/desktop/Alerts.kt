package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ApplicationScope
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException

/**
 * Настойчивые напоминания: висят в углу экрана поверх всех программ, пока не нажмёшь «Готово», «Через 10 мин»
 * или «Закрыть». «Готово» выполняет окно Pin ([onDone] задаёт App); «Через 10 мин» возвращает карточку позже.
 */
object Alerts {
    /** Сколько карточек видно сразу; остальные — «ещё N». */
    const val SHOWN = 3
    const val SNOOZE_MINUTES = 10

    /** Сообщение (сводка, повод) живёт на экране не дольше — как у телефона со сводкой: за дни в трее они копились «ещё N». */
    const val INFO_TTL_MS = 6 * 60 * 60_000L

    val items = mutableStateListOf<Alert>()

    /** «Готово» / «Отметить» выполняет окно Pin ([onDone] задаёт App). false — правку применить не удалось (данных ещё нет): карточку не закрывают. */
    var onDone: ((Alert) -> Boolean)? = null
    /** «Через 10 мин»: окно Pin запоминает у задачи время, до которого о ней не напоминают (id задачи и этот момент). */
    var onSnooze: ((String, Long) -> Unit)? = null
    private val snoozed = mutableListOf<Pair<Alert, Long>>()
    var onOpen: (() -> Unit)? = null

    /** Карточка встаёт на экран в момент [now]: вернувшаяся из отложенных живёт свой срок заново. */
    internal fun onScreen(a: Alert, now: Long): Alert = a.also { it.shownAt = now }

    fun push(list: List<Alert>) {
        val now = System.currentTimeMillis()
        val fresh = list.filter { a -> items.none { it.title == a.title && it.text == a.text && it.taskId == a.taskId } }
        if (fresh.isEmpty()) return
        items.addAll(fresh.map { onScreen(it, now) })
        java.awt.Toolkit.getDefaultToolkit().beep()
    }

    /**
     * Убрать с экрана сообщения, которые висят дольше положенного (сколько убрало), — только те, что по данным не
     * проверить ([Alert.source] = null, например возвращённые после обновления). Сообщения, собранные из данных, уходят
     * по данным ([stale]) или в другой день ([dropOtherDay]). Карточки о задачах не трогает — те уступают только отметке.
     */
    fun dropStaleInfo(now: Long): Int {
        val stale = items.filter { it.kind == Alert.Kind.INFO && it.taskId == null && it.source == null && now - it.shownAt >= INFO_TTL_MS }
        items.removeAll(stale.toSet())
        return stale.size
    }

    /**
     * Карточки на экране, устаревшие для данных [data] на день [today] (не убирает): запись изменилась, сообщение больше
     * не получается из данных, настал другой день. Сводку пересобирают из всей доски задач — зовут не из потока интерфейса.
     */
    fun stale(data: PinData, today: Long): List<Alert> = items.toList().filter { it.staleIn(data, today) }

    /** Убрать сообщения, собранные для другого дня (наступила новая ночь, а данные не менялись); сколько убрало. */
    fun dropOtherDay(today: Long): Int {
        val other = items.filter { it.day != null && it.day != today }
        items.removeAll(other.toSet())
        return other.size
    }

    fun dismiss(a: Alert) {
        items.remove(a)
    }

    /**
     * «Готово» / «Отметить»: карточку закрывают, только когда правка применилась (или карточка уже неактуальна). Применить
     * не к чему — данных ещё нет (файл и копия читаются), — и карточка остаётся: закрытая молча, она уносила бы действие.
     */
    fun done(a: Alert) {
        if (onDone?.invoke(a) != false) dismiss(a)
    }

    /** Убрать карточку и вернуть её через [SNOOZE_MINUTES] минут; о задаче до этого времени и не напоминают. */
    fun snooze(a: Alert, now: Long) {
        items.remove(a)
        val until = now + SNOOZE_MINUTES * 60_000L
        synchronized(snoozed) { snoozed += a to until }
        a.taskId?.let { onSnooze?.invoke(it, until) }
    }

    /** Отложенные карточки, чьё время пришло; забирает их из очереди. */
    fun dueSnoozed(now: Long): List<Alert> = synchronized(snoozed) {
        val due = snoozed.filter { it.second <= now }
        snoozed.removeAll(due)
        due.map { it.first }
    }

    /** Ближайшее время отложенной карточки (не забирая её) — чтобы цикл напоминаний проснулся вовремя. */
    fun nextSnoozeAt(now: Long): Long? = synchronized(snoozed) { snoozed.minOfOrNull { it.second } }?.takeIf { it > now }

    /** Напоминание, которое переживает перезапуск программы при обновлении: на экране ([dueAt] = 0) или отложенное до [dueAt]. */
    data class Pending(val alert: Alert, val dueAt: Long)

    /** Что сейчас на экране и что отложено: программа закрывается для обновления — карточки вернутся после перезапуска. */
    fun pending(): List<Pending> = items.map { Pending(it, 0L) } + synchronized(snoozed) { snoozed.map { Pending(it.first, it.second) } }

    /** Вернуть карточки после перезапуска: бывшие на экране — снова на экран, отложенные — снова в очередь. */
    fun putBack(list: List<Pending>) {
        val now = System.currentTimeMillis()
        val shown = list.filter { it.dueAt == 0L }.map { onScreen(it.alert, now) }
        if (shown.isNotEmpty()) items.addAll(shown)
        synchronized(snoozed) { snoozed.addAll(list.filter { it.dueAt != 0L }.map { it.alert to it.dueAt }) }
    }
}

/** Окно напоминаний в правом нижнем углу (над панелью задач). Пустое — не показывается. */
@Composable
fun ApplicationScope.AlertsWindow(icon: Painter?) {
    if (Alerts.items.isEmpty()) return
    val shown = Alerts.items.take(Alerts.SHOWN)
    val more = Alerts.items.size - shown.size
    val width = 380
    val height = 24 + shown.size * 136 + if (more > 0) 44 else 0
    val bounds = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
    val state = rememberWindowState(
        position = WindowPosition((bounds.x + bounds.width - width - 12).dp, (bounds.y + bounds.height - height - 12).dp),
        size = DpSize(width.dp, height.dp),
    )
    // Карточек стало больше или меньше — окно растёт вверх, нижний край на месте.
    state.size = DpSize(width.dp, height.dp)
    state.position = WindowPosition((bounds.x + bounds.width - width - 12).dp, (bounds.y + bounds.height - height - 12).dp)
    Window(
        onCloseRequest = { Alerts.items.clear() },
        state = state,
        title = tr("Pin — напоминание"),
        icon = icon,
        undecorated = true,
        transparent = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = false,
    ) {
        PinTheme {
            Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                if (more > 0) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 4.dp) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(tr("Ещё {0}", more), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                            TextButton(onClick = { Alerts.items.clear() }) { Text(tr("Закрыть все")) }
                        }
                    }
                }
                shown.forEach { a -> AlertCard(a) }
            }
        }
    }
}

@Composable
private fun AlertCard(a: Alert) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainer, shadowElevation = 8.dp, tonalElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(a.title, style = MaterialTheme.typography.labelLarge, color = colors.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(a.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                when (a.kind) {
                    Alert.Kind.TASK -> {
                        Button(onClick = { Alerts.done(a) }) { Text(tr("Готово")) }
                        OutlinedButton(onClick = { Alerts.snooze(a, System.currentTimeMillis()) }) { Text(tr("Через {0} мин", Alerts.SNOOZE_MINUTES)) }
                    }
                    Alert.Kind.HABIT -> Button(onClick = { Alerts.done(a) }) { Text(tr("Отметить")) }
                    Alert.Kind.INFO -> OutlinedButton(onClick = { Alerts.onOpen?.invoke(); Alerts.dismiss(a) }) { Text(tr("Открыть Pin")) }
                }
                Spacer(Modifier.weight(1f).width(0.dp))
                TextButton(onClick = { Alerts.dismiss(a) }) { Text(tr("Закрыть")) }
            }
        }
    }
}

/**
 * Pin запускается один раз: вторая копия (ярлык, автозапуск) не открывает своё окно и трей,
 * а просит уже работающую показать окно — и закрывается. Просьбу первая копия забирает (стирает файл): это квитанция.
 * Не квитанция — значит, замок держит кто-то другой (файл занят другой программой) или первая копия не отвечает,
 * и тогда молчать вышло бы в «двойной щелчок по ярлыку — ничего не происходит»: вторая копия запускается сама.
 */
class SingleInstance(private val dir: File = LocalCopy.defaultDir()) {
    private var channel: FileChannel? = null
    private var lock: FileLock? = null
    private val request get() = File(dir, "show.request")
    private val ping get() = File(dir, "alive.request")

    /** true — эта копия первая и держит замок до выхода. */
    fun acquire(): Boolean {
        val ch = try {
            dir.mkdirs()
            RandomAccessFile(File(dir, "instance.lock"), "rw").channel
        } catch (e: java.io.IOException) {
            // Папка не создаётся или файл не открывается: работаем без замка, а не падаем со стеком.
            return false
        }
        val l = try {
            ch.tryLock()
        } catch (e: OverlappingFileLockException) {
            null
        } catch (e: java.io.IOException) {
            null
        }
        if (l == null) {
            runCatching { ch.close() }
            return false
        }
        channel = ch
        lock = l
        return true
    }

    /** Вторая копия: попросить первую показать окно. */
    fun requestShow() {
        runCatching { dir.mkdirs(); request.writeText(System.currentTimeMillis().toString()) }
    }

    /** Вторая копия, запущенная в трей: спросить первую, жива ли (окно она не открывает). */
    fun ping() {
        runCatching { dir.mkdirs(); ping.writeText(System.currentTimeMillis().toString()) }
    }

    /**
     * Ждать [timeoutMs] квитанции — первая забрала просьбу (или вопрос). false — никто не отвечает: замок держит
     * не Pin, или первая копия повисла.
     */
    fun answered(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (request.isFile || ping.isFile) {
            if (System.currentTimeMillis() >= deadline) return false
            runCatching { Thread.sleep(100) }
        }
        return true
    }

    /**
     * Просьба показать окно, если она новее [since]; взяв её, первая копия стирает файл — это квитанция второй.
     */
    fun takeShowRequest(since: Long): Long? {
        val at = request.takeIf { it.isFile }?.lastModified()?.takeIf { it > since } ?: return null
        request.delete()
        return at
    }

    /** Вопрос «жива ли» из второй копии в трее: ответ — стереть файл. */
    fun takePing(since: Long) {
        ping.takeIf { it.isFile && it.lastModified() > since }?.delete()
    }

    fun release() {
        runCatching { lock?.release() }
        runCatching { channel?.close() }
    }
}
