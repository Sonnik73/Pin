package com.sonnik.pin.desktop

import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.data.habitDesign
import com.sonnik.pin.ui.pauseLabel
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.data.bodyFor
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickAdd
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.focusMinutes
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditsTest {
    @Test
    fun customEmojiSurvivesArchiveAndCanBeRemovedWithoutChangingPause() {
        val design = HabitDesign("🏊🏽‍♀️", 3).pause(today, 5)
        val (data, id) = Edits.saveHabit(PinData.EMPTY, null, "Плавание", null, 600, today, t0, design)
        val opened = roundTrip(data)
        val entry = opened.byId.getValue(id)
        assertEquals(design, entry.habitDesign())
        assertEquals(design.icon, opened.habitInfo(entry, today).icon)
        val cleared = Edits.saveHabit(opened, id, entry.title, null, 600, today, t0 + 1,
            entry.habitDesign().copy(icon = "")).first
        assertEquals(design.copy(icon = ""), roundTrip(cleared).byId.getValue(id).habitDesign())
    }

    @Test
    fun customHabitPauseSurvivesArchiveAndCanBeCancelledEarly() {
        val design = HabitDesign("💧", 2)
        val (data, id) = Edits.saveHabit(PinData.EMPTY, null, "Вода", null, 600, today - 1, t0, design)
        val marked = Edits.toggleHabit(data, id, today - 1, today, t0 + 1)
        val reopened = roundTrip(Edits.pauseHabit(marked, id, 45, today, t0 + 2))
        val entry = reopened.byId.getValue(id)
        assertEquals(design.pause(today, 45), entry.habitDesign())
        assertTrue(reopened.habitsFor(today + 44).isEmpty())
        val info = reopened.habitsFor(today + 45).single().second
        assertEquals("Пауза · ещё 3 дня", info.pauseLabel(today + 42))
        assertEquals("Пауза · ещё 1 день", info.pauseLabel(today + 44))
        assertNull(info.pauseLabel(today + 45))
        val resumed = Edits.pauseHabit(reopened, id, 0, today + 3, t0 + 3)
        val active = roundTrip(resumed).habitsFor(today + 3).single().second
        assertEquals(listOf(today..today + 2), active.breaks)
        assertEquals(setOf(today - 1), active.doneDays)
    }

    @Test
    fun spouseChangeMergesWithLaterPhoneEdit() {
        fun save(data: PinData, id: String?, name: String, time: Long, draft: com.sonnik.pin.data.ContactDraft? = null) =
            Edits.savePerson(data, id, name, "FRIEND", "", null, emptyList(), today, time, draft)
        val (one, a) = save(PinData.EMPTY, null, "Аня", t0)
        val (both, b) = save(one, null, "Борис", t0)
        val pc = save(both, a, "Аня", t0 + 5000, com.sonnik.pin.data.ContactDraft(spouseId = b)).first
        val phone = save(both, b, "Борис", t0 + 6000, com.sonnik.pin.data.ContactDraft("01234")).first
        for (result in listOf(Edits.merge(pc, phone), Edits.merge(phone, pc), Edits.reconcile(pc, phone), Edits.reconcile(phone, pc))) {
            val people = roundTrip(result).people.associateBy { it.id }
            assertEquals(b, people.getValue(a).spouseId)
            assertEquals(a, people.getValue(b).spouseId)
            assertEquals("01234", people.getValue(b).phone)
        }
    }

    @Test
    fun windowsMergesPhoneFieldsAndPersistsChosenVersion() {
        val (original, id) = Edits.create(data(), Draft("Start", day = today), t0)
        val task = original.byId.getValue(id)
        val pc = Edits.update(original, id, Draft("Windows", day = today, timeMinutes = 90), today, t0 + 5000)
        val a = TaskMerge.edited(task, task.copy(title = "Android", body = "offline", updatedAt = t0 + 1000), "a-test")
        val phone = roundTrip(data(a))
        val both = roundTrip(Edits.merge(pc, phone))
        val merged = both.byId.getValue(id)
        assertEquals("offline", merged.body)
        assertEquals(90, merged.timeMinutes)
        assertEquals(merged, roundTrip(Edits.reconcile(phone, pc)).byId.getValue(id))
        val conflict = TaskMerge.conflicts(merged).single()
        assertEquals(listOf("Windows", "Android"), conflict.options.map { it.entry.title })
        assertEquals(both.entries, Edits.reconcile(original, both).entries)
        val chosen = roundTrip(Edits.resolveConflict(both, conflict, 1, t0 + 6000))
        assertEquals("Android", chosen.byId.getValue(id).title)
        assertEquals(90, chosen.byId.getValue(id).timeMinutes)
        assertEquals(chosen.entries, Edits.merge(both, chosen).entries)
        assertEquals(chosen.entries, Edits.reconcile(original, chosen).entries)
        val done = Edits.setDone(chosen, id, true, today, t0 + 8000)
        assertEquals(done.journal, Edits.reconcile(original, done).journal)
        assertTrue(TaskMerge.conflicts(chosen.byId.getValue(id)).isEmpty())
    }

    @Test
    fun tomorrowScopePersistsInArchive() {
        val weekly = RepeatRule.Weekly(setOf(java.time.DayOfWeek.WEDNESDAY))
        val (initial, id) = Edits.create(data(), Draft("Отчёт", day = today, repeat = weekly), t0)
        val old = initial.byId.getValue(id)
        val draft = Edits.draftOf(old, today).copy(moveReason = "Жду ответ", day = today + 1, title = "Отчёт за неделю")
        for (one in listOf(true, false)) {
            val choice = if (one) draft.copy(dateEdit = com.sonnik.pin.data.DateEdit.OCCURRENCE) else draft.shiftedSeries(old)
            val result = roundTrip(Edits.update(initial, id, choice, today, t0 + 1))
            val items = result.dayItemsBetween(today, today + 8, today)
            assertEquals(listOf(today + 1, if (one) today + 7 else today + 8), items.map { it.day })
            assertEquals("Отчёт за неделю", items.first().entry.title)
            val note = result.byId.getValue(id).shownComments().single()
            assertEquals(if (one) today else today + 1, note.of)
            assertTrue(note.text.endsWith("Жду ответ"))
        }
    }

    @Test
    fun tomorrowAfterEditingAndReopeningCalendar() {
        val weekly = RepeatRule.Weekly(setOf(java.time.DayOfWeek.WEDNESDAY))
        for (rule in listOf(null, RepeatRule.Daily, weekly)) {
            val (initial, id) = Edits.create(data(), Draft("Отчёт", day = today, repeat = rule), t0)
            val draft = Edits.draftOf(initial.byId.getValue(id), today).copy(moveReason = "Жду ответ", day = today + 1)
            val saved = roundTrip(Edits.update(initial, id, draft, today, t0 + 1))
            val items = saved.dayItemsBetween(today, today + 7, today)
            val expected = if (rule == weekly) today + 7 else today + 1
            assertEquals(expected, items.single { it.kind == com.sonnik.pin.engine.MarkKind.OPEN }.day)
            assertFalse(items.any { it.day < expected })
            val moved = roundTrip(Edits.reschedule(initial, id, today + 1, t0 + 2, reason = "Жду ответ"))
            assertEquals(id, moved.dayItemsBetween(today + 1, today + 1, today).single().entry.id)
        }
    }

    @Test
    fun `правка привычки сохраняет исходное расписание до выбора дней`() {
        for (rule in listOf(RepeatRule.EveryNDays(3), RepeatRule.Monthly(15), RepeatRule.Daily)) {
            val (initial, id) = Edits.saveHabit(data(), null, "Уборка", rule, null, today, t0)
            val stored = initial.byId.getValue(id).rule
            val edited = Edits.saveHabit(initial, id, "Уборка дома", habitRuleAfterEdit(stored, null), 480, today, t0 + 1).first
            assertEquals(rule, roundTrip(edited).byId.getValue(id).rule)
            val days = setOf(java.time.DayOfWeek.MONDAY)
            assertEquals(RepeatRule.Weekly(days), habitRuleAfterEdit(stored, days))
            assertNull(habitRuleAfterEdit(stored, java.time.DayOfWeek.entries.toSet()))
            assertTrue(Edits.toggleHabit(initial, id, today - 1, today, t0 + 1) === initial)
        }
    }

    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun entry(id: String, title: String, day: Long, updated: Long = t0) = EntryEntity(
        id = id, type = EntryType.ONE_TIME.name, title = title, dueDay = day, originalDay = day, createdAt = t0, updatedAt = updated,
    )

    private fun data(vararg e: EntryEntity) = PinData(e.toList(), emptyList(), emptyList(), emptyList(), emptyMap())

    @Test
    fun undoTaskPreservesOtherRowsAndRejectsChangedTask() {
        val original = entry("a", "Покупки", today)
        val closed = Edits.setDone(data(original), "a", true, today, t0 + 1000)
        val after = closed.byId.getValue("a")
        val (more, id) = Edits.create(closed, Draft("Ещё", day = today), t0 + 2000)
        val restored = roundTrip(Edits.undoTask(more, original, after, closed.journal, t0 + 3000))
        assertEquals("Ещё", restored.byId.getValue(id).title)
        assertEquals("OPEN", restored.byId.getValue("a").status)
        assertFalse(restored.journal.any { it.event == "DONE" })
        val changed = Edits.reschedule(data(original), "a", today + 1, t0 + 2000, reason = "Жду ответ")
        assertTrue(changed === Edits.undoTask(changed, original, after, emptyList(), t0 + 3000))
    }

    /** Записать и прочитать заново — как увидит телефон. */
    private fun roundTrip(d: PinData) = PinData.read(Edits.toBytes(d, zone), zone)

    @Test
    fun `новая задача и правка доезжают через файл`() {
        val (d1, id) = Edits.create(data(), Draft("Позвонить маме", day = today, timeMinutes = 18 * 60, priority = Priority.HIGH, tags = listOf("#Дом")), t0)
        val d2 = Edits.update(roundTrip(d1), id, Draft("Позвонить маме и папе", moveReason = "Жду ответ", day = today + 1, timeMinutes = 19 * 60), today, t0 + 1000)
        val e = roundTrip(d2).byId.getValue(id)
        assertEquals("Позвонить маме и папе", e.title)
        assertEquals(today + 1, e.dueDay)
        assertEquals(19 * 60, e.timeMinutes)
        assertEquals("", e.tags)
        assertEquals(Priority.NORMAL.level, e.priority)
        assertEquals(EntryType.ONE_TIME, e.entryType)
    }

    @Test
    fun `задача без дня в правке на компьютере открывается на сегодня, а не на 1970 год`() {
        val undated = entry("1", "Прочитать книгу", today).copy(dueDay = null, originalDay = null)
        val start = data(undated)
        val draft = Edits.draftOf(undated, today)
        assertEquals("Прочитать книгу", draft.title)
        assertEquals(today, draft.day)
        val saved = Edits.update(start, "1", draft, today, t0 + 1000).byId.getValue("1")
        assertEquals(today, saved.dueDay)
        assertEquals(today, saved.originalDay)
        assertEquals(0, saved.rollovers)
    }

    @Test
    fun `на компьютере смена правила повтора тоже начинает новый план с сегодняшнего дня`() {
        // «Каждый день» с 20 октября; на компьютере запись сначала оседает на сегодняшнем повторе.
        val daily = Edits.create(data(), Draft("Отчёт", day = today - 15, repeat = RepeatRule.Daily), t0).first.let { it to it.entries.single().id }
        val draft = Edits.draftOf(daily.first.entries.single(), today).copy(repeat = RepeatRule.parse("weekly mon"))
        assertEquals(today - 15, draft.day)
        val saved = Edits.update(daily.first, daily.second, draft, today, t0 + 1000).byId.getValue(daily.second)
        assertEquals("weekly mon", saved.repeatRule)
        assertEquals(today, saved.repeatAnchor)
        assertEquals(today + 5, saved.dueDay)
        assertEquals(today + 5, saved.originalDay)
    }

    @Test
    fun `новый список узнаётся и по началу имени — тем же правилом, что быстрое добавление`() {
        val color = com.sonnik.pin.engine.ListColor.BLUE
        val home = RecordEdits.saveList(null, "l1", "Домашние дела", color, 0, t0).lists.values.single()
        val work = RecordEdits.saveList(null, "l2", "Работа", color, 1, t0).lists.values.single()
        // «Дом» при «Домашние дела»: правило быстрого добавления отдаёт готовый список — окно правки узнаёт его и выбирает.
        assertEquals("l1", createdList(listOf(home, work), "Дом")!!.id)
        assertEquals("l1", createdList(listOf(home, work), "домашние дела")!!.id)
        assertEquals("l2", createdList(listOf(home, work), "Работа")!!.id)
        assertNull("два списка начинаются так же — не угадываем", createdList(listOf(home, work, home.copy(id = "l3", name = "Домик")), "Дом"))
        assertNull("удалённые не считаются", createdList(listOf(home.copy(deleted = true), work), "Дом"))
        assertNull("пустое имя", createdList(listOf(home, work), "  "))
    }

    @Test
    fun `отметка из окна правки — набранное сохраняется, а без правок галочки выполненного повтора возвращаются`() {
        // Периодическая «каждый день»: пункты отметили и выполнили — в записи чистый список следующего повтора, отмеченный — отдельно.
        val (fresh, id) = Edits.create(data(), Draft("Отчёт", body = "- [ ] сводка\n- [ ] выводы", day = today, repeat = RepeatRule.Daily), t0)
        val ticked = Edits.setBody(fresh, id, "- [x] сводка\n- [ ] выводы", today, t0 + 500)
        val done = Edits.setDone(ticked, id, true, today, t0 + 1000)
        val after = done.byId.getValue(id)
        assertEquals("- [ ] сводка\n- [ ] выводы", after.body)
        // Отмеченный пункт — со своим моментом отметки.
        val marked = "- [x] сводка ✅ " + MdDoc.formatInstant(t0 + 500) + "\n- [ ] выводы"
        assertEquals(marked, after.completedBody)

        // «Выполнено» с набранным названием: черновик и отметка — одной записью.
        val renamed = Edits.saveAndToggle(fresh, id, Draft.of(fresh.byId.getValue(id), today).copy(title = "Отчёт за неделю"), true, today, t0 + 1000)
            .byId.getValue(id)
        assertEquals("Отчёт за неделю", renamed.title)
        assertEquals(today, renamed.completedDay)

        // «Вернуть в работу», ничего не меняя: запись не правилась, галочки выполненного повтора вернулись — с моментами.
        val restored = Edits.saveAndToggle(done, id, null, false, today, t0 + 2000).byId.getValue(id)
        assertEquals(marked, restored.body)
        assertEquals(null, restored.completedBody)
        assertEquals(null, restored.completedDay)
        assertEquals(TaskStatus.OPEN.name, restored.status)

        // А если в окне меняли описание — в нём уже работа над следующим повтором, пункты не возвращаются.
        val edited = Edits.saveAndToggle(done, id, Draft.of(after, today).copy(body = "- [ ] сводка\n- [ ] выводы\n- [ ] новое"), false, today, t0 + 2000)
            .byId.getValue(id)
        assertEquals("- [ ] сводка\n- [ ] выводы\n- [ ] новое", edited.body)
        assertEquals(TaskStatus.OPEN.name, edited.status)
        // Правка названия работой над описанием не считается: галочки выполненного повтора возвращаются и после неё.
        // (Прежде любая правка с отметки двигала время записи и выключала возврат — переименование человека, важность, список.)
        val titled = Edits.saveAndToggle(done, id, Draft.of(after, today).copy(title = "Отчёт недели"), false, today, t0 + 2000).byId.getValue(id)
        assertEquals("Отчёт недели", titled.title)
        assertEquals(marked, titled.body)
        assertEquals(TaskStatus.OPEN.name, titled.status)
    }

    @Test
    fun `важная дата и период ставятся на компьютере и доезжают через файл`() {
        val (d1, id) = Edits.saveMoment(data(), null, "Отпуск", "море", today, com.sonnik.pin.engine.Moments.endOf(today, 17), listOf("#отдых"), t0, "Отпуска", remind = com.sonnik.pin.engine.Moments.Remind(com.sonnik.pin.engine.Moments.Every.WEEK, 3))
        val e = roundTrip(d1).byId.getValue(id)
        assertEquals(com.sonnik.pin.engine.EntryType.MOMENT, e.entryType)
        assertEquals(today, e.momentDay)
        assertEquals(today + 16, e.momentEnd)
        assertEquals(listOf("отдых"), e.tagList)
        assertEquals("Отпуска", e.momentGroup)
        assertEquals("week:3", e.momentRemind)
        assertEquals(null, e.dueDay)
        // Не появляется среди дел дня.
        assertTrue(roundTrip(d1).dayItemsBetween(today, today + 30, today).none { it.entry.id == id })
        val (d2, _) = Edits.saveMoment(roundTrip(d1), id, "Отпуск", "море", today, null, emptyList(), t0 + 1000)
        assertEquals(null, roundTrip(d2).byId.getValue(id).momentEnd)
    }

    @Test
    fun `несколько напоминаний ставятся на компьютере и доезжают через файл`() {
        val (d1, id) = Edits.create(data(), Draft("Созвон", day = today, timeMinutes = 18 * 60, reminders = listOf(24 * 60, 120)), t0)
        val e = roundTrip(d1).byId.getValue(id)
        assertEquals(listOf(120, 24 * 60), e.reminderList)
        assertEquals(listOf(120, 24 * 60), Draft.of(e, today).reminders)
        val d2 = Edits.update(roundTrip(d1), id, Draft.of(e, today).copy(reminders = emptyList()), today, t0 + 1000)
        assertEquals(emptyList<Int>(), roundTrip(d2).byId.getValue(id).reminderList)
    }

    @Test
    fun togglingTaskPreservesOrderAndOtherEvents() {
        val original = data(entry("a", "Первая", today), entry("b", "Вторая", today), entry("c", "Третья", today))
        val first = Edits.setDone(original, "a", true, today, t0 + 1000)
        val both = Edits.setDone(first, "b", true, today, t0 + 2000)
        val back = Edits.setDone(both, "b", false, today, t0 + 3000)
        assertEquals(listOf("a", "b", "c"), back.entries.map { it.id })
        assertEquals(first.journal, back.journal.filter { it.entryId == "a" })
        assertTrue(JournalEvent.isRemoved(back.journal.single { it.entryId == "b" }.event))
        assertEquals(TaskStatus.DONE, both.byId.getValue("b").entryStatus)
        assertEquals(TaskStatus.OPEN, back.byId.getValue("b").entryStatus)
        assertTrue(original.journal.isEmpty())
    }

    @Test
    fun `отметка выполнения пишет журнал, снятие — убирает`() {
        val d = data(entry("1", "Задача", today - 2))
        val done = Edits.setDone(d, "1", true, today, t0 + 5000)
        val e = done.byId.getValue("1")
        assertEquals(TaskStatus.DONE, e.entryStatus)
        assertEquals(today, e.completedDay)
        // Перенос досчитан: две ночи.
        assertEquals(2, e.rollovers)
        val event = done.journal.single()
        assertEquals(JournalEvent.DONE, event.event)
        assertFalse(event.onTime)
        val back = Edits.setDone(roundTrip(done), "1", false, today, t0 + 9000)
        assertEquals(TaskStatus.OPEN, back.byId.getValue("1").entryStatus)
        assertTrue(back.journal.none { it.event == JournalEvent.DONE })
    }

    @Test
    fun `периодическая встаёт на следующий повтор`() {
        val (d, id) = Edits.create(data(), Draft("Зарядка", day = today, repeat = RepeatRule.parse("daily")), t0)
        val done = Edits.setDone(d, id, true, today, t0 + 1000)
        assertEquals(today + 1, done.byId.getValue(id).dueDay)
        assertEquals(today, done.byId.getValue(id).completedDay)
        val back = Edits.setDone(done, id, false, today, t0 + 2000)
        assertEquals(today, back.byId.getValue(id).dueDay)
        assertNull(back.byId.getValue(id).completedDay)
    }

    @Test
    fun `периодическая — следующий повтор с чистым списком, описание выполненного доезжает через файл`() {
        val list = "- [x] пыль\n- [ ] пол"
        val (d, id) = Edits.create(data(), Draft("Уборка", body = list, day = today, repeat = RepeatRule.parse("daily")), t0)
        val done = Edits.setDone(d, id, true, today, t0 + 1000)
        val e = done.byId.getValue(id)
        assertEquals(today + 1, e.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол", e.body)
        assertEquals(list, e.completedBody)
        // «Выполнено» показывает выполненный повтор таким, каким он был в момент отметки.
        assertEquals(list, e.bodyFor(e.toSnapshot()!!.copy(status = TaskStatus.DONE, currentDay = today, originalDay = today)))
        assertEquals("- [ ] пыль\n- [ ] пол", e.bodyFor(e.toSnapshot()!!))
        assertEquals(e, roundTrip(done).byId.getValue(id))
        // Снятие отметки возвращает галочки.
        val back = Edits.setDone(roundTrip(done), id, false, today, t0 + 2000)
        assertEquals(today, back.byId.getValue(id).dueDay)
        assertEquals(list, back.byId.getValue(id).body)
        assertNull(back.byId.getValue(id).completedBody)
    }

    @Test
    fun `пропуск повтора снимает галочки`() {
        val (d, id) = Edits.create(data(), Draft("Уборка", body = "- [x] пыль\n- [ ] пол", day = today, repeat = RepeatRule.parse("daily")), t0)
        val skipped = Edits.skipOccurrence(d, id, today, t0 + 1000).byId.getValue(id)
        assertEquals(today + 1, skipped.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол", skipped.body)
    }

    @Test
    fun `отставшая от переноса запись — на сегодняшнем повторе с чистым списком, и правка пункта не теряется`() {
        val (d, id) = Edits.create(data(), Draft("Уборка", body = "- [x] пыль\n- [ ] пол", day = today - 3, repeat = RepeatRule.parse("daily")), t0)
        // Файл давно не перечитан: в памяти запись ещё на повторе трёхдневной давности.
        val shown = Edits.rolled(d.byId.getValue(id), today)
        assertEquals(today, shown.dueDay)
        assertEquals("- [ ] пыль\n- [ ] пол", shown.body)
        // Отмечаем пункт в карточке — и телефон получает запись уже на сегодняшнем повторе, с моментом отметки.
        val edited = Edits.setBody(d, id, com.sonnik.pin.engine.Markdown.toggleTask(shown.body, 1), today, t0 + 1000)
        val e = roundTrip(edited).byId.getValue(id)
        assertEquals(today, e.originalDay)
        assertEquals("- [ ] пыль\n- [x] пол ✅ " + MdDoc.formatInstant(t0 + 1000), e.body)
        // Его перенос ничего не снимает.
        assertEquals(e.body, Edits.rolled(e, today).body)
    }

    @Test
    fun `галочки, унесённые прежней версией, снимаются у записи, которую не правили с отметки`() {
        val list = "- [x] пыль\n- [ ] пол"
        val (d, id) = Edits.create(data(), Draft("Уборка", body = list, day = today, repeat = RepeatRule.parse("daily")), t0)
        val old = d.byId.getValue(id).copy(originalDay = today + 1, dueDay = today + 1, completedAt = t0, completedDay = today)
        val settled = Edits.rolled(old, today)
        assertEquals("- [ ] пыль\n- [ ] пол", settled.body)
        assertEquals(list, settled.completedBody)
        assertEquals(t0, settled.updatedAt)
        // После отметки правили — не трогаем.
        assertEquals(list, Edits.rolled(old.copy(updatedAt = t0 + 60_000), today).body)
    }

    @Test
    fun `отметка считает пункты списка — история повторов и «Подпункты» в «Итогах»`() {
        val (d, id) = Edits.create(data(), Draft("Уборка", body = "- [x] пыль\n- [ ] пол", day = today, repeat = RepeatRule.parse("daily")), t0)
        val done = Edits.setDone(d, id, true, today, t0 + 1000)
        val event = done.journal.single { it.event == JournalEvent.DONE }
        assertEquals(1, event.itemsDone)
        assertEquals(2, event.itemsTotal)
        assertEquals(1, roundTrip(done).journal.single { it.event == JournalEvent.DONE }.itemsDone)
        // Следующий повтор пропущен, ещё один выполнен.
        val skipped = Edits.skipOccurrence(roundTrip(done), id, today + 1, t0 + 2000)
        val again = Edits.setDone(roundTrip(skipped), id, true, today + 2, t0 + 3000)
        val history = History.build(again.statEvents())
        assertEquals(listOf(today + 2L, today + 1L, today), history.occurrences.map { it.day })
        assertEquals(listOf(true, false, true), history.occurrences.map { it.done })
        assertEquals(1, history.itemsDone)
        assertEquals(4, history.itemsTotal)
        assertEquals(1, Stats.summary(again.statEvents(), today, today + 2, today + 2, { emptyList() }).itemsDone)
    }

    @Test
    fun `выполненной разовой задаче задали повтор — открыта, а зависшая открывается на сегодняшний повтор`() {
        val (d, id) = Edits.create(data(), Draft("Отчёт", day = today), t0)
        val done = Edits.setDone(d, id, true, today, t0 + 1000)
        val updated = Edits.update(done, id, Draft("Отчёт", day = today, repeat = RepeatRule.parse("daily")), today, t0 + 2000)
        assertEquals(TaskStatus.OPEN, updated.byId.getValue(id).entryStatus)

        // Зависшая — как её оставляла версия до 0.98.
        val stuck = done.byId.getValue(id).copy(type = EntryType.RECURRING.name, repeatRule = "daily", repeatAnchor = today)
        val revived = Edits.rolled(stuck, today + 5)
        assertEquals(TaskStatus.OPEN, revived.entryStatus)
        assertEquals(today + 5, revived.originalDay)
        assertEquals(TaskStatus.DONE, stuck.entryStatus)
        // Видна на «Сегодня», а «вернуть в работу» открывает (событие выполнения — как у настоящей зависшей).
        val s = PinData(listOf(stuck), emptyList(), emptyList(), done.journal, emptyMap())
        assertTrue(s.board(today + 5).today.any { it.id == id })
        val back = Edits.setDone(s, id, false, today + 5, t0 + 3000)
        assertEquals(TaskStatus.OPEN, back.byId.getValue(id).entryStatus)
    }

    @Test
    fun `быстрое добавление создаёт список`() {
        val (d, id) = Edits.quickAdd(data(), QuickAdd.parse("завтра в 18 купить краску @ремонт !", today), t0)
        val e = d.byId.getValue(id)
        assertEquals(today + 1, e.dueDay)
        assertEquals(Priority.HIGH.level, e.priority)
        assertEquals("Ремонт", d.listsById.getValue(e.listId!!).name)
        // Второй раз тот же список не создаётся.
        val (d2, id2) = Edits.quickAdd(d, QuickAdd.parse("кисти @Ремонт", today), t0)
        assertEquals(1, d2.lists.size)
        assertEquals(e.listId, d2.byId.getValue(id2).listId)
    }

    @Test
    fun `слияние с файлом — новее побеждает, журнал без дублей`() {
        val local = Edits.setDone(data(entry("1", "Моя правка", today, updated = t0 + 10_000), entry("2", "Старое", today)), "1", true, today, t0 + 20_000)
        val phone = data(entry("1", "Старое имя", today, updated = t0 + 5_000), entry("2", "Правка с телефона", today, updated = t0 + 30_000))
            .let { PinData(it.entries + entry("3", "Новая с телефона", today), it.people, it.lists, local.journal, it.blobs) }
        val merged = Edits.merge(local, roundTrip(phone))
        assertEquals("Моя правка", merged.byId.getValue("1").title)
        assertEquals("Правка с телефона", merged.byId.getValue("2").title)
        assertEquals("Новая с телефона", merged.byId.getValue("3").title)
        assertEquals(1, merged.journal.size)
    }

    @Test
    fun `вложения добавляются и убираются вместе с файлом`() {
        val d = Edits.addAttachment(data(entry("1", "Счёт", today)), "1", "Счёт за май.pdf", byteArrayOf(1, 2, 3), t0 + 1000)
        val a = Attachments.parse(d.byId.getValue("1").attachments).single()
        val read = roundTrip(d)
        assertTrue(read.blob(a)!!.contentEquals(byteArrayOf(1, 2, 3)))
        val removed = Edits.removeAttachment(read, "1", a.id, t0 + 2000)
        assertNull(removed.byId.getValue("1").attachments)
        assertNull(roundTrip(removed).blob(a))
    }

    @Test
    fun `комментарии добавляются к задаче и к пункту, убирается какой назван, и едут через файл`() {
        val start = data(entry("1", "Счёт", today).copy(body = "- [ ] собрать логи"))
        val d = Edits.addComment(start, "1", "позвонил — обещали к пятнице", null, t0 + 1000, today)
        val both = Edits.addComment(d, "1", "логи за ноябрь пришли", "собрать логи", t0 + 2000, today)
        val read = roundTrip(both)
        assertEquals(listOf(null to "позвонил — обещали к пятнице", "собрать логи" to "логи за ноябрь пришли"), read.byId.getValue("1").commentList.map { it.item to it.text })
        assertEquals(t0 + 2000, read.byId.getValue("1").updatedAt)
        // Пустой текст и несуществующая запись ничего не меняют.
        assertEquals(both, Edits.addComment(both, "1", "   ", null, t0 + 3000, today))
        assertEquals(start, Edits.addComment(start, "нет", "текст", null, t0, today))
        // Убирается тот, который назван; последний комментарий уходит — поле пустое.
        val first = read.byId.getValue("1").commentList[0]
        val second = read.byId.getValue("1").commentList[1]
        val removed = Edits.deleteComment(read, "1", first, t0 + 3000)
        assertEquals("собрать логи", roundTrip(removed).byId.getValue("1").commentList.single().item)
        assertEquals(removed, Edits.deleteComment(removed, "1", first, t0 + 5000))
        assertNull(roundTrip(Edits.deleteComment(removed, "1", second, t0 + 4000)).byId.getValue("1").comments)
    }

    /** Комментарии принадлежат повтору: у отставшей от переноса записи новый комментарий — к сегодняшнему повтору. */
    @Test
    fun `комментарий отставшей от переноса периодической задачи относится к сегодняшнему повтору`() {
        // Запись в памяти отстала на два дня: файл давно не перечитан, а показываемый повтор — сегодня.
        val daily = entry("1", "Зарядка", today - 2).copy(type = EntryType.RECURRING.name, repeatRule = "daily", repeatAnchor = today - 2)
        val note = com.sonnik.pin.engine.TaskComment(t0 + 1000, "первый прогон", null, today)
        val d = Edits.addComment(data(daily), "1", "первый прогон", null, t0 + 1000, today)
        assertEquals(listOf(note), Edits.rolled(d.byId.getValue("1"), today).shownComments())
        // Сегодняшний повтор выполнен: следующий — без комментариев, записанное — в истории повторов.
        val done = Edits.setDone(d, "1", true, today, t0 + 2000)
        val next = Edits.rolled(done.byId.getValue("1"), today)
        assertEquals(today + 1, next.dueDay)
        assertEquals(emptyList<com.sonnik.pin.engine.TaskComment>(), next.shownComments())
        assertEquals(mapOf(today to listOf(note)), next.pastComments(next.commentOccurrence))
        // Заметка к прошедшему повтору — с его днём, как из «Истории повторов»; в файле она доезжает.
        val late = com.sonnik.pin.engine.TaskComment(t0 + 3000, "дописал назавтра", null, today)
        val noted = Edits.addComment(done, "1", "дописал назавтра", null, t0 + 3000, today, today)
        assertEquals(mapOf(today to listOf(note, late)), Edits.rolled(roundTrip(noted).byId.getValue("1"), today).pastComments(today + 1))
    }

    @Test
    fun `удаление — пометкой`() {
        val d = Edits.delete(data(entry("1", "Лишнее", today)), "1", t0 + 1000)
        val read = roundTrip(d)
        assertTrue(read.byId.getValue("1").deleted)
        assertTrue(read.board(today).today.isEmpty())
    }

    @Test
    fun `дата и время из полей окна`() {
        assertEquals(LocalDate.of(2026, 12, 31).toEpochDay(), DateText.parse("31.12.2026", today))
        assertEquals(LocalDate.of(2026, 3, 8).toEpochDay(), DateText.parse("8.3", today))
        assertNull(DateText.parse("32.1.2026", today))
        assertEquals(18 * 60 + 30, DateText.parseTime("18:30"))
        assertEquals(9 * 60, DateText.parseTime("9"))
        assertNull(DateText.parseTime("25:00"))
        assertEquals("4.11.2026", DateText.format(today))
    }

    @Test
    fun `человек с днём рождения и удаление вместе с ним`() {
        val (d, pid) = Edits.savePerson(data(), null, "Аня", "жена", "любит тюльпаны", RecordEdits.Birthday(11, 29, 1975), listOf(7, 1), today, t0)
        val read = roundTrip(d)
        assertEquals("WIFE", read.people.single().relation)
        assertEquals(RecordEdits.Birthday(11, 29, 1975), Edits.birthdayOf(read, pid))
        val bday = read.entries.single { it.entryType == EntryType.BIRTHDAY }
        assertEquals(LocalDate.of(2026, 11, 29).toEpochDay(), bday.dueDay)
        assertEquals("Аня", read.monthEvents(today, today + 30).single().name)
        val gone = roundTrip(Edits.deletePerson(read, pid, t0 + 1000))
        assertTrue(gone.people.single().deleted)
        assertTrue(gone.monthEvents(today, today + 30).isEmpty())
    }

    @Test
    fun `ответственный доезжает через файл, переименование переписывает поручения, удаление человека оставляет задачи`() {
        val (d, pid) = Edits.savePerson(data(), null, "Аня", "жена", "", null, emptyList(), today, t0)
        val (withTask, id) = Edits.create(d, Draft("Ремонт", "- [ ] Выключить автомат [[Аня]]", day = today, personIds = listOf(pid)), t0)
        val read = roundTrip(withTask)
        assertEquals(pid, read.byId.getValue(id).personId)
        assertEquals(listOf("Ремонт"), Assignments.of(read.people.single(), read.people, read.entries).map { it.entry.title })

        // Имя сменилось — порученный пункт назван по-новому, ответственный тот же.
        val (renamed, _) = Edits.savePerson(read, pid, "Мама", "жена", "", null, emptyList(), today, t0 + 1000)
        val after = roundTrip(renamed)
        assertEquals("- [ ] Выключить автомат [[Мама]]", after.byId.getValue(id).body)
        assertEquals(pid, after.byId.getValue(id).personId)

        // Человек удалён — задача жива, только без ответственного; 
        val task = roundTrip(Edits.deletePerson(after, pid, t0 + 2000)).byId.getValue(id)
        assertFalse(task.deleted)
        assertNull(task.personId)
        assertEquals("- [ ] Выключить автомат [[people/$pid|Мама]]", task.body)
    }

    @Test
    fun `несколько ответственных доезжают через файл, задача лежит на каждом, удаление одного оставляет другого`() {
        val (withA, a) = Edits.savePerson(data(), null, "Аня", "жена", "", null, emptyList(), today, t0)
        val (withB, b) = Edits.savePerson(withA, null, "Борис", "друг", "", null, emptyList(), today, t0 + 1)
        val (d, id) = Edits.create(withB, Draft("Ремонт", day = today, personIds = listOf(b, a)), t0 + 2)
        val read = roundTrip(d)
        assertEquals(listOf(b, a), read.byId.getValue(id).personIdList)
        assertEquals(listOf(b, a), Draft.of(read.byId.getValue(id), today).personIds)
        for (p in read.people) assertEquals("Ремонт", Assignments.of(p, read.people, read.entries).single().entry.title)

        // Одного удалили — второй остался, уже в прежнем поле.
        val left = roundTrip(Edits.deletePerson(read, a, t0 + 3000)).byId.getValue(id)
        assertEquals(b, left.personId)
        assertNull(left.personIds)
    }

    @Test
    fun `план становится задачей`() {
        val (d, id) = Edits.savePlan(data(), null, "Покрасить забор", "- [ ] краска", com.sonnik.pin.engine.PlanScope.Someday, emptyList(), t0)
        assertEquals(EntryType.PLAN, roundTrip(d).byId.getValue(id).entryType)
        val task = roundTrip(Edits.planToTask(d, id, today + 2, 10 * 60, t0 + 1000)).byId.getValue(id)
        assertEquals(EntryType.ONE_TIME, task.entryType)
        assertEquals(today + 2, task.dueDay)
        assertEquals(10 * 60, task.timeMinutes)
    }

    @Test
    fun `отметка привычки и снятие не возвращается из файла`() {
        val (d, id) = Edits.saveHabit(data(), null, "Зарядка", null, 8 * 60, today, t0)
        val marked = Edits.toggleHabit(d, id, today, today, t0 + 1000)
        val onDisk = roundTrip(marked)
        assertEquals(1, onDisk.journal.size)
        val unmarked = Edits.toggleHabit(onDisk, id, today, today, t0 + 2000)
        // Файл (или другое устройство) ещё со старой отметкой — после слияния её нет, остаётся «надгробие».
        val merged = Edits.merge(unmarked, onDisk)
        assertTrue(merged.journal.none { it.event == JournalEvent.DONE })
        assertEquals(listOf("-DONE"), merged.journal.map { it.event })
        val again = roundTrip(Edits.merge(onDisk, roundTrip(merged)))
        assertTrue(again.habitDays[id].orEmpty().isEmpty())
        // Будущее не отмечается.
        assertEquals(0, Edits.toggleHabit(d, id, today + 1, today, t0).journal.size)
    }

    @Test
    fun `день рождения из поля`() {
        assertEquals(RecordEdits.Birthday(11, 29, 1975), parseBirthday("29.11.1975"))
        assertEquals(RecordEdits.Birthday(2, 29, null), parseBirthday("29.02"))
        assertNull(parseBirthday("31.02.2001"))
    }

    @Test
    fun `чистый лист — пустой архив читается и в него пишется`() {
        val empty = PinData.read(Edits.toBytes(PinData.EMPTY, zone), zone)
        assertTrue(empty.entries.isEmpty())
        val (d, id) = Edits.create(empty, Draft("Первая задача", day = today), t0)
        assertEquals("Первая задача", roundTrip(d).byId.getValue(id).title)
    }

    @Test
    fun `на завтра, в планы и пропуск повтора`() {
        val d = data(entry("1", "Хвост", today - 3))
        val tomorrow = Edits.reschedule(d, "1", today + 1, t0 + 1000, reason = "Жду ответ").byId.getValue("1")
        assertEquals(today + 1, tomorrow.dueDay)
        assertEquals(today + 1, tomorrow.originalDay)
        assertEquals(0, tomorrow.rollovers)
        val plan = roundTrip(Edits.moveToPlans(d, "1", t0 + 1000)).byId.getValue("1")
        assertEquals(EntryType.PLAN, plan.entryType)
        assertNull(plan.dueDay)
        val (r, id) = Edits.create(data(), Draft("Отчёт", day = today - 2, repeat = RepeatRule.parse("daily")), t0)
        val skipped = Edits.skipOccurrence(r, id, today, t0 + 1000)
        assertEquals(today + 1, skipped.byId.getValue(id).dueDay)
        assertEquals(JournalEvent.MISSED, skipped.journal.single().event)
    }

    @Test
    fun `пункт описания отмечается в строке задачи — и получает момент отметки`() {
        val d = data(entry("1", "Покупки", today).copy(body = "- [ ] хлеб\n- [ ] молоко"))
        val e = d.byId.getValue("1")
        val toggled = Edits.setBody(d, "1", com.sonnik.pin.engine.Markdown.toggleTask(e.body, 1), today, t0 + 1000)
        assertEquals("- [ ] хлеб\n- [x] молоко ✅ " + MdDoc.formatInstant(t0 + 1000), toggled.byId.getValue("1").body)
        // Сняли галочку — момент ушёл вместе с ней.
        val back = Edits.setBody(toggled, "1", com.sonnik.pin.engine.Markdown.toggleTask(toggled.byId.getValue("1").body, 1), today, t0 + 2000)
        assertEquals("- [ ] хлеб\n- [ ] молоко", back.byId.getValue("1").body)
    }

    @Test
    fun `минуты фокуса пишутся в журнал и видны в итогах`() {
        val d = Edits.logFocus(data(entry("1", "Отчёт", today)), "1", 25, t0, today)
        val read = roundTrip(d)
        assertEquals(25, focusMinutes(read.statEvents(), today))
        assertEquals(0, Edits.logFocus(read, null, 0, t0, today).journal.size - read.journal.size)
    }

    @Test
    fun `матрица берёт перенос и важность`() {
        val d = data(entry("1", "Важное", today - 2).copy(priority = Priority.HIGH.level), entry("2", "Потом", today + 10))
        val board = com.sonnik.pin.engine.Matrix.build(d.matrixItems(today), today)
        assertEquals(listOf("1"), board.getValue(com.sonnik.pin.engine.Quadrant.DO).map { it.id })
        assertEquals(listOf("2"), board.getValue(com.sonnik.pin.engine.Quadrant.LATER).map { it.id })
        val important = Edits.setPriority(d, "2", Priority.HIGH, t0 + 1)
        assertEquals(Priority.HIGH.level, important.byId.getValue("2").priority)
    }

    @Test
    fun `подарки, праздники и списки`() {
        val (d, pid) = Edits.savePerson(data(), null, "Аня", "жена", "", null, emptyList(), today, t0)
        val (d2, gid) = Edits.saveGift(d, null, RecordEdits.GiftDraft("Шарф", pid, null, "1500", "", com.sonnik.pin.engine.GiftStatus.IDEA), t0 + 1)
        val bought = roundTrip(Edits.setGiftStatus(d2, gid, com.sonnik.pin.engine.GiftStatus.BOUGHT, t0 + 2))
        assertEquals("BOUGHT", bought.byId.getValue(gid).giftStatus)
        assertEquals("1500", bought.byId.getValue(gid).price)

        val seeded = Edits.seedHolidays(data(), today, t0)
        assertEquals(com.sonnik.pin.engine.Holidays.RU.size, seeded.entries.size)
        // Повторно не задваивает.
        assertEquals(seeded.entries.size, Edits.seedHolidays(seeded, today, t0).entries.size)
        // Как на телефоне: встроенные праздники напоминают за день (remindDays «1»).
        assertEquals("1", seeded.entries.first { it.id == com.sonnik.pin.engine.Holidays.RU.first().entryId }.remindDays)
        val id = com.sonnik.pin.engine.Holidays.RU.first().entryId
        assertTrue(roundTrip(Edits.setDisabled(seeded, id, true, t0 + 1)).byId.getValue(id).disabled)

        // Свой праздник — те же дни напоминания, что на телефоне (по умолчанию за день).
        val own = Edits.saveHoliday(data(), null, "Годовщина", 6, 14, today, t0)
        assertEquals("1", own.entries.first { it.title == "Годовщина" }.remindDays)

        val (l, lid) = Edits.saveList(data(entry("1", "Купить краску", today)), null, "Ремонт", com.sonnik.pin.engine.ListColor.GREEN, t0)
        val inList = Edits.update(l, "1", Draft("Купить краску", day = today, listId = lid), today, t0 + 1)
        val removed = roundTrip(Edits.deleteList(inList, lid, t0 + 2))
        assertTrue(removed.lists.single().deleted)
        assertNull(removed.byId.getValue("1").listId)
    }

    @Test
    fun `напоминания о задаче, поводы и сводка`() {
        val (d, pid) = Edits.savePerson(data(), null, "Аня", "жена", "", RecordEdits.Birthday(11, 5, 1990), listOf(1), today, t0)
        val (d2, id) = Edits.create(d, Draft("Позвонить", day = today - 1, timeMinutes = 18 * 60), t0)
        val snaps = d2.openSnapshots(today)
        // Вчерашняя задача переехала на сегодня — и напоминание тоже на сегодня в 18:00.
        assertEquals(today, snaps.single { it.id == id }.currentDay)
        val at = com.sonnik.pin.engine.Reminders.dayAt(today, 18 * 60, zone, 240)
        assertEquals(listOf(id), com.sonnik.pin.engine.Reminders.due(snaps, at - 1000, at + 1000, zone, 240).map { it.taskId })
        val (_, notices) = d2.occasionTexts(today)
        assertTrue(notices.single().startsWith("Завтра — день рождения: Аня"))
        assertTrue(pid.isNotEmpty())
        // Карточки помнят, из каких данных собраны: сводка — пока на «Сегодня» те же задачи, повод — пока подарок не куплен.
        val summary = DesktopReminders.info(d2, today, Alert.Source.SUMMARY).single()
        assertFalse("те же задачи — сводка в силе", summary.staleIn(d2, today))
        assertTrue("задачу выполнили — из данных выходит другая сводка", summary.staleIn(Edits.setDone(d2, id, true, today, t0 + 1000), today))
        assertTrue("наступил другой день", summary.staleIn(d2, today + 1))
        val occasion = DesktopReminders.info(d2, today, Alert.Source.OCCASION).single()
        assertEquals("Pin — скоро", occasion.title)
        assertEquals(notices.single(), occasion.text)
        // Нужен подарок — одна заметка от ядра; раньше к ней добавляли вторую, о том же.
        assertTrue(occasion.text, occasion.text.endsWith("— купить подарок"))
        assertFalse(occasion.text, occasion.text.contains("ещё не куплен"))
        assertFalse(occasion.staleIn(d2, today))
        val birthday = d2.byId.values.single { it.entryType == EntryType.BIRTHDAY && it.personId == pid }
        val (withGift, giftId) = Edits.saveGift(d2, null, RecordEdits.GiftDraft("Шарф", pid, birthday.id, "", "", com.sonnik.pin.engine.GiftStatus.IDEA), t0 + 1000)
        assertFalse("подарок только придуман — «купить подарок» в силе", occasion.staleIn(withGift, today))
        assertTrue("подарок купили", occasion.staleIn(Edits.setGiftStatus(withGift, giftId, com.sonnik.pin.engine.GiftStatus.BOUGHT, t0 + 2000), today))
        assertTrue("повод переименовали", occasion.staleIn(Edits.savePerson(d2, pid, "Аня и Маша", "жена", "", RecordEdits.Birthday(11, 5, 1990), listOf(1), today, t0 + 1000).first, today))
    }

    @Test
    fun `импорт людей из zip — новых добавляет, своим дописывает дату`() {
        val (d, _) = Edits.savePerson(data(), null, "Мама", "мама", "своя заметка", null, emptyList(), today, t0)
        val file = com.sonnik.pin.engine.PeopleFile.zip(
            listOf(
                com.sonnik.pin.engine.SharedPerson("Аня", "WIFE", "тюльпаны", 11, 29, 1975),
                com.sonnik.pin.engine.SharedPerson("мама", "MOTHER", "чужая заметка", 3, 4, null),
            ),
        )
        val parsed = com.sonnik.pin.engine.PeopleFile.parse(file, 2026)
        val (imported, n) = Edits.importPeople(d, parsed.people, today, t0 + 1)
        assertEquals(2, n)
        val read = roundTrip(imported)
        assertEquals(setOf("Аня", "Мама"), read.people.map { it.name }.toSet())
        val mom = read.people.single { it.name == "Мама" }
        assertEquals("своя заметка", mom.note)
        assertEquals(RecordEdits.Birthday(3, 4, null), Edits.birthdayOf(read, mom.id))
        // Повторный импорт ничего не задваивает.
        assertEquals(0, Edits.importPeople(read, parsed.people, today, t0 + 2).second)
        // И обратно в файл.
        val shared = Edits.sharedPeople(read, read.people.map { it.id })
        assertEquals(listOf("Аня", "Мама"), com.sonnik.pin.engine.PeopleFile.parse(com.sonnik.pin.engine.PeopleFile.zip(shared), 2026).people.map { it.name })
    }

    @Test
    fun `календарь — просроченный повтор на сегодня, лимит вложений`() {
        val (d, id) = Edits.create(data(), Draft("Отчёт", day = today - 3, repeat = RepeatRule.parse("weekly mon,tue,wed,thu,fri,sat,sun")), t0)
        val items = d.dayItemsBetween(today - 7, today + 1, today)
        assertTrue(items.none { it.kind == com.sonnik.pin.engine.MarkKind.OPEN && it.day < today && it.entry.id == id })
        assertTrue(items.any { it.kind == com.sonnik.pin.engine.MarkKind.OPEN && it.day == today && it.entry.id == id })

        var big = data(entry("1", "Файлы", today))
        repeat(5) { big = Edits.addAttachment(big, "1", "f$it.bin", ByteArray(10 * 1024 * 1024), t0 + it) }
        val r = runCatching { Edits.addAttachment(big, "1", "ещё.bin", ByteArray(1024), t0 + 10) }
        assertTrue(r.exceptionOrNull()?.message.orEmpty().contains("50 МБ"))
    }

    @Test
    fun `через 10 минут — карточка возвращается`() {
        val a = Alert("Позвонить", "18:00", "a", Alert.Kind.TASK)
        Alerts.items.clear()
        Alerts.push(listOf(a))
        Alerts.snooze(a, t0)
        assertTrue(Alerts.items.isEmpty())
        assertTrue(Alerts.dueSnoozed(t0 + 9 * 60_000).isEmpty())
        assertEquals(listOf(a), Alerts.dueSnoozed(t0 + 10 * 60_000))
        assertTrue(Alerts.dueSnoozed(t0 + 20 * 60_000).isEmpty())
    }

    @Test
    fun `сообщения на экране не старше шести часов, карточки о задаче — пока запись та же`() {
        try {
            Alerts.items.clear()
            val morning = Alert("Pin — сводка", "Утро").apply { shownAt = 1_000L }
            val soon = Alert("Pin — скоро", "Завтра — день рождения").apply { shownAt = 2_000L }
            val task = Alert("Pin — пора", "Позвонить", "t1", Alert.Kind.TASK).apply { shownAt = 1_000L }
            Alerts.items += listOf(morning, soon, task)
            assertEquals("ещё не пора", 0, Alerts.dropStaleInfo(now = 1_000L + Alerts.INFO_TTL_MS - 1))
            assertEquals("сводка шести часов с экрана убрана", 1, Alerts.dropStaleInfo(now = 1_000L + Alerts.INFO_TTL_MS))
            assertEquals(listOf(soon, task), Alerts.items.toList())
            // Время на экране в сравнении карточек не участвует.
            assertEquals(Alert("Pin — сводка", "Утро"), morning)
            // Показанная снова (например, вернувшаяся из отложенных) живёт свой срок заново — с момента показа.
            Alerts.items.clear()
            Alerts.items += Alerts.onScreen(morning, 500_000L)
            assertEquals(0, Alerts.dropStaleInfo(now = 500_000L + Alerts.INFO_TTL_MS - 1))
            assertEquals(1, Alerts.dropStaleInfo(now = 500_000L + Alerts.INFO_TTL_MS))
            assertTrue(Alerts.items.isEmpty())
            // Сообщение, собранное из данных, по времени не уходит: его убирают, когда данные перестанут совпадать (Alerts.stale),
            // а в другой день — даже при тех же данных.
            val fromData = Alert("Pin — сводка", "Сегодня 3 задачи", source = Alert.Source.SUMMARY, day = 100L).apply { shownAt = 1_000L }
            val back = Alert("Pin — сводка", "Сегодня 3 задачи").apply { shownAt = 1_000L }
            Alerts.items += listOf(fromData, back)
            assertEquals("по времени уходит только то, что по данным не проверить", 1, Alerts.dropStaleInfo(now = 1_000L + Alerts.INFO_TTL_MS))
            assertEquals(listOf(fromData), Alerts.items.toList())
            assertEquals(0, Alerts.dropOtherDay(100L))
            assertEquals("наступил другой день", 1, Alerts.dropOtherDay(101L))
            assertTrue(Alerts.items.isEmpty())
        } finally {
            Alerts.items.clear()
        }
    }

    @Test
    fun `вторая копия Pin не запускается, а первая показывает окно по её просьбе`() {
        val dir = java.nio.file.Files.createTempDirectory("pin-inst").toFile()
        try {
            val first = SingleInstance(dir)
            assertTrue(first.acquire())
            val second = SingleInstance(dir)
            assertFalse(second.acquire())
            // Вторая просит первую показать окно; первая забирает просьбу — это квитанция. Взятой второй раз не бывает.
            second.requestShow()
            val since = System.currentTimeMillis() - 5_000
            assertTrue(first.takeShowRequest(since) != null)
            assertNull("взятой просьбой не занимаются дважды", first.takeShowRequest(since))
            // То же — вопрос «жива ли» от второй копии в трее: ответ — забрать вопрос.
            second.ping()
            assertTrue(File(dir, "alive.request").isFile)
            first.takePing(since)
            assertFalse(File(dir, "alive.request").exists())
            // Просьба с прошлого запуска (старее момента запуска программы) — не наша: файл лежит, а окно не дёргают.
            File(dir, "show.request").apply {
                writeText("1")
                setLastModified(System.currentTimeMillis() - 60_000)
            }
            assertNull(first.takeShowRequest(since))
            assertTrue("устаревшую не стирают", File(dir, "show.request").isFile)
            first.release()
            val third = SingleInstance(dir)
            assertTrue(third.acquire())
            third.release()
        } finally {
            // За собой убираем: иначе во временной папке остаются каталоги «pin-inst» от каждого прогона.
            dir.deleteRecursively()
        }
    }

    @Test
    fun `замок держит не Pin, а ответа нет — вторая копия запускается сама`() {
        val dir = java.nio.file.Files.createTempDirectory("pin-inst").toFile()
        try {
            // Замок держит кто-то другой (антивирус, резервное копирование): показать окно некому.
            val channel = java.io.RandomAccessFile(File(dir, "instance.lock"), "rw").channel
            val held = channel.tryLock()
            assertTrue(held != null)
            val second = SingleInstance(dir)
            assertFalse(second.acquire())
            second.requestShow()
            assertFalse("ни одна копия не забрала просьбу — вторая работает сама", second.answered(300))
            // Первая копия жива: забрала просьбу — это и есть ответ, вторая молча выходит.
            val third = SingleInstance(dir)
            assertFalse(third.acquire())
            third.requestShow()
            val first = thread(isDaemon = true) {
                val request = File(dir, "show.request")
                while (!request.isFile) Thread.sleep(20)
                SingleInstance(dir).takeShowRequest(System.currentTimeMillis() - 60_000)
            }
            assertTrue(third.answered(5_000))
            first.join(5_000)
            held!!.release()
            channel.close()
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `двойной щелчок по галочке не закрывает следующий повтор`() {
        val (d, id) = Edits.create(data(), Draft("Зарядка", day = today, repeat = RepeatRule.Daily), t0)
        val done = Edits.setDone(d, id, true, today, t0 + 1000)
        assertEquals(today + 1, done.byId.getValue(id).dueDay)
        // Второе «Выполнено» через полсекунды — тот же щелчок по галочке: следующий повтор остаётся открытым,
        // в журнале одно выполнение.
        assertTrue(Edits.setDone(done, id, true, today, t0 + 1500) === done)
        assertTrue(Edits.saveAndToggle(done, id, null, true, today, t0 + 1500) === done)
        assertEquals(today + 1, done.byId.getValue(id).dueDay)
        assertEquals(1, done.journal.count { it.event == JournalEvent.DONE })
        // Снятие отметки двойным щелчком не считают: «Вернуть в работу» сразу после «Выполнено» — законное действие.
        assertEquals(TaskStatus.OPEN, Edits.setDone(done, id, false, today, t0 + 1500).byId.getValue(id).entryStatus)
        // Через полторы секунды и позже — новое выполнение (уже следующего повтора).
        val last = done.journal.single { it.event == JournalEvent.DONE }
        assertFalse(Edits.doubleDone(last, last.at + Edits.DONE_REPEAT_GUARD_MS + 1))
        assertFalse("выполнений ещё не было", Edits.doubleDone(null, t0))
        val next = Edits.setDone(done, id, true, today + 1, last.at + Edits.DONE_REPEAT_GUARD_MS + 1)
        assertEquals(2, next.journal.count { it.event == JournalEvent.DONE })
        assertEquals(today + 2, next.byId.getValue(id).dueDay)
    }

    @Test
    fun `снятие отметки оставляет одно надгробие`() {
        // Правило кладёт в изменение и снятие, и его надгробие: второго (своего) Windows не добавляет — иначе в журнале
        // лежали бы две одинаковые строки «-DONE» до следующего слияния.
        val done = Edits.setDone(data(entry("1", "Задача", today - 2)), "1", true, today, t0 + 5000)
        val back = Edits.setDone(done, "1", false, today, t0 + 6000)
        assertEquals(listOf("-DONE"), back.journal.map { it.event })
        assertEquals(1, roundTrip(back).journal.size)

        val (withHabit, habit) = Edits.saveHabit(data(), null, "Зарядка", null, null, today, t0)
        val marked = Edits.toggleHabit(withHabit, habit, today, today, t0 + 1000)
        val unmarked = Edits.toggleHabit(marked, habit, today, today, t0 + 2000)
        assertEquals(listOf("-DONE"), unmarked.journal.map { it.event })
        assertEquals(1, roundTrip(unmarked).journal.size)
    }

    @Test
    fun `пустое изменение — те же данные`() {
        val seeded = Edits.seedHolidays(data(), today, t0)
        assertTrue("праздники уже на месте — правило вернуло пустое изменение, данные не пересобираются", Edits.seedHolidays(seeded, today, t0) === seeded)
        val done = Edits.setDone(data(entry("1", "Задача", today)), "1", true, today, t0 + 1000)
        assertTrue("выполненное второй раз не выполняют", Edits.setDone(done, "1", true, today, t0 + 5000) === done)
        val plain = data(entry("1", "Задача", today))
        assertTrue("разовой нечего пропускать", Edits.skipOccurrence(plain, "1", today, t0) === plain)
        assertTrue("будущее не отмечается", Edits.toggleHabit(plain, "1", today + 1, today, t0) === plain)
    }

    @Test
    fun `вложения удалённых задач не занимают лимит`() {
        var d = data(entry("1", "Удалить", today), entry("2", "Оставить", today))
        repeat(5) { d = Edits.addAttachment(d, "1", "f$it.bin", ByteArray(10 * 1024 * 1024), t0 + it) }
        val gone = Edits.delete(d, "1", t0 + 10)
        assertTrue("вложения удалённой записи из памяти уходят сразу", gone.blobs.isEmpty())
        val kept = Edits.addAttachment(gone, "2", "ещё.pdf", ByteArray(1024), t0 + 11)
        assertEquals(1, Attachments.parse(kept.byId.getValue("2").attachments).size)
        assertEquals(1, kept.blobs.size)
        // Файл (или телефон) ещё держит вложения удалённой задачи: слияние и архив их не возвращают.
        val stale = PinData(gone.entries, gone.people, gone.lists, gone.journal, d.blobs)
        assertTrue(Edits.merge(stale, stale).blobs.isEmpty())
        assertTrue(roundTrip(stale).blobs.isEmpty())
    }

    @Test
    fun `одно выполнение с двух устройств остаётся в журнале одним`() {
        val base = data(entry("1", "Задача", today - 2))
        val mine = Edits.setDone(base, "1", true, today, t0 + 5000)
        val theirs = Edits.setDone(base, "1", true, today, t0 + 6000)
        val merged = Edits.merge(roundTrip(mine), roundTrip(theirs))
        assertEquals("выполнено на двух устройствах до синхронизации — один день в «Итогах», одно выполнение в истории", 1, merged.journal.count { it.event == JournalEvent.DONE })
        assertEquals(t0 + 5000, merged.journal.single { it.event == JournalEvent.DONE }.at)
        assertEquals(t0 + 6000, merged.journal.single { it.event == JournalEvent.removed(JournalEvent.DONE) }.at)
        val undone = Edits.setDone(merged, "1", false, today, t0 + 7000)
        assertTrue(Edits.merge(undone, theirs).journal.none { it.event == JournalEvent.DONE })
        assertEquals("каким бы из двух списков ни шло слияние, остаётся раннее", merged.journal, Edits.merge(theirs, mine).journal)
        // Разные повторы — оба выполнения на месте; «не получилось» с двух устройств — тоже одно.
        val (d, id) = Edits.create(data(), Draft("Отчёт", day = today, repeat = RepeatRule.Daily), t0)
        val first = Edits.setDone(d, id, true, today, t0 + 1000)
        val second = Edits.setDone(first, id, true, today + 1, t0 + 1000 + 86_400_000L)
        assertEquals(2, Edits.merge(second, second).journal.size)
        val failed = Edits.fail(data(entry("2", "Разовая", today - 1)), "2", today, t0 + 1000)
        val failedAgain = Edits.fail(data(entry("2", "Разовая", today - 1)), "2", today, t0 + 9000)
        assertEquals(1, Edits.merge(failed, failedAgain).journal.count { it.event == JournalEvent.FAILED })
    }

    @Test
    fun `карточка помнит запись, о которой напомнила`() {
        val (d, id) = Edits.create(data(), Draft("Отчёт", day = today, repeat = RepeatRule.Daily), t0)
        val e = d.byId.getValue(id)
        val card = Alert("Pin — пора", "Отчёт", id, Alert.Kind.TASK, Alert.Stamp(e.updatedAt, e.dueDay, e.originalDay))
        assertFalse("пока запись та же — карточка в силе", card.staleIn(d, today))
        // Выполнили в окне: периодическая остаётся открытой на следующем повторе — выдаёт его день повтора.
        assertTrue("«Готово» по старой карточке закрывало бы следующий повтор", card.staleIn(Edits.setDone(d, id, true, today, t0 + 1000), today))
        assertTrue("перенесли", card.staleIn(Edits.reschedule(d, id, today + 3, t0 + 1000, reason = "Жду ответ"), today))
        assertTrue("правили", card.staleIn(Edits.setPriority(d, id, Priority.HIGH, t0 + 1000), today))
        assertTrue("удалили на другом устройстве", card.staleIn(Edits.delete(d, id, t0 + 1000), today))
        assertTrue("записи нет — другой файл", card.staleIn(data(), today))
        assertTrue("запись выключена", card.staleIn(PinData(listOf(e.copy(disabled = true)), emptyList(), emptyList(), emptyList(), emptyMap()), today))
        // Без среза устаревшей считает только пропавшую запись.
        assertFalse(card.copy(stamp = null).staleIn(d, today))
        assertTrue(card.copy(stamp = null).staleIn(data(), today))

        val (h, hid) = Edits.saveHabit(data(), null, "Зарядка", null, 8 * 60, today, t0)
        val habitCard = Alert("Pin — привычка", "Зарядка", hid, Alert.Kind.HABIT, Alert.Stamp(h.byId.getValue(hid).updatedAt, today, null))
        assertFalse(habitCard.staleIn(h, today))
        assertTrue("отметили в окне — «Отметить» по старой карточке сняло бы отметку", habitCard.staleIn(Edits.toggleHabit(h, hid, today, today, t0 + 1000), today))
        assertTrue("переименовали", habitCard.staleIn(Edits.saveHabit(h, hid, "Зарядка и бег", null, 8 * 60, today, t0 + 1000).first, today))
        assertFalse("отметка другого дня не мешает", habitCard.copy(stamp = Alert.Stamp(h.byId.getValue(hid).updatedAt, today - 1, null)).staleIn(h, today))
        // Сводка и поводы — не о задаче: устаревать по записи им не с чего.
        assertFalse(Alert("Pin — сводка", "Сегодня 3 задачи").staleIn(data(), today))
        // Сводка, собранная из данных, устаревает, когда из данных выходит другая.
        assertTrue(Alert("Pin — сводка", "Сегодня 3 задачи", source = Alert.Source.SUMMARY, day = today).staleIn(data(), today))
    }

    @Test
    fun `«не получилось» закрывает разовую — её нет на «Сегодня» и в календаре, вернуть можно из «Поиска»`() {
        fun shown(b: TodayBoard) = b.rolledOver.map { it.id } + b.today.map { it.id } + b.done.map { it.id } + b.upcoming.map { it.id }
        val (withRecurring, daily) = Edits.create(data(entry("1", "Позвонить", today - 1)), Draft("Зарядка", "- [x] первый\n- [ ] второй", day = today, repeat = RepeatRule.Daily), t0)

        val closed = roundTrip(Edits.fail(withRecurring, "1", today, t0 + 1000))
        assertEquals(TaskStatus.FAILED, closed.byId.getValue("1").entryStatus)
        assertEquals(today, closed.byId.getValue("1").dueDay)
        assertEquals(JournalEvent.FAILED, closed.journal.single { it.entryId == "1" }.event)
        // На «Сегодня» её нет ни сегодня, ни в другие дни: не переносится и не возвращается. В календаре — тоже.
        assertFalse("1" in shown(closed.board(today)))
        assertFalse("1" in shown(closed.board(today + 3)))
        assertTrue(closed.dayItemsBetween(today - 10, today + 10, today + 3).none { it.entry.id == "1" })

        // Периодическая: закрыт только сегодняшний повтор — завтра по правилу, с чистым списком.
        val rec = Edits.fail(closed, daily, today, t0 + 2000)
        assertEquals(TaskStatus.OPEN, rec.byId.getValue(daily).entryStatus)
        assertEquals(today + 1, rec.byId.getValue(daily).dueDay)
        assertEquals("- [ ] первый\n- [ ] второй", rec.byId.getValue(daily).body)
        assertEquals(today, rec.journal.single { it.entryId == daily }.occurrenceDay)
        // Сегодня она уже не в деле — только в «Скоро», а завтра — на своём месте.
        val boardToday = rec.board(today)
        assertTrue(daily !in boardToday.rolledOver.map { it.id } + boardToday.today.map { it.id })
        assertTrue(daily in boardToday.upcoming.map { it.id })
        assertTrue(daily in shown(rec.board(today + 1)))
        // Нечего закрывать второй раз.
        assertEquals(rec.byId, Edits.fail(rec, "1", today, t0 + 3000).byId)

        // «Вернуть в работу» из «Поиска»: новый план на сегодня, запись «не получилось» остаётся.
        val back = Edits.setDone(closed, "1", false, today + 2, t0 + 4000)
        val reopened = roundTrip(back).byId.getValue("1")
        assertEquals(TaskStatus.OPEN, reopened.entryStatus)
        assertEquals(today + 2, reopened.dueDay)
        assertEquals(today + 2, reopened.originalDay)
        assertEquals(JournalEvent.FAILED, back.journal.single { it.event == JournalEvent.FAILED }.event)
        assertTrue("1" in shown(back.board(today + 2)))
    }

    @Test fun sameSecondEditsOfPeopleAndListsKeepLatestThroughZip() {
        fun state(value: String, ms: Long) = PinData(
            emptyList(),
            listOf(com.sonnik.pin.data.PersonEntity("p", "P", "OTHER", note = value, createdAt = 1000, updatedAt = ms)),
            listOf(com.sonnik.pin.data.ListEntity("l", value, "BLUE", createdAt = 1000, updatedAt = ms)),
            emptyList(), emptyMap(),
        )
        val old = state("first", 2150)
        val recent = roundTrip(state("last", 2940))
        for (result in listOf(Edits.merge(old, recent), Edits.merge(recent, old), Edits.merge(roundTrip(old), recent),
            Edits.reconcile(roundTrip(old), recent))) {
            assertEquals("last", result.people.single().note)
            assertEquals("last", result.lists.single().name)
            assertEquals(2940L, result.people.single().updatedAt)
        }
        assertTrue(Edits.reconcile(PinData.EMPTY, recent).people.isEmpty())
    }

    @Test fun deletingTargetsDuringOfflineEditDetachesOnlyDeletedReferences() {
        val person = com.sonnik.pin.data.PersonEntity("p", "P", "OTHER", createdAt = 1000, updatedAt = 1000)
        val list = com.sonnik.pin.data.ListEntity("l", "L", "BLUE", createdAt = 1000, updatedAt = 1000)
        val e = EntryEntity("e", "ONE_TIME", "New", dueDay = today, originalDay = today, personId = "p",
            listId = "l", createdAt = 1000, updatedAt = 5000)
        val local = PinData(listOf(e), listOf(person), listOf(list), emptyList(), emptyMap())
        val removed = PinData(listOf(e.copy(title = "Old", updatedAt = 1000)),
            listOf(person.copy(deleted = true, updatedAt = 3000)), listOf(list.copy(deleted = true, updatedAt = 3000)),
            emptyList(), emptyMap())
        for (merged in listOf(Edits.merge(local, removed), Edits.merge(removed, local), Edits.reconcile(local, removed),
            roundTrip(PinData(listOf(e), removed.people, removed.lists, emptyList(), emptyMap())))) {
            val task = merged.entries.single()
            assertEquals("New", task.title)
            assertNull(task.personId)
            assertNull(task.listId)
            assertEquals(task, roundTrip(merged).entries.single())
        }
    }

    @Test fun queuedAlertDoesNotDuplicateOrResurrectAnAlarm() {
        val task = EntryEntity("A", "ONE_TIME", "A", dueDay = today, originalDay = today, timeMinutes = 600,
            reminders = "0,10", createdAt = t0, updatedAt = t0)
        val earlier = Alert("Earlier", "A", "A", Alert.Kind.TASK, Alert.Stamp(t0, today, today))
        val now = t0 + 600_000L
        fun pending(entry: EntryEntity, fresh: List<Alert>): List<Alert> {
            val current = PinData(listOf(entry), emptyList(), emptyList(), emptyList(), emptyMap())
            Alerts.snooze(earlier, t0)
            return Alerts.readySnoozed(now, current, today, fresh)
        }
        assertTrue(pending(task, listOf(earlier.copy(title = "Now"))).isEmpty())
        assertTrue(pending(task.copy(timeMinutes = null, reminders = ""), emptyList()).isEmpty())
        assertTrue(pending(task.copy(deleted = true), emptyList()).isEmpty())
        assertEquals(listOf(earlier), pending(task, listOf(earlier.copy(taskId = "B"))))
        assertTrue(Alerts.dueSnoozed(now).isEmpty())
    }

    @Test fun reviewFromUnsettledArchiveKeepsReasonAndUndo() {
        val old = entry("a", "Назначить встречу", today - 2)
        val raw = data(old)
        val edited = Edits.review(raw, old.id, ReviewAction.Keep(today, "Не ответили"), today, t0 + 1000)
        val back = PinData.read(Edits.toBytes(edited, zone), zone)
        val result = back.byId.getValue(old.id)
        assertEquals(0, result.rollovers)
        assertEquals(today, result.dueDay)
        assertEquals("2026-11-02 → 2026-11-04 · Не ответили", result.shownComments().single().text)
        val undone = Edits.undoTask(back, old, result, emptyList(), t0 + 2000)
        assertEquals(old.dueDay, undone.byId.getValue(old.id).dueDay)
        assertTrue(undone.byId.getValue(old.id).shownComments().isEmpty())
        val blank = Edits.review(raw, old.id, ReviewAction.Keep(today + 1, " "), today, t0 + 3000)
        assertEquals(today + 1, blank.byId.getValue(old.id).dueDay)
        assertTrue(blank.byId.getValue(old.id).shownComments().isEmpty())
    }

    @Test fun untimedReminderWorksThroughZipAndUsesWindowsClock() {
        val (created, id) = Edits.create(data(), Draft("Отчёт", day = today + 3, reminders = listOf(4320)), t0)
        val restored = roundTrip(created)
        val entry = restored.byId.getValue(id)
        assertNull(entry.timeMinutes)
        assertEquals(listOf(4320), Draft.of(entry, today).reminders)
        val snapshots = restored.openSnapshots(today)
        fun at(hour: Int) = LocalDate.ofEpochDay(today).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
        val oldTime = DesktopReminders.untimedMinutes
        val oldEnabled = DesktopReminders.enabled
        try {
            DesktopReminders.switch(true)
            DesktopReminders.setUntimed(11 * 60)
            assertEquals(at(11), DesktopReminders.nextAt(restored, today, at(10), zone, 240))
            DesktopReminders.setUntimed(12 * 60)
            assertEquals(at(12), DesktopReminders.nextAt(restored, today, at(10), zone, 240))
            assertEquals(at(9), com.sonnik.pin.engine.Reminders.nextReminder(snapshots, at(8), zone, 240))
            val off = Edits.update(restored, id, Draft.of(entry, today).copy(reminders = emptyList()), today, t0 + 1000)
            assertTrue(roundTrip(off).byId.getValue(id).activeReminders.isEmpty())
        } finally {
            DesktopReminders.setUntimed(oldTime)
            DesktopReminders.switch(oldEnabled)
        }
    }

    @Test fun deletedGiftRejectsLateEdits() {
        val (first, owner) = Edits.savePerson(data(), null, "Аня", "FRIEND", "", null, emptyList(), today, t0)
        val gift = RecordEdits.GiftDraft("Книга", owner, null, "", "", com.sonnik.pin.engine.GiftStatus.IDEA)
        val (withGift, id) = Edits.saveGift(first, null, gift, t0 + 1)
        val removed = roundTrip(Edits.delete(withGift, id, t0 + 2))
        val failure = runCatching { Edits.saveGift(removed, id, gift.copy(title = "Шарф"), t0 + 3) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
    }

    @Test fun deletedOwnerIsNotReplacedByNamesake() {
        val (first, original) = Edits.savePerson(data(), null, "Аня", "FRIEND", "", null, emptyList(), today, t0)
        val (withTask, task) = Edits.create(first, Draft("Склад", "- [ ] Дрель [[Аня]]", day = today), t0)
        val removed = Edits.deletePerson(withTask, original, t0 + 1000)
        val (next, id) = Edits.savePerson(removed, null, "Аня", "FRIEND", "", null, emptyList(), today, t0 + 2000)
        val read = roundTrip(next)
        val other = read.people.single { it.id == id }
        assertTrue(Assignments.of(other, read.people, read.entries).isEmpty())
        assertEquals("- [ ] Дрель [[people/$original|Аня]]", read.byId.getValue(task).body)
    }

    @Test
    fun earlyBirthdaySurvivesZip() {
        val (original, _) = Edits.savePerson(data(), null, "Мила", "друг", "", RecordEdits.Birthday(11, 6, 1990), listOf(7, 1), today, t0)
        val id = original.entries.single().id
        val done = roundTrip(Edits.setDone(original, id, true, today, t0 + 2000))
        assertEquals(id, done.board(today).done.single().id)
        assertTrue(done.board(today).upcoming.isEmpty())
        assertEquals(today, done.journal.single().day)
        assertEquals(today + 2, done.dayItemsBetween(today, today + 2, today).single().day)
        assertEquals(today + 2, done.monthEvents(today, today + 2).single { it.birthday }.day)
        assertTrue(done.board(today + 2).today.isEmpty())
        assertEquals(today + 2, Edits.setDone(done, id, false, today, t0 + 4000).byId.getValue(id).dueDay)
    }
}
