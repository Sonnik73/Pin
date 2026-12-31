package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.HabitAlarm
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.RolloverResult
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

// Общие правила остальных записей (RecordEdits) — один тест на телефон и Windows (desktop берёт этот файл как есть).

class RecordEditsTest {
    /** Среда, 4 ноября 2026. */
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    @Test fun habitShowsOnlyMarksWithinTrackedDays() {
        val entry = EntryEntity("h", "HABIT", "Чтение", repeatAnchor = today - 1, createdAt = t0, updatedAt = t0)
        val marks = mapOf(today - 2 to 60, today to 80, today + 1 to 120)
        val info = entry.habitInfo(today, marks)
        assertEquals(setOf(today), info.doneDays)
        assertEquals(mapOf(today to 80), info.markMinutes)
        assertEquals(3, marks.size)
    }

    @Test fun quickPauseChangesOnlyTheCurrentBreakAndKeepsPastDays() {
        val design = HabitDesign("🏊", 3, listOf(today - 8..today - 7))
        val habit = EntryEntity("h", "HABIT", "Бассейн", repeatAnchor = today - 10,
            repeatRule = "weekly mon,wed", timeMinutes = 480, extra = design.encode(null), createdAt = t0, updatedAt = t0)
        val change = requireNotNull(RecordEdits.pauseHabit(habit, today, 7, t0 + 1))
        val paused = change.entries.getValue("h")
        assertEquals(habit.copy(updatedAt = t0 + 1, extra = design.pause(today, 7).encode(null)), paused)
        assertTrue(change.added.isEmpty() && change.removed.isEmpty())
        assertNull(RecordEdits.pauseHabit(paused, today + 1, 6, t0 + 2))
        val shorter = RecordEdits.pauseHabit(paused, today + 1, 3, t0 + 3)!!.entries.getValue("h")
        assertEquals(3L, Habits.remainingPauseDays(shorter.habitDesign().breaks, today + 1))
        val resumed = RecordEdits.pauseHabit(shorter, today + 2, 0, t0 + 4)!!.entries.getValue("h")
        assertEquals(setOf(today - 8, today - 7, today, today + 1), resumed.habitDesign().breaks.flatten().toSet())
        assertNull(RecordEdits.pauseHabit(resumed, today + 2, 0, t0 + 5))
        assertNull(RecordEdits.pauseHabit(habit, today, -1, t0))
        assertNull(RecordEdits.pauseHabit(habit.copy(deleted = true), today, 7, t0))
        assertNull(RecordEdits.pauseHabit(habit.copy(type = "TASK"), today, 7, t0))
    }

    @Test fun customHabitPauseKeepsPastDaysAndResumesOnTime() {
        val first = HabitDesign("💧", 2).pause(today - 2, 14)
        val design = first.pause(today, 5)
        val saved = RecordEdits.saveHabit(null, "h", "Вода", null, 600, today - 3, t0, design).entries.getValue("h")
        val info = saved.habitInfo(today + 5, mapOf(today - 3 to 600))
        assertEquals(listOf(today - 2..today - 1, today..today + 4), info.breaks)
        val alarm = HabitAlarm(info, "Вода", 600)
        for (day in today - 2..today + 4) {
            assertFalse(Habits.isScheduled(info, day))
            val start = LocalDate.ofEpochDay(day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
            assertTrue(Reminders.habitsDue(listOf(alarm), day, start, start + 86_399_999, ZoneOffset.UTC, 240).isEmpty())
        }
        assertTrue(Habits.isScheduled(info, today + 5))
        assertEquals(1, Habits.stats(info, today + 5).current)
        val resume = Reminders.habitMoments(alarm, today + 4, ZoneOffset.UTC, 240).single()
        assertEquals(LocalDate.ofEpochDay(today + 5).atTime(10, 0).toInstant(ZoneOffset.UTC).toEpochMilli(), resume.at)
    }

    /** Новые id по очереди: «a», «b»… — видно, кто кого изменил. */
    private fun ids(vararg values: String): () -> String {
        val queue = ArrayDeque(values.toList())
        return { queue.removeFirst() }
    }

    private fun book(people: List<PersonEntity> = emptyList(), entries: List<EntryEntity> = emptyList()) =
        RecordEdits.PeopleBook(people, entries)

    /** Применить изменение к списку — как это делает телефон и Windows. */
    private fun <T> List<T>.with(c: Map<String, T>, id: (T) -> String): List<T> =
        map { c[id(it)] ?: it } + c.values.filter { n -> none { id(it) == id(n) } }

    private fun person(id: String, name: String, deleted: Boolean = false) =
        PersonEntity(id, name, Relation.OTHER.name, createdAt = t0, updatedAt = t0, deleted = deleted)

    private fun Change.birthday(personId: String) = entries.values.single { it.entryType == EntryType.BIRTHDAY && it.personId == personId }

    @Test
    fun `человек с днём рождения — запись на ближайший день рождения и тот же человек при правке`() {
        val (c, personId) = RecordEdits.savePerson(
            book(), null, "  Аня  ", "жена", "любит тюльпаны", RecordEdits.Birthday(11, 29, 1975), listOf(7, 1), today, t0, ids("a", "b"),
        )
        assertEquals("a", personId)
        val anya = c.people.getValue("a")
        assertEquals("Аня", anya.name)
        assertEquals(Relation.WIFE.name, anya.relation)
        assertEquals("любит тюльпаны", anya.note)
        assertFalse(anya.deleted)
        assertEquals(t0, anya.createdAt)
        val birthday = c.birthday("a")
        assertEquals("b", birthday.id)
        assertEquals("Поздравить: Аня", birthday.title)
        assertEquals("a", birthday.personId)
        assertEquals(1975, birthday.birthYear)
        assertEquals(Priority.HIGH.level, birthday.priority)
        assertEquals("yearly 11-29", birthday.repeatRule)
        assertEquals("7,1", birthday.remindDays)
        assertEquals(LocalDate.of(2026, 11, 29).toEpochDay(), birthday.dueDay)
        assertEquals(birthday.dueDay, birthday.originalDay)

        // Дальше правим то, что получилось: люди и записи — как после применения предыдущего шага.
        var people = emptyList<PersonEntity>()
        var entries = emptyList<EntryEntity>()
        fun apply(c: Change) {
            people = people.with(c.people) { it.id }
            entries = entries.with(c.entries) { it.id }
        }
        apply(c)

        // Та же дата — запись та же, на своём повторе; имя — новое.
        val same = RecordEdits.savePerson(
            book(people, entries), "a", "Аня Смирнова", "жена", "", RecordEdits.Birthday(11, 29, 1975), listOf(7, 1), today, t0 + 1, ids("x"),
        ).first
        assertEquals("b", same.birthday("a").id)
        assertEquals(LocalDate.of(2026, 11, 29).toEpochDay(), same.birthday("a").dueDay)
        assertEquals("Поздравить: Аня Смирнова", same.birthday("a").title)
        assertEquals("Аня Смирнова", same.people.getValue("a").name)
        apply(same)
        assertEquals(1, people.size)
        assertEquals(1, entries.size)

        // Другая дата — новый повтор с сегодняшнего дня.
        val moved = RecordEdits.savePerson(
            book(people, entries), "a", "Аня", "жена", "", RecordEdits.Birthday(11, 5, 1975), listOf(1), today, t0 + 2, ids("x"),
        ).first
        assertEquals("b", moved.birthday("a").id)
        assertEquals(LocalDate.of(2026, 11, 5).toEpochDay(), moved.birthday("a").dueDay)
        assertEquals("yearly 11-05", moved.birthday("a").repeatRule)
        assertEquals("1", moved.birthday("a").remindDays)
        apply(moved)

        // Без дня рождения — запись удаляется.
        val none = RecordEdits.savePerson(book(people, entries), "a", "Аня", "жена", "", null, listOf(7), today, t0 + 3, ids("x")).first
        assertTrue(none.birthday("a").deleted)
        assertEquals(t0 + 3, none.birthday("a").updatedAt)

        // Запоздалая правка не воскрешает удалённого человека.
        val revived = RecordEdits.savePerson(book(listOf(person("a", "Аня", deleted = true))), "a", "Аня", "жена", "", null, listOf(7), today, t0 + 4, ids("x")).first
        assertTrue(revived.isEmpty)
    }

    @Test
    fun `удаление человека — день рождения и подарки удаляются, задачи остаются без ответственного`() {
        val anya = person("a", "Аня")
        val birthday = RecordEdits.savePerson(book(listOf(anya)), "a", "Аня", "жена", "", RecordEdits.Birthday(11, 29, 1975), listOf(7, 1), today, t0, ids("b")).first
            .birthday("a")
        val gift = RecordEdits.saveGift(null, "c", RecordEdits.GiftDraft("Шарф", "a", null, "1500", "", GiftStatus.IDEA), t0).entries.getValue("c")
        val oldGift = gift.copy(id = "d", deleted = true, updatedAt = t0 - 100)
        val task = TaskEdits.create(TaskDraft("Отчёт", "- [ ] сводка [[Аня]]", today, personIds = listOf("a")), t0, "t").entries.getValue("t")
        val done = task.copy(id = "t2", status = TaskStatus.DONE.name)
        val c = RecordEdits.deletePerson(anya, listOf(birthday, gift, oldGift, task, done), t0 + 1)
        assertTrue(c.people.getValue("a").deleted)
        assertEquals(t0 + 1, c.people.getValue("a").updatedAt)
        assertEquals(setOf("b", "c", "t", "t2"), c.entries.keys)
        assertTrue(c.entries.getValue("b").deleted)
        assertTrue(c.entries.getValue("c").deleted)
        assertEquals("Шарф", c.entries.getValue("c").title)
        // Задачи живы: дело никуда не делось, только ответственный снят; описание и статус как были.
        for (id in listOf("t", "t2")) {
            val e = c.entries.getValue(id)
            assertFalse(e.deleted)
            assertNull(e.personId)
            assertEquals("Отчёт", e.title)
            assertEquals("- [ ] сводка [[Аня]]", e.body)
            // Время записи не меняется: снятие ответственного — следствие удаления, а не правка. С новым временем запись
            // перебила бы в общем файле более позднюю правку с другого устройства, которое удаления ещё не видело.
            assertEquals(t0, e.updatedAt)
        }
        assertEquals(TaskStatus.DONE.name, c.entries.getValue("t2").status)
        assertTrue(c.lists.isEmpty())
    }

    @Test
    fun `удаление одного из нескольких ответственных — остальные остаются`() {
        val anya = person("a", "Аня")
        val two = TaskEdits.create(TaskDraft("Отчёт", day = today, personIds = listOf("a", "b")), t0, "t").entries.getValue("t")
        val left = RecordEdits.deletePerson(anya, listOf(two), t0 + 1).entries.getValue("t")
        // Остался один — снова в прежнем поле; время записи — прежнее (следствие удаления, не правка).
        assertEquals("b", left.personId)
        assertNull(left.personIds)
        assertEquals(t0, left.updatedAt)

        val three = two.withResponsible(listOf("a", "b", "c"))
        val rest = RecordEdits.deletePerson(anya, listOf(three), t0 + 1).entries.getValue("t")
        assertNull(rest.personId)
        assertEquals("b,c", rest.personIds)
    }

    @Test
    fun `ответственные из чужих полей записи — в свои, чужие поля уходят, остальных полей запись не касается`() {
        val anya = person("a", "Аня")
        val boris = person("b", "Борис")
        val people = listOf(anya, boris)
        // Версия до 1.08 держала поля файла как чужие: списки — строкой через запятую.
        val task = TaskEdits.create(TaskDraft("Ремонт", day = today), t0, "t").entries.getValue("t")
            .copy(extra = MdFiles.encodeExtra(mapOf("people_id" to "b, a", "people" to "[[Борис]], [[Аня]]", "custom" to "keep me")))
        val adopted = RecordEdits.adoptResponsibles(task, people)!!
        assertNull(adopted.personId)
        assertEquals("b,a", adopted.personIds)
        assertEquals(mapOf("custom" to "keep me"), MdFiles.decodeExtra(adopted.extra))
        // Время записи не тронуто: файл не менялся.
        assertEquals(task.updatedAt, adopted.updatedAt)
        // Переносить больше нечего.
        assertNull(RecordEdits.adoptResponsibles(adopted, people))
        assertNull(RecordEdits.adoptResponsibles(task.copy(extra = null), people))

        // Только имена — по точному совпадению, незнакомое пропущено; одно имя — в прежнем поле.
        val byNames = RecordEdits.adoptResponsibles(task.copy(extra = MdFiles.encodeExtra(mapOf("people" to "[[Борис]], [[Нет такого]]"))), people)!!
        assertEquals("b", byNames.personId)
        assertNull(byNames.personIds)
        // Ответственный, назначенный на старой версии, и пришедшие списком — вместе; id важнее имён.
        val both = RecordEdits.adoptResponsibles(task.copy(personId = "c"), people)!!
        assertNull(both.personId)
        assertEquals("b,a,c", both.personIds)
    }

    @Test
    fun `переименование человека переписывает его имя в описаниях`() {
        val anya = person("a", "Аня")
        fun task(id: String, body: String) = TaskEdits.create(TaskDraft("Дело", body, today, personIds = listOf("a")), t0, id).entries.getValue(id)
        val mine = task("t1", "- [ ] Выключить автомат [[Аня]]\n- [ ] Позвонить [[Борис]]")
        val other = task("t2", "- [ ] Пункт [[Аня Петрова]]")
        val gone = task("t3", "- [x] Было [[Аня]]").copy(deleted = true)
        // Описание выполненного повтора тоже хранится — в нём имя переписывается так же.
        val finished = task("t4", "- [ ] Новый повтор").copy(completedBody = "- [x] Прежний [[аня]]")
        val c = RecordEdits.savePerson(
            book(listOf(anya)), "a", " Мама ", "жена", "", null, listOf(7), today, t0 + 1, ids("x"), entries = listOf(mine, other, gone, finished),
        ).first
        assertEquals("Мама", c.people.getValue("a").name)
        val renamed = c.entries.getValue("t1")
        assertEquals("- [ ] Выключить автомат [[Мама]]\n- [ ] Позвонить [[Борис]]", renamed.body)
        // Описание переписано, а время записи — прежнее: это следствие переименования. Иначе каждая такая запись
        // перебивала бы в общем файле более позднюю правку с другого устройства.
        assertEquals(t0, renamed.updatedAt)
        assertEquals("- [ ] Новый повтор", c.entries.getValue("t4").body)
        assertEquals("- [x] Прежний [[Мама]]", c.entries.getValue("t4").completedBody)
        assertFalse("запись без прежнего имени не правится", "t2" in c.entries)
        assertFalse("удалённая запись не правится", "t3" in c.entries)

        // Имя то же, пусть и в другом регистре, — описания не трогаются.
        val same = RecordEdits.savePerson(book(listOf(anya)), "a", "аня", "жена", "", null, listOf(7), today, t0 + 2, ids("x"), entries = listOf(mine)).first
        assertTrue(same.entries.isEmpty())
    }

    @Test
    fun `имя → есть ли день рождения и люди для Поделиться`() {
        val mama = person("b", "Мама")
        val gone = person("c", "Бывший", deleted = true)
        val first = RecordEdits.savePerson(book(), null, "Аня", "жена", "", RecordEdits.Birthday(11, 29, null), listOf(7, 1), today, t0, ids("a", "e")).first
        val birthday = first.birthday("a")
        val entries = first.entries.values.toList() + birthday.copy(id = "x", personId = "c", deleted = true)
        val b = book(first.people.values.toList() + mama + gone, entries)
        assertEquals(mapOf("Аня" to true, "Мама" to false), RecordEdits.peopleBirthdays(b))
        // Сортировка по имени, удалённые не передаются, год неизвестен — null.
        val shared = RecordEdits.sharedPeople(b, listOf("b", "a", "c"))
        assertEquals(listOf("Аня", "Мама"), shared.map { it.name })
        assertEquals(SharedPerson("Аня", Relation.WIFE.name, "", 11, 29, null, listOf(7, 1)), shared[0])
        assertEquals(SharedPerson("Мама", Relation.OTHER.name, "", null, null, null, emptyList()), shared[1])
        assertEquals(RecordEdits.Birthday(11, 29, null), RecordEdits.birthdayOf(entries, "a"))
        assertNull(RecordEdits.birthdayOf(entries, "b"))
        // День рождения удалённого человека не считается.
        assertNull(RecordEdits.birthdayOf(entries, "c"))
    }

    @Test
    fun `импорт — новых целиком, своим только день рождения, прочее пропускается`() {
        val mama = person("b", "Мама")
        val papa = person("c", "Папа")
        val papas = RecordEdits.savePerson(book(listOf(papa)), "c", "Папа", "друг", "", RecordEdits.Birthday(3, 4, 1960), listOf(7), today, t0, ids("d")).first
        val items = listOf(
            SharedPerson("Аня", "жена", "любит кофе", 11, 9, 1997),
            SharedPerson("мама", "", "", 3, 8),
            SharedPerson("Папа", "", "", 3, 4, 1960),
            SharedPerson("Аня", "", ""),
        )
        val (c, done) = RecordEdits.importPeople(book(listOf(mama, papa), papas.entries.values.toList()), items, today, t0 + 1, ids("e", "f", "g"))
        assertEquals(2, done)
        assertEquals(setOf("e", "b"), c.people.keys)
        assertEquals("Аня", c.people.getValue("e").name)
        assertEquals(Relation.WIFE.name, c.people.getValue("e").relation)
        assertEquals("Мама", c.people.getValue("b").name)
        assertFalse(c.people.getValue("b").deleted)
        val anya = c.birthday("e")
        assertEquals(LocalDate.of(2026, 11, 9).toEpochDay(), anya.dueDay)
        assertEquals(1997, anya.birthYear)
        // Без своих напоминаний — за неделю и за день.
        assertEquals("7,1", anya.remindDays)
        val mamaBirthday = c.birthday("b")
        assertEquals(LocalDate.of(2027, 3, 8).toEpochDay(), mamaBirthday.dueDay)
        assertNull(mamaBirthday.birthYear)
        // День рождения папы не перезаписывается.
        assertTrue(c.entries.values.none { it.personId == "c" })
    }

    @Test
    fun `подарок — поля из редактора, та же запись при правке, статус отдельно`() {
        val c = RecordEdits.saveGift(null, "g", RecordEdits.GiftDraft("  Шарф  ", "a", "b", " 1500 ₽ ", "  ", GiftStatus.IDEA, "красный"), t0)
        val gift = c.entries.getValue("g")
        assertEquals(EntryType.GIFT.name, gift.type)
        assertEquals("Шарф", gift.title)
        assertEquals("a", gift.personId)
        assertEquals("b", gift.occasionId)
        assertEquals("1500 ₽", gift.price)
        assertNull(gift.link)
        assertEquals(GiftStatus.IDEA.name, gift.giftStatus)
        assertEquals("красный", gift.body)
        assertEquals(TaskStatus.OPEN.name, gift.status)
        assertEquals(t0, gift.createdAt)

        val edited = RecordEdits.saveGift(gift, "g", RecordEdits.GiftDraft("Шарф и варежки", "a", null, "", "https://example.com", GiftStatus.BOUGHT), t0 + 1)
            .entries.getValue("g")
        assertEquals("g", edited.id)
        assertEquals(t0, edited.createdAt)
        assertEquals("https://example.com", edited.link)
        assertNull(edited.occasionId)
        assertEquals("", edited.body)
        assertEquals(GiftStatus.GIVEN.name, RecordEdits.setGiftStatus(edited, GiftStatus.GIVEN, t0 + 2).entries.getValue("g").giftStatus)
    }

    @Test
    fun `план — горизонт и теги, та же запись при правке`() {
        val plan = RecordEdits.savePlan(null, "p", "  Прочитать «Войну и мир»  ", "зимой", PlanScope.Month(2026, 12), listOf("#Книги", "книги"), t0).entries.getValue("p")
        assertEquals(EntryType.PLAN.name, plan.type)
        assertEquals("Прочитать «Войну и мир»", plan.title)
        assertEquals("зимой", plan.body)
        assertEquals("2026-12", plan.planScope)
        assertEquals("книги", plan.tags)
        assertNull(plan.dueDay)
        val someday = RecordEdits.savePlan(plan, "p", "Прочитать", "", PlanScope.Someday, emptyList(), t0 + 1).entries.getValue("p")
        assertEquals("p", someday.id)
        assertEquals("someday", someday.planScope)
        assertEquals("", someday.tags)
    }

    @Test
    fun `праздник — каждый год на ближайшую дату, тот же при правке, выключение хранит данные`() {
        val holiday = RecordEdits.saveHoliday(null, "h", "  День свадьбы  ", 7, 1, listOf(1), today, t0).entries.getValue("h")
        assertEquals(EntryType.HOLIDAY.name, holiday.type)
        assertEquals("День свадьбы", holiday.title)
        assertEquals("yearly 07-01", holiday.repeatRule)
        assertEquals(LocalDate.of(2027, 7, 1).toEpochDay(), holiday.dueDay)
        assertEquals(holiday.dueDay!!, holiday.originalDay!!)
        assertEquals(holiday.dueDay!!, holiday.repeatAnchor!!)
        assertEquals("1", holiday.remindDays)
        val moved = RecordEdits.saveHoliday(holiday, "h", "День свадьбы", 11, 5, listOf(3, 1), today, t0 + 1).entries.getValue("h")
        assertEquals("h", moved.id)
        assertEquals(LocalDate.of(2026, 11, 5).toEpochDay(), moved.dueDay)
        assertEquals("3,1", moved.remindDays)
        val off = RecordEdits.setDisabled(moved, true, t0 + 2).entries.getValue("h")
        assertTrue(off.disabled)
        assertEquals("День свадьбы", off.title)
        assertFalse(RecordEdits.setDisabled(off, false, t0 + 3).entries.getValue("h").disabled)
    }

    @Test
    fun `встроенные праздники — только недостающие, с напоминанием за день`() {
        val all = Holidays.RU.map { it.entryId }.toSet()
        assertTrue(RecordEdits.seedHolidays(all, today, t0).isEmpty)
        val have = all.take(3).toSet()
        val c = RecordEdits.seedHolidays(have, today, t0)
        assertEquals(all - have, c.entries.keys)
        for (e in c.entries.values) {
            assertEquals(EntryType.HOLIDAY.name, e.type)
            assertEquals("1", e.remindDays)
            assertTrue(e.dueDay!! >= today)
            assertEquals(e.dueDay, e.originalDay!!)
            // Встроенные — «всегда были»: фиксированное древнее время, одно на всех устройствах. С временем создания
            // у каждого устройства своё, и два телефона месяцами спорили бы, чей праздник новее.
            assertEquals(RecordEdits.SEEDED_AT, e.createdAt)
            assertEquals(RecordEdits.SEEDED_AT, e.updatedAt)
        }
        assertTrue(RecordEdits.SEEDED_AT < LocalDate.of(2000, 1, 1).toEpochDay() * 86_400_000L)
    }

    @Test
    fun `список — новый в конце порядка, удалённый оживает на своём месте`() {
        val list = RecordEdits.saveList(null, "l", "  дом  ", ListColor.BLUE, lastOrder = 3, t0).lists.getValue("l")
        assertEquals("дом", list.name)
        assertEquals(ListColor.BLUE.name, list.color)
        assertEquals(4, list.sortOrder)
        assertFalse(list.deleted)
        assertEquals(t0, list.createdAt)

        val gone = list.copy(sortOrder = 2, deleted = true, updatedAt = t0 + 5)
        val revived = RecordEdits.saveList(gone, "l", "Дом", ListColor.RED, lastOrder = 9, t0 + 6).lists.getValue("l")
        assertFalse(revived.deleted)
        assertEquals(2, revived.sortOrder)
        assertEquals(ListColor.RED.name, revived.color)
    }

    @Test
    fun `список по имени — похожий или новый, в конце порядка даже после удалённых`() {
        val home = ListEntity("l1", "Дом", ListColor.RED.name, 0, createdAt = t0, updatedAt = t0)
        val gone = ListEntity("l2", "Прошлое", ListColor.RED.name, 5, createdAt = t0, updatedAt = t0, deleted = true)
        val (found, id) = RecordEdits.listIdFor(listOf(home, gone), "дом", t0 + 1, ids("x"))
        assertEquals("l1", id)
        assertTrue(found.isEmpty)

        val (created, newId) = RecordEdits.listIdFor(listOf(home, gone), "работа", t0 + 1, ids("l3"))
        assertEquals("l3", newId)
        val work = created.lists.getValue("l3")
        assertEquals("Работа", work.name)
        // Цвет — не как у живого «Дома».
        assertFalse(work.color == ListColor.RED.name)
        assertEquals(6, work.sortOrder)
        assertEquals(t0 + 1, work.createdAt)
    }

    @Test
    fun `удаление списка — записи остаются без списка, включая удалённые`() {
        val list = ListEntity("l1", "Дом", ListColor.RED.name, 0, createdAt = t0, updatedAt = t0)
        val a = TaskEdits.create(TaskDraft("Краска", day = today), t0, "a").entries.getValue("a").copy(listId = "l1")
        val b = a.copy(id = "b", listId = "l1", deleted = true)
        val c = RecordEdits.deleteList(list, listOf(a, b), t0 + 1)
        assertTrue(c.lists.getValue("l1").deleted)
        assertEquals(t0 + 1, c.lists.getValue("l1").updatedAt)
        assertEquals(setOf("a", "b"), c.entries.keys)
        assertNull(c.entries.getValue("a").listId)
        // Время записи прежнее: следствие удаления, а не правка.
        assertEquals(t0, c.entries.getValue("a").updatedAt)
        assertNull(c.entries.getValue("b").listId)
        assertTrue(c.entries.getValue("b").deleted)
        assertTrue(c.people.isEmpty())
    }

    @Test
    fun `важная дата — запись момента с периодом, та же при правке`() {
        val m = RecordEdits.saveMoment(null, "m", "  Отпуск  ", "море", today, today + 16, listOf("#Отпуск"), t0, group = "отпуска").entries.getValue("m")
        assertEquals(EntryType.MOMENT.name, m.type)
        assertEquals("Отпуск", m.title)
        assertEquals("море", m.body)
        assertEquals(today, m.momentDay)
        assertEquals(today + 16, m.momentEnd)
        assertEquals("Отпуска", m.momentGroup)
        assertEquals("отпуск", m.tags)
        assertNull(m.dueDay)
        assertEquals(today + 16, m.toMoment()!!.end)
        // Период «по настоящее время» — без конца.
        val ongoing = RecordEdits.saveMoment(m, "m", "Отпуск", "море", today, today + 16, emptyList(), t0 + 1, ongoing = true).entries.getValue("m")
        assertNull(ongoing.momentEnd)
        assertEquals("m", ongoing.id)
    }

    @Test
    fun `привычка — новая с сегодняшнего дня, правка той же записи`() {
        val habit = RecordEdits.saveHabit(null, "h", "  Зарядка  ", RepeatRule.parse("weekly mon,wed"), 8 * 60, today, t0).entries.getValue("h")
        assertEquals(EntryType.HABIT.name, habit.type)
        assertEquals("Зарядка", habit.title)
        assertEquals("weekly mon,wed", habit.repeatRule)
        assertEquals(today, habit.repeatAnchor)
        assertEquals(8 * 60, habit.timeMinutes)
        assertEquals(t0, habit.createdAt)
        // Ведётся с того дня, с которого велись отметки, — правка это не сбрасывает.
        val edited = RecordEdits.saveHabit(habit, "h", "Зарядка", null, null, today + 5, t0 + 1).entries.getValue("h")
        assertEquals(today, edited.repeatAnchor)
        assertNull(edited.repeatRule)
        assertNull(edited.timeMinutes)
        assertEquals(t0, edited.createdAt)
    }

    @Test
    fun `отметка привычки — событие за день, снятие — надгробие, будущий день не отмечается`() {
        val habit = RecordEdits.saveHabit(null, "h", "Зарядка", null, null, today, t0).entries.getValue("h")
        val c = RecordEdits.toggleHabit(habit, today, today, null, t0 + 1)!!
        val e = c.added.single()
        assertEquals(JournalEvent.DONE, e.event)
        assertEquals("h", e.entryId)
        assertEquals(today, e.day)
        assertEquals(t0 + 1, e.at)
        assertEquals(EntryType.HABIT.name, e.kind)
        assertEquals(habit.priority, e.priority)
        assertEquals(today, e.occurrenceDay)
        assertTrue(e.onTime)
        assertTrue(c.entries.isEmpty())

        val at = java.time.Instant.parse("2026-12-01T22:15:00Z").toEpochMilli()
        val marks = RecordEdits.habitMarks(listOf(e.copy(at = at + 60000), e.copy(at = at)), java.time.ZoneOffset.ofHours(3))
        assertEquals(75, marks[habit.id]?.get(today))
        val mark = e.copy(id = 9)
        val off = RecordEdits.toggleHabit(habit, today, today, mark, t0 + 2)!!
        assertEquals(listOf(mark), off.removed)
        val tomb = off.added.single()
        assertEquals(JournalEvent.removed(JournalEvent.DONE), tomb.event)
        assertFalse(tomb.onTime)

        // Вчерашний день отмечается, но не считается «вовремя».
        assertNull(RecordEdits.toggleHabit(habit, today - 1, today, null, t0 + 3))
        assertFalse(RecordEdits.toggleHabit(habit, today, today + 1, null, t0 + 3)!!.added.single().onTime)
        // Ошибочную старую отметку можно снять.
        assertTrue(RecordEdits.setHabit(habit, today - 1, today, false, mark.copy(day = today - 1), t0 + 3) != null)
        assertNull(RecordEdits.toggleHabit(habit, today + 1, today, null, t0 + 3))
    }

    @Test
    fun `фокус — минуты в событии журнала, с задачей и без`() {
        val task = TaskEdits.create(TaskDraft("Отчёт", day = today), t0, "t").entries.getValue("t").copy(priority = Priority.HIGH.level)
        val c = RecordEdits.logFocus(task, "t", 25, t0 + 60_000, today)!!
        val e = c.added.single()
        assertEquals(JournalEvent.FOCUS, e.event)
        assertEquals("t", e.entryId)
        assertEquals(25, e.rollovers)
        assertEquals(t0 + 60_000, e.at)
        assertEquals(today, e.day)
        assertEquals(EntryType.ONE_TIME.name, e.kind)
        assertEquals(Priority.HIGH.level, e.priority)
        assertTrue(c.entries.isEmpty())

        val noTask = RecordEdits.logFocus(null, null, 12, t0, today - 1)!!.added.single()
        assertEquals("focus", noTask.entryId)
        assertEquals(JournalEvent.FOCUS, noTask.kind)
        assertEquals(Priority.NORMAL.level, noTask.priority)
        assertEquals(today - 1, noTask.day)
        // Ссылка на задачу, которой нет, — как без задачи; минут нет — ничего не записывается.
        assertEquals(JournalEvent.FOCUS, RecordEdits.logFocus(null, "gone", 5, t0, today)!!.added.single().kind)
        assertNull(RecordEdits.logFocus(null, null, 0, t0, today))
        assertNull(RecordEdits.logFocus(task, "t", -5, t0, today))
    }

    @Test
    fun `вложение — добавляется к записи и убирается, лимиты — ошибка`() {
        val task = TaskEdits.create(TaskDraft("Отчёт", day = today), t0, "t").entries.getValue("t")
        val (first, a) = RecordEdits.addAttachment(task, "../Отчёт.pdf", 1000, used = 0, id = "ab12cd34", now = t0 + 1)
        assertEquals(Attachment("ab12cd34", "Отчёт.pdf"), a)
        assertEquals("ab12cd34/Отчёт.pdf", first.entries.getValue("t").attachments)
        assertEquals(t0 + 1, first.entries.getValue("t").updatedAt)

        val (second, b) = RecordEdits.addAttachment(first.entries.getValue("t"), "photo.jpg", 500, used = 1000, id = "x", now = t0 + 2)
        assertEquals(listOf(a, b), Attachments.parse(second.entries.getValue("t").attachments))

        val (removed, gone) = RecordEdits.removeAttachment(second.entries.getValue("t"), "ab12cd34", t0 + 3)
        assertEquals(a, gone)
        assertEquals(listOf(b), Attachments.parse(removed.entries.getValue("t").attachments))
        val (last, bGone) = RecordEdits.removeAttachment(removed.entries.getValue("t"), b.id, t0 + 4)
        assertEquals(b, bGone)
        assertNull(last.entries.getValue("t").attachments)

        // Нет такого вложения — ничего не делать.
        val (none, missing) = RecordEdits.removeAttachment(second.entries.getValue("t"), "zzz", t0 + 5)
        assertNull(missing)
        assertTrue(none.isEmpty)
        // Больше 10 МБ — ошибка; больше 50 МБ всего — тоже.
        assertThrows(IllegalArgumentException::class.java) { RecordEdits.addAttachment(task, "big", Attachments.MAX_BYTES + 1, 0, "x", t0) }
        assertThrows(IllegalArgumentException::class.java) { RecordEdits.addAttachment(task, "big", Attachments.MAX_BYTES, Attachments.MAX_TOTAL_BYTES, "x", t0) }
        RecordEdits.addAttachment(task, "ok", Attachments.MAX_BYTES, Attachments.MAX_TOTAL_BYTES - Attachments.MAX_BYTES, "x", t0)
    }

    @Test
    fun `события журнала переноса — ночь за ночью, день события и его время`() {
        val start = { day: Long -> day * 86_400_000L }
        // Разовая висела три ночи: по событию на каждую, счётчик растёт от сохранённого.
        val one = TaskEdits.create(TaskDraft("Отчёт", day = today - 3), t0, "1").entries.getValue("1")
        val events = one.rolloverEvents(Rollover.apply(one.toSnapshot()!!, today, null)!!, start)
        assertEquals(listOf("ROLLED", "ROLLED", "ROLLED"), events.map { it.event })
        assertEquals(listOf(today - 3, today - 2, today - 1), events.map { it.day })
        assertEquals(listOf(1, 2, 3), events.map { it.rollovers })
        assertEquals(listOf(today - 3L), events.map { it.occurrenceDay }.distinct())
        assertEquals(listOf(start(today - 2), start(today - 1), start(today)), events.map { it.at })
        assertEquals(EntryType.ONE_TIME.name, events[0].kind)
        assertEquals("1", events[0].entryId)
        // Переносить нечего — пусто.
        assertTrue(one.rolloverEvents(RolloverResult(one.toSnapshot()!!, emptyList()), start).isEmpty())

        // «По понедельникам» с понедельника девять дней назад: тот повтор висел шесть ночей и закрыт пропуском, новый висит две.
        val weekly = TaskEdits.create(TaskDraft("Отчёт", day = today - 9, repeat = RepeatRule.parse("weekly mon")), t0, "3").entries.getValue("3")
        val w = weekly.rolloverEvents(Rollover.apply(weekly.toSnapshot()!!, today, weekly.schedule)!!, start)
        assertEquals(
            listOf("ROLLED", "ROLLED", "ROLLED", "ROLLED", "ROLLED", "ROLLED", "MISSED", "ROLLED", "ROLLED"),
            w.map { it.event },
        )
        // Событие относится к ночи, которая не выполнена: toDay - 1; время — граница следующего дня.
        assertEquals((today - 9 until today - 3).toList(), w.take(6).map { it.day })
        assertEquals((1..6).toList(), w.take(6).map { it.rollovers })
        assertEquals(listOf(today - 9L), w.take(6).map { it.occurrenceDay }.distinct())
        assertEquals((today - 8L..today - 3L).map(start), w.take(6).map { it.at })
        val missed = w[6]
        assertEquals(JournalEvent.MISSED, missed.event)
        assertEquals(today - 9, missed.day)
        assertEquals(today - 9, missed.occurrenceDay)
        assertEquals(6, missed.rollovers)
        assertEquals(start(today - 2), missed.at)
        assertEquals(listOf(1, 2), w.drop(7).map { it.rollovers })
        assertEquals(listOf(today - 2L), w.drop(7).map { it.occurrenceDay }.distinct())
        assertEquals(listOf(today - 2L, today - 1L), w.drop(7).map { it.day })
        assertEquals(listOf(start(today - 1), start(today)), w.drop(7).map { it.at })

        // Праздник — событие, а не задача: в журнал не попадает.
        val holiday = RecordEdits.saveHoliday(null, "h", "День", 1, 1, listOf(1), today - 400, t0).entries.getValue("h")
        assertTrue(holiday.rolloverEvents(Rollover.apply(holiday.toSnapshot()!!, today, holiday.schedule)!!, start).isEmpty())
    }

    @Test fun ambiguousRenameDoesNotGuessOwner() {
        val people = listOf(person("a", "Аня"), person("b", "Аня"))
        val n = EntryEntity("n", "NOTE", "Склад", "[[Аня]]", createdAt = t0, updatedAt = t0)
        val result = RecordEdits.savePerson(book(people), "a", "Мария", "FRIEND", "", null, emptyList(), today, t0, ids("new"), listOf(n))
        assertFalse(result.first.entries.containsKey("n"))
    }

    @Test fun staleGiftCannotOverwriteDeletion() {
        val owner = person("a", "Аня")
        val item = EntryEntity("g", "GIFT", "Цветы", personId = owner.id, createdAt = t0, updatedAt = t0)
        RecordEdits.checkGift(null, null, owner)
        RecordEdits.checkGift(item.id, item, owner)
        assertThrows(IllegalArgumentException::class.java) { RecordEdits.checkGift(item.id, item.copy(deleted = true), owner) }
        assertThrows(IllegalArgumentException::class.java) { RecordEdits.checkGift(item.id, null, owner) }
        assertThrows(IllegalArgumentException::class.java) { RecordEdits.checkGift(null, null, owner.copy(deleted = true)) }
    }

    @Test fun giftStatusStopsAtGiven() {
        assertEquals(GiftStatus.BOUGHT, GiftStatus.IDEA.next())
        assertEquals(GiftStatus.GIVEN, GiftStatus.BOUGHT.next())
        assertNull(GiftStatus.GIVEN.next())
    }
}
