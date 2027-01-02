package com.sonnik.pin.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.TaskStatus
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepositoryTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private var now = LocalDateTime.of(2026, 11, 2, 12, 0)
    private lateinit var db: PinDatabase
    private lateinit var repo: PinRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repo = PinRepository(db) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
    }

    @After
    fun tearDown() = db.close()

    private suspend fun today() = repo.logicalDay().today()

    @Test
    fun startupKeepsFirstJournalRowPerSecond() = runBlocking {
        val first = JournalEntity(entryId = "task", event = "DONE", day = 12L, at = 999L,
            kind = "ONE_TIME", priority = 1, rollovers = 3, occurrenceDay = 9L)
        val rows = listOf(
            first, first.copy(at = 0L, rollovers = 2), first.copy(at = 499L, priority = 2),
            first.copy(at = 1000L), first.copy(at = -1L), first.copy(at = -1000L),
            first.copy(at = -1001L), first.copy(entryId = "Task"), first.copy(day = 11L),
            first.copy(event = "ROLLED"),
        )
        db.journal().insertAll(rows)
        val expected = db.journal().forExport().distinctBy { MdFiles.journalKey(it.entryId, it.event, it.day, it.at) }
        var changes = 0
        repo.onChanged = { changes++ }
        assertEquals(3, repo.dedupeJournal())
        assertEquals(expected, db.journal().forExport())
        assertEquals(0, repo.dedupeJournal())
        assertEquals(1, changes)
    }

    @Test fun unchangedNoteDoesNotNotifyObserversAgain() = runBlocking {
        var updates = 0
        repo.onChanged = { updates++ }
        val note = NoteDraft("Склад", "Ключи", folder = "Дом")
        repo.saveNote(NoteEdit("n", null, note))
        repo.saveNote(NoteEdit("n", note, note))
        assertEquals(1, updates)
        val after = note.copy(body = "Ключи и документы")
        repo.saveNote(NoteEdit("n", note, after))
        assertEquals(2, updates)
        assertEquals(after, NoteDraft.of(requireNotNull(repo.get("n"))))
    }

    @Test fun quickHabitPauseUpdatesAlarmsAndKeepsMarksInRoom() = runBlocking {
        val day = today()
        val design = HabitDesign("🏊", 2)
        val id = repo.saveHabit(null, "Плавание", null, 480, design)
        repo.markHabit(id, day)
        var updates = 0
        repo.onChanged = { updates++ }
        repo.pauseHabit(id, 7)
        assertEquals(design.pause(day, 7), repo.get(id)!!.habitDesign())
        assertEquals(listOf(day..day + 6), repo.habitAlarms().single().habit.breaks)
        repo.pauseHabit(id, 7)
        assertEquals(1, updates)
        repo.pauseHabit(id, 0)
        val alarm = repo.habitAlarms().single()
        assertTrue(alarm.habit.breaks.isEmpty())
        assertEquals(480, alarm.timeMinutes)
        assertEquals(setOf(day), alarm.habit.doneDays)
        assertEquals(2, updates)
    }

    @Test fun statsKeepStreaksBeforeTheDetailWindow() = runBlocking {
        val day = today()
        fun event(offset: Long, event: String, rolls: Int = 0) = JournalEntity(
            entryId = "task", event = event, day = day + offset, at = day + offset,
            kind = "ONE_TIME", priority = 1, rollovers = rolls,
        )
        val history = listOf(event(-1000, "DONE"), event(-900, "ROLLED"), event(-900, "DONE"),
            event(-880, "FAILED", 1), event(-870, "FOCUS"), event(-860, "-DONE"), event(-3, "DONE"))
        db.journal().insertAll(history)
        val actual = repo.statsJournal(day - 730).first().map { it.toStatEvent() }
        assertEquals(899 to 899, Stats.streaks(actual, day))
        assertEquals(day - 3, actual.last().timestamp)
    }

    @Test
    fun sequentialExportKeepsJournalOrderAndIdenticalBytes() = runBlocking {
        val day = today()
        fun row(name: String, at: Long, date: Long = day) = JournalEntity(
            entryId = name, event = "DONE", day = date, at = at, kind = "ONE_TIME",
            priority = 1, rollovers = 0, onTime = true, occurrenceDay = date,
        )
        db.journal().insertAll(listOf(row("позже", 5000), row("первый", 3000), row("второй", 3000),
            row("другой месяц", 3000, day - 40), row("раньше", 1000)))
        val expected = MdFiles.export(emptyList(), emptyList(), db.journal().all(), zone, includeDeleted = true)
        val actual = repo.exportFiles(includeDeleted = true).filter { it.path.startsWith("journal/") }
        assertEquals(expected, actual)
        org.junit.Assert.assertArrayEquals(Archive.toBytes(expected), Archive.toBytes(actual))
    }

    @Test
    fun chatNotesInRoomKeepLocalChanges() = runBlocking {
        val notes = ChatNotes.read(ChatNotesTest.archive().inputStream())
        val original = notes.single()
        val task = repo.create(TaskDraft("Отчёт", day = today()))
        assertEquals(1, repo.importChatNotes(notes))
        assertEquals(original.draft, NoteDraft.of(repo.get(original.id)!!))
        val local = original.draft.copy(body = "Мой текст", archived = true)
        repo.saveNote(NoteEdit(original.id, original.draft, local))
        assertEquals(0, repo.importChatNotes(notes))
        assertEquals(local, NoteDraft.of(repo.get(original.id)!!))
        assertEquals(TaskStatus.OPEN, repo.get(task)!!.entryStatus)
        assertEquals(1, repo.exportFiles().count { it.path.startsWith("notes/") })
        repo.delete(original.id)
        assertEquals(0, repo.importChatNotes(notes))
        assertTrue(repo.get(original.id)!!.deleted)
    }

    @Test
    fun purgeNoteInRoomKeepsLinkedTaskAndBlocksReimport() = runBlocking {
        val notes = ChatNotes.read(ChatNotesTest.archive().inputStream())
        val original = notes.single()
        assertEquals(1, repo.importChatNotes(notes))
        val task = repo.create(TaskDraft("Отчёт", day = today()))
        val trash = original.draft.copy(trashed = true, body = "- [ ] [[tasks/$task|Отчёт]]")
        val confirm = NoteEdit(original.id, trash, trash, purge = true)
        repo.saveNote(confirm)
        assertFalse(repo.get(original.id)!!.deleted)
        repo.saveNote(NoteEdit(original.id, original.draft, trash))
        repo.saveNote(confirm)
        assertTrue(repo.get(original.id)!!.deleted)
        assertEquals(0, repo.importChatNotes(notes))
        assertEquals(TaskStatus.OPEN, repo.get(task)!!.entryStatus)
        assertFalse(repo.get(task)!!.deleted)
    }

    @Test
    fun previewCheckAndUndoUpdateAllLinkedNotesInRoom() = runBlocking {
        val n = NoteDraft("Список", "- [ ] [[tasks/t|Краска]]")
        repo.saveNote(NoteEdit("n", null, n, TaskDraft("Краска", day = today()), "t"))
        repo.saveNote(NoteEdit("other", null, n))
        for (done in listOf(true, false)) {
            val before = NoteDraft.of(repo.get("n")!!)
            repo.saveNote(Notebook.toggle("n", before, 0, listOf(repo.get("t")!!))!!)
            assertEquals(if (done) TaskStatus.DONE else TaskStatus.OPEN, repo.get("t")!!.entryStatus)
            for (id in listOf("n", "other")) {
                assertEquals(if (done) n.body.replace("[ ]", "[x]") else n.body, repo.get(id)!!.body)
                assertTrue(TaskMerge.conflicts(repo.get(id)!!).isEmpty())
            }
        }
    }

    @Test
    fun archivedNoteReflectsTaskAndUndoInRoom() = runBlocking {
        val note = NoteDraft("Мастерская", "- [ ] Краска\n- [x] Кисть", folder = "Дом/Лето")
        repo.saveNote(NoteEdit("n", null, note))
        val edit = Notebook.task("n", note, 8, 8, TaskDraft("Краска", day = today()), "t")
        repo.saveNote(edit)
        repo.saveNote(NoteEdit("n", edit.after, edit.after.copy(archived = true)))
        assertEquals(TaskStatus.OPEN, repo.get("t")!!.entryStatus)
        repo.setDone("t", true)
        val checked = NoteDraft.of(repo.get("n")!!)
        assertTrue(checked.archived)
        assertEquals("- [x] [[tasks/t|Краска]]\n- [x] Кисть", checked.body)
        repo.setDone("t", false)
        val restored = NoteDraft.of(repo.get("n")!!)
        assertEquals(edit.after.copy(archived = true), restored)
        repo.saveNote(NoteEdit("n", restored, restored.copy(archived = false)))
        assertEquals(edit.after, NoteDraft.of(repo.get("n")!!))
        assertTrue(TaskMerge.conflicts(repo.get("n")!!).isEmpty())
    }

    @Test
    fun tomorrowOnCompletedTaskRequiresExplicitReopen() = runBlocking {
        val day = today()
        val id = repo.create(TaskDraft("Отчёт", day = day))
        repo.setDone(id, true)
        val draft = TaskDraft.of(repo.get(id)!!, day)
        repo.update(id, draft.copy(moveReason = "Жду ответ", day = day + 1))
        assertEquals(day + 1, repo.get(id)!!.dueDay)
        assertEquals(TaskStatus.DONE, repo.get(id)!!.entryStatus)
        assertTrue(openByDay(repo.allEntries.first(), day + 1, day + 1).isEmpty())
        assertEquals(id, repo.doneBetween(day, day).first().single().entryId)
        val moved = repo.update(id, draft.copy(moveReason = "Жду ответ", day = day + 2, dateEdit = DateEdit.REOPEN))!!
        assertEquals(TaskStatus.OPEN, moved.second.entryStatus)
        assertNull(moved.second.completedDay)
        assertEquals(id, openByDay(repo.allEntries.first(), day + 2, day + 2).getValue(day + 2).single().entry.id)
        assertEquals(id, repo.doneBetween(day, day).first().single().entryId)
        repo.restoreMove(moved.first, moved.second)
        assertEquals(TaskStatus.DONE, repo.get(id)!!.entryStatus)
    }

    @Test
    fun tomorrowInCalendarAfterEditingDueTask() = runBlocking {
        val day = today()
        val once = repo.create(TaskDraft("Разовая", day = day))
        val daily = repo.create(TaskDraft("Каждый день", day = day, repeat = RepeatRule.Daily))
        val weekly = repo.create(TaskDraft("По понедельникам", day = day, repeat = RepeatRule.Weekly(setOf(java.time.DayOfWeek.MONDAY))))
        for (id in listOf(once, daily, weekly)) {
            val draft = TaskDraft.of(repo.get(id)!!, day)
            repo.update(id, draft.copy(moveReason = "Жду ответ", day = day + 1))
        }
        fun placed(entries: List<EntryEntity>) = openByDay(entries, day, day + 7)
        val calendar = placed(repo.allEntries.first())
        assertTrue(calendar[day].isNullOrEmpty())
        assertEquals(setOf(once, daily), calendar.getValue(day + 1).map { it.entry.id }.toSet())
        assertTrue(calendar.getValue(day + 2).single().projected)
        assertEquals(day + 7, repo.get(weekly)!!.dueDay)
        // «На завтра» для исходной серии, до изменения её расписания.
        val another = repo.create(TaskDraft("Отдельный перенос", day = day, repeat = repo.get(weekly)!!.rule))
        repo.reschedule(another, day + 1, reason = "Жду ответ")
        val moved = placed(repo.allEntries.first())
        assertTrue(moved.getValue(day + 1).any { it.entry.id == another && !it.projected })
        assertTrue(moved.getValue(day + 7).any { it.entry.id == another && it.projected })
    }

    @Test
    fun `отметки для серий не обрезаются после 800 дней`() = runBlocking {
        val start = today() - 899
        val id = repo.saveHabit(null, "Зарядка", null)
        db.entries().upsert(repo.get(id)!!.copy(repeatAnchor = start))
        db.journal().insertAll((start..today()).map { day ->
            JournalEntity(entryId = id, event = JournalEvent.DONE, day = day, at = day * 86_400_000L,
                kind = "HABIT", priority = 1, rollovers = 0)
        })
        val marks = repo.habitMarks.first().getValue(id)
        val info = com.sonnik.pin.engine.HabitInfo(id, startDay = start, doneDays = marks.keys)
        val stats = com.sonnik.pin.engine.Habits.stats(info, today())
        assertEquals(900, stats.current)
        assertEquals(900, stats.best)
    }

    /** Момент отметки подпункта, как его пишет правило сохранения, — по часам хранилища ([now]). */
    private fun mark(at: LocalDateTime = now): String = " ✅ " + MdDoc.formatInstant(at.atZone(zone).toInstant().toEpochMilli())

    @Test
    fun `перенос досчитывается и пишется в журнал по ночам`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Купить хлеб", day = day0, priority = Priority.HIGH))
        now = now.plusDays(3)
        assertEquals(1, repo.rollover())
        assertEquals(0, repo.rollover())

        val entry = repo.get(id)!!
        assertEquals(day0 + 3, entry.dueDay)
        assertEquals(day0, entry.originalDay)
        assertEquals(3, entry.rollovers)
        val events = db.journal().between(day0, day0 + 3)
        assertEquals(listOf(day0, day0 + 1, day0 + 2), events.map { it.day })
        assertTrue(events.all { it.event == JournalEvent.ROLLED })
        assertEquals(listOf(1, 2, 3), events.map { it.rollovers })
        assertEquals(day0 + 3, repo.settings().lastRolloverDay)
    }

    @Test
    fun `выполнение после переноса — не вовремя, отмена убирает запись журнала`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Позвонить", day = day0))
        now = now.plusDays(1)
        repo.rollover()
        repo.setDone(id, true)

        val done = repo.get(id)!!
        assertEquals(TaskStatus.DONE, done.entryStatus)
        assertEquals(day0 + 1, done.completedDay)
        val completion = db.journal().between(day0 + 1, day0 + 1).single { it.event == JournalEvent.DONE }
        assertFalse(completion.onTime)
        assertEquals(1, completion.rollovers)

        repo.setDone(id, false)
        assertEquals(TaskStatus.OPEN, repo.get(id)!!.entryStatus)
        assertTrue(db.journal().between(day0 + 1, day0 + 1).none { it.event == JournalEvent.DONE })
    }

    @Test
    fun `выполнение в ночь до границы засчитывается вчерашнему дню`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Ночная задача", day = day0))
        now = LocalDateTime.of(2026, 11, 3, 1, 30)
        assertEquals(day0, today())
        repo.setDone(id, true)
        val entry = repo.get(id)!!
        assertEquals(day0, entry.completedDay)
        assertTrue(db.journal().between(day0, day0).single().onTime)
    }

    @Test
    fun `смена даты вручную сбрасывает исходный день и переносы`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0))
        now = now.plusDays(2)
        repo.rollover()
        repo.update(id, TaskDraft("Отчёт", moveReason = "Жду ответ", day = day0 + 5, tags = listOf("#Работа", "работа", " дом ")))
        val entry = repo.get(id)!!
        assertEquals(day0 + 5, entry.originalDay)
        assertEquals(0, entry.rollovers)
        assertEquals(listOf("работа", "дом"), entry.tagList)
    }

    @Test
    fun `удаление — пометкой`() = runBlocking {
        val id = repo.create(TaskDraft("Лишнее", day = today()))
        repo.delete(id)
        assertTrue(repo.get(id)!!.deleted)
        assertTrue(repo.datedEntries.first().none { it.id == id })
        assertNull(repo.datedEntries.first().firstOrNull())
    }

    @Test
    fun `периодическая — выполнение ставит следующий повтор, отмена возвращает`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Зарядка", day = day0, repeat = RepeatRule.Daily))
        repo.setDone(id, true)
        var entry = repo.get(id)!!
        assertEquals(TaskStatus.OPEN, entry.entryStatus)
        assertEquals(day0 + 1, entry.dueDay)
        assertEquals(day0, entry.completedDay)
        val done = db.journal().between(day0, day0).single()
        assertEquals(day0, done.occurrenceDay)
        assertTrue(done.onTime)

        repo.setDone(id, false)
        entry = repo.get(id)!!
        assertEquals(day0, entry.dueDay)
        assertNull(entry.completedDay)
        assertTrue(db.journal().between(day0, day0).none { it.event == JournalEvent.DONE })
    }

    @Test
    fun `периодическая — новый повтор с чистым списком, снятие отметки возвращает галочки`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [ ] пыль\n- [ ] пол\n- [ ] окна", day0, repeat = RepeatRule.Daily))
        repo.setBody(id, "- [x] пыль\n- [x] пол\n- [ ] окна")
        repo.setDone(id, true)

        // Следующий повтор — с чистым списком; описание выполненного сохранено для «Выполнено» — с моментами отметки пунктов.
        var entry = repo.get(id)!!
        assertEquals(day0 + 1, entry.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол\n- [ ] окна", entry.body)
        val marked = "- [x] пыль${mark()}\n- [x] пол${mark()}\n- [ ] окна"
        assertEquals(marked, entry.completedBody)
        val doneCard = entry.toSnapshot()!!.copy(status = TaskStatus.DONE, currentDay = day0, originalDay = day0)
        assertEquals(marked, entry.bodyFor(doneCard))
        assertEquals("- [ ] пыль\n- [ ] пол\n- [ ] окна", entry.bodyFor(entry.toSnapshot()!!))

        now = now.plusMinutes(5)
        repo.setDone(id, false)
        entry = repo.get(id)!!
        assertEquals(day0, entry.dueDay)
        // Галочки вернулись — вместе с их моментами.
        assertEquals(marked, entry.body)
        assertNull(entry.completedBody)
    }

    @Test
    fun `снятие отметки не затирает работу над описанием следующего повтора`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [ ] пыль\n- [ ] пол", day0, repeat = RepeatRule.Daily))
        repo.setBody(id, "- [x] пыль\n- [ ] пол")
        repo.setDone(id, true)
        assertEquals("- [ ] пыль\n- [ ] пол", repo.get(id)!!.body)
        // Следующий повтор уже начат…
        now = now.plusMinutes(5)
        repo.setBody(id, "- [ ] пыль\n- [x] пол")
        now = now.plusMinutes(5)
        repo.setDone(id, false)
        // …повтор вернулся, а правка осталась — отмеченный в ней пункт со своим моментом.
        val entry = repo.get(id)!!
        assertEquals(day0, entry.dueDay)
        assertEquals("- [ ] пыль\n- [x] пол${mark(now.minusMinutes(5))}", entry.body)
        assertNull(entry.completedBody)
    }

    @Test
    fun `черновик редактора и отметка «выполнено» — одной транзакцией`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [ ] пыль", day0, repeat = RepeatRule.Daily))
        val draft = TaskDraft("Уборка", "- [x] пыль\n- [ ] пол", day0, repeat = RepeatRule.Daily)
        repo.saveAndToggle(id, draft, done = true)
        // В «completedBody» — уже поправленное описание с галочками на момент отметки; следующий повтор — с чистым списком.
        val entry = repo.get(id)!!
        assertEquals(day0 + 1, entry.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол", entry.body)
        assertEquals("- [x] пыль${mark()}\n- [ ] пол", entry.completedBody)
        assertEquals(1, db.journal().between(day0, day0).count { it.event == JournalEvent.DONE })
        // Снятие отметки тем же способом: повтор вернулся.
        now = now.plusMinutes(5)
        repo.saveAndToggle(id, draft, done = false)
        assertEquals(day0, repo.get(id)!!.dueDay)
        // Записи нет — ничего не происходит.
        repo.saveAndToggle("нет-такой", draft, done = true)
        assertNull(repo.get("нет-такой"))
    }

    @Test
    fun `периодическая — пропуск повтора снимает галочки`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [x] пыль\n- [ ] пол", day0, repeat = RepeatRule.Daily))
        repo.skipOccurrence(id)
        val entry = repo.get(id)!!
        assertEquals(day0 + 1, entry.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол", entry.body)
        assertNull(entry.completedBody)
    }

    @Test
    fun `периодическая — пропущенный ночью повтор начинается с чистого списка`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [ ] пыль\n- [ ] пол", day0, repeat = RepeatRule.Daily))
        repo.setBody(id, "- [x] пыль\n- [ ] пол")
        val before = repo.get(id)!!.updatedAt
        now = now.plusDays(1)
        assertEquals(1, repo.rollover())
        // Повтор закрыт как пропущенный, следующий — с чистым списком; время изменения прежнее — это расчёт.
        val entry = repo.get(id)!!
        assertEquals(day0 + 1, entry.originalDay)
        assertEquals("- [ ] пыль\n- [ ] пол", entry.body)
        assertEquals(before, entry.updatedAt)
        assertEquals(0, repo.rollover())
    }

    @Test
    fun `периодическая — перенос в пределах повтора сохраняет галочки`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", "- [x] сводка\n- [ ] выводы", day0, repeat = RepeatRule.EveryNDays(3)))
        now = now.plusDays(1)
        repo.rollover()
        val entry = repo.get(id)!!
        assertEquals(day0, entry.originalDay)
        assertEquals(day0 + 1, entry.dueDay)
        assertEquals("- [x] сводка\n- [ ] выводы", entry.body)
    }

    @Test
    fun `галочки, унесённые на новый повтор прежней версией, снимаются — пока запись не правили с отметки`() = runBlocking {
        val day0 = today()
        val list = "- [x] пыль\n- [ ] пол"
        val a = repo.create(TaskDraft("Уборка", list, day0, repeat = RepeatRule.Daily))
        val b = repo.create(TaskDraft("Полив", list, day0, repeat = RepeatRule.Daily))
        // Так их оставила версия до 0.97: выполненный повтор уведён на следующий, галочки и время изменения на месте.
        val at = repo.now()
        for (id in listOf(a, b)) {
            db.entries().upsert(repo.get(id)!!.copy(originalDay = day0 + 1, dueDay = day0 + 1, completedAt = at, completedDay = day0, updatedAt = at))
        }
        // А эту после отметки уже правили — не трогаем.
        db.entries().upsert(repo.get(b)!!.copy(updatedAt = at + 60_000))

        assertEquals(1, repo.rollover())
        assertEquals("- [ ] пыль\n- [ ] пол", repo.get(a)!!.body)
        assertEquals(list, repo.get(a)!!.completedBody)
        assertEquals(at, repo.get(a)!!.updatedAt)
        assertEquals(list, repo.get(b)!!.body)
        assertNull(repo.get(b)!!.completedBody)
        assertEquals(0, repo.rollover())
    }

    @Test
    fun `описание выполненного повтора доезжает через файл`() = runBlocking {
        val day0 = today()
        val body = "Заметка: \"всё\" и C:\\new\n- [x] пыль\n- [ ] пол"
        val id = repo.create(TaskDraft("Уборка", body, day0, repeat = RepeatRule.Daily))
        repo.setDone(id, true)
        val files = repo.exportFiles()
        // В шапке — одной строкой в кавычках: кавычки и обратные слэши удвоены, переводы строк — как \n.
        assertTrue(files.first { it.path.startsWith("tasks/") }.text.contains("""completed_body: "Заметка: \"всё\" и C:\\new\n- [x] пыль\n- [ ] пол${'"'}"""))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }.importFiles(files.map { it.path to it.text })
            assertEquals(repo.get(id), other.entries().get(id))
        } finally {
            other.close()
        }
    }

    @Test
    fun `периодическая — пропущенные повторы закрываются без дублей`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Полив", day = day0, repeat = RepeatRule.EveryNDays(2)))
        now = now.plusDays(5)
        repo.rollover()
        val entry = repo.get(id)!!
        // Повторы day0 и +2 пропущены, повтор +4 висит до +6 и перенесён на +5.
        assertEquals(day0 + 4, entry.originalDay)
        assertEquals(day0 + 5, entry.dueDay)
        assertEquals(1, entry.rollovers)
        val events = db.journal().between(day0, day0 + 5)
        assertEquals(listOf(day0, day0 + 2), events.filter { it.event == JournalEvent.MISSED }.map { it.day })
        assertEquals(listOf(day0, day0 + 2, day0 + 4), events.filter { it.event == JournalEvent.ROLLED }.map { it.day })
        assertEquals(listOf(1, 1, 1), events.filter { it.event == JournalEvent.ROLLED }.map { it.rollovers })
    }

    @Test
    fun `периодическая по дням недели начинается с ближайшего подходящего дня`() = runBlocking {
        // 2 ноября 2026 — понедельник; повтор по пятницам.
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0, repeat = RepeatRule.Weekly(setOf(java.time.DayOfWeek.FRIDAY))))
        val entry = repo.get(id)!!
        assertEquals(day0 + 4, entry.dueDay)
        assertEquals(day0, entry.repeatAnchor)
        // Правка без смены правила и даты не сбрасывает повтор.
        repo.update(id, TaskDraft("Отчёт за неделю", day = day0, repeat = RepeatRule.Weekly(setOf(java.time.DayOfWeek.FRIDAY))))
        assertEquals(day0 + 4, repo.get(id)!!.dueDay)
        assertEquals("Отчёт за неделю", repo.get(id)!!.title)
    }

    @Test
    fun `человек с днём рождения — задача «Поздравить» и напоминание за неделю`() = runBlocking {
        val day0 = today() // 2 ноября 2026
        val id = repo.savePerson(null, "Аня", Relation.WIFE.name, "", RecordEdits.Birthday(11, 9, 1997), listOf(7, 1))
        val birthday = db.entries().all().single { it.entryType == EntryType.BIRTHDAY }
        assertEquals(id, birthday.personId)
        assertEquals(day0 + 7, birthday.dueDay)
        assertEquals("Поздравить: Аня", birthday.title)

        val (_, notices) = repo.occasionNotices(day0)
        assertEquals("Через 7 дней — день рождения: Аня, 29 лет — купить подарок", Occasions.describe(notices.single()))

        // Купленный подарок снимает «купить подарок».
        val gift = repo.saveGift(null, RecordEdits.GiftDraft("Наушники", id, birthday.id, "", "", GiftStatus.IDEA))
        repo.setGiftStatus(gift, GiftStatus.BOUGHT)
        assertFalse(repo.occasionNotices(day0).second.single().needGift)

        // День рождения прошёл без поздравления — пропуск и следующий год, а не перенос.
        now = now.plusDays(8)
        repo.rollover()
        val next = repo.get(birthday.id)!!
        assertEquals(java.time.LocalDate.of(2027, 11, 9).toEpochDay(), next.dueDay)
        assertEquals(0, next.rollovers)
        assertEquals(JournalEvent.MISSED, db.journal().all().single().event)

        repo.deletePerson(id)
        assertTrue(repo.get(birthday.id)!!.deleted)
        assertTrue(repo.get(gift)!!.deleted)
    }

    @Test
    fun `ответственный хранится, переименование переписывает поручения, удаление человека оставляет задачи`() = runBlocking {
        val day0 = today()
        val pid = repo.savePerson(null, "Аня", Relation.WIFE.name, "", null, emptyList())
        val id = repo.create(TaskDraft("Ремонт", "- [ ] Выключить автомат [[Аня]]", day0, personIds = listOf(pid)))
        assertEquals(pid, repo.get(id)!!.personId)

        // Имя сменилось — порученный пункт назван по-новому, ответственный тот же.
        repo.savePerson(pid, "Мама", Relation.WIFE.name, "", null, emptyList())
        assertEquals("- [ ] Выключить автомат [[Мама]]", repo.get(id)!!.body)
        assertEquals(pid, repo.get(id)!!.personId)

        // Человек удалён — задача жива, только без ответственного.
        repo.deletePerson(pid)
        val task = repo.get(id)!!
        assertFalse(task.deleted)
        assertNull(task.personId)
        assertEquals("Ремонт", task.title)
    }

    @Test
    fun `несколько ответственных хранятся, доезжают через файл, удаление одного оставляет другого`() = runBlocking {
        val day0 = today()
        val a = repo.savePerson(null, "Аня", Relation.WIFE.name, "", null, emptyList())
        val b = repo.savePerson(null, "Борис", Relation.FRIEND.name, "", null, emptyList())
        val id = repo.create(TaskDraft("Ремонт", day = day0, personIds = listOf(b, a)))
        assertEquals(listOf(b, a), repo.get(id)!!.personIdList)

        val files = repo.exportFiles()
        assertTrue(files.single { it.text.contains("title: Ремонт") }.text.contains("people_id: [$b, $a]"))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo2 = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repo2.importFiles(files.map { it.path to it.text })
            assertEquals(listOf(b, a), repo2.get(id)!!.personIdList)
        } finally {
            other.close()
        }

        // Одного удалили — второй остался, уже в прежнем поле.
        repo.deletePerson(a)
        assertEquals(b, repo.get(id)!!.personId)
        assertNull(repo.get(id)!!.personIds)

        // Id, написанные руками, бывают частью другого id: задача, где id удаляемого — лишь кусок чужого, не тронута.
        val c = repo.savePerson(null, "Вика", Relation.OTHER.name, "", null, emptyList())
        val stranger = repo.get(repo.create(TaskDraft("Чужая", day = day0)))!!.copy(personId = null, personIds = "zz$c-yy,ww", updatedAt = 123L)
        db.entries().upsert(stranger)
        repo.deletePerson(c)
        assertEquals(stranger, repo.get(stranger.id))
    }

    @Test
    fun `ответственные, оставшиеся в чужих полях старой версии, при старте переносятся в свои — один раз`() = runBlocking {
        val a = repo.savePerson(null, "Аня", Relation.WIFE.name, "", null, emptyList())
        val b = repo.savePerson(null, "Борис", Relation.FRIEND.name, "", null, emptyList())
        val id = repo.create(TaskDraft("Ремонт", day = today()))
        // Такую запись оставляла версия до 1.08, прочитав файл с несколькими ответственными.
        val before = repo.get(id)!!.copy(extra = MdFiles.encodeExtra(mapOf("people_id" to "$b, $a")))
        db.entries().upsert(before)
        assertEquals(emptyList<String>(), repo.get(id)!!.personIdList)

        assertEquals(1, repo.adoptResponsibles())
        assertEquals(listOf(b, a), repo.get(id)!!.personIdList)
        assertNull(repo.get(id)!!.extra)
        assertEquals(before.updatedAt, repo.get(id)!!.updatedAt)
        assertEquals(0, repo.adoptResponsibles())
    }

    @Test
    fun `праздники засеваются один раз и не попадают в журнал`() = runBlocking {
        repo.seedHolidays()
        repo.seedHolidays()
        val holidays = db.entries().all().filter { it.entryType == EntryType.HOLIDAY }
        assertEquals(com.sonnik.pin.engine.Holidays.RU.size, holidays.size)
        // 2 ноября: ближайший — 4 ноября.
        assertEquals(today() + 2, repo.get("holiday-unity")!!.dueDay)
        now = now.plusDays(5)
        repo.rollover()
        assertEquals(java.time.LocalDate.of(2027, 11, 4).toEpochDay(), repo.get("holiday-unity")!!.dueDay)
        assertTrue(db.journal().all().isEmpty())
        repo.setDisabled("holiday-unity", true)
        assertTrue(repo.get("holiday-unity")!!.disabled)
    }

    @Test
    fun `план превращается в задачу`() = runBlocking {
        val id = repo.savePlan(null, "Съездить в Казань", "", PlanScope.Year(2027), listOf("путешествия"))
        assertEquals("2027", repo.get(id)!!.planScope)
        assertNull(repo.get(id)!!.dueDay)
        repo.planToTask(id, today() + 3)
        val task = repo.get(id)!!
        assertEquals(EntryType.ONE_TIME, task.entryType)
        assertEquals(today() + 3, task.dueDay)
        assertNull(task.planScope)
    }

    @Test
    fun `экспорт и импорт в md без потерь`() = runBlocking {
        val day0 = today()
        val pid = repo.savePerson(null, "Аня", Relation.WIFE.name, "любит кофе", RecordEdits.Birthday(11, 9, 1997), listOf(7, 1))
        val task = repo.create(TaskDraft("Купить: хлеб", "- [ ] бородинский", day0, 18 * 60, Priority.HIGH, listOf("дом"), null))
        repo.create(TaskDraft("Зарядка", day = day0, repeat = RepeatRule.Weekly(setOf(java.time.DayOfWeek.MONDAY))))
        repo.saveGift(null, RecordEdits.GiftDraft("Наушники", pid, null, "12 000 ₽", "https://example.com", GiftStatus.IDEA))
        repo.savePlan(null, "Казань", "", PlanScope.Year(2027), emptyList())
        repo.setDone(task, true)
        val files = repo.exportFiles()
        assertTrue(files.any { it.path == "people/Аня.md" })
        assertTrue(files.any { it.path.startsWith("tasks/") && it.text.contains("title: \"Купить: хлеб\"") })
        assertTrue(files.any { it.path.startsWith("journal/") })

        // Импорт в пустую базу даёт те же записи.
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo2 = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            val report = repo2.importFiles(files.map { it.path to it.text })
            assertEquals(6, report.added)
            assertTrue(report.skipped.isEmpty())
            val a = db.entries().all().associateBy { it.id }
            val b = other.entries().all().associateBy { it.id }
            assertEquals(a.keys, b.keys)
            for ((id, e) in a) assertEquals(e.copy(updatedAt = 0, createdAt = 0), b.getValue(id).copy(updatedAt = 0, createdAt = 0))
            assertEquals(db.journal().all().map { it.copy(id = 0) }, other.journal().all().map { it.copy(id = 0) })
            assertEquals("любит кофе", other.people().get(pid)!!.note)

            // Повторный импорт ничего не дублирует.
            val again = repo2.importFiles(files.map { it.path to it.text })
            assertEquals(0, again.added)
            assertEquals(0, again.journal)
        } finally {
            other.close()
        }
    }

    @Test
    fun `импорт файла, правленного руками`() = runBlocking {
        val id = repo.create(TaskDraft("Отчёт", day = today(), tags = listOf("работа")))
        val text = "---\nid: $id\ntitle: Отчёт за квартал\nunknown_field: 42\nupdated: 2030-01-01T00:00:00+03:00\n---\n- [x] готово\n"
        val report = repo.importFiles(listOf("tasks/x.md" to text, "tasks/new.md" to "# Новая задача\nбез шапки", "bad.md" to "---\n---\n"))
        assertEquals(1, report.updated)
        assertEquals(1, report.added)
        assertEquals(listOf("bad.md"), report.skipped)
        val e = repo.get(id)!!
        assertEquals("Отчёт за квартал", e.title)
        assertEquals(listOf("работа"), e.tagList) // поля, которых нет в файле, не сбрасываются
        assertEquals("- [x] готово", e.body)
        assertTrue(repo.exportFiles().first { it.text.contains(id) }.text.contains("unknown_field: 42"))
    }

    @Test
    fun `убранные время, вложение, список и теги доезжают до другого устройства`() = runBlocking {
        val listId = repo.saveList(null, "Дом", com.sonnik.pin.engine.ListColor.GREEN)
        val id = repo.create(TaskDraft("Позвонить", day = today(), timeMinutes = 18 * 60, tags = listOf("дом")))
        repo.setList(id, listId)
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repoB = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            assertEquals(18 * 60, repoB.get(id)!!.timeMinutes)
            now = now.plusMinutes(5)
            repo.update(id, TaskDraft("Позвонить", day = today()))
            repo.setList(id, null)
            repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            val e = repoB.get(id)!!
            assertNull(e.timeMinutes)
            assertNull(e.listId)
            assertEquals("", e.tags)
        } finally {
            other.close()
        }
    }

    @Test
    fun `своя категория человека сохраняется и переживает экспорт`() = runBlocking {
        val id = repo.savePerson(null, "Олег", "Крёстный", "", null, emptyList())
        val husband = repo.savePerson(null, "Саша", "муж", "", null, emptyList())
        assertEquals("крёстный", db.people().get(id)!!.relation)
        assertEquals("HUSBAND", db.people().get(husband)!!.relation)
        val files = repo.exportFiles()
        assertTrue(files.single { it.path == "people/Олег.md" }.text.contains("relation: крёстный"))
        assertTrue(files.single { it.path == "people/Саша.md" }.text.contains("relation: husband"))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }.importFiles(files.map { it.path to it.text })
            assertEquals("крёстный", other.people().get(id)!!.relation)
            assertEquals("HUSBAND", other.people().get(husband)!!.relation)
        } finally {
            other.close()
        }
    }

    @Test
    fun `неизвестные поля человека и списка переживают импорт, правку в приложении и экспорт`() = runBlocking {
        val pid = repo.savePerson(null, "Аня", Relation.WIFE.name, "", null, emptyList())
        val lid = repo.saveList(null, "Дом", com.sonnik.pin.engine.ListColor.GREEN)
        // В файле руками дописали поля, которых Pin не знает.
        val report = repo.importFiles(listOf(
            "people/Аня.md" to "---\nid: $pid\ntype: person\nname: Аня\nrelation: wife\nник: anya\ncreated: 2026-11-01T18:05:00Z\nupdated: 2030-01-01T00:00:00+03:00\n---\n",
            "lists/Дом.md" to "---\nid: $lid\ntype: list\nname: Дом\ncolor: green\nicon: house\ncreated: 2026-11-01T18:05:00Z\nupdated: 2030-01-01T00:00:00+03:00\n---\n",
        ))
        assertEquals(2, report.updated)
        assertEquals(mapOf("ник" to "anya"), MdFiles.decodeExtra(db.people().get(pid)!!.extra))
        assertEquals(mapOf("icon" to "house"), MdFiles.decodeExtra(db.lists().get(lid)!!.extra))
        // Правка в приложении чужие поля не трогает.
        now = now.plusDays(1)
        repo.savePerson(pid, "Мама", Relation.WIFE.name, "", null, emptyList())
        repo.saveList(lid, "Дом и дача", com.sonnik.pin.engine.ListColor.GREEN)
        assertEquals(mapOf("ник" to "anya"), MdFiles.decodeExtra(db.people().get(pid)!!.extra))
        assertEquals(mapOf("icon" to "house"), MdFiles.decodeExtra(db.lists().get(lid)!!.extra))
        // Экспорт пишет их обратно, импорт в другую базу приносит те же.
        val files = repo.exportFiles()
        assertTrue(files.single { it.key == "p:$pid" }.text.contains("ник: anya\n"))
        assertTrue(files.single { it.key == "l:$lid" }.text.contains("icon: house\n"))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }.importFiles(files.map { it.path to it.text })
            assertEquals(mapOf("ник" to "anya"), MdFiles.decodeExtra(other.people().get(pid)!!.extra))
            assertEquals(mapOf("icon" to "house"), MdFiles.decodeExtra(other.lists().get(lid)!!.extra))
        } finally {
            other.close()
        }
    }

    @Test
    fun `разбор дня — оставить, отложить, в планы, пропустить повтор`() = runBlocking {
        val day0 = today()
        val a = repo.create(TaskDraft("Хвост", day = day0))
        val b = repo.create(TaskDraft("Потом", day = day0))
        val c = repo.create(TaskDraft("Когда-нибудь", day = day0, timeMinutes = 600))
        val d = repo.create(TaskDraft("Зарядка", day = day0, repeat = RepeatRule.Daily))
        now = now.plusDays(1)
        repo.rollover()
        val today = today()
        assertEquals(1, repo.get(a)!!.rollovers)

        repo.reschedule(a, today)
        assertEquals(0, repo.get(a)!!.rollovers)
        assertEquals(today, repo.get(a)!!.originalDay)

        repo.reschedule(b, today + 3, reason = "Жду ответ")
        assertEquals(today + 3, repo.get(b)!!.dueDay)

        repo.moveToPlans(c)
        val plan = repo.get(c)!!
        assertEquals(EntryType.PLAN, plan.entryType)
        assertNull(plan.dueDay)
        assertEquals("someday", plan.planScope)

        // Ежедневная уже встала на сегодня сама; пропуск — на завтра и пропуск в журнале.
        repo.skipOccurrence(d)
        assertEquals(today + 1, repo.get(d)!!.dueDay)
        assertTrue(db.journal().all().any { it.entryId == d && it.event == JournalEvent.MISSED && it.day == today })
    }

    @Test
    fun `напоминание заранее сохраняется и уходит в файл, отложенное — нет`() = runBlocking {
        val id = repo.create(TaskDraft("Созвон", day = today(), timeMinutes = 18 * 60, remindBefore = 15))
        repo.snooze(id, 123_000L)
        val e = repo.get(id)!!
        assertEquals(15, e.remindBefore)
        assertEquals(123_000L, e.snoozeUntil)
        val text = repo.exportFiles().single { it.text.contains(id) }.text
        assertTrue(text.contains("remind_before: 15"))
        assertFalse(text.contains("snooze"))
        // Правка сбрасывает отложенное.
        repo.update(id, TaskDraft("Созвон", day = today(), timeMinutes = 18 * 60, remindBefore = 30))
        assertNull(repo.get(id)!!.snoozeUntil)
        assertEquals(30, repo.get(id)!!.remindBefore)
    }

    @Test
    fun `важные даты — сохраняются, не становятся задачами и доезжают через файлы`() = runBlocking {
        val day = java.time.LocalDate.of(2026, 11, 10).toEpochDay()
        val award = repo.saveMoment(null, "Пришла награда", "Грамота за проект", day, null, listOf("работа"))
        val vacation = repo.saveMoment(null, "Отпуск", "", day, com.sonnik.pin.engine.Moments.endOf(day, 17), emptyList(), " отпуска ")
        repo.rollover()
        val v = repo.get(vacation)!!
        assertEquals(EntryType.MOMENT, v.entryType)
        assertEquals(day + 16, v.momentEnd)
        assertNull(v.dueDay)
        // Не задача: без дня задачи, значит, нет на «Сегодня», нет переноса и напоминаний.
        assertEquals(0, v.rollovers)
        assertNull(repo.get(award)!!.momentEnd)

        val files = repo.exportFiles()
        val file = files.single { it.text.contains(vacation) }
        assertEquals("moments/2026-11-10 Отпуск.md", file.path)
        assertTrue(file.text.contains("type: moment"))
        assertTrue(file.text.contains("date: 2026-11-10"))
        assertTrue(file.text.contains("end: 2026-11-26"))
        assertTrue(file.text.contains("group: Отпуска"))
        assertTrue(!file.text.contains("priority:"))

        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo2 = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repo2.importFiles(files.map { it.path to it.text })
            assertEquals(v.copy(updatedAt = 0, createdAt = 0), other.entries().get(vacation)!!.copy(updatedAt = 0, createdAt = 0))
            assertEquals("Грамота за проект", other.entries().get(award)!!.body)
            // Период убрали — стал одной датой; это тоже доезжает (правка позже — новее).
            now = now.plusMinutes(5)
            repo.saveMoment(vacation, "Отпуск", "", day, null, emptyList())
            repo2.importFiles(repo.exportFiles().map { it.path to it.text })
            assertNull(other.entries().get(vacation)!!.momentEnd)
            // И группу убрали — тоже доезжает.
            assertNull(other.entries().get(vacation)!!.momentGroup)
            // «По настоящее время» доезжает, а потом и дата окончания.
            now = now.plusMinutes(5)
            repo.saveMoment(vacation, "Отпуск", "", day, day + 30, emptyList(), ongoing = true)
            val ongoingFile = repo.exportFiles().single { it.text.contains(vacation) }
            assertTrue(ongoingFile.text.contains(Regex("""ongoing: "?true"?""")))
            assertTrue(!ongoingFile.text.contains("end:"))
            repo2.importFiles(repo.exportFiles().map { it.path to it.text })
            assertTrue(other.entries().get(vacation)!!.momentOngoing)
            assertNull(other.entries().get(vacation)!!.momentEnd)
            now = now.plusMinutes(5)
            repo.saveMoment(vacation, "Отпуск", "", day, day + 20, emptyList())
            repo2.importFiles(repo.exportFiles().map { it.path to it.text })
            assertEquals(false, other.entries().get(vacation)!!.momentOngoing)
            assertEquals(day + 20, other.entries().get(vacation)!!.momentEnd)
            // «Напоминать каждый год» доезжает и попадает в уведомления в годовщину.
            now = now.plusMinutes(5)
            repo.saveMoment(vacation, "Отпуск", "", day, day + 20, emptyList(), remind = com.sonnik.pin.engine.Moments.Remind(com.sonnik.pin.engine.Moments.Every.YEAR))
            assertTrue(repo.exportFiles().single { it.text.contains(vacation) }.text.contains("remind_every: year"))
            repo2.importFiles(repo.exportFiles().map { it.path to it.text })
            assertEquals("year", other.entries().get(vacation)!!.momentRemind)
            assertTrue(repo2.hasMomentReminders())
            assertEquals(listOf(vacation), repo2.momentNotices(day + 365).map { it.id })
            // В календаре — в сам день и в годовщину.
            assertEquals(listOf(day, day + 365), repo2.monthEvents(day - 1, day + 400).filter { it.emoji == "📍" }.map { it.day })
            assertTrue(repo2.momentNotices(day + 364).isEmpty())
        } finally {
            other.close()
        }
    }

    @Test
    fun `несколько напоминаний сохраняются и доезжают через файлы`() = runBlocking {
        val id = repo.create(TaskDraft("Созвон", day = today(), timeMinutes = 18 * 60, reminders = listOf(120, 24 * 60)))
        val e = repo.get(id)!!
        assertEquals(listOf(120, 24 * 60), e.reminderList)
        assertEquals(120, e.remindBefore)
        val file = repo.exportFiles().single { it.text.contains(id) }
        assertTrue(file.text.contains("reminders: [120, 1440]"))
        val doc = com.sonnik.pin.engine.MdDoc.parse(file.text)
        val back = MdFiles.docToEntry(doc, null, emptyList(), zone, 0L)!!
        assertEquals(listOf(120, 24 * 60), back.reminderList)
        assertEquals(listOf(120, 24 * 60), back.toSnapshot()!!.reminders)
        // Убрали все строки — «не напоминать» тоже доезжает.
        repo.update(id, TaskDraft("Созвон", day = today(), timeMinutes = 18 * 60, reminders = emptyList()))
        val none = repo.exportFiles().single { it.text.contains(id) }
        assertTrue(none.text.contains("reminders: []"))
        assertEquals(emptyList<Int>(), MdFiles.docToEntry(com.sonnik.pin.engine.MdDoc.parse(none.text), e, emptyList(), zone, 0L)!!.reminderList)
        // Файл старой версии (без reminders): одно напоминание за remind_before.
        val old = file.text.lines().filterNot { it.startsWith("reminders:") }.joinToString("\n").replace("remind_before: 120", "remind_before: 30")
        assertEquals(listOf(30), MdFiles.docToEntry(com.sonnik.pin.engine.MdDoc.parse(old), e, emptyList(), zone, 0L)!!.reminderList)
    }

    @Test
    fun `привычки — отметка, снятие, сводка по дням и экспорт`() = runBlocking {
        val today = today()
        val id = repo.saveHabit(null, "Зарядка", null)
        repo.toggleHabit(id, today)
        repo.toggleHabit(id, today + 1) // будущее — не отмечается
        assertEquals(setOf(today), repo.habitDone.first()[id])
        assertEquals(listOf(Triple(today, 1, 1)), repo.habitDays(today, today))
        // Задачи и статистика задач привычки не видят.
        assertTrue(repo.dayStats(today, today).single().done == 0)
        assertTrue(repo.exportFiles().any { it.path.startsWith("habits/") })
        // Двойной тап по кружку — одно нажатие: второе переключение тут же игнорируется, отметка остаётся.
        repo.toggleHabit(id, today)
        assertEquals(setOf(today), repo.habitDone.first()[id])
        // А через секунду — снимается как обычно.
        now = now.plusSeconds(1)
        repo.toggleHabit(id, today)
        assertTrue(repo.habitDone.first()[id].isNullOrEmpty())
    }

    @Test
    fun `минуты фокуса пишутся в журнал и не ломают статистику задач`() = runBlocking {
        val day = today()
        val id = repo.create(TaskDraft("Отчёт", day = day))
        repo.logFocus(id, 25, repo.now())
        repo.logFocus(null, 12, repo.now())
        assertEquals(listOf(Triple(day, 37, 2)), repo.focusDays(day, day))
        assertEquals(0, repo.dayStats(day, day).single().done)
        assertTrue(repo.exportFiles().single { it.path.startsWith("journal/") }.text.contains("| FOCUS |"))
    }

    @Test
    fun `списки — создание из «@», файлы и удаление без потери задач`() = runBlocking {
        val day = today()
        val home = repo.listIdFor("дом")
        assertEquals(home, repo.listIdFor("Дом"))
        assertEquals("Дом", db.lists().get(home)!!.name)
        val work = repo.saveList(null, "Работа", com.sonnik.pin.engine.ListColor.RED)
        val a = repo.create(TaskDraft("Полить цветы", day = day, listId = home))
        repo.create(TaskDraft("Отчёт", day = day, listId = work))
        val files = repo.exportFiles()
        assertTrue(files.any { it.path == "lists/Дом.md" && it.text.contains("type: list") })
        assertTrue(files.any { it.path.startsWith("tasks/") && it.text.contains("list: Дом") && it.text.contains("list_id: $home") })

        // Импорт в пустую базу восстанавливает списки и связи.
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo2 = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repo2.importFiles(files.map { it.path to it.text })
            assertEquals(setOf("Дом", "Работа"), other.lists().allWithDeleted().map { it.name }.toSet())
            assertEquals(home, other.entries().get(a)!!.listId)
        } finally {
            other.close()
        }

        // Файл, где список указан только именем.
        repo.importFiles(listOf("tasks/new.md" to "---\ntitle: Купить лампочку\nlist: работа\n---\n"))
        assertEquals(work, db.entries().all().single { it.title == "Купить лампочку" }.listId)

        repo.deleteList(home)
        assertNull(db.entries().get(a)!!.listId)
        assertTrue(db.lists().get(home)!!.deleted)
        assertEquals(listOf("Работа"), repo.lists.first().map { it.name })
    }

    @Test
    fun `план в задачу сразу со временем, подпункты отмечаются из списка`() = runBlocking {
        val day = today()
        val plan = repo.savePlan(null, "Съездить на шиномонтаж", "- [ ] записаться\n- [ ] поехать", PlanScope.Someday, emptyList())
        repo.planToTask(plan, day + 1, 18 * 60)
        val task = db.entries().get(plan)!!
        assertEquals(EntryType.ONE_TIME, task.entryType)
        assertEquals(day + 1, task.dueDay)
        assertEquals(18 * 60, task.timeMinutes)
        repo.setBody(plan, com.sonnik.pin.engine.Markdown.toggleTask(task.body, 0))
        // Отмеченный из списка подпункт — с моментом отметки.
        assertEquals("- [x] записаться${mark()}\n- [ ] поехать", db.entries().get(plan)!!.body)
    }

    @Test
    fun `напоминание привычки — время сохраняется, отметка из уведомления не снимает уже отмеченное`() = runBlocking {
        val day = today()
        val id = repo.saveHabit(null, "Зарядка", null, 7 * 60)
        repo.saveHabit(null, "Без напоминания", null)
        assertEquals(listOf("Зарядка" to 7 * 60), repo.habitAlarms().map { it.title to it.timeMinutes })
        repo.markHabit(id, day)
        repo.markHabit(id, day)
        assertEquals(setOf(day), repo.habitAlarms().single().habit.doneDays)
        assertTrue(repo.exportFiles().single { it.path.startsWith("habits/Зарядка") }.text.contains("time: \"07:00\""))
    }

    @Test
    fun `своё событие, вернувшееся из файла, не задваивается, а старые двойники убираются`() = runBlocking {
        now = now.withNano(437_000_000) // миллисекунды есть в базе, но не в файле
        val id = repo.create(TaskDraft("Записаться на даунсайз", day = today()))
        repo.setDone(id, true)
        val files = repo.exportFiles()
        val report = repo.importFiles(files.map { it.path to it.text })
        assertEquals(0, report.journal)
        assertEquals(1, db.journal().all().count { it.entryId == id && it.event == "DONE" })

        // Двойник из старых версий (то же событие без миллисекунд) — убирается.
        val original = db.journal().all().single { it.entryId == id && it.event == "DONE" }
        db.journal().insertAll(listOf(original.copy(id = 0, at = original.at / 1000 * 1000)))
        assertEquals(1, repo.dedupeJournal())
        assertEquals(1, db.journal().all().count { it.entryId == id && it.event == "DONE" })
        assertEquals(0, repo.dedupeJournal())
    }

    @Test
    fun `поделиться людьми и добавить их на другом телефоне`() = runBlocking {
        val anya = repo.savePerson(null, "Аня", Relation.WIFE.name, "любит кофе", RecordEdits.Birthday(11, 10, 1997), listOf(7, 1))
        val mama = repo.savePerson(null, "Мама", Relation.FAMILY.name, "", RecordEdits.Birthday(3, 4, null), listOf(3))
        repo.savePerson(null, "Не делиться", Relation.FRIEND.name, "", null, emptyList())
        val vcf = com.sonnik.pin.engine.VCard.write(repo.sharedPeople(listOf(anya, mama)))

        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo2 = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repo2.savePerson(null, "мама", Relation.FAMILY.name, "своя заметка", null, emptyList())
            assertEquals(2, repo2.importPeople(com.sonnik.pin.engine.VCard.parse(vcf)))
            assertEquals(setOf("Аня", "мама"), other.people().allWithDeleted().map { it.name }.toSet())
            assertEquals("своя заметка", other.people().allWithDeleted().single { it.name == "мама" }.note)
            val birthdays = other.entries().all().filter { it.entryType == EntryType.BIRTHDAY }
            assertEquals(setOf("yearly 11-10", "yearly 03-04"), birthdays.map { it.repeatRule }.toSet())
            assertEquals(1997, birthdays.single { it.repeatRule == "yearly 11-10" }.birthYear)
            // Повторный импорт ничего не добавляет.
            assertEquals(0, repo2.importPeople(com.sonnik.pin.engine.VCard.parse(vcf)))
        } finally {
            other.close()
        }
    }

    @Test
    fun `вложения едут через архив на другой телефон`() = runBlocking {
        val dirA = java.nio.file.Files.createTempDirectory("pin-a").toFile()
        val dirB = java.nio.file.Files.createTempDirectory("pin-b").toFile()
        val repoA = PinRepository(db, attachmentsDir = dirA) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
        val id = repoA.create(TaskDraft("Оплатить счёт", day = today()))
        val a = repoA.addAttachment(id, "Счёт за май.pdf", byteArrayOf(1, 2, 3))
        assertEquals(listOf(a), com.sonnik.pin.engine.Attachments.parse(db.entries().get(id)!!.attachments))
        val zip = Archive.toBytes(repoA.exportFiles(includeDeleted = true), repoA.exportBlobs())

        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repoB = PinRepository(other, attachmentsDir = dirB) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            val content = Archive.readContent(java.io.ByteArrayInputStream(zip))
            assertEquals(1, repoB.importBlobs(content.blobs))
            repoB.importFiles(content.files)
            val got = com.sonnik.pin.engine.Attachments.parse(other.entries().get(id)!!.attachments).single()
            assertEquals("Счёт за май.pdf", got.name)
            assertTrue(repoB.attachmentFile(got)!!.readBytes().contentEquals(byteArrayOf(1, 2, 3)))
        } finally {
            other.close()
        }
        repoA.removeAttachment(id, a.id)
        assertNull(db.entries().get(id)!!.attachments)
        assertTrue(!repoA.attachmentFile(a)!!.exists())
        // За собой убираем только здесь: папка нужна последней проверке выше. Последнее выражение теста — Unit:
        // deleteRecursively возвращает логическое значение, и иначе тест возвращал бы его, а JUnit отказался бы
        // запускать весь класс.
        dirA.deleteRecursively()
        dirB.deleteRecursively()
        Unit
    }

    @Test
    fun `оборванный архив со спасением — записи и целые вложения читаются, обрыв отмечен`() = runBlocking {
        repo.create(TaskDraft("Оплатить счёт", day = today()))
        val files = repo.exportFiles(includeDeleted = true)
        // Второе вложение (b.bin) не сжимается: обрыв попадает внутрь его данных.
        val noise = ByteArray(20_000).also { kotlin.random.Random(5).nextBytes(it) }
        val zip = Archive.toBytes(files, listOf("attachments/x9/a.bin" to byteArrayOf(1, 2, 3), "attachments/x9/b.bin" to noise))
        val cut = zip.copyOf(zip.size - 15_000)
        // Обычно испорченный архив не читается — ошибка целиком.
        assertTrue(runCatching { Archive.readContent(java.io.ByteArrayInputStream(cut)) }.isFailure)
        val salvaged = Archive.readContent(java.io.ByteArrayInputStream(cut), salvage = true)
        assertEquals(files.map { it.path to it.text }, salvaged.files)
        assertEquals("attachments/x9/a.bin", salvaged.blobs.single().first)
        assertTrue(salvaged.blobs.single().second.contentEquals(byteArrayOf(1, 2, 3)))
        assertEquals("Pin/attachments/x9/b.bin", salvaged.brokenAt)
        assertNull(salvaged.missing)
        // Целый архив в обоих режимах читается весь, без пометки об обрыве.
        assertNull(Archive.readContent(java.io.ByteArrayInputStream(zip)).brokenAt)
        assertEquals(2, Archive.readContent(java.io.ByteArrayInputStream(zip), salvage = true).blobs.size)
        Unit
    }

    @Test
    fun `отметка считает пункты списка — история повторов и «Подпункты» в «Итогах»`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [ ] пыль\n- [ ] пол\n- [ ] окна", day0, repeat = RepeatRule.Daily))
        repo.setBody(id, "- [x] пыль\n- [x] пол\n- [ ] окна")
        repo.setDone(id, true)
        val first = db.journal().between(day0, day0).single()
        assertEquals(2, first.itemsDone)
        assertEquals(3, first.itemsTotal)

        // Следующий повтор пропущен, ещё один выполнен целиком.
        now = now.plusDays(2)
        repo.rollover()
        repo.setBody(id, "- [x] пыль\n- [x] пол\n- [x] окна")
        repo.setDone(id, true)
        val history = repo.history(id).first()
        assertEquals(listOf(day0 + 2, day0 + 1, day0), history.occurrences.map { it.day })
        assertEquals(listOf(true, false, true), history.occurrences.map { it.done })
        assertEquals(5, history.itemsDone)
        assertEquals(6, history.itemsTotal)
        val events = db.journal().between(day0, day0 + 2).map {
            StatEvent(it.entryId, it.event, it.day, EntryType.parse(it.kind) ?: EntryType.ONE_TIME, it.priority, it.rollovers, it.onTime, it.occurrenceDay, it.itemsDone, it.itemsTotal)
        }
        assertEquals(5, Stats.summary(events, day0, day0 + 2, day0 + 2, { emptyList() }).itemsDone)
    }

    @Test
    fun `пункты списка в журнале доезжают через файл`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Уборка", "- [x] пыль\n- [ ] пол", day0))
        repo.setDone(id, true)
        val files = repo.exportFiles()
        assertTrue(files.first { it.path.startsWith("journal/") }.text.endsWith("| 1 | 2 |\n"))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }.importFiles(files.map { it.path to it.text })
            val event = other.journal().between(day0, day0).single()
            assertEquals(1, event.itemsDone)
            assertEquals(2, event.itemsTotal)
        } finally {
            other.close()
        }
    }

    @Test
    fun `выполненной разовой задаче задали повтор — она открыта и переносится`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0))
        repo.setDone(id, true)
        repo.update(id, TaskDraft("Отчёт", day = day0, repeat = RepeatRule.Daily))
        var entry = repo.get(id)!!
        assertEquals(EntryType.RECURRING, entry.entryType)
        assertEquals(TaskStatus.OPEN, entry.entryStatus)

        now = now.plusDays(3)
        repo.rollover()
        entry = repo.get(id)!!
        assertEquals(TaskStatus.OPEN, entry.entryStatus)
        assertEquals(day0 + 3, entry.dueDay)
        assertTrue(repo.openDated().any { it.id == id })
    }

    @Test
    fun `зависшая «выполненной» периодическая открывается на сегодняшний повтор`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0, repeat = RepeatRule.Daily))
        // Так её оставляла версия до 0.98.
        val at = repo.now()
        db.entries().upsert(repo.get(id)!!.copy(status = TaskStatus.DONE.name, completedAt = at, completedDay = day0, updatedAt = at))
        now = now.plusDays(5)
        assertEquals(1, repo.rollover())
        val entry = repo.get(id)!!
        assertEquals(TaskStatus.OPEN, entry.entryStatus)
        assertEquals(day0 + 5, entry.originalDay)
        assertEquals(0, entry.rollovers)
        // Расчёт, а не правка: время прежнее, прошлое не превращается в пять пропусков.
        assertEquals(at, entry.updatedAt)
        assertTrue(db.journal().between(day0, day0 + 5).none { it.event == JournalEvent.MISSED })
        assertEquals(0, repo.rollover())
    }

    @Test
    fun `отметка, поставленная в ту же секунду, что снятие, не считается снятой`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0))
        repo.setDone(id, true)
        repo.setDone(id, false)
        repo.setDone(id, true)
        // В файлах время до секунды: у новой отметки тот же ключ, что у «надгробия», — прежде свои же файлы её удаляли.
        repo.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
        assertEquals(TaskStatus.DONE, repo.get(id)!!.entryStatus)
        assertEquals(1, db.journal().between(day0, day0).count { it.entryId == id && it.event == JournalEvent.DONE })
    }

    @Test
    fun `«вернуть в работу» открывает и периодическую, застрявшую «выполненной»`() = runBlocking {
        val day0 = today()
        val id = repo.create(TaskDraft("Отчёт", day = day0, repeat = RepeatRule.Daily))
        repo.setDone(id, true)
        db.entries().upsert(repo.get(id)!!.copy(status = TaskStatus.DONE.name))
        now = now.plusMinutes(5)
        repo.setDone(id, false)
        assertEquals(TaskStatus.OPEN, repo.get(id)!!.entryStatus)
    }

    @Test
    fun `ночной перенос не затирает правку с другого устройства`() = runBlocking {
        val id = repo.create(TaskDraft("Старое имя", day = today() - 2))
        val before = repo.get(id)!!.updatedAt
        repo.rollover()
        // Перенос — расчёт, а не правка: время изменения прежнее.
        assertEquals(before, repo.get(id)!!.updatedAt)
        // Вечерняя правка с компьютера (новее) после переноса всё равно принимается.
        val desktop = repo.get(id)!!.copy(title = "Новое имя", updatedAt = before + 60_000)
        val files = MdFiles.export(listOf(desktop), emptyList(), emptyList(), zone, includeDeleted = true)
        repo.importFiles(files.map { it.path to it.text })
        assertEquals("Новое имя", repo.get(id)!!.title)
        assertEquals(today(), repo.get(id)!!.dueDay)
    }

    @Test
    fun `правки двух устройств в одну секунду — решает файл, устройства сходятся`() = runBlocking {
        val id = repo.create(TaskDraft("Отчёт", day = today()))
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repoB = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            val base = repo.get(id)!!.updatedAt
            // Одна и та же секунда: на первом переименовали, на втором подняли важность (в файле время — с точностью до секунды).
            db.entries().upsert(repo.get(id)!!.copy(title = "Отчёт за год", updatedAt = base + 900))
            other.entries().upsert(other.entries().get(id)!!.copy(priority = Priority.HIGH.level, updatedAt = base + 100))
            // Общий файл записан вторым. Первое устройство читает его: секунда та же, содержимое другое — принимается из файла.
            val shared = repoB.exportFiles(includeDeleted = true).map { it.path to it.text }
            val report = repo.importFiles(shared)
            assertEquals(1, report.updated)
            assertEquals(0, report.sameContent)
            assertEquals("Отчёт", repo.get(id)!!.title)
            assertEquals(Priority.HIGH.level, repo.get(id)!!.priority)
            // Прежде такое «одновременное» не разрешалось никогда: каждое устройство держало своё и переписывало общий файл без конца.
            // Теперь первое устройство выгружает то же, что в файле: повторное чтение — «то же содержимое», без записи.
            val again = repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            assertEquals(0, again.updated)
            assertEquals(0, again.added)
            assertTrue(again.sameContent > 0)
            // Файл старее записи — по-прежнему не принимается.
            db.entries().upsert(repo.get(id)!!.copy(title = "Свежая правка", updatedAt = base + 60_000))
            assertEquals(0, repo.importFiles(shared).updated)
            assertEquals("Свежая правка", repo.get(id)!!.title)
        } finally {
            other.close()
        }
    }

    @Test
    fun `удалённые в другом месте список и человек не остаются на записях`() = runBlocking {
        val personId = repo.savePerson(null, "Аня", Relation.COLLEAGUE.name, "", null, emptyList())
        val listId = repo.saveList(null, "Дом", com.sonnik.pin.engine.ListColor.GREEN)
        val id = repo.create(TaskDraft("Позвонить", day = today(), personIds = listOf(personId)))
        repo.setList(id, listId)
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repoB = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            // Здесь человека и список удалили, а там в это время правили задачу — запись новее удаления.
            repo.deletePerson(personId)
            repo.deleteList(listId)
            other.entries().upsert(other.entries().get(id)!!.copy(title = "Позвонить завтра", updatedAt = now.atZone(zone).toInstant().toEpochMilli() + 60_000))
            val report = repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            val e = other.entries().get(id)!!
            // Правка осталась, висячих ссылок нет.
            assertEquals("Позвонить завтра", e.title)
            assertNull(e.listId)
            assertNull(e.personId)
            assertEquals(2, report.updated) // удалённые человек и список приняты, задача не переписана
        } finally {
            other.close()
        }
    }

    @Test
    fun `после долгого отсутствия в журнале — последние ночи, счётчик — за все`() = runBlocking {
        val id = repo.create(TaskDraft("Отчёт", day = today() - 100))
        now = now.plusDays(1)
        assertEquals(1, repo.rollover())
        val rolled = db.journal().all().filter { it.entryId == id && it.event == JournalEvent.ROLLED }
        assertEquals(Rollover.MAX_BACKFILL_NIGHTS, rolled.size.toLong())
        assertEquals(today() - Rollover.MAX_BACKFILL_NIGHTS, rolled.first().day)
        assertEquals(101, repo.get(id)!!.rollovers)
        assertEquals(today(), repo.get(id)!!.dueDay)
    }

    @Test
    fun `снятая отметка не возвращается с другого устройства`() = runBlocking {
        val id = repo.saveHabit(null, "Зарядка", null)
        repo.toggleHabit(id, today())
        // Файл «другого телефона» — с этой отметкой.
        val withMark = repo.exportFiles(includeDeleted = true)
        now = now.plusSeconds(1)
        repo.toggleHabit(id, today())
        assertTrue(repo.habitDone.first()[id].isNullOrEmpty())
        repo.importFiles(withMark.map { it.path to it.text })
        assertTrue(repo.habitDone.first()[id].isNullOrEmpty())
        // А «надгробие», пришедшее с другого устройства, снимает отметку и здесь.
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java).allowMainThreadQueries().build()
        try {
            val repoB = PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
            repoB.importFiles(withMark.map { it.path to it.text })
            assertEquals(setOf(today()), repoB.habitDone.first()[id])
            repoB.importFiles(repo.exportFiles(includeDeleted = true).map { it.path to it.text })
            assertTrue(repoB.habitDone.first()[id].isNullOrEmpty())
            // Явное состояние — не переключение: двойной тап не мешает.
            repoB.setHabit(id, today(), true)
            repoB.setHabit(id, today(), true)
            assertEquals(setOf(today()), repoB.habitDone.first()[id])
        } finally {
            other.close()
        }
    }

    @Test
    fun `граница дня берётся из настроек`() = runBlocking {
        now = LocalDateTime.of(2026, 11, 3, 2, 0)
        val withDefault = today()
        repo.setDayBoundary(0)
        assertEquals(withDefault + 1, today())
    }

    @Test
    fun `«не получилось» закрывает разовую — из списков задач она исчезает, вернуть можно сразу или позже`() = runBlocking {
        val day0 = today()
        val a = repo.create(TaskDraft("Позвонить", "- [x] начал", day = day0 - 1))
        val b = repo.create(TaskDraft("Оплатить счёт", day = day0 - 1))
        // К day1 обе висят уже две ночи.
        val day1 = day0 + 1
        now = now.plusDays(1)
        assertEquals(2, repo.rollover())
        assertTrue(repo.fail(a))
        assertTrue(repo.fail(b))
        val closed = repo.get(a)!!
        assertEquals(TaskStatus.FAILED, closed.entryStatus)
        assertEquals(day0 - 1, closed.originalDay)
        assertEquals(2, closed.rollovers)
        assertEquals("- [x] начал", closed.body)
        assertEquals(2, db.journal().between(day1, day1).single { it.entryId == a && it.event == JournalEvent.FAILED }.rollovers)
        // Ни в открытых с датой (виджет, напоминания, утренняя сводка), ни среди переносимых.
        assertTrue(repo.openDated().none { it.id == a || it.id == b })

        // В файле — status: failed; на другом устройстве читается закрытой.
        val files = repo.exportFiles()
        assertTrue(files.any { it.path.startsWith("tasks/") && it.text.contains("status: failed") })
        val other = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            PinRepository(other) { Clock.fixed(now.atZone(zone).toInstant(), zone) }.importFiles(files.map { it.path to it.text })
            assertEquals(TaskStatus.FAILED, other.entries().get(a)!!.entryStatus)
            assertTrue(other.entries().openDated().none { it.id == a || it.id == b })
        } finally {
            other.close()
        }

        // Сразу после нажатия: как было — открытая с переносами, запись «не получилось» снята.
        repo.unfail(a)
        val back = repo.get(a)!!
        assertEquals(TaskStatus.OPEN, back.entryStatus)
        assertEquals(day1, back.dueDay)
        assertEquals(day0 - 1, back.originalDay)
        assertEquals(2, back.rollovers)
        assertTrue(db.journal().between(day1, day1).none { it.entryId == a && it.event == JournalEvent.FAILED })
        assertEquals(1, db.journal().between(day1, day1).count { it.event == JournalEvent.removed(JournalEvent.FAILED) })
        // Снимать второй раз нечего — второго надгробия не будет.
        repo.unfail(a)
        assertEquals(1, db.journal().between(day1, day1).count { it.event == JournalEvent.removed(JournalEvent.FAILED) })

        // На следующий день возвращённая переносится, закрытая — нет: в «Сегодня» её не будет.
        val day2 = day1 + 1
        now = now.plusDays(1)
        assertEquals(1, repo.rollover())
        assertEquals(day2, repo.get(a)!!.dueDay)
        assertEquals(TaskStatus.FAILED, repo.get(b)!!.entryStatus)
        assertEquals(day1, repo.get(b)!!.dueDay)

        // Из «Все записи» — новым планом на сегодня; запись «не получилось» за тот день остаётся.
        repo.setDone(b, false)
        val reopened = repo.get(b)!!
        assertEquals(TaskStatus.OPEN, reopened.entryStatus)
        assertEquals(day2, reopened.dueDay)
        assertEquals(day2, reopened.originalDay)
        assertEquals(0, reopened.rollovers)
        assertEquals(day1, db.journal().between(day1, day2).single { it.entryId == b && it.event == JournalEvent.FAILED }.day)

        // Периодическая: закрывается только сегодняшний повтор — следующий по правилу, с чистым списком.
        val daily = repo.create(TaskDraft("Зарядка", "- [x] первый\n- [ ] второй", day = day2, repeat = RepeatRule.Daily))
        assertFalse(repo.fail(daily))
        val next = repo.get(daily)!!
        assertEquals(TaskStatus.OPEN, next.entryStatus)
        assertEquals(day2 + 1, next.dueDay)
        assertEquals("- [ ] первый\n- [ ] второй", next.body)
        assertEquals(day2, db.journal().between(day2, day2).single { it.entryId == daily && it.event == JournalEvent.FAILED }.occurrenceDay)
        repo.setDone(daily, false)
        assertEquals(day2 + 1, repo.get(daily)!!.dueDay)
    }

    /** Комментарии (1.20): хранятся при задаче, правка — поверх свежей записи, в файл едут полем шапки; у периодической — с днём повтора. */
    @Test
    fun `комментарии хранятся при задаче и едут в файл`() = runBlocking {
        val id = repo.create(TaskDraft("Отправить отчёт", day = today()))
        repo.addComment(id, "позвонил — обещали к пятнице")
        repo.addComment(id, "логи готовы", "собрать логи")
        // Пустой комментарий не пишется и поля не заводит.
        val bare = repo.create(TaskDraft("Звонок", day = today()))
        repo.addComment(bare, "  ")
        assertNull(repo.get(bare)!!.comments)
        now = now.plusMinutes(5)
        repo.deleteComment(id, repo.get(id)!!.commentList[0])
        val entry = repo.get(id)!!
        val at = MdDoc.parseInstant("2026-11-02T09:00:00Z", zone)!!
        assertEquals(listOf(TaskComment(at, "логи готовы", "собрать логи")), entry.commentList)
        // В файле — поле шапки; обратно из файла — те же комментарии.
        val file = MdFiles.export(listOf(entry), emptyList(), emptyList(), zone, includeDeleted = false).single()
        assertTrue(file.text.contains("comments: [2026-11-02T09:00:00Z | собрать логи | логи готовы]\n"))
        assertEquals(entry.comments, MdFiles.docToEntry(MdDoc.parse(file.text), null, emptyList(), zone, entry.updatedAt + 1)!!.comments)

        // Периодическая: комментарий — с днём повтора; следующий начинается без него, записанное — в истории.
        val daily = repo.create(TaskDraft("Зарядка", day = today(), repeat = RepeatRule.Daily))
        repo.addComment(daily, "первый прогон")
        val note = TaskComment(at + 300_000, "первый прогон", null, today())
        assertEquals(listOf(note), repo.get(daily)!!.shownComments())
        repo.setDone(daily, true)
        val next = repo.get(daily)!!
        assertEquals(today() + 1, next.dueDay)
        assertEquals(emptyList<TaskComment>(), next.shownComments())
        assertEquals(mapOf(today() to listOf(note)), next.pastComments(next.commentOccurrence))
        // Заметка к прошедшему повтору — из «Истории повторов»; в файле — четыре поля.
        now = now.plusMinutes(5)
        repo.addComment(daily, "дописал назавтра", of = today())
        val late = TaskComment(at + 600_000, "дописал назавтра", null, today())
        assertEquals(mapOf(today() to listOf(note, late)), repo.get(daily)!!.pastComments(next.commentOccurrence))
        val dailyFile = MdFiles.export(listOf(repo.get(daily)!!), emptyList(), emptyList(), zone, includeDeleted = false).single()
        assertTrue(dailyFile.text.contains("2026-11-02T09:10:00Z | ${java.time.LocalDate.ofEpochDay(today())} | | дописал назавтра"))
        assertEquals(mapOf(today() to listOf(note, late)), MdFiles.docToEntry(MdDoc.parse(dailyFile.text), null, emptyList(), zone, next.updatedAt + 1)!!.pastComments(today() + 1))
    }

    @Test fun importKeepsExactTimesChoicesAndLocalSnoozeOnlyForSameSchedule() = runBlocking {
        val p = PersonEntity("p", "One", "OTHER", createdAt = 1000, updatedAt = 2150)
        val l = ListEntity("l", "First", "BLUE", createdAt = 1000, updatedAt = 2150)
        suspend fun load(contact: PersonEntity, group: ListEntity) {
            repo.importFiles(listOf("p.md" to MdFiles.personToDoc(contact, zone).render(),
                "l.md" to MdFiles.listToDoc(group, zone).render()))
        }
        val later = p.copy(name = "Two", updatedAt = 2940)
        val recent = l.copy(name = "Second", updatedAt = 2940)
        load(later, recent)
        load(p, l)
        assertEquals(later, db.people().get("p"))
        assertEquals(recent, db.lists().get("l"))
        load(later.copy(name = "Three"), recent)
        val conflict = RecordMerge.conflicts(db.people().allWithDeleted(), db.lists().allWithDeleted()).single()
        assertTrue(repo.resolveConflict(conflict, conflict.options.indexOfFirst { it.name == "Three" }))
        assertFalse(repo.resolveConflict(conflict, 0))
        load(later, recent)
        assertEquals("Three", db.people().get("p")!!.name)
        val task = EntryEntity("e", "ONE_TIME", "Timed", dueDay = today(), originalDay = today(),
            createdAt = 1000, updatedAt = 2000, timeMinutes = 600, reminders = "0,10", snoozeUntil = 9000L)
        db.entries().upsert(task)
        suspend fun send(e: EntryEntity) {
            repo.importFiles(listOf("e.md" to MdFiles.entryToDoc(e, emptyMap(), zone).render()))
        }
        send(task.copy(title = "Other", updatedAt = 3000))
        assertEquals(9000L, repo.get("e")!!.snoozeUntil)
        send(task.copy(timeMinutes = null, reminders = "", updatedAt = 4000))
        assertNull(repo.get("e")!!.snoozeUntil)
    }

    @Test fun moveAndReasonAreAtomicAndUndoable() = runBlocking {
        val day = today()
        val id = repo.create(TaskDraft("Отчёт", day = day))
        val (original, noReason) = repo.reschedule(id, day + 1, reason = " \t ")!!
        assertEquals(day + 1, repo.get(id)!!.dueDay)
        assertNull(noReason.comments)
        repo.restoreMove(original, noReason)
        val (before, after) = repo.reschedule(id, day + 1, reason = "Нет данных")!!
        assertTrue(repo.get(id)!!.shownComments().single().text.endsWith("Нет данных"))
        repo.restoreMove(before, after)
        assertEquals(day, repo.get(id)!!.dueDay)
        assertNull(repo.get(id)!!.comments)
        repo.saveAndToggle(id, TaskDraft.of(repo.get(id)!!, day).copy(day = day + 1), true)
        val done = repo.get(id)!!
        assertEquals(day + 1, done.dueDay)
        assertEquals(TaskStatus.DONE, done.entryStatus)
        assertNull(done.comments)
    }

    @Test fun reviewReasonSavedWithDecisionAndRevertedWithUndo() = runBlocking {
        val day = today()
        val id = repo.create(TaskDraft("Отчёт", day = day - 1))
        val (original, kept) = repo.review(id, ReviewAction.Keep(day, "Не было данных"))!!
        assertEquals(0, kept.rollovers)
        assertEquals("2026-11-01 → 2026-11-02 · Не было данных", repo.get(id)!!.shownComments().single().text)
        repo.restoreMove(original, kept)
        assertNull(repo.get(id)!!.comments)
        assertEquals(1, repo.get(id)!!.rollovers)
        val (before, after) = repo.review(id, ReviewAction.Keep(day + 1, "  "))!!
        assertEquals(day + 1, after.dueDay)
        assertNull(after.comments)
        repo.restoreMove(before, after)
        repo.review(id, ReviewAction.Done("Проверили утром"))
        assertEquals(TaskStatus.DONE, repo.get(id)!!.entryStatus)
        assertTrue(repo.get(id)!!.shownComments().single().text.endsWith("Проверили утром"))
    }

    @Test fun deletedPersonRejectsLateEditsInRoom() = runBlocking {
        val id = repo.savePerson(null, "Анна", "FRIEND", "", null, emptyList())
        val task = repo.create(TaskDraft("Склад", "- [ ] Дрель [[Анна]]", today()))
        repo.deletePerson(id)
        val error = runCatching { repo.savePerson(id, "Мария", "FRIEND", "", null, emptyList()) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(repo.people.first().none { it.id == id })
        val other = repo.savePerson(null, "Анна", "FRIEND", "", null, emptyList())
        val people = repo.people.first()
        assertTrue(Assignments.of(people.single { it.id == other }, people, listOf(repo.get(task)!!)).isEmpty())
    }

    @Test fun renameOnlyReferencesInRoom() = runBlocking {
        val id = repo.savePerson(null, "Анна", "FRIEND", "", null, emptyList())
        val literal = "~~~\n[[Анна]]\n~~~\n`[[Анна]]` и \\[[Анна]]"
        repo.saveNote(NoteEdit("n", null, NoteDraft("Пример", "$literal\n[[Анна]]")))
        repo.savePerson(id, "Мария", "FRIEND", "", null, emptyList())
        assertEquals("$literal\n[[Мария]]", repo.get("n")!!.body)
    }

    @Test fun replanPreservesLinksAndResetsSnoozeInRoom() = runBlocking {
        val day = today()
        val key = repo.create(TaskDraft("Отчёт", day = day, timeMinutes = 1020))
        repo.snooze(key, now.atZone(zone).toInstant().toEpochMilli() + 60_000)
        repo.saveNote(NoteEdit("n", null, NoteDraft("Запись", DocumentRef.link("tasks", key, "Отчёт"))))
        repo.moveToPlans(key)
        val docs = Documents(listOf(repo.get(key)!!, repo.get("n")!!), emptyList(), emptyList())
        assertEquals(1, docs.backlinks("plans/$key").size)
        repo.planToTask(key, day + 7)
        val restored = repo.get(key)!!
        assertEquals(day + 7, restored.dueDay)
        assertNull(restored.snoozeUntil)
    }

    @Test fun deletedGiftRejectsLateEditsInRoom() = runBlocking {
        val owner = repo.savePerson(null, "Анна", "FRIEND", "", null, emptyList())
        val gift = RecordEdits.GiftDraft("Книга", owner, null, "", "", GiftStatus.IDEA)
        val id = repo.saveGift(null, gift)
        repo.delete(id)
        val failure = runCatching { repo.saveGift(id, gift.copy(title = "Шарф")) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertTrue(repo.get(id)!!.deleted)
        assertEquals("Книга", repo.get(id)!!.title)
    }

    @Test fun formerPlanKeepsCheckInBothDirections() = runBlocking {
        val today = today()
        val key = repo.create(TaskDraft("Отчёт", day = today))
        repo.moveToPlans(key)
        val row = "- [ ] " + DocumentRef.link("plans", key, "Отчёт")
        repo.saveNote(NoteEdit("n", null, NoteDraft("Список", row)))
        repo.planToTask(key, today)
        repo.setDone(key, true)
        assertEquals(row.replace("[ ]", "[x]"), repo.get("n")!!.body)
        repo.saveNote(Notebook.toggle("n", NoteDraft.of(repo.get("n")!!), 0, listOf(repo.get(key)!!))!!)
        assertEquals(TaskStatus.OPEN, repo.get(key)!!.entryStatus)
    }

    @Test
    fun earlyBirthdayKeepsCalendarDate() = runBlocking {
        now = LocalDateTime.of(2026, 12, 30, 12, 0)
        val day = today()
        repo.savePerson(null, "Мила", "друг", "", RecordEdits.Birthday(1, 1, 1990), listOf(7, 1))
        val id = db.entries().birthdays().single().id
        repo.setDone(id, true)
        val entry = repo.get(id)!!
        assertEquals(day, entry.completedDay)
        assertEquals(day + 367, entry.dueDay)
        assertEquals(1, repo.dayStats(day, day).single().done)
        assertTrue(repo.doneBetween(day, day).first().isEmpty())
        assertEquals(day, repo.doneBetween(day + 2, day + 2).first().single().day)
        assertTrue(repo.monthMarks(day + 2, day + 2).getValue(day + 2).birthday)
        assertEquals(day + 2, repo.monthEvents(day, day + 2).single { it.birthday }.day)
        now = now.plusDays(2)
        repo.rollover()
        assertEquals(day + 367, repo.get(id)!!.dueDay)
        repo.setDone(id, false)
        assertEquals(day + 2, repo.get(id)!!.dueDay)
        assertNull(db.journal().lastDone(id))
    }

    @Test
    fun dailyCountsMatchFullJournal() = runBlocking {
        val now = today()
        val entry = EntryEntity("1", "ONE_TIME", "Письмо", dueDay = now, createdAt = 1, updatedAt = 1)
        db.entries().upsertAll(listOf(
            entry, entry.copy(id = "2", dueDay = now - 1), entry.copy(id = "3", dueDay = now + 1),
            entry.copy(id = "4", deleted = true), entry.copy(id = "5", disabled = true),
            entry.copy(id = "6", type = " holiday "), entry.copy(id = "7", status = "DONE"),
        ))
        val kinds = listOf("ONE_TIME", "BIRTHDAY", " habit ", "HOLIDAY", "NOTE", "custom")
        val actions = listOf("DONE", "MISSED", "FAILED", "ROLLED", "FOCUS", "-DONE")
        val events = kinds.flatMapIndexed { i, kind ->
            actions.flatMapIndexed { j, event ->
                (0..2).map { k ->
                    JournalEntity(entryId = "$i-$j", event = event, day = now - k, at = 100L + i + j,
                        kind = kind, priority = j + k, rollovers = k, onTime = k == 1)
                }
            }
        }
        db.journal().insertAll(events)
        val expected = Stats.days(events.map { it.toStatEvent() }, now - 3, now + 1, mapOf(now to 2))
        assertEquals(expected, repo.dayStats(now - 3, now + 1))
        assertEquals(expected.take(3), repo.dayStats(now - 3, now - 1))
        assertTrue(repo.dayStats(now, now - 1).isEmpty())
    }

    @Test fun habitProjectionMatchesImportedTypesAndEarlierMark() = runBlocking {
        val day = today()
        val h = EntryEntity("alpha", " habit ", "Вода", repeatAnchor = day, timeMinutes = 430, createdAt = 1, updatedAt = 1)
        db.entries().upsertAll(listOf(h, h.copy(id = "beta", type = "HABIT", deleted = true),
            h.copy(id = "plan", type = "PLAN")))
        val first = JournalEntity(entryId = h.id, event = "DONE", day = day, at = 60_000L, kind = "HABIT", priority = 1, rollovers = 0)
        val rows = listOf(first.copy(at = 120_000L), first, first.copy(event = "-DONE"), first.copy(kind = "NOTE"))
        db.journal().insertAll(rows)
        assertEquals(RecordEdits.habitMarks(rows, zone), repo.habitMarks.first())
        assertEquals(listOf(Triple(day - 1, 0, 0), Triple(day, 1, 1)), repo.habitDays(day - 1, day))
        assertEquals(setOf(day), repo.habitAlarms().single().habit.doneDays)
    }
}
