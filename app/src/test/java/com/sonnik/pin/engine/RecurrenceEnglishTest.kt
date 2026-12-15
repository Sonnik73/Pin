package com.sonnik.pin.engine

import java.time.DayOfWeek
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: описание повтора — «every day», «on Mon, Wed, Fri», «every year on March 8»; строковая форма правила
 * (`format`/`parse`) — данные и от языка не зависит. После каждого теста язык возвращается прежний. Русские строки
 * проверяет `RecurrenceTest`.
 */
class RecurrenceEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    @Test
    fun `описание повтора — по-английски`() {
        val all = listOf(
            RepeatRule.describe(RepeatRule.Daily),
            RepeatRule.describe(RepeatRule.EveryNDays(1)),
            RepeatRule.describe(RepeatRule.EveryNDays(3)),
            RepeatRule.describe(RepeatRule.Weekly(DayOfWeek.entries.toSet())),
            RepeatRule.describe(RepeatRule.Weekly(DayOfWeek.entries.take(5).toSet())),
            RepeatRule.describe(RepeatRule.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))),
            RepeatRule.describe(RepeatRule.Weekly(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))),
            RepeatRule.describe(RepeatRule.Weekly(setOf(DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY, DayOfWeek.MONDAY))),
            RepeatRule.describe(RepeatRule.Monthly(null)),
            RepeatRule.describe(RepeatRule.Monthly(15)),
            RepeatRule.describe(RepeatRule.Monthly(1)),
            RepeatRule.describe(RepeatRule.Yearly(3, 8)),
            RepeatRule.describe(RepeatRule.Yearly(11, 29)),
        )
        assertEnglish(all)
        assertEquals(
            listOf(
                "every day",
                "every day",
                "every 3 days",
                "every day",
                "on weekdays",
                "on weekends",
                "on Mon, Fri",
                "on Mon, Wed, Fri",
                "on the last day of the month",
                "every month on day 15",
                "every month on day 1",
                "every year on March 8",
                "every year on November 29",
            ),
            all,
        )
    }

    @Test
    fun `строковая форма правила — данные, от языка не зависит`() {
        assertEquals("daily", RepeatRule.format(RepeatRule.EveryNDays(1)))
        assertEquals("every 3 days", RepeatRule.format(RepeatRule.EveryNDays(3)))
        assertEquals("weekly mon,fri", RepeatRule.format(RepeatRule.Weekly(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))))
        assertEquals("monthly last", RepeatRule.format(RepeatRule.Monthly(null)))
        assertEquals("yearly 03-08", RepeatRule.format(RepeatRule.Yearly(3, 8)))
        assertEquals(RepeatRule.EveryNDays(3), RepeatRule.parse("every 3 days"))
        assertEquals(RepeatRule.Yearly(3, 8), RepeatRule.parse("YEARLY 03-08"))
    }

    @Test
    fun `русское описание — прежнее`() {
        Strings.setLang(Lang.RU)
        assertEquals("каждый день", RepeatRule.describe(RepeatRule.Daily))
        assertEquals("каждые 3 дня", RepeatRule.describe(RepeatRule.EveryNDays(3)))
        assertEquals("по будням", RepeatRule.describe(RepeatRule.Weekly(DayOfWeek.entries.take(5).toSet())))
        assertEquals("по выходным", RepeatRule.describe(RepeatRule.Weekly(setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY))))
        assertEquals("по пн, пт", RepeatRule.describe(RepeatRule.Weekly(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY))))
        assertEquals("в последний день месяца", RepeatRule.describe(RepeatRule.Monthly(null)))
        assertEquals("каждое 15-е число", RepeatRule.describe(RepeatRule.Monthly(15)))
        assertEquals("ежегодно 8 марта", RepeatRule.describe(RepeatRule.Yearly(3, 8)))
    }
}
