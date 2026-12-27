package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: выключатели в Настройках («Функции»), фазы фокус-таймера, цвета списков, фильтры и типы записей
 * в поиске, «по типам» и месяцы на графике в «Итогах». После каждого теста язык возвращается прежний.
 * Русские строки проверяют `FeaturesTest`, `FocusTest`, `ListsTest`, `SearchTest`, `StatsTest`.
 */
class FeaturesEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    @Test
    fun `выключатели — название и пояснение`() {
        val titles = Feature.entries.associate { it to it.title }
        val descriptions = Feature.entries.associate { it to it.description }
        assertEnglish(titles.values)
        assertEnglish(descriptions.values)
        // Один выключатель — один перевод: названий и пояснений столько же, сколько функций.
        assertEquals(Feature.entries.size, titles.values.toSet().size)
        assertEquals(Feature.entries.size, descriptions.values.toSet().size)
        assertEquals("Quick add", Feature.QUICK_ADD.title)
        assertEquals("The “Quick: …” line at the top of Today", Feature.QUICK_ADD.description)
        assertEquals("Review overdue", Feature.REVIEW.title)
        assertEquals("The “Review overdue” card on Today", Feature.REVIEW.description)
        assertEquals("Upcoming", Feature.UPCOMING.title)
        assertEquals("Statistics", Feature.STATS.title)
        assertEquals("Important dates", Feature.MOMENTS.title)
        assertEquals("Matrix", Feature.MATRIX.title)
        assertEquals("Focus timer", Feature.FOCUS.title)
        assertEquals("People and gifts", Feature.PEOPLE.title)
        assertEquals("Lists", Feature.LISTS.title)
        assertEquals("Google Drive over the network", Feature.DRIVE_NETWORK.title)
        assertEquals("On Today, in Statistics and in the calendar; habit reminders", Feature.HABITS.description)
        assertEquals("Swipe a task left to move it to tomorrow", Feature.SWIPE_TOMORROW.description)
        // Что хранится в настройках — имена, от языка не зависит.
        val disabled = setOf(Feature.HABITS, Feature.PEOPLE)
        assertEquals(disabled, Feature.parseDisabled(Feature.formatDisabled(disabled)))
    }

    @Test
    fun `фазы фокус-таймера и цвета списков`() {
        assertEnglish(FocusPhase.entries.map { it.title } + ListColor.entries.map { it.title })
        assertEquals("Focus", FocusPhase.WORK.title)
        assertEquals("Break", FocusPhase.BREAK.title)
        assertEquals("Long break", FocusPhase.LONG_BREAK.title)
        assertEquals(
            listOf("red", "orange", "amber", "green", "teal", "blue", "violet", "gray"),
            ListColor.entries.map { it.title },
        )
        // В базе и файлах хранится имя — оно не переводится; новый цвет — первый не занятый.
        assertEquals(ListColor.BLUE, ListColor.parse("blue"))
        assertEquals(ListColor.ORANGE, ListColor.next(listOf("RED")))
    }

    @Test
    fun `фильтры и типы записей в поиске, «по типам» и месяцы в «Итогах»`() {
        assertEnglish(SearchState.entries.map { it.title })
        assertEquals(listOf("All tasks", "One-time", "Recurring"), TaskTypeFilter.entries.map { it.title })
        assertEquals(
            listOf("All", "Open", "Overdue", "No date", "Done", "Not done"),
            SearchState.entries.map { it.title },
        )
        assertEnglish(EntryType.entries.map(Search::typeTitle) + EntryType.entries.map(Stats::kindTitle))
        assertEquals(
            listOf("Tasks", "Recurring", "Birthdays", "Holidays", "Plans", "Gifts", "Habits", "Important dates", "Notes"),
            EntryType.entries.map(Search::typeTitle),
        )
        assertEquals(
            listOf("One-time", "Recurring", "Birthdays", "Holidays", "Plans", "Gifts", "Habits", "Important dates", "Notes"),
            EntryType.entries.map(Stats::kindTitle),
        )

        val jan31 = LocalDate.of(2026, 1, 31).toEpochDay()
        val ev = { id: String, event: String, day: Long -> StatEvent(id, event, day, EntryType.ONE_TIME, 1, 0, true) }
        val days = Stats.days(listOf(ev("x", "DONE", jan31), ev("y", "ROLLED", jan31 + 1)), jan31, jan31 + 1)
        assertEquals(listOf("Jan", "Feb"), Stats.buckets(days, byMonth = true).map { it.label })
        assertEquals(listOf("31", "1"), Stats.buckets(days, byMonth = false).map { it.label })
    }
}
