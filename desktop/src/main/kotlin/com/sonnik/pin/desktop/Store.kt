package com.sonnik.pin.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sonnik.pin.engine.RuText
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

/** Сколько ждать ответа общей папки перед обращением к файлу: выключенный компьютер с ней отвечает отказом лишь через десятки секунд, а то и не отвечает вовсе. */
internal const val FOLDER_TIMEOUT_MS = 10_000L

/** Потолок одного чтения или записи: большое вложение по медленной сети тянется долго, но кончается. */
internal const val FILE_TIMEOUT_MS = 5 * 60_000L

/** Сколько подряд неудач одного рода (тиков по 3 секунды) значит, что файл испорчен, а не недокачан. */
internal const val REPAIR_AFTER = 20

/** Род неудачи чтения: счётчик ведёт только подряд идущие неудачи одного рода. */
internal enum class ReadFailure { MISSING, BUSY, DAMAGED }

/** Понятная причина сбоя: текст исключения или имя класса; null — ответа не дождались. */
internal fun Throwable?.reason(): String = when (this) {
    null -> "папка не отвечает"
    else -> message?.takeIf { it.isNotBlank() } ?: javaClass.simpleName
}

/** Есть ли в данных хоть что-нибудь: пустой файл рядом с такими данными — не пустой Pin, а беда. */
internal fun PinData?.hasRecords(): Boolean =
    this != null && (entries.isNotEmpty() || people.isNotEmpty() || lists.isNotEmpty() || journal.isNotEmpty())

/**
 * Обращения к общему файлу — за одной дверью: так хранилище не зависит от диска, а тест подставляет медленный
 * или висящий.
 */
open class FileGate {
    /** Время изменения файла; 0 — файла нет или папка не отвечает. */
    open fun modified(file: File): Long = if (file.isFile) file.lastModified() else 0L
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
 * - Перед записью файл перечитывается и сливается с правками (новее — побеждает), чтобы не затереть
 *   то, что телефон успел записать.
 * - Файл перезаписывается на месте, как это делает телефон: Google Диск сохраняет у него тот же идентификатор,
 *   и ссылка на файл в телефоне не ломается. Открываем без обрезки — если файл занят, он остаётся целым.
 * - Google Диск ненадолго занимает файл, пока выгружает или скачивает его. Тогда чтение и запись тихо
 *   повторяются каждые несколько секунд, а несохранённые правки остаются в памяти и не теряются при
 *   перечитывании. Сообщение появляется, только если беда не проходит.
 * - Смена файла — новое поколение: результат чтения или записи прежнего файла, вернувшийся позже, отбрасывается.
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
    /** Запоминание файла — последним параметром: его подменяют замыкающей фигурной скобкой, не называя. */
    private val rememberPath: (String) -> Unit = { DesktopPrefs.path = it },
) {
    private val zoneAt: () -> ZoneId = zoneNow ?: { zone }

    var path by mutableStateOf(initialPath)
        private set
    var loaded by mutableStateOf<Loaded?>(null)
        private set
    /** Сообщение о затянувшейся беде с файлом; null — всё хорошо. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** Беда с копией на этом компьютере: не записалась или не читается. Копия — последняя защита правок, поэтому о ней говорят отдельно. */
    var copyProblem by mutableStateOf<String?>(null)
        private set
    /** Есть правки, ещё не записанные в файл. */
    var unsaved by mutableStateOf(false)
        private set
    /** Общий файл сейчас недоступен (выключен компьютер с папкой, нет сети) — работаем с копией на этом компьютере. */
    var offline by mutableStateOf(false)
        private set
    /** С какого момента нет связи с файлом. */
    var offlineSince by mutableStateOf<Long?>(null)
        private set

    /** Состояние ниже меняется только под ним — коротко, без обращений к диску: исполнитель, правки и смена файла не мешают друг другу. */
    private val stateLock = Any()
    private var knownModified = -1L
    /** Байты файла, прочитанные или записанные последними, и данные в них: если файл с тех пор не менялся, не разбираем его снова. */
    private var lastFile: Pair<ByteArray, PinData>? = null
    /** Правки, которые не удалось записать: данные целиком и снятые отметки журнала. */
    private var pending: PinData? = null
    private var readFailure: ReadFailure? = null
    private var readFailures = 0
    private var writeFailures = 0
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
    /** Готовый архив с данными файла — чтобы не упаковывать копию второй раз; null — упаковать из данных. */
    private var copyEncoded: ByteArray? = null
    private var worker: Job? = null
    private var copyJob: Job? = null

    /** Очередь обращений к общему файлу: одна операция за другой, даже прежняя истекла по таймауту и ещё не вернулась. */
    @Volatile private var fileLane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val copyLane: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1)

    /** Выходим: новых шагов не начинают — [drain] ждёт только текущий. */
    private var closing = false

    init {
        // Сразу — то, что было на экране в прошлый раз: задачи видны, даже если общий файл сейчас недоступен.
        // Несохранённые тогда правки снова ждут записи.
        path?.let(::showCopy)
    }

    private fun goOffline() {
        if (!offline) {
            offline = true
            offlineSince = System.currentTimeMillis()
        }
    }

    private fun goOnline() {
        offline = false
        offlineSince = null
    }

    private inline fun <T> locked(block: () -> T): T = synchronized(stateLock, block)

    /** Данные копии файла [p] — на экран, пока общий файл не прочитан. */
    private fun showCopy(p: String) {
        val copy = local.load(p, zoneAt())
        locked {
            copyBytes = copy?.bytes
            pending = if (copy?.unsaved == true) copy.data else null
            copyHolds = copy?.let { it.data to it.unsaved }
            copyEncoded = null
        }
        loaded = copy?.let { Loaded(it.data, -1L) }
        unsaved = copy?.unsaved == true
        local.unreadable?.let { copyProblem = "Копия на этом компьютере не читается ($it): задачи появятся из общего файла, и копия запишется заново." }
    }

    /** Сменить файл: новое поколение — чтение и запись прежнего, вернувшиеся позже, отбрасываются. */
    private fun nextGeneration() {
        generation++
        worker?.cancel()
        fileLane = Dispatchers.IO.limitedParallelism(1)
    }

    fun choose(newPath: String) {
        rememberPath(newPath)
        // Несохранённые правки прежнего файла лежат в его копии с момента правки — та и уедет в него, когда его снова откроют.
        // Копия пишется в свою очередь: запись, начатая до смены, заканчивается уже без нас.
        val old = locked { path to pending }
        locked {
            nextGeneration()
            path = newPath
            knownModified = -1L
            lastFile = null
            pending = null
            unsaved = false
            problem = null
            repairing = null
            readFailure = null
            readFailures = 0
            writeFailures = 0
            goOnline()
        }
        old.first?.let { p -> old.second?.let { spareCopy(p, it) } }
        // У каждого файла своя копия: у этого файла — подхватываем его собственные.
        showCopy(newPath)
        poke()
    }

    /** Правка ждёт записи, а её копию могли не успеть записать до смены файла — записать за прежним путём. */
    private fun spareCopy(p: String, data: PinData) {
        if (locked { copyHolds?.first === data && copyHolds?.second == true }) return
        scope.launch {
            withContext(copyLane) { runCatching { local.save(p, data, true, zoneAt(), null) } }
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
                            // Новый файл — сразу с праздниками России, как у телефона (те же id: телефон их не задвоит).
                            val now = System.currentTimeMillis()
                            val today = DesktopPrefs.logicalDay().today()
                            file.writeBytes(Edits.toBytes(Edits.seedHolidays(PinData.EMPTY, today, now), zoneAt()))
                        }
                    }.exceptionOrNull()
                }
            }
            if (error != null) problem = "Не удалось создать файл: ${error.reason()}." else choose(newPath)
        }
    }

    /** Перечитать файл заново (кнопка «Повторить»): прочтённое и записанное до этого не принимается. */
    fun reload() {
        locked {
            nextGeneration()
            knownModified = -1L
            lastFile = null
            problem = null
            readFailure = null
            readFailures = 0
        }
        poke()
    }

    /** Скрыть сообщение до следующей беды. */
    fun dismissProblem() {
        problem = null
    }

    /** Попытаться записать копию снова (кнопка «Повторить» у плашки о копии); скрыть её — [dismissCopyProblem]. */
    fun retryCopy() {
        keepCopy()
    }

    /** Скрыть сообщение о копии до следующей беды. */
    fun dismissCopyProblem() {
        copyProblem = null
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
            locked { problem = "Не получилось обработать файл (${e.reason()})." }
        } finally {
            locked { if (worker === me) worker = null }
        }
    }

    /** Один шаг: дописать правки или перечитать файл. true — сразу нужен ещё шаг (правка пришла, пока шла работа с файлом). */
    private suspend fun step(): Boolean {
        val gen = locked { generation }
        val ok = if (locked { pending != null }) flush(gen) else poll(gen)
        return ok && coroutineContext.isActive && locked { pending != null }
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
        withTimeoutOrNull(timeoutMs) { job.join() } ?: return null
        return attempt.result
    }

    /** Состояние на начало чтения. */
    private class ReadStart(val zone: ZoneId, val known: Pair<ByteArray, PinData>?, val edits: Long, val copy: ByteArray?, val have: PinData?)

    /** Перечитать, если файл изменился или прошлое чтение не удалось. */
    private suspend fun poll(gen: Int): Boolean {
        val file = path?.let(::File) ?: return false
        val modified = onFile(folderTimeoutMs) { gate.modified(file) }?.getOrNull() ?: return locked { gen == generation && missing(file) }
        val start = locked {
            when {
                gen != generation -> return false
                modified == 0L -> return missing(file)
                modified == knownModified && readFailure == null -> return true
                else -> ReadStart(zoneAt(), lastFile, editSeq, copyBytes, loaded?.data)
            }
        }
        var got: ByteArray? = null
        val result = onFile(fileTimeoutMs) {
            val bytes = gate.read(file).also { got = it }
            // Пустой файл — не пустой Pin, кроме первого запуска по пустому файлу без данных: там показывать нечего.
            val data = if (bytes.isEmpty() && !start.have.hasRecords()) PinData.EMPTY else PinData.read(bytes, start.zone)
            bytes to data
        }
        if (result == null) return locked { gen == generation && missing(file) }
        val error = result.exceptionOrNull()
        if (error == null) {
            val again = locked { if (gen != generation) return false else readDone(start, result.getOrThrow(), modified) }
            keepCopy()
            return again
        }
        val base = locked { if (gen != generation) return false else readFailed(error) } ?: return false
        val salvaged = got?.let { bytes -> onFile(fileTimeoutMs) { PinData.salvage(bytes, start.zone) }?.getOrNull() }
        val again = locked { if (gen != generation) return false else scheduleRepair(base, salvaged) }
        keepCopy()
        return again
    }

    /** Файла нет или папка не ответила. */
    private fun missing(file: File): Boolean {
        failRead(ReadFailure.MISSING)
        // Есть копия на этом компьютере — тихо работаем с ней; без копии показать нечего — говорим прямо.
        if (loaded?.data != null) {
            goOffline()
        } else if (readFailures >= 3) {
            problem = "Файл не найден: ${file.path}. Если он на другом компьютере — проверьте, что тот включён и папка доступна; " +
                "если на Google Диске — что Диск запущен."
        }
        return false
    }

    private fun failRead(kind: ReadFailure) {
        if (readFailure == kind) readFailures++ else { readFailure = kind; readFailures = 1 }
    }

    /** Файл прочитан. true — шаг удался. */
    private fun readDone(start: ReadStart, read: Pair<ByteArray, PinData>, modified: Long): Boolean {
        val (bytes, data) = read
        knownModified = modified
        readFailure = null
        readFailures = 0
        problem = null
        goOnline()
        copyBytes = null
        // Содержимое то же, что уже разобрано (Диск трогает файл, сосед записал то же) — данные не пересобираем, копию не переписываем.
        val same = start.known?.first?.contentEquals(bytes) == true || (start.copy?.contentEquals(bytes) == true && pending == null)
        if (same) {
            lastFile = bytes to (start.known?.second ?: start.have ?: data)
            return true
        }
        lastFile = bytes to data
        // За время чтения появилась своя правка: файл не подменяет данные — правка уйдёт в него, слитая с прочитанным.
        if (editSeq != start.edits) return true
        loaded = Loaded(data, modified)
        copyEncoded = if (bytes.isEmpty()) null else bytes
        return true
    }

    /** Файл на месте, но не читается: посчитать неудачу; данные компьютера — если пора чинить файл. */
    private fun readFailed(error: Throwable): PinData? {
        failRead(
            if (error is FileBusyException) ReadFailure.BUSY else if (error is FileNotFoundException) ReadFailure.MISSING else ReadFailure.DAMAGED,
        )
        if (readFailure == ReadFailure.MISSING && loaded?.data != null) goOffline()
        // Диск часто отдаёт файл недокачанным: молчим полминуты и пробуем снова.
        if (readFailures >= 10) problem = "Не удаётся прочитать файл (${error.reason()}). Повторяю каждые 3 секунды."
        // Файл испорчен уже минуту (не занят и не недокачан): чиним его — данными этого компьютера и тем, что из файла читается.
        val base = loaded?.data ?: return null
        return base.takeIf { readFailure == ReadFailure.DAMAGED && readFailures >= REPAIR_AFTER }
    }

    /** Починка: данные компьютера сливаются с прочитанным из испорченного файла и идут в него следующей записью. */
    private fun scheduleRepair(base: PinData, salvaged: PinData?): Boolean {
        val rescued = salvaged?.entries?.count { base.byId[it.id] == null } ?: 0
        val merged = if (salvaged == null || salvaged.entries.isEmpty() && salvaged.journal.isEmpty()) base else Edits.merge(base, salvaged)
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
        val result = onFile(fileTimeoutMs) {
            val (merged, bytes) = gate.update<Pair<PinData, ByteArray>>(file) { current ->
                // Испорченный файл (оборванная запись) не мешает: в памяти полные данные — они его и заменят.
                // Файл тот же, что мы читали или писали последним, — его данные уже в памяти, разбирать незачем.
                val onDisk = when {
                    current.isEmpty() -> PinData.EMPTY
                    known != null && known.first.contentEquals(current) -> known.second
                    else -> readOrEmpty(current, z)
                }
                val merged = Edits.merge(edited, onDisk)
                val bytes = Edits.toBytes(merged, z)
                (merged to bytes) to bytes
            }
            Triple(merged, bytes, gate.modified(file))
        }
        if (result == null) return locked { gen == generation && failedWrite(file, null, reachable = false) }
        val error = result.exceptionOrNull()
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
        told?.let { text -> notify("Pin — файл восстановлен", text) }
        keepCopy()
        return ok
    }

    /** Запись удалась: в файле — слитые данные; правка, пришедшая за время записи, остаётся и ждёт своего шага. Возвращает текст уведомления, если закончилась починка. */
    private fun saved(file: File, edited: PinData, written: Triple<PinData, ByteArray, Long>): String? {
        val (merged, bytes, modified) = written
        lastFile = bytes to merged
        knownModified = modified
        writeFailures = 0
        problem = null
        goOnline()
        copyBytes = null
        val newer = pending
        if (newer == null || newer === edited) {
            pending = null
            unsaved = false
            loaded = Loaded(merged, modified)
            copyEncoded = bytes
        } else {
            // На экране — правка поверх того, что теперь в файле (с телефонными изменениями в придачу).
            val combined = Edits.merge(newer, merged)
            pending = combined
            loaded = Loaded(combined, modified)
            copyEncoded = null
        }
        val done = repairing ?: return null
        repairing = null
        if (done.rescued == 0) return "Файл ${file.name} был испорчен — восстановил его из копии на этом компьютере."
        val n = done.rescued
        return "Файл ${file.name} был испорчен — восстановил его из копии на этом компьютере и добавил $n ${RuText.plural(n, "запись", "записи", "записей")}, " +
            "${RuText.plural(n, "которую", "которые", "которые")} удалось прочитать из самого файла."
    }

    /** Запись не удалась: папка недоступна — не беда; иначе — считать неудачи и сказать, если затянулось. */
    private fun failedWrite(file: File, error: Throwable?, reachable: Boolean): Boolean {
        writeFailures++
        if (!reachable) {
            goOffline()
            writeFailures = 0
        } else if (writeFailures >= 10) {
            problem = "Не удаётся сохранить в файл (${error.reason()}). Правки не потеряны — сохраню, как только файл освободится."
        }
        return false
    }

    private fun readOrEmpty(bytes: ByteArray, zone: ZoneId): PinData =
        try {
            PinData.read(bytes, zone)
        } catch (e: java.io.IOException) {
            PinData.EMPTY
        }

    /** Копия на этом компьютере пишется, как только правка появилась, — своей очередью, не за общим файлом. */
    private fun keepCopy() {
        locked {
            if (copyJob?.isActive == true) return // уже пишет: в конце увидет новую правку
            val data = pending ?: loaded?.data ?: return
            val holds = copyHolds
            if (holds != null && holds.first === data && holds.second == (pending != null)) return
            copyJob = scope.launch { copyLoop() }
        }
    }

    /** Что записать в копию. */
    private class CopyWrite(val path: String, val data: PinData, val waits: Boolean, val encoded: ByteArray?)

    private suspend fun copyLoop() {
        val me = coroutineContext[Job]
        try {
            while (true) {
                val job = locked {
                    val p = path ?: return
                    val data = pending ?: loaded?.data ?: return
                    val waits = pending != null
                    val holds = copyHolds
                    if (holds != null && holds.first === data && holds.second == waits) return
                    CopyWrite(p, data, waits, copyEncoded?.takeIf { !waits && lastFile?.second === data })
                }
                val error = withContext(copyLane) { runCatching { local.save(job.path, job.data, job.waits, zoneAt(), job.encoded) }.exceptionOrNull() }
                val again = locked {
                    if (copyEncoded === job.encoded) copyEncoded = null
                    if (error == null) {
                        copyHolds = job.data to job.waits
                        copyProblem = null
                    } else {
                        copyProblem = "Не удалось записать копию на этом компьютере (${error.reason()}). " +
                            "Не закрывайте Pin, пока правки не уедут в файл: пока они только в памяти."
                    }
                    error == null
                }
                if (!again) return
            }
        } finally {
            locked { if (copyJob === me) copyJob = null }
        }
    }

    /**
     * Применить правку: сразу на экране и в копию на этом компьютере, затем — в файл (при неудаче — повтор каждую секунду).
     * Возвращает false, когда применить нечего: данных ещё нет, правило отказало (причина — в [problem]) или правка ничего не меняет.
     */
    fun commit(change: (PinData) -> PinData): Boolean {
        synchronized(stateLock) {
            val current = loaded?.data ?: return false
            // Правка, которая не удалась (например, лимит вложений), — сообщением, а не падением программы.
            val edited = try {
                change(current)
            } catch (e: IllegalArgumentException) {
                problem = e.message
                return false
            }
            if (edited === current) return false
            pending = edited
            unsaved = true
            editSeq++
            loaded = loaded?.copy(data = edited)
            copyBytes = null
            copyEncoded = null
        }
        keepCopy()
        poke()
        return true
    }

    /**
     * Правка известной записи ([id]; null — новая). false — записи уже нет: удалена на другом устройстве или в другом файле.
     * Правка не применена, и окно правки не закрывают молча: набранное ещё можно забрать.
     */
    fun commitEdit(id: String?, change: (PinData) -> PinData): Boolean {
        synchronized(stateLock) {
            if (id != null && loaded?.data?.byId?.get(id)?.deleted != false) return false
        }
        return commit(change)
    }

    /** Записи, о которой шла речь, больше нет: удалена на другом устройстве или открыт другой файл. */
    fun gone(id: String?): Boolean = synchronized(stateLock) { id != null && loaded?.data?.byId?.get(id)?.deleted != false }

    /**
     * «Сохранить» в окне привычки, плана, человека, важной даты или списка. Записи может уже не быть (удалили на другом
     * устройстве, пока окно открыто): правка не применяется, окно остаётся открытым — набранное ещё можно скопировать, —
     * и об этом говорится вместо того, чтобы закрыть окно молча.
     */
    fun commitEditOrNotice(id: String?, change: (PinData) -> PinData): Boolean {
        val ok = commitEdit(id, change)
        if (!ok && gone(id)) Notifier.show("Записи больше нет", "Этой записи нет в файле — её удалили на другом устройстве. Изменения не сохранены.")
        return ok
    }

    /**
     * Дать хранилищу закончить работу перед выходом: идущая запись доводится до конца (оборванная оставила бы файл
     * наполовину переписанным), несохранённые правки — в копию. true — всё записано и в файл.
     */
    suspend fun drain(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        fun left() = (deadline - System.currentTimeMillis()).coerceAtLeast(0L)
        locked { closing = true }
        try {
            locked { worker }?.takeIf { it.isActive }?.let { withTimeoutOrNull(left()) { it.join() } }
            locked { copyJob }?.takeIf { it.isActive }?.let { withTimeoutOrNull(left()) { it.join() } }
            copyLoop()
            val gen = locked { generation }
            // Без связи с файлом последнюю попытку не делаем: она висела бы до ответа системы, а правки уже в копии.
            val done = locked { pending == null || offline } || (withTimeoutOrNull(left()) { flush(gen) } ?: false)
            copyLoop()
            return done && locked { pending == null }
        } finally {
            locked { closing = false }
        }
    }
}

/** Файл занят другим компьютером — повторим чуть позже, правки ждут в памяти. */
class FileBusyException : java.io.IOException("файл сейчас сохраняет другой компьютер")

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
        if (file.parentFile?.isDirectory == false) throw java.io.FileNotFoundException("нет папки ${file.parent}")
        RandomAccessFile(file, "rw").use { raf ->
            val lock = tryLock(raf.channel, shared = false)
            if (lock === BUSY) throw FileBusyException()
            try {
                val (result, bytes) = transform(readAll(raf))
                raf.seek(0)
                raf.write(bytes)
                raf.setLength(bytes.size.toLong())
                raf.channel.force(true)
                // Проверка: в файле ровно то, что записали (иначе правки остаются в памяти и запись повторится).
                if (!readAll(raf).contentEquals(bytes)) throw java.io.IOException("после записи в файле не то, что записано")
                return result
            } finally {
                (lock as? java.nio.channels.FileLock)?.release()
            }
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
        require(size <= Int.MAX_VALUE) { "файл слишком большой" }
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
class LocalCopy(private val dir: File = defaultDir()) {
    /** [bytes] — архив копии, как он лежит на диске: общий файл с тем же содержимым не пересобирает данные заново. */
    data class Copy(val data: PinData, val unsaved: Boolean, val bytes: ByteArray? = null)

    /** Почему последняя попытка [load] не удалась; null — копии нет или она прочиталась. */
    var unreadable: String? = null
        private set

    private fun key(path: String): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(path.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    private fun zipOf(path: String) = File(dir, "copy-${key(path)}.zip")
    private fun metaOf(path: String) = File(dir, "copy-${key(path)}.properties")
    private fun blobsOf(path: String) = File(dir, "copy-${key(path)}-attachments")

    fun save(path: String, data: PinData, unsaved: Boolean, zone: ZoneId, encoded: ByteArray? = null) {
        dir.mkdirs()
        // Сначала во временные файлы, потом подменяем: при сбое посреди записи старая копия остаётся целой.
        val tmpZip = File(dir, zipOf(path).name + ".tmp")
        // Готовый Pin.zip (может быть и с вложениями — при чтении они просто окажутся в памяти) или упаковать заново.
        tmpZip.writeBytes(encoded ?: Edits.toBytes(PinData(data.entries, data.people, data.lists, data.journal, emptyMap()), zone))
        val props = java.util.Properties().apply {
            setProperty("path", path)
            setProperty("unsaved", unsaved.toString())
        }
        val tmpMeta = File(dir, metaOf(path).name + ".tmp")
        tmpMeta.outputStream().use { props.store(it, "Pin: копия на этом компьютере") }
        // Вложения: новые — дописать, ненужные — убрать.
        val blobs = blobsOf(path)
        val wanted = data.entries.filter { !it.deleted }.flatMap { com.sonnik.pin.engine.Attachments.parse(it.attachments) }
        for (a in wanted) {
            val bytes = data.blob(a) ?: continue
            val f = File(blobs, "${a.id}/${a.name}")
            if (f.isFile && f.length() == bytes.size.toLong()) continue
            f.parentFile.mkdirs()
            f.writeBytes(bytes)
        }
        val ids = wanted.mapTo(HashSet()) { it.id }
        blobs.listFiles()?.filter { it.isDirectory && it.name !in ids }?.forEach { it.deleteRecursively() }
        java.nio.file.Files.move(tmpZip.toPath(), zipOf(path).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        java.nio.file.Files.move(tmpMeta.toPath(), metaOf(path).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
    }

    /** Копия для файла [path] (своя у каждого файла); null — копии нет или она не читается (тогда [unreadable] называет причину). */
    fun load(path: String, zone: ZoneId): Copy? {
        unreadable = null
        return runCatching {
            val zip = zipOf(path).takeIf { it.isFile } ?: legacyZip(path) ?: return null
            val meta = metaOf(path).takeIf { it.isFile } ?: File(dir, "local.properties")
            // Оба файла читаем через Files, с разрешением на замену: FileInputStream не даёт Windows подменить копию
            // в save(), пока её читают, — замена падает с «файл занят другим процессом», а keepLocal глотает ошибку.
            val props = java.util.Properties().apply { if (meta.isFile) java.nio.file.Files.newInputStream(meta.toPath()).use { load(it) } }
            if (props.getProperty("path") != path) return null
            val raw = java.nio.file.Files.readAllBytes(zip.toPath())
            // Пустой архив копии — пустой Pin: прежние версии оставляли такую копию под нулевым общим файлом.
            val data = if (raw.isEmpty()) PinData.EMPTY else PinData.read(raw, zone)
            val blobs = blobsOf(path)
            val restored = data.entries.flatMap { com.sonnik.pin.engine.Attachments.parse(it.attachments) }.mapNotNull { a ->
                File(blobs, "${a.id}/${a.name}").takeIf { it.isFile }?.let { a.path to it.readBytes() }
            }.toMap()
            Copy(PinData(data.entries, data.people, data.lists, data.journal, data.blobs + restored), props.getProperty("unsaved") == "true", raw)
        }.onFailure { unreadable = it.reason() }.getOrNull()
    }

    /** Копия из 0.67 (один файл на все пути). */
    private fun legacyZip(path: String): File? {
        val meta = File(dir, "local.properties").takeIf { it.isFile } ?: return null
        val props = java.util.Properties().apply { meta.inputStream().use { load(it) } }
        return File(dir, "local.zip").takeIf { props.getProperty("path") == path && it.isFile }
    }

    companion object {
        fun defaultDir(): File =
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "Pin-data") }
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
