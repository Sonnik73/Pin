package com.sonnik.pin.engine

import java.time.Clock
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicalDayTest {
    private val moscow = ZoneId.of("Europe/Moscow")

    private fun clockAt(dateTime: LocalDateTime): Clock = Clock.fixed(dateTime.atZone(moscow).toInstant(), moscow)

    private fun epoch(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).toEpochDay()

    @Test
    fun `до границы дня считается вчерашним днём`() {
        val day = LogicalDay(clockAt(LocalDateTime.of(2026, 11, 2, 1, 30)))
        assertEquals(epoch(2026, 11, 1), day.today())
    }

    @Test
    fun `ровно в 04-00 начинается новый день`() {
        assertEquals(epoch(2026, 11, 2), LogicalDay(clockAt(LocalDateTime.of(2026, 11, 2, 4, 0))).today())
        assertEquals(epoch(2026, 11, 1), LogicalDay(clockAt(LocalDateTime.of(2026, 11, 2, 3, 59))).today())
    }

    @Test
    fun `граница в полночь — обычный календарный день`() {
        val day = LogicalDay(clockAt(LocalDateTime.of(2026, 11, 2, 0, 1)), boundaryMinutes = 0)
        assertEquals(epoch(2026, 11, 2), day.today())
    }

    @Test
    fun `начало дня и следующая граница`() {
        val clock = clockAt(LocalDateTime.of(2026, 11, 2, 12, 0))
        val day = LogicalDay(clock)
        val expectedStart = LocalDateTime.of(2026, 11, 2, 4, 0).atZone(moscow).toInstant().toEpochMilli()
        assertEquals(expectedStart, day.startOf(day.today()))
        assertEquals(expectedStart + 24 * 3600_000L, day.nextBoundary())
        assertEquals(day.today(), day.dayOf(day.startOf(day.today())))
    }

    @Test
    fun `в поясе с переводом часов граница дня — по часам и никогда не в прошлом`() {
        val berlin = ZoneId.of("Europe/Berlin")
        // Часы с переводом: неоднозначное локальное время задаём со смещением — первый и второй проход одних и тех же часов.
        fun at(date: LocalDate, hour: Int, minute: Int, offsetHours: Int) =
            Clock.fixed(date.atTime(hour, minute).toInstant(java.time.ZoneOffset.ofHours(offsetHours)), berlin)
        fun wall(date: LocalDate, hour: Int, minute: Int = 0) = date.atTime(hour, minute).atZone(berlin).toInstant().toEpochMilli()

        // Осенью, 25 октября 2026, в 03:00 часы уходят на час назад: с 02:00 до 03:00 повторяется дважды.
        val firstPass = LogicalDay(at(LocalDate.of(2026, 10, 25), 3, 30, 2))
        val secondPass = LogicalDay(at(LocalDate.of(2026, 10, 25), 3, 30, 1))
        val oct24 = epoch(2026, 10, 24)
        assertEquals(oct24, firstPass.today())
        assertEquals(oct24, secondPass.today())
        // Граница — 04:00 по часам, одна и та же; «полночь плюс четыре часа» попадало на час раньше — во второй проход трёх часов,
        // уже прошедший: будильник на прошедшее время срабатывал тут же и крутился по кругу.
        assertEquals(wall(LocalDate.of(2026, 10, 25), 4), firstPass.startOf(epoch(2026, 10, 25)))
        assertEquals(wall(LocalDate.of(2026, 10, 25), 4), secondPass.startOf(epoch(2026, 10, 25)))
        assertEquals(firstPass.startOf(epoch(2026, 10, 25)), secondPass.nextBoundary())
        assertEquals(wall(LocalDate.of(2026, 10, 25), 4), secondPass.nextBoundary())
        assertTrue(secondPass.nextBoundary() > at(LocalDate.of(2026, 10, 25), 3, 30, 1).millis())
        assertEquals(oct24, secondPass.dayOf(secondPass.startOf(epoch(2026, 10, 25)) - 1))
        assertEquals(epoch(2026, 10, 25), secondPass.dayOf(secondPass.startOf(epoch(2026, 10, 25))))

        // Весной, 29 марта, в 02:00 часы уходят вперёд: 04:00 — уже летнее время, граница не на час позже.
        val spring = LogicalDay(at(LocalDate.of(2026, 3, 29), 3, 30, 2))
        assertEquals(epoch(2026, 3, 28), spring.today())
        assertEquals(wall(LocalDate.of(2026, 3, 29), 4), spring.nextBoundary())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `граница вне суток отвергается`() {
        LogicalDay(Clock.systemUTC(), boundaryMinutes = 24 * 60)
    }

    @Test fun repeatedHourDoesNotUndoDayChange() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 10, 25)
        val secondPass = date.atTime(2, 10).atZone(zone).withLaterOffsetAtOverlap()
        val day = LogicalDay(Clock.fixed(secondPass.toInstant(), zone), 150)
        assertEquals(date.toEpochDay(), day.today())
        assertEquals(day.startOf(date.toEpochDay() + 1), day.nextBoundary())
    }

    @Test fun springGapUsesTheSameBoundaryForSchedulingAndCounting() {
        val zone = ZoneId.of("Europe/Berlin")
        val date = LocalDate.of(2026, 3, 29)
        val day = LogicalDay(Clock.fixed(date.atTime(3, 10).atZone(zone).toInstant(), zone), 150)
        val start = day.startOf(date.toEpochDay())
        assertEquals(date.toEpochDay() - 1, day.dayOf(start - 1))
        assertEquals(date.toEpochDay(), day.dayOf(start))
        assertEquals(start, day.nextBoundary())
    }
}
