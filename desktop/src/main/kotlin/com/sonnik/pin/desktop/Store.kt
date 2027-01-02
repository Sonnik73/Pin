package com.sonnik.pin.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFile
import com.sonnik.pin.data.SharedFileSecret
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.FileNotFoundException
import java.io.RandomAccessFile
import java.time.ZoneId
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Прочитанный файл: содержимое и время изменения файла. */
data class Loaded(val data: PinData?, val modified: Long)

/**
 * Отпечаток файла — время изменения и размер: по ним узнают, что файл менялся снаружи. Одного времени мало: у файловой
 * системы шаг — от миллисекунды до двух секунд (флешка), и запись другого компьютера в ту же секунду оставалась незамеченной.
 */
data class FileStamp(val modified: Long, val size: Long) {
    companion object {
        /** Файла нет или папка не отвечает. */
        val NONE = FileStamp(0L, 0L)

        /** Ещё не читали и не писали в этом поколении. */
        val UNKNOWN = FileStamp(-1L, -1L)
    }
}

/** Сколько ждать ответа общей папки перед обращением к файлу: выключенный компьютер с ней отвечает отказом лишь через десятки секунд, а то и не отвечает вовсе. */
internal const val FOLDER_TIMEOUT_MS = 10_000L

/** Потолок одного чтения или записи: большое вложение по медленной сети тянется долго, но кончается. */
internal const val FILE_TIMEOUT_MS = 5 * 60_000L

/**
 * Как часто сверять содержимое файла, когда время и размер те же: запись другого компьютера в ту же секунду и тем же
 * размером (флешка, сетевая папка с шагом в секунду) отличается только содержимым. Сверка — чтение всего файла: на 31 МБ
 * это десятые доли секунды с диска и секунды по медленной сети, поэтому чаще раза в десять минут её не делают.
 */
internal const val CONTENT_CHECK_MS = 10 * 60_000L

/** Сколько общий файл ждёт готовую упаковку от полосы копии, прежде чем упаковать сам. */
internal const val PACK_WAIT_MS = 30_000L

/** Сколько подряд неудач одного рода (тиков по 3 секунды) значит, что файл испорчен, а не недокачан. */
internal const val REPAIR_AFTER = 20

/** Род неудачи чтения: счётчик ведёт только подряд идущие неудачи одного рода. */
internal enum class ReadFailure { MISSING, BUSY, DAMAGED, PARTIAL }

/** Понятная причина сбоя: текст исключения или имя класса; null — ответа не дождались. */
internal fun Throwable?.reason(): String = when (this) {
    null -> tr("папка не отвечает")
    else -> message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}

/** Есть ли в данных хоть что-нибудь: пустой файл рядом с такими данными — не пустой Pin, а беда. */
internal fun PinData?.hasRecords(): Boolean =
    this != null && (entries.isNotEmpty() || people.isNotEmpty() || lists.isNotEmpty() || journal.isNotEmpty())

/**
 * Почему правку применить не к чему: данных ещё нет. Копия читается — о ней и говорят; иначе файл ещё не поддался
 * ([fileProblem] — о беде с ним уже сказано плашкой) или связи с ним нет ([offline]).
 */
internal fun notSavedReason(copyReading: Boolean, offline: Boolean, fileProblem: Boolean): String = when {
    copyReading -> tr("копия на этом компьютере ещё читается")
    fileProblem -> tr("файл не читается")
    offline -> tr("нет связи с файлом")
    else -> tr("файл ещё читается")
}

/**
 * Обращения к общему файлу — за одной дверью: так хранилище не зависит от диска, а тест подставляет медленный
 * или висящий.
 */
open class FileGate {
    /** Отпечаток файла ([FileStamp.NONE] — файла нет или папка не отвечает). */
    open fun stamp(file: File): FileStamp = if (file.isFile) FileStamp(file.lastModified(), file.length()) else FileStamp.NONE
    open fun read(file: File): ByteArray = PinFileIo.readLocked(file)
    open fun <T> update(file: File, transform: (ByteArray) -> Pair<T, ByteArray>): T = PinFileIo.update(file, transform)

    /** Папка файла на месте. */
    open fun folderThere(file: File): Boolean = file.parentFile?.isDirectory == true
}

/**
 * Pin.zip на компьютере: чтение при каждом изменении файла (телефон синхронизировался) и запись правок.
 *
 * - Правка применяется к данным сразу, в момент [commit], и тут же пишется в копию на этом компьютере; общий файл
 *   обслуживается следом, одной очередью (исполнитель): недоступная папка не держит ни экран, ни состояние.
 *   Чтение, начатое до правки, её не затирает: правка сливается с файлом при записи.
 * - Упаковка архива одна на правку: её делает полоса копии, а общий файл берёт готовые байты, если файл с тех пор
 *   не менялся и слияние с ним ничего не меняет. Копия записывается раньше общей попытки, и после записи в файл
 *   архив копии не переписывается — меняется только пометка «ждёт записи».
 * - Перед записью файл перечитывается и сливается с правками (задачи — по полям), чтобы не затереть
 *   то, что телефон успел записать.
 * - Файл перезаписывается на месте, как это делает телефон: Google Диск сохраняет у него тот же идентификатор,
 *   и ссылка на файл в телефоне не ломается. Открываем без обрезки — если файл занят, он остаётся целым.
 * - Google Диск ненадолго занимает файл, пока выгружает или скачивает его. Тогда чтение и запись тихо
 *   повторяются каждые несколько секунд, а несохранённые правки остаются в памяти и не теряются при
 *   перечитывании. Сообщение появляется, только если беда не проходит.
 * - Смена файла — новое поколение: результат чтения или записи прежнего файла, вернувшийся позже, отбрасывается.
 * - Копия при старте и смене файла читается в фоне: окно показывают сразу, данные приходят, когда прочитались;
 *   правка, пришедшая раньше ([commitWhenRead]), ждёт данных.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PinStore(
    private val scope: CoroutineScope,
    zone: ZoneId = ZoneId.systemDefault(),
    /** Копия на компьютере — подменяется в тестах. */
    private val local: LocalCopy = LocalCopy(),
    initialPath: String? = DesktopPrefs.path,
    /** Часовой пояс поставщиком: программа живёт в трее днями, и пояс может смениться. Нет — остаётся значением [zone]. */
    zoneNow: (() -> ZoneId)? = null,
    private val gate: FileGate = FileGate(),
    /** Сообщение пользователю уведомлением Windows — о починке испорченного файла. */
    private val notify: (title: String, text: String) -> Unit = { title, text -> Notifier.show(title, text) },
    private val folderTimeoutMs: Long = FOLDER_TIMEOUT_MS,
    private val fileTimeoutMs: Long = FILE_TIMEOUT_MS,
    /** Часы — подменяются в тестах (сверка содержимого раз в [CONTENT_CHECK_MS]). */
    private val now: () -> Long = System::currentTimeMillis,
    /** Упаковка архива из данных; подменяется, чтобы сосчитать упаковки на одну правку. */
    private val pack: (PinData, ZoneId) -> ByteArray = { d, z -> Edits.toBytes(d, z) },
    /**
     * Пароль общего файла на этом компьютере: чтение раскрывает файл им, запись закрывает им ([SharedFile.open], [SharedFile.seal]).
     * В тестах — в памяти.
     */
    private val secret: SharedFileSecret = SharedFilePassword,
    /** Запоминание файла — последним параметром: его подменяют замыкающей фигурной скобкой, не называя. */
    private val rememberPath: (String) -> Unit = { DesktopPrefs.path = it },
) {
    private val zoneAt: () -> ZoneId = zoneNow ?: { zone }

    var path by mutableStateOf(initialPath)
        private set
    var loaded by mutableStateOf<Loaded?>(null)
        private set
    /** Сообщение о затянувшейся беде с файлом; null — всё хорошо. Только о файле: у плашки есть «Повторить» (перечитать). */
    var problem by mutableStateOf<String?>(null)
        private set
    /**
     * Краткое сообщение о правке, которая не применилась: правило отказало (предел вложений) или данных ещё нет.
     * Это не беда с файлом — без «Повторить», уходит само или при следующем действии.
     */
    var editNotice by mutableStateOf<String?>(null)
        private set
    /** Беда с копией на этом компьютере: не записалась или не читается. Копия — последняя защита правок, поэтому о ней говорят отдельно. */
    private var activeCopyProblem by mutableStateOf<String?>(null)
    private var previousCopyProblem by mutableStateOf<String?>(null)
    val copyProblem: String? get() = previousCopyProblem ?: activeCopyProblem
    /** Неподтверждённая копия прошлого профиля влияет на выход и автообновление, но не на статус открытого файла. */
    internal val previousCopyPending: Boolean get() = locked { spares.isNotEmpty() }
    /** Есть правки, ещё не записанные в файл. */
    var unsaved by mutableStateOf(false)
        private set
    /** Общий файл сейчас недоступен (выключен компьютер с папкой, нет сети) — работаем с копией на этом компьютере. */
    var offline by mutableStateOf(false)
        private set
    /** С какого момента нет связи с файлом. */
    var offlineSince by mutableStateOf<Long?>(null)
        private set
    /** Копия на этом компьютере читается в фоне: на экране пока ничего нет, данные придут, когда прочитаются. */
    var readingCopy by mutableStateOf(false)
        private set
    /** Идёт ли работа с файлом или копией (исполнитель или запись копии) — для замера нагрузкой. */
    internal val busy: Boolean get() = locked {
        copyJob?.isActive == true || worker?.isActive == true || spares.values.any { it.job?.isActive == true }
    }
    /** Данные на экране есть: правку можно применить. */
    internal val hasData: Boolean get() = locked { loaded?.data != null }

    /** Состояние ниже меняется только под ним — коротко, без обращений к диску: исполнитель, правки и смена файла не мешают друг другу. */
    private val stateLock = Any()
    private var knownStamp = FileStamp.UNKNOWN
    /** Когда содержимое файла сверяли или читали (записывали) в последний раз — сверку повторяют не чаще раза в [CONTENT_CHECK_MS]. */
    private var checkedAt = 0L
    /** Байты файла, прочитанные или записанные последними, и данные в них: если файл с тех пор не менялся, не разбираем его снова. */
    private var lastFile: Pair<ByteArray, PinData>? = null
    /** Общий файл в этом поколении уже читался или писался — позднейшая копия его данные не подменяют. */
    private var fileRead = false
    /** Правки, которые не удалось записать: данные целиком и снятые отметки журнала. */
    private var pending: PinData? = null
    private var readFailure: ReadFailure? = null
    private var readFailures = 0
    private var writeFailures = 0
    /**
     * Общий файл закрыт паролем, а раскрыть его на этом компьютере нечем: его не перечитывают и не пытаются записать
     * каждые три секунды — правки ждут в копии, плашка говорит, что сделать. Пароль зададут — [reload].
     */
    private var fileLockedOut = false
    /** Поколение файла: меняется при смене файла и перечитывании — результаты прежнего поколения не принимаются. */
    private var generation = 0
    /** Сколько правок применено: чтение, начатое до правки, не подменяет данные после неё. */
    private var editSeq = 0L
    /** Идёт починка испорченного файла; [rescued] — сколько записей спасено из самого файла. */
    private class Repair(val rescued: Int)
    private var repairing: Repair? = null
    /** Байты копии, с которыми программа стартовала: файл с тем же содержимым не пересобирает данные повторно. */
    private var copyBytes: ByteArray? = null
    /** Что лежит в копии на диске: данные и ждут ли они записи. */
    private var copyHolds: Pair<PinData, Boolean>? = null
    /** Байты, которые лежат в архиве копии прямо сейчас (записаны нами или прочитаны при старте), если известны. */
    private var copyWritten: ByteArray? = null
    /** Готовый архив с данными файла — чтобы не упаковывать копию второй раз; null — упаковать из данных. */
    private var copyEncoded: ByteArray? = null
    /** Упакованная правка — общий файл берёт эти байты вместо своей упаковки. */
    private class Packed(val data: PinData, val bytes: ByteArray, val zone: ZoneId)
    private var packed: Packed? = null
    /** Какую правку полоса копии упаковывает прямо сейчас. */
    private var packing: PinData? = null
    private var worker: Job? = null
    private var copyJob: Job? = null

    /** Последние правки закрытых профилей храним до подтверждения записи их копий. Под stateLock. */
    private class Spare(val data: PinData, val zone: ZoneId) {
        var job: Job? = null
        var error: String? = null
    }
    private val spares = mutableMapOf<String, Spare>()
    /** После последней проверки очереди поступил ещё один запрос на запись копии. */
    private var copyRequested = false
    /** Поколение чтения копии: меняется при смене файла и перечитывании копии — результат прежнего не принимается. */
    private var copyGen = 0
    /** Копия какого файла читается прямо сейчас: пока читают, копию этого файла не переписывают ([copyLoop]). */
    private var readingPath: String? = null
    /** Правки, пришедшие раньше данных ([commitWhenRead]): применяются, как только данные появятся; сбрасываются при смене файла. */
    private val queued = ArrayList<(PinData) -> PinData>()

    /** Очередь обращений к общему файлу: одна операция за другой, даже прежняя истекла по таймауту и ещё не вернулась. */
    @Volatile private var fileLane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val copyLane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    /** Выходим: новых шагов не начинают — [drain] ждёт только текущий. */
    private var closing = false

    init {
        // Сразу — то, что было на экране в прошлый раз: задачи видны, даже если общий файл сейчас недоступен.
        // Несохранённые тогда правки снова ждут записи. Чтение — в фоне: на 31 МБ это семь секунд, и первый кадр их не ждёт.
        path?.let(::readCopy)
    }

    private fun goOffline() {
        if (!offline) {
            offline = true
            offlineSince = now()
        }
    }

    private fun goOnline() {
        offline = false
        offlineSince = null
    }

    private inline fun <T> locked(block: () -> T): T = synchronized(stateLock, block)

    /** Прочитать копию файла [p] в фоне и показать, когда прочитается. Результат копии прежнего файла, вернувшийся позже, не принимается. */
    private fun readCopy(p: String) {
        readingCopy = true
        val mine = locked {
            readingPath = p
            // Быстрый возврат A → B → A. Диск ещё может содержать предыдущую версию A.
            spares.remove(p)?.let { spare ->
                previousCopyProblem = spares.values.firstNotNullOfOrNull { it.error }
                copyShown(LocalCopy.Copy(spare.data, true), null, editSeq)
                return
            }
            copyGen to editSeq
        }
        scope.launch {
            // Чтение и разбор — со всеми вложениями — не в потоке интерфейса.
            val (copy, unreadable) = withContext(Dispatchers.IO) {
                val loaded = local.load(p, zoneAt())
                loaded to local.unreadable
            }
            locked { if (copyGen == mine.first) copyShown(copy, unreadable, mine.second) }
        }
    }

    /**
     * Копия прочитана — на экран, пока общий файл не прочитан; несохранённые тогда правки снова ждут записи.
     * Вызывается под [stateLock]. [editsAtStart] — счётчик правок на начало чтения: изменился — за время чтения правили и здесь.
     */
    private fun copyShown(copy: LocalCopy.Copy?, unreadable: String?, editsAtStart: Long) {
        readingPath = null
        if (!fileRead) {
            // Общий файл с тех пор не читали и не писали: копия — то, что показывают.
            copyBytes = copy?.bytes
            pending = if (copy?.unsaved == true) copy.data else null
            copyHolds = copy?.takeIf { it.bytes != null }?.let { it.data to it.unsaved }
            copyEncoded = null
            copyWritten = copy?.bytes
            loaded = copy?.let { Loaded(it.data, -1L) }
            unsaved = copy?.unsaved == true
        } else if (copy?.unsaved == true) {
            // Общий файл успел прочитаться (или записаться) раньше копии: его данные остаются на экране, а правки из копии
            // встают в очередь к файлу. За время чтения правили и здесь — обе правки сливаются, иначе потерялась бы одна из них.
            val mine = pending
            val merged = if (mine != null && editSeq != editsAtStart) Edits.merge(mine, copy.data) else copy.data
            pending = merged
            unsaved = true
            copyEncoded = null
            // Что теперь в копии на диске — неизвестно (её могли успеть переписать данными файла): копия пишется заново.
            copyHolds = null
            loaded = loaded?.copy(data = merged)
        }
        readingCopy = false
        unreadable?.let { activeCopyProblem = tr("Копия на этом компьютере не читается ({0}): задачи появятся из общего файла, и копия запишется заново.", it) }
        applyQueued()
        keepCopy()
        poke()
    }

    /** Сменить файл: новое поколение — чтение и запись прежнего, вернувшиеся позже, отбрасываются. */
    private fun nextGeneration() {
        generation++
        worker?.cancel()
        fileLane = Dispatchers.IO.limitedParallelism(1)
    }

    /** Редактор передаёт последнюю правку в старый профиль до смены пути и до записи при выходе. */
    internal var flushEditor: (() -> Unit)? = null

    fun choose(newPath: String) {
        flushEditor?.invoke()
        if (newPath != path) flushEditor = null
        rememberPath(newPath)
        // Если копия ещё не подтвердила правку, оставляем её за прежним путём до успешной записи.
        locked {
            val oldPath = path
            val oldData = pending
            val stored = copyHolds
            if (oldPath != null && oldData != null && !(stored != null && stored.first === oldData && stored.second)) {
                val spare = Spare(oldData, zoneAt())
                spares[oldPath] = spare
                savePrevious(oldPath, spare)
            }
            nextGeneration()
            // Чтение копии прежнего файла, вернувшееся позже, отбрасывается.
            copyGen++
            path = newPath
            activeCopyProblem = null
            knownStamp = FileStamp.UNKNOWN
            lastFile = null
            fileRead = false
            pending = null
            unsaved = false
            problem = null
            editNotice = null
            repairing = null
            readFailure = null
            readFailures = 0
            writeFailures = 0
            fileLockedOut = false
            // Данные прежнего файла не показываются под новым путём, пока не прочитана копия нового.
            loaded = null
            copyBytes = null
            copyHolds = null
            copyEncoded = null
            copyWritten = null
            packed = null
            queued.clear()
            goOnline()
        }
        // У каждого файла своя копия: у этого файла — подхватываем его собственные.
        readCopy(newPath)
        poke()
    }

    /** Короткая блокировка файла в Windows не должна стоить последней правки. Вызывать под stateLock. */
    private fun savePrevious(p: String, spare: Spare) {
        if (spare.job?.isActive == true) return
        spare.job = scope.launch(copyLane) {
            for (attempt in 0..2) {
                if (attempt > 0) delay(100L * attempt)
                if (locked { spares[p] !== spare }) return@launch
                val error = try {
                    local.save(p, spare.data, true, spare.zone)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e
                }
                if (error is java.io.IOException && attempt < 2) continue
                locked {
                    if (spares[p] !== spare) return@launch
                    if (error == null) spares.remove(p)
                    else spare.error = copyError(error, File(p).name)
                    previousCopyProblem = spares.values.firstNotNullOfOrNull { it.error }
                }
                return@launch
            }
        }
    }

    /**
     * Начать с чистого листа: пустой Pin.zip по выбранному пути. Если файл уже есть — он просто открывается,
     * ничего не стирается. Телефон потом подключает этот же файл и сливает с ним свои задачи.
     */
    fun create(newPath: String) {
        scope.launch {
            val file = File(newPath)
            val error = withTimeoutOrNull(fileTimeoutMs) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        if (!file.exists()) {
                            file.parentFile?.mkdirs()
                            // Новый файл — сразу с праздниками России, как у телефона (те же id: телефон их не задвоит); с паролем — закрытым.
                            val at = now()
                            val today = DesktopPrefs.logicalDay().today()
                            file.writeBytes(SharedFile.seal(Edits.toBytes(Edits.seedHolidays(PinData.EMPTY, today, at), zoneAt()), secret))
                        }
                    }.exceptionOrNull()
                }
            }
            if (error != null) problem = tr("Не удалось создать файл: {0}.", error.reason()) else choose(newPath)
        }
    }

    /** Перечитать файл заново (кнопка «Повторить»): прочтённое и записанное до этого не принимается. */
    fun reload() {
        locked {
            nextGeneration()
            knownStamp = FileStamp.UNKNOWN
            lastFile = null
            problem = null
            readFailure = null
            readFailures = 0
            writeFailures = 0
            fileLockedOut = false
            packed = null
        }
        poke()
    }

    /**
     * Записать общий файл заново данными на экране — после смены пароля: с заданным паролем файл сразу закрывается шифром,
     * с убранным — становится открытым, не дожидаясь первой правки. Файл перед этим перечитывают и сливают, как при любой записи.
     */
    fun rewrite() {
        locked {
            nextGeneration()
            knownStamp = FileStamp.UNKNOWN
            lastFile = null
            problem = null
            readFailure = null
            readFailures = 0
            writeFailures = 0
            fileLockedOut = false
            packed = null
            val data = pending ?: loaded?.data ?: return
            pending = data
            unsaved = true
        }
        poke()
    }

    /** Скрыть сообщение до следующей беды. */
    fun dismissProblem() {
        problem = null
    }

    /** Скрыть краткое сообщение о правке; оно уходит и само, и при следующем действии. */
    fun dismissEditNotice() {
        editNotice = null
    }

    /** Попытаться записать копию снова (кнопка «Повторить» у плашки о копии); скрыть её — [dismissCopyProblem]. */
    fun retryCopy() {
        locked { spares.forEach { (p, spare) -> savePrevious(p, spare) } }
        keepCopy()
    }

    /** Скрыть сообщение о копии до следующей беды. */
    fun dismissCopyProblem() {
        previousCopyProblem = null
        activeCopyProblem = null
    }

    /** Следить за файлом: вызывать из долгой корутины. */
    suspend fun watch() {
        while (true) {
            tick()
            // Несохранённое — пробуем чаще: второй компьютер обычно отпускает файл за доли секунды.
            delay(if (unsaved) 1_000 else 3_000)
        }
    }

    /** Один шаг слежения — прочитать изменившийся файл или дописать отложенные правки — и дождаться его конца. */
    internal suspend fun tick() {
        keepCopy()
        poke()
        worker?.join()
    }

    /** Попросить исполнителя обслужить файл: дописать правки, перечитать изменившееся. */
    private fun poke() {
        locked {
            if (closing || worker?.isActive == true) return
            worker = scope.launch { serve() }
        }
    }

    /** Исполнитель файла: шаги по очереди, пока сразу есть что сделать; неудача ждёт следующего тика. */
    private suspend fun serve() {
        val me = coroutineContext[Job]
        try {
            while (step()) Unit
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Ошибка в самих данных или правилах не должна оставлять файл без присмотра до перезапуска.
            locked { problem = tr("Не получилось обработать файл ({0}).", e.reason()) }
        } finally {
            locked { if (worker === me) worker = null }
        }
    }

    /** Один шаг: дописать правки или перечитать файл. true — сразу нужен ещё шаг (правка пришла, пока шла работа с файлом). */
    private suspend fun step(): Boolean {
        val gen = locked { generation }
        // Файл закрыт паролем, которого здесь нет: записывать не пытаются — правки ждут в копии. Тогда и новый шаг сразу
        // не нужен: иначе исполнитель кружит, не находя работы.
        val ok = if (locked { pending != null && !fileLockedOut }) flush(gen) else poll(gen)
        return ok && coroutineContext.isActive && locked { pending != null && !fileLockedOut }
    }

    /** Попытка обращения к общему файлу: идёт своей задачей на очереди и не зависит от того, ждут её или уже перестали. */
    private class Attempt<T>(@Volatile var result: Result<T>? = null)

    /**
     * Обращение к общему файлу: на своей очереди и с таймаутом — недоступная папка не держит состояние. null — не дождались
     * ответа; внутри — ответ или сбой. Попытка идёт отдельной задачей, а не частью исполнителя: перестав ждать, исполнитель
     * заканчивает свой шаг, а висящий вызов доигрывает в очереди — следующая операция всё равно начнётся только после него.
     */
    private suspend fun <T> onFile(timeoutMs: Long, block: () -> T): Result<T>? {
        val lane = locked { fileLane }
        val attempt = Attempt<T>()
        val job = scope.launch(lane) { attempt.result = runCatching(block) }
        try {
            withTimeoutOrNull(timeoutMs) { job.join() } ?: return null
            return attempt.result
        } finally {
            // Отменяем ожидающий в очереди вызов. Уже начатый синхронный ввод-вывод
            // завершается на своей полосе, не прерывая запись файла посередине.
            job.cancel()
        }
    }

    /**
     * Состояние на начало чтения; [verify] — это сверка содержимого при тех же времени и размере: ответа не дождались —
     * не в счёт неудач (о файле это ничего не говорит).
     */
    private class ReadStart(val zone: ZoneId, val known: Pair<ByteArray, PinData>?, val edits: Long, val copy: ByteArray?, val have: PinData?, val stamp: FileStamp, val verify: Boolean = false)

    /** Перечитать, если файл изменился или прошлое чтение не удалось. */
    private suspend fun poll(gen: Int): Boolean {
        val file = path?.let(::File) ?: return false
        val stamp = onFile(folderTimeoutMs) { gate.stamp(file) }?.getOrNull() ?: return locked { gen == generation && missing(file) }
        val start = locked {
            when {
                gen != generation -> return false
                stamp.modified == 0L -> return missing(file)
                // Время и размер те же: файл мог измениться в ту же секунду и тем же размером — изредка сверяют содержимое.
                stamp == knownStamp && readFailure == null -> if (contentCheckDue()) readStart(stamp, verify = true) else return true
                else -> readStart(stamp)
            }
        }
        var got: ByteArray? = null
        val result = onFile(fileTimeoutMs) {
            // Открытый архив: закрытый паролем файл раскрыт паролем этого компьютера ([SharedFile.open]).
            val bytes = SharedFile.open(gate.read(file), secret).also { got = it }
            val known = start.known
            val data = when {
                // Файл тот же, что уже разобран (сверка содержимого: время и размер не изменились), — данные не разбирают заново.
                known != null && known.first.contentEquals(bytes) -> known.second
                // Пустой файл — не пустой Pin, кроме первого запуска по пустому файлу без данных: там показывать нечего.
                bytes.isEmpty() && !start.have.hasRecords() -> PinData.EMPTY
                else -> PinData.read(bytes, start.zone)
            }
            bytes to data
        }
        if (result == null) return locked { gen == generation && !start.verify && missing(file) }
        val error = result.exceptionOrNull()
        if (error == null) {
            val again = locked { if (gen != generation) return false else readDone(start, result.getOrThrow()) }
            keepCopy()
            return again
        }
        // Закрыт паролем, который здесь нечем раскрыть, — не беда с файлом: не чинить и не перечитывать, сказать, что сделать.
        // (Закрытый, но испорченный файл — обычное «не читается»: его, как и открытый, через минуту чинят данными компьютера.)
        if (error is SecretArchive.Problem && error.reason == SecretArchive.Problem.Reason.PASSWORD) {
            return locked {
                if (gen != generation) return false
                // Отпечаток запоминают: файл не менялся — не читать его (десятки мегабайт) каждый тик.
                fileLocked(error.message)
                knownStamp = start.stamp
                checkedAt = now()
                true
            }
        }
        val base = locked { if (gen != generation) return false else readFailed(error) } ?: return false
        val salvaged = got?.let { bytes -> onFile(fileTimeoutMs) { PinData.salvage(bytes, start.zone) }?.getOrNull() }
        val again = locked { if (gen != generation) return false else scheduleRepair(base, salvaged) }
        keepCopy()
        return again
    }

    private fun readStart(stamp: FileStamp, verify: Boolean = false) = ReadStart(zoneAt(), lastFile, editSeq, copyBytes, loaded?.data, stamp, verify)

    /**
     * Пора сверить содержимое файла, хотя время и размер те же (не чаще раза в [CONTENT_CHECK_MS]). Сверку отсчитывают
     * с момента, как за неё взялись: не ответила — следующая не раньше чем через тот же срок, а не каждый тик.
     * Вызывается под [stateLock].
     */
    private fun contentCheckDue(): Boolean {
        if (now() - checkedAt < CONTENT_CHECK_MS) return false
        checkedAt = now()
        return true
    }

    /** Файла нет или папка не ответила. */
    private fun missing(file: File): Boolean {
        // Копия ещё читается: показать нечего — не значит «файла нет». О беде скажут, когда копия прочтётся или окажется, что её нет.
        if (readingCopy && loaded?.data == null) return false
        failRead(ReadFailure.MISSING)
        // Есть копия на этом компьютере — тихо работаем с ней; без копии показать нечего — говорим прямо.
        if (loaded?.data != null) {
            goOffline()
        } else if (readFailures >= 3) {
            problem = tr("Файл не найден: {0}. Если он на другом компьютере — проверьте, что тот включён и папка доступна; если на Google Диске — что Диск запущен.", file.path)
        }
        return false
    }

    private fun failRead(kind: ReadFailure) {
        if (readFailure == kind) readFailures++ else { readFailure = kind; readFailures = 1 }
    }

    /** Файл прочитан. true — шаг удался. */
    private fun readDone(start: ReadStart, read: Pair<ByteArray, PinData>): Boolean {
        val (bytes, data) = read
        knownStamp = start.stamp
        checkedAt = now()
        readFailure = null
        readFailures = 0
        problem = null
        goOnline()
        copyBytes = null
        fileRead = true
        // Содержимое то же, что уже разобрано (Диск трогает файл, сосед записал то же) — данные не пересобираем, копию не переписываем.
        val same = start.known?.first?.contentEquals(bytes) == true || (start.copy?.contentEquals(bytes) == true && pending == null)
        if (same) {
            lastFile = bytes to (start.known?.second ?: start.have ?: data)
            return true
        }
        lastFile = bytes to data
        // За время чтения появилась своя правка: файл не подменяет данные — правка уйдёт в него, слитая с прочитанным.
        if (editSeq != start.edits) return true
        loaded = Loaded(data, start.stamp.modified)
        copyEncoded = if (bytes.isEmpty()) null else bytes
        start.have?.let { previous -> applyEdit { Edits.reconcile(it, previous) } }
        applyQueued()
        return true
    }

    /** Файл на месте, но не читается: посчитать неудачу; данные компьютера — если пора чинить файл. */
    private fun readFailed(error: Throwable): PinData? {
        if (error is Archive.PartialRead) {
            failRead(ReadFailure.PARTIAL)
            problem = error.reason()
            return null
        }
        failRead(
            if (error is FileBusyException) ReadFailure.BUSY else if (error is FileNotFoundException) ReadFailure.MISSING else ReadFailure.DAMAGED,
        )
        if (readFailure == ReadFailure.MISSING && loaded?.data != null) goOffline()
        // Диск часто отдаёт файл недокачанным: молчим полминуты и пробуем снова.
        if (readFailures >= 10) problem = tr("Не удаётся прочитать файл ({0}). Повторяю каждые 3 секунды.", error.reason())
        // Файл испорчен уже минуту (не занят и не недокачан): чиним его — данными этого компьютера и тем, что из файла читается.
        val base = loaded?.data ?: return null
        return base.takeIf { readFailure == ReadFailure.DAMAGED && readFailures >= REPAIR_AFTER }
    }

    /**
     * Общий файл закрыт паролем, а раскрыть его на этом компьютере нечем ([SharedFileSecret]): плашка говорит, что
     * сделать, правки ждут в копии — с копией работают, как без связи с файлом. Вызывается под [stateLock].
     */
    private fun fileLocked(message: String) {
        fileLockedOut = true
        problem = message
        if (loaded?.data != null) goOffline()
    }

    /** Починка: данные компьютера сливаются с прочитанным из испорченного файла и идут в него следующей записью. */
    private fun scheduleRepair(base: PinData, salvaged: PinData?): Boolean {
        val rescued = salvaged?.entries?.count { base.byId[it.id] == null } ?: 0
        val merged = if (salvaged == null) base else Edits.merge(base, salvaged)
        pending = merged
        unsaved = true
        loaded = loaded?.copy(data = merged)
        copyEncoded = null
        repairing = Repair(rescued)
        readFailure = null
        readFailures = 0
        return true
    }

    /** Записать отложенные правки, слив их с тем, что сейчас в файле. */
    private suspend fun flush(gen: Int): Boolean {
        val file = path?.let(::File) ?: return false
        val (edited, known) = locked {
            if (gen != generation) return false
            (pending ?: return false) to lastFile
        }
        val z = zoneAt()
        // Упаковка одна на правку: её делает полоса копии (та же правка ждёт и там), и копия записывается прежде, чем байты
        // уходят сюда — общий файл берёт готовый архив. Не дождались или копия упаковывает другое — упаковывает сам.
        val ready = packedFor(edited, z, gen)
        if (locked { gen != generation }) return false
        val result = onFile(fileTimeoutMs) {
            val (merged, bytes) = gate.update<Pair<PinData, ByteArray>>(file) { raw ->
                ArchiveWrite(secret, pack).prepare(raw, edited, known, ready, z)
            }
            Triple(merged, bytes, gate.stamp(file))
        }
        if (result == null) return locked { gen == generation && failedWrite(file, null, reachable = false) }
        val error = result.exceptionOrNull()
        // Закрыт паролем, которого здесь нет: файл не тронут, правка ждёт в копии, плашка говорит, что сделать.
        if (error is SecretArchive.Problem) {
            locked { if (gen == generation) fileLocked(error.message) }
            keepCopy()
            return false
        }
        // Папка недоступна — это не беда: правки лежат на этом компьютере и уедут, когда она вернётся.
        val reachable = error == null || error is FileBusyException || onFile(folderTimeoutMs) { gate.folderThere(file) }?.getOrNull() == true
        var told: String? = null
        val ok = locked {
            if (gen != generation) return false // файл уже другой: записали прежний, его копия и данные с ним не тронуты
            if (error == null) {
                told = saved(file, edited, result.getOrThrow())
                true
            } else {
                failedWrite(file, error, reachable)
            }
        }
        told?.let { text -> notify(tr("Pin — файл восстановлен"), text) }
        keepCopy()
        return ok
    }

    /**
     * Готовая упаковка правки [edited] от полосы копии: ждать, пока копия её упаковывает (и записывает), — не дольше
     * [PACK_WAIT_MS]. null — копия её больше не упаковывает (не начинала, кончила или взялась за другую) или время вышло.
     */
    private suspend fun packedFor(edited: PinData, zone: ZoneId, gen: Int): ByteArray? {
        val deadline = now() + PACK_WAIT_MS
        while (true) {
            locked {
                if (gen != generation) return null
                packed?.let { if (it.data === edited && it.zone == zone) return it.bytes }
                val busy = copyJob?.isActive == true
                if (!busy || (packing !== edited && packing != null)) return null
            }
            if (now() >= deadline) return null
            delay(20)
        }
    }

    /** Запись удалась: в файле — слитые данные; правка, пришедшая за время записи, остаётся и ждёт своего шага. Возвращает текст уведомления, если закончилась починка. */
    private fun saved(file: File, edited: PinData, written: Triple<PinData, ByteArray, FileStamp>): String? {
        val (merged, bytes, stamp) = written
        lastFile = bytes to merged
        knownStamp = stamp
        checkedAt = now()
        fileRead = true
        writeFailures = 0
        fileLockedOut = false
        problem = null
        goOnline()
        // Файл записан открытым: убранный пароль больше не нужен — раскрывать им уже нечего.
        if (!secret.encrypt()) secret.forget()
        copyBytes = null
        packed = null
        val newer = pending
        if (newer == null || newer === edited) {
            pending = null
            unsaved = false
            loaded = Loaded(merged, stamp.modified)
            copyEncoded = bytes
        } else {
            // На экране — правка поверх того, что теперь в файле (с телефонными изменениями в придачу).
            val combined = Edits.merge(newer, merged)
            pending = combined
            loaded = Loaded(combined, stamp.modified)
            copyEncoded = null
        }
        val done = repairing ?: return null
        repairing = null
        if (done.rescued == 0) return tr("Файл {0} был испорчен — восстановил его из копии на этом компьютере.", file.name)
        val n = done.rescued
        // Формы «запись/записи» и «которую/которые» — ядро ([RuText.plural]); здесь переведено только то, что вокруг них.
        return tr(
            "Файл {0} был испорчен — восстановил его из копии на этом компьютере и добавил {1} {2}, {3} удалось прочитать из самого файла.",
            file.name, n, RuText.plural(n, "запись", "записи", "записей"), RuText.plural(n, "которую", "которые", "которые"),
        )
    }

    /** Запись не удалась: папка недоступна — не беда; иначе — считать неудачи и сказать, если затянулось. */
    private fun failedWrite(file: File, error: Throwable?, reachable: Boolean): Boolean {
        writeFailures++
        if (!reachable) {
            goOffline()
            writeFailures = 0
        } else if (writeFailures >= 10) {
            problem = tr("Не удаётся сохранить в файл ({0}). Правки не потеряны — сохраню, как только файл освободится.", error.reason())
        }
        return false
    }

    /** Копия на этом компьютере пишется, как только правка появилась, — своей очередью, не за общим файлом. */
    private fun keepCopy() {
        locked {
            if (copyJob?.isActive == true) {
                copyRequested = true
                return
            }
            val data = pending ?: loaded?.data ?: return
            val holds = copyHolds
            if (holds != null && holds.first === data && holds.second == (pending != null)) return
            copyJob = scope.launch { copyLoop() }
        }
    }

    /** Что записать в копию. */
    private class CopyWrite(val path: String, val data: PinData, val waits: Boolean, val encoded: ByteArray?)

    private fun copyError(error: Throwable, name: String? = null) =
        tr("Не удалось записать копию на этом компьютере ({0}). Не закрывайте Pin, пока правки не уедут в файл: пока они только в памяти.", listOfNotNull(name, error.reason()).joinToString(" · "))

    private suspend fun copyLoop() {
        val me = coroutineContext[Job]
        try {
            while (true) {
                val (gen, job) = locked {
                    copyRequested = false
                    val p = path ?: return
                    val data = pending ?: loaded?.data ?: return
                    val waits = pending != null
                    val holds = copyHolds
                    if (holds != null && holds.first === data && holds.second == waits) return
                    val encoded = copyEncoded?.takeIf { !waits && lastFile?.second === data }
                    // Готовых байтов нет: эту правку упаковывает полоса копии, а общий файл их ждёт ([packedFor]).
                    packing = if (encoded == null) data else null
                    generation to CopyWrite(p, data, waits, encoded)
                }
                val zone = zoneAt()
                // Упаковка одна на правку: здесь правка упаковывается целиком, с вложениями, — и этот же архив уйдёт в общий файл.
                val encoded = try {
                    job.encoded ?: pack(job.data, zone)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    locked {
                        if (gen == generation && (pending ?: loaded?.data) === job.data) activeCopyProblem = copyError(e)
                    }
                    return
                }
                val sameZip = locked { copyWritten === encoded || copyWritten?.contentEquals(encoded) == true }
                // Пока копию этого файла читают (старт, смена файла), её не переписывают: запись данных файла подменила бы копию
                // с несохранёнными правками прежнего запуска прежде, чем их прочтут.
                while (locked { readingPath == job.path }) delay(20)
                var stale = false
                val error = withContext(copyLane) {
                    // Очередь могла быть занята другой записью: за это время правка, ради которой упаковывали, могла смениться или уйти —
                    // устаревшее не записывают (иначе копия без ждущей правки легла бы поверх той, что её держит).
                    val still = locked { path == job.path && (pending ?: loaded?.data) === job.data && (pending != null) == job.waits }
                    if (still) runCatching { local.save(job.path, job.data, job.waits, zone, encoded, sameZip = sameZip) }.exceptionOrNull()
                    else {
                        stale = true
                        null
                    }
                }
                val again = locked {
                    packing = null
                    if (stale || gen != generation) return@locked true
                    if (copyEncoded === job.encoded) copyEncoded = null
                    if (error == null) {
                        copyHolds = job.data to job.waits
                        copyWritten = encoded
                        activeCopyProblem = null
                    } else {
                        activeCopyProblem = copyError(error)
                    }
                    // Общему файлу — готовые байты правки, что ждала записи: копия уже записана (не записалась — байты всё равно верны).
                    if (job.waits && gen == generation) packed = Packed(job.data, encoded, zone)
                    error == null
                }
                if (!again) return
            }
        } finally {
            locked {
                if (copyJob === me) {
                    copyJob = null
                    packing = null
                    // Между решением выйти из цикла и этим блоком keepCopy мог увидеть ещё активную запись.
                    if (copyRequested && me?.isActive == true) keepCopy()
                }
            }
        }
    }

    /**
     * Сама правка: на экране и в ожидание записи. Вызывается под [stateLock]. false — правило отказало (причина — в
     * [editNotice]) или правка ничего не меняет.
     */
    private fun applyEdit(change: (PinData) -> PinData): Boolean {
        val current = loaded?.data ?: return false
        // Правка, которая не удалась (например, лимит вложений), — кратким сообщением, а не бедой с файлом и не падением программы.
        val edited = try {
            change(current)
        } catch (e: IllegalArgumentException) {
            editNotice = e.message
            return false
        }
        if (edited === current) return false
        pending = edited
        unsaved = true
        editSeq++
        loaded = loaded?.copy(data = edited)
        copyBytes = null
        copyEncoded = null
        return true
    }

    /** Правки, ждавшие данных ([commitWhenRead]), применяются к появившимся. Вызывается под [stateLock]. */
    private fun applyQueued() {
        if (queued.isEmpty() || loaded?.data == null) return
        val changes = queued.toList()
        queued.clear()
        changes.forEach { applyEdit(it) }
    }

    /**
     * Применить правку: сразу на экране и в копию на этом компьютере, затем — в файл (при неудаче — повтор каждую секунду).
     * Возвращает false, когда применить нечего: правило отказало или правка ничего не меняет (причина отказа — в
     * [editNotice]), либо данных ещё нет — тогда тоже сказано в [editNotice] («Правка не сохранена: …»).
     */
    fun commit(change: (PinData) -> PinData): Boolean {
        val ok = locked {
            if (loaded?.data == null) {
                // Данных ещё нет (файл и копия читаются): правка не применена — говорят почему, а не молчат.
                editNotice = tr("Правка не сохранена: {0}", notSavedReason(readingCopy, offline, problem != null))
                return false
            }
            editNotice = null // сообщение прежней неудачной правки уходит при следующем действии
            applyEdit(change)
        }
        if (ok) {
            keepCopy()
            poke()
        }
        return ok
    }

    /**
     * Правка, которую нельзя потерять, пока данные ещё не прочитаны (файл и копия читаются — на большом файле это секунды):
     * ждёт и применяется, как только данные появятся. Очередь сбрасывается при смене файла. false — правило отказало
     * (причина — в [editNotice]) или правка ничего не меняет.
     */
    fun commitWhenRead(change: (PinData) -> PinData): Boolean {
        val deferred = locked {
            if (loaded?.data != null) return false
            queued += change
            true
        }
        return deferred || commit(change)
    }

    /**
     * Правка известной записи ([id]; null — новая). false — записи уже нет: удалена на другом устройстве или в другом файле.
     * Правка не применена, и окно правки не закрывают молча: набранное ещё можно забрать.
     */
    fun commitEdit(id: String?, change: (PinData) -> PinData): Boolean {
        val data = locked { loaded?.data }
        // Записи нет — только когда данные есть; данных нет (ещё читаются) — правка сама объяснит, почему не сохранена.
        if (id != null && data != null && data.byId[id]?.deleted != false) return false
        return commit(change)
    }

    /** Записи, о которой шла речь, больше нет: удалена на другом устройстве или открыт другой файл. */
    fun gone(id: String?): Boolean = synchronized(stateLock) { id != null && loaded?.data?.byId?.get(id)?.deleted != false }

    /** Человек хранится в справочнике, а не среди записей задач. Проверяем его в момент применения правки. */
    fun commitPerson(id: String?, change: (PinData) -> PinData): Boolean = commit { current ->
        require(id == null || current.people.any { it.id == id && !it.deleted }) {
            tr("Карточка человека удалена. Изменения не сохранены.")
        }
        change(current)
    }

    /**
     * «Сохранить» в окне привычки, плана, человека, важной даты или списка. Записи может уже не быть (удалили на другом
     * устройстве, пока окно открыто): правка не применяется, окно остаётся открытым — набранное ещё можно скопировать, —
     * и об этом говорится вместо того, чтобы закрыть окно молча.
     */
    fun commitEditOrNotice(id: String?, change: (PinData) -> PinData): Boolean {
        val ok = commitEdit(id, change)
        // Данных ещё нет — записи не «нет», она просто не прочитана: о ней не говорят, а правка объяснит сама.
        if (!ok && hasData && gone(id)) Notifier.show(tr("Записи больше нет"), tr("Этой записи нет в файле — её удалили на другом устройстве. Изменения не сохранены."))
        return ok
    }

    /**
     * Дать хранилищу закончить работу перед выходом: идущая запись доводится до конца (оборванная оставила бы файл
     * наполовину переписанным), несохранённые правки — в копию. true — всё записано и в файл.
     */
    suspend fun drain(timeoutMs: Long): Boolean {
        flushEditor?.invoke()
        val deadline = now() + timeoutMs
        fun left() = (deadline - now()).coerceAtLeast(0L)
        locked { closing = true }
        try {
            val previous = locked {
                spares.forEach { (p, spare) -> savePrevious(p, spare) }
                spares.values.mapNotNull { it.job }
            }
            withTimeoutOrNull(left()) { for (job in previous) job.join() }
            locked { worker }?.takeIf { it.isActive }?.let { withTimeoutOrNull(left()) { it.join() } }
            locked { copyJob }?.takeIf { it.isActive }?.let { withTimeoutOrNull(left()) { it.join() } }
            // Очередь копии может держать её фоновое чтение (большой файл читается секундами) — и его ждём не дольше положенного.
            withTimeoutOrNull(left()) { copyLoop() }
            val gen = locked { generation }
            // Без связи с файлом последнюю попытку не делаем: она висела бы до ответа системы, а правки уже в копии.
            val done = locked { pending == null || offline } || (withTimeoutOrNull(left()) { flush(gen) } ?: false)
            withTimeoutOrNull(left()) { copyLoop() }
            return done && locked { pending == null && spares.isEmpty() }
        } finally {
            locked { closing = false }
        }
    }
}

/** Файл занят другим компьютером — повторим чуть позже, правки ждут в памяти. Текст виден в плашке о беде с файлом — переведён. */
class FileBusyException : java.io.IOException(tr("файл сейчас сохраняет другой компьютер"))

/**
 * Чтение и запись Pin.zip под блокировкой Windows — чтобы два компьютера в сети (или компьютер и Google Диск)
 * не писали в файл одновременно.
 *
 * - Запись: исключительная блокировка на всё время «прочитать → слить → записать → проверить». Пока она держится,
 *   второй компьютер не может ни читать, ни писать файл и тихо повторяет через секунду. Поэтому чужая правка,
 *   записанная между нашим чтением и записью, не потеряется: такого промежутка просто нет.
 * - Чтение: общая блокировка — читать могут многие, но не во время чужой записи (не получим полфайла).
 * - Файл открывается без обрезки ("rw"), так что занятый или недоступный файл остаётся целым.
 * - Если файловая система блокировки не поддерживает, работаем как раньше, без них.
 */
object PinFileIo {
    fun readLocked(file: File): ByteArray {
        RandomAccessFile(file, "r").use { raf ->
            val lock = tryLock(raf.channel, shared = true)
            if (lock === BUSY) throw FileBusyException()
            try {
                return readAll(raf)
            } finally {
                (lock as? java.nio.channels.FileLock)?.release()
            }
        }
    }

    /** Под исключительной блокировкой: [transform] получает текущие байты, возвращает результат и новые байты. */
    fun <T> update(file: File, transform: (ByteArray) -> Pair<T, ByteArray>): T {
        // Папку не создаём: её отсутствие значит «нет связи» (выключен компьютер с общей папкой, не запущен Диск).
        // Иначе рядом вырос бы новый пустой файл, а настоящий потом не нашёл бы дорогу обратно.
        if (file.parentFile?.isDirectory == false) throw java.io.FileNotFoundException(tr("нет папки {0}", file.parent))
        RandomAccessFile(file, "rw").use { raf ->
            val lock = tryLock(raf.channel, shared = false)
            if (lock === BUSY) throw FileBusyException()
            try {
                val before = readAll(raf)
                val (result, bytes) = transform(before)
                // В общей папке замена файла переименованием оборвала бы блокировку.
                // Перепроверяем снимок даже там, где ОС не поддерживает блокировки.
                if (!readAll(raf).contentEquals(before)) throw FileBusyException()
                replaceChecked(before, bytes) { contents ->
                    raf.seek(0)
                    raf.write(contents)
                    raf.setLength(contents.size.toLong())
                    raf.channel.force(true)
                }
                // При расхождении после успешной записи в общей папке уже может лежать чужая версия.
                // Не откатываем её поверх новых данных, следующая попытка снова выполнит слияние.
                if (!readAll(raf).contentEquals(bytes)) throw java.io.IOException(tr("после записи в файле не то, что записано"))
                return result
            } finally {
                (lock as? java.nio.channels.FileLock)?.release()
            }
        }
    }

    /** Пока блокировка удерживается, при сбое восстанавливаем предыдущие байты.
     * Ошибка повторной записи не должна затереть причину исходного сбоя. */
    internal fun replaceChecked(previous: ByteArray, next: ByteArray, write: (ByteArray) -> Unit) {
        try {
            write(next)
        } catch (failure: java.io.IOException) {
            try {
                write(previous)
            } catch (rollback: java.io.IOException) {
                if (failure !== rollback) failure.addSuppressed(rollback)
            }
            throw failure
        }
    }

    private val BUSY = Any()

    /** Блокировка; [BUSY] — держит другой процесс или компьютер; null — блокировки не поддерживаются. */
    private fun tryLock(channel: java.nio.channels.FileChannel, shared: Boolean): Any? {
        // Несколько коротких попыток: чужая запись обычно длится доли секунды.
        repeat(5) { attempt ->
            val lock = try {
                channel.tryLock(0L, Long.MAX_VALUE, shared)
            } catch (e: java.nio.channels.OverlappingFileLockException) {
                null
            } catch (e: java.io.IOException) {
                // Windows: «процесс не может получить доступ к файлу, так как часть файла заблокирована».
                if (e.message?.contains("lock", ignoreCase = true) == true || e.message?.contains("блок", ignoreCase = true) == true) {
                    null
                } else {
                    return null
                }
            } catch (e: UnsupportedOperationException) {
                return null
            }
            if (lock != null) return lock
            if (attempt < 4) Thread.sleep(150)
        }
        return BUSY
    }

    private fun readAll(raf: RandomAccessFile): ByteArray {
        raf.seek(0)
        val size = raf.length()
        require(size <= Int.MAX_VALUE) { tr("файл слишком большой") }
        val bytes = ByteArray(size.toInt())
        raf.readFully(bytes)
        return bytes
    }
}

/**
 * Копия на этом компьютере (%LOCALAPPDATA%\Pin-data) — отдельно для каждого общего файла: последнее, что было
 * на экране, и ждут ли правки записи. Нужна, чтобы при выключенном компьютере с общей папкой (или без сети)
 * задачи оставались под рукой и правились, а при закрытии программы или смене файла несохранённые правки
 * не терялись. Вложения лежат рядом отдельными файлами и пишутся только новые — копия не переписывает
 * их при каждой правке.
 *
 * Лежит вне папки самой программы: установщик обновления при переходе на новую версию вычищает папку программы
 * дочиста, и копия с несохранёнными правками пропадала бы.
 */
open class LocalCopy(
    private val dir: File = defaultDir(),
    private val storedPath: (String) -> String = { Portable.home?.storePath(it) ?: it },
) {
    /** [bytes] — архив копии, как он лежит на диске: общий файл с тем же содержимым не пересобирает данные заново. */
    data class Copy(val data: PinData, val unsaved: Boolean, val bytes: ByteArray? = null)

    /** Почему последняя попытка [load] не удалась; null — копии нет или она прочиталась. */
    var unreadable: String? = null
        private set

    /** Сколько раз [save] переписывала архив копии — проверяют и замеряют: на одну правку архив копии пишется один раз. */
    var zipWrites: Int = 0
        private set

    private fun key(path: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(storedPath(path).toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    private fun zipOf(path: String) = File(dir, "copy-${key(path)}.zip")
    private fun metaOf(path: String) = File(dir, "copy-${key(path)}.properties")
    private fun blobsOf(path: String) = File(dir, "copy-${key(path)}-attachments")

    /**
     * Записать копию. [encoded] — готовый архив (без него копия упаковывается здесь вместе с вложениями).
     * [sameZip] — в копии уже лежит ровно этот архив: его не переписывают (три десятка мегабайт ради новой пометки
     * «ждёт записи»), меняется только описание.
     */
    fun save(path: String, data: PinData, unsaved: Boolean, zone: ZoneId, encoded: ByteArray? = null, sameZip: Boolean = false) {
        dir.mkdirs()
        val zip = zipOf(path)
        // В копии уже лежит этот архив — переписывать его ради новой пометки не нужно.
        val rewrite = !sameZip || !zip.isFile
        // Сначала во временные файлы, потом подменяем: при сбое посреди записи старая копия остаётся целой.
        val tmpZip = File(dir, zip.name + ".tmp")
        if (rewrite) {
            tmpZip.writeBytes(encoded ?: Edits.toBytes(data, zone))
            zipWrites++
        }
        val props = java.util.Properties().apply {
            setProperty("path", storedPath(path))
            setProperty("unsaved", unsaved.toString())
        }
        val tmpMeta = File(dir, metaOf(path).name + ".tmp")
        tmpMeta.outputStream().use { props.store(it, "Pin: копия на этом компьютере") }
        // При сбое между заменами безопаснее повторить слияние, чем принять новую правку за отправленную.
        fun replace(from: File, to: File) {
            try {
                java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        }
        if (unsaved) replace(tmpMeta, metaOf(path))
        if (rewrite) replace(tmpZip, zip)
        if (!unsaved) replace(tmpMeta, metaOf(path))
        // Старые отдельные файлы больше не дублируем. Очищаем снятые вложения только после успешной замены.
        val blobs = blobsOf(path)
        if (rewrite && blobs.isDirectory) {
            val ids = data.entries.asSequence().filterNot { it.deleted }.flatMap { TaskMerge.attachments(it) }.mapTo(HashSet()) { it.id }
            blobs.listFiles()?.filter { it.isDirectory && it.name !in ids }?.forEach { it.deleteRecursively() }
        }
    }

    /** Копия для файла [path] (своя у каждого файла); null — копии нет или она не читается (тогда [unreadable] называет причину). */
    open fun load(path: String, zone: ZoneId): Copy? {
        unreadable = null
        return runCatching {
            val zip = zipOf(path).takeIf { it.isFile } ?: legacyZip(path) ?: return null
            val meta = metaOf(path).takeIf { it.isFile } ?: File(dir, "local.properties")
            // Оба файла читаем через Files, с разрешением на замену: FileInputStream не даёт Windows подменить копию
            // в save(), пока её читают, — замена падает с «файл занят другим процессом», а keepLocal глотает ошибку.
            val props = java.util.Properties().apply { if (meta.isFile) java.nio.file.Files.newInputStream(meta.toPath()).use { load(it) } }
            if (props.getProperty("path") != storedPath(path)) return null
            val raw = java.nio.file.Files.readAllBytes(zip.toPath())
            // Пустой архив копии — пустой Pin: прежние версии оставляли такую копию под нулевым общим файлом.
            val data = if (raw.isEmpty()) PinData.EMPTY else PinData.read(raw, zone)
            val blobs = blobsOf(path)
            // У старых копий вложения лежат отдельно. Они не должны затереть проверенные байты из ZIP.
            val restored = if (!blobs.isDirectory) emptyMap() else data.entries.asSequence()
                .flatMap { TaskMerge.attachments(it) }.filterNot { it.path in data.blobs }.distinctBy { it.path }
                .mapNotNull { a -> File(blobs, "${a.id}/${a.name}").takeIf { it.isFile }?.let { a.path to it.readBytes() } }
                .toMap()
            val full = if (restored.isEmpty()) data else PinData(data.entries, data.people, data.lists, data.journal, data.blobs + restored)
            Copy(full, props.getProperty("unsaved") == "true", raw)
        }.onFailure { unreadable = it.reason() }.getOrNull()
    }

    /** Копия из 0.67 (один файл на все пути). */
    private fun legacyZip(path: String): File? {
        val meta = File(dir, "local.properties").takeIf { it.isFile } ?: return null
        val props = java.util.Properties().apply { meta.inputStream().use { load(it) } }
        return File(dir, "local.zip").takeIf { props.getProperty("path") == storedPath(path) && it.isFile }
    }

    companion object {
        fun defaultDir(): File =
            Portable.home?.copies ?: System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "Pin-data") }
                ?: File(System.getProperty("user.home"), ".pin-data")

        /** При старте убрать временные файлы, оставшиеся от прерванной записи (save() подменяет их атомарно). */
        fun cleanOrphanedTemp() {
            runCatching {
                defaultDir().listFiles()?.filter { it.isFile && it.name.endsWith(".tmp") }?.forEach { it.delete() }
            }
        }

        /** Папка самой программы — в ней копия лежала до 1.06. */
        private fun programDir(): File =
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "Pin") }
                ?: File(System.getProperty("user.home"), ".pin")

        /** При старте: копии из папки программы — в свою папку. */
        fun leaveProgramFolder() {
            if (Portable.enabled) return
            runCatching { moveCopies(programDir(), defaultDir()) }
        }

        /**
         * Перенести копии из [from] в [to]: каждую отдельно и только ту, какой в [to] ещё нет. До 1.06 копия лежала в папке
         * программы, а установщик обновления при переходе на новую версию вычищает эту папку дочиста.
         */
        internal fun moveCopies(from: File, to: File) {
            if (from == to) return
            val files = from.listFiles() ?: return
            val have = to.listFiles()?.mapNotNull { copyKey(it.name) }?.toSet().orEmpty()
            files.forEach { f ->
                val key = copyKey(f.name) ?: return@forEach
                if (key in have) return@forEach
                to.mkdirs()
                f.renameTo(File(to, f.name))
            }
        }

        /** Ключ копии в имени её файла («copy-abc123.zip», «…-attachments», «… .zip.tmp»; «local.*» — копия из 0.67); null — не копия. */
        internal fun copyKey(name: String): String? {
            if (name == "local.zip" || name == "local.properties") return "local"
            if (!name.startsWith("copy-")) return null
            return name.removePrefix("copy-").takeWhile { it.isDigit() || it in 'a'..'f' }.takeIf { it.isNotEmpty() }
        }
    }
}
