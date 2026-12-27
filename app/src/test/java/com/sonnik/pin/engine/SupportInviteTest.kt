package com.sonnik.pin.engine

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class SupportInviteTest {
    @Test fun onlyFourthActiveDayCanShowTheInvitation() {
        var saved = ""
        for (day in listOf(10L, 10L, 10L, 35L, 31L, 42L, 42L)) {
            val visit = SupportInvite.visit(saved, day)
            assertFalse(visit.show)
            saved = visit.saved
        }
        val fourth = SupportInvite.visit(saved, 53)
        assertTrue(fourth.show)
        assertEquals(SupportInvite.CLOSED, fourth.saved)
        for (day in listOf(53L, 54L, 900L)) assertFalse(SupportInvite.visit(fourth.saved, day).show)
    }

    @Test fun laterWaitsForNextCalendarDateEvenAcrossNewYear() {
        val today = LocalDate.of(2026, 12, 31).toEpochDay()
        val tomorrow = LocalDate.of(2027, 1, 1).toEpochDay()
        val later = SupportInvite.later(today)
        assertEquals(SupportInvite.Visit(later), SupportInvite.visit(later, today))
        assertTrue(SupportInvite.visit(later, tomorrow).show)
        val again = SupportInvite.later(tomorrow)
        assertFalse(SupportInvite.visit(again, tomorrow).show)
        assertTrue(SupportInvite.visit(again, tomorrow + 7).show)
        assertFalse(SupportInvite.visit(SupportInvite.CLOSED, tomorrow + 7).show)
    }
}
