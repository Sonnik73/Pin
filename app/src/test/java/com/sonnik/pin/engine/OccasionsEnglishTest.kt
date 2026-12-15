package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: поводы — строка ленты «Сегодня» с типом, ближайший день рождения, горизонт плана, названия
 * категорий людей и статусов подарка; русские названия категорий остаются данными при любом языке. После каждого теста
 * язык возвращается прежний. Русские строки проверяет `OccasionsTest`, `TagsTest`.
 */
class OccasionsEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    private val today = LocalDate.of(2026, 11, 1).toEpochDay()

    private fun birthday(inDays: Long, age: Int? = 30) =
        Occasion("b", EntryType.BIRTHDAY, "Masha", today + inDays, personId = "p", age = age)

    @Test
    fun `категории людей — на экране английские, в данных узнаются русские`() {
        assertEnglish(Relation.entries.map { it.title })
        assertEquals("wife", Relation.WIFE.title)
        assertEquals("husband", Relation.HUSBAND.title)
        assertEquals("relative", Relation.FAMILY.title)
        assertEquals("friend", Relation.FRIEND.title)
        assertEquals("colleague", Relation.COLLEAGUE.title)
        assertEquals("acquaintance", Relation.OTHER.title)
        // Что записано (имя enum, русское название, своя категория) — узнаётся так же, как при русском интерфейсе.
        assertEquals(Relation.HUSBAND, Relation.known("Муж"))
        assertEquals(Relation.WIFE, Relation.known("wife"))
        assertEquals("HUSBAND", Relation.key("Муж"))
        assertEquals("godfather", Relation.key("  Godfather "))
        assertEquals("husband", Relation.title("HUSBAND"))
        assertEquals("wife", Relation.title("жена"))
        assertEquals("godfather", Relation.title("godfather"))
        assertEquals("acquaintance", Relation.title(""))
        assertEquals(listOf("godfather", "trainer"), Relation.customOf(listOf("WIFE", "trainer", "godfather", "trainer", null)))
    }

    @Test
    fun `статус подарка и действие импорта`() {
        assertEnglish(GiftStatus.entries.map { it.title } + ImportAction.entries.map { it.title })
        assertEquals("idea", GiftStatus.IDEA.title)
        assertEquals("bought", GiftStatus.BOUGHT.title)
        assertEquals("given", GiftStatus.GIVEN.title)
        assertEquals("new", ImportAction.ADD.title)
        assertEquals("birthday will be added", ImportAction.ADD_BIRTHDAY.title)
        assertEquals("already exists", ImportAction.SKIP.title)
    }

    @Test
    fun `повод — событие ленты с типом, строка та же`() {
        val remind = { _: Occasion -> listOf(7, 1) }
        val in7 = Occasions.notices(listOf(birthday(7)), remind, emptyList(), today).single()
        val event = Occasions.event(in7)
        assertEquals("In 7 days", event.whenText)
        assertEquals("birthday: Masha, 30 years — buy a gift", event.what)
        assertEquals(DayEvent.Kind.BIRTHDAY, event.kind)
        assertEquals("In 7 days — birthday: Masha, 30 years — buy a gift", Occasions.describe(in7))
        assertEnglish(listOf(event.whenText, event.what, Occasions.describe(in7)))
        // Разделитель « — » между «когда» и «что» и слово birthday — на месте: строка разбирается обратно в то же событие.
        assertEquals(event, DayEvent.parse(Occasions.describe(in7)))

        // Подарок куплен — напоминание без «купить».
        val bought = listOf(GiftInfo("g", "b", "p", GiftStatus.BOUGHT, updatedAt = today * 86_400_000L))
        val in1 = Occasions.notices(listOf(birthday(1, age = 21)), remind, bought, today).single()
        assertFalse(in1.needGift)
        assertEquals(DayEvent("Tomorrow", "birthday: Masha, 21 years", DayEvent.Kind.BIRTHDAY), Occasions.event(in1))
        assertEquals("Tomorrow — birthday: Masha, 21 years", Occasions.describe(in1))

        // Праздник — повод для подарка, не день рождения.
        val holiday = Occasion("holiday-new-year", EntryType.HOLIDAY, "New Year", today + 3)
        val idea = listOf(GiftInfo("g", "holiday-new-year", "wife", GiftStatus.IDEA, updatedAt = null))
        val notice = Occasions.notices(listOf(holiday), { listOf(1) }, idea, today).single()
        val party = Occasions.event(notice)
        assertEquals(DayEvent("In 3 days", "New Year — buy a gift", DayEvent.Kind.GIFT), party)
        assertEquals(party, DayEvent.parse(Occasions.describe(notice)))
    }

    @Test
    fun `ближайший день рождения с возрастом`() {
        val nov1 = LocalDate.of(2026, 11, 1).toEpochDay()
        assertEquals("November 29, in 28 days · turning\u00A051", Occasions.nextBirthdayText(11, 29, 1975, nov1))
        assertEquals("November 1, today! · turning\u00A030", Occasions.nextBirthdayText(11, 1, 1996, nov1))
        // Уже прошёл в этом году — следующий, и возраст на него.
        assertEquals("January 4, in 64 days · turning\u00A030", Occasions.nextBirthdayText(1, 4, 1997, nov1))
        assertEquals("November 2, tomorrow", Occasions.nextBirthdayText(11, 2, null, nov1))
    }

    @Test
    fun `горизонт плана`() {
        assertEnglish(listOf("someday", "December 2026", "2027"))
        assertEquals("someday", PlanScope.describe(PlanScope.Someday))
        assertEquals("December 2026", PlanScope.describe(PlanScope.Month(2026, 12)))
        assertEquals("January 2027", PlanScope.describe(PlanScope.Month(2027, 1)))
        assertEquals("2027", PlanScope.describe(PlanScope.Year(2027)))
        // Строковая форма — данные.
        assertEquals("2026-03", PlanScope.format(PlanScope.Month(2026, 3)))
        assertEquals("someday", PlanScope.format(PlanScope.Someday))
        assertEquals(PlanScope.Month(2026, 3), PlanScope.parse("2026-03"))
    }

    @Test
    fun `русский вывод повода — прежний`() {
        Strings.setLang(Lang.RU)
        val in7 = Occasions.notices(listOf(birthday(7)), { listOf(7, 1) }, emptyList(), today).single()
        // Имя человека — данные, оно остаётся каким было.
        assertEquals("Через 7 дней — день рождения: Masha, 30 лет — купить подарок", Occasions.describe(in7))
        assertEquals(DayEvent("Через 7 дней", "день рождения: Masha, 30 лет — купить подарок", DayEvent.Kind.BIRTHDAY), Occasions.event(in7))
        assertEquals("жена", Relation.WIFE.title)
        assertEquals("декабрь 2026", PlanScope.describe(PlanScope.Month(2026, 12)))
        assertTrue(Relation.known("жена") == Relation.WIFE)
    }
}
