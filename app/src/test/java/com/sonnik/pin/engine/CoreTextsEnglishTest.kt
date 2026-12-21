package com.sonnik.pin.engine

import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.Printout
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskEdits
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: «Поделиться», имя файла людей, имя в упоминаниях, размер файла обновления, заголовок списка,
 * лист печати и лимиты вложений (общие правила `data/`, идут и в Windows-модуль). После каждого теста язык возвращается
 * прежний. Русские строки проверяют `ShareTextTest`, `PeopleFileTest`, `PrintoutTest`, `AssignmentsTest`, `RecordEditsTest`.
 */
class CoreTextsEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    @Test
    fun remainingTasks() {
        assertEquals("1 task left", DayProgress(3, 4).remainingTitle)
        assertEquals("21 tasks left", DayProgress(1, 22).remainingTitle)
        assertEquals(listOf("2 overdue", "1 important"), DayProgress(1, 6, 2, 1).remainingDetails)
    }

    /** Вторник, 8 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 8).toEpochDay()
    private val t0 = 1_780_000_000_000L
    private val anna = PersonEntity("a", "Ann", "WIFE", createdAt = t0, updatedAt = t0)

    private fun task(
        id: String, title: String, body: String = "", day: Long = today, personId: String? = null, time: Int? = null,
        priority: Priority = Priority.NORMAL,
    ): EntryEntity = TaskEdits.create(TaskDraft(title, body, day, time, priority, personIds = listOfNotNull(personId)), t0, id).entries.getValue(id)

    @Test
    fun `«Поделиться», имя файла людей, имя в упоминаниях, размер файла`() {
        assertEquals(SharedTask("View: ya.ru", "HTTPS://ya.ru"), ShareText.parse("", "HTTPS://ya.ru"))
        assertEquals(SharedTask("View: youtube.com", "https://www.youtube.com/watch?v=1"), ShareText.parse("", "https://www.youtube.com/watch?v=1"))
        // Ссылка с текстом — заголовок из текста, как и прежде.
        assertEquals(SharedTask("How to choose", "https://habr.com/ru/articles/1/"), ShareText.parse("How to choose", "https://habr.com/ru/articles/1/"))

        val ann = SharedPerson("Ann", "FRIEND")
        val bob = SharedPerson("Bob", "FRIEND")
        assertEquals("Pin — people.zip", PeopleFile.fileName(listOf(ann, bob)))
        val vcf = java.util.zip.ZipInputStream(PeopleFile.zip(listOf(ann, bob)).inputStream()).use { it.nextEntry }
        assertEquals("Pin — people.vcf", vcf.name)
        // Один человек — по имени, имя не переводится.
        assertEquals("Ann.zip", PeopleFile.fileName(listOf(ann)))

        assertEquals("Enter a name", Markdown.nameProblem(" "))
        assertEquals("The name can't contain the characters [ ] |", Markdown.nameProblem("a[b"))
        assertEquals("The name can't contain the characters [ ] |", Markdown.nameProblem("a|b"))
        assertEquals("The name can't contain the characters [ ] |", Markdown.nameProblem("a]b"))
        assertNull(Markdown.nameProblem("Ann"))

        assertEquals("4.3 MB", Updates.size(4_500_000))
        assertEquals("831 KB", Updates.size(850_000))
    }

    @Test
    fun `лист простой задачи и периодической`() {
        val sheet = Printout.of(
            TaskDraft(
                title = "  Change outlet ", day = today + 4, timeMinutes = 18 * 60 + 30, priority = Priority.HIGH, tags = listOf("home", "fix"),
                body = "- [ ] Turn off\n- [x] Buy outlet\n\n**Careful**: 220 V",
            ),
            "Home", listOf(Attachment("a1", "Panel.jpg")), today,
        )
        assertEquals("Change outlet", sheet.title)
        assertEquals(listOf("Saturday, December 12, 2026", "at 18:30", "important", "Home", "#home #fix"), sheet.details)
        assertEquals("printed December 8, 2026", sheet.printed)
        assertEnglish(sheet.details + sheet.printed)

        val bare = Printout.of(TaskDraft(title = "Bare", day = today - 400), null, emptyList(), today)
        assertEquals(listOf("Monday, November 3, 2025"), bare.details)
        assertEquals("Untitled task", Printout.of(TaskDraft(title = "  ", day = today), null, emptyList(), today).title)

        val daily = Printout.of(TaskDraft(title = "Exercise", day = today - 10, repeat = RepeatRule.parse("daily")), null, emptyList(), today)
        assertEquals(listOf("Every day, from November 28, 2026"), daily.details)
        val weekly = Printout.of(TaskDraft(title = "Standup", day = today, repeat = RepeatRule.parse("weekly mon,fri"), timeMinutes = 10 * 60), null, emptyList(), today)
        assertEquals(listOf("On Mon, Fri, from December 8, 2026", "at 10:00"), weekly.details)
    }

    @Test
    fun `лист задач человека`() {
        val mine = task(
            "Wash car", "Wash car", "- [ ] Body [[Ann]]\n- [x] Mats bought\n- [ ] Seats",
            day = today - 1, personId = "a", time = 18 * 60, priority = Priority.HIGH,
        ).copy(rollovers = 2)
        val foreign = task("Fix", "Fix", "- [ ] Switch [[Ann]]\n- [x] Shield bought", personId = "b")
        val part = Markdown.parse(foreign.body).filterIsInstance<Markdown.Block.Task>().filterNot { it.checked }
        val call = task("Call", "Call", personId = "a", time = 9 * 60)

        val sheet = Printout.forPerson(
            anna,
            listOf(
                Assignments.Item(mine, owner = true, items = emptyList()),
                Assignments.Item(foreign, owner = false, items = part),
                Assignments.Item(call, owner = true, items = emptyList()),
            ),
            today,
        )
        assertEquals("Tasks: Ann", sheet.title)
        assertEquals(listOf("3 tasks, 4 items"), sheet.details)
        assertEquals("printed December 8, 2026", sheet.printed)

        val headings = sheet.blocks.filterIsInstance<Markdown.Block.Heading>().map { h -> h.inlines.joinToString("") { it.text } }
        assertEquals(listOf("Monday, December 7, 2026", "Tuesday, December 8, 2026"), headings)
        val paragraphs = sheet.blocks.filterIsInstance<Markdown.Block.Paragraph>().map { p -> p.inlines.joinToString("") { it.text } }
        assertEquals(listOf("Wash car · at 18:00 · important · carried over 2 times", "Fix · some of the items"), paragraphs)
        assertEquals(
            listOf(Markdown.Inline.Bold("Wash car"), Markdown.Inline.Plain(" · at 18:00 · important · carried over 2 times")),
            (sheet.blocks[1] as Markdown.Block.Paragraph).inlines,
        )
        val squares = sheet.blocks.filterIsInstance<Markdown.Block.Task>()
        assertEquals(listOf("Body", "Seats", "Switch", "Call"), squares.map { s -> (s.inlines.first() as Markdown.Inline.Plain).text })
        assertEquals(listOf("Call · at 09:00"), squares.filter { it.line == -1 }.map { s -> s.inlines.joinToString("") { it.text } })

        val empty = Printout.forPerson(anna, emptyList(), today)
        assertEquals("Tasks: Ann", empty.title)
        assertEquals(listOf("no open tasks"), empty.details)
        assertEnglish(sheet.details + sheet.title + sheet.printed + empty.details)
    }

    @Test
    fun `заголовок списка и лимиты вложений`() {
        val home = EntryList(EntryList.Kind.LIST, "l1")
        assertEquals("Home", home.title("Home"))
        assertEquals("deleted list", home.title(null))
        assertEquals("#work", EntryList(EntryList.Kind.TAG, "work").title(null))
        assertEquals("Tuesday, December 8", EntryList(EntryList.Kind.DAY, today.toString()).title(null))
        // Код списка в сохраняемом состоянии экрана — данные.
        assertEquals("list:l1", EntryList.encode(home))

        val entry = task("t", "Report")
        val big = assertThrows(IllegalArgumentException::class.java) { RecordEdits.addAttachment(entry, "big", Attachments.MAX_BYTES + 1, 0, "x", t0) }
        assertEquals("file is larger than 10 MB", big.message)
        val total = assertThrows(IllegalArgumentException::class.java) {
            RecordEdits.addAttachment(entry, "big", Attachments.MAX_BYTES, Attachments.MAX_TOTAL_BYTES, "x", t0)
        }
        assertEquals("attachments already take up 50.0 MB, and Pin.zip holds 50 MB in total", total.message)
    }
}
