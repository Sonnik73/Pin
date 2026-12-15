package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.ImportEdits
import com.sonnik.pin.data.ImportTotals
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.ImportReport
import com.sonnik.pin.engine.ImportSource
import com.sonnik.pin.engine.ImportedTask
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.PlannersImport
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/**
 * Импорт из Todoist, TickTick и календаря и экспорт календаря на компьютере: правило на данных в памяти
 * ([Edits.importPlanners]), класс состояния без окна ([ImportFlow]) с временными файлами и настоящим хранилищем, и само
 * содержимое окна. Часы остановлены на вторнике 15 декабря 2026, 12:00 по Москве — от них считаются «завтра» в выгрузке
 * и сегодняшний день. Настоящих окон нет: системные окна файла и рамка окна предпросмотра — чтение кода.
 */
class ImportExportTest {
    /** Висящее чтение в тесте не должно держать прогон минутами. */
    @get:Rule
    val rules: Timeout = Timeout.seconds(120)

    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 15).toEpochDay()
    private val now = LocalDateTime.of(2026, 12, 15, 12, 0).atZone(zone).toInstant().toEpochMilli()
    private val time = ImportTime(today, now, zone)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val root: File = Files.createTempDirectory("pin-import").toFile()
    private val file = File(root, "Pin.zip")
    private val local = LocalCopy(File(root, "local"))
    private lateinit var flow: ImportFlow

    @Before
    fun setUp() {
        use()
    }

    @After
    fun cleanup() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).toEpochDay()

    /** Записать и прочитать заново — как увидит телефон. */
    private fun roundTrip(d: PinData) = PinData.read(Edits.toBytes(d, zone), zone)

    /** Временный файл с содержимым [text] — как выбранный в окне Windows. */
    private fun temp(name: String, text: String): File = File(root, name).apply { writeBytes(text.toByteArray(Charsets.UTF_8)) }

    /** Новый класс состояния с остановленными часами вместо прежнего; [open], [byteLimit] и [write] подставляет тест. */
    private fun use(
        open: ((String) -> InputStream)? = null,
        byteLimit: Int = PlannersImport.MAX_FILE_BYTES,
        write: ((String, ByteArray) -> Unit)? = null,
    ): ImportFlow = ImportFlow({ time }, open ?: { FileInputStream(it) }, byteLimit, write ?: { path, bytes -> File(path).writeBytes(bytes) })
        .also { flow = it }

    private fun preview() = flow.state as ImportState.Preview

    private fun problem() = flow.state as ImportState.Problem

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(400) {
            if (condition()) return
            delay(25)
        }
        throw AssertionError("не дождались: $what")
    }

    /** Хранилище на временном Pin.zip — как в программе: файл читается в фоне, дожидаемся данных. */
    private suspend fun store(): PinStore {
        file.writeBytes(Edits.toBytes(PinData.EMPTY, zone))
        val s = PinStore(scope, zone, local, file.path, rememberPath = {})
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        return s
    }

    private val todoistHeader = "TYPE,CONTENT,DESCRIPTION,PRIORITY,INDENT,AUTHOR,RESPONSIBLE,DATE,DATE_LANG,TIMEZONE,DURATION,DURATION_UNIT,meta,DEADLINE,DEADLINE_LANG,IS_COLLAPSED,LABELS"

    /** Выгрузка проекта Todoist: с днём, с датой словами и временем, с повтором, просроченная, строка без названия и без даты. */
    private val todoistLines = listOf(
        todoistHeader,
        "task,Купить молоко @дом @продукты,,2,1,,,2026-12-20,en,,,,,,,,,",
        "task,Позвонить маме,,4,1,,,tomorrow at 18:00,en,,,,,,,,,",
        "task,Каждый день гулять @спорт,,4,1,,,every day,en,,,,,,,,,",
        "task,Просроченная,,4,1,,,2026-12-10,en,,,,,,,,,",
        "task,,Задача без названия не создаётся,4,1,,,,,,,,,,,,",
        "task,Без даты,,4,1,,,,,,,,,,,,",
    )

    private fun todoistCsv() = todoistLines.joinToString("\r\n")

    private val tickHeader = "\"Folder Name\",\"List Name\",\"Title\",\"Kind\",\"Tags\",\"Content\",\"Is Check list\",\"Checklist Total\",\"Checklist Completed\"," +
        "\"Created Time\",\"Completed Time\",\"Is All Day\",\"Is Bucket List\",\"Is Floating\",\"Date Start Time\",\"Date End Time\",\"Date Repeat\"," +
        "\"Reminder\",\"Priority\",\"Status\",\"Assignee\",\"Column\",\"Task Id\",\"Parent Id\",\"Timezone\""

    /** Строка выгрузки TickTick — 25 полей в кавычках, как в шапке. */
    private fun tickRow(list: String, title: String, status: String, id: String, start: String = "", end: String = "", completed: String = ""): String =
        listOf("", list, title, "TASK", "", "", "FALSE", "", "", "2026-12-01T10:00:00+0300", completed, "FALSE", "FALSE", "FALSE", start, end, "", "", "0", status, "", "", id, "", "Europe/Moscow")
            .joinToString(",") { "\"$it\"" }

    /** Выгрузка TickTick: статус читается по легенде над шапкой. */
    private fun tickTickCsv(vararg rows: String): String = listOf(
        "\"Date: 2026-12-14 21:03 +0000\"", "\"Version: 7.2\"", "\"Status:\"", "\"0 Normal\"", "\"-1 Abandoned\"", "\"2 Completed\"", "",
        tickHeader, *rows,
    ).joinToString("\r\n") + "\r\n"

    private val openRow = tickRow("Работа", "Сдать отчёт", "0", "task1", start = "2026-12-18T17:00:00+0300")
    private val doneRow = tickRow("Работа", "Старый отчёт", "2", "task2", end = "2025-01-15T10:00:00+0300", completed = "2025-01-14T18:30:00+0300")
    private val abandonedRow = tickRow("Личное", "Отменённое дело", "-1", "task3", end = "2025-02-01T10:00:00+0300", completed = "2025-01-30T10:00:00+0300")

    /** Календарь без своего имени (`X-WR-CALNAME`): встреча со временем, весь день и ежегодное событие. */
    private fun icsText(): String = listOf(
        "BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Example Corp.//CalDAV Client//EN",
        "BEGIN:VEVENT", "UID:meet-1@example.com", "DTSTAMP:20261210T090000Z", "SUMMARY:Совещание",
        "DTSTART;TZID=Europe/Moscow:20261216T090000", "DTEND;TZID=Europe/Moscow:20261216T100000", "END:VEVENT",
        "BEGIN:VEVENT", "UID:allday-1@example.com", "DTSTART;VALUE=DATE:20261220", "DTEND;VALUE=DATE:20261221", "SUMMARY:Выставка", "END:VEVENT",
        "BEGIN:VEVENT", "UID:yearly-1@example.com", "DTSTART;VALUE=DATE:19900104", "DTEND;VALUE=DATE:19900105", "RRULE:FREQ=YEARLY",
        "SUMMARY:День рождения", "END:VEVENT",
        "END:VCALENDAR",
    ).joinToString("\r\n") + "\r\n"

    /** Поток без конца и края: отдаёт текст по кругу и считает, сколько у него взяли. */
    private class EndlessStream(private val text: ByteArray) : InputStream() {
        var served = 0L
        private var at = 0

        override fun read(): Int = text[at++ % text.size].toInt()

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            for (i in 0 until len) b[off + i] = text[at++ % text.size]
            served += len
            return len
        }
    }

    /** Обёртка над настоящим файлом: считает, сколько байтов у него взяли. */
    private class Counting(private val source: InputStream) : InputStream() {
        var served = 0L

        override fun read(): Int = source.read().also { if (it >= 0) served++ }

        override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len).also { if (it > 0) served += it }

        override fun close() = source.close()
    }

    /** Поток, который не отдаёт ни байта, пока его не отпустят, — файл читается, а пользователь уже закрыл окно. */
    private class GatedStream(private val bytes: ByteArray, private val gate: CountDownLatch) : InputStream() {
        private var at = 0

        override fun read(): Int {
            gate.await()
            return if (at < bytes.size) bytes[at++].toInt() else -1
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            gate.await()
            val n = minOf(len, bytes.size - at)
            if (n <= 0) return -1
            System.arraycopy(bytes, at, b, off, n)
            at += n
            return n
        }
    }

    /** Поток, падающий на первом же чтении — как файл, исчезнувший между выбором и чтением. */
    private class BrokenStream(private val e: Exception) : InputStream() {
        override fun read(): Int = throw e
    }

    /** Список задач отчёта, который по команде ломается при обходе: так изображают ошибку внутри записи. */
    private class MoodyList(private val items: List<ImportedTask>) : List<ImportedTask> by items {
        var broken = false

        override fun iterator(): Iterator<ImportedTask> {
            check(!broken) { "сломалось" }
            return items.iterator()
        }
    }

    // ---------- Edits.importPlanners: правило на данных в памяти ----------

    @Test
    fun `импорт на данных в памяти - задачи, список по имени файла и ключи источника, всё доезжает через файл`() {
        val report = PlannersImport.todoist(todoistCsv(), "Мой проект", zone, time.clock)
        val (d, totals) = Edits.importPlanners(PinData.EMPTY, report, includeDone = true, today = today, now = now, zone = zone)
        assertEquals(ImportTotals(tasks = 5, lists = 1), totals)
        assertEquals(5, d.entries.size)
        val list = d.lists.single()
        assertEquals("Мой проект", list.name)
        assertTrue("все задачи - в списке проекта", d.entries.all { it.listId == list.id })
        val call = d.entries.single { it.title == "Позвонить маме" }
        assertEquals(today + 1, call.dueDay)
        assertEquals(18 * 60, call.timeMinutes)
        assertEquals(EntryType.RECURRING, d.entries.single { it.title == "Каждый день гулять" }.entryType)
        assertTrue("метки из названия - тегами", d.entries.single { it.title == "Купить молоко" }.tagList.isNotEmpty())
        // На компьютере перенос считается только для показа: задача остаётся на своём дне из файла.
        assertEquals(LocalDate.of(2026, 12, 10).toEpochDay(), d.entries.single { it.title == "Просроченная" }.dueDay)
        // Ключ источника - у каждой записи: по нему повторный импорт узнаёт свои.
        val keys = d.entries.map { ImportEdits.sourceKeyOf(it.extra)!! }
        assertEquals(5, keys.toSet().size)
        assertTrue(keys.all { it.startsWith("todoist:") })
        val read = roundTrip(d)
        assertEquals("Мой проект", read.lists.single().name)
        assertEquals(keys.toSet(), read.entries.map { ImportEdits.sourceKeyOf(it.extra)!! }.toSet())
    }

    @Test
    fun `повторный импорт того же файла - «уже было», без дублей, а удалённое после импорта снова не заводится`() {
        val report = PlannersImport.todoist(todoistCsv(), "Мой проект", zone, time.clock)
        val (first, _) = Edits.importPlanners(PinData.EMPTY, report, includeDone = true, today = today, now = now, zone = zone)
        val (again, totals) = Edits.importPlanners(first, report, includeDone = true, today = today, now = now + 1000, zone = zone)
        assertEquals(ImportTotals(already = 5), totals)
        assertTrue("нечего добавлять - пустое изменение даёт те же данные", again === first)
        assertEquals(1, first.lists.size)

        // Одну удалили - повторный импорт её не воскрешает.
        val gone = first.entries.first()
        val deleted = Edits.delete(first, gone.id, now + 2000)
        val (third, afterDelete) = Edits.importPlanners(deleted, report, includeDone = true, today = today, now = now + 3000, zone = zone)
        assertEquals(ImportTotals(already = 5), afterDelete)
        assertTrue(third === deleted)
        assertTrue(third.byId.getValue(gone.id).deleted)
        assertEquals(5, third.entries.size)
    }

    @Test
    fun `includeDone = false - закрытые не переносятся, а с true закрываются со своими событиями журнала, и список с тем же именем переиспользуется`() {
        val report = PlannersImport.tickTick(tickTickCsv(openRow, doneRow, abandonedRow), zone, time.clock)
        val (work, workId) = Edits.saveList(PinData.EMPTY, null, "Работа", ListColor.BLUE, now)
        val (without, totals) = Edits.importPlanners(work, report, includeDone = false, today = today, now = now, zone = zone)
        assertEquals(ImportTotals(tasks = 1, closedSkipped = 2), totals)
        assertEquals("Сдать отчёт", without.entries.single().title)
        assertEquals("существующий список с тем же именем - новый не заводится", workId, without.entries.single().listId)
        assertEquals(listOf("Работа"), without.lists.map { it.name })
        assertTrue(without.journal.isEmpty())

        val (with, totalsOn) = Edits.importPlanners(work, report, includeDone = true, today = today, now = now, zone = zone)
        assertEquals(ImportTotals(tasks = 3, lists = 1), totalsOn)
        val entries = with.entries.associateBy { it.title }
        assertEquals(TaskStatus.DONE, entries.getValue("Старый отчёт").entryStatus)
        assertEquals(TaskStatus.FAILED, entries.getValue("Отменённое дело").entryStatus)
        assertEquals(setOf(JournalEvent.DONE, JournalEvent.FAILED), with.journal.map { it.event }.toSet())
        val read = roundTrip(with)
        assertEquals(TaskStatus.DONE, read.entries.single { it.title == "Старый отчёт" }.entryStatus)
        assertEquals(setOf(JournalEvent.DONE, JournalEvent.FAILED), read.journal.map { it.event }.toSet())
        assertEquals(2, read.lists.size)
    }

    // ---------- ImportFlow: предпросмотр ----------

    @Test
    fun `Todoist CSV - предпросмотр с заголовком, именем файла, отчётом и пробой, а хранилище не тронуто`() = runBlocking {
        val store = store()
        val before = store.loaded!!.data!!
        var changes = 0
        flow.onChanged = { changes++ }
        val next = flow.read(temp("Мой проект.csv", todoistCsv()).path, before)
        val p = next as ImportState.Preview
        assertTrue(flow.state === p)
        assertEquals("Импорт из Todoist", p.title)
        assertEquals("Мой проект.csv", p.fileName)
        assertTrue("закрытые переносят по умолчанию", p.includeDone)
        assertEquals(listOf("Задач: 5", "Списков: 1", "Пропущено: 1", "- без названия: 1"), p.lines)
        assertEquals(ImportTotals(tasks = 5, lists = 1), p.totals)
        assertEquals("Будет добавлено: Задач: 5 · Списков: 1", p.verdict)
        assertTrue(p.canImport)
        assertNull(p.error)
        assertEquals("о каждом состоянии сообщили: чтение и предпросмотр", 2, changes)
        assertTrue("проба ничего не записывает", store.loaded!!.data === before)
        assertFalse(store.unsaved)
        assertTrue(store.loaded!!.data!!.entries.isEmpty())
    }

    @Test
    fun `файл без единой записи - предпросмотр открывается, импортировать нечего`() = runBlocking {
        flow.read(temp("Пустой.csv", todoistHeader + "\r\n").path, PinData.EMPTY)
        val p = preview()
        assertEquals(listOf("Задач: 0"), p.lines)
        assertFalse(p.canImport)
        assertEquals("Добавлять нечего: всё из этого файла уже есть.", p.verdict)
    }

    @Test
    fun `переключатель меняет пробу - закрытые не переносятся, пока их не включат`() = runBlocking {
        flow.read(temp("ticktick.csv", tickTickCsv(openRow, doneRow, abandonedRow)).path, PinData.EMPTY)
        assertEquals(ImportTotals(tasks = 3, lists = 2), preview().totals)

        flow.withDone(false, PinData.EMPTY)
        val off = preview()
        assertFalse(off.includeDone)
        assertEquals(ImportTotals(tasks = 1, lists = 1, closedSkipped = 2), off.totals)
        assertEquals("Будет добавлено: Задач: 1 · Списков: 1 · Закрытые не перенесены: 2", off.verdict)
        assertTrue("отчёт о прочитанном не зависит от переключателя", off.lines.contains("Задач: 3"))

        flow.withDone(true, PinData.EMPTY)
        assertTrue(preview().includeDone)
        assertEquals(ImportTotals(tasks = 3, lists = 2), preview().totals)
    }

    @Test
    fun `файл из одних закрытых задач с выключенным переносом - нечего перенести, и это сказано`() = runBlocking {
        flow.read(temp("ticktick.csv", tickTickCsv(doneRow, abandonedRow)).path, PinData.EMPTY)
        assertTrue(preview().canImport)
        flow.withDone(false, PinData.EMPTY)
        val p = preview()
        assertFalse(p.canImport)
        assertEquals(ImportTotals(closedSkipped = 2), p.totals)
        assertEquals("С выключенным переносом закрытых задач переносить нечего.", p.verdict)
    }

    @Test
    fun `TickTick и календарь ics узнаются - календарю без своего имени список даёт имя файла`() = runBlocking {
        val store = store()
        flow.read(temp("ticktick.csv", tickTickCsv(openRow)).path, store.loaded!!.data!!)
        assertEquals("Импорт из TickTick", preview().title)
        flow.dismiss()
        assertEquals(ImportState.Idle, flow.state)

        flow.read(temp("Работа.ics", icsText()).path, store.loaded!!.data!!)
        val p = preview()
        assertEquals("Импорт из календаря", p.title)
        assertEquals(listOf("Задач: 2", "Списков: 1", "Важных дат: 1"), p.lines)
        assertEquals(ImportTotals(tasks = 2, moments = 1, lists = 1), p.totals)
        assertEquals("Будет добавлено: Задач: 2 · Важных дат: 1 · Списков: 1", p.verdict)
        flow.apply(store)
        assertEquals(ImportTotals(tasks = 2, moments = 1, lists = 1), (flow.state as ImportState.Done).totals)
        val after = store.loaded!!.data!!
        assertEquals("Работа", after.lists.single().name)
        val entries = after.entries.associateBy { it.title }
        assertEquals(EntryType.MOMENT, entries.getValue("День рождения").entryType)
        assertEquals(day(1990, 1, 4), entries.getValue("День рождения").momentDay)
        assertEquals(day(2026, 12, 16), entries.getValue("Совещание").dueDay)
        assertEquals(9 * 60, entries.getValue("Совещание").timeMinutes)
        assertEquals(day(2026, 12, 20), entries.getValue("Выставка").dueDay)
    }

    // ---------- ImportFlow: запись ----------

    @Test
    fun `«Импортировать» кладёт задачи в хранилище, окно закрывается итогом, а повторный импорт того же файла ничего не добавляет`() = runBlocking {
        val store = store()
        flow.read(temp("Мой проект.csv", todoistCsv()).path, store.loaded!!.data!!)
        flow.apply(store)
        val done = flow.state as ImportState.Done
        assertEquals(ImportTotals(tasks = 5, lists = 1), done.totals)
        assertEquals(ImportNotice("Импортировано. Задач: 5 · Списков: 1"), done.notice)
        assertFalse(done.notice.problem)
        val after = store.loaded!!.data!!
        assertEquals(5, after.entries.size)
        assertEquals("Мой проект", after.lists.single().name)
        assertEquals(today + 1, after.entries.single { it.title == "Позвонить маме" }.dueDay)
        // Правка доезжает до файла - как увидит телефон.
        store.tick()
        waitUntil("импорт записан в файл") { !store.unsaved && runCatching { PinData.read(file.readBytes(), zone).entries.size == 5 }.getOrDefault(false) }
        // После записи в файл на экране - слитые с файлом данные (другой объект с тем же содержимым).
        val settled = store.loaded!!.data!!
        assertEquals(5, settled.entries.size)

        // Тот же файл ещё раз: всё «уже было», добавить нечего, кнопка выключена.
        flow.dismiss()
        flow.read(File(root, "Мой проект.csv").path, settled)
        val again = preview()
        assertEquals(ImportTotals(already = 5), again.totals)
        assertFalse(again.canImport)
        assertEquals("Добавлять нечего: всё из этого файла уже есть.", again.verdict)
        assertEquals("отчёт о файле тот же", listOf("Задач: 5", "Списков: 1", "Пропущено: 1", "- без названия: 1"), again.lines)
        // Кнопка и так выключена; вызов ничего не заносит.
        flow.apply(store)
        assertTrue(flow.state === again)
        assertTrue(store.loaded!!.data === settled)
        assertFalse(store.unsaved)
        assertEquals(1, store.loaded!!.data!!.lists.size)
    }

    @Test
    fun `данные изменились, пока было открыто окно, - «Импортировать» считает по нынешним и дублей не заводит`() = runBlocking {
        val store = store()
        flow.read(temp("Мой проект.csv", todoistCsv()).path, store.loaded!!.data!!)
        assertTrue(preview().canImport)
        // Телефон принёс то же самое, пока было открыто окно.
        val report = PlannersImport.todoist(todoistCsv(), "Мой проект", zone, time.clock)
        assertTrue(store.commit { Edits.importPlanners(it, report, true, today, now, zone).first })
        flow.apply(store)
        val p = preview()
        assertEquals(ImportTotals(already = 5), p.totals)
        assertFalse(p.canImport)
        assertNull("нечего добавить - это не ошибка: строка под отчётом говорит сама", p.error)
        assertEquals("Добавлять нечего: всё из этого файла уже есть.", p.verdict)
        assertEquals(5, store.loaded!!.data!!.entries.size)
    }

    @Test
    fun `ошибка внутри записи - окно остаётся открытым с причиной, в хранилище всё как было`() = runBlocking {
        val store = store()
        val before = store.loaded!!.data!!
        val parsed = PlannersImport.todoist(todoistCsv(), "Мой проект", zone, time.clock)
        val moody = MoodyList(parsed.tasks)
        val p = flow.show(ImportReport(ImportSource.TODOIST, moody, parsed.moments, parsed.skipped), "Мой проект.csv", before)
        assertTrue("проба проходит", p.canImport)
        // При записи обход задач ломается.
        moody.broken = true
        flow.apply(store)
        val failed = preview()
        assertEquals("Импорт не удался. Ничего не изменилось — попробуйте ещё раз.", failed.error)
        assertTrue("окно остаётся открытым", flow.state === failed)
        assertTrue(store.loaded!!.data === before)
        assertFalse(store.unsaved)
        // Ошибка ушла - запись проходит, а строка ошибки больше не показывается.
        moody.broken = false
        flow.apply(store)
        assertEquals(ImportTotals(tasks = 5, lists = 1), (flow.state as ImportState.Done).totals)
        assertEquals(5, store.loaded!!.data!!.entries.size)
    }

    // ---------- ImportFlow: файл не читается, не узнан, слишком велик ----------

    @Test
    fun `неизвестный формат - текст проблемы, ничего не записано`() = runBlocking {
        val store = store()
        val before = store.loaded!!.data!!
        var changes = 0
        flow.onChanged = { changes++ }
        val next = flow.read(temp("заметки.txt", "Привет\nмир\n").path, before)
        val problem = next as ImportState.Problem
        assertTrue(flow.state === problem)
        assertEquals("Pin не понял формат файла. Нужна выгрузка Todoist (.csv), TickTick (.csv) или календарь (.ics).", problem.text)
        assertEquals(ImportNotice(problem.text, problem = true), problem.notice)
        assertEquals(2, changes)
        assertTrue(store.loaded!!.data === before)
        assertFalse(store.unsaved)
    }

    @Test
    fun `файл не читается - причина в тексте проблемы, состояние не застревает в чтении`() = runBlocking {
        flow.read(File(root, "нет-такого.csv").path, PinData.EMPTY)
        assertTrue(problem().text, problem().text.startsWith("Не удалось прочитать файл: "))
        use(open = { BrokenStream(IOException("диск не отвечает")) }).read("x.csv", PinData.EMPTY)
        assertEquals("Не удалось прочитать файл: диск не отвечает", problem().text)
        // Не хватило памяти - сообщением, а не карточкой с навсегда выключенными кнопками (нехватку памяти изображает сам поток).
        use(open = { throw OutOfMemoryError("изображённая нехватка памяти") }).read("большой.csv", PinData.EMPTY)
        assertEquals("Не хватило памяти на такой большой файл.", problem().text)
    }

    @Test
    fun `файл больше предела читается с начала - предел и ещё один байт, остальное не читается`() = runBlocking {
        // Настоящий предел (64 МБ) - на потоке без конца: у него спрашивают предел и ещё один байт, по нему ядро видит, что файл больше.
        val endless = EndlessStream((todoistHeader + "\r\n").toByteArray())
        val bytes = readBounded(endless)
        assertEquals(PlannersImport.MAX_FILE_BYTES + 1L, bytes.size.toLong())
        assertEquals("у потока спросили предел и ещё один байт", PlannersImport.MAX_FILE_BYTES + 1L, endless.served)
        val head = todoistHeader.toByteArray().size
        assertEquals(todoistHeader, String(bytes, 0, head, Charsets.UTF_8))
        // Меньше предела - читается до конца и не байтом больше.
        val csv = todoistCsv().toByteArray()
        assertArrayEquals(csv, readBounded(csv.inputStream(), csv.size + 10))

        // Тот же предел в самом классе состояния (здесь уменьшен до конца второй строки файла): читается ровно предел и ещё
        // один байт, а разбирается начало файла - первые две строки с задачами.
        val whole = (todoistLines[0] + "\r\n" + todoistLines[1] + "\r\n" + todoistLines[2] + "\r\n").toByteArray()
        var counting: Counting? = null
        use(open = { Counting(FileInputStream(it)).also { c -> counting = c } }, byteLimit = whole.size - 1)
            .read(temp("Мой проект.csv", todoistCsv()).path, PinData.EMPTY)
        assertEquals(whole.size.toLong(), counting!!.served)
        val p = preview()
        assertNull(p.report.problem)
        assertEquals(ImportTotals(tasks = 2, lists = 1), p.totals)
    }

    @Test
    fun `файл больше предела текста читается с начала, а первая строка отчёта предупреждает`() = runBlocking {
        // Больше 8 млн знаков (предел текста в ядре): читается целиком, а разбирается только начало.
        val big = todoistLines.take(2).joinToString("\r\n") + "\r\ntask,Задача 2," + "x".repeat(PlannersImport.MAX_FILE_CHARS) + ",4,1,,,2026-12-21,en,,,,,,,,,"
        flow.read(temp("big.csv", big).path, PinData.EMPTY)
        val p = preview()
        assertNotNull(p.report.problem)
        assertEquals("Файл больше 8 МБ — прочитано начало", p.lines.first())
        assertTrue("начало файла разобрано", p.totals.tasks > 0)
    }

    @Test
    fun `окно закрыли, пока файл читался, - опоздавший предпросмотр не всплывает`() = runBlocking {
        val gate = CountDownLatch(1)
        use(open = { GatedStream(todoistCsv().toByteArray(), gate) })
        val job = launch(Dispatchers.IO) { flow.read("Мой проект.csv", PinData.EMPTY) }
        waitUntil("файл читается") { flow.state is ImportState.Reading }
        assertEquals("Мой проект.csv", (flow.state as ImportState.Reading).fileName)
        flow.dismiss()
        gate.countDown()
        job.join()
        assertEquals(ImportState.Idle, flow.state)
    }

    // ---------- Экспорт календаря ----------

    @Test
    fun `экспорт пишет файл, который перечитывается своим же разборщиком - названия и даты совпали`() = runBlocking {
        val (withReport, report) = Edits.create(PinData.EMPTY, Draft("Сдать отчёт", day = day(2026, 12, 20), timeMinutes = 9 * 60, priority = Priority.HIGH), now)
        val (withBread, bread) = Edits.create(withReport, Draft("Купить хлеб", day = day(2026, 12, 16)), now)
        val (withClosed, closed) = Edits.create(withBread, Draft("Закрытая задача", day = day(2026, 12, 14)), now)
        val done = Edits.setDone(withClosed, closed, true, today, now + 1000)
        val (withGone, gone) = Edits.create(done, Draft("Удалённая", day = day(2026, 12, 21)), now)
        val deleted = Edits.delete(withGone, gone, now + 1000)
        // План событием не становится - в календаре ему нет места.
        val (withPlan, _) = Edits.savePlan(deleted, null, "Съездить в Казань", "", PlanScope.Someday, emptyList(), now)
        val (withPerson, _) = Edits.savePerson(withPlan, null, "Кристина", Relation.FAMILY.name, "", RecordEdits.Birthday(1, 4, 1990), emptyList(), today, now)
        val data = Edits.saveMoment(withPerson, null, "Отпуск", "берём палатку", day(2027, 6, 1), day(2027, 6, 14), emptyList(), now, remind = Moments.Remind(Moments.Every.YEAR)).first

        val target = File(root, "pin.ics")
        val notice = flow.export(data, target.path)
        // Три задачи (выполненная - пока не прошло 30 дней), день рождения и важная дата; удалённая и план - нет.
        assertEquals(ImportNotice("Календарь сохранён: событий: 5"), notice)
        val text = target.readText(Charsets.UTF_8)
        assertEquals("без BOM, строки CRLF", "BEGIN:VCALENDAR\r\n", text.substring(0, "BEGIN:VCALENDAR\r\n".length))
        assertEquals("число событий - по самому файлу", 5, countEvents(text))

        val back = PlannersImport.ics(text, zone, time.clock)
        assertNull(back.problem)
        assertTrue(back.skipped.toString(), back.skipped.isEmpty())
        assertTrue(back.warnings.toString(), back.warnings.isEmpty())
        val tasks = back.tasks.associateBy { it.sourceId!! }
        assertEquals(setOf("$report@pin", "$bread@pin", "$closed@pin"), tasks.keys)
        val doneTask = tasks.getValue("$report@pin")
        assertEquals("Сдать отчёт", doneTask.title)
        assertEquals(day(2026, 12, 20), doneTask.dueDay)
        assertEquals("время - момент в UTC из пояса, читается обратно в него же", 9 * 60, doneTask.timeMinutes)
        assertEquals(Priority.HIGH.level, doneTask.priority)
        assertEquals("Купить хлеб", tasks.getValue("$bread@pin").title)
        assertEquals(day(2026, 12, 16), tasks.getValue("$bread@pin").dueDay)
        assertNull(tasks.getValue("$bread@pin").timeMinutes)
        assertTrue("выполненная остаётся выполненной", tasks.getValue("$closed@pin").done)
        assertEquals(listOf("Поздравить: Кристина", "Отпуск"), back.moments.map { it.title })
        assertEquals(day(2027, 1, 4), back.moments[0].day)
        assertEquals(day(2027, 6, 1), back.moments[1].day)
    }

    @Test
    fun `экспорт не удался - причина в сообщении, неудавшийся файл не остаётся`() = runBlocking {
        val data = Edits.create(PinData.EMPTY, Draft("Сдать отчёт", day = today), now).first
        val failed = use(write = { _, _ -> throw IOException("диск занят") }).export(data, File(root, "pin.ics").path)
        assertEquals(ImportNotice("Экспорт не удался: диск занят", problem = true), failed)
        assertFalse("неудавшийся экспорт не оставляет файла", File(root, "pin.ics").exists())
        // Папки нет - тоже словами.
        val noFolder = use().export(data, File(File(root, "нет-папки"), "pin.ics").path)
        assertTrue(noFolder.text, noFolder.text.startsWith("Экспорт не удался: ") && noFolder.problem)
    }

    /** Календарь пишется через временный файл: отказ посреди записи не портит прежний календарь и не оставляет обрезка. */
    @Test
    fun `календарь записывается через временный файл - прежний цел, пока запись не удалась`() {
        val dir = File(root, "ics").apply { mkdir() }
        val target = File(dir, "pin.ics").apply { writeText("прежний") }
        // Имя временного файла занято папкой - записать не выйдет.
        File(dir, "pin.ics.part").mkdir()
        var failed = false
        try {
            writeCalendar(target, "новый".toByteArray())
        } catch (e: IOException) {
            failed = true
        }
        assertTrue("запись во временный файл должна была не удаться", failed)
        assertEquals("прежний календарь цел", "прежний", target.readText())
        File(dir, "pin.ics.part").delete()
        writeCalendar(target, "новый".toByteArray())
        assertEquals("новый", target.readText())
        assertEquals("временного файла не осталось", listOf("pin.ics"), dir.list()!!.toList())
    }

    // ---------- Язык ----------

    /** Строки окна и сообщений общие с телефоном (словарь `EnImportPhone`): по-английски на компьютере пишется то же самое. */
    @Test
    fun `по-английски заголовок, отчёт, проба и сообщения - перевод, а не русский`() = runBlocking {
        val was = Strings.lang
        try {
            Strings.setLang(Lang.EN)
            flow.read(temp("Мой проект.csv", todoistCsv()).path, PinData.EMPTY)
            val p = preview()
            assertEquals("Import from Todoist", p.title)
            assertEquals(listOf("Tasks: 5", "Lists: 1", "Skipped: 1", "- without a title: 1"), p.lines)
            assertEquals("Will be added: Tasks: 5 · Lists: 1", p.verdict)
            assertEquals(ImportNotice("Imported. Tasks: 5 · Lists: 1"), ImportState.Done(p.totals).notice)
            assertEquals(
                "Nothing to add: everything in this file is already here.",
                ImportState.Preview(p.report, "Мой проект.csv", true, ImportTotals(already = 5)).verdict,
            )
            assertEquals(
                "With the transfer of closed tasks off, there is nothing to transfer.",
                ImportState.Preview(p.report, "Мой проект.csv", false, ImportTotals(closedSkipped = 2)).verdict,
            )
            flow.read(temp("заметки.txt", "Привет\nмир\n").path, PinData.EMPTY)
            assertEquals("Pin could not recognize the file format. It needs a Todoist (.csv) or TickTick (.csv) export, or a calendar (.ics).", problem().text)
            use(open = { BrokenStream(IOException("busy")) }).read("x.csv", PinData.EMPTY)
            assertEquals("Could not read the file: busy", problem().text)
            assertEquals("Not enough memory for a file this large.", ImportState.Problem(tr("Не хватило памяти на такой большой файл.")).text)
            assertEquals(
                "Import failed. Nothing was changed — try again.",
                ImportState.Preview(p.report, "Мой проект.csv", true, p.totals, error = tr("Импорт не удался. Ничего не изменилось — попробуйте ещё раз.")).error,
            )
            assertEquals("Export failed: full", use(write = { _, _ -> throw IOException("full") }).export(PinData.EMPTY, File(root, "pin.ics").path).text)
            assertEquals("Calendar saved: events: 0", use().export(PinData.EMPTY, File(root, "pin.ics").path).text)
        } finally {
            Strings.setLang(was)
        }
    }

    // ---------- Само окно ----------

    @Test
    fun `в окне предпросмотра кнопка «Импортировать» включена, только когда есть что добавлять, а карточка настроек рисуется`() = runBlocking {
        val store = store()
        val data = store.loaded!!.data!!
        flow.read(temp("Мой проект.csv", todoistCsv()).path, data)
        val full = preview()
        flow.read(temp("Пустой.csv", todoistHeader + "\r\n").path, data)
        val empty = preview()

        /** Внизу окна только кнопки: включённая - залитая, широкое красное место ([Scene.redFill]); выключенная не красная. */
        fun enabled(s: Scene): Boolean =
            (s.image.height - 66 until s.image.height).any { y -> s.spans(y, ink = { s.redFill(it, y) }).any { it.last - it.first >= s.dp(60f) } }

        val on = Scene(560, 440, 1f) { PinTheme(dark = false) { ImportPreviewContent(full, onDone = {}, onImport = {}, onCancel = {}) } }
        val off = Scene(560, 440, 1f) { PinTheme(dark = false) { ImportPreviewContent(empty, onDone = {}, onImport = {}, onCancel = {}) } }
        try {
            assertTrue("есть что добавлять - кнопка включена", enabled(on))
            assertFalse("добавлять нечего - кнопка выключена", enabled(off))
        } finally {
            on.close()
            off.close()
        }

        // Карточка настроек с открытым файлом: на фоне что-то нарисовано.
        var background = Color.Unspecified
        val card = Scene(820, 400, 1f) {
            PinTheme(dark = false) {
                background = MaterialTheme.colorScheme.background
                Column(Modifier.padding(24.dp)) { ImportExportCard(data, store) }
            }
        }
        try {
            assertTrue(
                "карточка не пустая",
                (0 until card.image.height step 2).any { y -> (0 until card.image.width step 2).any { x -> !card.has(x, y, background) } },
            )
        } finally {
            card.close()
        }
    }
}
