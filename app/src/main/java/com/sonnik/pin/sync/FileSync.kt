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
    val lastAt: Long = 0,
    val error: String? = null,
    /** Общий файл оказался испорчен (оборван) и заменён данными этого телефона — стоит сказать пользователю. */
    val repaired: Boolean = false,
) {
    val enabled: Boolean get() = uri != null
}

/**
 * Хранение одним zip-файлом через системное окно «Сохранить в…» — например, на Google Диске через его приложение.
 * Не нужны ни вход в Google, ни Google Cloud: файл отправляет в облако само приложение Диска.
 * Настройки — на устройстве (SharedPreferences), в синхронизацию не попадают.
 */
class FileSyncSettings(context: Context) {
    private val prefs = context.getSharedPreferences("file_sync", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<FileSyncState> = _state.asStateFlow()

    private fun read() = FileSyncState(
        uri = prefs.getString(KEY_URI, null),
        lastAt = prefs.getLong(KEY_LAST, 0),
        error = prefs.getString(KEY_ERROR, null),
        repaired = prefs.getBoolean(KEY_REPAIRED, false),
    )

    fun update(change: (FileSyncState) -> FileSyncState) {
        val s = change(_state.value)
        prefs.edit().putString(KEY_URI, s.uri).putLong(KEY_LAST, s.lastAt).putString(KEY_ERROR, s.error).putBoolean(KEY_REPAIRED, s.repaired).apply()
        _state.value = s
    }

    private companion object {
        const val KEY_URI = "uri"
        const val KEY_LAST = "last_at"
        const val KEY_ERROR = "error"
        const val KEY_REPAIRED = "repaired"
    }
}

/** Итог синхронизации с файлом. [repaired] — файл был испорчен и заменён данными этого телефона. */
data class FileSyncReport(val imported: PinRepository.ImportReport?, val written: Boolean, val repaired: Boolean = false)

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
 * Слияние с файлом: прочитать архив (правки с другого телефона) → слить с базой (новее — побеждает, журнал без дублей)
 * → записать актуальный архив, если он изменился. Чтение и запись — функциями, чтобы проверять без Android.
 */
object FileSyncEngine {
    /** То же над байтами — для проверок; внутри работает через временные файлы. */
    suspend fun sync(
        repo: PinRepository,
        read: suspend () -> ByteArray?,
        write: suspend (ByteArray) -> Unit,
        repairDelayMs: Long = REPAIR_DELAY_MS,
    ): FileSyncReport {
        val tmp = java.nio.file.Files.createTempDirectory("pin-sync").toFile()
        try {
            return syncFiles(
                repo, tmp,
                readInto = { f -> read()?.let { f.writeBytes(it); true } ?: false },
                write = { f -> write(f.readBytes()) },
                readBack = { read()?.let(::md5) },
                repairDelayMs = repairDelayMs,
            )
        } finally {
            tmp.deleteRecursively()
        }
    }

    /** Сколько раз перечитать оборванный архив и с какой паузой, прежде чем считать его погибшим. */
    const val REPAIR_ATTEMPTS = 3
    const val REPAIR_DELAY_MS = 2_000L

    /**
     * Синхронизация через временные файлы в [tmpDir]: архив и вложения идут потоком, в памяти не копятся.
     * - [readInto] кладёт текущий Pin.zip во временный файл (false — файла ещё нет).
     * - [stat] — размер и время изменения документа; совпадают с прошлой синхронизацией — файл не читаем
     *   и не хэшируем вовсе (провайдеры без этих данных отдают null — тогда сверяем как раньше).
     * - Оборванный архив чаще значит «другое устройство пишет прямо сейчас»: он перечитывается ([REPAIR_ATTEMPTS] раз
     *   с паузой [repairDelayMs]) и чинится — заменяется полными данными этого телефона, — только если так и остался оборванным.
     * - После записи [readBack] (если задан) сверяет файл с записанным; не совпало — в файл успело записаться другое
     *   устройство: оно перечитывается и сливается, объединение записывается ещё раз.
     * - Отпечаток базы берётся до выгрузки: правка, сделанная пока собирался архив, останется «не отправленной» и уедет в следующий раз.
     */
    suspend fun syncFiles(
        repo: PinRepository,
        tmpDir: File,
        readInto: suspend (File) -> Boolean,
        write: suspend (File) -> Unit,
        readBack: (suspend () -> String?)? = null,
        stat: (suspend () -> FileSyncStat?)? = null,
        repairDelayMs: Long = REPAIR_DELAY_MS,
    ): FileSyncReport = SyncLock.mutex.withLock {
        tmpDir.mkdirs()
        val current = File(tmpDir, "pin-current.zip")
        val fresh = File(tmpDir, "pin-fresh.zip")
        var imported: PinRepository.ImportReport? = null
        var repaired = false
        var written = false
        var settled = false
        var freshHash = ""
        var fingerprint = ""
        var docStat: FileSyncStat? = null
        try {
            val saved = repo.settings()
            // Документ не менялся с прошлой синхронизации — его MD5 можно взять из настроек, не читая файл.
            docStat = stat?.invoke()
            val statSame = docStat != null && docStat == FileSyncStat.parse(saved.fileSyncStat)
            val savedHash = saved.fileSyncHash?.substringBefore('#')
            var has: Boolean
            var currentHash: String? = null
            if (statSame && savedHash != null) {
                has = true
                currentHash = savedHash
            } else {
                has = readInto(current) && current.length() > 0
                if (has) currentHash = md5(current)
            }
            // Файл тот же, что после прошлой синхронизации, и в базе ничего не менялось — делать нечего.
            // Без этого каждая проверка разбирала весь архив (на большой базе — секунды на телефоне).
            val synced = saved.fileSyncHash
            if (currentHash != null && synced == currentHash + "#" + repo.dataFingerprint()) {
                return FileSyncReport(null, false)
            }
            for (pass in 0..1) {
                // Файл тот же, что после прошлой синхронизации, — всё из него уже в базе: читать незачем, только записать правки.
                val fileKnown = currentHash != null && synced?.substringBefore('#') == currentHash
                if (has && !fileKnown) {
                    val (report, wasBroken) = importArchive(repo, current, readInto, repairDelayMs)
                    if (report != null) imported = report
                    repaired = repaired || wasBroken
                }
                if (pass == 0) runCatching { repo.pruneAttachments() }
                // Отпечаток — до выгрузки (см. выше).
                fingerprint = repo.dataFingerprint()
                // Вложения едут в том же архиве (папка attachments/).
                fresh.outputStream().buffered().use { out ->
                    Archive.writeSources(out, repo.exportFiles(includeDeleted = true), repo.blobFiles().map { (path, f) -> path to { f.inputStream() } })
                }
                freshHash = md5(fresh)
                // Записывать нечего: файл уже такой.
                if (has && currentHash == freshHash) {
                    settled = true
                    return FileSyncReport(imported, written, repaired)
                }
                write(fresh)
                written = true
                if (readBack == null || readBack() == freshHash) {
                    settled = true
                    return FileSyncReport(imported, written, repaired)
                }
                check(pass == 0) { "файл после записи не совпадает с записанным" }
                // Пишет кто-то ещё: читаем, что там теперь, сливаем — и записываем объединение.
                has = readInto(current) && current.length() > 0
                currentHash = if (has) md5(current) else null
            }
            error("недостижимо")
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
            fresh.delete()
        }
    }

    /**
     * Прочитать архив и слить с базой. Возвращает отчёт импорта и «архив так и остался оборванным». Вложение больше
     * предела не обрезается молча: оно пропускается и попадает в отчёт.
     */
    private suspend fun importArchive(
        repo: PinRepository,
        current: File,
        readInto: suspend (File) -> Boolean,
        repairDelayMs: Long,
    ): Pair<PinRepository.ImportReport?, Boolean> {
        for (attempt in 0 until REPAIR_ATTEMPTS) {
            try {
                if (!Archive.isComplete(current)) throw java.util.zip.ZipException("архив оборван")
                val content = current.inputStream().buffered().use { input ->
                    Archive.readContent(input, onBlob = { path, stream -> repo.importBlob(path, stream) })
                }
                val report = if (content.files.isEmpty()) null else repo.importFiles(content.files)
                return (if (content.skipped.isEmpty()) report else report?.copy(skipped = report.skipped + content.skipped)) to false
            } catch (e: java.io.IOException) {
                // Читаем свой временный файл, так что ошибка чтения — это испорченный архив (ZipException, обрыв).
                if (attempt < REPAIR_ATTEMPTS - 1) {
                    delay(repairDelayMs)
                    // Пока ждали, другой писатель мог закончить — или удалить файл.
                    if (!readInto(current) || current.length() == 0L) return null to true
                }
            }
        }
        return null to true
    }

    fun md5(file: File): String = file.inputStream().use(::md5)

    fun md5(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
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
        val uri = settings.state.value.uri?.let(Uri::parse) ?: return Result.success()
        val resolver = applicationContext.contentResolver
        // Своя временная папка на запуск: вторая работа, дождавшись первой ([SyncLock]), не найдёт здесь полуфайлов.
        val tmp = java.nio.file.Files.createTempDirectory(File(applicationContext.cacheDir, "file-sync").apply { mkdirs() }.toPath(), "run-").toFile()
        return try {
            val report = FileSyncEngine.syncFiles(
                app.repository,
                tmp,
                readInto = { f ->
                    withContext(Dispatchers.IO) {
                        resolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) }; true } ?: false
                    }
                },
                write = { f ->
                    withContext(Dispatchers.IO) {
                        // «wt» — перезаписать целиком (обрезать старое содержимое); после записи — сверка.
                        val out = resolver.openOutputStream(uri, "wt") ?: error("Файл недоступен для записи")
                        out.use { o -> f.inputStream().use { it.copyTo(o) } }
                    }
                },
                readBack = { withContext(Dispatchers.IO) { resolver.openInputStream(uri)?.use(FileSyncEngine::md5) } },
                // Размер и время документа: не менялись — файл не читаем и не хэшируем (0.91).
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
            )
            // «Починено» не снимается само: пользователь должен узнать, что общий файл был испорчен ([acknowledgeRepair]).
            settings.update { it.copy(lastAt = System.currentTimeMillis(), error = null, repaired = it.repaired || report.repaired) }
            Result.success()
        } catch (e: CancellationException) {
            // Запуск отменён новой работой (следующая правка) или выключением синхронизации — это не ошибка.
            throw e
        } catch (e: SecurityException) {
            settings.update { it.copy(error = "Нет доступа к файлу — выберите его заново") }
            Result.success()
        } catch (e: java.io.FileNotFoundException) {
            settings.update { it.copy(error = "Файл не найден — возможно, его удалили или нет связи") }
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } catch (e: java.io.IOException) {
            settings.update { it.copy(error = "Не получилось прочитать или записать файл — проверьте связь и попробуйте ещё раз") }
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } catch (e: Exception) {
            settings.update { it.copy(error = e.message ?: e.javaClass.simpleName) }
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

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(context).cancelUniqueWork(SOON)
        }

        /** Пользователь увидел предупреждение «файл был испорчен и заменён» — больше не показывать. */
        fun acknowledgeRepair(context: Context) {
            (context.applicationContext as PinApp).fileSync.update { it.copy(repaired = false) }
        }

        /** Запомнить выбранный файл: доступ сохраняется и после перезапуска телефона. */
        fun attach(context: Context, uri: Uri) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .recoverCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            // Новое предупреждение о починке отсчитывается с нового файла.
            (context.applicationContext as PinApp).fileSync.update { FileSyncState(uri = uri.toString()) }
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
            cancel(context)
        }
    }
}
