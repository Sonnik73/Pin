package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.ImportTotals
import com.sonnik.pin.data.IcsExport
import com.sonnik.pin.engine.Ics
import com.sonnik.pin.engine.ImportReport
import com.sonnik.pin.engine.ImportSource
import com.sonnik.pin.engine.PlannersImport
import com.sonnik.pin.engine.tr
import java.awt.Dialog
import java.awt.FileDialog
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Сообщение в карточке настроек: [problem] — беда (показывают ошибкой), иначе итог. */
internal data class ImportNotice(val text: String, val problem: Boolean = false)

/**
 * Момент импорта и экспорта: [today] — сегодняшний логический день, [now] — момент правки, [zone] — пояс; [clock] — те же
 * момент и пояс для разбора чужого файла: от них считаются «сегодня» и «завтра» в выгрузке.
 */
internal data class ImportTime(val today: Long, val now: Long, val zone: ZoneId) {
    val clock: Clock get() = Clock.fixed(Instant.ofEpochMilli(now), zone)
}

/**
 * Что происходит в импорте — данные без Compose и без окна: их проверяет тест ([ImportExportTest]), а карточка настроек
 * ([ImportExportFields]) только показывает их и зовёт методы [ImportFlow]. Тексты — на языке интерфейса.
 */
internal sealed interface ImportState {
    /** Окна нет. */
    data object Idle : ImportState

    /** Файл выбран — читается и разбирается вне потока интерфейса; в карточке говорят, что идёт чтение. */
    data class Reading(val fileName: String) : ImportState

    /**
     * Прочитанный файл ждёт подтверждения. [totals] — проба: что выйдет из импорта при переключателе [includeDone], ничего
     * не записывая. [error] — почему не вышло записать по «Импортировать»: окно остаётся открытым и говорит об этом.
     */
    data class Preview(
        val report: ImportReport,
        val fileName: String,
        val includeDone: Boolean,
        val totals: ImportTotals,
        val error: String? = null,
    ) : ImportState {
        /** «Импорт из Todoist», «Импорт из TickTick» или «Импорт из календаря». */
        val title: String get() = when (report.source) {
            ImportSource.TODOIST -> tr("Импорт из Todoist")
            ImportSource.TICKTICK -> tr("Импорт из TickTick")
            ImportSource.ICS -> tr("Импорт из календаря")
        }

        /** Строки отчёта ([ImportReport.summary]); что не так с файлом целиком — первой строкой, окно покажет её предупреждением. */
        val lines: List<String> get() = report.summary()

        /** Импортировать есть что: проба даёт хотя бы одну задачу или важную дату. */
        val canImport: Boolean get() = totals.tasks + totals.moments > 0

        /** Строка под отчётом: что будет добавлено — или почему добавить нечего. */
        val verdict: String get() = when {
            canImport -> tr("Будет добавлено: {0}", totals.summary())
            // Закрытые в файле были, но перенос их выключен — включённый перенёс бы.
            !includeDone && totals.closedSkipped > 0 -> tr("С выключенным переносом закрытых задач переносить нечего.")
            else -> tr("Добавлять нечего: всё из этого файла уже есть.")
        }
    }

    /** Конец пути — окно закрыто, а [notice] показывают сообщением в карточке. */
    sealed interface Finished : ImportState {
        val notice: ImportNotice
    }

    /** Файл не прочитался или формат не узнан — [text] сообщением; окна не было. */
    data class Problem(val text: String) : Finished {
        override val notice: ImportNotice get() = ImportNotice(text, problem = true)
    }

    /** Записано — итог ([ImportTotals]) сообщением. */
    data class Done(val totals: ImportTotals) : Finished {
        override val notice: ImportNotice get() = ImportNotice(tr("Импортировано. {0}", totals.summary()))
    }
}

/**
 * Импорт из Todoist, TickTick или календаря и экспорт календаря `.ics` — всё, кроме рисования и системных окон выбора
 * файла: прочитать выбранный файл, посчитать пробу для предпросмотра, пересчитать её по переключателю, записать после
 * подтверждения, написать календарь. Без Compose и без окна: состояние ([state]) и методы проверяет тест, карточка
 * показывает состояние, зовёт методы и системные окна ([pickImportFile], [pickCalendarFile]).
 *
 * Состояния идут по порядку: [ImportState.Idle] → [ImportState.Reading] → [ImportState.Preview] (переключатель меняет
 * пробу) → [ImportState.Done]. Не вышло — [ImportState.Problem] с текстом сообщения. [ImportState.Done] и
 * [ImportState.Problem] живут до [dismiss].
 *
 * [time] — сегодняшний логический день, момент и пояс (те же, что у логического дня платформы). [open] открывает файл по
 * пути, [limit] — сколько байтов читается, [write] пишет календарь в файл: их подменяют в тестах, чтобы подсчитать
 * прочитанные байты и изобразить отказ диска.
 */
internal class ImportFlow(
    private val time: () -> ImportTime,
    private val open: (String) -> InputStream = { FileInputStream(it) },
    private val limit: Int = PlannersImport.MAX_FILE_BYTES,
    private val write: (String, ByteArray) -> Unit = { path, bytes -> writeCalendar(File(path), bytes) },
) {
    /** Что происходит сейчас; меняется только через [set] — вместе с [onChanged]. */
    @Volatile var state: ImportState = ImportState.Idle
        private set

    /** Состояние сменилось: карточка переносит его в своё состояние и перерисовывает окно. Зовут в потоке вызывавшего. */
    var onChanged: () -> Unit = {}

    /**
     * Счётчик начинаний: результат чтения, которое обогнало позднее ([dismiss]), не показывается. Чтение идёт не в потоке
     * интерфейса, а окно закрывают в нём — счётчик атомарный.
     */
    private val turn = AtomicInteger()

    private fun set(s: ImportState) {
        state = s
        onChanged()
    }

    /** Окно закрыли или сообщение показано: прочитанный файл забывается, поздний результат чтения отбрасывается. */
    fun dismiss() {
        turn.incrementAndGet()
        set(ImportState.Idle)
    }

    /**
     * Файл выбран: читается не больше [limit] и ещё один байт ([readBounded]), формат узнаётся по первым строкам, по [data]
     * считается проба — ничего не записывая. Чтение и разбор блокирующие — внутри уходят в [Dispatchers.IO], поэтому окно
     * не замирает; само состояние меняется, когда выполнение вернулось в поток вызывавшего.
     */
    suspend fun read(path: String, data: PinData): ImportState {
        val mine = turn.incrementAndGet()
        val name = File(path).name
        set(ImportState.Reading(name))
        val next = try {
            withContext(Dispatchers.IO) { readOf(path, name, data) }
        } catch (e: OutOfMemoryError) {
            // Файл у предела (64 МБ) с текстом и разбором не влез в кучу: сказать словами, а не оставить карточку с выключенными кнопками.
            ImportState.Problem(tr("Не хватило памяти на такой большой файл."))
        }
        // Чтение могло обогнать позднее — опоздавший предпросмотр не всплывает.
        if (mine == turn.get()) set(next)
        return next
    }

    /** Чтение и разбор — блокирующие: сюда заходят не из потока интерфейса. */
    private fun readOf(path: String, name: String, data: PinData): ImportState = try {
        val report = open(path).use { parseImportFile(readBounded(it, limit), name, time()) }
            ?: return ImportState.Problem(tr("Pin не понял формат файла. Нужна выгрузка Todoist (.csv), TickTick (.csv) или календарь (.ics)."))
        preview(report, name, includeDone = true, data)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ImportState.Problem(tr("Не удалось прочитать файл: {0}", e.reason()))
    }

    /** Проба по [data]: что выйдет из отчёта при переключателе [includeDone], — ничего не записывая. */
    private fun preview(report: ImportReport, fileName: String, includeDone: Boolean, data: PinData): ImportState.Preview {
        val t = time()
        val (_, totals) = Edits.importPlanners(data, report, includeDone, t.today, t.now, t.zone)
        return ImportState.Preview(report, fileName, includeDone, totals)
    }

    /** Показать готовый отчёт ([parseImportFile] уже прошёл) предпросмотром — с переносом закрытых по умолчанию. */
    internal fun show(report: ImportReport, fileName: String, data: PinData): ImportState.Preview =
        preview(report, fileName, includeDone = true, data).also { set(it) }

    /** Переключатель «Переносить выполненные и отменённые»: проба пересчитывается по [data], ничего не записывая. */
    fun withDone(includeDone: Boolean, data: PinData): ImportState {
        val p = state as? ImportState.Preview ?: return state
        return preview(p.report, p.fileName, includeDone, data).also { set(it) }
    }

    /**
     * «Импортировать»: записать в [store] — по его нынешним данным, а не по тем, что были в пробе (телефон мог успеть
     * дописать что-то, пока было открыто окно), — и закрыть окно итогом. Кнопка и так выключена, но и вызов ничего не заносит.
     * Запись не удалась — окно остаётся открытым, а над кнопками говорят почему.
     */
    fun apply(store: PinStore): ImportState {
        val p = state as? ImportState.Preview ?: return state
        if (!p.canImport) return p
        val t = time()
        var totals = ImportTotals()
        val saved = try {
            store.commit { data -> Edits.importPlanners(data, p.report, p.includeDone, t.today, t.now, t.zone).also { totals = it.second }.first }
        } catch (e: Exception) {
            // Правка применяется к неизменяемым данным и слагается целиком: не вышло — в хранилище всё как было.
            e.printStackTrace()
            return p.copy(error = tr("Импорт не удался. Ничего не изменилось — попробуйте ещё раз.")).also { set(it) }
        }
        if (saved) return ImportState.Done(totals).also { set(it) }
        // Правка ничего не меняла: всё из файла уже есть (телефон принёс то же самое) — проба по нынешним данным это и скажет.
        // Иначе правилу нечем применить правку, и причина уже названа хранилищем.
        val fresh = if (store.editNotice == null) store.loaded?.data?.let { preview(p.report, p.fileName, p.includeDone, it) } else null
        return (fresh ?: p.copy(error = store.editNotice ?: tr("Импорт не удался. Ничего не изменилось — попробуйте ещё раз."))).also { set(it) }
    }

    /**
     * Календарь из записей — файл `.ics` по пути [path]: задачи с днём, важные даты, дни рождения и праздники
     * ([IcsExport.calendar]; удалённые записи в календарь не попадают). Возвращает сообщение — итог с числом событий или
     * беду. Сборка и запись блокирующие — внутри уходят в [Dispatchers.IO].
     */
    suspend fun export(data: PinData, path: String): ImportNotice {
        val t = time()
        return withContext(Dispatchers.IO) {
            try {
                val ics = IcsExport.calendar(data.entries, t.zone, t.now)
                write(path, ics.toByteArray(Charsets.UTF_8))
                ImportNotice(tr("Календарь сохранён: событий: {0}", countEvents(ics)))
            } catch (e: Exception) {
                ImportNotice(tr("Экспорт не удался: {0}", e.reason()), problem = true)
            }
        }
    }
}

/**
 * Прочитать из потока не больше [limit] байтов и ещё один: по лишнему байту ядро ([PlannersImport.read]) видит, что файл
 * больше, читает его с начала и предупреждает в отчёте; остальное не читается вовсе — файл в сотни мегабайт не должен
 * целиком заходить в память и висеть на чтении.
 */
internal fun readBounded(input: InputStream, limit: Int = PlannersImport.MAX_FILE_BYTES): ByteArray = input.readNBytes(limit + 1)

/**
 * Записать календарь через временный файл рядом с целевым и заменить им цель. Отказ посреди записи (диск заполнился, папку
 * убрали) не оставляет недописанный `.ics` и не портит прежний календарь в этом файле: тот остаётся целым до последнего байта.
 */
internal fun writeCalendar(target: File, bytes: ByteArray) {
    val part = File(target.absoluteFile.parentFile, target.name + ".part")
    try {
        part.writeBytes(bytes)
        try {
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: AtomicMoveNotSupportedException) {
            // Не всякая файловая система умеет заменять файл одним движением — тогда обычной заменой.
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        if (part.isFile) part.delete()
    }
}

/**
 * Байты чужого файла → отчёт ([PlannersImport]): текст, формат по первым строкам, разбор. null — формат не узнан.
 * Имя файла без расширения — проект Todoist (один файл — один проект) и запасное имя списка для календаря без своего имени.
 */
internal fun parseImportFile(bytes: ByteArray, fileName: String, time: ImportTime): ImportReport? {
    val text = PlannersImport.read(bytes)
    val name = fileName.substringBeforeLast('.', fileName)
    return when (PlannersImport.detect(text)) {
        ImportSource.TODOIST -> PlannersImport.todoist(text, name, time.zone, time.clock)
        ImportSource.TICKTICK -> PlannersImport.tickTick(text, time.zone, time.clock)
        ImportSource.ICS -> PlannersImport.ics(text, time.zone, time.clock, name)
        null -> null
    }
}

/** Число событий (`VEVENT`) в файле календаря. */
internal fun countEvents(ics: String): Int = Ics.unfold(ics).count { it.trim() == "BEGIN:VEVENT" }

/** Какого рода файлы показывают в окне выбора: выгрузки Todoist и TickTick (.csv), календари (.ics) и присланное как текст (.txt); формат всё равно узнаёт ядро. */
private val IMPORT_EXTENSIONS = listOf(".csv", ".ics", ".txt")

/** Имя файла календаря в окне «Сохранить». */
private const val CALENDAR_FILE = "pin.ics"

/** Высота окна предпросмотра: имя файла, несколько строк отчёта, строка пробы, переключатель и кнопки; длинный отчёт прокручивается. */
private const val PREVIEW_HEIGHT = 440

/** Системный диалог файла; владелец — активное окно программы (щелчок шёл по нему), чтобы диалог не спрятался за ним. */
private fun fileDialog(mode: Int, title: String): FileDialog {
    val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
    return when (owner) {
        is Frame -> FileDialog(owner, title, mode)
        is Dialog -> FileDialog(owner, title, mode)
        else -> FileDialog(null as Frame?, title, mode)
    }
}

/** Выбрать файл для импорта — окно Windows (загрузка): фильтр по расширению, формат всё равно узнаёт ядро. null — передумали. */
internal fun pickImportFile(): File? {
    val dialog = fileDialog(FileDialog.LOAD, tr("Выберите файл для импорта")).apply {
        setFilenameFilter { _, name -> IMPORT_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) } }
        isVisible = true
    }
    val name = dialog.file ?: return null
    return File(dialog.directory, name)
}

/**
 * Куда сохранить календарь — окно Windows (сохранение) с именем `pin.ics` по умолчанию, начиная с «Загрузок» (как [saveFile]).
 * Существующий файл Windows предлагает заменить сама; расширение дописывается, если его убрали. null — передумали.
 */
internal fun pickCalendarFile(): File? {
    val dialog = fileDialog(FileDialog.SAVE, tr("Куда сохранить календарь (.ics)")).apply {
        file = CALENDAR_FILE
        listOf(File(System.getProperty("user.home"), "Downloads"), File(System.getProperty("user.home"))).firstOrNull { it.isDirectory }?.let { directory = it.path }
        isVisible = true
    }
    val name = dialog.file ?: return null
    return File(dialog.directory, if (name.endsWith(".ics", ignoreCase = true)) name else name + ".ics")
}

/** Крючок в настройках: карточка «Импорт и экспорт» — только с открытым файлом (некуда импортировать и нечего выгружать). */
@Composable
internal fun ImportExportFields(data: PinData?, store: PinStore?) {
    if (data == null || store == null) return
    ImportExportCard(data, store)
}

/**
 * Настройки → «Импорт и экспорт»: перенести задачи из Todoist, TickTick или календаря и сохранить свой календарь `.ics`.
 * Чтение файла, разбор и запись идут не в потоке интерфейса; окно импорта открывается по состоянию [ImportFlow], всё, что
 * оно показывает, считает он же. Как и остальные окна настроек, живёт, пока открыта вкладка: уход с неё закрывает и окно.
 */
@Composable
internal fun ImportExportCard(data: PinData, store: PinStore) {
    val scope = rememberCoroutineScope()
    val flow = remember(store) { ImportFlow(time = { ImportTime(currentDay(), System.currentTimeMillis(), systemZone()) }) }
    var state by remember(store) { mutableStateOf<ImportState>(ImportState.Idle) }
    var notice by remember(store) { mutableStateOf<ImportNotice?>(null) }
    var exporting by remember(store) { mutableStateOf(false) }
    DisposableEffect(flow) {
        flow.onChanged = { state = flow.state }
        onDispose { flow.onChanged = {} }
    }
    // Итог и беда — состояния с готовым текстом: окно уже закрыто, текст остаётся сообщением в карточке.
    LaunchedEffect(state) { (state as? ImportState.Finished)?.let { notice = it.notice } }
    val busy = state is ImportState.Reading || exporting

    FieldLabel(tr("Импорт и экспорт"))
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PinOutlinedButton(
                    enabled = !busy,
                    onClick = { pickImportFile()?.let { file -> scope.launch { flow.read(file.path, data) } } },
                ) { Text(tr("Импорт из Todoist, TickTick или календаря…")) }
                Hint(tr("выгрузка .csv из Todoist или TickTick, календарь .ics"))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PinOutlinedButton(
                    enabled = !busy,
                    onClick = {
                        pickCalendarFile()?.let { file ->
                            exporting = true
                            scope.launch {
                                notice = flow.export(data, file.path)
                                exporting = false
                            }
                        }
                    },
                ) { Text(tr("Экспорт в календарь (.ics)…")) }
                Hint(tr("задачи с днём, важные даты и дни рождения — для любого календаря"))
            }
            if (state is ImportState.Reading) Hint(tr("Читается файл…"))
            notice?.let {
                Text(
                    it.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (it.problem) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
    (state as? ImportState.Preview)?.let { preview ->
        EditDialog(preview.title, PREVIEW_HEIGHT, topic = HelpTopic.IMPORT, onClose = flow::dismiss) {
            ImportPreviewContent(
                preview,
                onDone = { flow.withDone(it, data) },
                onImport = { flow.apply(store) },
                onCancel = flow::dismiss,
            )
        }
    }
}

/**
 * Содержимое окна импорта: имя файла, отчёт о прочитанном, строка «Будет добавлено: …» (или почему добавить нечего),
 * переключатель переноса закрытых и кнопки. Прокручивается: строк отчёта бывает много, а экран бывает маленьким.
 */
@Composable
internal fun ImportPreviewContent(
    preview: ImportState.Preview,
    onDone: (Boolean) -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit,
) {
    val warning = preview.report.problem
    DialogBody(
        error = preview.error,
        buttons = {
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onCancel) { Text(tr("Отмена")) }
            // Нечего добавлять — кнопка выключена, а строка над переключателем говорит почему.
            PinButton(enabled = preview.canImport, onClick = onImport) { Text(tr("Импортировать")) }
        },
    ) {
        Column {
            Text(preview.fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Строки отчёта вплотную друг к другу; что не так с файлом целиком — первой строкой, предупреждением.
            preview.lines.forEachIndexed { i, line ->
                Text(line, color = if (i == 0 && warning != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            }
        }
        Text(preview.verdict, fontWeight = FontWeight.SemiBold)
        SwitchLine(tr("Переносить выполненные и отменённые"), tr("закроются так же, как были закрыты там"), preview.includeDone, onChange = onDone)
    }
}
