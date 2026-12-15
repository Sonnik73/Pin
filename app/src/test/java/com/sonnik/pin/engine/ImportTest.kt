package com.sonnik.pin.engine

import java.time.Clock
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Импорт из других планировщиков: выгрузка проекта Todoist, выгрузка TickTick и календарь `.ics` → нейтральный список
 * ([ImportReport]). Часы остановлены на вторнике 15 декабря 2026, 10:00 по Москве: относительные даты («tomorrow»,
 * «next monday») и повторы без первого дня считаются от них.
 */
class ImportTest {
    private val zone: ZoneId = ZoneId.of("Europe/Moscow")
    private val clock: Clock = Clock.fixed(Instant.parse("2026-12-15T07:00:00Z"), zone)
    private val today: Long = LocalDate.of(2026, 12, 15).toEpochDay()
    private val crlf = "\r\n"

    private fun day(y: Int, m: Int, d: Int): Long = LocalDate.of(y, m, d).toEpochDay()

    private val todoistHeader = "TYPE,CONTENT,DESCRIPTION,PRIORITY,INDENT,AUTHOR,RESPONSIBLE,DATE,DATE_LANG,TIMEZONE,DURATION,DURATION_UNIT,meta,DEADLINE,DEADLINE_LANG,IS_COLLAPSED,LABELS"

    /** Выгрузка проекта Todoist со хитростями: BOM, CRLF, кавычки, точка с запятой и перенос строки в поле, пустые значения. */
    private fun todoistCsv(): String = "\uFEFF" + listOf(
        todoistHeader,
        "task,Купить молоко @дом @продукты,\"Описание со; запятой, кавычками \"\" и\r\nпереносом строки\",2,1,Иван (14781400),,2026-12-20,en,,90,minute,,2026-12-25,en,,",
        "task,Позвонить маме,,4,2,,,tomorrow at 18:00,en,,30,minute,,,,",
        "note,Лучше вечером,,4,2,,,,,,,",
        "task,Каждый день гулять @спорт,,4,1,,,every day,en,,,,,,,,",
        "task,Каждый понедельник,,4,1,,,every monday,en,,,,,,,,",
        "task,Второй понедельник месяца,,4,1,,,every 2nd monday,en,,,,,,,,",
        "section,Работа,,4,1,,,,,,,,,,,",
        "task,Сдать отчёт,,4,1,,,every! 3 days,en,,,,,,,,",
        "task,,Задача без названия не создаётся,4,1,,,,,,,,,,,,",
        "task,Без даты и без всего,,4,1,,,,,,,,,,,,метка1",
        "",
        "task,Пропущенная строка-разделитель,,4,1,,,in 6 days,en,,,,,,,,",
    ).joinToString(crlf)

    @Test
    fun `Todoist — задачи, метки, приоритет, комментарий, секция, повторы и пропуск без названия`() {
        val report = PlannersImport.todoist(todoistCsv(), " Мой проект ", zone, clock)
        assertEquals(ImportSource.TODOIST, report.source)
        assertNull(report.problem)
        assertTrue(report.moments.isEmpty())
        assertEquals(8, report.tasks.size)
        val t = report.tasks

        val milk = t[0]
        assertEquals("Купить молоко", milk.title)
        assertEquals(listOf("дом", "продукты"), milk.tags)
        assertEquals(day(2026, 12, 20), milk.dueDay)
        assertNull("дата без времени — весь день", milk.timeMinutes)
        assertEquals(Priority.HIGH.level, milk.priority)
        assertEquals("Мой проект", milk.listName)
        assertEquals("строка файла — вторая физическая", 2, milk.line)
        assertEquals("Описание со; запятой, кавычками \" и\nпереносом строки\n\nДедлайн: 25 декабря 2026\nПо оценке: 90 мин", milk.body)

        val call = t[1]
        assertEquals("Позвонить маме", call.title)
        assertEquals(day(2026, 12, 16), call.dueDay)
        assertEquals(18 * 60, call.timeMinutes)
        assertEquals("приоритет 4 у Todoist — низший", Priority.LOW.level, call.priority)
        // Комментарий строкой выше — цитатой после остального описания; строка задачи — после переноса в поле выше.
        assertEquals("По оценке: 30 мин\n\n> Лучше вечером", call.body)
        assertEquals(4, call.line)

        assertEquals("Каждый день гулять", t[2].title)
        assertEquals(RepeatRule.Daily, t[2].repeat)
        assertEquals("повтор без первого дня начинается сегодня", today, t[2].dueDay)
        assertEquals(listOf("спорт"), t[2].tags)
        assertEquals(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)), t[3].repeat)
        assertEquals(today, t[3].dueDay)

        // Непереводимый повтор — задача без даты, текст повтора сохранён в описании и отмечен в отчёте.
        assertEquals("Второй понедельник месяца", t[4].title)
        assertNull(t[4].dueDay)
        assertNull(t[4].repeat)
        assertEquals("Повтор: every 2nd monday", t[4].body)
        assertTrue(report.warnings.contains(ImportSkipped(8, ImportReason.UNSUPPORTED, "every 2nd monday")))

        assertEquals(RepeatRule.EveryNDays(3), t[5].repeat)
        assertEquals("секция — тег задач ниже неё", listOf("Работа"), t[5].tags)
        assertEquals(today, t[5].dueDay)

        assertNull(t[6].dueDay)
        assertEquals("метка из столбца LABELS и секция", listOf("метка1", "Работа"), t[6].tags)
        assertEquals(day(2026, 12, 21), t[7].dueDay)
        assertEquals(14, t[7].line)

        assertEquals(listOf(ImportSkipped(11, ImportReason.NO_TITLE)), report.skipped)
        assertEquals(
            listOf("Задач: 8", "Списков: 1", "Пропущено: 1", "- без названия: 1", "Перенесено не всё: 1", "- не перенесено (повтор, исключения дат): 1"),
            report.summary(),
        )
    }

    @Test
    fun `Todoist — даты словами от остановленных часов, с временем и без года`() {
        val dated = listOf(
            "today" to today, "tomorrow" to day(2026, 12, 16), "yesterday" to day(2026, 12, 14), "day after tomorrow" to day(2026, 12, 17),
            "next monday" to day(2026, 12, 21), "monday" to day(2026, 12, 21), "friday" to day(2026, 12, 18),
            "in 6 days" to day(2026, 12, 21), "3 days ago" to day(2026, 12, 12), "in 2 weeks" to day(2026, 12, 29), "in a month" to day(2027, 1, 15),
            "Nov 19" to day(2026, 11, 19), "19 Nov 2027" to day(2027, 11, 19), "Jan 3" to day(2027, 1, 3), "25 Dec" to day(2026, 12, 25),
            "сегодня" to today, "завтра" to day(2026, 12, 16), "послезавтра" to day(2026, 12, 17), "понедельник" to day(2026, 12, 21),
            "через 2 недели" to day(2026, 12, 29), "19 нояб." to day(2026, 11, 19), "3 янв. 2027" to day(2027, 1, 3),
        )
        val timed = listOf(
            Triple("tomorrow at 9am", day(2026, 12, 16), 9 * 60), Triple("today at 12pm", today, 12 * 60),
            Triple("Dec 24 at 8:30pm", day(2026, 12, 24), 20 * 60 + 30), Triple("завтра в 18:00", day(2026, 12, 16), 18 * 60),
            Triple("today 17:00", today, 17 * 60), Triple("2026-12-24 18:00", day(2026, 12, 24), 18 * 60),
            Triple("2026-12-24T15:00:00Z", day(2026, 12, 24), 18 * 60),
        )
        val dates = dated.map { it.first } + timed.map { it.first }
        val rows = dates.mapIndexed { i, date -> "task,Задача ${i + 1},,4,1,,,$date,en,,,,,,,,," }
        val report = PlannersImport.todoist((listOf(todoistHeader) + rows).joinToString(crlf), null, zone, clock)
        assertTrue(report.warnings.toString(), report.warnings.isEmpty())
        dated.forEachIndexed { i, (text, expected) ->
            assertEquals(text, expected, report.tasks[i].dueDay)
            assertNull("$text без времени", report.tasks[i].timeMinutes)
        }
        timed.forEachIndexed { i, (text, expected, minutes) ->
            assertEquals(text, expected, report.tasks[dated.size + i].dueDay)
            assertEquals(text, minutes, report.tasks[dated.size + i].timeMinutes)
        }
    }

    @Test
    fun `Todoist — дата, которую не понять, остаётся в описании и попадает в отчёт, а не теряется`() {
        val csv = listOf(
            todoistHeader,
            "task,Полить кактус,,4,1,,,when it stops raining,en,,,,,,,,,",
            "task,Полить фикус,,4,1,,,25 мая 1899,en,,,,,,,,,",
            "task,31 фев 2027,,4,1,,,31 Feb 2027,en,,,,,,,,,",
        ).joinToString(crlf)
        val report = PlannersImport.todoist(csv, null, zone, clock)
        assertEquals("Полить кактус", report.tasks[0].title)
        assertNull(report.tasks[0].dueDay)
        assertEquals("Дата: when it stops raining", report.tasks[0].body)
        assertNull("год вне предела приложения", report.tasks[1].dueDay)
        assertEquals("Дата: 25 мая 1899", report.tasks[1].body)
        assertNull("31 февраля не бывает", report.tasks[2].dueDay)
        assertEquals(
            listOf(
                ImportSkipped(2, ImportReason.BAD_DATE, "when it stops raining"), ImportSkipped(3, ImportReason.BAD_DATE, "25 мая 1899"),
                ImportSkipped(4, ImportReason.BAD_DATE, "31 Feb 2027"),
            ),
            report.warnings,
        )
        assertEquals(listOf("Задач: 3", "Перенесено не всё: 3", "- дата не понятна — задача без даты: 3"), report.summary())
    }

    @Test
    fun `Todoist — повторы словами на английском и русском`() {
        val rules = listOf(
            "every day" to RepeatRule.Daily, "every! 3 days" to RepeatRule.EveryNDays(3), "every other day" to RepeatRule.EveryNDays(2),
            "every mon, fri" to RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)), "every weekday" to RepeatRule.Weekly(weekdays()),
            "every weekend" to RepeatRule.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)), "every 15" to RepeatRule.Monthly(15),
            "every last day of the month" to RepeatRule.Monthly(null), "every 14 jan" to RepeatRule.Yearly(1, 14),
            "каждый день" to RepeatRule.Daily, "каждые 3 дня" to RepeatRule.EveryNDays(3), "каждый понедельник" to RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)),
            "каждый рабочий день" to RepeatRule.Weekly(weekdays()), "каждые выходные" to RepeatRule.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)),
            "каждый последний день месяца" to RepeatRule.Monthly(null),
        )
        // Выгрузка не хранит первый день повтора: «every month» и «every year» не знают, какого числа, — в Pin не переводятся.
        val lost = listOf("every month", "every year", "every last friday", "every quarter", "каждый месяц", "every 2nd monday")
        // Ячейки в кавычках: фраза бывает с запятой («every mon, fri»).
        val rows = (rules + lost.map { it to null }).map { (text, _) -> "task,\"$text\",,4,1,,,\"$text\",en,,,,,,,,," }
        val report = PlannersImport.todoist((listOf(todoistHeader) + rows).joinToString(crlf), null, zone, clock)
        assertTrue(report.warnings.toString(), report.tasks.take(rules.size).none { it.body.contains("Повтор:") })
        rules.forEachIndexed { i, (text, rule) ->
            assertEquals("$text: ${report.tasks[i].body} ${report.warnings}", rule, report.tasks[i].repeat)
            assertEquals("$text: ряд начинается сегодня", today, report.tasks[i].dueDay)
        }
        lost.forEachIndexed { i, text ->
            assertEquals(text, "Повтор: $text", report.tasks[rules.size + i].body)
            assertNull(text, report.tasks[rules.size + i].repeat)
            assertNull(text, report.tasks[rules.size + i].dueDay)
        }
        assertEquals(lost.size, report.warnings.count { it.reason == ImportReason.UNSUPPORTED })
    }

    private fun weekdays() = setOf(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY)

    @Test
    fun `Todoist — разделитель точка с запятой, вложенность, строка не того типа и не файл Todoist`() {
        val csv = "\uFEFFTYPE;CONTENT;DESCRIPTION;PRIORITY;INDENT;AUTHOR;RESPONSIBLE;DATE;DATE_LANG\r\n" +
            "note;Комментарий к проекту целиком;;4;1;;;;;\r\n" +
            "task;Родитель;;1;1;;;2026-12-20;en\r\n" +
            "task;Подпункт с датой;;4;2;;;2026-12-21;en\r\n" +
            "task;Подпункт без даты;;4;2;;;;\r\n" +
            "task;Ещё подпункт без даты @дело;\"Заметка с \"\"кавычками\"\" и; точкой с запятой\";4;2;;;;\r\n" +
            "mystery;Строка незнакомого типа;;4;1;;;;;\r\n"
        val report = PlannersImport.todoist(csv, null, zone, clock)
        val t = report.tasks
        assertEquals(3, t.size)
        assertEquals("Родитель", t[0].title)
        assertEquals(Priority.HIGH.level, t[0].priority)
        assertEquals("Подзадача без даты и описания — пункт «- [ ]» в описании родителя", "- [ ] Подпункт без даты", t[0].body)
        assertEquals(3, t[0].line)
        // Со своей датой или описанием подзадача остаётся отдельной задачей — иначе её данные потерялись бы.
        assertEquals("Подпункт с датой", t[1].title)
        assertEquals(day(2026, 12, 21), t[1].dueDay)
        assertEquals("Ещё подпункт без даты", t[2].title)
        assertEquals(listOf("дело"), t[2].tags)
        assertEquals("Заметка с \"кавычками\" и; точкой с запятой", t[2].body)
        assertEquals(
            listOf(ImportSkipped(2, ImportReason.UNSUPPORTED, "note"), ImportSkipped(7, ImportReason.UNSUPPORTED, "TYPE=mystery")),
            report.skipped,
        )
        val notFile = PlannersImport.todoist("a,b,c\n1,2,3", null, zone, clock)
        assertTrue(notFile.tasks.isEmpty())
        assertTrue(notFile.problem!!.startsWith("Это не файл Todoist"))
    }

    @Test
    fun `какой это файл — по первым строкам`() {
        assertEquals(ImportSource.TODOIST, PlannersImport.detect(todoistCsv()))
        assertEquals(ImportSource.TICKTICK, PlannersImport.detect(tickTickCsv()))
        assertEquals(ImportSource.TICKTICK, PlannersImport.detect("\uFEFF\"Date: 2026-12-14 21:03 +0000\"\nFolder Name,List Name,Title,Kind,Content\n"))
        assertEquals(ImportSource.ICS, PlannersImport.detect("\uFEFF\r\nBEGIN:VCALENDAR\r\nVERSION:2.0\r\n"))
        assertNull(PlannersImport.detect("a,b,c\n1,2,3\n"))
        assertNull(PlannersImport.detect(""))
    }

    @Test
    fun `байты файла — UTF-8 с BOM и без, UTF-16, кириллица windows-1251, латиница с диакритикой`() {
        assertEquals("Привет", PlannersImport.read(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Привет".toByteArray(Charsets.UTF_8)))
        assertEquals("Привет", PlannersImport.read("Привет".toByteArray(Charsets.UTF_8)))
        assertEquals("Привет", PlannersImport.read(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "Привет".toByteArray(Charsets.UTF_16LE)))
        assertEquals("Привет", PlannersImport.read(byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "Привет".toByteArray(Charsets.UTF_16BE)))
        assertEquals("Привет", PlannersImport.read(byteArrayOf(0xCF.toByte(), 0xF0.toByte(), 0xE8.toByte(), 0xE2.toByte(), 0xE5.toByte(), 0xF2.toByte())))
        assertEquals("Привет, мир", PlannersImport.read("Привет, мир".toByteArray(charset("windows-1251"))))
        assertEquals("Grüße, schön", PlannersImport.read("Grüße, schön".toByteArray(charset("windows-1252"))))
        assertEquals("", PlannersImport.read(ByteArray(0)))
    }

    // ---------- TickTick ----------

    /** Выгрузка TickTick: служебные строки с легендой статусов, все поля в кавычках, перенос строки в поле. */
    private fun tickTickCsv(): String = listOf(
        "\"Date: 2026-12-14 21:03 +0000\"",
        "\"Version: 7.2\"",
        "\"Status:\"",
        "\"0 Normal\"",
        "\"-1 Abandoned\"",
        "\"2 Completed\"",
        "",
        "\"Folder Name\",\"List Name\",\"Title\",\"Kind\",\"Tags\",\"Content\",\"Is Check list\",\"Checklist Total\",\"Checklist Completed\"," +
            "\"Created Time\",\"Completed Time\",\"Is All Day\",\"Is Bucket List\",\"Is Floating\",\"Date Start Time\",\"Date End Time\",\"Date Repeat\"," +
            "\"Reminder\",\"Priority\",\"Status\",\"Assignee\",\"Column\",\"Task Id\",\"Parent Id\",\"Timezone\"",
        "\"Work\",\"Релиз\",\"Сдать отчёт\",\"TASK\",\"работа; срочное\",\"Проверить сборку\nи релиз\",\"FALSE\",\"\",\"\",\"2026-12-01T10:00:00+0300\",\"\",\"FALSE\",\"FALSE\",\"FALSE\"," +
            "\"2026-12-10T09:00:00+0300\",\"2026-12-18T17:00:00+0300\",\"RRULE:FREQ=WEEKLY;BYDAY=MO,WE,FR\",\"\",\"5\",\"0\",\"\",\"\",\"task1\",\"\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Купить цветы маме\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"2026-12-14T10:00:00+0000\",\"\",\"TRUE\",\"FALSE\",\"FALSE\"," +
            "\"2026-12-20T04:00:00+0000\",\"2026-12-20T04:00:00+0000\",\"\",\"\",\"1\",\"0\",\"\",\"\",\"task2\",\"task1\",\"Asia/Tokyo\"",
        "\"\",\"Личное\",\"Старый отчёт\",\"TASK\",\"\",\"Сделано заранее\",\"FALSE\",\"\",\"\",\"2024-12-01T10:00:00+0300\",\"2025-01-14T18:30:00+0300\",\"FALSE\",\"FALSE\",\"FALSE\"," +
            "\"\",\"2025-01-15T10:00:00+0300\",\"\",\"\",\"3\",\"2\",\"\",\"\",\"task3\",\"\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Отменённое дело\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"2024-12-01T10:00:00+0300\",\"2025-01-30T10:00:00+0300\",\"FALSE\",\"FALSE\",\"FALSE\"," +
            "\"\",\"2025-02-01T10:00:00+0300\",\"\",\"\",\"0\",\"-1\",\"\",\"\",\"task4\",\"\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Чек-лист\",\"CHECKLIST\",\"\",\"▪ Первый пункт\n▫ Второй пункт\",\"TRUE\",\"\",\"\",\"2025-03-01T10:00:00+0300\",\"\",\"FALSE\",\"FALSE\",\"FALSE\"," +
            "\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task5\",\"\",\"Europe/Moscow\"",
        "\"\",\"Inbox\",\"Входящая без папки\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task6\",\"\",\"\"",
        "\"Работа\",\"Inbox\",\"Входящая в папке\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task7\",\"\",\"\"",
        "\"\",\"Личное\",\"\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task8\",\"\",\"\"",
        "\"\",\"Личное\",\"Плавающая\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"2026-12-01T00:00:00+0000\",\"\",\"FALSE\",\"FALSE\",\"TRUE\"," +
            "\"\",\"2026-12-20T12:00:00+0000\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task9\",\"\",\"America/New_York\"",
        "\"\",\"Личное\",\"Родитель\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"2026-12-05T10:00:00+0300\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task10\",\"\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Подпункт без даты\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task11\",\"task10\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Подпункт со заметкой\",\"TASK\",\"\",\"Своя заметка\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"\",\"\",\"\",\"0\",\"0\",\"\",\"\",\"task12\",\"task10\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Каждый месяц 20-го\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"2026-12-20T12:00:00+0300\",\"Every month\",\"\",\"0\",\"0\",\"\",\"\",\"task13\",\"\",\"Europe/Moscow\"",
        "\"\",\"Личное\",\"Десять раз\",\"TASK\",\"\",\"\",\"FALSE\",\"\",\"\",\"\",\"\",\"FALSE\",\"FALSE\",\"FALSE\",\"\",\"2026-12-21T09:00:00+0300\",\"RRULE:FREQ=DAILY;COUNT=10\",\"\",\"0\",\"0\",\"\",\"\",\"task14\",\"\",\"Europe/Moscow\"",
    ).joinToString(crlf) + crlf

    @Test
    fun `TickTick — список, теги, пояс задачи, весь день, плавающая дата, статусы по легенде и повторы`() {
        val report = PlannersImport.tickTick(tickTickCsv(), zone, clock)
        assertEquals(ImportSource.TICKTICK, report.source)
        assertNull(report.problem)
        assertEquals(12, report.tasks.size)
        val t = report.tasks

        val release = t[0]
        assertEquals("Сдать отчёт", release.title)
        assertEquals("Релиз", release.listName)
        assertEquals(listOf("работа", "срочное"), release.tags)
        assertEquals("Проверить сборку\nи релиз", release.body)
        assertEquals(day(2026, 12, 18), release.dueDay)
        assertEquals(17 * 60, release.timeMinutes)
        assertEquals(RepeatRule.Weekly(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)), release.repeat)
        assertEquals(Priority.HIGH.level, release.priority)
        assertFalse(release.done)
        assertEquals(Instant.parse("2026-12-01T07:00:00Z").toEpochMilli(), release.createdAt)
        assertEquals("task1", release.sourceId)
        assertEquals(9, release.line)

        val flowers = t[1]
        assertEquals("Купить цветы маме", flowers.title)
        assertEquals("Личное", flowers.listName)
        assertEquals("весь день считается в поясе задачи", day(2026, 12, 20), flowers.dueDay)
        assertNull(flowers.timeMinutes)
        assertEquals(Priority.LOW.level, flowers.priority)
        assertEquals("task2", flowers.sourceId)

        val old = t[2]
        assertEquals("Старый отчёт", old.title)
        assertTrue(old.done)
        assertEquals(Instant.parse("2025-01-14T15:30:00Z").toEpochMilli(), old.completedAt)
        assertEquals(day(2025, 1, 15), old.dueDay)
        assertEquals(10 * 60, old.timeMinutes)
        assertEquals(Priority.NORMAL.level, old.priority)
        assertEquals("Сделано заранее", old.body)

        val abandoned = t[3]
        assertEquals("Отменённое дело", abandoned.title)
        assertTrue(abandoned.abandoned)
        assertFalse("отменённая — не выполненная", abandoned.done)
        assertEquals(Instant.parse("2025-01-30T07:00:00Z").toEpochMilli(), abandoned.completedAt)

        assertEquals("Чек-лист", t[4].title)
        assertEquals(listOf("- [x] Первый пункт", "- [ ] Второй пункт"), t[4].body.split('\n'))
        assertNull(t[4].dueDay)
        assertEquals(14, t[4].line)

        assertNull("Inbox без папки — без списка", t[5].listName)
        assertEquals("Inbox", t[6].listName)

        val floating = t[7]
        assertEquals("Плавающая", floating.title)
        assertEquals("плавающая дата не пересчитывается в пояс устройства", 12 * 60, floating.timeMinutes)
        assertEquals(day(2026, 12, 20), floating.dueDay)

        assertEquals("Родитель", t[8].title)
        assertEquals("Подзадача без даты и описания — пункт в описании родителя", "- [ ] Подпункт без даты", t[8].body)
        assertEquals("Подпункт со заметкой", t[9].title)
        assertEquals("Своя заметка", t[9].body)
        assertNull(t[9].dueDay)

        assertEquals(RepeatRule.Monthly(20), t[10].repeat)
        assertNull("счётчик в правиле Pin не выразить", t[11].repeat)
        assertEquals("Повтор: RRULE:FREQ=DAILY;COUNT=10", t[11].body)
        assertEquals(day(2026, 12, 21), t[11].dueDay)
        assertEquals(9 * 60, t[11].timeMinutes)

        assertEquals(listOf(ImportSkipped(18, ImportReason.NO_TITLE)), report.skipped)
        assertEquals(listOf(ImportSkipped(24, ImportReason.UNSUPPORTED, "RRULE:FREQ=DAILY;COUNT=10")), report.warnings)
        assertEquals(
            listOf("Задач: 12", "Списков: 3", "Пропущено: 1", "- без названия: 1", "Перенесено не всё: 1", "- не перенесено (повтор, исключения дат): 1"),
            report.summary(),
        )
    }

    @Test
    fun `TickTick — старые имена столбцов, разделитель точка с запятой, годовой повтор и незнакомый столбец`() {
        val csv = "\uFEFF\"Folder Name\";\"List Name\";\"Title\";\"New Column\";\"Tags\";\"Content\";\"Is Check list\";\"Start Date\";\"Due Date\";\"Reminder\";" +
            "\"Repeat\";\"Priority\";\"Status\";\"Created Time\";\"Completed Time\";\"Order\";\"Timezone\";\"Is All Day\";\"Is Floating\";\"taskId\";\"parentId\"\r\n" +
            "\"Inbox\";\"Покупки\";\"Хлеб и \"\"булки\"\"\";\"лишнее\";\"\";\"\";\"FALSE\";\"2026-12-18T00:00:00+0000\";\"2026-12-18T00:00:00+0000\";\"TRIGGER:-PT10M\";" +
            "\"FREQ=YEARLY;BYMONTH=5;BYMONTHDAY=9\";\"0\";\"2\";\"2026-12-01T00:00:00+0000\";\"2026-12-18T10:00:00+0000\";\"0\";\"Asia/Tokyo\";\"TRUE\";\"FALSE\";\"old1\";\"\"\r\n" +
            "\"Inbox\";\"Покупки\";\"Молоко\";\"\";\"\";\"\";\"FALSE\";\"\";\"\";\"\";\"\";\"0\";\"1\";\"\";\"2026-12-19T10:00:00+0000\";\"1\";\"Asia/Tokyo\";\"FALSE\";\"FALSE\";\"old2\";\"\"\r\n"
        val report = PlannersImport.tickTick(csv, zone, clock)
        assertNull(report.problem)
        assertEquals(2, report.tasks.size)
        val bread = report.tasks[0]
        assertEquals("Хлеб и \"булки\"", bread.title)
        assertEquals("Покупки", bread.listName)
        assertEquals(day(2026, 12, 18), bread.dueDay)
        assertNull(bread.timeMinutes)
        assertEquals(RepeatRule.Yearly(5, 9), bread.repeat)
        assertFalse("повторяющаяся всегда открыта", bread.done)
        assertNull(bread.completedAt)
        assertEquals("old1", bread.sourceId)
        val milk = report.tasks[1]
        assertEquals("Молоко", milk.title)
        assertTrue("статус 1 без легенды — выполнена", milk.done)
        assertEquals(Instant.parse("2026-12-19T10:00:00Z").toEpochMilli(), milk.completedAt)
        assertEquals("третья строка файла", 3, milk.line)
        assertEquals("old2", milk.sourceId)
        val notFile = PlannersImport.tickTick("a,b,c\n1,2,3", zone, clock)
        assertTrue(notFile.problem!!.startsWith("Это не файл TickTick"))
    }

    // ---------- Календарь ----------

    /** Календарь с хитростями: VTIMEZONE с вложенной зоной, свёрнутая строка, VALARM, параметры, экранирование, VTODO. */
    private fun icsText(calendarZone: Boolean = true): String = listOf(
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "PRODID:-//Example Corp.//CalDAV Client//EN",
        "X-WR-CALNAME:Мой календарь",
        if (calendarZone) "X-WR-TIMEZONE:Europe/Moscow" else "",
        "BEGIN:VTIMEZONE",
        "TZID:Europe/Moscow",
        "BEGIN:DAYLIGHT", "TZOFFSETFROM:+0300", "TZOFFSETTO:+0400", "TZNAME:MSK", "DTSTART:19700329T020000", "RRULE:FREQ=YEARLY;BYMONTH=3;BYDAY=-1SU", "END:DAYLIGHT",
        "END:VTIMEZONE",
        "BEGIN:VEVENT",
        "UID:event-1@example.com",
        "DTSTAMP:20261210T090000Z",
        "SUMMARY:Совещание с очень длинным названием, которое придётс",
        " я свернуть, чтобы проверить развёртку",
        "DTSTART;TZID=Europe/Moscow:20261216T090000",
        "DTEND;TZID=Europe/Moscow:20261216T100000",
        "DESCRIPTION:Подготовить отчёт\\, взять с собой ноутбук\\; и зарядку\\nВторая строка",
        "LOCATION:Переговорка №3\\, 4 этаж",
        "CATEGORIES:Работа,срочно",
        "PRIORITY:1",
        "CREATED:20261201T120000Z",
        "BEGIN:VALARM", "ACTION:DISPLAY", "TRIGGER:-PT30M", "DESCRIPTION:Напоминание, а не описание задачи", "END:VALARM",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:yearly-1@example.com",
        "DTSTART;VALUE=DATE:19900104",
        "DTEND;VALUE=DATE:19900105",
        "RRULE:FREQ=YEARLY",
        "SUMMARY:День рождения Кристины",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:utc-1@example.com",
        "DTSTART:20261217T143000Z",
        "DTEND:20261217T153000Z",
        "SUMMARY:Звонок в UTC",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:allday-1@example.com",
        "DTSTART;VALUE=DATE:20261220",
        "DTEND;VALUE=DATE:20261223",
        "SUMMARY:Выставка",
        "END:VEVENT",
        "BEGIN:VTODO",
        "UID:todo-1@example.com",
        "SUMMARY:Оплатить счёт",
        "DUE;VALUE=DATE:20261221",
        "STATUS:COMPLETED",
        "COMPLETED:20261215T083000Z",
        "CATEGORIES:деньги",
        "END:VTODO",
        "BEGIN:VTODO",
        "UID:todo-2@example.com",
        "SUMMARY:Задача без даты",
        "END:VTODO",
        "BEGIN:VTODO",
        "UID:todo-3@example.com",
        "DTSTART;VALUE=DATE:20261201",
        "DUE;VALUE=DATE:20261201",
        "SUMMARY:Выполненная без времени",
        "STATUS:COMPLETED",
        "END:VTODO",
        "BEGIN:VEVENT",
        "UID:rr-weekly@example.com",
        "DTSTART;TZID=Europe/Moscow:20261215T100000",
        "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=TU",
        "EXDATE;TZID=Europe/Moscow:20261229T100000",
        "SUMMARY:Статус раз в две недели",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:rr-monthly-last@example.com",
        "DTSTART;VALUE=DATE:20260131",
        "RRULE:FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYSETPOS=-1",
        "SUMMARY:Последний день месяца",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:rr-complex@example.com",
        "DTSTART;VALUE=DATE:20260131",
        "RRULE:FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1",
        "SUMMARY:Последний рабочий день",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:yearly-count@example.com",
        "DTSTART;VALUE=DATE:20260509",
        "RRULE:FREQ=YEARLY;COUNT=3",
        "SUMMARY:Конференция три раза",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:cancelled@example.com",
        "DTSTART;VALUE=DATE:20261225",
        "SUMMARY:Отменённое",
        "STATUS:CANCELLED",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:noname@example.com",
        "DTSTART;VALUE=DATE:20261225",
        "SUMMARY:",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:recurrence-id@example.com",
        "RECURRENCE-ID;VALUE=DATE:20261215",
        "DTSTART;VALUE=DATE:20261215",
        "SUMMARY:Изменённый повтор",
        "END:VEVENT",
        "BEGIN:VEVENT",
        "UID:parent-1@example.com",
        "SUMMARY:Родительская задача",
        "DTSTART;VALUE=DATE:20261222",
        "END:VEVENT",
        "BEGIN:VTODO",
        "UID:child-1@example.com",
        "RELATED-TO;RELTYPE=PARENT:parent-1@example.com",
        "SUMMARY:Подзадача без даты",
        "END:VTODO",
        "BEGIN:VJOURNAL",
        "UID:journal-1@example.com",
        "SUMMARY:Запись журнала",
        "END:VJOURNAL",
        "END:VCALENDAR",
    ).joinToString(crlf) + crlf

    @Test
    fun `календарь — события, весь день и несколько дней, UTC по поясу календаря, VTODO, повторы, важные даты и пропуски`() {
        val report = PlannersImport.ics(icsText(), zone, clock)
        assertEquals(ImportSource.ICS, report.source)
        assertNull(report.problem)
        assertEquals(10, report.tasks.size)
        val t = report.tasks

        val meeting = t[0]
        assertEquals("Совещание с очень длинным названием, которое придётся свернуть, чтобы проверить развёртку", meeting.title)
        assertEquals(day(2026, 12, 16), meeting.dueDay)
        assertEquals(9 * 60, meeting.timeMinutes)
        assertEquals("Подготовить отчёт, взять с собой ноутбук; и зарядку\nВторая строка\nМесто: Переговорка №3, 4 этаж", meeting.body)
        assertEquals(listOf("Работа", "срочно"), meeting.tags)
        assertEquals(Priority.HIGH.level, meeting.priority)
        assertEquals("Мой календарь", meeting.listName)
        assertEquals("event-1@example.com", meeting.sourceId)
        assertEquals(Instant.parse("2026-12-01T12:00:00Z").toEpochMilli(), meeting.createdAt)
        assertFalse(meeting.done)
        assertEquals(16, meeting.line)

        // Значение с Z — момент: по часам пояса календаря (X-WR-TIMEZONE), иначе устройства.
        assertEquals(day(2026, 12, 17), t[1].dueDay)
        assertEquals(17 * 60 + 30, t[1].timeMinutes)
        assertEquals("Звонок в UTC", t[1].title)
        assertEquals("без пояса календаря — по часам устройства", 14 * 60 + 30, PlannersImport.ics(icsText(calendarZone = false), ZoneId.of("UTC"), clock).tasks[1].timeMinutes)

        assertEquals(day(2026, 12, 20), t[2].dueDay)
        assertNull("VALUE=DATE — без времени", t[2].timeMinutes)
        assertEquals("Длящееся событие — на первом дне, последний день — в описании", "По: 22 декабря 2026", t[2].body)

        val paid = t[3]
        assertEquals("Оплатить счёт", paid.title)
        assertEquals(day(2026, 12, 21), paid.dueDay)
        assertNull(paid.timeMinutes)
        assertTrue(paid.done)
        assertEquals(Instant.parse("2026-12-15T08:30:00Z").toEpochMilli(), paid.completedAt)
        assertEquals(listOf("деньги"), paid.tags)

        assertEquals("Задача без даты", t[4].title)
        assertNull(t[4].dueDay)
        assertFalse(t[4].done)
        assertTrue("STATUS:COMPLETED без времени", t[5].done)
        assertNull(t[5].completedAt)
        assertEquals(day(2026, 12, 1), t[5].dueDay)

        // «Каждые две недели по вторникам» с началом во вторник — это каждые 14 дней.
        assertEquals(RepeatRule.EveryNDays(14), t[6].repeat)
        assertEquals(RepeatRule.Monthly(null), t[7].repeat)
        assertNull(t[8].repeat)
        assertEquals("Повтор: FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1", t[8].body)
        assertEquals(day(2026, 12, 22), t[9].dueDay)
        assertEquals("Подзадача RELATED-TO без даты и описания — пункт в описании родителя", "- [ ] Подзадача без даты", t[9].body)

        assertEquals(2, report.moments.size)
        assertEquals(ImportedMoment("День рождения Кристины", day(1990, 1, 4), "", 34, "yearly-1@example.com"), report.moments[0])
        assertEquals("Конференция три раза", report.moments[1].title)
        assertEquals(day(2026, 5, 9), report.moments[1].day)
        assertEquals("Счётчик у важной даты теряется — текст правила остаётся для справки", "Повтор: FREQ=YEARLY;COUNT=3", report.moments[1].body)

        assertEquals(
            listOf(
                ImportReason.UNSUPPORTED to "STATUS:CANCELLED", ImportReason.NO_TITLE to "", ImportReason.UNSUPPORTED to "RECURRENCE-ID",
                ImportReason.UNSUPPORTED to "VJOURNAL",
            ),
            report.skipped.map { it.reason to it.detail },
        )
        assertEquals(
            listOf(ImportReason.UNSUPPORTED to "EXDATE", ImportReason.UNSUPPORTED to "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR;BYSETPOS=-1"),
            report.warnings.map { it.reason to it.detail },
        )
        assertEquals(
            listOf(
                "Задач: 10", "Списков: 1", "Важных дат: 2", "Пропущено: 4", "- без названия: 1", "- не поддерживается: 3",
                "Перенесено не всё: 2", "- не перенесено (повтор, исключения дат): 2",
            ),
            report.summary(),
        )
    }

    @Test
    fun `календарь — без имени календаря список берётся из имени файла, LF вместо CRLF читается, не календарь — проблема`() {
        val lf = "BEGIN:VCALENDAR\nX-WR-CALNAME:Работа\nBEGIN:VEVENT\nUID:x@y\nDTSTART:20261218T090000\nSUMMARY:Плавающее время\nEND:VEVENT\nEND:VCALENDAR\n"
        val report = PlannersImport.ics(lf, zone, clock, listName = " Мой файл ")
        assertEquals("Работа", report.tasks.single().listName)
        assertEquals(day(2026, 12, 18), report.tasks.single().dueDay)
        assertEquals(9 * 60, report.tasks.single().timeMinutes)
        assertEquals(" Мой файл ".trim(), PlannersImport.ics(lf.replace("X-WR-CALNAME:Работа\n", ""), zone, clock, listName = " Мой файл ").tasks.single().listName)
        assertNull(PlannersImport.ics(lf.replace("X-WR-CALNAME:Работа\n", ""), zone, clock).tasks.single().listName)
        assertEquals("Это не календарный файл: нет строки BEGIN:VCALENDAR", PlannersImport.ics("hello", zone, clock).problem)
        assertEquals(ImportSource.ICS, PlannersImport.detect("\r\n" + lf))
    }

    @Test
    fun `календарь — правило повтора переводится, только если Pin умеет его целиком`() {
        val rules = listOf(
            "FREQ=DAILY" to RepeatRule.Daily, "FREQ=DAILY;INTERVAL=3" to RepeatRule.EveryNDays(3),
            "FREQ=WEEKLY;BYDAY=TU,TH" to RepeatRule.Weekly(setOf(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)),
            "FREQ=WEEKLY" to RepeatRule.Weekly(setOf(DayOfWeek.TUESDAY)), "FREQ=WEEKLY;BYDAY=MO;WKST=MO" to RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)),
            "FREQ=MONTHLY" to RepeatRule.Monthly(15), "FREQ=MONTHLY;BYMONTHDAY=31" to RepeatRule.Monthly(31), "FREQ=MONTHLY;BYMONTHDAY=-1" to RepeatRule.Monthly(null),
            "FREQ=MONTHLY;BYDAY=MO,TU,WE,TH,FR,SA,SU;BYSETPOS=-1" to RepeatRule.Monthly(null),
        )
        // Счётчик, конец ряда, порядковые дни и недели с интервалом Pin не умеет.
        val lost = listOf(
            "FREQ=DAILY;COUNT=10", "FREQ=DAILY;UNTIL=20270101T000000Z", "FREQ=MONTHLY;BYDAY=2TU", "FREQ=MONTHLY;INTERVAL=2",
            "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO", "FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,WE", "FREQ=HOURLY;INTERVAL=3",
        )
        val lines = (rules.map { (r, _) -> "BEGIN:VEVENT\r\nUID:$r\r\nDTSTART:20261215T090000\r\nRRULE:$r\r\nSUMMARY:$r\r\nEND:VEVENT\r\n" } +
            lost.map { r -> "BEGIN:VEVENT\r\nUID:$r\r\nDTSTART:20261215T090000\r\nRRULE:$r\r\nSUMMARY:$r\r\nEND:VEVENT\r\n" } +
            // Годовое правило, которое Pin не переводит, — всё равно важная дата: годовщину помнят и без правила.
            listOf("BEGIN:VEVENT\r\nUID:yearly\r\nDTSTART;VALUE=DATE:20260525\r\nRRULE:FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO\r\nSUMMARY:Последний понедельник мая\r\nEND:VEVENT\r\n"))
        val calendar = "BEGIN:VCALENDAR\r\n" + lines.joinToString("") + "END:VCALENDAR\r\n"
        val report = PlannersImport.ics(calendar, zone, clock)
        assertEquals(rules.size + lost.size, report.tasks.size)
        assertEquals(1, report.moments.size)
        assertEquals("Последний понедельник мая", report.moments.single().title)
        assertEquals(day(2026, 5, 25), report.moments.single().day)
        assertEquals("Повтор: FREQ=YEARLY;BYWEEKNO=20;BYDAY=MO", report.moments.single().body)
        // 15 декабря 2026 — вторник: «каждую неделю» без дней недели идёт по вторникам.
        rules.forEachIndexed { i, (rule, expected) -> assertEquals(rule, expected, report.tasks[i].repeat) }
        lost.forEachIndexed { i, rule ->
            assertNull(rule, report.tasks[rules.size + i].repeat)
            assertEquals("Повтор: $rule", report.tasks[rules.size + i].body)
            assertEquals(day(2026, 12, 15), report.tasks[rules.size + i].dueDay)
        }
        assertEquals(lost.size, report.warnings.count { it.reason == ImportReason.UNSUPPORTED })
    }

    // ---------- Лимиты ----------

    @Test
    fun `десять тысяч строк разбираются быстро, а не вешают программу`() {
        val csv = buildString {
            append(todoistHeader)
            repeat(10_000) { append(crlf).append("task,Задача ").append(it).append(",,4,1,,,2026-12-20,en,,,,,,,,,") }
        }
        val started = System.nanoTime()
        val report = PlannersImport.todoist(csv.toString(), null, zone, clock)
        val ms = (System.nanoTime() - started) / 1_000_000
        println("10 000 строк Todoist разобраны за $ms мс")
        assertEquals(10_000, report.tasks.size)
        assertEquals("Задача 9999", report.tasks.last().title)
        assertEquals(day(2026, 12, 20), report.tasks.last().dueDay)
        // Мягкий предел: на загруженной машине сборки время плавает, но не на порядки.
        assertTrue("медленно: $ms мс", ms < 5_000)
    }

    @Test
    fun `строка в мегабайт не роняет разбор, длинные поля обрезаются и отмечаются в отчёте`() {
        val huge = "x".repeat(1024 * 1024)
        val quoted = "x".repeat(PlannersImport.MAX_QUOTE_CHARS) + "…"
        val csv = listOf(
            todoistHeader,
            "task,Название,,4,1,,,$huge,en,,,,,,,,,",
            "task,$huge,,4,1,,,,,,,,,,,,",
            huge,
            "task,После огромной строки,,4,1,,,,,,,,,,,,",
        ).joinToString("\n")
        val report = PlannersImport.todoist(csv, null, zone, clock)
        val t = report.tasks
        assertEquals(3, t.size)
        assertEquals("Название", t[0].title)
        assertNull(t[0].dueDay)
        assertEquals("Непонятная дата приводится в описании коротко", "Дата: $quoted", t[0].body)
        assertEquals(PlannersImport.MAX_TITLE_CHARS, t[1].title.length)
        assertEquals("После огромной строки", t[2].title)
        assertEquals(
            listOf(ImportSkipped(2, ImportReason.BAD_DATE, quoted), ImportSkipped(3, ImportReason.LIMIT, "CONTENT")),
            report.warnings,
        )
        val stray = report.skipped.single()
        assertEquals(listOf(ImportReason.UNSUPPORTED), report.skipped.map { it.reason })
        assertEquals(4, stray.line)
        assertTrue("тоже коротко: ${stray.detail.length}", stray.detail.startsWith("TYPE=xxxx") && stray.detail.length == PlannersImport.MAX_QUOTE_CHARS + 1)
    }

    @Test
    fun `файл больше предела читается с начала, и это сказано в отчёте`() {
        val big = todoistHeader + crlf + "task,Первая,,4,1,,,\r\n" + "x".repeat(PlannersImport.MAX_FILE_CHARS)
        val report = PlannersImport.todoist(big, null, zone, clock)
        assertEquals("Файл больше 8 МБ — прочитано начало", report.problem)
        assertEquals("Первая", report.tasks.single().title)
        assertEquals("Файл больше 8 МБ — прочитано начало", report.summary().first())

        val rows = buildString {
            append(todoistHeader)
            repeat(PlannersImport.MAX_ROWS + 5) { append(crlf).append("task,Задача ").append(it) }
        }
        val cut = PlannersImport.todoist(rows.toString(), null, zone, clock)
        assertEquals("В файле больше 50000 строк — прочитано начало", cut.problem)
        assertEquals(PlannersImport.MAX_ROWS - 1, cut.tasks.size)
    }

    @Test
    fun `календарь — строк больше предела и строка длиннее предела читаются с начала без сбоя`() {
        val many = "BEGIN:VCALENDAR\r\n" + (1..(Ics.MAX_LINES + 10)).joinToString("") { "COMMENT:line $it\r\n" } + "END:VCALENDAR\r\n"
        assertEquals("В файле больше 400000 строк — прочитано начало", PlannersImport.ics(many, zone, clock).problem)
        val long = "BEGIN:VCALENDAR\r\nBEGIN:VEVENT\r\nUID:long\r\nSUMMARY:" + "y".repeat(1024 * 1024) + "\r\nDTSTART;VALUE=DATE:20261220\r\nEND:VEVENT\r\nEND:VCALENDAR\r\n"
        val report = PlannersImport.ics(long, zone, clock)
        assertNull(report.problem)
        assertEquals(1, report.tasks.size)
        assertEquals(PlannersImport.MAX_TITLE_CHARS, report.tasks[0].title.length)
        assertEquals(day(2026, 12, 20), report.tasks[0].dueDay)
        // Строка отчёта — начало компонента: строки полей внутри него не считаются.
        assertEquals(listOf(ImportSkipped(2, ImportReason.LIMIT, "SUMMARY")), report.warnings)
    }

    @Test
    fun `некрытая кавычка не глотает файл — строки до неё читаются, а последняя отмечается`() {
        val csv = listOf(todoistHeader, "task,Первая,,4,1,,,", "task,Вторая,\"Не закрыта кавычка").joinToString(crlf)
        val report = PlannersImport.todoist(csv, null, zone, clock)
        assertEquals("Первая", report.tasks.single().title)
        assertEquals("В файле не закрыта кавычка — последняя строка не прочитана", report.problem)
    }

    /** Словарь русских слов даты не зависит от языка интерфейса: при английском «завтра» в чужом файле всё равно дата. */
    @Test
    fun `русские слова даты узнаются и при английском интерфейсе`() {
        val was = Strings.lang
        try {
            Strings.setLang(Lang.EN)
            val words = PlannersImport.dayWords()
            assertEquals(1L, words["завтра"])
            assertEquals(0L, words["сегодня"])
            assertEquals(-1L, words["вчера"])
            assertEquals(2L, words["послезавтра"])
        } finally {
            Strings.setLang(was)
        }
    }
}
