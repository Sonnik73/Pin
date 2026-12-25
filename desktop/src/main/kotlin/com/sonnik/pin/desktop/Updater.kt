package com.sonnik.pin.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.engine.tr
import java.awt.Desktop
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.time.LocalDateTime
import java.util.Properties
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Откуда взялся установщик обновления. */
enum class UpdateSource { THIS_PC, SHARED_FOLDER, INTERNET }

/**
 * Установщики обновления: своя папка на этом компьютере и общая папка в сети, которую видят и другие компьютеры.
 * Файл верен, только если его сумма совпадает с той, что GitHub прислал по HTTPS, — поэтому файл из сети ничем не рискованнее
 * скачанного. Файла без суммы (старый, скачанный вручную) не берём вовсе.
 */
class UpdateFiles(private val local: File, private val shared: File?) {
    class Installer(val version: String, val file: File, val digest: String, val source: UpdateSource)

    /** «v1.06» → «1.06»: версия так, как она записана в имени установщика. */
    fun digits(version: String): String = Updates.apkName(version).removePrefix("Pin-").removeSuffix(".apk")

    /** «v1.06» → «Pin-1.06.msi» — как файл выпуска на GitHub. */
    fun name(version: String): String = "Pin-${digits(version)}.msi"

    /** Версия из имени «Pin-1.06.msi»; null — имя не наше. */
    fun versionOf(file: File): String? = NAME.matchEntire(file.name)?.groupValues?.get(1)

    /** Сумма GitHub в чистом виде («sha256:…» → 64 знака); null — суммы нет или она непохожа на сумму. */
    fun digestOf(digest: String?): String? = digest?.lowercase()?.removePrefix("sha256:")?.takeIf { it.length == 64 }

    /** Новее ли версия [a], чем [b]; имя с числом больше Int и прочее непонятное — не версия, не новее. */
    internal fun isNewer(a: String, b: String): Boolean = runCatching { Updates.isNewer(a, b) }.getOrDefault(false)

    /**
     * Сверить файл с суммой GitHub. Суммы нет или размер не тот — файл не верен, и его не читают. Ожидаемый размер
     * ([bytes]) GitHub назвал: файл другого размера отвергаем сразу, не читая по сети гигабайты; не назвал — верим
     * только не больше [MAX_INSTALLER_BYTES]. Пока просят [cancelled] или чтение длится дольше [HASH_LIMIT_MS] — не верен.
     */
    fun isVerified(file: File, digest: String?, bytes: Long? = null, cancelled: () -> Boolean = { false }): Boolean {
        val sum = digestOf(digest) ?: return false
        if (!file.isFile) return false
        val size = file.length()
        if (size <= 0 || (bytes != null && size != bytes) || size > MAX_INSTALLER_BYTES) return false
        return sha256(file, sum, cancelled)
    }

    /**
     * Готовый установщик версии [version]: сначала свой, затем из общей папки; нет ни там, ни там — качает ([download] пишет
     * во временное имя), и, сверив, кладёт под настоящим и делится копией с общей папкой. null — суммы нет, скачать не удалось,
     * скачанное не сошлось или [cancelled] сказал остановиться. Ожидаемый размер — [bytes] из GitHub.
     */
    suspend fun obtain(
        version: String,
        digest: String?,
        bytes: Long? = null,
        onProgress: (Long) -> Unit = {},
        cancelled: () -> Boolean = { false },
        download: suspend (target: File, onBytes: (Long) -> Unit) -> Boolean,
    ): Installer? {
        // Без суммы файл не проверить — качать и ставить нельзя.
        val sum = digestOf(digest) ?: return null
        // Любой сбой — хеш общей папки, переименование (файл держит антивирус) — та же неудача, что и обрыв загрузки:
        // иначе задача падала без текста и стартовала снова каждую секунду.
        return runCatching {
            val name = name(version)
            val mine = File(local, name)
            if (isVerified(mine, sum, bytes, cancelled)) return Installer(version, mine, sum, UpdateSource.THIS_PC)
            shared?.let { dir ->
                val theirs = File(dir, name)
                if (isVerified(theirs, sum, bytes, cancelled)) {
                    copyVerified(theirs, mine, sum, bytes, cancelled)?.let { return Installer(version, it, sum, UpdateSource.SHARED_FOLDER) }
                }
            }
            if (!local.isDirectory && !local.mkdirs()) return null
            val part = File(local, "$name.part")
            part.delete()
            val ok = try {
                // Сколько скачано, идёт дальше — в плашку: раньше счётчик обрывался здесь и стоял на нуле.
                download(part, onProgress)
            } catch (e: IOException) {
                false
            }
            if (cancelled() || !ok || !isVerified(part, sum, bytes, cancelled)) {
                part.delete()
                return null
            }
            try {
                Files.move(part.toPath(), mine.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: IOException) {
                // Переложить не дали (файл у себя держит антивирус, место занято): скачанное убираем — иначе оно лежало бы
                // до уборки, а на месте установщика оставался бы непроверенный обрывок.
                part.delete()
                return null
            }
            publish(mine, sum)
            Installer(version, mine, sum, UpdateSource.INTERNET)
        }.getOrNull()
    }

    /** Поделиться уже скачанным установщиком — когда общую папку выбрали позже, чем он скачался. */
    fun share(installer: Installer) {
        publish(installer.file, installer.digest)
    }

    /** Установщики в общей папке новее [current]. */
    private fun newerInShared(current: String): List<Pair<File, String>> =
        shared?.listFiles()?.mapNotNull { f -> versionOf(f)?.takeIf { isNewer(it, current) }?.let { f to it } }.orEmpty()

    /** В общей папке лежит установщик новее [current] — сосед уже обновился. */
    fun sharedHasNewer(current: String): Boolean = newerInShared(current).isNotEmpty()

    /**
     * След новейшего установщика в общей папке новее [current] (имя, размер и время): null — новее нет или ровно такой
     * уже видели ([seen]). По нему узнают, что сосед принёс новое, и не спрашивают GitHub каждую минуту о том же файле.
     */
    fun sharedNews(current: String, seen: String?): String? {
        var newest: Pair<File, String>? = null
        for (f in newerInShared(current)) {
            if (newest == null || isNewer(f.second, newest.second)) newest = f
        }
        val file = newest?.first ?: return null
        return "${file.name}|${file.length()}|${file.lastModified()}".takeIf { it != seen }
    }

    /**
     * Навести порядок у себя: убрать установщики версий, которые уже стоят или старше (ждать их нечего), и оборванные загрузки
     * старше часа. Установщик новее [current] ждёт своего часа — его не трогаем.
     */
    fun prune(current: String, keep: String? = null) {
        val old = System.currentTimeMillis() - 3_600_000
        local.listFiles()?.forEach { f ->
            val version = versionOf(f)
            val expiredPart = f.name.endsWith(".part") && f.lastModified() < old
            if (f.name != keep && (expiredPart || (version != null && !isNewer(version, current)))) f.delete()
        }
    }

    /** Убрать свой установщик версии [version] — её пропустили. */
    fun remove(version: String) {
        val mine = name(version)
        local.listFiles()?.filter { it.name == mine || it.name == "$mine.part" }?.forEach { it.delete() }
    }

    /** Копия прошла проверку — переложить под настоящим именем (через временное, чтобы не подменить хороший файл половиной). */
    private fun copyVerified(from: File, to: File, sum: String, bytes: Long?, cancelled: () -> Boolean): File? = runCatching {
        if (!to.parentFile.isDirectory && !to.parentFile.mkdirs()) return null
        val part = File(to.parentFile, to.name + ".part")
        from.copyTo(part, overwrite = true)
        if (cancelled() || !isVerified(part, sum, bytes, cancelled)) {
            part.delete()
            return null
        }
        Files.move(part.toPath(), to.toPath(), StandardCopyOption.REPLACE_EXISTING)
        to
    }.getOrNull()

    /**
     * Поделиться установщиком с другими компьютерами: копия в общую папку через временное имя (сосед не увидит половину файла),
     * прежние версии там — убрать. Не вышло (папка закрыта, сети нет) — не беда: у себя установщик уже есть.
     */
    private fun publish(mine: File, sum: String) {
        val dir = shared ?: return
        runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val name = mine.name
            val beingShared = versionOf(mine) ?: return
            val target = File(dir, name)
            val part = File(dir, "$name.${ProcessHandle.current().pid()}.part")
            if (!isVerified(target, sum, cancelled = { false })) {
                mine.copyTo(part, overwrite = true)
                if (isVerified(part, sum, cancelled = { false })) {
                    target.delete()
                    // Поверх существующего файла переименовать не дали — тогда копией: читатель всё равно сверит сумму.
                    if (!part.renameTo(target)) part.copyTo(target, overwrite = true)
                }
                part.delete()
            }
            val old = System.currentTimeMillis() - 3_600_000
            dir.listFiles()?.forEach { f ->
                // Версия старше нашей в общей папке больше никому не нужна — следующая уже здесь. Более новая — сосед уже
                // принёс её: её не трогаем, иначе опоздавший на выпуск убирал бы чужую работу.
                val staleVersion = f != target && f != part && versionOf(f)?.let { isNewer(beingShared, it) } == true
                // Чья-то оборванная копия (свою мы только что убрали).
                val stalePart = PART.matches(f.name) && f.lastModified() < old
                if (staleVersion || stalePart) f.delete()
            }
        }
    }

    /** Сумма файла; чтение обрывается по [cancelled] и по времени — чужой файл из сети не читают бесконечно. */
    private fun sha256(file: File, expected: String, cancelled: () -> Boolean): Boolean {
        val md = MessageDigest.getInstance("SHA-256")
        val deadline = System.currentTimeMillis() + HASH_LIMIT_MS
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (cancelled() || System.currentTimeMillis() > deadline) return false
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) } == expected
    }

    private companion object {
        val NAME = Regex("""Pin-(\d+(?:\.\d+)*)\.msi""")
        val PART = Regex("""Pin-\d+(?:\.\d+)*\.msi\.\d+\.part""")

        /** Установщик больше этого (GitHub не назвал размер) — не наш, не читаем. */
        const val MAX_INSTALLER_BYTES = 512L * 1024 * 1024

        /** Сколько можно читать один файл ради его суммы. */
        const val HASH_LIMIT_MS = 3 * 60_000L
    }
}

/** Настройки обновления: ставить самому и общая папка. Хранятся с остальными настройками Windows-версии. */
object UpdatePrefs {
    private val prefs = pinPreferences()
    private const val SHARED = "update_shared"
    private const val OFF = "off"

    /** Ставить обновление самому, когда никто не работает в Pin; выключено — только кнопкой «Обновить». */
    var auto by mutableStateOf(prefs.getBoolean("update_auto", true))
        private set

    fun switchAuto(on: Boolean) {
        auto = on
        prefs.putBoolean("update_auto", on)
        runCatching { prefs.flush() }
    }

    /** Запомненный выбор общей папки: путь, «off» или null — ещё не выбирали. */
    var sharedChoice by mutableStateOf(prefs.get(SHARED, null))
        private set

    /** Общая папка установщиков: выбранная; по умолчанию — папка Pin.zip, если она в сети; иначе — нет. */
    fun folder(dataPath: String?): File? = if (Portable.enabled) null else resolveFolder(sharedChoice, dataPath)

    /** [choice] — путь, «off» или null (тогда папка Pin.zip, если она в сети; путь к ней — [dataPath]). */
    internal fun resolveFolder(choice: String?, dataPath: String?): File? {
        choice?.let { return if (it == OFF) null else File(it) }
        return parentFolder(dataPath)?.takeIf(::isNetwork)?.let(::File)
    }

    /** Папка файла — из самой строки пути: File.parentFile отвечает по разделителю текущей системы, а путь всегда записан как в Windows. */
    internal fun parentFolder(path: String?): String? {
        val trimmed = path?.trimEnd('\\', '/') ?: return null
        val cut = trimmed.lastIndexOfAny(SEPARATORS)
        if (cut <= 0) return null
        val parent = trimmed.substring(0, cut)
        // «C:\Pin.zip» — файл в корне диска: «C:» — не папка.
        return parent.takeUnless { it.length == 2 && it[1] == ':' }
    }

    /** Папка в сети — путь UNC («\\server\share\…»); сетевой диск с буквой по виду не отличить, его выбирают руками. */
    internal fun isNetwork(path: String): Boolean = path.startsWith("\\\\") || path.startsWith("//")

    private val SEPARATORS = charArrayOf('\\', '/')

    /** Выбрать общую папку; null — выключить (и папку Pin.zip больше не подставлять). */
    fun setFolder(path: String?) {
        sharedChoice = path ?: OFF
        if (path == null) prefs.put(SHARED, OFF) else prefs.put(SHARED, path)
        runCatching { prefs.flush() }
    }

    /** Версия, которую не удалось поставить самой: дальше она — только кнопкой, чтобы не перезапускать программу по кругу. */
    var failed by mutableStateOf(prefs.get("update_failed", null))
        private set

    fun markFailed(version: String?) {
        failed = version
        if (version == null) prefs.remove("update_failed") else prefs.put("update_failed", version)
        runCatching { prefs.flush() }
    }

    /** Версию [version] уже пробовали поставить сами — и не вышло. */
    fun failedFor(version: String): Boolean = failed?.let { Updates.parts(it) == Updates.parts(version) } == true
}

/** Чем кончилось обновление, запущенное в прошлый раз. */
data class UpdateReport(val title: String, val text: String, val ok: Boolean)

/** Спокойный момент, чтобы обновиться самому: окно спрятано в трей, ничего не правится — в том числе набрана строка быстрого добавления, — все правки записаны и фокус-таймер стоит. */
internal fun canAutoUpdate(windowVisible: Boolean, unsaved: Boolean, editing: Boolean, reviewing: Boolean, focusing: Boolean, typing: Boolean = false): Boolean =
    !windowVisible && !unsaved && !editing && !reviewing && !focusing && !typing

/** Неудачную загрузку сами повторяем не чаще чем через четверть часа; остановленную руками не качаем вовсе. */
internal const val RETRY_MS = 15 * 60 * 1000L

internal fun retryDue(failure: String?, stopped: Boolean, failedAt: Long, now: Long): Boolean =
    failure == null || (!stopped && now - failedAt >= RETRY_MS)

/**
 * Обновление Windows-версии самой собой: достать установщик (свой → общая папка → интернет), закрыть программу, поставить тихо
 * и запустить снова. Работает только у установленной программы — у запуска из сборки установщик просто открывают, как файл.
 */
object Updater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private const val PENDING = "pending.properties"
    private const val RESULT = "result.txt"
    private const val ALERTS = "alerts.properties"

    /** Папка с установщиками и записью о ходе обновления — рядом с программой, но вне её папки: установщик её заменяет целиком. */
    internal fun dir(): File =
        folderOverride ?: Portable.home?.updates ?: System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "Pin-updates") }
            ?: File(System.getProperty("user.home"), ".pin-updates")

    /** Папка установщиков на время теста — своя временная, чтобы тест не писал в настоящую. */
    internal var folderOverride: File? = null

    /**
     * Обновление поставит только установленная программа: у запуска из сборки нет ни Pin.exe, ни установленной версии.
     * Путь программы читается из реестра (`reg`) — не в главном потоке и не на каждой перерисовке: значение один раз узнают
     * в фоне ([loadCanInstall]) и держат до конца работы.
     */
    var canInstall by mutableStateOf(false)
        private set

    /** Прочитать [canInstall] в фоне; вызывают один раз при старте. */
    suspend fun loadCanInstall() {
        canInstall = withContext(Dispatchers.IO) { Autostart.appPath() != null }
    }

    /** Установщик скачан и сверен — можно ставить. */
    var installer by mutableStateOf<UpdateFiles.Installer?>(null)
        private set
    /** Скачивается: сколько байт уже есть; null — сейчас не качаем. */
    var received by mutableStateOf<Long?>(null)
        private set
    /** Не удалось достать установщик — текст для плашки; null — всё хорошо. */
    var failure by mutableStateOf<String?>(null)
        private set
    /** Установщик на месте, но сценарий установки не пошёл: остаётся запустить установщик руками. */
    var installFailed by mutableStateOf(false)
        private set
    /** Установка запущена — программа сейчас закроется. */
    var installing by mutableStateOf(false)
        private set
    private var job: Job? = null
    /** Когда не удалось достать установщик — чтобы самому не пробовать каждую секунду. */
    private var failedAt = 0L
    /** Загрузку остановили руками — сами не возобновляем, пока не нажмут «Повторить». Читают и качалка, и сверка суммы: обе видят просьбу остановиться. */
    @Volatile private var stopped = false
    /** Версия, с которой не вышло. */
    private var failedVersion: String? = null

    /** Текущая загрузка — чтобы её можно было оборвать. */
    @Volatile private var downloading: InputStream? = null

    /** Текст сценария обновления — из ресурсов программы. */
    private val script: String by lazy {
        Updater::class.java.getResourceAsStream("/update.ps1")?.use { it.readBytes().toString(Charsets.US_ASCII) }.orEmpty()
    }

    internal fun files(shared: File?): UpdateFiles = UpdateFiles(dir(), shared)

    /** Достать установщик для новой версии в фоне (версия, сумма и ссылка — из последней проверки GitHub). Уже достан, уже качаем или пробовать рано — ничего не делает. */
    fun fetch(dataPath: String?) {
        val target = UpdateCheck.available ?: return
        if (!canInstall || job?.isActive == true || installing || installFailed || installer?.version == target.version) return
        // Неудача относится к той же версии — ждём своего часа; для новой версии всё с начала.
        if (failure != null && failedVersion == target.version && !retryDue(failure, stopped, failedAt, System.currentTimeMillis())) return
        failure = null
        received = 0
        job = scope.launch {
            try {
                var done = false
                while (!done && UpdateCheck.available != null) {
                    val wanted = UpdateCheck.available ?: break
                    val shared = UpdatePrefs.folder(dataPath)
                    val got = files(shared).obtain(wanted.version, UpdateCheck.msiDigest, UpdateCheck.msiBytes, onProgress = { received = it }, cancelled = { stopped }) { file, onBytes ->
                        download(UpdateCheck.msiUrl, file, onBytes)
                    }
                    if (!isActive) return@launch
                    if (got == null) {
                        failure = tr("Не удалось скачать установщик Pin {0}", wanted.version.removePrefix("v"))
                        failedAt = System.currentTimeMillis()
                        failedVersion = wanted.version
                        log("download failed: ${wanted.version}")
                        break
                    }
                    installer = got
                    log("installer ${got.file.name}: ${got.source.name.lowercase()}")
                    // За время загрузки вышла ещё более новая версия — ставим её, а эту убираем.
                    if (wanted.version == UpdateCheck.available?.version) {
                        done = true
                        files(shared).prune(APP_VERSION, keep = got.file.name)
                    }
                }
            } finally {
                // Сколько скачано — только пока качаем: иначе плашка навсегда остаётся «Скачиваю…», даже после сбоя.
                received = null
            }
        }
    }

    /** «Повторить»: забыть неудачу и достать установщик заново. */
    fun retry(dataPath: String?) {
        failure = null
        stopped = false
        failedVersion = null
        fetch(dataPath)
    }

    /** Остановить загрузку: [message] — что показать в плашке (null — ничего, версию просто пропустили). Остановленную руками цикл сам не возобновляет. */
    fun stop(message: String?) {
        downloading?.let { runCatching { it.close() } }
        job?.cancel()
        job = null
        received = null
        failure = message
        stopped = message != null
        failedAt = System.currentTimeMillis()
        failedVersion = UpdateCheck.available?.version
    }

    /** Версию пропустили: загрузку стоп, свой установщик этой версии — убрать. */
    fun forget(version: String) {
        stop(null)
        if (installer?.version == version) installer = null
        files(null).remove(version)
    }

    /** Общую папку выбрали или сменили — поделиться уже скачанным установщиком. */
    fun share(dataPath: String?) {
        val got = installer ?: return
        if (UpdatePrefs.folder(dataPath) == null) return
        scope.launch {
            files(UpdatePrefs.folder(dataPath)).share(got)
            log("shared ${got.file.name}")
        }
    }

    private fun download(url: String?, target: File, onBytes: (Long) -> Unit): Boolean {
        if (url == null) return false
        log("download $url")
        return runCatching {
            val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build()
            val request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "Pin-Windows/$APP_VERSION")
                .timeout(Duration.ofSeconds(30))
                .build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
            if (response.statusCode() != 200) {
                response.body().close()
                return false
            }
            val input = response.body()
            downloading = input
            try {
                // Пока ждали соединения (до 45 секунд), загрузку могли остановить: тогда и качать не начинаем.
                if (stopped) return false
                input.use { stream -> FileOutputStream(target).use { out -> copy(stream, out, onBytes) } }
            } finally {
                downloading = null
            }
            !stopped
        }.getOrDefault(false)
    }

    /** Качать с прогрессом; минута без единого байта — связь пропала, обрываем; просьба остановиться — тоже. */
    private fun copy(input: InputStream, out: FileOutputStream, onBytes: (Long) -> Unit) {
        var last = System.currentTimeMillis()
        var done = 0L
        val watchdog = thread(isDaemon = true, name = "pin-update-watchdog") {
            try {
                while (true) {
                    Thread.sleep(5_000)
                    if (System.currentTimeMillis() - last > 60_000) {
                        input.close()
                        return@thread
                    }
                }
            } catch (e: InterruptedException) {
                // Качание кончилось — сторож больше не нужен.
            }
        }
        try {
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (stopped) return
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                last = System.currentTimeMillis()
                onBytes(done)
            }
        } finally {
            watchdog.interrupt()
        }
    }

    /**
     * Закрыть Pin и поставить [installer]: сценарий на PowerShell ждёт выхода этой копии (установщик заменяет её файлы), зовёт
     * msiexec тихо, записывает код выхода и запускает программу снова — в трее, если окно было скрыто ([inTray]). Напоминания,
     * что были на экране или отложены, сохраняются и вернутся после перезапуска ([takeAlerts]).
     * Возвращает true, когда сценарий запущен и жив: после этого программе осталось только выйти. Чем кончилось, при следующем
     * запуске расскажет [takeReport]. false — ставиться нечем (сценария нет, установщик испортился, Windows не дал запустить).
     */
    suspend fun install(installer: UpdateFiles.Installer, inTray: Boolean): Boolean {
        if (Portable.enabled || installing) return false
        installing = true
        installFailed = false
        // Сценарий не читается из ресурсов программы — обновлять нечем.
        if (script.isBlank()) {
            installFailed = true
            installing = false
            return false
        }
        // Сумма сверена при получении файла, а с тех пор он лежал без присмотра — дни: пока окно не уйдёт в трей. Файл мог
        // испортиться или уйти в карантин: сверяем снова, до того как закрывать программу, иначе это выглядело бы
        // ошибкой установщика уже после выхода.
        val intact = withContext(Dispatchers.IO) { files(null).isVerified(installer.file, installer.digest) }
        if (!intact) {
            log("installer spoiled since download: ${installer.file.name}")
            this.installer = null
            failure = tr("Установщик Pin {0} испортился после загрузки — скачаю заново", installer.version.removePrefix("v"))
            failedVersion = null
            installing = false
            return false
        }
        val dir = dir()
        val helper = withContext(Dispatchers.IO) { startHelper(installer, inTray) }
        if (helper == null) {
            log("helper did not start")
            return giveUp(dir)
        }
        // Сценарий живёт, пока жива программа (ждёт её выхода). Умер сразу — Windows не дал его выполнить.
        delay(2_500)
        if (helper.isAlive) {
            log("install ${installer.file.name} started (tray=$inTray)")
            return true
        }
        log("helper exited at once")
        return giveUp(dir)
    }

    /** Установку запустить не удалось: руки — ставшему самому больше не возвращаться к этой версии, иначе он будет пробовать каждую секунду. */
    private fun giveUp(dir: File): Boolean {
        forgetRun(dir)
        installFailed = true
        installing = false
        return false
    }

    /** Записать ход обновления (версию, напоминания) и запустить сценарий; null — не вышло. */
    private fun startHelper(installer: UpdateFiles.Installer, inTray: Boolean): Process? = runCatching {
        val exe = Autostart.appPath() ?: return null
        val dir = dir()
        dir.mkdirs()
        val file = File(dir, "update.ps1")
        file.writeText(script, Charsets.US_ASCII)
        File(dir, RESULT).delete()
        File(dir, PENDING).writeText("version=${UpdateFiles(dir, null).digits(installer.version)}\nat=${System.currentTimeMillis()}\n")
        writeAlerts(File(dir, ALERTS), Alerts.pending())
        // RemoteSigned, а не «всё можно»: сценарий свой, местный, без подписи — этого хватает, а политику машины мы не меняем.
        // Сумму передаём сценарию: он сверяет установщик ещё раз перед msiexec — между двумя проверками не должно быть окна.
        val cmd = listOf(
            powershell(), "-NoProfile", "-ExecutionPolicy", "RemoteSigned", "-WindowStyle", "Hidden", "-File", file.path,
            "-AppPid", ProcessHandle.current().pid().toString(), "-Msi", installer.file.path, "-Digest", installer.digest, "-Exe", exe,
            "-Result", File(dir, RESULT).path, "-Log", File(dir, "update.log").path, "-InTray", if (inTray) "1" else "0",
        )
        ProcessBuilder(cmd)
            .directory(dir)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(File(dir, "update.log")))
            .start()
    }.getOrNull()

    /** Код, которым сценарий отвечает на несовпавшую сумму установщика. */
    internal const val SPOILED = -4

    /**
     * PowerShell полным путём из System32: по короткому имени Windows искала бы его сначала в папке программы и
     * в текущей папке (а это папка установщиков) и только потом в системе.
     */
    internal fun powershell(): String =
        System.getenv("SystemRoot")?.takeIf { it.isNotBlank() }?.let { File(it, "System32\\WindowsPowerShell\\v1.0\\powershell.exe") }
            ?.takeIf { it.isFile }?.path ?: "powershell.exe"

    /** Установки не вышло — запись о ней убрать, чтобы следующий запуск не рассказывал о неудаче, которой не было. */
    private fun forgetRun(dir: File) {
        File(dir, PENDING).delete()
        File(dir, ALERTS).delete()
    }

    /** Открыть папку, где лежит установщик, — поставить руками, когда само не вышло. */
    fun openFolder() {
        runCatching { Desktop.getDesktop().open(dir()) }
    }

    /** Напоминания, сохранённые перед обновлением; читается один раз. Пусто — обновления не было. */
    fun takeAlerts(): List<Alerts.Pending> {
        val file = File(dir(), ALERTS)
        if (!file.isFile) return emptyList()
        val saved = runCatching { readAlerts(file) }.getOrDefault(emptyList())
        file.delete()
        return saved
    }

    /** Карточки — в файл свойствами (заголовок, текст, задача, род, срез записи, для отложенных — когда вернуть). */
    internal fun writeAlerts(file: File, pending: List<Alerts.Pending>) {
        val props = Properties()
        pending.forEachIndexed { i, p ->
            props.setProperty("$i.title", p.alert.title)
            props.setProperty("$i.text", p.alert.text)
            props.setProperty("$i.kind", p.alert.kind.name)
            p.alert.taskId?.let { props.setProperty("$i.task", it) }
            p.alert.stamp?.let { s ->
                props.setProperty("$i.updated", s.updatedAt.toString())
                s.day?.let { props.setProperty("$i.day", it.toString()) }
                s.originalDay?.let { props.setProperty("$i.original", it.toString()) }
            }
            if (p.dueAt != 0L) props.setProperty("$i.due", p.dueAt.toString())
            // Из каких данных собрано сообщение и для какого дня: переживёт обновление — уступит данным, как и до него.
            p.alert.source?.let { props.setProperty("$i.source", it.name + "@" + p.alert.day) }
        }
        file.outputStream().use { props.store(it, "Pin: reminders on screen before the update") }
    }

    internal fun readAlerts(file: File): List<Alerts.Pending> {
        val props = Properties()
        file.inputStream().use(props::load)
        return generateSequence(0) { it + 1 }
            .takeWhile { props.getProperty("$it.title") != null }
            .map { i ->
                val kind = Alert.Kind.entries.firstOrNull { it.name == props.getProperty("$i.kind") } ?: Alert.Kind.INFO
                // Срез записи — с карточкой: пережив обновление, она так же уступает отметке, поставленной за это время.
                val stamp = props.getProperty("$i.updated")?.toLongOrNull()?.let { updated ->
                    Alert.Stamp(updated, props.getProperty("$i.day")?.toLongOrNull(), props.getProperty("$i.original")?.toLongOrNull())
                }
                val source = props.getProperty("$i.source")?.split('@')
                Alerts.Pending(
                    Alert(
                        props.getProperty("$i.title")!!, props.getProperty("$i.text") ?: "", props.getProperty("$i.task"), kind, stamp,
                        source?.getOrNull(0)?.let { name -> Alert.Source.entries.firstOrNull { it.name == name } },
                        source?.getOrNull(1)?.toLongOrNull(),
                    ),
                    props.getProperty("$i.due")?.toLongOrNull() ?: 0L,
                )
            }
            .toList()
    }

    /**
     * Чем кончилось обновление, запущенное в прошлый раз; читается один раз. null — обновления не было или запись о нём старше
     * недели. После неудачи версия помечается: сама она больше не поставится, только кнопкой.
     */
    fun takeReport(): UpdateReport? {
        val dir = dir()
        val pending = File(dir, PENDING)
        val result = File(dir, RESULT)
        if (!pending.isFile) {
            files(null).prune(APP_VERSION)
            return null
        }
        val props = Properties()
        runCatching { pending.inputStream().use(props::load) }
        val version = props.getProperty("version") ?: ""
        val at = props.getProperty("at")?.toLongOrNull() ?: 0L
        val code = result.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()
        pending.delete()
        result.delete()
        // Сценарию установщик не понравился: такого файла больше не должно быть — скачивать заново.
        if (code == SPOILED) files(null).remove(version)
        files(null).prune(APP_VERSION)
        // Удалось — только если мы и правда работаем в той версии: иначе повторять сами не будем.
        val ok = code in OK_CODES && Updates.parts(version) == Updates.parts(APP_VERSION)
        // Отметка неудачи живёт, пока не выйдет следующая версия: простой запуск программы её не стирает.
        UpdatePrefs.markFailed(if (ok) null else version)
        if (at < System.currentTimeMillis() - 7L * 24 * 60 * 60_000) return null
        val report = report(version, APP_VERSION, code, dir.path)
        log("report: $version code $code -> ${report.ok}")
        return report
    }

    /** Коды выхода msiexec, которыми обновление всё же состоялось: 0 — поставлено, 3010 и 1641 — поставлено, но нужна перезагрузка. */
    private val OK_CODES = setOf(0, 3010, 1641)

    /** Уведомление о том, чем кончилась установка версии [version] с кодом [code] (null — до установщика не дошло); [current] — версия, что работает сейчас. */
    internal fun report(version: String, current: String, code: Int?, dir: String): UpdateReport = when {
        code == null -> UpdateReport(
            tr("Обновление не завершилось"),
            tr("Pin закрылась, не успев поставить версию {0}. Установщик скачан — обновите кнопкой «Обновить» вверху окна.", version),
            false,
        )
        code == -3 -> UpdateReport(
            tr("Обновление отложено"),
            tr("Pin не закрылась за полминуты, и установка отменена. Попробуйте ещё раз кнопкой «Обновить»."),
            false,
        )
        code == SPOILED -> UpdateReport(
            tr("Установщик не прошёл проверку"),
            tr("Файл установщика версии {0} изменился после загрузки, и Pin его не ставила. Установщик скачается заново — обновите кнопкой «Обновить» вверху окна или скачайте со страницы выпуска.", version),
            false,
        )
        code !in OK_CODES -> UpdateReport(
            tr("Не удалось поставить обновление"),
            tr("Установщик версии {0} вернул код {1}. Закройте Pin и запустите его вручную из папки {2} — или скачайте со страницы выпуска.", version, code, dir),
            false,
        )
        Updates.parts(version) != Updates.parts(current) -> UpdateReport(
            tr("Обновление не состоялось"),
            tr("Установщик версии {0} отработал без ошибки, но стоит по-прежнему версия {1}. Обновите кнопкой «Обновить» или скачайте со страницы выпуска.", version, current),
            false,
        )
        code != 0 -> UpdateReport(
            tr("Pin обновлена"),
            tr("Теперь версия {0}. Windows просит перезагрузить компьютер, чтобы довершить установку.", version),
            true,
        )
        else -> UpdateReport(tr("Pin обновлена"), tr("Теперь версия {0}.", version), true)
    }

    /** Короткий журнал обновлений в папке установщиков — по нему видно, что случилось, если обновление не дошло. */
    private fun log(text: String) {
        runCatching {
            val file = File(dir(), "update.log")
            if (file.length() > 64 * 1024) file.delete()
            file.appendText("${LocalDateTime.now().withNano(0)} $text\n", Charsets.UTF_8)
        }
    }
}
