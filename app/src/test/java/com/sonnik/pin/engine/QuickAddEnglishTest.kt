package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Английские слова в быстром добавлении понимаются всегда — каким бы ни был язык интерфейса. Тесты идут при русском
 * языке (значение по умолчанию в тестах), кроме последнего, который ставит английский и возвращает русский обратно.
 */
class QuickAddEnglishTest {
    // Воскресенье, 1 ноября 2026.
    private val today = LocalDate.of(2026, 11, 1).toEpochDay()
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day).toEpochDay()

    private fun parse(s: String) = QuickAdd.parse(s, today)

    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `относительные дни и «через»`() {
        assertEquals(QuickDraft("Buy milk", today + 1, recognized = listOf("tomorrow")), parse("tomorrow buy milk"))
        assertEquals(QuickDraft("Buy milk", today + 1, list = "home", recognized = listOf("tomorrow")), parse("tomorrow buy milk @home"))
        assertEquals(today + 2, parse("day after tomorrow report").day)
        assertEquals("Report", parse("day after tomorrow report").title)
        assertEquals(today, parse("Today workout").day)
        assertEquals("Workout", parse("Today workout").title)
        assertEquals(today - 1, parse("yesterday call").day)
        assertEquals(today, parse("just a task").day)
        assertEquals(today + 3, parse("in 3 days water the plants").day)
        assertEquals("Water the plants", parse("in 3 days water the plants").title)
        assertEquals(today + 14, parse("in 2 weeks doctor").day)
        assertEquals(today + 7, parse("in a week call").day)
        assertEquals(today + 7, parse("in one week call").day)
        assertEquals(d(12, 1), parse("in a month renew").day)
        assertEquals(d(4, 1, 2027), parse("in 5 months renew").day)
        assertEquals(today + 7, parse("next week call").day)
        assertEquals(d(12, 1), parse("next month renew").day)
        // «через неделю» не съедает «next»: фраза целиком уходит в дату.
        assertEquals("Call", parse("next week call").title)
    }

    @Test
    fun `дни недели — ближайший, next — строго вперёд`() {
        assertEquals(d(11, 6), parse("on friday call mom").day)
        assertEquals("Call mom", parse("on friday call mom").title)
        assertEquals(d(11, 6), parse("Friday call mom").day)
        assertEquals(d(11, 6), parse("friday call mom").day)
        assertEquals(d(11, 3), parse("this tuesday dentist").day)
        assertEquals(today, parse("Sunday rest").day) // сегодня воскресенье
        assertEquals(today + 7, parse("next sunday rest").day) // в сам день — через неделю
        assertEquals(today + 1, parse("next monday meeting").day)
        assertEquals(d(11, 6), parse("next friday meeting").day) // пятница этой недели
        assertEquals(d(11, 3), parse("Tue dentist").day) // краткое — с большой буквы
        assertEquals(d(11, 3), parse("on tue dentist").day) // …или после предлога
        assertEquals(d(11, 5), parse("Thurs dentist").day) // 5 ноября — четверг
        // Краткое с маленькой буквы без предлога — обычное слово, не день недели.
        assertEquals(today, parse("I sat there").day)
        assertEquals("I sat there", parse("I sat there").title)
        assertEquals("Sunrise walk", parse("sunrise walk").title)
        // Первый по положению: «on monday or on tuesday» — понедельник.
        assertEquals(d(11, 2), parse("on monday or on tuesday call").day)
        assertEquals("Or on tuesday call", parse("on monday or on tuesday call").title)
    }

    @Test
    fun `даты с месяцем словом`() {
        assertEquals(d(12, 12), parse("Dec 12 report").day)
        assertEquals("Report", parse("Dec 12 report").title)
        assertEquals(d(12, 12), parse("december 12th report").day)
        assertEquals(d(12, 12), parse("12 December report").day)
        assertEquals(d(12, 12), parse("12th of December report").day)
        assertEquals(d(11, 12), parse("on Nov 12 report").day)
        assertEquals(d(1, 1, 2027), parse("Jan 1 fireworks").day)
        assertEquals(d(3, 8, 2028), parse("March 8 2028 flowers").day)
        assertEquals(d(3, 8, 2028), parse("March 8, 2028 flowers").day)
        assertEquals(d(10, 5, 2027), parse("Oct 5 inspection").day) // уже прошло — в следующем году
        assertEquals(d(9, 9, 2027), parse("Sept 9 inspection").day)
        // «may» с маленькой буквы — обычное слово: «3 may be enough» — не дата.
        assertEquals(today, parse("3 may be enough").day)
        assertEquals("3 may be enough", parse("3 may be enough").title)
        assertEquals(today, parse("may 5 people come").day)
        // «May» с большой — месяц.
        assertEquals(d(5, 5, 2027), parse("May 5 picnic").day)
    }

    @Test
    fun `время — at 5pm, 17-00, noon, словами и частями суток`() {
        val q = parse("tomorrow at 5pm call mom")
        assertEquals(today + 1, q.day)
        assertEquals(17 * 60, q.timeMinutes)
        assertEquals("Call mom", q.title)
        assertEquals(listOf("tomorrow", "at 5pm"), q.recognized)
        assertEquals(17 * 60 + 30, parse("at 5:30 pm meeting").timeMinutes)
        assertEquals("Meeting", parse("at 5:30 pm meeting").title)
        assertEquals(17 * 60, parse("call at 17:00").timeMinutes)
        assertEquals(9 * 60, parse("call at 9").timeMinutes)
        assertEquals(17 * 60, parse("5pm call").timeMinutes)
        assertEquals(5 * 60, parse("5 am flight").timeMinutes)
        assertEquals(0, parse("12am deadline").timeMinutes)
        assertEquals(12 * 60, parse("12pm lunch").timeMinutes)
        assertEquals(12 * 60, parse("at noon lunch").timeMinutes)
        assertEquals("Lunch", parse("at noon lunch").title)
        assertEquals(0, parse("midnight train").timeMinutes)
        assertEquals(18 * 60, parse("at six in the evening call mom").timeMinutes)
        assertEquals("Call mom", parse("at six in the evening call mom").title)
        assertEquals(11 * 60, parse("at 11 in the morning coffee").timeMinutes)
        assertEquals(15 * 60, parse("meeting at 3 in the afternoon").timeMinutes)
        assertEquals(22 * 60, parse("at 10 at night sleep").timeMinutes)
        assertEquals(6 * 60, parse("at six o'clock tea").timeMinutes)
        assertEquals(9 * 60, parse("at nine tea").timeMinutes)
        assertEquals(6 * 60, parse("6 o'clock tea").timeMinutes)
        assertEquals(7 * 60 + 5, parse("workout 7:05").timeMinutes)
        // Без «at» число словами — не время; «at 3 days» — тоже.
        assertNull(parse("buy three bananas").timeMinutes)
        assertEquals("Buy three bananas", parse("buy three bananas").title)
        assertNull(parse("at 3 days notice").timeMinutes)
        assertEquals("At 3 days notice", parse("at 3 days notice").title)
    }

    @Test
    fun `теги, список и важность — те же, что в русском разборе`() {
        val q = parse("tomorrow at 18:30 call mom ! #family #calls @home")
        assertEquals(today + 1, q.day)
        assertEquals(18 * 60 + 30, q.timeMinutes)
        assertEquals(Priority.HIGH, q.priority)
        assertEquals(listOf("family", "calls"), q.tags)
        assertEquals("home", q.list)
        assertEquals("Call mom", q.title)
    }

    @Test
    fun `подсветка английских фраз — время отличается от даты`() {
        val input = "tomorrow at 5pm call mom"
        // «tomorrow» — 8 знаков с позиции 0, «at 5pm» — 6 знаков с позиции 9.
        assertEquals(
            listOf(QuickAdd.QuickMark(0, 8, QuickAdd.QuickMarkKind.DATE), QuickAdd.QuickMark(9, 15, QuickAdd.QuickMarkKind.TIME)),
            QuickAdd.marks(input, parse(input)),
        )
        val words = "next friday at six in the evening call"
        // «at six in the evening» — 21 знак с позиции 12.
        assertEquals(
            listOf(QuickAdd.QuickMark(0, 11, QuickAdd.QuickMarkKind.DATE), QuickAdd.QuickMark(12, 33, QuickAdd.QuickMarkKind.TIME)),
            QuickAdd.marks(words, parse(words)),
        )
    }

    @Test
    fun `английский интерфейс — разбор тот же, пояснение по-английски`() {
        Strings.setLang(Lang.EN)
        val q = parse("tomorrow at 18:30 call mom ! #family @home")
        assertEquals(today + 1, q.day)
        assertEquals(18 * 60 + 30, q.timeMinutes)
        assertEquals("Call mom", q.title)
        assertEquals("tomorrow, 18:30, important, #family, list “home”", QuickAdd.describe(q, today))
        // 12 декабря 2026 — суббота: день в пояснении относительный, как по-русски «сб, 12 декабря».
        assertEquals("Sat, December 12", QuickAdd.describe(parse("Dec 12 report"), today))
    }

    @Test
    fun `русские фразы не стали английскими — английский интерфейс не мешает русскому разбору`() {
        Strings.setLang(Lang.EN)
        val q = QuickAdd.parse("завтра в 18:30 позвонить маме ! #семья @дом", today)
        assertEquals(today + 1, q.day)
        assertEquals(18 * 60 + 30, q.timeMinutes)
        assertEquals(listOf("семья"), q.tags)
        assertEquals("дом", q.list)
        assertEquals("Позвонить маме", q.title)
    }
}
