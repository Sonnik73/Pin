package com.sonnik.pin.ui

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Правила экранов, не зависящие от композиции: куда уходит выделение при листании месяцев календаря, кому предлагают свайп
 * «на завтра», когда поле даты с годом считает дату ошибкой, срез строки по кодовым точкам и годы для выбора даты.
 */
class ScreenRulesTest {
    /** Понедельник, 14 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()

    private fun day(year: Int, month: Int, day: Int): Long = LocalDate.of(year, month, day).toEpochDay()

    @Test
    fun `сетка месяца включает только полные недели с днями на стыках года и високосного февраля`() {
        assertEquals(day(2026, 11, 30)..day(2027, 1, 3), calendarDays(LocalDate.of(2026, 12, 14)))
        assertEquals(day(2026, 12, 28)..day(2027, 1, 31), calendarDays(LocalDate.of(2027, 1, 1)))
        assertEquals(day(2028, 1, 31)..day(2028, 3, 5), calendarDays(LocalDate.of(2028, 2, 1)))
        assertEquals(day(2027, 2, 1)..day(2027, 2, 28), calendarDays(LocalDate.of(2027, 2, 1)))
        assertEquals(day(2026, 10, 26)..day(2026, 12, 6), calendarDays(LocalDate.of(2026, 11, 1)))
    }

    private fun task(type: EntryType = EntryType.ONE_TIME, status: TaskStatus = TaskStatus.OPEN, day: Long = today) =
        TaskSnapshot(id = "t", type = type, status = status, originalDay = day, currentDay = day)

    @Test
    fun `листание месяцев уводит выделение на то же число, в коротком месяце — на последнее`() {
        assertEquals("31 декабря → 31 января", day(2027, 1, 31), monthShift(day(2026, 12, 31), LocalDate.of(2027, 1, 1)))
        assertEquals("31 января → 28 февраля невисокосного", day(2027, 2, 28), monthShift(day(2027, 1, 31), LocalDate.of(2027, 2, 1)))
        assertEquals("31 января → 29 февраля високосного", day(2028, 2, 29), monthShift(day(2027, 1, 31), LocalDate.of(2028, 2, 1)))
        assertEquals("29 августа → 29 февраля високосного", day(2028, 2, 29), monthShift(day(2027, 8, 29), LocalDate.of(2028, 2, 1)))
        val away = monthShift(today, LocalDate.of(2026, 11, 1))
        assertEquals("14 декабря → 14 ноября", day(2026, 11, 14), away)
        assertEquals("и назад — тот же день", today, monthShift(away, LocalDate.of(2026, 12, 1)))
    }

    @Test
    fun `свайп «на завтра» не предлагают плану, выполненной и будущей задаче`() {
        assertTrue("задача на сегодня", canSwipeTomorrow(task(), today))
        assertTrue("перенесённая", canSwipeTomorrow(task(day = today - 2), today))
        assertFalse("план: правилу переноса нечего ставить на день", canSwipeTomorrow(task(type = EntryType.PLAN), today))
        assertFalse("выполненная", canSwipeTomorrow(task(status = TaskStatus.DONE), today))
        assertFalse("будущая", canSwipeTomorrow(task(day = today + 1), today))
    }

    @Test
    fun `поле даты с годом — ошибка только у дописанной даты, будущий год тоже ошибка`() {
        // Пока дата не дописана — не ошибка: без года это 4 цифры, с годом 8, а 5–7 цифр — год на половине ввода
        // (раньше поле краснело уже на пятой).
        for (digits in listOf("", "1", "10", "101", "10111", "101119", "1011199")) assertNull("«$digits» — ещё не дата", dateProblem(digits, today))
        assertNull(dateProblem("1011", today))
        assertNull(dateProblem("10111997", today))
        assertNull("29 февраля високосного", dateProblem("29022020", today))
        // Дописанная, но неверная.
        assertEquals("Не похоже на дату", dateProblem("3205", today))
        assertEquals("Не похоже на дату", dateProblem("0113", today))
        assertEquals("Не похоже на дату", dateProblem("3104", today))
        assertEquals("Не похоже на дату", dateProblem("29022027", today))
        // Год: будущее — ошибка (раньше принималось молча), диапазон — общее правило для всех полей даты.
        assertEquals("Год рождения в будущем", dateProblem("10112027", today))
        assertEquals("Год рождения в будущем", dateProblem("10112101", today))
        assertEquals("Год — от 1900 до 2100", dateProblem("10111850", today))
        assertEquals("Год — от 1900 до 2100", dateProblem("10111899", today))
        // Последний разрешённый год не «будущее», когда он уже наступил.
        assertNull(dateProblem("10112100", day(2100, 6, 1)))
    }

    @Test
    fun `срез строки идёт по кодовым точкам и не режет суррогатные пары`() {
        assertEquals("🌟", "🌟 Аня".takeCodePoints(1))
        assertEquals("А", "Аня".takeCodePoints(1))
        assertEquals("🌟 Аня", "🌟 Аня".takeCodePoints(10))
        val s = "а".repeat(39) + "🌟" + "б"
        assertEquals("40-я кодовая точка — эмодзи целиком", "а".repeat(39) + "🌟", s.takeCodePoints(40))
        assertEquals("39 кодовых точек — до эмодзи", "а".repeat(39), s.takeCodePoints(39))
        // Непарный суррогат остаётся как есть.
        assertEquals("\uD83C", "\uD83Cx".takeCodePoints(1))
        assertEquals("", "abc".takeCodePoints(0))
    }

    @Test
    fun `годы для выбора даты накрывают предложенный день`() {
        assertEquals(1900..2100, pickerYears())
        assertEquals(1900..2100, pickerYears(null))
        assertEquals(1900..2100, pickerYears(today))
        assertEquals(1900..2110, pickerYears(day(2110, 1, 15)))
        assertEquals(1850..2100, pickerYears(day(1850, 1, 1)))
        assertEquals(1899..9999, pickerYears(day(9999, 12, 31), day(1899, 1, 1)))
    }
}
