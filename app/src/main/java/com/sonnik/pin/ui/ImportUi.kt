package com.sonnik.pin.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.ImportTotals
import com.sonnik.pin.data.IcsExport
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.engine.ImportReport
import com.sonnik.pin.engine.ImportSource
import com.sonnik.pin.engine.Ics
import com.sonnik.pin.engine.PlannersImport
import com.sonnik.pin.engine.tr
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Что происходит в окне импорта — данные без Compose и без окна: их проверяет тест ([ImportUiTest]), а [ImportExportSection]
 * только показывает их и зовёт методы [ImportFlow]. Тексты — на языке интерфейса.
 */
internal sealed interface ImportState {
    /** Окна нет. */
    data object Idle : ImportState

    /** Файл выбран — читается и разбирается; формат узнаётся, когда прочитан. */
    data class Reading(val fileName: String) : ImportState

    /** Прочитанный файл ждёт подтверждения. [totals] — проба: что выйдет из импорта при переключателе [includeDone], ничего не записывая. */
    data class Preview(
        val report: ImportReport,
        val fileName: String,
        val includeDone: Boolean,
        val totals: ImportTotals,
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

    /** «Импортировать» нажато — идёт запись; окно то же, а кнопки не работают, чтобы вторым нажатием не занести то же ещё раз. */
    data class Applying(val preview: Preview) : ImportState

    /** Файл не прочитался или формат не узнан — [text] для сообщения; окна нет. */
    data class Problem(val text: String) : ImportState

    /** Записано — итог для сообщения; окно закрыто. */
    data class Done(val totals: ImportTotals) : ImportState
}

/**
 * Импорт из Todoist, TickTick или календаря и экспорт календаря `.ics` — всё, кроме рисования: прочитать выбранный файл,
 * посчитать пробу для предпросмотра, пересчитать её по переключателю, записать после подтверждения, написать календарь.
 * Без Compose и без окна: состояние ([state]) и методы проверяет тест, компонент показывает состояние и зовёт методы.
 *
 * Состояния идут по порядку: [ImportState.Idle] → [ImportState.Reading] → [ImportState.Preview] (переключатель меняет
 * пробу) → [ImportState.Applying] → [ImportState.Done]. Не вышло — [ImportState.Problem] с текстом для сообщения.
 * [ImportState.Done] и [ImportState.Problem] живут до [dismiss]: компонент показывает их текст сообщением и закрывает окно.
 */
internal class ImportFlow(private val repo: PinRepository) {
    val state = MutableStateFlow<ImportState>(ImportState.Idle)

    /**
     * Счётчик начинаний: результат более раннего (чтения, переключения) не показывается, если его обогнало позднее или
     * окно закрыли. Чтение идёт не на главном потоке, а «Отмена» — на нём: счётчик атомарный, иначе отмена могла бы потеряться.
     */
    private val turn = AtomicInteger()

    /** Окно закрыли или сообщение показано: прочитанный файл забывается, поздние результаты чтения отбрасываются. */
    fun dismiss() {
        turn.incrementAndGet()
        state.value = ImportState.Idle
    }

    /**
     * Файл выбран. [open] открывает его у провайдера документов (null — не открывается); читается не больше предела
     * ([readBounded]), формат узнаётся по первым строкам, и по базе считается проба. Чтение и разбор блокирующие —
     * звать не на главном потоке.
     */
    suspend fun read(fileName: String, open: () -> InputStream?) {
        val mine = turn.incrementAndGet()
        state.value = ImportState.Reading(fileName)
        try {
            val input = open() ?: return failed(tr("Не удалось прочитать файл: {0}", tr("не удалось открыть файл")), mine)
            val report = input.use { parseImportFile(readBounded(it), fileName, repo.dayClock()) }
                ?: return failed(tr("Pin не понял формат файла. Нужна выгрузка Todoist (.csv), TickTick (.csv) или календарь (.ics)."), mine)
            if (mine == turn.get()) state.value = preview(report, fileName, includeDone = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            // Файл у предела (64 МБ) с текстом и разбором не влез в кучу маленького телефона: сказать словами, а не уронить приложение.
            failed(tr("Файл слишком большой для этого телефона."), mine)
        } catch (e: Exception) {
            failed(tr("Не удалось прочитать файл: {0}", readProblem(e)), mine)
        }
    }

    private fun failed(text: String, mine: Int) {
        if (mine == turn.get()) state.value = ImportState.Problem(text)
    }

    /** Переключатель «Переносить выполненные и отменённые»: проба пересчитывается по базе, ничего не записывая. */
    suspend fun withDone(includeDone: Boolean) {
        val p = state.value as? ImportState.Preview ?: return
        val mine = turn.incrementAndGet()
        val next = preview(p.report, p.fileName, includeDone)
        // Успели переключить ещё раз — устаревшую пробу не показываем.
        if (mine == turn.get() && state.value == p) state.value = next
    }

    /** «Импортировать»: записать ([PinRepository.importPlanners]) и закрыть окно; итог — сообщением. */
    suspend fun apply() {
        val p = state.value as? ImportState.Preview ?: return
        state.value = ImportState.Applying(p)
        try {
            state.value = ImportState.Done(repo.importPlanners(p.report, p.includeDone))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Транзакция не удалась целиком — база осталась как была.
            state.value = ImportState.Problem(tr("Импорт не удался. Ничего не изменилось — попробуйте ещё раз."))
        }
    }

    /**
     * Экспорт календаря: живые записи → `.ics` ([IcsExport.calendar]) → поток [out], который не закрывается. Возвращает
     * число событий в файле — для сообщения. Запись блокирующая — только вне главного потока.
     */
    suspend fun export(out: OutputStream): Int {
        val clock = repo.dayClock()
        val text = IcsExport.calendar(repo.allEntries(), clock.zone, clock.millis())
        out.write(text.toByteArray(Charsets.UTF_8))
        return countEvents(text)
    }

    private suspend fun preview(report: ImportReport, fileName: String, includeDone: Boolean) =
        ImportState.Preview(report, fileName, includeDone, repo.previewImport(report, includeDone))
}

/**
 * Прочитать из потока не больше [limit] байтов и ещё один — по нему видно, что файл больше; остальное не читается вовсе
 * (файл в сотни мегабайтов не должен целиком заходить в память и висеть на чтении из облака). Больший файл разбирается
 * с начала, и в отчёте сказано, что прочитано не всё.
 */
internal fun readBounded(input: InputStream, limit: Long = PlannersImport.MAX_FILE_BYTES.toLong()): ByteArray {
    val max = minOf(limit + 1, Int.MAX_VALUE.toLong()).toInt()
    // Буфер растёт вдвое, а в конце обрезается точно по прочитанному: файл у предела занимает в памяти свои 64 МБ, а не втрое больше.
    var out = ByteArray(minOf(64 * 1024, max))
    var size = 0
    while (size < max) {
        if (size == out.size) out = out.copyOf(minOf(out.size * 2L, max.toLong()).toInt())
        val n = input.read(out, size, minOf(out.size - size, max - size))
        // 0 — поток ничего не отдал: чтобы не кружить на месте.
        if (n <= 0) break
        size += n
    }
    return if (size == out.size) out else out.copyOf(size)
}

/**
 * Байты чужого файла → отчёт ([PlannersImport]): текст, формат по первым строкам, разбор. null — формат не узнан.
 * Имя файла без расширения — проект Todoist (один файл — один проект) и запасное имя списка для календаря без своего
 * имени. [clock] — часы и пояс логического дня: от них считаются относительные даты («завтра»).
 */
internal fun parseImportFile(bytes: ByteArray, fileName: String, clock: Clock): ImportReport? {
    val text = PlannersImport.read(bytes)
    val name = fileName.substringBeforeLast('.', fileName)
    return when (PlannersImport.detect(text)) {
        ImportSource.TODOIST -> PlannersImport.todoist(text, name, clock.zone, clock)
        ImportSource.TICKTICK -> PlannersImport.tickTick(text, clock.zone, clock)
        ImportSource.ICS -> PlannersImport.ics(text, clock.zone, clock, name)
        null -> null
    }
}

/** Почему файл не прочитался — словами, а не текстом исключения. */
internal fun readProblem(e: Throwable?): String = when (e) {
    is SecurityException -> tr("нет доступа к файлу")
    is FileNotFoundException -> tr("файл не найден")
    is IOException -> tr("файл не читается")
    else -> tr("не удалось открыть файл")
}

/** Почему не вышло записать календарь — словами, а не текстом исключения. */
internal fun writeProblem(e: Throwable?): String = if (e is SecurityException) tr("нет доступа к файлу") else tr("не удалось записать файл")

/** Число событий (`VEVENT`) в файле календаря. */
internal fun countEvents(ics: String): Int = Ics.unfold(ics).count { it.trim() == "BEGIN:VEVENT" }

/** Типы файлов для системного окна выбора: выгрузки .csv и календари .ics разные программы называют по-разному, а формат всё равно узнаёт ядро. */
private val IMPORT_MIME = arrayOf(
    "text/*", "text/csv", "text/comma-separated-values", "application/csv", "text/calendar", "application/ics", "application/octet-stream",
)

/** Имя файла календаря в системном окне «Сохранить». */
private const val CALENDAR_FILE = "pin.ics"

/**
 * Настройки → «Импорт и экспорт»: перенести задачи из Todoist, TickTick или календаря и сохранить свой календарь `.ics`.
 * Чтение файла, разбор и запись идут не на главном потоке; окно импорта — [ImportDialog], всё, что оно показывает и
 * делает, считает [ImportFlow].
 */
@Composable
internal fun ImportExportSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val repo = (context.applicationContext as? PinApp)?.repository ?: return
    val holder = rememberImportHolder(repo)
    val flow = holder.flow
    val state by flow.state.collectAsStateWithLifecycle()
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) holder.viewModelScope.launch(Dispatchers.IO) {
            // Имя файла спрашивает провайдер (облако отвечает небыстро) — тоже вне главного потока.
            flow.read(importFileName(context, uri)) { context.contentResolver.openInputStream(uri) }
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/calendar")) { uri ->
        if (uri != null) holder.viewModelScope.launch {
            // Календарь собирается и пишется в документ вне главного потока; сообщение — на главном.
            val message = withContext(Dispatchers.IO) {
                try {
                    val events = (context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()).use { flow.export(it) }
                    tr("Календарь сохранён: событий: {0}", events)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Пустой или недописанный pin.ics хуже никакого: документ убирается, как неудавшийся архив (exportArchive).
                    runCatching { deleteDocument(context, uri) }
                    tr("Экспорт не удался: {0}", writeProblem(e))
                }
            }
            onMessage(message)
        }
    }
    // Итог и ошибки — состояния с готовым текстом: окно их не копит, а передаёт сообщением и закрывается.
    LaunchedEffect(state) {
        when (val s = state) {
            is ImportState.Problem -> {
                onMessage(s.text)
                flow.dismiss()
            }
            is ImportState.Done -> {
                onMessage(tr("Импортировано. {0}", s.totals.summary()))
                flow.dismiss()
            }
            else -> Unit
        }
    }

    // Разделитель — здесь, а не в SettingsScreen: раздел вставлен туда одной строкой, а разделы настроек разделяются линейкой.
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
    Section(tr("Импорт и экспорт"))
    SettingRow(
        title = tr("Импорт из Todoist, TickTick или календаря…"),
        subtitle = tr("выгрузка .csv из Todoist или TickTick, календарь .ics"),
        onClick = { open.launch(IMPORT_MIME) },
    )
    SettingRow(
        title = tr("Экспорт в календарь (.ics)…"),
        subtitle = tr("задачи с днём, важные даты и дни рождения — для любого календаря"),
        onClick = { create.launch(CALENDAR_FILE) },
    )
    when (val s = state) {
        is ImportState.Reading -> ImportDialog(s.fileName, null, working = false, onToggle = {}, onApply = {}, onDismiss = flow::dismiss)
        is ImportState.Preview -> ImportDialog(
            s.fileName, s, working = false,
            onToggle = { holder.viewModelScope.launch(Dispatchers.IO) { flow.withDone(it) } },
            onApply = { holder.viewModelScope.launch { flow.apply() } },
            onDismiss = flow::dismiss,
        )
        is ImportState.Applying -> ImportDialog(s.preview.fileName, s.preview, working = true, onToggle = {}, onApply = {}, onDismiss = {})
        is ImportState.Idle, is ImportState.Problem, is ImportState.Done -> Unit
    }
}

/**
 * Окно импорта. Пока файл читается ([preview] = null) — имя файла и ход чтения; прочитан — отчёт, проба, переключатель
 * и кнопки. Прокручивается: строк отчёта бывает много, а экран бывает маленьким. [working] — идёт запись, кнопки не работают.
 */
@Composable
private fun ImportDialog(
    fileName: String,
    preview: ImportState.Preview?,
    working: Boolean,
    onToggle: (Boolean) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(preview?.title ?: tr("Импорт")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(fileName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (preview == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(tr("Читается файл…"))
                    }
                } else {
                    // Что не так с файлом целиком — первой строкой отчёта, предупреждением.
                    val warning = preview.report.problem
                    preview.lines.forEachIndexed { i, line ->
                        Text(line, color = if (i == 0 && warning != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(preview.verdict, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !working) { onToggle(!preview.includeDone) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(tr("Переносить выполненные и отменённые"), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                tr("закроются так же, как были закрыты там"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = preview.includeDone, onCheckedChange = onToggle, enabled = !working)
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onApply, enabled = preview?.canImport == true && !working) { Text(tr("Импортировать")) } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !working) { Text(tr("Отмена")) } },
    )
}

/**
 * [ImportFlow] лежит в хранилище активити, а не в композиции: поворот телефона с открытым окном (или пока файл читается
 * из облака) не теряет прочитанный файл и не прерывает запись. Работа идёт в [viewModelScope] — он живёт дольше композиции.
 */
private class ImportHolder(repository: PinRepository) : ViewModel() {
    val flow = ImportFlow(repository)
}

@Composable
private fun rememberImportHolder(repository: PinRepository): ImportHolder {
    val owner = LocalViewModelStoreOwner.current
    val factory = remember { viewModelFactory { initializer { ImportHolder(repository) } } }
    // Без владельца хранилища (сцена без активити) — как обычный remember, только на время этой композиции.
    return if (owner != null) viewModel<ImportHolder>(owner, factory = factory) else remember { ImportHolder(repository) }
}

/**
 * Имя выбранного документа. `documentName` из настроек отвечает «Pin.zip», когда провайдер файла не назвал, — для чужого
 * файла такое имя не годится (оно станет названием списка): тогда файл без имени.
 */
private fun importFileName(context: Context, uri: Uri): String =
    documentName(context, uri.toString()).takeIf { it != "Pin.zip" }.orEmpty()
