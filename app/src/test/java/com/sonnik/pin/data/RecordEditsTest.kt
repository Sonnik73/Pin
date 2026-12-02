package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Общие правила остальных записей (RecordEdits) — один тест на телефон и Windows (desktop берёт этот файл как есть).

class RecordEditsTest {
    /** Среда, 4 ноября 2026. */
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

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

        // Удалённый человек с тем же id оживает, а не задаёт двойника.
        val revived = RecordEdits.savePerson(book(listOf(person("a", "Аня", deleted = true))), "a", "Аня", "жена", "", null, listOf(7), today, t0 + 4, ids("x")).first
        assertFalse(revived.people.getValue("a").deleted)
    }

    @Test
    fun `удаление человека — пометкой вместе с днём рождения и подарками, удалённое не трогается`() {
        val anya = person("a", "Аня")
        val birthday = RecordEdits.savePerson(book(listOf(anya)), "a", "Аня", "жена", "", RecordEdits.Birthday(11, 29, 1975), listOf(7, 1), today, t0, ids("b")).first
            .birthday("a")
        val gift = RecordEdits.saveGift(null, "c", RecordEdits.GiftDraft("Шарф", "a", null, "1500", "", GiftStatus.IDEA), t0).entries.getValue("c")
        val oldGift = gift.copy(id = "d", deleted = true, updatedAt = t0 - 100)
        val c = RecordEdits.deletePerson(anya, listOf(birthday, gift, oldGift), t0 + 1)
        assertTrue(c.people.getValue("a").deleted)
        assertEquals(t0 + 1, c.people.getValue("a").updatedAt)
        assertEquals(setOf("b", "c"), c.entries.keys)
        assertTrue(c.entries.getValue("b").deleted)
        assertTrue(c.entries.getValue("c").deleted)
        assertEquals("Шарф", c.entries.getValue("c").title)
        assertTrue(c.lists.isEmpty())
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
            assertEquals(t0, e.createdAt)
        }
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
        assertEquals(t0 + 1, c.entries.getValue("a").updatedAt)
        assertNull(c.entries.getValue("b").listId)
        assertTrue(c.entries.getValue("b").deleted)
        assertTrue(c.people.isEmpty())
    }
}
