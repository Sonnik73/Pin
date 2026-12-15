package com.sonnik.pin.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: время события из календаря телефона — «all day», «from 22:00», «until 01:00»; раскладка по дням та же.
 * Русские строки проверяет `PhoneEventsTest`. После каждого теста язык возвращается русский.
 */
class PhoneEventsEnglishTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val nov5 = LocalDate.of(2026, 11, 5).toEpochDay()

    private fun at(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 11, d, h, m).atZone(zone).toInstant().toEpochMilli()

    private fun utcDay(d: Int) = LocalDate.of(2026, 11, d).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Before
    fun english() = Strings.setLang(Lang.EN)

    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `время события — по-английски, раскладка по дням прежняя`() {
        val one = PhoneEvent(1, "Dentist", at(5, 10), at(5, 11, 30), allDay = false)
        assertEquals(nov5..nov5, PhoneEvents.days(one, zone))
        assertEquals("10:00–11:30", PhoneEvents.describe(one, nov5, zone))
        val allDay = PhoneEvent(2, "Vacation", utcDay(5), utcDay(8), allDay = true)
        assertEquals("all day", PhoneEvents.describe(allDay, nov5 + 1, zone))
        val night = PhoneEvent(3, "Train", at(5, 22), at(6, 1), allDay = false)
        assertEquals(nov5..nov5 + 1, PhoneEvents.days(night, zone))
        assertEquals("from 22:00", PhoneEvents.describe(night, nov5, zone))
        assertEquals("until 01:00", PhoneEvents.describe(night, nov5 + 1, zone))
        val breakfast = PhoneEvent(4, "Breakfast", at(5, 9), at(5, 10), allDay = false)
        val map = PhoneEvents.byDay(listOf(one, allDay, breakfast), zone, nov5, nov5 + 10)
        assertEquals(listOf("Vacation", "Breakfast", "Dentist"), map.getValue(nov5).map { it.title })
    }
}
