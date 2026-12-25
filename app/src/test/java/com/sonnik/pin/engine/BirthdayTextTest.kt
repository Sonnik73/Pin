package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class BirthdayTextTest {
    @Test
    fun `буква Г и проверка полного календарного года`() {
        val people = BirthdayText.parse("5 марта 1990 Галина\n5 марта Георгий\n5 марта 1990 г. Глеб", 2026)
        assertEquals(listOf("Галина", "Георгий", "Глеб"), people.people.map { it.name })
        val dates = BirthdayText.parse("2025-13-05 Анна\nИван 29.02.1999\nЛев 29.02\nАлла 29 февраля 2000", 2026)
        assertEquals(listOf(1, 2), dates.skipped)
        assertEquals(listOf("Лев", "Алла"), dates.people.map { it.name })
    }

    @Test
    fun `разные записи строк`() {
        val text = """
            # Дни рождения семьи
            Аня 10.11.1997
            Мама — 04.03
            10/11/1980 Серёга Иванов
            Вася: 5 марта 1990
            Петя 1.2.85
            Лена 31.02.2000
            просто строка
            Тётя Света, 21 июля
            Ваня 7 мая
        """.trimIndent()
        val r = BirthdayText.parse(text, currentYear = 2026)
        assertEquals(
            listOf(
                SharedPerson("Аня", month = 11, day = 10, year = 1997),
                SharedPerson("Мама", month = 3, day = 4),
                SharedPerson("Серёга Иванов", month = 11, day = 10, year = 1980),
                SharedPerson("Вася", month = 3, day = 5, year = 1990),
                SharedPerson("Петя", month = 2, day = 1, year = 1985),
                SharedPerson("Тётя Света", month = 7, day = 21),
                SharedPerson("Ваня", month = 5, day = 7),
            ),
            r.people,
        )
        // 31.02 — нет такой даты; «просто строка» — без даты.
        assertEquals(listOf(7, 8), r.skipped)
    }

    @Test
    fun `двузначный год`() {
        assertEquals(2005, BirthdayText.parse("Кирилл 01.01.05", 2026).people.single().year)
        assertEquals(1997, BirthdayText.parse("Аня 10.11.97", 2026).people.single().year)
    }

    @Test
    fun `дефис в имени, год первым, месяц позже в строке, американский порядок`() {
        // Дефис между частями имени — не разделитель: иначе «Анна-Мария» превращалась в «Анна Мария», и при повторном
        // импорте заводился двойник.
        assertEquals(SharedPerson("Анна-Мария", month = 3, day = 5, year = 1990), BirthdayText.parse("Анна-Мария 5.3.1990", 2026).people.single())
        // «1997-11-10» прежде читалось как «11-10»: имя «Аня 1997-», день рождения без года.
        assertEquals(SharedPerson("Аня", month = 11, day = 10, year = 1997), BirthdayText.parse("Аня 1997-11-10", 2026).people.single())
        // Первое «число и слово» — не месяц: «5 лет» пропускается, берётся «7 мая».
        assertEquals(SharedPerson("Ване 5 лет родился", month = 5, day = 7), BirthdayText.parse("Ване 5 лет, родился 7 мая", 2026).people.single())
        // «03/25» месяц первым: 25 не бывает месяцем.
        assertEquals(SharedPerson("John", month = 3, day = 25, year = 1990), BirthdayText.parse("John 03/25/1990", 2026).people.single())
        // День первый, как и раньше.
        assertEquals(SharedPerson("Mary", month = 4, day = 3, year = 1990), BirthdayText.parse("Mary 03/04/1990", 2026).people.single())
        // Точка и запятая по краям имени не остаются.
        assertEquals(SharedPerson("Аня", month = 3, day = 7, year = 1990), BirthdayText.parse("Аня 7 Марта 1990 года.", 2026).people.single())
        assertEquals(SharedPerson("Мама", month = 3, day = 4), BirthdayText.parse("Мама-04.03", 2026).people.single())
    }
}
