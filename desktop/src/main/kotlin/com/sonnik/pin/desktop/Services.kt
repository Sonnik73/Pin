package com.sonnik.pin.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftInfo
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.HabitAlarm
import com.sonnik.pin.engine.MorningSummary
import com.sonnik.pin.engine.Occasion
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.prefs.Preferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private val prefs: Preferences = pinPreferences()

private fun flush() = runCatching { prefs.flush() }

/** Открытые задачи с досчитанным переносом — для напоминаний (как телефон после ночного переноса). */
internal fun PinData.openSnapshots(today: Long): List<TaskSnapshot> =
    entries.asSequence()
        .filter { !it.deleted && !it.disabled && it.dueDay != null && (it.entryType == EntryType.ONE_TIME || it.entryType == EntryType.RECURRING) }
        .mapNotNull { e -> e.toSnapshot()?.let { s -> Rollover.apply(s, today, e.schedule)?.task ?: s } }
        .toList()

/** День рождения или праздник на ближайшую дату (если телефон ещё не передвинул прошедшую). */
private fun PinData.nextDay(e: com.sonnik.pin.data.EntryEntity, today: Long): Long? {
    val due = e.dueDay ?: return null
    if (due >= today) return due
    val s = e.schedule ?: return null
    return s.rule.nextAfter(today - 1, s.anchor)
}

/** Напоминания о днях рождения и праздниках на сегодня — те же правила, что на телефоне. */
internal fun PinData.occasionTexts(today: Long): Pair<List<String>, List<String>> {
    val names = people.associate { it.id to it.name }
    val list = entries.filter {
        !it.deleted && !it.disabled && (it.entryType == EntryType.BIRTHDAY || it.entryType == EntryType.HOLIDAY) && it.dueDay != null
    }
    val days = list.associate { it.id to nextDay(it, today) }
    val holidaysToday = list.filter { it.entryType == EntryType.HOLIDAY && days[it.id] == today }.map { "🎉 " + it.title }
    val occasions = list.mapNotNull { e ->
        val day = days[e.id] ?: return@mapNotNull null
        Occasion(
            entryId = e.id,
            type = e.entryType,
            title = if (e.entryType == EntryType.BIRTHDAY) names[e.personId] ?: e.title else e.title,
            day = day,
            personId = e.personId,
            age = if (e.entryType == EntryType.BIRTHDAY) Occasions.ageOn(e.birthYear, day) else null,
        )
    }
    val byId = list.associateBy { it.id }
    val gifts = entries.filter { !it.deleted && it.entryType == EntryType.GIFT }.map { GiftInfo(it.id, it.occasionId, it.personId, GiftStatus.parse(it.giftStatus), it.updatedAt) }
    val notices = Occasions.notices(occasions, { Occasions.parseRemindDays(byId[it.entryId]?.remindDays) }, gifts, today)
    // Заметка о подарке («— купить подарок») уже в тексте повода от ядра — второй раз её не добавляют.
    return holidaysToday to notices.map(Occasions::describe)
}

/**
 * Напоминания на компьютере: время задач, привычки, утренняя сводка с поводами. Показываются уведомлениями Windows,
 * пока Pin запущен (можно в трее). Каждое — ровно один раз: помним, до какого момента уже показали.
 */
/** Что показать: напоминание о задаче (можно «Готово» и «Отложить»), о привычке (можно отметить) или просто сообщение. */
data class Alert(
    val title: String,
    val text: String,
    val taskId: String? = null,
    val kind: Kind = Kind.INFO,
    val stamp: Stamp? = null,
    val source: Source? = null,
    val day: Long? = null,
) {
    enum class Kind { TASK, HABIT, INFO }

    /**
     * Из каких данных собрано сообщение без задачи: утренняя сводка, поводы (день рождения, праздник, «подарок ещё не
     * куплен»), важные даты. Такое сообщение в силе, пока из нынешних данных для того же дня ([day]) получается то же
     * сообщение: задачи выполнены, подарок куплен, повод переименован, наступила другая ночь — карточка устарела и уходит,
     * не ждя шести часов. null — по данным не проверить (карточка, возвращённая после обновления): живёт по времени.
     */
    enum class Source { SUMMARY, OCCASION, MOMENT }

    /**
     * Срез записи на момент напоминания. Пока запись та же, карточка в силе; изменилась (отмечена в окне, выполнена
     * на телефоне, перенесена, правлена) — карточка устарела: её убирают, и кнопка по ней ничего не делает.
     * [day] — о каком дне напоминание (у привычки этот день и отмечают; у задачи — день записи).
     */
    data class Stamp(val updatedAt: Long, val day: Long?, val originalDay: Long?)

    /**
     * Карточка устарела для данных [data]: записи нет (удалена на другом устройстве или файл другой), она выключена,
     * изменилась с момента напоминания или отметка за день уже стоит. По такой «Готово» снимало бы отметку привычки
     * или закрывало следующий повтор периодической задачи. Сообщение без задачи — [staleInfo].
     */
    fun staleIn(data: PinData, today: Long): Boolean {
        val id = taskId ?: return staleInfo(data, today)
        val e = data.byId[id]
        if (e == null || e.deleted || e.disabled) return true
        val s = stamp ?: return false
        if (e.updatedAt != s.updatedAt) return true
        return when (kind) {
            // Отметили в окне или на телефоне — напоминать больше не о чем.
            Kind.HABIT -> s.day in data.habitDays[id].orEmpty()
            // После выполнения периодическая остаётся открытой — на следующем повторе: день повтора и выдаёт перемену.
            Kind.TASK -> e.entryStatus != TaskStatus.OPEN || e.dueDay != s.day || e.originalDay != s.originalDay
            Kind.INFO -> false
        }
    }

    /**
     * Сообщение без задачи устарело: настал другой день или из нынешних данных уже не получается то же сообщение
     * ([DesktopReminders.info] пересобирает сводку, поводы и даты заново и сверяет текст). Сообщение без источника
     * ([source] = null) не устаревает никогда — его убирает только время.
     */
    fun staleInfo(data: PinData, today: Long): Boolean {
        val from = source ?: return false
        if (day != null && day != today) return true
        return DesktopReminders.info(data, today, from).none { it.title == title && it.text == text }
    }

    /** Когда карточка встала на экран (обновляется, когда её показывают снова); в сравнении карточек не участвует. */
    var shownAt: Long = System.currentTimeMillis()
}

object DesktopReminders {
    var enabled by mutableStateOf(prefs.getBoolean("remind_enabled", true))
        private set

    /** Напоминания требуют действия: своё окно поверх всех, пока не нажмёшь «Готово», «Отложить» или «Закрыть». */
    var sticky by mutableStateOf(prefs.getBoolean("remind_sticky", true))
        private set

    fun switchSticky(on: Boolean) {
        sticky = on
        prefs.putBoolean("remind_sticky", on)
        flush()
    }
    var untimedMinutes by mutableStateOf(
        prefs.getInt("untimed_minutes", Reminders.DEFAULT_UNTIMED_MINUTES)
            .takeIf { it in 0 until 1440 } ?: Reminders.DEFAULT_UNTIMED_MINUTES,
    )
        private set

    fun setUntimed(minutes: Int) {
        if (minutes !in 0 until 1440 || minutes == untimedMinutes) return
        untimedMinutes = minutes
        prefs.putInt("untimed_minutes", minutes)
        flush()
    }

    var morningMinutes by mutableStateOf(prefs.getInt("morning_minutes", 9 * 60))
        private set

    fun switch(on: Boolean) {
        enabled = on
        prefs.putBoolean("remind_enabled", on)
        flush()
    }

    fun setMorning(minutes: Int) {
        morningMinutes = minutes
        prefs.putInt("morning_minutes", minutes)
        flush()
    }

    /** Что пора показать сейчас: (заголовок, текст). Вызывать раз в полминуты. */
    fun check(data: PinData, today: Long, now: Long, zone: ZoneId, boundary: Int): List<Alert> {
        if (!enabled) return emptyList()
        // После долгого перерыва (программа была закрыта) старые напоминания не вываливаем: только последние 15 минут.
        val last = prefs.getLong("remind_last", 0L).let { if (it == 0L || now - it > 15 * 60_000L || it > now) now - 15 * 60_000L else it }
        val result = ArrayList<Alert>()
        for (r in Reminders.due(data.openSnapshots(today), last, now, zone, boundary, untimedMinutes)) {
            val notice = Reminders.noticeText(r.before, data.byId[r.taskId]?.timeMinutes)
            val e = data.byId[r.taskId]
            result += Alert(notice?.let { "Pin · $it" } ?: tr("Pin — пора"), r.title, r.taskId, Alert.Kind.TASK, e?.let { Alert.Stamp(it.updatedAt, it.dueDay, it.originalDay) })
        }
        if (com.sonnik.pin.engine.Feature.HABITS.on()) {
            val alarms = data.entries.filter { !it.deleted && !it.disabled && it.entryType == EntryType.HABIT && it.timeMinutes != null }
                .map { HabitAlarm(data.habitInfo(it, today), it.title, it.timeMinutes!!) }
            for (r in Reminders.habitsDue(alarms, today, last, now, zone, boundary)) {
                val habit = data.byId[r.taskId]
                // День напоминания: за него и ставят отметку — карточка о вчера не должна отмечать сегодня.
                val day = (today - 1..today + 1).firstOrNull { d -> habit?.timeMinutes?.let { Reminders.dayAt(d, it, zone, boundary) == r.at } == true } ?: today
                result += Alert(tr("Pin — привычка"), r.title, r.taskId, Alert.Kind.HABIT, habit?.let { Alert.Stamp(it.updatedAt, day, null) })
            }
        }
        // Важные даты «каждый год/месяц/неделю» — утром, в то же время, что и сводка.
        val lastMoments = prefs.getLong("moments_last_day", Long.MIN_VALUE)
        if (com.sonnik.pin.engine.Feature.MOMENTS.on() && Reminders.morningDue(today, lastMoments, now, morningMinutes, zone, boundary)) {
            prefs.putLong("moments_last_day", today)
            info(data, today, Alert.Source.MOMENT).forEach { result += it }
        }
        val lastMorning = prefs.getLong("morning_last_day", Long.MIN_VALUE)
        if (Reminders.morningDue(today, lastMorning, now, morningMinutes, zone, boundary)) {
            prefs.putLong("morning_last_day", today)
            val (holidays, occasions) = data.occasionTexts(today)
            // Карточка помнит, из каких данных собрана, и уходит, как только данные перестали совпадать (Alert.Source).
            MorningSummary.of(data.board(today), holidays)?.let { result += Alert(it.title, it.text, source = Alert.Source.SUMMARY, day = today) }
            occasions.forEach { result += Alert(tr("Pin — скоро"), it, source = Alert.Source.OCCASION, day = today) }
        }
        prefs.putLong("remind_last", now)
        flush()
        return result
    }

    /**
     * Сообщения без задачи рода [source], какие получаются из данных [data] на день [today]. Ими напоминают утром и ими же
     * сверяют карточки на экране ([Alert.staleIn]): текст карточки среди них не нашёлся — данные перестали совпадать.
     */
    internal fun info(data: PinData, today: Long, source: Alert.Source): List<Alert> = when (source) {
        Alert.Source.MOMENT -> com.sonnik.pin.engine.Moments.notices(data.entries.mapNotNull { it.toMoment() }, today)
            .map { Alert(it.title, it.text, source = source, day = today) }
        Alert.Source.SUMMARY -> MorningSummary.of(data.board(today), data.occasionTexts(today).first)
            ?.let { listOf(Alert(it.title, it.text, source = source, day = today)) }.orEmpty()
        Alert.Source.OCCASION -> data.occasionTexts(today).second.map { Alert(tr("Pin — скоро"), it, source = source, day = today) }
    }

    /**
     * Когда следующее напоминание: ближайшая задача, привычка, утренняя сводка (вместе с важными датами)
     * или граница дня — чтобы цикл в Main спал до события, а не опрашивал каждые 30 секунд.
     */
    fun nextAt(data: PinData, today: Long, now: Long, zone: ZoneId, boundary: Int): Long? {
        if (!enabled) return null
        return listOfNotNull(
            Reminders.nextReminder(data.openSnapshots(today), now, zone, boundary, untimedMinutes),
            if (com.sonnik.pin.engine.Feature.HABITS.on()) {
                val alarms = data.entries.filter { !it.deleted && !it.disabled && it.entryType == EntryType.HABIT && it.timeMinutes != null }
                    .map { HabitAlarm(data.habitInfo(it, today), it.title, it.timeMinutes!!) }
                Reminders.nextHabit(alarms, today, now, zone, boundary)
            } else {
                null
            },
            Reminders.nextMorning(today, prefs.getLong("morning_last_day", Long.MIN_VALUE), now, morningMinutes, zone, boundary),
            if (com.sonnik.pin.engine.Feature.MOMENTS.on()) {
                Reminders.nextMorning(today, prefs.getLong("moments_last_day", Long.MIN_VALUE), now, morningMinutes, zone, boundary)
            } else {
                null
            },
        ).minOrNull()
    }
}

/** Сворачивание в трей при закрытии окна: напоминания продолжают приходить. */
object TrayMode {
    var onClose by mutableStateOf(prefs.getBoolean("tray_on_close", true))
        private set
    /** Подсказку «Pin работает в трее» показываем один раз. */
    var hinted: Boolean
        get() = prefs.getBoolean("tray_hinted", false)
        set(value) {
            prefs.putBoolean("tray_hinted", value)
            flush()
        }

    fun set(on: Boolean) {
        onClose = on
        prefs.putBoolean("tray_on_close", on)
        flush()
    }
}

/** Запуск вместе с Windows: строка в HKCU\…\Run на установленную программу (в трее, без окна) — и пометка Диспетчера задач, которой он эту строку выключает, не трогая саму строку. */
object Autostart {
    private const val KEY = """HKCU\Software\Microsoft\Windows\CurrentVersion\Run"""

    /** «Автозагрузка» Диспетчера задач: здесь Windows помечает программу, выключенную в его списке. */
    private const val APPROVED = """HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\StartupApproved\Run"""

    /** Как обстоит автозапуск: включён; выключен в Диспетчере задач (строка в Run стоит, но Windows её не запускает); не задан. */
    enum class State { ON, OFF_IN_TASK_MANAGER, NOT_SET }

    /** Что лежит в реестре: есть ли строка в Run ([run]) и что написал Диспетчер задач ([approved]; null — ничего не писал). */
    internal data class Registry(val run: Boolean, val approved: ByteArray?)

    /** Путь к Pin.exe — есть только у установленной программы (его передаёт jpackage свойством). */
    val exe: String? = appPath()

    fun appPath(): String? = if (Portable.enabled) null else System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }

    /** Включено ли: строка в Run стоит, и Диспетчер задач её не выключал. */
    val enabled: Boolean get() = state == State.ON

    /** Состояние — по самому реестру (его могли поменять руками или в Диспетчере задач). */
    var state by mutableStateOf(if (exe == null) State.NOT_SET else autostartState(read()))
        private set

    /** Прочесть оба ключа; не вышло — как пустой реестр. */
    internal fun read(): Registry = runCatching {
        Registry(query(KEY)?.contains("Pin") == true, query(APPROVED)?.let(::parseRegBinary))
    }.getOrDefault(Registry(false, null))

    /** Перечитать реестр и запомнить: Диспетчером задач могли воспользоваться и пока программа работает. Не из потока интерфейса — это два процесса `reg`. */
    fun refresh(): State = if (exe == null) State.NOT_SET else autostartState(read()).also { state = it }

    /** Ответ `reg query` (null — команды не вышло или значения нет). */
    private fun query(key: String): String? = runCatching {
        val p = ProcessBuilder(regExe(), "query", key, "/v", "Pin").redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        if (p.waitFor() == 0) out else null
    }.getOrNull()

    fun set(on: Boolean): Boolean {
        val path = exe ?: return false
        val cmd = if (on) {
            listOf(regExe(), "add", KEY, "/v", "Pin", "/t", "REG_SZ", "/d", "\"$path\" --tray", "/f")
        } else {
            listOf(regExe(), "delete", KEY, "/v", "Pin", "/f")
        }
        val ok = runCatching { ProcessBuilder(cmd).redirectErrorStream(true).start().waitFor() == 0 }.getOrDefault(false)
        // Включая, снимают и пометку Диспетчера задач: строку в Run она не стирает, и запуск остался бы выключенным.
        // Значения могло не быть — отказ не в счёт.
        if (ok && on) runCatching { ProcessBuilder(regExe(), "delete", APPROVED, "/v", "Pin", "/f").redirectErrorStream(true).start().waitFor() }
        state = refresh()
        return ok
    }
}

/** `reg.exe` по полному пути: по короткому имени берут первый попавшийся в PATH, а там может оказаться чужой `reg`. */
internal fun regExe(root: String? = System.getenv("SystemRoot")): String =
    root?.takeIf { it.isNotBlank() }?.trimEnd('\\', '/')?.plus("\\System32\\reg.exe") ?: "reg"

/**
 * Байты двоичного значения из ответа `reg query` («Pin    REG_BINARY    030000000000000000000000»). null — ответ не
 * разобрался: значения нет (об ошибке `reg` пишет словами) или вместо шестнадцатичных чисел что-то другое.
 */
internal fun parseRegBinary(out: String): ByteArray? {
    val hex = out.lineSequence().firstOrNull { it.contains("REG_BINARY") }?.substringAfter("REG_BINARY")?.trim() ?: return null
    if (hex.isEmpty() || hex.any { it.lowercaseChar() !in "0123456789abcdef" }) return null
    return hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}

/**
 * Что значит пометка Диспетчера задач: первый байт 02 или 06 — запуск включён, 03 — выключен; значения нет — Windows
 * ничего не отмечала, строка из Run запускается. Незнакомый байт не считается запретом: выключен — только явный 03.
 */
internal fun startupApproved(approved: ByteArray?): Boolean = approved?.firstOrNull() != 3.toByte()

/** Состояние автозапуска по реестру: строки в Run нет — не задано (что бы ни писал Диспетчер); есть, но выключена им — выключен в Диспетчере задач. */
internal fun autostartState(registry: Autostart.Registry): Autostart.State = when {
    !registry.run -> Autostart.State.NOT_SET
    startupApproved(registry.approved) -> Autostart.State.ON
    else -> Autostart.State.OFF_IN_TASK_MANAGER
}

/**
 * Проверка новой версии на GitHub (как на телефоне: не чаще раза в 6 часов, выключается). Об общей папке
 * (сосед положил туда установщик новее) спрашиваем GitHub сразу — но один раз на каждый такой файл.
 */
object UpdateCheck {
    var enabled by mutableStateOf(prefs.getBoolean("updates_enabled", true))
        private set
    var available by mutableStateOf<ReleaseInfo?>(null)
        private set

    /** Последняя проверка не достучалась до GitHub (нет сети, таймаут): «Проверить сейчас» скажет об этом, а не «у вас последняя версия». */
    var failed by mutableStateOf(false)
        private set

    /** Версия, которую пропустили: автоматические проверки её не предлагают, ручная проверка — показывает и предупреждает. */
    val skipped: String? get() = prefs.get("updates_skipped", null)

    /** Установщик того выпуска, что в [available]: ссылка, сумма и размер из одного ответа GitHub. */
    internal var installer: InstallerLink? = null
        private set

    /** Ссылка на установщик .msi из выпуска — только пока тот же выпуск в [available]. */
    val msiUrl: String? get() = installer?.ofRelease(available?.version)?.url

    private var portableZip: InstallerLink? = null

    /** В Portable даже при отсутствии ZIP в выпуске не предлагаем установить MSI. */
    fun downloadUrl(release: ReleaseInfo): String {
        val link = if (Portable.enabled) portableZip else installer
        return link?.ofRelease(release.version)?.url ?: release.pageUrl
    }

    /** Сумма установщика (sha256) из выпуска — по ней сверяем файл, даже взятый из общей папки в сети. */
    val msiDigest: String? get() = installer?.ofRelease(available?.version)?.digest

    /** Ожидаемый размер установщика из выпуска (для [available]). */
    internal val msiBytes: Long? get() = installer?.ofRelease(available?.version)?.bytes

    /** Не получилось связаться с GitHub — следующая попытка не раньше чем через это время. */
    private const val FAILED_RETRY_MS = 5 * 60 * 1000L

    /** Сколько ждать ответ GitHub целиком (с телом). */
    private const val BODY_TIMEOUT_SECONDS = 20L

    /** Ответ GitHub больше этого — не JSON, а беда. */
    private const val MAX_BODY_BYTES = 1024 * 1024

    /** Установщик качаем только с GitHub: адрес из ответа должен быть https и вести на домен GitHub. */
    private val GITHUB_HOSTS = setOf("github.com", "githubusercontent.com")

    fun switch(on: Boolean) {
        enabled = on
        prefs.putBoolean("updates_enabled", on)
        flush()
        if (!on) withdraw()
    }

    fun skip() {
        available?.let { prefs.put("updates_skipped", it.version) }
        flush()
        withdraw()
    }

    /** Выпуск больше не предлагают: плашку и его установщик убираем, пока GitHub не предложит снова. */
    private fun withdraw() {
        available = null
        installer = null
        portableZip = null
    }

    /** Что последний раз видели в общей папке: установщик новее нашей версии (имя, размер и время). */
    private var lanSeen: String? = prefs.get("updates_lan_seen", null)

    /** Установщик новее нашей версии в общей папке [folder], который ещё не видели (след: имя, размер и время); null — нового нет. */
    private fun lanNews(folder: File): String? =
        runCatching { UpdateFiles(Updater.dir(), folder).sharedNews(APP_VERSION, lanSeen) }.getOrNull()

    /** Запомнить, что об этом файле из общей папки GitHub уже спросили. */
    private fun sawLan(stamp: String) {
        lanSeen = stamp
        prefs.put("updates_lan_seen", stamp)
        flush()
    }

    /**
     * Проверить, если пора (или [force]); вызывать не на главном потоке. Возвращает новую версию, когда она появилась
     * впервые (при [force] — всегда, если она есть): по возвращённому значению показывают уведомление.
     * В [lanFolder] — общая папка обновлений: если соседний компьютер положил туда установщик новее нашей версии,
     * спрашиваем GitHub сразу, не дожидаясь своих 6 часов — один раз на каждый такой файл.
     */
    fun check(force: Boolean = false, lanFolder: File? = null): ReleaseInfo? {
        if (!enabled && !force) return null
        val now = System.currentTimeMillis()
        // GitHub молчит — не спрашивать его каждую минуту, пока он не очнётся.
        if (!force && now - prefs.getLong("updates_failed", 0L) < FAILED_RETRY_MS) return null
        val due = force || Updates.isDue(prefs.getLong("updates_last", 0L), now)
        val news = if (!force && !due) lanFolder?.let(::lanNews) else null
        if (!due && news == null) return null
        val release = runCatching { fetch() }.fold({ failed = false; it }, { failed = true; null })
        if (release == null) {
            if (!force) prefs.putLong("updates_failed", now)
            flush()
            return null
        }
        // Спрошено удачно — этого файла в общей папке больше не боимся; не удалось — спросим снова, когда GitHub вернётся.
        news?.let(::sawLan)
        prefs.putLong("updates_last", now)
        flush()
        val skipped = if (force) null else prefs.get("updates_skipped", null)
        if (!Updates.shouldOffer(release, APP_VERSION, skipped)) {
            withdraw()
            return null
        }
        val fresh = available?.version != release.version
        available = release
        // Рассказать о новой версии — один раз: пока установщик лежит в общей папке, каждую минуту того же не повторяют.
        return if (force || fresh) release else null
    }

    private fun fetch(): ReleaseInfo {
        val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()
        val request = HttpRequest.newBuilder(URI.create(Updates.LATEST_URL))
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "Pin-Windows/$APP_VERSION")
            .timeout(Duration.ofSeconds(15))
            .build()
        // Таймаут запроса в JDK покрывает только заголовки: тело читаем целиком и с потолком времени, иначе зависшее
        // тело держало бы минутный цикл проверки до перезапуска.
        val pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
        val response = try {
            pending.get(BODY_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (e: TimeoutException) {
            pending.cancel(true)
            throw IOException("GitHub прислал не всё за $BODY_TIMEOUT_SECONDS секунд")
        }
        if (response.statusCode() != 200) throw IOException("GitHub ответил кодом ${response.statusCode()}")
        val body = response.body()
        if (body.size > MAX_BODY_BYTES) throw IOException("ответ GitHub больше мегабайта")
        val o = Json.parseToJsonElement(body.toString(Charsets.UTF_8)).jsonObject
        val assets = o["assets"]?.jsonArray.orEmpty().map { it.jsonObject }
        val tag = o.getValue("tag_name").jsonPrimitive.content
        portableZip = if (Portable.enabled) portableAsset(tag, assets) else null
        val msi = assets.firstOrNull { it["name"]?.jsonPrimitive?.content.orEmpty().endsWith(".msi", ignoreCase = true) }
        // Ссылка и сумма установщика — из этого же ответа, что и выпуск: так они не смешиваются с прежним выпуском.
        installer = InstallerLink(
            version = o["tag_name"]!!.jsonPrimitive.content,
            url = msi?.get("browser_download_url")?.jsonPrimitive?.content.let { safeLink(it, GITHUB_HOSTS) },
            digest = msi?.get("digest")?.jsonPrimitive?.content,
            bytes = msi?.get("size")?.jsonPrimitive?.longOrNull,
        )
        val published = o["published_at"]?.jsonPrimitive?.content?.let {
            runCatching { Instant.parse(it).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay() }.getOrNull()
        }
        return ReleaseInfo(
            version = o["tag_name"]!!.jsonPrimitive.content,
            // Открывать в браузере можно только https-адрес: что пришло бы другой схемой — не наша забота угадывать.
            pageUrl = safeLink(o["html_url"]?.jsonPrimitive?.content) ?: "https://github.com/Sonnik73/Pin/releases/latest",
            apkUrl = null,
            notes = Updates.cleanNotes(o["body"]?.jsonPrimitive?.content.orEmpty()),
            publishedDay = published,
            apkBytes = if (Portable.enabled) portableZip?.bytes else installer?.bytes,
        )
    }
}

internal fun portableAsset(tag: String, assets: List<kotlinx.serialization.json.JsonObject>): InstallerLink? {
    if (!tag.matches(Regex("""v[0-9]+\.[0-9]+(?:\.[0-9]+)?"""))) return null
    val name = "Pin-${tag.drop(1)}-Portable.zip"
    val url = "https://github.com/Sonnik73/Pin/releases/download/$tag/$name"
    val asset = assets.firstOrNull {
        it["name"]?.jsonPrimitive?.content == name && it["browser_download_url"]?.jsonPrimitive?.content == url &&
            it["state"]?.jsonPrimitive?.content == "uploaded"
    } ?: return null
    return InstallerLink(tag, url, asset["digest"]?.jsonPrimitive?.content, asset["size"]?.jsonPrimitive?.longOrNull)
}

/** Установщик выпуска: ссылка, сумма и размер из одного ответа GitHub. */
internal data class InstallerLink(val version: String, val url: String?, val digest: String?, val bytes: Long?) {
    /**
     * Себя — только пока тот же выпуск в [version] (какой сейчас в [UpdateCheck.available]). Выпуск сменился на более
     * старый, а установщик прежнего ещё не скачан: с новой ссылкой и новой суммой он лёг бы на диск под чужим именем.
     */
    fun ofRelease(version: String?): InstallerLink? = takeIf { version == this.version }
}

/**
 * Адрес из чужого ответа открывают или качают, только если это https. С [hosts] — ещё и на одном из этих доменов
 * (сам домен или его поддомен). null — адресу не место в программе.
 */
internal fun safeLink(url: String?, hosts: Set<String>? = null): String? {
    val u = url?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { URI(it) }.getOrNull() } ?: return null
    if (!"https".equals(u.scheme, ignoreCase = true) || u.host.isNullOrBlank()) return null
    if (hosts != null && u.host.lowercase().let { h -> hosts.none { h == it || h.endsWith(".$it") } }) return null
    return u.toString()
}
