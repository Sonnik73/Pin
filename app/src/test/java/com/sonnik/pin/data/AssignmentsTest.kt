package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Задачи человека и его лист печати — один тест на телефон и Windows (desktop берёт этот файл как есть).
class AssignmentsTest {
    /** Вторник, 8 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 8).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun person(id: String, name: String) = PersonEntity(id, name, Relation.OTHER.name, createdAt = t0, updatedAt = t0)

    private fun task(
        id: String, title: String, body: String = "", day: Long = today, personId: String? = null, time: Int? = null,
        rule: RepeatRule? = null, priority: Priority = Priority.NORMAL,
    ): EntryEntity = TaskEdits.create(TaskDraft(title, body, day, time, priority, repeat = rule, personId = personId), t0, id).entries.getValue(id)

    private val anya = person("a", "Аня")
    private val boris = person("b", "Борис")
    private val people = listOf(anya, boris)

    @Test
    fun `задачи человека — его задачи и его пункты чужих, только открытые, по датам`() {
        val mine = task("1", "Помыть машину", "- [ ] Кузов\n- [ ] Коврики [[Борис]]", today - 2, personId = "a")
        val part = task("2", "Ремонт", "- [ ] Выключить автомат [[Аня]]\n- [x] Куплено [[аня]]\n  - [ ] Щиток\n- [ ] Провода [[Борис]]", today, time = 9 * 60)
        val later = task("3", "Звонок", personId = "a", day = today, time = 18 * 60)
        val done = task("4", "Выполнено", "- [ ] пункт [[Аня]]", today - 5).copy(status = TaskStatus.DONE.name, personId = "a")
        val failed = task("5", "Не получилось", personId = "a", day = today - 1).copy(status = TaskStatus.FAILED.name)
        val deleted = task("6", "Удалено", "- [ ] [[Аня]]", today - 1).copy(deleted = true)
        val plan = task("7", "План", personId = "a").copy(type = EntryType.PLAN.name, dueDay = null)
        val foreign = task("8", "Чужое", "- [ ] пункт [[Борис]]", today - 9)

        val items = Assignments.of(anya, people, listOf(mine, part, later, done, failed, deleted, plan, foreign))

        // По датам; в один день — по времени. Выполненное, закрытое, удалённое, планы и чужие пункты не входят.
        assertEquals(listOf("1", "2", "3"), items.map { it.entry.id })
        assertTrue(items[0].owner)
        assertTrue(items[0].items.isEmpty())
        assertFalse(items[1].owner)
        assertEquals(listOf(0, 1), items[1].items.map { it.line })
        assertEquals(listOf(false, true), items[1].items.map { it.checked })
        assertTrue(items[2].owner)
    }

    @Test
    fun `одно имя у двоих живых — упоминание никого не обозначает`() {
        assertEquals("a", Assignments.personIdFor("  АНЯ ", people))
        assertNull(Assignments.personIdFor("Нет такого", people))
        val twin = person("c", "аня")
        assertNull(Assignments.personIdFor("Аня", listOf(anya, twin)))
        // Удалённый тёзка не мешает.
        assertEquals("a", Assignments.personIdFor("Аня", listOf(anya, twin.copy(id = "z", deleted = true))))

        val shared = task("1", "Дело", "- [ ] пункт [[Аня]]")
        assertTrue(Assignments.of(anya, listOf(anya, twin), listOf(shared)).isEmpty())
        assertTrue(Assignments.of(twin, listOf(anya, twin), listOf(shared)).isEmpty())
    }

    @Test
    fun `поиск в выборе — по имени, кто это и заметке, без регистра и ё`() {
        val wife = person("w", "Аня").copy(relation = Relation.WIFE.name)
        val long = person("l", "Аня Петрова")
        val friend = person("f", "Пётр").copy(relation = Relation.FRIEND.name)
        val custom = person("c", "Сергей").copy(relation = "тренер")
        val noted = person("n", "Мама").copy(note = "любит пионы и Пётра")
        val all = listOf(wife, long, friend, custom, noted)

        // Пустой запрос — все в прежнем порядке.
        assertEquals(all, Assignments.find(all, "  "))
        assertEquals(listOf(wife), Assignments.find(all, "жена"))
        assertEquals(listOf(custom), Assignments.find(all, "тренер"))
        assertEquals(listOf(noted), Assignments.find(all, "пионы"))
        assertEquals(emptyList<PersonEntity>(), Assignments.find(all, "нет такого"))
    }

    @Test
    fun `поиск в выборе — имя с запроса первым, запрос внутри имени следом, потом остальные`() {
        val wife = person("w", "Аня").copy(relation = Relation.WIFE.name)
        val long = person("l", "Аня Петрова")
        val friend = person("f", "Пётр")
        val noted = person("n", "Мама").copy(note = "любит Пётра")
        val all = listOf(wife, long, friend, noted)

        // «Пётр» без «ё» и в любом регистре: Пётр — имя с запроса, Аня Петрова — запрос внутри имени, Мама — в заметке.
        assertEquals(listOf(friend, long, noted), Assignments.find(all, "  ПЕТР "))
        // Внутри группы порядок прежний: обе Ани начинаются с «ан», и Аня была в списке первой.
        assertEquals(listOf(wife, long), Assignments.find(all, "ан"))
        assertEquals(listOf(long), Assignments.find(all, "петрова"))
    }

    @Test
    fun `поиск в выборе — несколько слов должны найтись все, хоть в разных полях`() {
        val wife = person("w", "Аня").copy(relation = Relation.WIFE.name, note = "день рождения в декабре")
        val friend = person("f", "Аня Петрова").copy(relation = Relation.FRIEND.name)
        val all = listOf(wife, friend)

        assertEquals(listOf(wife), Assignments.find(all, "аня жена"))
        assertEquals(listOf(wife), Assignments.find(all, "аня декабре"))
        assertEquals(emptyList<PersonEntity>(), Assignments.find(all, "аня жена декабрь"))
        // Слово из середины чужого поля не спасает: «мамы» нет ни в имени, ни в «кто это», ни в заметке.
        assertEquals(emptyList<PersonEntity>(), Assignments.find(all, "аня мама"))
    }

    @Test
    fun `сколько задач у каждого — для строки в списке людей`() {
        val entries = listOf(
            task("1", "Моя", personId = "a"),
            task("2", "Общая", "- [ ] а [[Аня]]\n- [ ] б [[Борис]] [[Аня]]\n- [ ] в [[Аня]]"),
            task("3", "Выполнено", "- [ ] [[Борис]]", day = today - 1).copy(status = TaskStatus.DONE.name),
            task("4", "Удалено", personId = "a", day = today - 1).copy(deleted = true),
        )
        // Одна задача считается человеку один раз, сколько бы его пунктов (и имён в строке) в ней ни было;
        // строка с двумя именами — обоим.
        assertEquals(mapOf("a" to 2, "b" to 1), Assignments.counts(people, entries))
        assertEquals(listOf(0, 1, 2), Assignments.of(anya, people, entries).single { it.entry.id == "2" }.items.map { it.line })
        assertEquals(listOf(1), Assignments.of(boris, people, entries).single { it.entry.id == "2" }.items.map { it.line })
    }

    @Test
    fun `лист человека — по датам, неотмеченное, без имени самого человека в пунктах`() {
        val items = Assignments.of(
            anya, people, listOf(
                task("1", "Помыть машину", "- [ ] Кузов [[Аня]]\n- [x] Коврики куплены\n- [ ] Салон [[Борис]]", today - 1, personId = "a", time = 18 * 60, priority = Priority.HIGH)
                    .copy(rollovers = 2),
                task("2", "Ремонт", "- [ ] Выключить автомат [[Аня]]\n- [ ] Щиток", today, time = 9 * 60),
                task("3", "Звонок", personId = "a", day = today),
                task("4", "Зарядка", "- [ ] Пресс\n- [ ] Спина", day = today + 1, personId = "a", rule = RepeatRule.Daily),
            ),
        )

        val sheet = Printout.forPerson(anya, items, today)

        assertEquals("Задачи: Аня", sheet.title)
        assertEquals(listOf("4 задачи, 6 пунктов"), sheet.details)
        assertEquals("распечатано 8 декабря 2026", sheet.printed)
        assertTrue(sheet.attachments.isEmpty())
        val b = sheet.blocks
        fun date(day: Long) = Markdown.Block.Heading(2, listOf(Markdown.Inline.Plain(RuText.headline(day, year = true))))
        fun line(vararg inlines: Markdown.Inline) = Markdown.Block.Paragraph(inlines.toList())
        assertEquals(date(today - 1), b[0])
        assertEquals(line(Markdown.Inline.Bold("Помыть машину"), Markdown.Inline.Plain(" · в 18:00 · важно · перенесено 2 раза")), b[1])
        // Отмеченный пункт не печатается, имя самого человека в его пункте — тоже; чужое имя остаётся.
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Кузов")), 0), b[2])
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Салон "), Markdown.Inline.Mention("Борис")), 2), b[3])
        assertEquals(date(today), b[4])
        assertEquals(line(Markdown.Inline.Bold("Ремонт"), Markdown.Inline.Plain(" · в 09:00 · часть пунктов")), b[5])
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Выключить автомат")), 0), b[6])
        // Задача без списка — сама квадратом под ручку.
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Звонок")), -1), b[7])
        assertEquals(date(today + 1), b[8])
        assertEquals(line(Markdown.Inline.Bold("Зарядка"), Markdown.Inline.Plain(" · каждый день")), b[9])
        assertEquals(listOf("Пресс", "Спина"), b.drop(10).map { (it as Markdown.Block.Task).inlines.single().text })
        assertEquals(12, b.size)
    }

    @Test
    fun `лист без задач и задача без названия`() {
        val empty = Printout.forPerson(anya, emptyList(), today)
        assertEquals(listOf("открытых задач нет"), empty.details)
        assertTrue(empty.blocks.isEmpty())

        val untitled = Printout.forPerson(anya, Assignments.of(anya, people, listOf(task("1", "  ", personId = "a"))), today)
        assertEquals(listOf("1 задача, 1 пункт"), untitled.details)
        assertEquals("Задача без названия", (untitled.blocks.last() as Markdown.Block.Task).inlines.single().text)
    }
}
