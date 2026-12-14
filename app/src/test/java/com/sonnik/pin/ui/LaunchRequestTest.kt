package com.sonnik.pin.ui

import com.sonnik.pin.LaunchRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Окно экспортировано: экран из `EXTRA_SCREEN` присылает кто угодно — открывается только известный, с возможным днём. */
class LaunchRequestTest {
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()

    @Test
    fun `известные экраны открываются`() {
        assertEquals(LaunchRequest.Screen("review"), LaunchRequest.parse("review"))
        assertEquals(LaunchRequest.Screen("focus"), LaunchRequest.parse("focus"))
        assertEquals(LaunchRequest.CalendarDay(today), LaunchRequest.parse("calendar:$today"))
    }

    @Test
    fun `неизвестное и невозможное не открывает ничего`() {
        assertNull(LaunchRequest.parse(null))
        assertNull(LaunchRequest.parse(""))
        assertNull(LaunchRequest.parse("settings"))
        assertNull(LaunchRequest.parse("calendar"))
        assertNull(LaunchRequest.parse("calendar:завтра"))
        // Стороннее приложение может прислать любое число — в календаре из него собирался день.
        assertNull(LaunchRequest.parse("calendar:999999999999"))
        assertNull(LaunchRequest.parse("calendar:${today + 400 * 366}"))
        assertTrue(LaunchRequest.parse("calendar:0") is LaunchRequest.CalendarDay)
    }
}
