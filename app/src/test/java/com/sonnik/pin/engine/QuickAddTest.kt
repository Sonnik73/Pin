package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickAddTest {
    @Test
    fun `предметы, версии и интервалы остаются в названии`() {
        for (text in listOf("Купить 5 марок", "Скачать версию 1.10.3", "Купить 31.12.26 подарок",
            "Прочитать в 12 главе", "Лекция в 15 аудитории", "Каждые 2 дня зарядка", "Скидка 10.11%")) {
            val result = QuickAdd.parse(text, today)
            assertEquals(text, result.title)
            assertNull(result.timeMinutes)
            assertEquals(today, result.day)
        }
        assertEquals(14 * 60, QuickAdd.parse("Позвонить в 2 дня", today).timeMinutes)
        assertEquals("Позвонить", parse("10 июня 2027 г. позвонить").title)
        assertEquals("Галина", parse("10.06.2027 Галина").title)
    }

    // Воскресенье, 1 ноября 2026.
    private val today = LocalDate.of(2026, 11, 1).toEpochDay()
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day).toEpochDay()

    private fun parse(s: String) = QuickAdd.parse(s, today)

    @Test
    fun `относительные дни`() {
        assertEquals(QuickDraft("Купить хлеб", today + 1, recognized = listOf("завтра")), parse("завтра купить хлеб"))
        assertEquals(QuickDraft("Купить хлеб", today + 1, list = "дом", recognized = listOf("завтра")), parse("завтра купить хлеб @дом"))
        assertEquals(today + 2, parse("послезавтра отчёт").day)
        assertEquals(today, parse("Сегодня зарядка").day)
        assertEquals("Зарядка", parse("Сегодня зарядка").title)
        assertEquals(today, parse("просто задача").day)
        assertEquals(today + 3, parse("через 3 дня полить цветы").day)
        assertEquals(today + 14, parse("через 2 недели к врачу").day)
        assertEquals(today + 7, parse("через неделю созвон").day)
        assertEquals(d(12, 1), parse("через месяц продлить").day)
    }

    @Test
    fun `дни недели`() {
        assertEquals(d(11, 6), parse("в пятницу позвонить маме").day)
        assertEquals("Позвонить маме", parse("в пятницу позвонить маме").title)
        assertEquals(d(11, 2), parse("во вторник что-то").day - 1)
        assertEquals(today, parse("в воскресенье отдых").day)
        assertEquals(d(11, 4), parse("отчёт ср").day)
    }

    @Test
    fun `даты`() {
        assertEquals(d(11, 12), parse("12 ноября отчёт").day)
        assertEquals("Отчёт", parse("12 ноября отчёт").title)
        assertEquals(d(1, 1, 2027), parse("1 янв салют").day)
        assertEquals(d(10, 5, 2027), parse("5 октября техосмотр").day) // уже прошло — в следующем году
        assertEquals(d(3, 8, 2028), parse("8 марта 2028 цветы").day)
        assertEquals(d(11, 12), parse("12.11 сдать").day)
        assertEquals(d(2, 1, 2027), parse("сдать 01.02.2027").day)
    }

    @Test
    fun `время, важность и теги`() {
        val q = parse("завтра в 18:30 позвонить маме ! #семья #звонки")
        assertEquals(today + 1, q.day)
        assertEquals(18 * 60 + 30, q.timeMinutes)
        assertEquals(Priority.HIGH, q.priority)
        assertEquals(listOf("семья", "звонки"), q.tags)
        assertEquals("Позвонить маме", q.title)
        assertEquals(9 * 60, parse("в пятницу в 9 планёрка").timeMinutes)
        assertEquals(7 * 60 + 5, parse("зарядка 7:05").timeMinutes)
        assertNull(parse("купить 3 банана").timeMinutes)
        assertEquals("завтра, 18:30, важная, #семья, #звонки", QuickAdd.describe(q, today))
    }

    @Test
    fun `числа в названии не путаются с датой`() {
        val q = parse("в 12 ноября встреча")
        assertEquals(d(11, 12), q.day)
        assertNull(q.timeMinutes)
        assertEquals("Встреча", q.title)
        assertEquals("Хлеб", parse("на завтра хлеб").title)
        assertEquals("Купить 2 кг яблок", parse("купить 2 кг яблок").title)
    }

    @Test
    fun `дробь — не дата, «в 2 экземплярах» — не время`() {
        // «1.5 кг» читалось как 1 мая: прошедшая дата уезжала на следующий год, а число пропадало из названия.
        assertEquals(today, parse("купить 1.5 кг муки").day)
        assertEquals("Купить 1.5 кг муки", parse("купить 1.5 кг муки").title)
        assertEquals(today, parse("труба 1.2 м").day)
        assertEquals("Труба 1.2 м", parse("труба 1.2 м").title)
        // Две цифры хоть в одной части — дата как прежде.
        assertEquals(d(11, 12), parse("12.11 сдать").day)
        assertEquals(d(11, 1), parse("1.11 отчёт").day)
        assertEquals(d(11, 5), parse("5.11 отчёт").day)
        assertEquals(d(2, 1, 2027), parse("сдать 01.02.2027").day)

        // «в 2 экземплярах», «в два раза», «в 3 слоя» — не время: число остаётся в названии.
        assertNull(parse("распечатать договор в 2 экземплярах").timeMinutes)
        assertEquals("Распечатать договор в 2 экземплярах", parse("распечатать договор в 2 экземплярах").title)
        assertNull(parse("увеличить взнос в два раза").timeMinutes)
        assertEquals("Увеличить взнос в два раза", parse("увеличить взнос в два раза").title)
        assertNull(parse("покрасить в 3 слоя").timeMinutes)
        assertNull(parse("оплата в 2 месяца").timeMinutes)
        // Время — как прежде.
        assertEquals(18 * 60, parse("в 18 позвонить").timeMinutes)
        assertEquals(2 * 60, parse("в 2 часа разбудить").timeMinutes)
    }

    @Test
    fun `два дня недели, 29 февраля, «12 ночи» и год вне диапазона`() {
        // Воскресенье 1 ноября: «в пятницу или в понедельник» — пятница 6-го (первая по строке), а не понедельник 2-го.
        assertEquals(d(11, 6), parse("в пятницу или в понедельник позвонить").day)
        assertEquals("Или в понедельник позвонить", parse("в пятницу или в понедельник позвонить").title)
        // 29 февраля набрали за два года до високосного — находится, а не остаётся в названии.
        assertEquals(d(2, 29, 2028), parse("29 февраля открытка").day)
        assertEquals("Открытка", parse("29 февраля открытка").title)
        // «12 ночи» — полночь, а не полдень.
        assertEquals(0, parse("в 12 ночи разбудить").timeMinutes)
        assertEquals("Разбудить", parse("в 12 ночи разбудить").title)
        // Год вне диапазона поля даты — не дата: задача на сегодня, число в названии.
        assertEquals(today, parse("1.1.1899 забрать посылку").day)
        assertEquals("1.1.1899 забрать посылку", parse("1.1.1899 забрать посылку").title)
        assertEquals(d(1, 1, 1900), parse("1.1.1900 забрать посылку").day)
    }

    @Test
    fun `подсветка — позиции распознанного в исходной строке`() {
        val input = "завтра в 18:30 позвонить маме ! #семья"
        val q = parse(input)
        val marks = QuickAdd.marks(input, q)
        // «завтра» — дата, «в 18:30» — время, «!» — важность, «#семья» — тег; всё в порядке следования.
        assertEquals(
            listOf(
                QuickAdd.QuickMark(0, 6, QuickAdd.QuickMarkKind.DATE),
                QuickAdd.QuickMark(7, 14, QuickAdd.QuickMarkKind.TIME),
                QuickAdd.QuickMark(30, 31, QuickAdd.QuickMarkKind.PRIORITY),
                QuickAdd.QuickMark(32, 38, QuickAdd.QuickMarkKind.TAG),
            ),
            marks,
        )
    }

    @Test
    fun `подсветка — предлог уходит в дату, повтор фразы не путается`() {
        val input = "на завтра завтра в 9 зарядка"
        val marks = QuickAdd.marks(input, parse(input))
        // Дата — «на завтра» (с предлогом) на первом вхождении; «завтра» в названии не трогаем.
        assertEquals(
            listOf(QuickAdd.QuickMark(0, 9, QuickAdd.QuickMarkKind.DATE), QuickAdd.QuickMark(17, 20, QuickAdd.QuickMarkKind.TIME)),
            marks,
        )
    }

    @Test
    fun `подсветка — без распознанного пусто, тег с заглавной находится`() {
        assertEquals(emptyList<QuickAdd.QuickMark>(), QuickAdd.marks("купить 3 банана", parse("купить 3 банана")))
        val input = "#Работа отчёт в пятницу"
        val marks = QuickAdd.marks(input, parse(input))
        assertEquals(QuickAdd.QuickMarkKind.TAG, marks.first { it.kind == QuickAdd.QuickMarkKind.TAG }.kind)
        assertEquals(0, marks.first { it.kind == QuickAdd.QuickMarkKind.TAG }.start)
    }

    @Test
    fun `время словами и частями суток`() {
        assertEquals(12 * 60, parse("в полдень обед").timeMinutes)
        assertEquals("Обед", parse("в полдень обед").title)
        assertEquals(0, parse("в полночь поезд").timeMinutes)
        assertEquals(18 * 60, parse("в шесть вечера позвонить маме").timeMinutes)
        assertEquals("Позвонить маме", parse("в шесть вечера позвонить маме").title)
        assertEquals(15 * 60, parse("встреча в три дня").timeMinutes)
        assertEquals(2 * 60, parse("в 2 ночи поезд").timeMinutes)
        assertEquals(23 * 60, parse("в 11 ночи сон").timeMinutes)
        assertEquals(11 * 60, parse("в 11 утра кофе").timeMinutes)
        val guests = parse("завтра в 6 вечера гостей")
        assertEquals(today + 1, guests.day)
        assertEquals(18 * 60, guests.timeMinutes)
        assertEquals("Гостей", guests.title)
        // Без «в» число в названии временем не становится.
        assertNull(parse("купить три банана").timeMinutes)
        assertEquals("Купить три банана", parse("купить три банана").title)
        assertNull(parse("стаж 5 дней").timeMinutes)
    }

    @Test
    fun `подсветка — время словами тоже время`() {
        val input = "в шесть вечера позвонить"
        val marks = QuickAdd.marks(input, parse(input))
        assertEquals(listOf(QuickAdd.QuickMark(0, 14, QuickAdd.QuickMarkKind.TIME)), marks)
    }

    @Test
    fun `тысячи тегов — один проход, и слитые «#а#б» режутся как раньше`() {
        val input = (1..3_000).joinToString(" ") { "#тег$it" } + " купить хлеб"
        val q = parse(input)
        assertEquals((1..3_000).map { "тег$it" }, q.tags)
        assertEquals("Купить хлеб", q.title)
        // Слитые теги: когда первый вырезан, перед вторым оказывается пробел — он тоже тег, как и раньше.
        assertEquals(listOf("а", "б", "в"), parse("#а#б#в купить").tags)
        assertEquals("Купить", parse("#а#б#в купить").title)
        // Цепочка обрывается там, где слова тега нет, — остаток остаётся в названии.
        assertEquals(listOf("а"), parse("#а# купить").tags)
        assertEquals("# купить", parse("#а# купить").title)
        assertEquals(listOf("работа", "дом"), parse("завтра #работа #дом отчёт").tags)
    }

    @Test
    fun submitKeepsOverridesOnlyForUnchangedText() {
        val shown = "Молоко"
        val draft = QuickAdd.parse(shown, today).copy(day = today + 3, priority = Priority.HIGH)
        assertEquals(draft, QuickAdd.forSubmit(shown, today, shown, draft))
        assertNull(QuickAdd.forSubmit("", today, shown, draft))
        val fresh = "Молоко завтра #дом"
        val expected = QuickAdd.parse(fresh, today)
        assertEquals(expected, QuickAdd.forSubmit(fresh, today, shown, draft))
        assertEquals(expected, QuickAdd.forSubmit(fresh, today, "", null))
    }
}
