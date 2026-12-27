package com.sonnik.pin.ui

import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.BuildConfig.FDROID
import com.sonnik.pin.data.habitDesign
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sonnik.pin.PinApp
import android.net.Uri
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.engine.BirthdayText
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.FocusState
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.sync.SyncWorker
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.reminderKey
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.engine.tr
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.QuickDraft
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Всё, что нужно экранам. */
data class PinUi(
    val today: Long,
    val board: TodayBoard,
    /** Все неудалённые записи, включая подарки, планы и праздники. */
    val entries: Map<String, EntryEntity>,
    val settings: SettingsEntity,
    val people: List<PersonEntity> = emptyList(),
    /** События дня: праздники и напоминания о ближайших поводах. */
    val events: List<String> = emptyList(),
    /** Привычки с отметками. */
    val habits: List<HabitInfo> = emptyList(),
    /** Списки (проекты). */
    val lists: List<ListEntity> = emptyList(),
) {
    val listsById: Map<String, ListEntity> by lazy { lists.associateBy { it.id } }
    val syncConflicts by lazy { entries.values.flatMap(TaskMerge::conflicts) + com.sonnik.pin.data.RecordMerge.conflicts(people, lists) }

    val dayBoundaryMinutes: Int get() = settings.dayBoundaryMinutes

    /** Все теги записей — для подсказок при вводе. */
    val rankedTags by lazy { com.sonnik.pin.engine.Tags.ranked(entries.values.filterNot { it.deleted }.flatMap { it.tagList }) }
    val allTags: List<String> by lazy { entries.values.flatMap { it.tagList }.distinct().sorted() }
}

private val CHECK_LINE = Regex("""^(\s*)[-*+]\s+\[([ xXхХ])]\s?(.*)$""")

/**
 * Что переключили между телом [base], от которого экран считал новое, и самим новым телом [incoming]: номер строки →
 * отмечена ли. null — менялось не только состояние галочек (текст строк, их число): такую правку пишут целиком.
 */
internal fun checkboxChanges(base: String, incoming: String): Map<Int, Boolean>? {
    val before = base.split('\n')
    val after = incoming.split('\n')
    if (before.size != after.size) return null
    val changes = LinkedHashMap<Int, Boolean>()
    for (i in before.indices) {
        val a = before[i]
        val b = after[i]
        if (a == b) continue
        val x = CHECK_LINE.matchEntire(a.removeSuffix("\r")) ?: return null
        val y = CHECK_LINE.matchEntire(b.removeSuffix("\r")) ?: return null
        // Момент отметки в конце строки (« ✅ 2026-12-16T06:30:00Z») уходит вместе с галочкой — текстом пункта не считается.
        if (x.groupValues[1] != y.groupValues[1] || x.groupValues[2] == y.groupValues[2]) return null
        if (Markdown.withoutDoneMark(x.groupValues[3]) != Markdown.withoutDoneMark(y.groupValues[3])) return null
        changes[i] = y.groupValues[2] != " "
    }
    return changes
}

/** Применить к свежему телу [current] переключённые галочки [changes]; строка перестала быть чекбоксом — её не трогаем. */
internal fun applyCheckboxChanges(current: String, changes: Map<Int, Boolean>): String {
    var result = current
    for ((line, checked) in changes) {
        val now = Markdown.parse(result).filterIsInstance<Markdown.Block.Task>().firstOrNull { it.line == line }?.checked ?: continue
        if (now != checked) result = Markdown.toggleTask(result, line)
    }
    return result
}

/** Почему не скачалось обновление — словами для окна обновления. */
internal fun downloadProblem(e: Throwable?): String = when (e) {
    null -> tr("файл не скачался целиком")
    is java.net.UnknownHostException -> tr("нет связи с интернетом")
    is java.net.SocketTimeoutException, is java.net.ConnectException -> tr("GitHub не отвечает")
    // Свои слова проверщика — с типом Explained: они на языке интерфейса, и кириллицы в них может не быть.
    is com.sonnik.pin.data.UpdateChecker.Explained -> e.message ?: tr("файл не скачался целиком")
    is java.io.FileNotFoundException -> tr("файл обновления не найден на GitHub")
    is java.io.IOException -> e.message?.takeIf(::explained)?.let(::tr) ?: tr("связь прервалась")
    else -> e.message?.takeIf(::explained)?.let(::tr) ?: tr("не получилось сохранить файл")
}

/** Иное исключение объясняет неудачу само, только если текст наш (с кириллицей) — и тогда он есть в словаре; сырой текст чужого не показываем. */
private fun explained(text: String): Boolean = text.isNotBlank() && text.any { it in 'А'..'я' }

/** Файл людей читается в память целиком, а «Открыть в Pin» предлагают любому zip на телефоне: больше этого не читаем. */
internal const val MAX_PEOPLE_FILE_BYTES = 64L * 1024 * 1024

/** Прочитанный файл людей ([BirthdayText.Result]) либо понятная причина, почему не вышло. */
internal sealed interface PeopleFileRead {
    data class Ok(val parsed: BirthdayText.Result) : PeopleFileRead
    data class Problem(val reason: String) : PeopleFileRead
}

/**
 * Файл людей (.zip из «Поделиться людьми», .vcf, .txt) — не больше [limit]: больше — не список людей, а чужой архив,
 * который не место читать в память. Ошибки чтения — словами, а не «не нашлось людей».
 */
internal fun readPeopleFile(resolver: ContentResolver, uri: Uri, year: Int, limit: Long = MAX_PEOPLE_FILE_BYTES): PeopleFileRead {
    fun problem(e: Exception?) = PeopleFileRead.Problem(
        when (e) {
            is SecurityException -> tr("нет доступа к файлу")
            is java.io.FileNotFoundException -> tr("файл не найден")
            is java.io.IOException -> tr("файл не читается")
            else -> tr("не удалось открыть файл")
        },
    )
    val tooBig = PeopleFileRead.Problem(tr("файл больше 64 МБ — это не список людей"))
    // Размер знает провайдер — не читаем вовсе; не знает (или ошибается) — читаем не больше предела.
    val size = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }
    }.getOrNull()
    if (size != null && size > limit) return tooBig
    val bytes = try {
        resolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                if (out.size() + n > limit) return tooBig
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } ?: return problem(null)
    } catch (e: SecurityException) {
        return problem(e)
    } catch (e: java.io.IOException) {
        return problem(e)
    }
    return PeopleFileRead.Ok(com.sonnik.pin.engine.PeopleFile.parse(bytes, year))
}

/** Убрать документ, который не удалось записать: SAF — через провайдер, «file://» — как файл; прочее — что получится. */
internal fun deleteDocument(context: Context, uri: Uri) {
    runCatching {
        when {
            uri.scheme == "file" -> File(uri.path ?: return@runCatching).delete()
            DocumentsContract.isDocumentUri(context, uri) -> DocumentsContract.deleteDocument(context.contentResolver, uri)
            else -> context.contentResolver.delete(uri, null, null)
        }
    }
}

/**
 * Собрать архив во временном файле и только потом переписать им документ [uri] (режим «wt» обрезает прежнее содержимое —
 * повторный экспорт с тем же именем не оставит хвост от старого). Не вышло — документ удаляется: недописанная копия
 * хуже никакой, её приняли бы за резервную.
 */
internal fun exportArchive(context: Context, uri: Uri, files: List<MdFiles.File>, blobs: List<Pair<String, File>>) {
    val tmp = File.createTempFile("export", ".zip", context.cacheDir)
    try {
        tmp.outputStream().use { o -> Archive.writeSources(o, files, blobs.map { (path, f) -> path to { f.inputStream() } }) }
        try {
            val out = context.contentResolver.openOutputStream(uri, "wt") ?: error(tr("Не удалось открыть файл"))
            out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            deleteDocument(context, uri)
            throw e
        }
    } finally {
        tmp.delete()
    }
}

/**
 * Прочитать архив и убедиться, что он целый. Оборванный архив при чтении по порядку обрывается молча — поэтому целостность
 * проверяется явно, а читается он в режиме спасения: записи до первой испорченной (вложения в том числе — через [onBlob])
 * импортируются, и в [Archive.Content.brokenAt] отмечено, где чтение остановилось. Не прочиталось ни одной записи — ошибка,
 * как и прежде. [Content.missing] — сколько записей не дошло, если это известно по оглавлению архива.
 */
internal fun readArchive(context: Context, uri: Uri, onBlob: ((String, InputStream) -> Unit)? = null): Archive.Content {
    val tmp = File.createTempFile("import", ".zip", context.cacheDir)
    try {
        (context.contentResolver.openInputStream(uri) ?: error(tr("Не удалось открыть файл"))).use { input ->
            tmp.outputStream().use { input.copyTo(it) }
        }
        if (Archive.isComplete(tmp)) return tmp.inputStream().use { Archive.readContent(it, onBlob = onBlob) }
        var streamed = 0
        val content = tmp.inputStream().use { Archive.readContent(it, onBlob = onBlob?.let { save -> { path, stream -> streamed++; save(path, stream) } }, salvage = true) }
        if (content.files.isEmpty() && content.blobs.isEmpty() && streamed == 0) {
            error(tr("архив оборван — файл передан не целиком, данные из него не читаются"))
        }
        // Сколько не дошло, известно, только если оглавление архива уцелело (файл испорчен посреди, а не оборван с конца).
        val total = runCatching { java.util.zip.ZipFile(tmp).use { it.size() } }.getOrNull()
        val missing = total?.let { (it - content.files.size - content.blobs.size - content.skipped.size - streamed).coerceAtLeast(0) }
        return content.copy(brokenAt = content.brokenAt ?: "", missing = missing)
    } finally {
        tmp.delete()
    }
}

/** Что сказать в итоге импорта об оборванном архиве: после какой записи не читается и сколько записей не дошло (если известно). */
internal fun brokenNote(brokenAt: String?, missing: Int?): String {
    val at = brokenAt ?: return ""
    return (if (at.isEmpty()) tr(" Файл оборван: прочитано не всё.") else tr(" Файл оборван: после записи «{0}» не читается.", at)) +
        (missing?.takeIf { it > 0 }?.let { tr(" Не прочитано ещё записей: {0}.", it) } ?: "")
}

/** Через сколько после [now] пересчитать «сегодня», чтобы попасть сразу за границу дня [boundary]. */
internal const val BOUNDARY_GRACE_MS = 60_000L

/**
 * Пауза до пересчёта «сегодня» ([PinViewModel.refresh]): граница дня в будущем — до неё и секунда запаса. Прошедшая
 * (так выходило в ночь перевода часов осенью) — не меньше [BOUNDARY_GRACE_MS]: иначе пересчёт шёл по кругу каждые
 * две секунды — транзакция, чтение, запись настроек, виджеты.
 */
internal fun boundaryDelayMs(boundary: Long, now: Long): Long = (boundary - now).coerceAtLeast(BOUNDARY_GRACE_MS) + 1_000L

class PinViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = (app as PinApp).repository
    private val today = MutableStateFlow<Long?>(null)
    private var boundaryJob: Job? = null

    val ui: StateFlow<PinUi?> = combine(repo.allEntries, today.filterNotNull(), repo.settings, combine(repo.people, repo.lists) { p, l -> p to l }, repo.habitMarks) { all, day, settings, (people, lists), habitDone ->
        // Сборка (доска, поводы, привычки) тяжёлая на большой базе — на Default, а не на главном потоке. Сам поток
        // собирается в viewModelScope и записывает состояние на главном потоке — его читает Compose. Прежде стоял
        // flowOn(Dispatchers.Default) перед stateIn: библиотека передавала готовое значение подписчику (Main.immediate)
        // прямо с рабочего потока, и в экранных тестах тестовый Recomposer применял изменение там же — Robolectric падал
        // с CalledFromWrongThreadException (изредка, на медленных машинах CI). Второй flowOn(Main.immediate) не помогал:
        // последовательные flowOn сливаются в один с контекстом первого. На телефоне настоящий Recomposer всегда на
        // главном потоке — приложению это не мешало.
        withContext(Dispatchers.Default) {
            val list = all.filter { it.dueDay != null && !it.disabled }
            val byId = all.associateBy { it.id }
            (getApplication<Application>() as PinApp).titles = byId.mapValues { it.value.title }
            val snapshots = list.mapNotNull { it.toSnapshot() }
            // Периодическая задача, выполненная сегодня, уже стоит на следующем повторе — показываем и её сегодняшнее выполнение.
            val doneRecurring = list
                .filter { it.schedule != null && it.completedDay == day }
                .mapNotNull { e -> e.toSnapshot()?.copy(status = TaskStatus.DONE, currentDay = day, originalDay = day, rollovers = 0) }
            PinUi(
                today = day,
                board = TodayBoard.build(snapshots + doneRecurring, day, doneDayOf = { byId[it.id]?.completedDay }),
                entries = byId,
                settings = settings,
                people = people,
                events = PinRepository.occasionNotices(all, people, day).let { (holidays, notices) ->
                    // Важные даты «каждый год/месяц/неделю» — рядом с днями рождения.
                    val moments = com.sonnik.pin.engine.Moments.upcoming(all.mapNotNull { it.toMoment() }, day)
                        .map { (d, m) -> com.sonnik.pin.engine.Moments.upcomingText(d, m, day) }
                    holidays + moments + notices.map(Occasions::describe)
                },
                lists = lists,
                habits = all.filter { it.entryType == EntryType.HABIT }.sortedBy { it.createdAt }.map { e ->
                    val marks = habitDone[e.id].orEmpty()
                    e.habitDesign().let { style -> HabitInfo(e.id, e.rule, e.repeatAnchor ?: day, marks.keys, marks, style.breaks, style.icon, style.color) }
                },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val updates = (app as PinApp).updates

    /** Смена времени или пояса в открытом приложении: «сегодня» и перенос пересчитываются сразу, а не в старую границу дня. */
    private val clockChanged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { refresh() }
    }

    /** Найденное обновление — окно «Доступна новая версия». */
    val update = MutableStateFlow<ReleaseInfo?>(null)

    /** Скачивание обновления в фоне — прогресс в том же окне. */
    val updateDownload = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    private var downloadJob: Job? = null

    /** Ручная проверка («Проверяем обновления…»): окно скрыли — проверка отменяется вместе с ним. */
    private var checkJob: Job? = null

    /** Проверка при входе: её досматривает [offerPendingInstall], прежде чем открыть установщик скачанного. */
    private var startCheck: Job? = null

    /** Сколько её ждать: таймауты проверки — 10 с на соединение и 10 с на чтение. */
    private val startCheckWaitMs = 30_000L

    /** Версия, которую уже предлагали установить в этом запуске (после отказа не дёргаем до следующего входа). */
    @Volatile private var installOffered: String? = null

    /** Версия, которую пропустили в этом запуске: её установщик не открывают, даже если загрузка успела докачать файл. */
    @Volatile private var skippedVersion: String? = null

    /** Установщик предлагают по одному за раз: подряд идущие входы в приложение не открывают его дважды. */
    private val installLock = Mutex()

    init {
        viewModelScope.launch {
            // До первой правки записей: задачи с несколькими ответственными, пришедшие на версию до 1.08, должны увидеть их.
            repo.adoptResponsibles()
            repo.seedHolidays()
            repo.dedupeJournal()
        }
        // Оба действия защищены системой (protected broadcast): флаг экспорта приёмника не нужен.
        getApplication<Application>().registerReceiver(
            clockChanged,
            IntentFilter().apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) },
        )
        refresh()
        // Новая версия — окно предложения; APK качается по кнопке «Скачать», установщик — при следующем входе.
        if (!FDROID) startCheck = viewModelScope.launch { update.value = updates.checkIfDue() }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterReceiver(clockChanged) }
    }

    /** Ручная проверка: «Проверяем…», «Обновлений нет», «Не удалось» (новая версия — в [update]). */
    val updateCheck = MutableStateFlow<UpdateCheckState?>(null)

    fun checkUpdatesNow() {
        if (FDROID) return
        // «Повторить» — новая проверка вместо прежней.
        checkJob?.cancel()
        updateCheck.value = UpdateCheckState.Checking
        checkJob = viewModelScope.launch {
            val r = updates.checkNow()
            // Проверку отменили вместе с окном, а проверщик мог «проглотить» отмену и вернуть результат: он не нужен.
            ensureActive()
            when (r) {
                is com.sonnik.pin.data.UpdateChecker.Result.Available -> {
                    updateCheck.value = null
                    update.value = r.release
                }
                is com.sonnik.pin.data.UpdateChecker.Result.UpToDate ->
                    updateCheck.value = UpdateCheckState.UpToDate(updates.currentVersion, r.latest)
                is com.sonnik.pin.data.UpdateChecker.Result.Failed -> updateCheck.value = UpdateCheckState.Failed(r.reason)
            }
        }
    }

    /** «Скрыть» в окне проверки: вместе с окном отменяется и проверка — результат не всплывает через несколько секунд. */
    fun dismissUpdateCheck() {
        checkJob?.cancel()
        checkJob = null
        updateCheck.value = null
    }

    val currentVersion: String get() = updates.currentVersion

    /** Скачать APK в фоне; окно можно закрыть — скачивание продолжится. */
    fun downloadUpdate(release: ReleaseInfo) {
        startUpdateDownload(release)
    }

    private fun startUpdateDownload(release: ReleaseInfo) {
        if (FDROID) return
        if (downloadJob?.isActive == true) return
        updateDownload.value = UpdateDownloadState.Downloading(0, release.apkBytes)
        downloadJob = viewModelScope.launch {
            var failure: Throwable? = null
            // Файлы скачанного обновления — на диске: проверить и скачать можно не на главном потоке.
            val file = withContext(Dispatchers.IO) {
                // Уже скачано (в прошлый запуск) — заново не тянем.
                updates.downloaded(release.version)?.let { return@withContext it }
                // Без сети или при обрыве `download` бросает исключение: оно не должно ронять приложение — окно покажет причину.
                runCatching { updates.download(release) { bytes, total -> updateDownload.value = UpdateDownloadState.Downloading(bytes, total) } }
                    .onFailure { if (it is CancellationException) throw it else failure = it }
                    .getOrNull()
            }
            // «Пропустить» во время загрузки: результат больше не нужен.
            if (skippedVersion == release.version) return@launch
            when {
                file != null -> updateDownload.value = UpdateDownloadState.Ready(file.length())
                updateDownload.value !is UpdateDownloadState.Failed -> {
                    val reason = downloadProblem(failure)
                    updateDownload.value = UpdateDownloadState.Failed(reason)
                    // Окно уже скрыли («Скрыть» во время загрузки): иначе о неудаче никто не узнает — само оно вернётся
                    // только на следующей проверке.
                    if (update.value == null) {
                        message.value = tr("Обновление не скачалось ({0}). Проверьте интернет и запустите загрузку заново — «Проверить сейчас» в настройках.", reason)
                    }
                }
            }
        }
    }

    /** Кнопка «Установить» в окне обновления. */
    fun installUpdate(release: ReleaseInfo) {
        if (FDROID) return
        viewModelScope.launch(Dispatchers.IO) {
            installLock.withLock {
                updates.downloaded(release.version)?.let {
                    installOffered = release.version
                    updates.install(it)
                }
            }
        }
    }

    /**
     * При входе в приложение: если обновление уже скачано — открыть штатный установщик.
     * Раз за запуск: отказ от установщика не зацикливается, следующая попытка — при следующем входе.
     * Установщик открывается только здесь: по окончании загрузки он не выскакивает поверх того, что делают, —
     * окно обещает «при следующем входе».
     *
     * Сначала досматривается проверка при входе: пока она идёт, неизвестно, не вышел ли выпуск новее скачанного
     * (тогда ждут уже его — [UpdateChecker.checkIfDue]). Без сети проверка кончается за свои таймауты, и скачанное
     * предлагают как прежде.
     */
    fun offerPendingInstall() {
        if (FDROID) return
        viewModelScope.launch(Dispatchers.IO) {
            installLock.withLock {
                startCheck?.takeIf { it.isActive }?.let { withTimeoutOrNull(startCheckWaitMs) { it.join() } }
                updates.clearPendingIfStale()
                // Версия, которую ядро всё ещё ждёт к установке: пропущенная им уже снята вместе с файлом.
                val version = updates.wantedPending() ?: return@withLock
                // Пропущенную версию не ставят, даже если загрузка успела докачать файл уже после «Пропустить».
                if (version == skippedVersion || installOffered == version) return@withLock
                val file = updates.downloaded(version) ?: return@withLock
                installOffered = version
                updates.install(file)
            }
        }
    }

    fun skipUpdate(release: ReleaseInfo) {
        skippedVersion = release.version
        val job = downloadJob
        downloadJob = null
        updateDownload.value = UpdateDownloadState.Idle
        updates.skip(release)
        update.value = null
        // Чтение сети блокирующее и могло не остановиться в ту же секунду: когда оно кончится, ожидание установки снимается
        // ещё раз — иначе записанная им версия открыла бы установщик при следующем входе.
        if (job != null) {
            job.cancel()
            viewModelScope.launch {
                job.join()
                if (skippedVersion == release.version) updates.skip(release)
            }
        }
    }

    /** Досчитать перенос и обновить «сегодня»; заодно взвести обновление на следующую границу дня. */
    fun refresh() {
        viewModelScope.launch {
            repo.rollover()
            val day = repo.logicalDay()
            today.value = day.today()
            boundaryJob?.cancel()
            boundaryJob = viewModelScope.launch {
                // Граница уже прошла (перевели часы) — пересчёт через минуту от будущего времени, а не по кругу.
                delay(boundaryDelayMs(day.nextBoundary(), System.currentTimeMillis()))
                refresh()
            }
        }
    }

    /** Журнал для статистики — окном два года: «Итоги» показывают максимум год, а весь журнал растёт бесконечно. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val statEvents: StateFlow<List<StatEvent>> = today.filterNotNull().flatMapLatest { day ->
        repo.journalSince(day - 730).map { list ->
            list.map { StatEvent(it.entryId, it.event, it.day, EntryType.parse(it.kind) ?: EntryType.ONE_TIME, it.priority, it.rollovers, it.onTime, it.occurrenceDay, it.itemsDone, it.itemsTotal, it.at) }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Выполнения за отрезок дней — для календаря. */
    fun doneBetween(from: Long, to: Long): Flow<List<JournalEntity>> = repo.doneBetween(from, to)

    /** История повторов по задачам, которые открывали в редакторе: поток на задачу, живёт, пока экран открыт. */
    private val histories = java.util.concurrent.ConcurrentHashMap<String, StateFlow<OccurrenceHistory>>()

    fun history(entryId: String): StateFlow<OccurrenceHistory> = histories.getOrPut(entryId) {
        repo.history(entryId).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OccurrenceHistory(emptyList()))
    }

    fun save(id: String?, draft: TaskDraft) {
        viewModelScope.launch {
            // Правка досчитывает перенос сама (Repository.update); новой задаче с прошедшим днём он нужен отдельно.
            if (id == null) {
                repo.create(draft)
                repo.rollover()
            } else {
                repo.update(id, draft)?.let { movedTask.value = it }
            }
        }
    }

    /**
     * «Отметить выполненной» / «Вернуть в невыполненные» из редактора: сперва сохраняет набранное (иначе правки, сделанные
     * в редакторе, пропадали), затем отметка — уже по сохранённой записи, одной транзакцией, как в Windows
     * (Edits.saveAndToggle): у периодической задачи в «completedBody» уходит уже поправленное описание.
     * [draft] = null — поля не трогали: запись не правится, иначе снятие отметки не вернуло бы галочки выполненного повтора.
     */
    fun saveAndToggle(id: String, draft: TaskDraft?, done: Boolean) {
        viewModelScope.launch {
            repo.saveAndToggle(id, draft, done)
            undoDone.value = if (done) (draft?.title ?: ui.value?.entries?.get(id)?.title)?.let { id to it } else null
            undoFail.value = null
        }
    }

    /** Черновик, с которого начинает полный редактор: набранное в панели быстрой правки («Развернуть»); читается один раз. */
    var editorDraft: TaskDraft? = null

    /** Быстрое добавление: «@дом» кладёт в список (создаёт, если такого нет). */
    fun quickAdd(d: QuickDraft) {
        viewModelScope.launch {
            repo.quickAdd(d)
            repo.rollover()
        }
    }

    /** План импорта людей из файла — окно с выбором. */
    val peopleImport = MutableStateFlow<List<Pair<com.sonnik.pin.engine.SharedPerson, com.sonnik.pin.engine.ImportAction>>?>(null)

    /** Прочитать файл людей (.zip из «Поделиться людьми», .vcf или .txt) и показать, кого можно добавить. */
    fun loadPeopleFile(uri: Uri) {
        viewModelScope.launch {
            val read = withContext(Dispatchers.IO) {
                readPeopleFile(getApplication<Application>().contentResolver, uri, java.time.LocalDate.now().year)
            }
            if (read is PeopleFileRead.Problem) {
                importSkipped = emptyList()
                message.value = tr("Не удалось прочитать файл: {0}.", read.reason)
                return@launch
            }
            val parsed = (read as PeopleFileRead.Ok).parsed
            importSkipped = parsed.skipped
            val people = parsed.people
            if (people.isEmpty()) {
                message.value = tr("В файле не нашлось людей. Подойдёт .zip или .vcf из «Поделиться людьми», .vcf из «Контактов» или .txt, где на каждой строке имя и дата: «Аня 10.11.1997».")
            } else {
                peopleImport.value = com.sonnik.pin.engine.PeopleImport.plan(repo.peopleBirthdays(), people)
            }
        }
    }

    /** Номера строк .txt без даты — сказать о них после импорта. */
    private var importSkipped: List<Int> = emptyList()

    fun importPeople(selected: List<com.sonnik.pin.engine.SharedPerson>) {
        peopleImport.value = null
        viewModelScope.launch {
            val n = repo.importPeople(selected)
            val skipped = importSkipped.takeIf { it.isNotEmpty() }
                ?.let { tr(" Строки без даты пропущены: {0}{1}", it.take(10).joinToString(", "), if (it.size > 10) "…" else ".") }
                .orEmpty()
            message.value = (if (n == 0) tr("Никого нового — все уже есть.") else tr("Добавлено: {0}.", n)) + skipped
        }
    }

    /** Записать выбранных людей в .zip (внутри .vcf) и открыть «Поделиться» (мессенджер, почта, Диск). */
    fun sharePeople(ids: Collection<String>) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val people = repo.sharedPeople(ids)
            if (people.isEmpty()) return@launch
            val file = withContext(Dispatchers.IO) {
                val dir = java.io.File(app.cacheDir, "shared").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                // .zip, а не .vcf: Telegram и другие мессенджеры превращают .vcf в карточку контакта и теряют дни рождения.
                java.io.File(dir, com.sonnik.pin.engine.PeopleFile.fileName(people))
                    .apply { writeBytes(com.sonnik.pin.engine.PeopleFile.zip(people)) }
            }
            val uri = androidx.core.content.FileProvider.getUriForFile(app, "com.sonnik.pin.files", file)
            val send = android.content.Intent(android.content.Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                .putExtra(android.content.Intent.EXTRA_SUBJECT, tr("Дни рождения из Pin"))
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = android.content.Intent.createChooser(send, tr("Поделиться людьми"))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(chooser) }
        }
    }

    /** Приложить файл к задаче (из «Файлов», галереи и т. п.). */
    fun addAttachment(entryId: String, uri: Uri) {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = runCatching {
                val (name, bytes) = readNoteAttachment(app, uri)
                repo.addAttachment(entryId, name, bytes)
            }
            result.exceptionOrNull()?.let { message.value = tr("Не удалось приложить файл: {0}", it.message) }
        }
    }

    fun removeAttachment(entryId: String, attachmentId: String) {
        viewModelScope.launch { repo.removeAttachment(entryId, attachmentId) }
    }

    /**
     * Комментарий: к подпункту [item] (текст пункта описания) или к задаче целиком (null). Сохраняется сразу. [of] — день повтора
     * периодической задачи, к которому относится комментарий; null — её текущий повтор (у разовой задачи один).
     */
    fun addComment(id: String, text: String, item: String? = null, of: Long? = null) {
        viewModelScope.launch { repo.addComment(id, text, item, of) }
    }

    /** Удалить комментарий [gone] задачи (какой именно — решает экран). */
    fun deleteComment(id: String, gone: com.sonnik.pin.engine.TaskComment) {
        viewModelScope.launch { repo.deleteComment(id, gone) }
    }

    /** Открыть вложение в подходящем приложении (просмотр фото, PDF и т. п.). */
    fun openAttachment(a: com.sonnik.pin.engine.Attachment) {
        val app = getApplication<Application>()
        val file = repo.attachmentFile(a)
        if (file == null || !file.isFile) {
            message.value = tr("Файла «{0}» пока нет на этом телефоне — он придёт со следующей синхронизацией.", a.name)
            return
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(app, "com.sonnik.pin.files", file)
        val view = android.content.Intent(android.content.Intent.ACTION_VIEW)
            .setDataAndType(uri, a.mime)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { app.startActivity(view) }
            .onFailure { message.value = tr("Нет приложения, чтобы открыть «{0}».", a.name) }
    }

    /** Перерисовать виджеты (после смены прозрачности). */
    fun refreshWidgets() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            runCatching { com.sonnik.pin.widget.TodayWidget.refresh(app, repo) }
            runCatching { com.sonnik.pin.widget.CalendarWidget.refresh(app, repo) }
        }
    }

    /** Пересчитать будильник уведомлений (например, после включения или выключения привычек). */
    fun rescheduleNotifications() {
        viewModelScope.launch(Dispatchers.IO) { runCatching { com.sonnik.pin.notify.Notifier.deliver(getApplication(), repo) } }
    }

    /** Правки описания, ждущие подтверждения из базы: от какого тела экран считал новое при быстрых тапах подряд. */
    private val bodyEdits = HashMap<String, BodyEdit>()

    private class BodyEdit(val bodies: MutableList<String> = ArrayList(), var at: Long = 0)

    /** Тело, от которого экран посчитал [body]: снимок `ui` или более ранняя правка того же описания. null — не понять. */
    private fun bodyBase(id: String, body: String): String? {
        val now = System.currentTimeMillis()
        // Подтверждённые правки (пришли из базы) здесь не нужны: запись живёт минуту — дольше галочку не переключают.
        bodyEdits.entries.removeAll { now - it.value.at > 60_000 }
        val candidates = ArrayList<String>()
        ui.value?.entries?.get(id)?.body?.let(candidates::add)
        candidates += bodyEdits[id]?.bodies.orEmpty()
        // Один тап переключает ровно одну галочку; такой кандидат надёжнее прочих.
        return candidates.firstOrNull { checkboxChanges(it, body)?.size == 1 }
            ?: candidates.firstOrNull { it != body && checkboxChanges(it, body) != null }
    }

    /**
     * Отметка пункта прямо в строке задачи. Экран считает новое тело от снимка `ui`, а не от записи: пока база не ответила,
     * второй тап приходит от старого снимка и по-старому затирал первый. Поэтому в транзакции поверх свежей записи меняются
     * только те галочки, которые переключили ([checkboxChanges]).
     */
    fun setBody(id: String, body: String) {
        val base = bodyBase(id, body)
        val edit = bodyEdits.getOrPut(id) { BodyEdit() }
        edit.at = System.currentTimeMillis()
        if (edit.bodies.isEmpty()) edit.bodies += listOfNotNull(base)
        edit.bodies += body
        while (edit.bodies.size > 16) edit.bodies.removeAt(if (base == null) 0 else 1)
        viewModelScope.launch {
            repo.setBody(id) { current ->
                val changes = base?.let { checkboxChanges(it, body) }
                // Базу не нашли (менялся не только флажок или снимок уже другой) — как раньше: описание целиком.
                if (changes != null) applyCheckboxChanges(current, changes) else body
            }
        }
    }

    fun setImportant(id: String, important: Boolean) {
        viewModelScope.launch { repo.setPriority(id, if (important) com.sonnik.pin.engine.Priority.HIGH else com.sonnik.pin.engine.Priority.NORMAL) }
    }

    fun saveList(id: String?, name: String, color: ListColor) {
        viewModelScope.launch { repo.saveList(id, name, color) }
    }

    fun deleteList(id: String) {
        viewModelScope.launch { repo.deleteList(id) }
    }

    /** «Не получилось выполнить»: разовая закрывается, у повторяющейся закрывается только сегодняшний повтор. */
    fun fail(id: String) {
        viewModelScope.launch {
            val oneTime = repo.fail(id)
            undoDone.value = null
            // Вернуть можно только разовую: у периодической закрытый повтор уже сменился следующим.
            undoFail.value = if (oneTime) ui.value?.entries?.get(id)?.let { id to it.title } else null
        }
    }

    /** «Вернуть» на плашке после «Не получилось». */
    fun unfail(id: String) {
        viewModelScope.launch { repo.unfail(id) }
    }

    fun delete(id: String) {
        viewModelScope.launch { repo.delete(id) }
    }

    fun setDone(id: String, done: Boolean) {
        viewModelScope.launch {
            repo.setDone(id, done)
            undoDone.value = if (done) ui.value?.entries?.get(id)?.let { id to it.title } else null
            undoFail.value = null
        }
    }

    /** Только что отмеченная задача — для «Отменить» внизу экрана. */
    val undoDone = MutableStateFlow<Pair<String, String>?>(null)

    /** Только что закрытая как «Не получилось» разовая задача — для «Вернуть» внизу экрана. */
    val undoFail = MutableStateFlow<Pair<String, String>?>(null)

    fun setDayBoundary(minutes: Int) {
        viewModelScope.launch {
            repo.setDayBoundary(minutes)
            refresh()
        }
    }

    fun savePerson(
        id: String?, name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>,
        contacts: com.sonnik.pin.data.ContactDraft? = null,
    ) {
        viewModelScope.launch {
            try {
                repo.savePerson(id, name, relation, note, birthday, remindDays, contacts)
            } catch (e: IllegalArgumentException) {
                message.value = e.message
            }
        }
    }

    fun deletePerson(id: String) {
        viewModelScope.launch { repo.deletePerson(id) }
    }

    fun saveGift(id: String?, draft: RecordEdits.GiftDraft) {
        viewModelScope.launch { repo.saveGift(id, draft) }
    }

    fun setGiftStatus(id: String, status: GiftStatus) {
        viewModelScope.launch { repo.setGiftStatus(id, status) }
    }

    fun saveMoment(
        id: String?, title: String, body: String, day: Long, end: Long?, tags: List<String>, group: String?, ongoing: Boolean,
        remind: com.sonnik.pin.engine.Moments.Remind?,
    ) {
        viewModelScope.launch { repo.saveMoment(id, title, body, day, end, tags, group, ongoing, remind) }
    }

    internal suspend fun importChatNotes(notes: List<com.sonnik.pin.data.ChatNote>) = repo.importChatNotes(notes)

    val noteEvents = repo.journalAll
    private val noteWrites = kotlinx.coroutines.sync.Mutex()
    fun saveNote(edit: com.sonnik.pin.data.NoteEdit) {
        viewModelScope.launch {
            noteWrites.lock()
            try { repo.saveNote(edit) }
            catch (e: Exception) { message.value = tr("Не удалось сохранить заметку") }
            finally { noteWrites.unlock() }
        }
    }

    fun savePlan(id: String?, title: String, body: String, scope: PlanScope, tags: List<String>) {
        viewModelScope.launch { repo.savePlan(id, title, body, scope, tags) }
    }

    fun planToTask(id: String, day: Long, time: Int?, title: String, body: String, scope: PlanScope, tags: List<String>) {
        viewModelScope.launch {
            repo.savePlan(id, title, body, scope, tags)
            repo.planToTask(id, day, time)
        }
    }

    fun saveHoliday(id: String?, title: String, month: Int, day: Int) {
        viewModelScope.launch { repo.saveHoliday(id, title, month, day, listOf(1)) }
    }

    fun setDisabled(id: String, disabled: Boolean) {
        viewModelScope.launch { repo.setDisabled(id, disabled) }
    }

    /** Сообщение для пользователя (итог экспорта, импорта, синхронизации). */
    val message = MutableStateFlow<String?>(null)

    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            message.value = try {
                // Формирование файлов — чистый счёт по всем записям и всему журналу: не на главном потоке.
                val (files, blobs) = withContext(Dispatchers.Default) { repo.exportFiles() to repo.blobFiles() }
                withContext(Dispatchers.IO) { exportArchive(getApplication(), uri, files, blobs) }
                tr("Сохранено файлов: {0}.", files.size)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tr("Экспорт не удался: {0}", e.message ?: tr("не удалось записать файл"))
            }
        }
    }

    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            message.value = try {
                // Оборванный архив читается до первого обрыва: целые записи импортируются, а в итоге говорится, что файл оборван.
                val content = withContext(Dispatchers.IO) {
                    readArchive(getApplication(), uri) { path, stream -> repo.importBlob(path, stream) }
                }
                val files = content.files
                if (files.isEmpty()) error(tr("в архиве нет .md-файлов"))
                // Слишком большой файл не отбрасывается молча: сколько пропущено — в итогах.
                repo.importFiles(files).describe() + "." + (if (content.skipped.isNotEmpty()) tr(" Пропущено файлов: {0}.", content.skipped.size) else "") +
                    brokenNote(content.brokenAt, content.missing)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tr("Импорт не удался: {0}", e.message ?: tr("не удалось прочитать файл"))
            }
        }
    }

    fun driveConnected() {
        viewModelScope.launch {
            repo.updateSettings { it.copy(syncEnabled = true, lastSyncError = null) }
            SyncWorker.schedule(getApplication())
            SyncWorker.requestSoon(getApplication(), delaySeconds = 0)
            message.value = tr("Google Диск подключён. Первая синхронизация уже идёт — папка «Pin» появится на Диске.")
        }
    }

    fun driveDisconnect() {
        viewModelScope.launch {
            repo.updateSettings { it.copy(syncEnabled = false, lastSyncError = null) }
            SyncWorker.cancel(getApplication())
        }
    }

    fun resolveConflict(conflict: com.sonnik.pin.data.SyncConflict, index: Int) {
        viewModelScope.launch {
            if (!repo.resolveConflict(conflict, index)) message.value = tr("Версии изменились. Сравните их ещё раз.")
        }
    }

    fun syncNow() {
        SyncWorker.requestSoon(getApplication(), delaySeconds = 0)
        message.value = tr("Синхронизация запущена.")
    }

    val movedTask = MutableStateFlow<Pair<EntryEntity, EntryEntity>?>(null)

    internal val pendingMove = MutableStateFlow<NoticeMove?>(null)

    fun moveTask(id: String, day: Long, minute: Int?, reason: String, expected: String? = null) {
        viewModelScope.launch { movedTask.value = repo.reschedule(id, day, minute, expected = expected, reason = reason) }
    }

    fun undoMove(before: EntryEntity, after: EntryEntity) {
        viewModelScope.launch { repo.restoreMove(before, after) }
    }

    fun review(id: String, action: ReviewAction) {
        viewModelScope.launch {
            val move = repo.review(id, action)
            if (move != null) movedTask.value = move
        }
    }

    /** День, который надо открыть в календаре (нажатие на день в виджете). */
    val calendarJump = MutableStateFlow<Long?>(null)

    /** Открыть экран по просьбе извне (кнопка в уведомлении): «review» — разбор дня. */
    val pendingScreen = MutableStateFlow<String?>(null)

    fun saveHabit(id: String?, title: String, rule: RepeatRule?, remindAt: Int?, design: com.sonnik.pin.data.HabitDesign? = null) {
        viewModelScope.launch { repo.saveHabit(id, title, rule, remindAt, design) }
    }

    fun toggleHabit(id: String, day: Long) {
        viewModelScope.launch { repo.toggleHabit(id, day) }
    }

    /** Фокус-таймер. */
    val focus: StateFlow<FocusState?> = (app as PinApp).focus.state
    /** Задача, для которой открыт экран фокуса. */
    val focusTask = MutableStateFlow<String?>(null)

    fun startFocus(taskId: String?) = (getApplication<Application>() as PinApp).focus.start(taskId)
    fun stopFocus() {
        (getApplication<Application>() as PinApp).focus.stop()
    }

    fun updateSettings(change: (SettingsEntity) -> SettingsEntity) {
        viewModelScope.launch { repo.updateSettings(change) }
    }
}

/** Уведомление может устареть и до открытия окна, и во время ввода. Вторая проверка — в транзакции Room. */
internal data class NoticeMove(val id: String, val revision: String) {
    fun ask(entry: EntryEntity?, day: Long, prompt: MovePrompt, onConfirm: (String) -> Unit) {
        if (entry == null || entry.id != id || entry.deleted || entry.disabled || entry.entryStatus != TaskStatus.OPEN) return
        if (entry.dueDay == null || entry.dueDay == day || entry.toSnapshot()?.reminderKey != revision) return
        prompt.ask(entry, day, entry.timeMinutes, onConfirm)
    }
}


internal suspend fun readNoteAttachment(app: Application, uri: Uri): Pair<String, ByteArray> {
    val name = withContext(Dispatchers.IO) {
        app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    } ?: uri.lastPathSegment?.substringAfterLast('/') ?: tr("файл")
    val bytes = withContext(Dispatchers.IO) {
        app.contentResolver.openInputStream(uri)?.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > com.sonnik.pin.engine.Attachments.MAX_BYTES) error(tr("файл больше 10 МБ"))
            }
            out.toByteArray()
        } ?: error(tr("не удалось открыть файл"))
    }
    return name to bytes
}
