package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Matrix
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import java.time.DayOfWeek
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
    ): EntryEntity = TaskEdits.create(TaskDraft(title, body, day, time, priority, repeat = rule, personIds = listOfNotNull(personId)), t0, id).entries.getValue(id)

    private val anya = person("a", "Аня")
    private val boris = person("b", "Борис")
    private val people = listOf(anya, boris)

    @Test fun courtyardCelebratesAllBirthdaysEvenAfterCongratulations() {
        val birthday = task("1", "День рождения", personId = "a").copy(
            type = EntryType.BIRTHDAY.name, status = TaskStatus.DONE.name,
            repeatRule = RepeatRule.format(RepeatRule.Yearly(2, 29)),
        )
        val second = birthday.copy(id = "2", personId = "b", repeatRule = RepeatRule.format(RepeatRule.Yearly(2, 28)))
        fun guests(day: String, first: EntryEntity = birthday) =
            Assignments.courtyard(people, listOf(first, second), emptyMap(), LocalDate.parse(day).toEpochDay())
                .filter { it.birthday }.map { it.person.id }
        assertEquals(listOf("a", "b"), guests("2027-02-28"))
        assertEquals(listOf("b"), guests("2028-02-28"))
        assertEquals(listOf("a"), guests("2028-02-29"))
        assertEquals(emptyList<String>(), guests("2028-03-01"))
        assertEquals(emptyList<String>(), guests("2028-02-29", birthday.copy(deleted = true)))
    }

    @Test fun sharedWorkUsesUniquePairsAndCurrentOwners() {
        val shared = task("1", "Дрова").copy(personIds = "a,b,c,a,d")
        val missing = task("2", "Архив").copy(personIds = "a,b", deleted = true)
        val pending = task("3", "Будущее").copy(personIds = "a,b")
        val roster = people + person("c", "Вера") + person("d", "Лука").copy(deleted = true)
        val entries = listOf(shared, missing, pending)
        fun read(n: Int, allow: Boolean) = Assignments.courtyard(roster, entries, mapOf("1" to n, "2" to 4), today, allow)
        assertTrue(read(2, false).all { it.shared == null })
        assertTrue(read(0, true).all { it.shared!!.isEmpty() })
        val friends = read(3, true)
        assertEquals(3, friends.size)
        assertEquals(mapOf("b" to 3, "c" to 3), friends[0].shared)
        assertEquals(mapOf("a" to 3, "c" to 3), friends[1].shared)
        assertEquals(mapOf("a" to 3, "b" to 3), friends[2].shared)
    }

    @Test fun courtyardSharesWorkAndKeepsSleepers() {
        val shared = task("1", "Дрова").copy(personIds = "a,b")
        val own = task("2", "Склад", "- [x] [[Борис]]\n- [ ] [[Аня]]", personId = "a")
        val later = task("3", "Завтра", day = today + 1, personId = "b")
        val rows = Assignments.courtyard(people + person("c", "Вера"), listOf(shared, own, later), mapOf("1" to 3), today)
        assertEquals(listOf(2, 1, 0), rows.map { it.open })
        assertEquals(listOf(3, 4, 0), rows.map { it.done })
    }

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
    fun `список человека по разделам — перенесённые, на сегодня, скоро и без дня, в порядке «Сегодня»`() {
        val entries = listOf(
            task("1", "Зависло на три дня", personId = "a").copy(rollovers = 3),
            task("2", "Вчера", personId = "a").copy(rollovers = 1),
            task("3", "Созвон", personId = "a", time = 18 * 60),
            task("4", "Звонок", personId = "a", time = 9 * 60),
            task("5", "Важное", personId = "a", priority = Priority.HIGH),
            task("6", "Завтра", personId = "a", day = today + 1, time = 12 * 60),
            task("7", "Через месяц", personId = "a", day = today + 30),
            task("8", "Через неделю пораньше", personId = "a", day = today + 7, time = 7 * 60),
            task("9", "Ремонт", "- [ ] Выключить автомат [[Аня]]").copy(rollovers = 1, timeMinutes = 10 * 60),
            task("10", "Без дня", personId = "a").copy(dueDay = null),
            task("11", "Чужое", personId = "b", day = today - 5),
            task("12", "Готово", personId = "a").copy(status = TaskStatus.DONE.name),
        )

        val s = Assignments.sections(anya, people, entries, today)

        // Самые «зависшие» вверху, в один день — важные, потом по времени; «Скоро» — по дню, и дальше недели тоже.
        assertEquals(listOf("1", "9", "2"), s.rolledOver.map { it.entry.id })
        assertEquals(listOf("5", "4", "3"), s.today.map { it.entry.id })
        assertEquals(listOf("6", "8", "7"), s.upcoming.map { it.entry.id })
        assertEquals(listOf("10"), s.undated.map { it.entry.id })
        // Те же задачи, что насчитал бы список, и тот же счётчик, что в «Людях».
        assertEquals(Assignments.of(anya, people, entries).map { it.entry.id }.toSet(), s.all.map { it.entry.id }.toSet())
        assertEquals(10, s.size)
        assertEquals(Assignments.counts(people, entries, today)[anya.id], s.size)
        // Строка несёт запись как есть — её откроют и по ней отметят; пункты чужой задачи едут со строкой.
        assertEquals(entries[0], s.rolledOver[0].entry)
        assertTrue(s.rolledOver[0].items.isEmpty())
        assertEquals(listOf(0), s.rolledOver[1].items.map { it.line })
        // Уже перенесённые записи список не пересчитывает: день и число переносов — из записи.
        assertEquals(today, s.rolledOver[0].task.currentDay)
        assertEquals(3, s.rolledOver[0].task.rollovers)
        assertEquals(today + 30, s.upcoming[2].task.currentDay)
        // Без дня строка только открывает задачу: правилам закрывать её нечем — нет дня, нет и снимка выполнения.
        assertNull(TaskEdits.setDone(entries[9], true, today, t0, null))
        assertNull(TaskEdits.fail(entries[9], today, t0))
    }

    @Test
    fun `отставшая от ночного переноса запись — в списке как на «Сегодня»`() {
        // Файл переносит телефон: Windows показывает запись, какой она станет после переноса.
        val stale = task("1", "Не переносилась два дня", personId = "a", day = today - 2)
        // Вторник, 8 декабря: понедельничная (7-го) не сделана — её повтор висит со вчерашнего дня.
        val monday = task("2", "Понедельничная", personId = "a", day = today - 8, rule = RepeatRule.Weekly(setOf(DayOfWeek.MONDAY)))
        // До 0.98 выполненной разовой задаче можно было задать повтор, и она застряла «выполненной»: открывается на сегодняшний повтор.
        val stuck = task("3", "Застрявшая", personId = "a", day = today - 40, rule = RepeatRule.Daily).copy(status = TaskStatus.DONE.name)

        val s = Assignments.sections(anya, people, listOf(monday, stuck, stale), today)

        assertEquals(listOf("1", "2"), s.rolledOver.map { it.entry.id })
        assertEquals(listOf("3"), s.today.map { it.entry.id })
        assertTrue(s.upcoming.isEmpty())
        assertTrue(s.undated.isEmpty())
        // День и счётчик переносов — досчитанные, как на «Сегодня»; запись в строке — та, что в файле: по ней правят.
        assertEquals(today - 2, s.rolledOver[0].entry.dueDay)
        assertEquals(today, s.rolledOver[0].task.currentDay)
        assertEquals(2, s.rolledOver[0].task.rollovers)
        assertEquals(today, s.rolledOver[1].task.currentDay)
        assertEquals(1, s.rolledOver[1].task.rollovers)
        assertEquals(TaskStatus.OPEN, s.today[0].task.status)
        assertEquals(today, s.today[0].task.currentDay)
        // И в строке «Люди» застрявшая считается открытой — число сходится со списком и карточкой.
        assertEquals(3, Assignments.counts(people, listOf(monday, stuck, stale), today)[anya.id])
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
    fun `несколько ответственных — задача лежит на каждом и считается каждому`() {
        val shared = task("1", "Ремонт", "- [ ] Выключить автомат [[Аня]]", today).withResponsible(listOf("b", "a"))
        val his = task("2", "Звонок", day = today - 1).withResponsible(listOf("b"))
        val mine = task("3", "Моя", personId = "a")
        val entries = listOf(shared, his, mine)

        // Порядок — по датам, как и с одним ответственным; свои пункты в общей задаче не дублируют её в списке.
        assertEquals(listOf("2", "1"), Assignments.of(boris, people, entries).map { it.entry.id })
        assertTrue(Assignments.of(boris, people, entries).all { it.owner && it.items.isEmpty() })
        assertEquals(listOf("1", "3"), Assignments.of(anya, people, entries).map { it.entry.id })
        assertEquals(mapOf("a" to 2, "b" to 2), Assignments.counts(people, entries, today))

        // Имена — в порядке выбора и только живых: удалённого в метках нет.
        assertEquals(listOf("Борис", "Аня"), Assignments.namesOf(shared.personIdList, people))
        assertEquals(listOf("Борис"), Assignments.namesOf(shared.personIdList, listOf(boris, anya.copy(deleted = true))))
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
        assertEquals(mapOf("a" to 2, "b" to 1), Assignments.counts(people, entries, today))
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
    fun `несколько ответственных — в файле списком, один — прежними полями, читаются оба вида`() {
        val zone = java.time.ZoneId.of("Europe/Moscow")
        val byId = people.associateBy { it.id }
        fun text(e: EntryEntity) = MdFiles.entryToDoc(e, byId, zone).render()
        fun lines(text: String) = text.lines().filter { it.startsWith("person") || it.startsWith("people") }
        fun read(text: String, old: EntryEntity? = null) = MdFiles.docToEntry(MdDoc.parse(text), old, people, zone, t0)!!

        // Один — как в версиях до 1.08: файл не меняется.
        val one = task("1", "Звонок", personId = "a")
        assertEquals(listOf("person: \"[[Аня]]\"", "person_id: a"), lines(text(one)))

        // Двое — списком в своих полях, старых полей нет; после чтения файл тот же.
        val two = one.withResponsible(listOf("b", "a"))
        assertEquals(listOf("people: [\"[[Борис]]\", \"[[Аня]]\"]", "people_id: [b, a]"), lines(text(two)))
        val back = read(text(two))
        assertNull(back.personId)
        assertEquals(listOf("b", "a"), back.personIdList)
        assertNull(back.extra)
        assertEquals(text(two), text(back))

        // Старая версия, записав такой файл, оставит чужие поля как были — id могли стать строкой через запятую.
        assertEquals(listOf("a", "b"), read("---\ntitle: Звонок\npeople_id: a, b\n---\n").personIdList)
        // Руками назвали только имена — взяты они; кого нет, пропущен. Порядок списка — порядок ответственных.
        assertEquals(listOf("b", "a"), read("---\ntitle: Звонок\npeople:\n  - \"[[Борис]]\"\n  - Аня\n  - Нет такого\n---\n").personIdList)
        // В полном файле полей нет — ответственных нет, что бы ни было раньше.
        val cleared = text(two).lines().filterNot { it.startsWith("people") }.joinToString("\n")
        assertEquals(listOf<String>(), read(cleared, two).personIdList)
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

    @Test
    fun `лист человека — задача без дня в конце, своим разделом`() {
        val items = Assignments.of(
            anya, people, listOf(
                task("1", "Завтра", personId = "a", day = today + 1),
                task("2", "Без дня", "- [ ] Кузов\n- [x] Салон", personId = "a").copy(dueDay = null),
                task("3", "Сегодня", personId = "a"),
            ),
        )

        val sheet = Printout.forPerson(anya, items, today)

        // Как в списке на экране: по датам, без дня — последним; число в сведениях — все задачи листа.
        val b = sheet.blocks
        fun date(day: Long) = Markdown.Block.Heading(2, listOf(Markdown.Inline.Plain(RuText.headline(day, year = true))))
        val noDate = Markdown.Block.Heading(2, listOf(Markdown.Inline.Plain("Без даты")))
        assertEquals(listOf("3 задачи, 3 пункта"), sheet.details)
        assertEquals(date(today), b[0])
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Сегодня")), -1), b[1])
        assertEquals(date(today + 1), b[2])
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Завтра")), -1), b[3])
        assertEquals(noDate, b[4])
        assertEquals(Markdown.Block.Paragraph(listOf(Markdown.Inline.Bold("Без дня"))), b[5])
        assertEquals(Markdown.Block.Task(0, false, listOf(Markdown.Inline.Plain("Кузов")), 0), b[6])
        assertEquals(7, b.size)
    }

    @Test
    fun `индекс задач людей — один проход даёт те же разделы и счётчики, что правила по одному`() {
        val mine = task("1", "Зависло", "- [ ] Кузов\n- [ ] Коврики [[Борис]]", today - 2, personId = "a").copy(rollovers = 2)
        val shared = task("2", "Ремонт", "- [ ] Выключить автомат [[Аня]]\n- [ ] Провода [[Борис]]", today, time = 9 * 60).withResponsible(listOf("a", "b"))
        // Файл переносит телефон: застрявшую «выполненной» периодическую список считает открытой, как «Сегодня».
        val stuck = task("3", "Застрявшая", personId = "b", day = today - 40, rule = RepeatRule.Daily).copy(status = TaskStatus.DONE.name)
        val undated = task("4", "Без дня", personId = "b").copy(dueDay = null)
        val done = task("5", "Готово", personId = "a").copy(status = TaskStatus.DONE.name)
        val entries = listOf(mine, shared, stuck, undated, done)

        val index = Assignments.index(people, entries, today)

        assertEquals(Assignments.counts(people, entries, today), index.counts())
        assertEquals(mapOf("a" to 2, "b" to 4), index.counts())
        for (p in people) {
            val alone = Assignments.sections(p, people, entries, today)
            val fromIndex = index.sections(p)
            assertEquals(alone.all.map { it.entry.id }, fromIndex.all.map { it.entry.id })
            assertEquals(alone.all.map { it.items.map { it.line } }, fromIndex.all.map { it.items.map { it.line } })
            assertEquals(index.counts()[p.id], fromIndex.size)
        }
        assertEquals(listOf("1", "2"), index.sections(anya).all.map { it.entry.id })
        // Его пункт в чужой задаче, общая задача, ожившая периодическая и без дня — своим разделом в конце.
        assertEquals(listOf("1", "2", "3", "4"), index.sections(boris).all.map { it.entry.id })
        assertEquals(listOf("3", "4"), index.sections(boris).all.drop(2).map { it.entry.id })
        assertEquals(listOf(1), index.sections(boris).all.first().items.map { it.line })
        // Один индекс отвечает столько раз, сколько спросят, — ответ тот же.
        assertEquals(index.sections(anya).all.map { it.entry.id }, index.sections(anya).all.map { it.entry.id })
        assertEquals(mapOf("a" to 2, "b" to 4), index.counts())
    }

    @Test
    fun `задачи тега и списка — по тем же разделам и в том же порядке, что список человека, только подошедшие`() {
        val entries = listOf(
            task("1", "Отчёт", day = today - 3, personId = "a").copy(tags = "работа,срочное", listId = "l1"),
            task("2", "Ремонт", day = today - 1, time = 18 * 60, personId = "a").copy(tags = "дом", listId = "l1"),
            task("3", "Созвон", time = 9 * 60, personId = "a").copy(tags = "работа", listId = "l1"),
            task("4", "Лампа", day = today + 1, time = 12 * 60, personId = "a").copy(tags = "дом"),
            task("5", "Отпуск", day = today + 40, personId = "a").copy(tags = "работа"),
            task("6", "Идея", personId = "a").copy(tags = "работа,дом", dueDay = null),
            // Файл переносит телефон: застрявшую «выполненной» периодическую список считает открытой, как «Сегодня».
            task("7", "Зарядка", day = today - 40, rule = RepeatRule.Daily, personId = "a").copy(tags = "работа", status = TaskStatus.DONE.name),
            task("8", "Сдано", day = today - 1, personId = "a").copy(tags = "работа", status = TaskStatus.DONE.name),
            task("9", "Удалено", day = today - 1, personId = "a").copy(tags = "дом", deleted = true),
            task("10", "План", personId = "a").copy(tags = "работа", type = EntryType.PLAN.name, dueDay = null),
            task("11", "Чужое").copy(tags = "дача", listId = "l2"),
        )
        val work = EntryList(EntryList.Kind.TAG, "работа")
        val home = EntryList(EntryList.Kind.LIST, "l1")

        // Заголовок: у тега — с решёткой, у списка — имя; списка больше нет — так и написано, код не показывают.
        assertEquals("#работа", work.title(null))
        assertEquals("Дом", home.title("Дом"))
        assertEquals("удалённый список", home.title(null))
        // В сохраняемом состоянии экрана список — строкой и читается обратно; чужое и пустое — не список.
        assertEquals("tag:работа", EntryList.encode(work))
        assertEquals(work, EntryList.decode("tag:работа"))
        assertEquals("list:l1", EntryList.encode(home))
        assertEquals(home, EntryList.decode("list:l1"))
        assertNull(EntryList.decode("list:"))
        assertNull(EntryList.decode("week:5"))
        assertNull(EntryList.decode("работа"))

        val s = work.sections(entries, today)
        // Разделы и порядок — как у человека: самые «зависшие» вверху, на сегодня — по времени, «Скоро» — по дню, без дня — в конце.
        assertEquals(listOf("1"), s.rolledOver.map { it.entry.id })
        assertEquals(listOf("3", "7"), s.today.map { it.entry.id })
        assertEquals(listOf("5"), s.upcoming.map { it.entry.id })
        assertEquals(listOf("6"), s.undated.map { it.entry.id })
        assertEquals(5, s.size)
        // Строка несёт запись как есть — её и откроют; день и число переносов — досчитанные, как на «Сегодня».
        assertEquals(entries[0], s.rolledOver[0].entry)
        assertEquals(today - 3, s.rolledOver[0].entry.dueDay)
        assertEquals(today, s.rolledOver[0].task.currentDay)
        assertEquals(3, s.rolledOver[0].task.rollovers)
        assertEquals(TaskStatus.OPEN, s.today[1].task.status)
        // Список — те же записи, что с меткой, только своего списка.
        assertEquals(listOf("1", "2", "3"), home.sections(entries, today).all.map { it.entry.id })
        assertEquals(listOf("1", "2"), home.sections(entries, today).rolledOver.map { it.entry.id })
        assertEquals(listOf("11"), EntryList(EntryList.Kind.LIST, "l2").sections(entries, today).today.map { it.entry.id })
        assertEquals(listOf("11"), EntryList(EntryList.Kind.TAG, "дача").sections(entries, today).today.map { it.entry.id })
        // Такой метки и такого списка нет — пусто, и пустой список считает 0.
        val none = EntryList(EntryList.Kind.TAG, "нет такой").sections(entries, today)
        assertTrue(none.all.isEmpty())
        assertEquals(0, none.size)
        assertTrue(EntryList(EntryList.Kind.LIST, "нет").sections(entries, today).all.isEmpty())

        // Тег — список человека без чужого: те же разделы, тот же порядок (все задачи с тегами здесь — Анины).
        val hers = Assignments.sections(anya, people, entries, today).all
        for ((list, tags) in listOf(work to "работа", EntryList(EntryList.Kind.TAG, "дом") to "дом", EntryList(EntryList.Kind.TAG, "срочное") to "срочное")) {
            val expected = hers.filter { tags in it.entry.tagList }.map { it.entry.id }
            assertEquals(expected, list.sections(entries, today).all.map { it.entry.id })
        }
    }

    @Test
    fun `снимок для строки вне разделов — с днём как у записи, без дня — строка без дня`() {
        val dated = task("1", "Звонок", day = today - 2).copy(rollovers = 3, timeMinutes = 9 * 60)
        // Запись как есть: поиск показывает сохранённое, переносов не досчитывает.
        assertEquals(dated.toSnapshot(), Assignments.snapshotOf(dated))
        assertEquals(today - 2, Assignments.snapshotOf(dated).currentDay)
        assertEquals(3, Assignments.snapshotOf(dated).rollovers)
        assertEquals(9 * 60, Assignments.snapshotOf(dated).timeMinutes)
        // Выполненная — снимок выполнения: закрытый день и статус при ней.
        val done = task("3", "Сдано", day = today - 1).copy(status = TaskStatus.DONE.name)
        assertEquals(TaskStatus.DONE, Assignments.snapshotOf(done).status)
        assertEquals(today - 1, Assignments.snapshotOf(done).currentDay)
        // Без дня снимка у записи нет — строка без дня, как в списках: тот же id, название, статус и нулевой день.
        val bare = task("2", "Идея", time = 18 * 60).copy(dueDay = null, status = TaskStatus.DONE.name)
        assertNull(bare.toSnapshot())
        val snapshot = Assignments.snapshotOf(bare)
        assertEquals(bare.id, snapshot.id)
        assertEquals("Идея", snapshot.title)
        assertEquals(TaskStatus.DONE, snapshot.status)
        assertEquals(0L, snapshot.currentDay)
        assertEquals(18 * 60, snapshot.timeMinutes)
    }

    @Test
    fun `квадрант матрицы — задачи и планы поля в порядке матрицы, отставшая запись — как на сегодня`() {
        val entries = listOf(
            task("1", "Отчёт", day = today - 2, time = 9 * 60, priority = Priority.HIGH),
            task("2", "Созвон", time = 11 * 60, priority = Priority.HIGH),
            task("3", "Визит", day = today + 1, time = 8 * 60, priority = Priority.HIGH),
            task("4", "Отпуск", day = today + 30, priority = Priority.HIGH),
            task("5", "Позвонить", time = 12 * 60),
            task("6", "Прочитать", day = today + 10),
            task("7", "Идея").copy(type = EntryType.PLAN.name, dueDay = null),
            // Выполненная сегодня остаётся в матрице до конца дня — случайную отметку легко снять.
            task("8", "Сдано", day = today - 1).copy(status = TaskStatus.DONE.name, completedDay = today),
            task("9", "Вчера сдано", day = today - 3).copy(status = TaskStatus.DONE.name, completedDay = today - 3),
            // Дальний повтор периодической — не задача на сейчас: в матрице его нет.
            task("10", "Зарядка", day = today + 5, rule = RepeatRule.Daily),
            task("11", "Удалено").copy(deleted = true),
            // Файл переносит телефон: застрявшая «выполненной» периодическая — открытая на сегодняшнем повторе.
            task("12", "Приседания", day = today - 40, rule = RepeatRule.Daily).copy(status = TaskStatus.DONE.name),
        )
        val doNow = EntryList(EntryList.Kind.QUADRANT, "DO")

        // Заголовок поля, код слоя и чтение обратно; чужого поля и не числа в дне не бывает.
        assertEquals("Сделать сейчас", doNow.title(null))
        assertEquals("quadrant:DO", EntryList.encode(doNow))
        assertEquals(doNow, EntryList.decode("quadrant:DO"))
        assertNull(EntryList.decode("quadrant:NOPE"))
        assertNull(EntryList.decode("quadrant:"))
        assertNull(EntryList.decode("day:завтра"))

        // Список — ровно то, что лежит в поле матрицы, в её порядке: сначала не выполненные, затем по дню и времени.
        val board = Matrix.build(matrixItems(entries, today), today)
        for (q in Quadrant.entries) {
            assertEquals(board.getValue(q).map { it.id }, EntryList(EntryList.Kind.QUADRANT, q.name).rows(entries, today).map { it.line.entry.id })
        }
        assertEquals(listOf("1", "2", "3"), doNow.rows(entries, today).map { it.line.entry.id })
        assertEquals(listOf("5", "8"), EntryList(EntryList.Kind.QUADRANT, "QUICK").rows(entries, today).map { it.line.entry.id })
        assertEquals(listOf("6", "7"), EntryList(EntryList.Kind.QUADRANT, "LATER").rows(entries, today).map { it.line.entry.id })
        // «Планы» выключили — планов в поле нет.
        assertEquals(listOf("6"), EntryList(EntryList.Kind.QUADRANT, "LATER").rows(entries, today, plansOn = false).map { it.line.entry.id })
        // Строка несёт запись как её откроют и снимок для показа: у выполненной — статус выполнения.
        assertEquals(entries[7], EntryList(EntryList.Kind.QUADRANT, "QUICK").rows(entries, today)[1].line.entry)
        assertEquals(TaskStatus.DONE, EntryList(EntryList.Kind.QUADRANT, "QUICK").rows(entries, today)[1].line.task.status)
        assertEquals(TaskStatus.OPEN, doNow.rows(entries, today)[0].line.task.status)
        assertEquals(EntryType.PLAN, EntryList(EntryList.Kind.QUADRANT, "LATER").rows(entries, today)[1].line.task.type)
        // Без досчёта переносов (телефон) застрявшая запись в матрицу не попадает; с ним (Windows) — открытой на сегодня.
        assertTrue(EntryList(EntryList.Kind.QUADRANT, "QUICK").rows(entries, today).none { it.line.entry.id == "12" })
        val quick = EntryList(EntryList.Kind.QUADRANT, "QUICK").rows(entries, today) { it.settledToday(today) }
        assertEquals(listOf("5", "12", "8"), quick.map { it.line.entry.id })
        assertEquals(entries[11], quick[1].line.entry)
        assertEquals(TaskStatus.OPEN, quick[1].line.task.status)
        assertEquals(today, quick[1].line.task.currentDay)
        // Тег и список — списки с разделами: строк без разделов у них нет.
        assertTrue(EntryList(EntryList.Kind.TAG, "работа").rows(entries, today).isEmpty())
    }

    @Test
    fun `день календаря — задачи на этом дне и будущие повторы на него, панель дня считает тем же правилом`() {
        val day = today + 3
        val entries = listOf(
            task("1", "Отчёт", day = day, time = 9 * 60),
            task("2", "Визит", day = day, time = 8 * 60, priority = Priority.HIGH),
            task("3", "Зарядка", day = today, rule = RepeatRule.Daily),
            task("4", "Созвон", day = day + 1),
            // По вторникам: на пятницу этого повтора нет.
            task("5", "Совещание", day = today, rule = RepeatRule.Weekly(setOf(DayOfWeek.TUESDAY))),
            task("6", "Праздник", day = day).copy(type = EntryType.HOLIDAY.name),
            task("7", "Сдано", day = day).copy(status = TaskStatus.DONE.name),
            task("8", "Удалено", day = day).copy(deleted = true),
        )
        val list = EntryList(EntryList.Kind.DAY, "$day")

        // Заголовок — день недели и число; код слоя читается обратно, не число — не день.
        assertEquals(RuText.headline(day), list.title(null))
        assertEquals("day:$day", EntryList.encode(list))
        assertEquals(list, EntryList.decode("day:$day"))
        assertNull(EntryList.decode("day:"))

        // Задачи дня — по важности и времени, как в панели; затем будущие повторы на этот день. Праздник, закрытая
        // и удалённая — не задачи: в списке их нет.
        val rows = list.rows(entries, today)
        assertEquals(listOf("2", "1", "3"), rows.map { it.line.entry.id })
        assertEquals(listOf(false, false, true), rows.map { it.projected })
        // Стоящая на дне — снимок записи; повтор — на своём дне, без переносов, а запись в строке — как её откроют.
        assertEquals(day, rows[0].line.task.currentDay)
        assertEquals(8 * 60, rows[0].line.task.timeMinutes)
        assertEquals(entries[2], rows[2].line.entry)
        assertEquals(today, rows[2].line.entry.dueDay)
        assertEquals(day, rows[2].line.task.currentDay)
        assertEquals(0, rows[2].line.task.rollovers)
        assertTrue(list.rows(entries, today).none { it.line.task.type == EntryType.HOLIDAY })

        // Панель дня — то же правило на все записи с днём: праздник в панели остаётся, без вторника на пятницу.
        val panel = openByDay(entries, day - 1, day + 1)
        assertEquals(listOf("1", "2", "3", "6"), panel.getValue(day).map { it.entry.id })
        assertEquals(listOf(false, false, true, false), panel.getValue(day).map { it.projected })
        assertEquals(listOf("3"), panel.getValue(day - 1).map { it.entry.id })
        assertEquals(listOf("3", "4"), panel.getValue(day + 1).map { it.entry.id })
        // Счётчик «Задачи · N» — число задач в панели этого дня, и оно же — число строк списка.
        assertEquals(panel.getValue(day).count { Assignments.isOpenTask(it.entry) }, rows.size)

        // День без задач — пустой список; тег и список с разделами «Сегодня» разделов без строк не дают.
        assertTrue(EntryList(EntryList.Kind.DAY, "${today - 10}").rows(entries, today).isEmpty())
        assertTrue(EntryList(EntryList.Kind.TAG, "работа").sections(entries, today).all.isEmpty())
    }
}
