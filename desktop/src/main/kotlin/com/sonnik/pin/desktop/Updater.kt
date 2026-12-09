package com.sonnik.pin.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sonnik.pin.engine.Updates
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
import java.util.prefs.Preferences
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

    /** Сверить файл с суммой GitHub. Суммы нет — файл не верен. */
    fun isVerified(file: File, digest: String?): Boolean {
        val sum = digestOf(digest) ?: return false
        return file.isFile && file.length() > 0 && sha256(file) == sum
    }

    /**
     * Готовый установщик версии [version]: сначала свой, затем из общей папки; нет ни там, ни там — качает ([download] пишет
     * во временное имя), и, сверив, кладёт под настоящим и делится копией с общей папкой. null — суммы нет, скачать не удалось
     * или скачанное не сошлось.
     */
    suspend fun obtain(version: String, digest: String?, onProgress: (Long) -> Unit = {}, download: suspend (target: File, onBytes: (Long) -> Unit) -> Boolean): Installer? {
        // Без суммы файл не проверить — качать и ставить нельзя.
        val sum = digestOf(digest) ?: return null
        val name = name(version)
        val mine = File(local, name)
        if (isVerified(mine, sum)) return Installer(version, mine, sum, UpdateSource.THIS_PC)
        shared?.let { dir ->
            val theirs = File(dir, name)
            if (isVerified(theirs, sum)) {
                copyVerified(theirs, mine, sum)?.let { return Installer(version, it, sum, UpdateSource.SHARED_FOLDER) }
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
        if (!ok || !isVerified(part, sum)) {
            part.delete()
            return null
        }
        Files.move(part.toPath(), mine.toPath(), StandardCopyOption.REPLACE_EXISTING)
        publish(mine, name, sum)
        return Installer(version, mine, sum, UpdateSource.INTERNET)
    }

    /** Поделиться уже скачанным установщиком — когда общую папку выбрали позже, чем он скачался. */
    fun share(installer: Installer) {
        publish(installer.file, installer.file.name, installer.digest)
    }

    /** В общей папке лежит установщик новее [current] — сосед уже обновился; значит, пора спросить GitHub, не вышла ли версия. */
    fun sharedHasNewer(current: String): Boolean =
        shared?.listFiles()?.any { f -> versionOf(f)?.let { Updates.isNewer(it, current) } == true } == true

    /**
     * Навести порядок у себя: убрать установщики версий, которые уже стоят или старше (ждать их нечего), и оборванные загрузки
     * старше часа. Установщик новее [current] ждёт своего часа — его не трогаем.
     */
    fun prune(current: String, keep: String? = null) {
        val old = System.currentTimeMillis() - 3_600_000
        local.listFiles()?.forEach { f ->
            val version = versionOf(f)
            val expiredPart = f.name.endsWith(".part") && f.lastModified() < old
            if (f.name != keep && (expiredPart || (version != null && !Updates.isNewer(version, current)))) f.delete()
        }
    }

    /** Убрать свой установщик версии [version] — её пропустили. */
    fun remove(version: String) {
        val mine = name(version)
        local.listFiles()?.filter { it.name == mine || it.name == "$mine.part" }?.forEach { it.delete() }
    }

    /** Копия прошла проверку — переложить под настоящим именем (через временное, чтобы не подменить хороший файл половиной). */
    private fun copyVerified(from: File, to: File, sum: String): File? = runCatching {
        if (!to.parentFile.isDirectory && !to.parentFile.mkdirs()) return null
        val part = File(to.parentFile, to.name + ".part")
        from.copyTo(part, overwrite = true)
        if (!isVerified(part, sum)) {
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
    private fun publish(mine: File, name: String, sum: String) {
        val dir = shared ?: return
        runCatching {
            if (!dir.isDirectory && !dir.mkdirs()) return
            val target = File(dir, name)
            if (!isVerified(target, sum)) {
                val part = File(dir, "$name.${ProcessHandle.current().pid()}.part")
                mine.copyTo(part, overwrite = true)
                if (isVerified(part, sum)) {
                    target.delete()
                    // Поверх существующего файла переименовать не дали — тогда копией: читатель всё равно сверит сумму.
                    if (!part.renameTo(target)) part.copyTo(target, overwrite = true)
                }
                part.delete()
            }
            val old = System.currentTimeMillis() - 3_600_000
            dir.listFiles()?.forEach { f ->
                // Прежняя версия в общей папке больше никому не нужна — следующая уже здесь.
                val staleVersion = f != target && versionOf(f) != null
                // Чья-то оборванная копия (свою мы только что убрали).
                val stalePart = PART.matches(f.name) && f.lastModified() < old
                if (staleVersion || stalePart) f.delete()
            }
        }
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        val NAME = Regex("""Pin-(\d+(?:\.\d+)*)\.msi""")
        val PART = Regex("""Pin-\d+(?:\.\d+)*\.msi\.\d+\.part""")
    }
}

/** Настройки обновления: ставить самому и общая папка. Хранятся с остальными настройками Windows-версии. */
object UpdatePrefs {
    private val prefs = Preferences.userRoot().node("com/sonnik/pin")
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
    fun folder(dataPath: String?): File? = resolveFolder(sharedChoice, dataPath)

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
        System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }?.let { File(it, "Pin-updates") }
            ?: File(System.getProperty("user.home"), ".pin-updates")

    /** Обновление поставит только установленная программа: у запуска из сборки нет ни Pin.exe, ни установленной версии. */
    val canInstall: Boolean get() = Autostart.appPath() != null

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
    /** Загрузку остановили руками — сами не возобновляем, пока не нажмут «Ещё раз». */
    private var stopped = false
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
            var done = false
            while (!done && UpdateCheck.available != null) {
                val wanted = UpdateCheck.available ?: break
                val shared = UpdatePrefs.folder(dataPath)
                val got = files(shared).obtain(wanted.version, UpdateCheck.msiDigest, onProgress = { received = it }) { file, onBytes ->
                    download(UpdateCheck.msiUrl, file, onBytes)
                }
                received = null
                if (!isActive) return@launch
                if (got == null) {
                    failure = "Не удалось скачать установщик Pin ${wanted.version.removePrefix("v")}"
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
        }
    }

    /** «Ещё раз»: забыть неудачу и достать установщик заново. */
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
                input.use { stream -> FileOutputStream(target).use { out -> copy(stream, out, onBytes) } }
            } finally {
                downloading = null
            }
            true
        }.getOrDefault(false)
    }

    /** Качать с прогрессом; минута без единого байта — связь пропала, обрываем. */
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
     * запуске расскажет [takeReport].
     */
    suspend fun install(installer: UpdateFiles.Installer, inTray: Boolean): Boolean {
        if (installing) return false
        installing = true
        installFailed = false
        // Сценарий не читается из ресурсов программы — обновлять нечем.
        if (script.isBlank()) {
            installFailed = true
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
        val cmd = listOf(
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "RemoteSigned", "-WindowStyle", "Hidden", "-File", file.path,
            "-AppPid", ProcessHandle.current().pid().toString(), "-Msi", installer.file.path, "-Exe", exe,
            "-Result", File(dir, RESULT).path, "-Log", File(dir, "update.log").path, "-InTray", if (inTray) "1" else "0",
        )
        ProcessBuilder(cmd)
            .directory(dir)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(File(dir, "update.log")))
            .start()
    }.getOrNull()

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

    /** Карточки — в файл свойствами (заголовок, текст, задача, род, для отложенных — когда вернуть). */
    internal fun writeAlerts(file: File, pending: List<Alerts.Pending>) {
        val props = Properties()
        pending.forEachIndexed { i, p ->
            props.setProperty("$i.title", p.alert.title)
            props.setProperty("$i.text", p.alert.text)
            props.setProperty("$i.kind", p.alert.kind.name)
            p.alert.taskId?.let { props.setProperty("$i.task", it) }
            if (p.dueAt != 0L) props.setProperty("$i.due", p.dueAt.toString())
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
                Alerts.Pending(
                    Alert(props.getProperty("$i.title")!!, props.getProperty("$i.text") ?: "", props.getProperty("$i.task"), kind),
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
            "Обновление не завершилось",
            "Pin закрылась, не успев поставить версию $version. Установщик скачан — обновите кнопкой «Обновить» вверху окна.",
            false,
        )
        code == -3 -> UpdateReport(
            "Обновление отложено",
            "Pin не закрылась за полминуты, и установка отменена. Попробуйте ещё раз кнопкой «Обновить».",
            false,
        )
        code !in OK_CODES -> UpdateReport(
            "Не удалось поставить обновление",
            "Установщик версии $version вернул код $code. Закройте Pin и запустите его вручную из папки $dir — или скачайте со страницы выпуска.",
            false,
        )
        Updates.parts(version) != Updates.parts(current) -> UpdateReport(
            "Обновление не состоялось",
            "Установщик версии $version отработал без ошибки, но стоит по-прежнему версия $current. Обновите кнопкой «Обновить» или скачайте со страницы выпуска.",
            false,
        )
        code != 0 -> UpdateReport(
            "Pin обновлена",
            "Теперь версия $version. Windows просит перезагрузить компьютер, чтобы довершить установку.",
            true,
        )
        else -> UpdateReport("Pin обновлена", "Теперь версия $version.", true)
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
