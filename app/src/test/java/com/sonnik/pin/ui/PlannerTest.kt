package com.sonnik.pin.ui

import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class PlannerTest {
    private val today = LocalDate.of(2026, 12, 16).toEpochDay()

    @Test fun motionUnderstandsExistingSwitchValues() {
        fun read(key: String) = PlannerOptions(load = { key }).motionMode
        assertEquals(MotionMode.OFF, read("0"))
        assertEquals(MotionMode.FULL, read("1"))
        assertEquals(MotionMode.FULL, read(""))
        assertEquals(MotionMode.MINIMAL, read("minimal"))
    }

    @Test fun orderKeepsNewSectionsAndSurvivesReopening() {
        val prefs = mutableMapOf<String,String>()
        fun settings() = PlannerOptions({ prefs[it].orEmpty() }, { k,v -> prefs[k] = v })
        settings()["blocks"] = "rolled,missing,tasks"
        settings().fold("habits")
        assertTrue(settings().folded("habits"))
        assertTrue(settings().folded("done"))
        settings().fold("done")
        assertFalse(settings().folded("done"))
        assertFalse(settings().folded("tasks"))
        assertEquals(listOf("rolled","tasks","events","habits","done","soon"), settings().blocks)
        assertEquals(listOf("B","A","C"), ordered(listOf("A","B","C"),"B") { it })
    }

    @Test fun habitDesignTravelsThroughMarkdownAndPreservesUnknownFields() {
        val design = HabitDesign("💧", 3).pause(today, 7).pause(today+3,0).pause(today+6,1)
        val old = EntryEntity(id="h", title="Вода", type="HABIT", createdAt=1000, updatedAt=1000,
            repeatAnchor=today, extra=MdFiles.encodeExtra(mapOf("custom" to "preserved")))
        val saved = RecordEdits.saveHabit(old,"h","Вода",null,600,today,2000,design).entries.getValue("h")
        val doc = MdFiles.entryToDoc(saved, emptyMap(), ZoneOffset.UTC)
        val read = MdFiles.docToEntry(MdDoc.parse(doc.render()),null,emptyList(),ZoneOffset.UTC,3000)!!
        assertEquals("preserved", MdFiles.decodeExtra(read.extra)["custom"])
        assertEquals(design, read.habitDesign())
        assertEquals(listOf(today..today+2, today+6..today+6),design.breaks)
    }

    @Test fun pauseSkipsRemindersAndDoesNotBreakStreak() {
        val h = HabitInfo("h",null,today-2,setOf(today-2,today-1),breaks=listOf(today..today+6))
        assertEquals(2,Habits.stats(h,today+7).current)
        assertTrue(Reminders.habitMoments(HabitAlarm(h,"Вода",600),today+3,ZoneOffset.UTC,240).isEmpty())
        assertTrue(Habits.isScheduled(h,today+7))
        assertEquals(0,Habits.stats(h,today+8).current)
    }

    @Test fun comparisonUsesMatchingWeekdaysAndIgnoresHabitMarks() {
        fun done(day: Long, type: EntryType = EntryType.ONE_TIME) = StatEvent("a","DONE",day,type,1,0,true)
        assertEquals(2 to 1, comparison(listOf(done(today),done(today-2),done(today-3),
            done(today-7),done(today-9,EntryType.HABIT)),today))
    }

    @Test fun saturdayAndEveningMove() {
        assertEquals(today+3,weekend(today))
        assertEquals(today+10,weekend(today+3))
        val old = TaskEdits.create(TaskDraft("Пример", day=today, timeMinutes=500),1000,"a").entries.getValue("a")
        val moved = TaskEdits.reschedule(old.copy(snoozeUntil=9999),today+3,2000,1080, reason = "Жду ответ").entries.getValue("a")
        assertEquals(1080,moved.timeMinutes)
        assertEquals(today+3,moved.dueDay)
        assertNull(moved.snoozeUntil)
        assertEquals(500,TaskEdits.reschedule(old,today+1,2000, reason = "Жду ответ").entries.getValue("a").timeMinutes)
    }
}
