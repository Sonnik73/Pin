package com.sonnik.pin.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.ImportEdits
import com.sonnik.pin.data.ImportTotals
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.PlannersImport
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Импорт из Todoist, TickTick и календаря и экспорт календаря на телефоне: класс состояния без окна ([ImportFlow]) и
 * запись в базу ([PinRepository.importPlanners]). Часы остановлены на вторнике 15 декабря 2026, 12:00 по Москве —
 * от них считаются «завтра» в выгрузке и сегодняшний день.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ImportUiTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private var now = LocalDateTime.of(2026, 12, 15, 12, 0)
    private lateinit var db: PinDatabase
    private lateinit var repo: PinRepository
    private lateinit var flow: ImportFlow
    private val today: Long = LocalDate.of(2026, 12, 15).toEpochDay()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        repo = PinRepository(db) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
        flow = ImportFlow(repo)
    }

    @After
    fun tearDown() = db.close()

    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).toEpochDay()

    private fun preview(): ImportState.Preview = flow.state.value as ImportState.Preview

    private fun problem(): ImportState.Problem = flow.state.value as ImportState.Problem

    private val todoistHeader = "TYPE,CONTENT,DESCRIPTION,PRIORITY,INDENT,AUTHOR,RESPONSIBLE,DATE,DATE_LANG,TIMEZONE,DURATION,DURATION_UNIT,meta,DEADLINE,DEADLINE_LANG,IS_COLLAPSED,LABELS"

    /** Выгрузка проекта Todoist: с днём, с датой словами и временем, с повтором, просроченная, без даты и строка без названия. */
    private fun todoistCsv(): String = listOf(
        todoistHeader,
        "task,Купить молоко @дом @продукты,,2,1,,,2026-12-20,en,,,,,,,,,",
        "task,Позвонить маме,,4,1,,,tomorrow at 18:00,en,,,,,,,,,",
        "task,Каждый день гулять @спорт,,4,1,,,every day,en,,,,,,,,,",
        "task,Просроченная,,4,1,,,2026-12-10,en,,,,,,,,,",
        "task,,Задача без названия не создаётся,4,1,,,,,,,,,,,,",
        "task,Без даты,,4,1,,,,,,,,,,,,",
    ).joinToString("\r\n")

    private val tickHeader = "\"Folder Name\",\"List Name\",\"Title\",\"Kind\",\"Tags\",\"Content\",\"Is Check list\",\"Checklist Total\",\"Checklist Completed\"," +
        "\"Created Time\",\"Completed Time\",\"Is All Day\",\"Is Bucket List\",\"Is Floating\",\"Date Start Time\",\"Date End Time\",\"Date Repeat\"," +
        "\"Reminder\",\"Priority\",\"Status\",\"Assignee\",\"Column\",\"Task Id\",\"Parent Id\",\"Timezone\""

    /** Строка выгрузки TickTick — 25 полей в кавычках, как в шапке. */
    private fun tickRow(list: String, title: String, status: String, id: String, start: String = "", end: String = "", completed: String = ""): String =
        listOf("", list, title, "TASK", "", "", "FALSE", "", "", "2026-12-01T10:00:00+0300", completed, "FALSE", "FALSE", "FALSE", start, end, "", "", "0", status, "", "", id, "", "Europe/Moscow")
            .joinToString(",") { "\"$it\"" }

    /** Выгрузка TickTick: открытая, выполненная и отменённая задачи — статус читается по легенде над шапкой. */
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
            for (i in 0 until len) b[off + i] = text[at++ % text.size]
            served += len
            return len
        }
    }

    /** Поток, который падает на первом же чтении — как провайдер без доступа или файл, исчезнувший между выбором и чтением. */
    private class BrokenStream(private val e: Exception) : InputStream() {
        override fun read(): Int = throw e
    }

    /** Поток, который не отдаёт ни байта, пока его не отпустят, — файл читается (из облака), а пользователь уже закрыл окно. */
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

    // ---------- Предпросмотр ----------

    @Test
    fun `Todoist CSV — предпросмотр с заголовком, именем файла, отчётом и пробой, а база не тронута`() = runBlocking {
        flow.read("Мой проект.csv") { todoistCsv().byteInputStream() }
        val p = preview()
        assertEquals("Импорт из Todoist", p.title)
        assertEquals("Мой проект.csv", p.fileName)
        assertTrue("закрытые переносят по умолчанию", p.includeDone)
        assertEquals(listOf("Задач: 5", "Списков: 1", "Пропущено: 1", "- без названия: 1"), p.lines)
        assertEquals(ImportTotals(tasks = 5, lists = 1), p.totals)
        assertEquals("Будет добавлено: Задач: 5 · Списков: 1", p.verdict)
        assertTrue(p.canImport)
        assertEquals("проба ничего не записывает", 0, repo.allEntries().size)
        assertTrue(repo.lists.first().isEmpty())
        assertEquals(0L, repo.settings().lastChangedAt)
    }

    @Test
    fun `файл без единой записи — окно открывается с пустым отчётом, а импортировать нечего`() = runBlocking {
        flow.read("Пустой.csv") { (todoistHeader + "\r\n").byteInputStream() }
        val p = preview()
        assertEquals(listOf("Задач: 0"), p.lines)
        assertFalse(p.canImport)
        assertEquals("Добавлять нечего: всё из этого файла уже есть.", p.verdict)
    }

    @Test
    fun `слишком большой файл разбирается с начала — окно открывается, а первая строка отчёта предупреждает`() = runBlocking {
        // Больше 8 млн знаков (предел текста в ядре), но меньше 64 МБ: читается целиком, а разбирается только начало.
        val big = buildString {
            append(todoistHeader)
            var i = 0
            while (length <= PlannersImport.MAX_FILE_CHARS) append("\r\ntask,Задача ").append(i++).append(",,4,1,,,2026-12-20,en,,,,,,,,,")
        }
        flow.read("big.csv") { big.toString().byteInputStream() }
        val p = preview()
        assertEquals("Файл больше 8 МБ — прочитано начало", p.lines.first())
        assertEquals("Задач: ${PlannersImport.MAX_ROWS - 1}", p.lines[1])
        assertEquals(PlannersImport.MAX_ROWS - 1, p.totals.tasks)
        assertTrue(p.canImport)
    }

    // ---------- Переключатель «Переносить выполненные и отменённые» ----------

    @Test
    fun `переключатель меняет пробу, а импорт следует ему — закрытые не переносятся, пока их не включат`() = runBlocking {
        flow.read("ticktick.csv") { tickTickCsv(openRow, doneRow, abandonedRow).byteInputStream() }
        assertEquals(ImportTotals(tasks = 3, lists = 2), preview().totals)
        assertEquals("Будет добавлено: Задач: 3 · Списков: 2", preview().verdict)

        flow.withDone(false)
        val off = preview()
        assertFalse(off.includeDone)
        assertEquals(ImportTotals(tasks = 1, lists = 1, closedSkipped = 2), off.totals)
        assertEquals("Будет добавлено: Задач: 1 · Списков: 1 · Закрытые не перенесены: 2", off.verdict)
        assertTrue("отчёт о прочитанном не зависит от переключателя", off.lines.contains("Задач: 3"))

        flow.withDone(true)
        assertEquals(ImportTotals(tasks = 3, lists = 2), preview().totals)

        var changed = 0
        repo.onChanged = { changed++ }
        flow.withDone(false)
        flow.apply()
        val done = flow.state.value as ImportState.Done
        assertEquals(ImportTotals(tasks = 1, lists = 1, closedSkipped = 2), done.totals)
        assertEquals(setOf("Сдать отчёт"), repo.allEntries().map { it.title }.toSet())
        assertTrue(db.journal().all().isEmpty())
        assertEquals("об изменении сказано один раз", 1, changed)
        assertEquals(now.atZone(zone).toInstant().toEpochMilli(), repo.settings().lastChangedAt)

        // Включённый перенос довносит остальное, а уже занесённое узнаёт: «уже было».
        flow.dismiss()
        assertEquals(ImportState.Idle, flow.state.value)
        flow.read("ticktick.csv") { tickTickCsv(openRow, doneRow, abandonedRow).byteInputStream() }
        assertEquals(ImportTotals(tasks = 2, lists = 1, already = 1), preview().totals)
        flow.apply()
        val entries = repo.allEntries().associateBy { it.title }
        assertEquals(TaskStatus.DONE.name, entries.getValue("Старый отчёт").status)
        assertEquals(TaskStatus.FAILED.name, entries.getValue("Отменённое дело").status)
        assertEquals(setOf(JournalEvent.DONE, JournalEvent.FAILED), db.journal().all().map { it.event }.toSet())
    }

    @Test
    fun `файл из одних закрытых задач с выключенным переносом — нечего перенести, и это сказано`() = runBlocking {
        flow.read("ticktick.csv") { tickTickCsv(doneRow, abandonedRow).byteInputStream() }
        assertTrue(preview().canImport)
        flow.withDone(false)
        val p = preview()
        assertFalse(p.canImport)
        assertEquals(ImportTotals(closedSkipped = 2), p.totals)
        assertEquals("С выключенным переносом закрытых задач переносить нечего.", p.verdict)
    }

    // ---------- Запись ----------

    @Test
    fun `«Импортировать» кладёт задачи, списки и ключи источника в базу, а просроченные переносит на сегодня`() = runBlocking {
        flow.read("Мой проект.csv") { todoistCsv().byteInputStream() }
        flow.apply()
        val done = flow.state.value as ImportState.Done
        assertEquals(ImportTotals(tasks = 5, lists = 1), done.totals)
        assertEquals("Импортировано. Задач: 5 · Списков: 1", tr("Импортировано. {0}", done.totals.summary()))

        val entries = repo.allEntries().associateBy { it.title }
        assertEquals(setOf("Купить молоко", "Позвонить маме", "Каждый день гулять", "Просроченная", "Без даты"), entries.keys)
        val list = repo.lists.first().single()
        assertEquals("Мой проект", list.name)
        assertTrue(entries.values.all { it.listId == list.id })
        val milk = entries.getValue("Купить молоко")
        assertEquals(day(2026, 12, 20), milk.dueDay)
        assertEquals("дом,продукты", milk.tags)
        assertEquals(Priority.HIGH.level, milk.priority)
        assertTrue(ImportEdits.sourceKeyOf(milk.extra)!!.startsWith("todoist:"))
        assertEquals(day(2026, 12, 16), entries.getValue("Позвонить маме").dueDay)
        assertEquals(18 * 60, entries.getValue("Позвонить маме").timeMinutes)
        assertEquals(EntryType.RECURRING.name, entries.getValue("Каждый день гулять").type)
        assertNull(entries.getValue("Без даты").dueDay)
        assertEquals(now.atZone(zone).toInstant().toEpochMilli(), repo.settings().lastChangedAt)

        // Открытая задача с прошедшим днём — на сегодня тем же расчётом, что и ночной перенос, иначе её нет в «Сегодня».
        val overdue = entries.getValue("Просроченная")
        assertEquals(today, overdue.dueDay)
        assertEquals(day(2026, 12, 10), overdue.originalDay)
        assertEquals(5, overdue.rollovers)
        assertEquals(
            listOf(day(2026, 12, 10), day(2026, 12, 11), day(2026, 12, 12), day(2026, 12, 13), day(2026, 12, 14)),
            db.journal().all().filter { it.event == JournalEvent.ROLLED && it.entryId == overdue.id }.map { it.day },
        )
    }

    @Test
    fun `повторный импорт того же файла — «уже было», добавить нечего, база не меняется`() = runBlocking {
        flow.read("Мой проект.csv") { todoistCsv().byteInputStream() }
        flow.apply()
        flow.dismiss()
        val before = repo.allEntries()

        flow.read("Мой проект.csv") { todoistCsv().byteInputStream() }
        val p = preview()
        assertEquals(ImportTotals(already = 5), p.totals)
        assertFalse(p.canImport)
        assertEquals("Добавлять нечего: всё из этого файла уже есть.", p.verdict)
        assertEquals("отчёт о файле тот же", listOf("Задач: 5", "Списков: 1", "Пропущено: 1", "- без названия: 1"), p.lines)

        // Кнопка выключена, но и вызов ничего не заносит.
        flow.apply()
        assertEquals(ImportTotals(already = 5), (flow.state.value as ImportState.Done).totals)
        assertEquals(before, repo.allEntries())
        assertEquals(1, repo.lists.first().size)
    }

    @Test
    fun `TickTick и календарь ics узнаются — календарю без своего имени список даёт имя файла`() = runBlocking {
        flow.read("ticktick.csv") { tickTickCsv(openRow).byteInputStream() }
        assertEquals("Импорт из TickTick", preview().title)
        flow.dismiss()

        flow.read("Работа.ics") { icsText().byteInputStream() }
        val p = preview()
        assertEquals("Импорт из календаря", p.title)
        assertEquals(listOf("Задач: 2", "Списков: 1", "Важных дат: 1"), p.lines)
        assertEquals(ImportTotals(tasks = 2, moments = 1, lists = 1), p.totals)
        assertEquals("Будет добавлено: Задач: 2 · Важных дат: 1 · Списков: 1", p.verdict)
        flow.apply()
        assertEquals("Работа", repo.lists.first().single().name)
        val entries = repo.allEntries().associateBy { it.title }
        assertEquals(EntryType.MOMENT.name, entries.getValue("День рождения").type)
        assertEquals(day(1990, 1, 4), entries.getValue("День рождения").momentDay)
        assertEquals(day(2026, 12, 16), entries.getValue("Совещание").dueDay)
        assertEquals(9 * 60, entries.getValue("Совещание").timeMinutes)
        assertEquals(day(2026, 12, 20), entries.getValue("Выставка").dueDay)
    }

    // ---------- Файл не читается или не узнан ----------

    @Test
    fun `неизвестный формат — текст проблемы вместо окна, ничего не записано`() = runBlocking {
        flow.read("заметки.txt") { "Привет\nмир\n".byteInputStream() }
        assertEquals("Pin не понял формат файла. Нужна выгрузка Todoist (.csv), TickTick (.csv) или календарь (.ics).", problem().text)
        assertTrue(repo.allEntries().isEmpty())
        assertTrue(repo.lists.first().isEmpty())
    }

    @Test
    fun `файл не открылся или не читается — причина словами, а не текстом исключения`() = runBlocking {
        flow.read("x.csv") { null }
        assertEquals("Не удалось прочитать файл: не удалось открыть файл", problem().text)
        flow.read("x.csv") { BrokenStream(java.io.FileNotFoundException("content://x: no document")) }
        assertEquals("Не удалось прочитать файл: файл не найден", problem().text)
        flow.read("x.csv") { BrokenStream(IOException("read failed: EIO")) }
        assertEquals("Не удалось прочитать файл: файл не читается", problem().text)
        flow.read("x.csv") { BrokenStream(SecurityException("Permission Denial: opening content://x")) }
        assertEquals("Не удалось прочитать файл: нет доступа к файлу", problem().text)
        flow.read("x.csv") { BrokenStream(IllegalStateException("что-то сломалось")) }
        assertEquals("Не удалось прочитать файл: не удалось открыть файл", problem().text)
    }

    @Test
    fun `окно закрыли, пока файл читался, — опоздавший предпросмотр не всплывает`() = runBlocking {
        val gate = CountDownLatch(1)
        val job = launch(Dispatchers.IO) { flow.read("Мой проект.csv") { GatedStream(todoistCsv().toByteArray(), gate) } }
        assertTrue(flow.state.first { it is ImportState.Reading } is ImportState.Reading)
        flow.dismiss()
        gate.countDown()
        job.join()
        assertEquals(ImportState.Idle, flow.state.value)
        assertTrue("прочитанное после отмены не записывается", repo.allEntries().isEmpty())
    }

    // ---------- Предел файла ----------

    @Test
    fun `файл больше предела не читается целиком — чтение останавливается на пределе`() {
        val stream = EndlessStream((todoistHeader + "\r\n").toByteArray())
        val bytes = readBounded(stream)
        assertEquals(PlannersImport.MAX_FILE_BYTES + 1L, bytes.size.toLong())
        assertEquals("у потока спросили предел и ещё один байт — по нему видно, что файл больше", PlannersImport.MAX_FILE_BYTES + 1L, stream.served)
        val head = todoistHeader.toByteArray().size
        assertEquals(todoistHeader, String(bytes, 0, head, Charsets.UTF_8))

        // Меньше предела — читается до конца и не байтом больше.
        val csv = todoistCsv().toByteArray()
        assertArrayEquals(csv, readBounded(csv.inputStream(), limit = csv.size + 10L))
        val cut = EndlessStream(csv)
        val part = readBounded(cut, limit = 300L)
        assertEquals(301L, cut.served)
        assertArrayEquals(csv.copyOf(301), part)
    }

    // ---------- Экспорт календаря ----------

    @Test
    fun `экспорт пишет файл, который перечитывается своим же разборщиком — названия и даты совпали`() = runBlocking {
        val report = repo.create(TaskDraft("Сдать отчёт", day = day(2026, 12, 20), timeMinutes = 9 * 60, priority = Priority.HIGH))
        val bread = repo.create(TaskDraft("Купить хлеб", day = day(2026, 12, 16)))
        val closed = repo.create(TaskDraft("Закрытая задача", day = day(2026, 12, 14)))
        repo.setDone(closed, true)
        val gone = repo.create(TaskDraft("Удалённая", day = day(2026, 12, 21)))
        repo.delete(gone)
        // План событием не становится — в календаре ему нет места.
        repo.savePlan(null, "Съездить в Казань", "", PlanScope.Someday, emptyList())
        repo.savePerson(null, "Кристина", Relation.FAMILY.name, "", RecordEdits.Birthday(1, 4, 1990), emptyList())
        repo.saveMoment(null, "Отпуск", "берём палатку", day(2027, 6, 1), day(2027, 6, 14), emptyList(), remind = Moments.Remind(Moments.Every.YEAR))

        val dir: File = Files.createTempDirectory("pin-ics").toFile()
        try {
            val file = File(dir, "pin.ics")
            val events = file.outputStream().use { flow.export(it) }
            val text = file.readText(Charsets.UTF_8)
            // Три задачи (выполненная — пока не прошло 30 дней), день рождения и важная дата; удалённая и план — нет.
            assertEquals(5, events)
            assertEquals("число событий — по самому файлу", events, countEvents(text))
            assertEquals("BEGIN:VCALENDAR", text.lineSequence().first())

            val back = PlannersImport.ics(text, zone, repo.dayClock())
            assertNull(back.problem)
            assertTrue(back.skipped.toString(), back.skipped.isEmpty())
            assertTrue(back.warnings.toString(), back.warnings.isEmpty())
            val tasks = back.tasks.associateBy { it.sourceId!! }
            assertEquals(setOf("$report@pin", "$bread@pin", "$closed@pin"), tasks.keys)
            val done = tasks.getValue("$report@pin")
            assertEquals("Сдать отчёт", done.title)
            assertEquals(day(2026, 12, 20), done.dueDay)
            assertEquals("время — момент в UTC из пояса устройства, читается обратно в него же", 9 * 60, done.timeMinutes)
            assertEquals(Priority.HIGH.level, done.priority)
            assertEquals("Купить хлеб", tasks.getValue("$bread@pin").title)
            assertEquals(day(2026, 12, 16), tasks.getValue("$bread@pin").dueDay)
            assertNull(tasks.getValue("$bread@pin").timeMinutes)
            assertTrue("выполненная остаётся выполненной", tasks.getValue("$closed@pin").done)
            assertEquals(day(2026, 12, 14), tasks.getValue("$closed@pin").dueDay)
            assertEquals(listOf("Поздравить: Кристина", "Отпуск"), back.moments.map { it.title })
            assertEquals(day(2027, 1, 4), back.moments[0].day)
            assertEquals(day(2027, 6, 1), back.moments[1].day)
            assertEquals("Календарь сохранён: событий: 5", tr("Календарь сохранён: событий: {0}", events))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Файл у предела не влез в кучу маленького телефона — сообщением, а не падением приложения. Нехватку памяти изображает сам поток. */
    @Test
    fun `не хватило памяти на файл — сообщением, а не падением`() = runBlocking {
        flow.read("большой.csv") { throw OutOfMemoryError("изображённая нехватка памяти") }
        assertEquals("Файл слишком большой для этого телефона.", problem().text)
    }
}
