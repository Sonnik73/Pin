package com.sonnik.pin.sync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFile
import com.sonnik.pin.data.SharedFileSecret
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import com.sonnik.pin.engine.tr

/**
 * Одна синхронизация в один момент: периодическая и разовая работы — разные уникальные имена, WorkManager запускает
 * их параллельно, а оба читают и пишут один общий файл и одну временную папку. Второй дождётся первого и, увидев
 * «всё уже сошлось», тут же закончит.
 */
object SyncLock {
    val mutex = Mutex()
}

/** Состояние хранения одним файлом: где файл и как прошла последняя синхронизация. */
data class FileSyncState(
    val uri: String? = null,
    /** Запрос на полное чтение переживает замену фоновой работы и перезапуск процесса. */
    val refreshId: String? = null,
    val lastAt: Long = 0,
    val error: String? = null,
    /** Общий файл оказался испорчен (оборван) и заменён данными этого телефона — стоит сказать пользователю. */
    val repaired: Boolean = false,
    /** Копия испорченного файла (путь в папке приложения), сохранённая при починке; null — копии нет. */
    val brokenCopy: String? = null,
    /** Запись архива, на которой чтение остановилось («» — оборван между записями); null — не известно. */
    val brokenAt: String? = null,
    val hasPrevious: Boolean = false,
) {
    val enabled: Boolean get() = uri != null
}

/**
 * Хранение одним zip-файлом через системное окно «Сохранить в…» — например, на Google Диске через его приложение.
 * Не нужны ни вход в Google, ни Google Cloud: файл отправляет в облако само приложение Диска.
 * Настройки — на устройстве (SharedPreferences), в синхронизацию не попадают.
 */
class FileSyncSettings(context: Context) {
    // Только последняя версия перед заменой. Не отправляем с резервной копией Android.
    internal val previous = File(context.noBackupFilesDir, "Pin-previous.zip")
    private val prefs = context.getSharedPreferences("file_sync", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<FileSyncState> = _state.asStateFlow()

    private fun read() = FileSyncState(
        uri = prefs.getString(KEY_URI, null),
        refreshId = prefs.getString(KEY_REFRESH, null),
        lastAt = prefs.getLong(KEY_LAST, 0),
        error = prefs.getString(KEY_ERROR, null),
        repaired = prefs.getBoolean(KEY_REPAIRED, false),
        brokenCopy = prefs.getString(KEY_BROKEN_COPY, null),
        brokenAt = prefs.getString(KEY_BROKEN_AT, null),
        hasPrevious = prefs.contains(KEY_URI) && previous.isFile,
    )

    @Synchronized
    fun update(change: (FileSyncState) -> FileSyncState) {
        val old = _state.value
        val s = change(old)
        if (s.uri != old.uri || (s.refreshId != null && s.refreshId != old.refreshId)) {
            previous.delete()
        }
        prefs.edit().putString(KEY_URI, s.uri).putString(KEY_REFRESH, s.refreshId).putLong(KEY_LAST, s.lastAt).putString(KEY_ERROR, s.error).putBoolean(KEY_REPAIRED, s.repaired)
            .putString(KEY_BROKEN_COPY, s.brokenCopy).putString(KEY_BROKEN_AT, s.brokenAt).apply()
        _state.value = s.copy(hasPrevious = s.enabled && previous.isFile)
    }

    /** Проверенная версия остаётся в исходном виде, без расшифровки. При включении пароля
     * старый открытый архив не сохраняем. Копия должна быть на месте до открытия потока «wt». */
    @Synchronized
    internal fun beforeReplace(initial: FileSyncState, checked: File, outgoing: File) {
        val current = _state.value
        if (!current.enabled || current.uri != initial.uri || current.refreshId != initial.refreshId) {
            throw CancellationException("SAF: document changed")
        }
        if (checked.length() == 0L) return
        if (SecretArchive.isEncrypted(outgoing) && !SecretArchive.isEncrypted(checked)) {
            deletePrevious()
            return
        }
        java.nio.file.Files.move(checked.toPath(), previous.toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        _state.value = current.copy(hasPrevious = true)
    }

    @Synchronized
    fun deletePrevious() {
        previous.delete()
        _state.value = _state.value.copy(hasPrevious = previous.isFile)
    }

    private companion object {
        const val KEY_URI = "uri"
        const val KEY_REFRESH = "refresh_id"
        const val KEY_LAST = "last_at"
        const val KEY_ERROR = "error"
        const val KEY_REPAIRED = "repaired"
        const val KEY_BROKEN_COPY = "broken_copy"
        const val KEY_BROKEN_AT = "broken_at"
    }
}

/**
 * Итог синхронизации с файлом. [repaired] — файл был испорчен и заменён данными этого телефона; [brokenCopy] — куда
 * сохранена его копия (путь; null — копию не сохраняли), [brokenAt] — на какой записи чтение остановилось.
 */
data class FileSyncReport(
    val imported: PinRepository.ImportReport?,
    val written: Boolean,
    val repaired: Boolean = false,
    val brokenCopy: String? = null,
    val brokenAt: String? = null,
)

/** Размер и время изменения документа — быстрая сверка «файл не менялся» без чтения (0.91). */
data class FileSyncStat(val size: Long, val modified: Long) {
    fun format(): String = "$size#$modified"

    companion object {
        fun parse(text: String?): FileSyncStat? = text?.split('#')?.takeIf { it.size == 2 }?.let { (s, m) ->
            s.toLongOrNull()?.let { size -> m.toLongOrNull()?.let { mod -> FileSyncStat(size, mod) } }
        }?.takeIf { it.size > 0 && it.modified > 0 }
    }
}

/**
 * Слияние с файлом: прочитать архив (правки другого устройства) → слить с базой (задачи по полям, журнал без дублей)
 * → записать актуальный архив, если он изменился. Чтение и запись — функциями, чтобы проверять без Android.
 */
object FileSyncEngine {
    /** То же над байтами — для проверок; внутри работает через временные файлы. */
    suspend fun sync(
        repo: PinRepository,
        read: suspend () -> ByteArray?,
        write: suspend (ByteArray) -> Unit,
        repairDelayMs: Long = REPAIR_DELAY_MS,
        brokenDir: File? = null,
        secret: SharedFileSecret? = null,
    ): FileSyncReport {
        val tmp = java.nio.file.Files.createTempDirectory("pin-sync").toFile()
        try {
            return syncFiles(
                repo, tmp,
                readInto = { f -> read()?.let { f.writeBytes(it); true } ?: false },
                write = { f -> write(f.readBytes()) },
                readBack = { read()?.let(::md5) },
                repairDelayMs = repairDelayMs,
                brokenDir = brokenDir,
                secret = secret,
            )
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Сколько раз перечитать оборванный архив и с какой паузой, прежде чем считать его погибшим. */
    const val REPAIR_ATTEMPTS = 3
    const val REPAIR_DELAY_MS = 2_000L

    /** Сколько копий испорченного файла хранить в [brokenDir]: старые удаляются. */
    const val BROKEN_COPIES = 2

    /**
     * Синхронизация через временные файлы в [tmpDir]: архив и вложения идут потоком, в памяти не копятся.
     * - [readInto] кладёт текущий Pin.zip во временный файл (false — файла ещё нет).
     * - [stat] помогает отличить пустой документ от сбоя провайдера. Размер и время не определяют версию.
     * - Перед открытием на запись ещё раз сверяем байты документа. При изменении повторяем слияние.
     * - Оборванный архив чаще значит «другое устройство пишет прямо сейчас»: он перечитывается ([REPAIR_ATTEMPTS] раз
     *   с паузой [repairDelayMs]) и чинится — заменяется полными данными этого телефона, — только если так и остался оборванным.
     *   Перед заменой из него читается всё, что читается целиком (эти записи сливаются с базой), а сам файл сохраняется
     *   копией в [brokenDir] (null — копию не хранить).
     * - После записи [readBack] (если задан) сверяет файл с записанным; не совпало — в файл успело записаться другое
     *   устройство: оно перечитывается и сливается, объединение записывается ещё раз.
     * - Отпечаток базы берётся до выгрузки: правка, сделанная пока собирался архив, останется «неотправленной» и уедет в следующий раз.
     * - Пароль общего файла ([secret]): закрытый файл раскрывается паролем телефона, все сверки идут по открытому архиву,
     *   а телефон с паролем пишет файл закрытым ([SharedFile]). Файл закрыт, а раскрыть нечем, — [SecretArchive.Problem],
     *   ничего не записывается. Закрытый, но оборванный файл раскрыть нельзя — его чинит общий путь.
     */
    suspend fun syncFiles(
        repo: PinRepository,
        tmpDir: File,
        readInto: suspend (File) -> Boolean,
        write: suspend (File) -> Unit,
        readBack: (suspend () -> String?)? = null,
        stat: (suspend () -> FileSyncStat?)? = null,
        repairDelayMs: Long = REPAIR_DELAY_MS,
        brokenDir: File? = null,
        /** Пароль общего файла на этом телефоне; null — без шифрования. */
        secret: SharedFileSecret? = null,
    ): FileSyncReport = SyncLock.mutex.withLock {
        tmpDir.mkdirs()
        val current = File(tmpDir, "pin-current.zip")
        val opened = File(tmpDir, "pin-opened.zip")
        val fresh = File(tmpDir, "pin-fresh.zip")
        val sealed = File(tmpDir, "pin-sealed.zip")
        var imported: PinRepository.ImportReport? = null
        var repaired = false
        var brokenAt: String? = null
        var brokenCopy: String? = null
        var written = false
        var settled = false
        var freshHash = ""
        var fingerprint = ""
        var docStat: FileSyncStat? = null
        // Документ на «Диске» закрыт паролем (последний раз, когда его читали).
        var docSealed = false
        // Сравниваем именно байты у провайдера, до раскрытия паролем. У SAF нет условной
        // записи по ревизии, поэтому нужна проверка и непосредственно до, и после замены.
        val checkFile = File(tmpDir, "pin-check.zip")
        var revision: String? = null
        suspend fun readDocument(): Boolean {
            docSealed = false
            val exists = readInto(current)
            if (!exists || current.length() == 0L) {
                check((stat?.invoke()?.size ?: 0L) <= 0L) { tr("Файл недоступен для чтения") }
                revision = if (exists) md5(current) else null
                return false
            }
            revision = md5(current)
            if (secret == null || !SecretArchive.isEncrypted(current)) {
                docSealed = false
                return true
            }
            docSealed = true
            try {
                SharedFile.decrypt(current, secret, opened)
            } catch (e: SecretArchive.Problem) {
                // Пароля нет или он не тот: остановиться, ничего не записывая. Оборванный закрытый файл раскрыть нельзя —
                // он останется как есть, и его чинит общий путь: перечитать, слить целое, заменить данными телефона.
                if (e.reason == SecretArchive.Problem.Reason.PASSWORD) throw e
                return true
            }
            opened.copyTo(current, overwrite = true)
            opened.delete()
            return true
        }
        try {
            val saved = repo.settings()
            docStat = stat?.invoke()
            var has = readDocument()
            fun plainHash() = if (!has) null else if (docSealed) md5(current) else revision
            var currentHash = plainHash()
            fun shouldSeal(): Boolean {
                if (secret == null || !secret.encrypt()) return false
                check(secret.password() != null) { tr("Файл недоступен для записи") }
                return true
            }
            // Файл тот же, что после прошлой синхронизации, и в базе ничего не менялось — делать нечего.
            // Без этого каждая проверка разбирала весь архив (на большой базе — секунды на телефоне).
            val synced = saved.fileSyncHash
            if (currentHash != null && docSealed == shouldSeal() && synced == currentHash + "#" + repo.dataFingerprint()) {
                return FileSyncReport(null, false)
            }
            for (pass in 0..2) {
                // Файл тот же, что после прошлой синхронизации, — всё из него уже в базе: читать незачем, только записать правки.
                val fileKnown = currentHash != null && synced?.substringBefore('#') == currentHash
                if (has && !fileKnown) {
                    val outcome = importArchive(repo, current, { readDocument() }, repairDelayMs, brokenDir)
                    currentHash = plainHash()
                    if (outcome.report != null) imported = outcome.report
                    repaired = repaired || outcome.repaired
                    brokenAt = outcome.brokenAt ?: brokenAt
                    brokenCopy = outcome.brokenCopy ?: brokenCopy
                }
                if (pass == 0) runCatching { repo.pruneAttachments() }
                // Отпечаток — до выгрузки (см. выше).
                fingerprint = repo.dataFingerprint()
                // Вложения едут в том же архиве (папка attachments/).
                fresh.outputStream().buffered().use { out ->
                    Archive.writeSources(out, repo.exportFiles(includeDeleted = true), repo.blobFiles().map { (path, f) -> path to { f.inputStream() } })
                }
                freshHash = md5(fresh)
                // Телефон с паролем закрывает общий файл шифром. Только что заданный пароль закрывает и открытый файл,
                // хотя данные те же, — иначе файл лежал бы открытым, пока не поменяются данные.
                val sealing = shouldSeal()
                // Записывать нечего: файл уже такой.
                if (has && currentHash == freshHash && sealing == docSealed) {
                    settled = true
                    return FileSyncReport(imported, written, repaired, brokenCopy, brokenAt)
                }
                val outgoing = if (sealing) closeWithPassword(fresh, sealed, secret!!) else fresh
                val beforeWrite = if (readBack != null) readBack()
                    else if (readInto(checkFile)) md5(checkFile) else null
                if (beforeWrite != revision) {
                    check(pass < 2) { tr("файл после записи не совпадает с записанным") }
                    has = readDocument()
                    currentHash = plainHash()
                    continue
                }
                write(outgoing)
                written = true
                // Сверка — с тем, что записали: закрытые байты каждый раз новые (случайная соль).
                if (readBack == null || readBack() == md5(outgoing)) {
                    settled = true
                    // Файл записан открытым: убранный пароль больше не нужен — раскрывать им уже нечего.
                    if (!sealing) secret?.forget()
                    return FileSyncReport(imported, written, repaired, brokenCopy, brokenAt)
                }
                check(pass < 2) { tr("файл после записи не совпадает с записанным") }
                // Пишет кто-то ещё: читаем, что там теперь, сливаем — и записываем объединение.
                has = readDocument()
                currentHash = if (has) md5(current) else null
            }
            error(tr("недостижимо"))
        } finally {
            // Запомнить, с чем сошлись: файл теперь совпадает с [fresh], база — с отпечатком.
            // Только после нормального конца: при ошибке файл может быть чужим.
            if (settled) {
                // Статистику документа берём заново: после записи время могло измениться.
                val endStat = stat?.invoke() ?: docStat
                repo.updateSettingsQuietly {
                    it.copy(
                        fileSyncHash = freshHash + "#" + fingerprint,
                        fileSyncStat = endStat?.takeIf { s -> s.size > 0 && s.modified > 0 }?.format(),
                    )
                }
            }
            current.delete()
            opened.delete()
            fresh.delete()
            sealed.delete()
            checkFile.delete()
        }
    }

    /** Открытый архив [plain] — закрытым общим файлом [into] (паролем телефона); при недоступности пароля запись отменяется. */
    private fun closeWithPassword(plain: File, into: File, secret: SharedFileSecret): File {
        val password = secret.password()?.toCharArray() ?: error(tr("Файл недоступен для записи"))
        into.outputStream().buffered().use { out ->
            SecretArchive.write(out, password) { s -> plain.inputStream().buffered().use { it.copyTo(s) } }
        }
        return into
    }

    /** Итог чтения общего файла: отчёт импорта и — если файл так и остался испорченным — где остановилось чтение и куда взята копия. */
    private class Imported(val report: PinRepository.ImportReport?, val repaired: Boolean, val brokenAt: String? = null, val brokenCopy: String? = null)

    /**
     * Прочитать архив и слить с базой. Оборванный файл перечитывается ([REPAIR_ATTEMPTS] раз с паузой): другой телефон
     * может писать его прямо сейчас. Так и остался испорченным — прежде его содержимое пропадало без следа; теперь
     * из целой части читается всё, что читается, копия файла сохраняется в [brokenDir] и только потом файл заменяется
     * данными этого телефона ([salvage]). Вложение больше предела не обрезается молча: оно пропускается и попадает в отчёт.
     */
    private suspend fun importArchive(
        repo: PinRepository,
        current: File,
        readInto: suspend (File) -> Boolean,
        repairDelayMs: Long,
        brokenDir: File?,
    ): Imported {
        for (attempt in 0 until REPAIR_ATTEMPTS) {
            try {
                if (!Archive.isComplete(current)) throw java.util.zip.ZipException("архив оборван")
                val content = current.inputStream().buffered().use { input ->
                    Archive.readContent(input, onBlob = { path, stream -> repo.importBlob(path, stream) })
                }
                return Imported(merge(repo, content), repaired = false)
            } catch (e: java.io.IOException) {
                // Читаем свой временный файл, так что ошибка чтения — это испорченный архив (ZipException, обрыв).
                if (attempt < REPAIR_ATTEMPTS - 1) {
                    delay(repairDelayMs)
                    // Пока ждали, другой писатель мог закончить — или удалить файл.
                    if (!readInto(current) || current.length() == 0L) throw java.io.IOException("SAF: incomplete read")
                }
            }
        }
        return salvage(repo, current, brokenDir)
    }

    /** Слить прочитанные файлы с базой; пропущенное при чтении (больше предела) добавляется к отчёту. */
    private suspend fun merge(repo: PinRepository, content: Archive.Content): PinRepository.ImportReport? {
        val report = if (content.files.isEmpty()) null else repo.importFiles(content.files)
        return if (content.skipped.isEmpty()) report else report?.copy(skipped = report.skipped + content.skipped)
    }

    /**
     * Файл трижды не прочитался целиком. Сначала — копия испорченного файла целиком: что было в нём от других устройств,
     * больше нигде не осталось. Затем читается всё, что читается до первой испорченной записи, и сливается с базой —
     * дальше синхронизация перезаписывает файл уже с этими записями.
     */
    private suspend fun salvage(repo: PinRepository, current: File, brokenDir: File?): Imported {
        val copy = brokenDir?.let { keepBrokenCopy(current, it, repo.now())?.path }
        val content = try {
            current.inputStream().buffered().use { input ->
                Archive.readContent(input, onBlob = { path, stream -> repo.importBlob(path, stream) }, salvage = true)
            }
        } catch (e: Exception) {
            Archive.Content(emptyList(), emptyList(), brokenAt = "")
        }
        return Imported(merge(repo, content), repaired = true, brokenAt = content.brokenAt ?: "", brokenCopy = copy)
    }

    private const val BROKEN_NAME = "Pin-broken"
    private val BROKEN_STAMP = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss").withZone(java.time.ZoneId.systemDefault())

    /** Копия испорченного файла в [dir] под именем с датой-временем [at]; хранятся [BROKEN_COPIES] новых, старые удаляются. Не вышло — null. */
    internal fun keepBrokenCopy(broken: File, dir: File, at: Long): File? = runCatching {
        dir.mkdirs()
        val stamp = BROKEN_STAMP.format(java.time.Instant.ofEpochMilli(at))
        var copy = File(dir, "$BROKEN_NAME $stamp.zip")
        var n = 2
        while (copy.exists()) copy = File(dir, "$BROKEN_NAME $stamp (${n++}).zip")
        broken.copyTo(copy, overwrite = true)
        // Новизна — по имени (дата-время в имени): время изменения файла у только что записанных копий одинаково.
        dir.listFiles()?.filter { it.isFile && it.name.startsWith(BROKEN_NAME) }
            ?.sortedBy { it.name }?.dropLast(BROKEN_COPIES)?.forEach { it.delete() }
        copy
    }.getOrNull()

    fun md5(file: File): String = file.inputStream().use(::md5)

    fun md5(input: java.io.InputStream): String = readRevision(input, null)

    internal fun readRevision(input: java.io.InputStream, copy: java.io.OutputStream?): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            copy?.write(buf, 0, n)
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun md5(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
}

/** Синхронизация с файлом в фоне: при запуске, вскоре после изменений и раз в несколько часов. */
class FileSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as PinApp
        val settings = app.fileSync
        val initial = settings.state.value
        val uri = initial.uri?.let(Uri::parse) ?: return Result.success()
        val resolver = applicationContext.contentResolver
        // Своя временная папка на запуск: вторая работа, дождавшись первой ([SyncLock]), не найдёт здесь полуфайлов.
        val tmp = java.nio.file.Files.createTempDirectory(File(applicationContext.cacheDir, "file-sync").apply { mkdirs() }.toPath(), "run-").toFile()
        fun errorForDocument(message: String?) {
            settings.update {
                if (it.uri == initial.uri && it.refreshId == initial.refreshId) it.copy(error = message) else it
            }
        }
        return try {
            // Пароль общего файла сменили: считать, что файл не сверялся — его перечитывают и записывают заново,
            // закрытым или открытым ([passwordChanged]).
            if (initial.refreshId != null || inputData.getBoolean(KEY_FORCE, false)) app.repository.updateSettingsQuietly { it.copy(fileSyncHash = null, fileSyncStat = null) }
            val checked = File(tmp, "verified.zip")
            var verifyWrite = false
            val report = FileSyncEngine.syncFiles(
                app.repository,
                tmp,
                readInto = { f ->
                    withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) }; true }
                            ?: throw java.io.IOException("SAF: openInputStream")
                    }
                },
                write = { f ->
                    withContext(Dispatchers.IO) {
                        settings.beforeReplace(initial, checked, f)
                        verifyWrite = true
                        // «wt» — перезаписать целиком (обрезать старое содержимое); после записи — сверка.
                        val out = resolver.openOutputStream(uri, "wt") ?: error(tr("Файл недоступен для записи"))
                        out.use { o -> f.inputStream().use { it.copyTo(o) } }
                    }
                },
                readBack = {
                    withContext(Dispatchers.IO) {
                        val input = resolver.openInputStream(uri) ?: throw java.io.IOException("SAF: openInputStream")
                        if (verifyWrite) {
                            verifyWrite = false
                            input.use(FileSyncEngine::md5)
                        } else {
                            input.use { source -> checked.outputStream().use { FileSyncEngine.readRevision(source, it) } }
                        }
                    }
                },
                // Размер нужен для распознавания неполного чтения.
                stat = {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            resolver.query(uri, arrayOf(OpenableColumns.SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
                                if (c.moveToFirst()) {
                                    val size = c.getLong(0)
                                    val modified = c.getLong(1)
                                    if (!c.isNull(0) && !c.isNull(1)) FileSyncStat(size, modified) else null
                                } else null
                            }
                        }.getOrNull()
                    }
                },
                brokenDir = brokenDir(applicationContext),
                // Общий файл с паролем: раскрыть при чтении паролем телефона, записать закрытым.
                secret = app.sharedFilePassword,
            )
            // «Починено» не снимается само: пользователь должен узнать, что общий файл был испорчен ([acknowledgeRepair]);
            // копия испорченного файла — в папке приложения, пока пользователь её не удалит ([deleteBrokenCopy]).
            settings.update {
                if (it.uri != initial.uri || it.refreshId != initial.refreshId) return@update it
                it.copy(
                    refreshId = null,
                    lastAt = System.currentTimeMillis(),
                    error = null,
                    repaired = it.repaired || report.repaired,
                    brokenCopy = report.brokenCopy ?: it.brokenCopy,
                    brokenAt = report.brokenAt ?: it.brokenAt,
                )
            }
            Result.success()
        } catch (e: CancellationException) {
            // Запуск отменён новой работой (следующая правка) или выключением синхронизации — это не ошибка.
            throw e
        } catch (e: SecurityException) {
            errorForDocument(tr("Нет доступа к файлу — выберите его заново"))
            Result.success()
        } catch (e: SecretArchive.Problem) {
            // Файл закрыт паролем, которого на этом телефоне нет или который не тот: он не тронут. Повторять бессмысленно —
            // в сообщении сказано, что сделать; пароль зададут — синхронизация пойдёт сама ([passwordChanged]).
            errorForDocument(e.message)
            Result.success()
        } catch (e: java.io.FileNotFoundException) {
            errorForDocument(tr("Файл не найден — возможно, его удалили или нет связи"))
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } catch (e: java.io.IOException) {
            errorForDocument(tr("Не получилось прочитать или записать файл — проверьте связь и попробуйте ещё раз"))
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } catch (e: Exception) {
            errorForDocument(e.message ?: e.javaClass.simpleName)
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } finally {
            tmp.deleteRecursively()
        }
    }

    companion object {
        private const val PERIODIC = "file-sync-periodic"
        private const val SOON = "file-sync-soon"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<FileSyncWorker>(6, TimeUnit.HOURS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun requestSoon(context: Context, delaySeconds: Long = 20) {
            val request = OneTimeWorkRequestBuilder<FileSyncWorker>().setInitialDelay(delaySeconds, TimeUnit.SECONDS).build()
            WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, request)
        }

        private const val KEY_FORCE = "force"

        /**
         * Пароль общего файла задали, сменили или убрали: синхронизировать сразу и «заново» — файл перечитывают (старый
         * закрытый раскрывается новым или убранным паролем) и записывают: закрытым, если пароль задан, открытым — если убрали.
         */
        fun passwordChanged(context: Context) {
            (context.applicationContext as PinApp).fileSync.update { it.copy(refreshId = java.util.UUID.randomUUID().toString()) }
            val request = OneTimeWorkRequestBuilder<FileSyncWorker>()
                .setInputData(androidx.work.workDataOf(KEY_FORCE to true))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(context).cancelUniqueWork(SOON)
        }

        /**
         * Папка с копиями испорченных общих файлов. В `no_backup`: папка приложения без резервного копирования — копии
         * величиной с Pin.zip (десятки мегабайт) иначе не влезли бы в квоту облачной копии Android (25 МБ) и сломали бы её.
         */
        internal const val BROKEN_DIR = "broken-shared"

        fun brokenDir(context: Context): File = File(context.applicationContext.noBackupFilesDir, BROKEN_DIR)

        /** Пользователь увидел предупреждение «файл был испорчен и заменён» — больше не показывать. */
        fun acknowledgeRepair(context: Context) {
            (context.applicationContext as PinApp).fileSync.update { it.copy(repaired = false) }
        }

        /** Копия испорченного файла больше не нужна: удалить все копии из папки и снять строку в настройках. */
        fun deleteBrokenCopy(context: Context) {
            brokenDir(context).deleteRecursively()
            (context.applicationContext as PinApp).fileSync.update { it.copy(brokenCopy = null, brokenAt = null) }
        }

        /**
         * Поделиться копией испорченного файла — стандартным обменом файлом, как людьми и вложениями. Файл отдаёт
         * `FileProvider` из папки `shared/` кэша, поэтому копия сначала переписывается туда: вызывать не из главного потока.
         * Не вышло — молча: копия остаётся, строка в настройках тоже.
         */
        fun shareBrokenCopy(context: Context) {
            val app = context.applicationContext as PinApp
            val source = app.fileSync.state.value.brokenCopy?.let(::File)?.takeIf { it.isFile } ?: return
            val dir = File(app.cacheDir, "shared").apply { mkdirs() }
            val file = File(dir, source.name)
            if (!runCatching { source.copyTo(file, overwrite = true) }.isSuccess) return
            val uri = androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("application/zip")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val chooser = Intent.createChooser(send, tr("Копия испорченного файла"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(chooser) }
        }

        /** Запомнить выбранный файл: доступ сохраняется и после перезапуска телефона. */
        fun attach(context: Context, uri: Uri) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .recoverCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            // Новый файл — новое предупреждение о починке; копии испорченного прежнего файла ни к чему.
            brokenDir(context).deleteRecursively()
            (context.applicationContext as PinApp).fileSync.update { FileSyncState(uri = uri.toString(), refreshId = java.util.UUID.randomUUID().toString()) }
            schedule(context)
            requestSoon(context, delaySeconds = 0)
        }

        fun detach(context: Context) {
            val app = context.applicationContext as PinApp
            app.fileSync.state.value.uri?.let { u ->
                runCatching {
                    context.contentResolver.releasePersistableUriPermission(
                        Uri.parse(u),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                }
            }
            app.fileSync.update { FileSyncState() }
            // Копии испорченного файла сделаны ради этого файла — без него они ни к чему.
            deleteBrokenCopy(context)
            cancel(context)
        }
    }
}
