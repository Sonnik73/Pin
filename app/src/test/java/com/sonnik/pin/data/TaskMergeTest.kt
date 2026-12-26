package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TaskMergeTest {
    private val base = EntryEntity(
        "id", EntryType.ONE_TIME.name, "Task", dueDay = 20000, originalDay = 20000,
        createdAt = 1000, updatedAt = 1000, extra = MdFiles.encodeExtra(mapOf("custom" to "preserved")),
    )
    private fun merge(a: EntryEntity, b: EntryEntity) = requireNotNull(TaskMerge.merge(a, b))
    private fun cycle(e: EntryEntity): EntryEntity {
        val text = MdFiles.entryToDoc(e, emptyMap(), ZoneOffset.UTC).render()
        return MdFiles.docToEntry(MdDoc.parse(text), null, emptyList(), ZoneOffset.UTC, 0)!!
    }

    @Test fun independentEditsInEitherOrderAndClockSkew() {
        val phone = TaskMerge.edited(base, base.copy(title = "Phone", updatedAt = 9000), "a-1")
        val pc = TaskMerge.edited(base, base.copy(dueDay = 20003, originalDay = 20003, priority = 2, updatedAt = 2000), "w-2")
        val both = merge(phone, pc)
        assertEquals(both, merge(pc, phone))
        assertEquals("Phone", both.title)
        assertEquals(20003L, both.dueDay)
        assertEquals(2, both.priority)
        assertEquals("preserved", MdFiles.decodeExtra(both.extra)["custom"])
        assertEquals(both, merge(cycle(both), phone))
        assertTrue(TaskMerge.conflicts(both).isEmpty())
        val sequential = TaskMerge.edited(both, both.copy(title = "Newer", updatedAt = 3000), "w-2")
        assertEquals("Newer", merge(phone, sequential).title)
        assertTrue(TaskMerge.conflicts(merge(sequential, phone)).isEmpty())
    }

    @Test fun sameSecondTwoFieldsResolveSeparatelyAndReplayOldFile() {
        val a = TaskMerge.edited(base, base.copy(title = "A", body = "a\n---\n# / \" test \\", tags = "alpha"), "a-1")
        val b = TaskMerge.edited(base, base.copy(title = "B", body = "- [ ] B", timeMinutes = 500), "w-1")
        val merged = cycle(merge(a, b))
        assertEquals(merged, cycle(merge(b, a)))
        assertEquals(merged, merge(merged, a))
        assertEquals(merged, merge(merged, b))
        val conflicts = TaskMerge.conflicts(merged)
        assertEquals(2, conflicts.size)
        val title = conflicts.single { it.field == TaskMerge.Field.TITLE }
        assertEquals(setOf("B", "A"), title.options.map { it.entry.title }.toSet())
        val partial = TaskMerge.resolve(merged, title, title.options.indexOfFirst { it.entry.title == "A" }, "w-1", 2000)!!
        assertNull(TaskMerge.resolve(partial, title, 0, "w-1", 3000))
        val body = TaskMerge.conflicts(partial).single()
        assertEquals(setOf(a.body, b.body), body.options.map { it.entry.body }.toSet())
        val done = cycle(TaskMerge.resolve(partial, body, body.options.indexOfFirst { it.writer == "w-1" }, "a-1", 3000)!!)
        assertEquals("A", done.title)
        assertEquals(b.body, done.body)
        assertEquals("alpha", done.tags)
        assertEquals(500, done.timeMinutes)
        assertTrue(TaskMerge.conflicts(done).isEmpty())
        for (old in listOf(a, b, merged, partial)) {
            assertEquals(done, merge(done, old))
            assertEquals(done, merge(old, done))
        }
    }

    @Test fun concurrentSameValueIsQuietAndThirdVersionIsRetained() {
        fun name(value: String, writer: String) = TaskMerge.edited(base, base.copy(title = value), writer)
        val a = name("A", "a")
        val same = merge(a, name("A", "b"))
        assertTrue(TaskMerge.conflicts(same).isEmpty())
        val c = name("C", "c")
        val d = name("D", "d")
        val all = merge(merge(same, c), d)
        assertEquals(all, merge(d, merge(c, same)))
        val options = TaskMerge.conflicts(all).single()
        assertEquals(setOf("A", "C", "D"), options.options.map { it.entry.title }.toSet())
        val chosen = TaskMerge.resolve(all, options, 0, "a", 2000)!!
        val otherChoice = TaskMerge.resolve(all, options, 1, "c", 2000)!!
        assertEquals(2, TaskMerge.conflicts(merge(chosen, otherChoice)).single().options.size)
        val changed = TaskMerge.edited(all, all.copy(priority = 0), "a")
        assertNull(TaskMerge.resolve(changed, options, 1, "a", 2000))
        assertEquals(3, TaskMerge.conflicts(changed).single().options.size)
    }

    @Test fun clearedFieldsAndBothAttachmentSetsSurvive() {
        val old = base.copy(timeMinutes = 480, listId = "work", reminders = "0")
        val a = TaskMerge.edited(old, old.copy(timeMinutes = null, listId = null, reminders = "", attachments = "abc12345/a.txt"), "a")
        val b = TaskMerge.edited(old, old.copy(timeMinutes = 60, listId = "home", reminders = "10", remindBefore = 10, attachments = "def12345/b.txt"), "b")
        var merged = cycle(merge(a, b))
        assertEquals(setOf("a.txt", "b.txt"), TaskMerge.attachments(merged).map { it.name }.toSet())
        assertEquals(4, TaskMerge.conflicts(merged).size)
        repeat(4) {
            val conflict = TaskMerge.conflicts(merged).first()
            merged = cycle(TaskMerge.resolve(merged, conflict, conflict.options.indexOfFirst { it.writer == "a" }, "a", 2000)!!)
        }
        assertNull(merged.timeMinutes)
        assertNull(merged.listId)
        assertEquals("", merged.reminders)
        assertEquals("a.txt", TaskMerge.attachments(merged).single().name)
    }

    @Test fun untrackedAndDeletedRecordsUseExistingRules() {
        val changed = TaskMerge.edited(base, base.copy(title = "New"), "a")
        assertNull(TaskMerge.merge(base, changed))
        val manual = changed.copy(title = "Edited in Markdown", updatedAt = 9000L)
        val other = TaskMerge.edited(changed, changed.copy(timeMinutes = 500, updatedAt = 3000L), "w")
        assertNull(TaskMerge.merge(manual, other))
        assertNull(TaskMerge.merge(changed.copy(deleted = true), changed))
        assertNull(TaskMerge.merge(changed, base.copy(extra = MdFiles.encodeExtra(mapOf(TaskMerge.KEY to "{bad")))))
        val plan = base.copy(type = EntryType.PLAN.name)
        assertEquals(plan.extra, TaskMerge.edited(plan, plan.copy(title = "Plan"), "a").extra)
    }

    @Test fun clonedWriterRetainsBothTitlesAndResolutionSurvivesReplay() {
        for (dt in listOf(0L, 1000L)) {
            val a = cycle(TaskMerge.edited(base, base.copy(title = "A", updatedAt = 2000), "copy"))
            val b = cycle(TaskMerge.edited(base, base.copy(title = "B", updatedAt = 2000 + dt), "copy"))
            val both = cycle(merge(a, b))
            assertEquals(both, cycle(merge(b, a)))
            assertEquals(both, cycle(merge(both, a)))
            val choice = TaskMerge.conflicts(both).single()
            assertEquals(setOf("A", "B"), choice.options.map { it.entry.title }.toSet())
            for (i in choice.options.indices) {
                val picked = cycle(TaskMerge.resolve(both, choice, i, "other", 4000)!!)
                for (stale in listOf(a, b, both)) {
                    val result = cycle(merge(picked, stale))
                    assertEquals(choice.options[i].entry.title, result.title)
                    assertTrue(TaskMerge.conflicts(result).isEmpty())
                }
            }
        }
    }

    @Test fun snoozeFollowsScheduleNotTitle() {
        val old = base.copy(timeMinutes = 600, reminders = "0,10", snoozeUntil = 9000L)
        fun sync(next: EntryEntity) = MdFiles.docToEntry(
            MdDoc.parse(MdFiles.entryToDoc(next, emptyMap(), ZoneOffset.UTC).render()),
            old, emptyList(), ZoneOffset.UTC, 0,
        )!!
        assertNull(sync(old.copy(timeMinutes = null, reminders = "")).snoozeUntil)
        assertNull(sync(old.copy(reminders = "")).snoozeUntil)
        assertNull(sync(old.copy(dueDay = 20001L)).snoozeUntil)
        assertEquals(9000L, sync(old.copy(title = "Changed")).snoozeUntil)
    }

    @Test fun equalRecordTimesKeepVariantsAndUserChoiceAcrossArchives() {
        val zone = ZoneOffset.UTC
        val extra = MdFiles.encodeExtra(mapOf("custom" to "preserved"))
        val a = PersonEntity("p", "P", "FRIEND", note = "A", createdAt = 1000, updatedAt = 2000, extra = extra,
            spouseId = "q", spouseUpdatedAt = 2020)
        val b = a.copy(note = "B\nText, \"more\"", phone = "111", spouseId = null, spouseUpdatedAt = null)
        val first = ListEntity("l", "A", "BLUE", createdAt = 1000, updatedAt = 2000)
        val second = first.copy(name = "B", sortOrder = 2)
        fun person(p: PersonEntity) = MdFiles.docToPerson(MdDoc.parse(MdFiles.personToDoc(p, zone).render()), null, zone, 0)!!
        fun list(l: ListEntity) = MdFiles.docToList(MdDoc.parse(MdFiles.listToDoc(l, zone).render()), null, zone, 0)!!
        val contact = person(RecordMerge.person(a, b))
        val group = list(RecordMerge.list(first, second))
        assertEquals(contact, person(RecordMerge.person(b, a)))
        assertEquals(group, list(RecordMerge.list(second, first)))
        assertEquals(contact, person(RecordMerge.person(contact, b)))
        val choices = RecordMerge.conflicts(listOf(contact), listOf(group))
        assertEquals(2, choices.size)
        val card = choices.single { it.person }
        val category = choices.single { !it.person }
        val pick = card.options.indexOfFirst { it.note == b.note }
        val chosen = person(RecordMerge.resolve(card, pick, 2000, contact, null)!!.people.getValue("p"))
        assertEquals("q", chosen.spouseId)
        assertEquals("111", chosen.phone)
        assertEquals(extra, chosen.extra)
        assertEquals(chosen, RecordMerge.person(a, chosen))
        assertNull(RecordMerge.resolve(card, pick, 3000, chosen, null))
        val chosenList = list(RecordMerge.resolve(category, 1, 2000, null, group)!!.lists.getValue("l"))
        assertEquals(chosenList, RecordMerge.list(group, chosenList))
        assertTrue(RecordMerge.conflicts(listOf(chosen), listOf(chosenList)).isEmpty())
        assertTrue(RecordMerge.list(first.copy(deleted = true), second).deleted)
        assertTrue(RecordMerge.person(b, a.copy(deleted = true)).deleted)
    }

    @Test fun untimedReminderSurvivesLegacyZeroAndOfflineTitleEdit() {
        val old = base.copy(reminders = "0")
        assertTrue(cycle(old).activeReminders.isEmpty())
        val phone = TaskMerge.edited(old, old.copy(untimedReminders = true, updatedAt = 2000), "phone")
        val pc = TaskMerge.edited(old, old.copy(title = "На четверг", updatedAt = 3000), "windows")
        val both = cycle(merge(cycle(phone), cycle(pc)))
        assertEquals("На четверг", both.title)
        assertNull(both.timeMinutes)
        assertEquals(listOf(0), both.activeReminders)
        assertEquals("preserved", MdFiles.decodeExtra(both.extra)["custom"])
        val off = TaskMerge.edited(both, both.copy(reminders = "", untimedReminders = false, updatedAt = 4000), "windows")
        assertTrue(merge(cycle(off), phone).activeReminders.isEmpty())
    }
}
