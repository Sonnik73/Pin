package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Английский интерфейс: «напомнить за…», текст уведомления, утренняя сводка, постоянное уведомление и прогресс дня.
 * После каждого теста язык возвращается прежний. Русские строки проверяют `RemindersTest`, `PinnedNoticeTest`, `TodayBoardTest`.
 */
class RemindersEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    private val today = LocalDate.of(2026, 11, 2).toEpochDay()

    private fun task(id: String, time: Int? = null, status: TaskStatus = TaskStatus.OPEN, dueDay: Long = today, priority: Priority = Priority.NORMAL) =
        TaskSnapshot(id, EntryType.ONE_TIME, status, dueDay, dueDay, time, priority, title = id)

    private fun board(vararg t: TaskSnapshot) = TodayBoard.build(t.toList(), today, doneDayOf = { null })

    @Test
    fun `напомнить за… — с предлогом before, а не in`() {
        val all = listOf(0, -5, 1, 5, 15, 45, 60, 61, 120, 150, 24 * 60, 25 * 60, 26 * 60, 24 * 60 + 30, 3 * 24 * 60, 3 * 24 * 60 + 5 * 60 + 30)
            .map(Reminders::describeAdvance)
        assertEnglish(all)
        assertEquals(
            listOf(
                "on time",
                "on time",
                "1 minute before",
                "5 minutes before",
                "15 minutes before",
                "45 minutes before",
                "an hour before",
                "1 h 1 min before",
                "2 hours before",
                "2 h 30 min before",
                "a day before",
                "1 d 1 h before",
                "1 d 2 h before",
                "1 d 30 min before",
                "3 days before",
                "3 d 5 h 30 min before",
            ),
            all,
        )
    }

    @Test
    fun `на сколько заранее — без предлога, для других фраз`() {
        assertEquals("15 minutes", Reminders.advanceText(15))
        assertEquals("an hour", Reminders.advanceText(60))
        assertEquals("a day", Reminders.advanceText(24 * 60))
        assertEquals("1 d 2 h", Reminders.advanceText(26 * 60))
        assertNull(Reminders.advanceText(0))
    }

    @Test
    fun `текст уведомления`() {
        assertEquals("At 18:00 — in 2 hours", Reminders.noticeText(120, 18 * 60))
        assertEquals("At 18:00 — in a day", Reminders.noticeText(24 * 60, 18 * 60))
        assertEquals("At 18:00 — in an hour", Reminders.noticeText(60, 18 * 60))
        assertEquals("At 18:00 — in 2 h 30 min", Reminders.noticeText(150, 18 * 60))
        assertEquals("Time: at 18:00", Reminders.noticeText(0, 18 * 60))
        assertNull(Reminders.noticeText(null, 18 * 60))
        assertEquals("Task due in 15 minutes", Reminders.noticeText(15, null))
    }

    @Test
    fun `утренняя сводка`() {
        val rolled = TaskSnapshot("r", EntryType.ONE_TIME, TaskStatus.OPEN, today - 1, today, null, Priority.HIGH, 1, title = "Report")
        val board = TodayBoard.build(listOf(task("Call", 9 * 60), rolled), today, doneDayOf = { null })
        val s = MorningSummary.of(board)!!
        assertEquals("Today 2 tasks", s.title)
        assertEquals("Carried over: 1\nReport\n09:00 Call", s.text)

        val one = MorningSummary.of(TodayBoard.build(listOf(task("Only", 7 * 60)), today, doneDayOf = { null }))!!
        assertEquals("Today 1 task", one.title)

        // Больше пяти — первые пять и «…и ещё N»; событий нет и задач нет — сводки нет.
        val many = MorningSummary.of(board(*Array(7) { task("t$it") }))!!
        assertEquals("Today 7 tasks", many.title)
        assertEquals("…and 2 more", many.text.lineSequence().last())
        val events = MorningSummary.of(TodayBoard.build(emptyList(), today, { null }), listOf("In 3 days — Party"))!!
        assertEquals("No tasks for today", events.title)
        assertEquals("In 3 days — Party", events.text)
        assertNull(MorningSummary.of(TodayBoard.build(emptyList(), today, { null })))
    }

    @Test
    fun `постоянное уведомление`() {
        val n = PinnedNotice.of(
            board(
                task("Bread"),
                task("Standup", time = 18 * 60),
                task("Report", priority = Priority.HIGH),
                task("Call mom"),
                task("Old", dueDay = today - 2),
            ),
        )
        assertEnglish(listOf(n.title, n.text) + n.lines)
        assertEquals("5 for today · 1 overdue", n.title)
        // Важное, потом со временем; перенесённое без времени — раньше остальных.
        assertEquals("Report · 18:00 Standup · Old +2", n.text)
        assertEquals(listOf("❗ Report", "18:00 Standup", "↻ Old", "Bread", "Call mom"), n.lines)

        assertEquals("1 for today", PinnedNotice.of(board(task("One"))).title)
        val many = PinnedNotice.of(board(*Array(15) { task("$it") }))
        assertEquals(13, many.lines.size)
        assertEquals("…and 3 more", many.lines.last())

        val empty = PinnedNotice.of(board())
        assertEquals("No tasks for today", empty.title)
        assertEquals("Tap to open Pin", empty.text)
        assertEquals(PinnedNotice("✓ Everything for today is done", "Done: 2"), PinnedNotice.of(board(), doneToday = 2))
    }

    @Test
    fun `прогресс дня`() {
        val p = DayProgress(done = 3, total = 7, rolled = 2, important = 1)
        assertEquals("3 of 7 done", p.title)
        assertEquals("4 left · 2 carried over · 1 important", p.subtitle)
        assertEquals("All done!", DayProgress(4, 4).title)
        assertEquals("", DayProgress(4, 4).subtitle)
        assertEquals("No tasks for today", DayProgress(0, 0).title)
        assertEquals("0 of 5 done", DayProgress(0, 5).title)
        assertEnglish(listOf(p.title, p.subtitle, DayProgress(0, 5).title))
    }
}
