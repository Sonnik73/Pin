package com.sonnik.pin.data

import com.sonnik.pin.engine.Comments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Общие правила правок (TaskEdits) — один тест на телефон и Windows (desktop берёт этот файл как есть).

class TaskEditsTest {
    /** Среда, 4 ноября 2026. */
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    /** Задача «Отчёт» с id «1» — как её создаёт редактор. */
    private fun task(rule: RepeatRule? = null, body: String = "", day: Long = today): EntryEntity =
        TaskEdits.create(TaskDraft("Отчёт", body, day, repeat = rule), t0, "1").entries.getValue("1")

    /** Последнее выполнение из журнала — как оно хранится на телефоне (id из базы). */
    private fun lastDone(day: Long, at: Long, rollovers: Int = 0, occurrenceDay: Long = day) = JournalEntity(
        id = 42, entryId = "1", event = JournalEvent.DONE, day = day, at = at, kind = EntryType.ONE_TIME.name,
        priority = Priority.NORMAL.level, rollovers = rollovers, occurrenceDay = occurrenceDay,
    )

    @Test fun moveCurrentOrShiftSeries() {
        val weekly = RepeatRule.Weekly(setOf(java.time.DayOfWeek.WEDNESDAY, java.time.DayOfWeek.FRIDAY))
        val old = task(weekly)
        val draft = TaskDraft.of(old, today).copy(moveReason = "Жду ответ", day = today + 1, title = "Новый отчёт", tags = listOf("дом"))
        val single = TaskEdits.update(old, draft.copy(dateEdit = DateEdit.OCCURRENCE), today, t0 + 1).entries.getValue("1")
        assertEquals(today + 1, single.dueDay)
        assertEquals(today, single.originalDay)
        assertEquals(old.repeatAnchor, single.repeatAnchor)
        assertEquals(weekly, single.rule)
        assertEquals("дом", single.tags)
        val moved = TaskEdits.update(old, draft.shiftedSeries(old), today, t0 + 1).entries.getValue("1")
        assertEquals(today + 1, moved.dueDay)
        assertEquals(today + 1, moved.repeatAnchor)
        assertEquals(RepeatRule.Weekly(setOf(java.time.DayOfWeek.THURSDAY, java.time.DayOfWeek.SATURDAY)), moved.rule)
        val undo = TaskEdits.beforeDateEdit(old, moved)
        assertEquals(old.dueDay, undo.dueDay)
        assertEquals(weekly, undo.rule)
        assertEquals("Новый отчёт", undo.title)
        assertEquals("дом", undo.tags)
    }

    @Test fun newScheduleIncludesTheSelectedDate() {
        val target = LocalDate.of(2028, 2, 29).toEpochDay()
        for (rule in listOf(RepeatRule.Monthly(4), RepeatRule.Monthly(null), RepeatRule.Yearly(11, 4), RepeatRule.EveryNDays(3))) {
            val old = task(rule)
            val draft = TaskDraft.of(old, today).copy(moveReason = "Жду ответ", day = target).shiftedSeries(old)
            val moved = TaskEdits.update(old, draft, today, t0 + 1).entries.getValue("1")
            assertEquals(target, moved.dueDay)
            assertEquals(target, moved.repeatAnchor)
            if (rule == RepeatRule.Monthly(null)) assertEquals(rule, moved.rule)
        }
    }

    @Test
    fun `создание — разовая на свой день, периодическая на первый повтор`() {
        val one = TaskEdits.create(
            TaskDraft(
                "  Отчёт  ", "- [x] сводка\n- [ ] выводы", today + 2, 18 * 60, Priority.HIGH, listOf("#Дом"), null,
                reminders = listOf(24 * 60, 120),
            ),
            t0, "a",
        ).entries.getValue("a")
        assertEquals(EntryType.ONE_TIME.name, one.type)
        assertEquals("Отчёт", one.title)
        assertEquals(today + 2, one.dueDay)
        assertEquals(today + 2, one.originalDay)
        assertEquals(Priority.HIGH.level, one.priority)
        assertEquals("дом", one.tags)
        // Напоминания — по возрастанию; первое — в поле для старых версий.
        assertEquals("120,1440", one.reminders)
        assertEquals(120, one.remindBefore)
        assertEquals(t0, one.createdAt)
        assertEquals(t0, one.updatedAt)
        assertEquals(TaskStatus.OPEN.name, one.status)

        // Среда → правило «по понедельникам»: первый повтор — в следующий понедельник, отсчёт — от дня создания.
        val weekly = TaskEdits.create(TaskDraft("Отчёт", day = today, repeat = RepeatRule.parse("weekly mon")), t0, "b").entries.getValue("b")
        assertEquals(EntryType.RECURRING.name, weekly.type)
        assertEquals(today + 5, weekly.dueDay)
        assertEquals(today + 5, weekly.originalDay)
        assertEquals(today, weekly.repeatAnchor)
        assertEquals("weekly mon", weekly.repeatRule)
    }

    @Test
    fun `ответственный — в создании, правке и черновике записи`() {
        val made = TaskEdits.create(TaskDraft("Отчёт", day = today, listId = "l1", personIds = listOf("a")), t0, "1").entries.getValue("1")
        assertEquals(listOf("a"), made.personIdList)
        assertEquals(listOf("a"), TaskDraft.of(made, today).personIds)
        assertEquals("l1", TaskDraft.of(made, today).listId)

        // Ответственного сняли — в записи его нет, список на месте; потом назначили другого.
        val cleared = TaskEdits.update(made, TaskDraft.of(made, today).copy(personIds = emptyList()), today, t0 + 1).entries.getValue("1")
        assertNull(cleared.personId)
        assertNull(cleared.personIds)
        assertEquals("l1", cleared.listId)
        assertEquals(t0 + 1, cleared.updatedAt)
        assertEquals("b", TaskEdits.update(cleared, TaskDraft.of(cleared, today).copy(personIds = listOf("b")), today, t0 + 2).entries.getValue("1").personId)
    }

    @Test
    fun `несколько ответственных — один лежит в прежнем поле, двое и больше списком`() {
        // Один — как в версиях до 1.08: файл и запись не меняются.
        val one = TaskEdits.create(TaskDraft("Отчёт", day = today, personIds = listOf("a")), t0, "1").entries.getValue("1")
        assertEquals("a", one.personId)
        assertNull(one.personIds)

        // Двое — в том порядке, как выбрали; повторы и пробелы не считаются.
        val two = TaskEdits.update(one, TaskDraft.of(one, today).copy(personIds = listOf(" b ", "a", "b")), today, t0 + 1).entries.getValue("1")
        assertNull(two.personId)
        assertEquals("b,a", two.personIds)
        assertEquals(listOf("b", "a"), two.personIdList)
        assertEquals(listOf("b", "a"), TaskDraft.of(two, today).personIds)

        // Остался один — снова в прежнем поле, списка нет.
        val again = TaskEdits.update(two, TaskDraft.of(two, today).copy(personIds = listOf("a")), today, t0 + 2).entries.getValue("1")
        assertEquals("a", again.personId)
        assertNull(again.personIds)
    }

    @Test
    fun `правка — смена дня или правила это новый план`() {
        val old = task().copy(rollovers = 2)
        val samePlan = TaskEdits.update(old, TaskDraft("Отчёт за неделю", day = today), today, t0 + 1).entries.getValue("1")
        assertEquals("Отчёт за неделю", samePlan.title)
        assertEquals(today, samePlan.originalDay)
        assertEquals(2, samePlan.rollovers)
        assertEquals(t0 + 1, samePlan.updatedAt)

        val moved = TaskEdits.update(old, TaskDraft("Отчёт", moveReason = "Жду ответ", day = today + 7), today, t0 + 1).entries.getValue("1")
        assertEquals(today + 7, moved.dueDay)
        assertEquals(today + 7, moved.originalDay)
        assertEquals(0, moved.rollovers)

        // Выполненной разовой задаче задали повтор — она открыта, иначе «выполнена» осталась бы навсегда.
        val recurring = TaskEdits.update(old.copy(status = TaskStatus.DONE.name), TaskDraft("Отчёт", day = today, repeat = RepeatRule.Daily), today, t0 + 1)
            .entries.getValue("1")
        assertEquals(EntryType.RECURRING.name, recurring.type)
        assertEquals(TaskStatus.OPEN.name, recurring.status)
        assertEquals("daily", recurring.repeatRule)

        // Периодическая стала разовой — «выполнено» остаётся выполненным.
        val againOne = TaskEdits.update(recurring.copy(status = TaskStatus.DONE.name), TaskDraft("Отчёт", day = today), today, t0 + 2).entries.getValue("1")
        assertEquals(EntryType.ONE_TIME.name, againOne.type)
        assertNull(againOne.repeatRule)
        assertNull(againOne.repeatAnchor)
        assertEquals(TaskStatus.DONE.name, againOne.status)
    }

    @Test
    fun `задача без дня — черновик открывается на сегодня и правка ставит её на этот день`() {
        val undated = task().copy(dueDay = null, originalDay = null)
        // Дня в записи нет — его черновику даёт редактор («сегодня»).
        val draft = TaskDraft.of(undated, today)
        assertEquals(today, draft.day)
        assertEquals("Отчёт", draft.title)

        val saved = TaskEdits.update(undated, draft, today, t0 + 1).entries.getValue("1")
        assertEquals(today, saved.dueDay)
        assertEquals(today, saved.originalDay)
        assertEquals(0, saved.rollovers)

        // У периодической в поле — день отсчёта, а не сегодняшний повтор.
        val daily = task(RepeatRule.Daily, day = today - 3)
        val rolled = daily.copy(dueDay = today, originalDay = today, rollovers = 3)
        assertEquals(today - 3, TaskDraft.of(rolled, today).day)
    }

    @Test
    fun `смена правила повтора без смены дня — новый план с сегодняшнего дня`() {
        // «Каждый день» с 20 октября; в поле правки стоит тот день, сегодня — 4 ноября.
        val daily = task(RepeatRule.Daily, day = today - 15)
        val weekly = TaskEdits.update(daily, TaskDraft.of(daily, today).copy(repeat = RepeatRule.parse("weekly mon")), today, t0 + 1).entries.getValue("1")
        assertEquals("weekly mon", weekly.repeatRule)
        assertEquals(today, weekly.repeatAnchor)
        // Среда 4 ноября — ближайший понедельник 9 ноября.
        assertEquals(today + 5, weekly.dueDay)
        assertEquals(today + 5, weekly.originalDay)
        assertEquals(0, weekly.rollovers)

        // Повтор сняли — разовая задача на сегодня, а не на день отсчёта.
        val one = TaskEdits.update(daily, TaskDraft.of(daily, today).copy(repeat = null), today, t0 + 2).entries.getValue("1")
        assertEquals(EntryType.ONE_TIME.name, one.type)
        assertNull(one.repeatRule)
        assertNull(one.repeatAnchor)
        assertEquals(today, one.dueDay)
        assertEquals(today, one.originalDay)

        // А день в поле сменили — новый план с выбранного дня.
        val moved = TaskEdits.update(daily, TaskDraft.of(daily, today).copy(repeat = RepeatRule.parse("weekly mon"), moveReason = "Жду ответ", day = today + 10), today, t0 + 3).entries.getValue("1")
        assertEquals(today + 10, moved.repeatAnchor)
        assertEquals(today + 12, moved.dueDay)

        // Разовой задаче задали повтор — серия идёт с её дня, как и раньше.
        val withRepeat = TaskEdits.update(task(), TaskDraft.of(task(), today).copy(repeat = RepeatRule.parse("weekly mon")), today, t0 + 4).entries.getValue("1")
        assertEquals(today, withRepeat.repeatAnchor)
        assertEquals(today + 5, withRepeat.dueDay)
    }

    @Test
    fun `план и задача из плана — всегда открытые`() {
        // Задачу, закрытую как «не получилось», унесли в планы: план открытый.
        val closed = TaskEdits.fail(task(), today, t0 + 1)!!.entries.getValue("1")
        assertEquals(TaskStatus.FAILED.name, closed.status)
        val plan = TaskEdits.moveToPlans(closed, t0 + 2).entries.getValue("1")
        assertEquals(EntryType.PLAN.name, plan.type)
        assertEquals(TaskStatus.OPEN.name, plan.status)

        // План с закрытым состоянием (так делали версии до 1.10) задачей становится открытой.
        val again = TaskEdits.planToTask(plan.copy(status = TaskStatus.FAILED.name), today + 2, null, t0 + 3).entries.getValue("1")
        assertEquals(EntryType.ONE_TIME.name, again.type)
        assertEquals(TaskStatus.OPEN.name, again.status)
        assertEquals(today + 2, again.dueDay)
    }

    @Test
    fun `удаление — пометкой, запись и id остаются`() {
        val gone = TaskEdits.delete(task(), t0 + 1).entries.getValue("1")
        assertTrue(gone.deleted)
        assertEquals("Отчёт", gone.title)
        assertEquals(t0 + 1, gone.updatedAt)
    }

    @Test
    fun `выполнение — событие журнала с днем повтора и пунктами списка`() {
        val old = task(body = "- [x] сводка\n- [ ] выводы", day = today - 1).copy(dueDay = today, rollovers = 1)
        val c = TaskEdits.setDone(old, true, today, t0 + 1, null)!!
        val done = c.entries.getValue("1")
        assertEquals(TaskStatus.DONE.name, done.status)
        assertEquals(t0 + 1, done.completedAt)
        assertEquals(today, done.completedDay)
        assertTrue(c.removed.isEmpty())

        val e = c.added.single()
        assertEquals(JournalEvent.DONE, e.event)
        assertEquals("1", e.entryId)
        assertEquals(today, e.day)
        assertEquals(t0 + 1, e.at)
        assertEquals(EntryType.ONE_TIME.name, e.kind)
        assertEquals(1, e.rollovers)
        assertEquals(today - 1, e.occurrenceDay)
        // Выполнена на день позже исходного — с опозданием.
        assertFalse(e.onTime)
        assertEquals(1, e.itemsDone)
        assertEquals(2, e.itemsTotal)

        val onTime = TaskEdits.setDone(task(), true, today, t0, null)!!.added.single()
        assertTrue(onTime.onTime)
        assertNull(onTime.itemsDone)
        assertNull(onTime.itemsTotal)
    }

    @Test
    fun `выполнение периодической закрывает повтор и ставит следующий с чистым списком`() {
        val c = TaskEdits.setDone(task(RepeatRule.Daily, "- [x] сводка\n- [ ] выводы"), true, today, t0, null)!!
        val next = c.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, next.status)
        assertEquals(today + 1, next.originalDay)
        assertEquals(today + 1, next.dueDay)
        assertEquals(0, next.rollovers)
        assertEquals("- [ ] сводка\n- [ ] выводы", next.body)
        assertEquals("- [x] сводка\n- [ ] выводы", next.completedBody)
        assertEquals(today, next.completedDay)
        assertEquals(c.added.single().occurrenceDay, today)
    }

    @Test
    fun `снятие отметки с периодической возвращает выполненный повтор и пишет надгробие`() {
        val next = TaskEdits.setDone(task(RepeatRule.Daily, "- [x] сводка\n- [ ] выводы"), true, today, t0, null)!!.entries.getValue("1")
        val last = lastDone(today, t0).copy(rollovers = 2, occurrenceDay = today - 1)
        val c = TaskEdits.setDone(next, false, today, t0 + 10, last)!!
        val back = c.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, back.status)
        assertEquals(today - 1, back.originalDay)
        assertEquals(today + 1, back.dueDay)
        assertEquals(2, back.rollovers)
        // С отметки запись не правили — возвращаются галочки выполненного повтора.
        assertEquals("- [x] сводка\n- [ ] выводы", back.body)
        assertNull(back.completedBody)
        assertNull(back.completedAt)
        assertNull(back.completedDay)
        assertEquals(t0 + 10, back.updatedAt)
        assertEquals(listOf(last), c.removed)
        val tomb = c.added.single()
        assertEquals(JournalEvent.removed(JournalEvent.DONE), tomb.event)
        assertFalse(tomb.onTime)
        assertEquals(0L, tomb.id)
        assertEquals(today, tomb.day)
        assertEquals(t0, tomb.at)

        // А после правки описания — не затираем работу над следующим повтором.
        val edited = next.copy(updatedAt = t0 + 5, body = "- [x] новое")
        assertEquals("- [x] новое", TaskEdits.setDone(edited, false, today, t0 + 10, last)!!.entries.getValue("1").body)
    }

    @Test
    fun `снятие отметки с разовой открывает её и снимает выполнение из журнала`() {
        val done = TaskEdits.setDone(task(), true, today, t0, null)!!.entries.getValue("1")
        val last = lastDone(today, t0)
        val c = TaskEdits.setDone(done, false, today, t0 + 5, last)!!
        val back = c.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, back.status)
        assertNull(back.completedAt)
        assertNull(back.completedDay)
        assertEquals(t0 + 5, back.updatedAt)
        assertEquals(listOf(last), c.removed)
        assertEquals(JournalEvent.removed(JournalEvent.DONE), c.added.single().event)

        // Выполнения в журнале нет — просто открыть.
        val noLast = TaskEdits.setDone(done, false, today, t0 + 5, null)!!
        assertEquals(TaskStatus.OPEN.name, noLast.entries.getValue("1").status)
        assertTrue(noLast.removed.isEmpty())
        assertTrue(noLast.added.isEmpty())
    }

    @Test
    fun `отметить можно только открытое`() {
        val done = TaskEdits.setDone(task(), true, today, t0, null)!!.entries.getValue("1")
        assertNull(TaskEdits.setDone(task(), false, today, t0, null))
        assertNull(TaskEdits.setDone(done, true, today, t0, null))
        // Выполненный повтор периодической возвращается только по журналу.
        val next = TaskEdits.setDone(task(RepeatRule.Daily), true, today, t0, null)!!.entries.getValue("1")
        assertNull(TaskEdits.setDone(next, false, today, t0, null))
    }

    @Test
    fun `сохранение без изменений — пустое изменение, время записи не двигается`() {
        val old = task(body = "- [ ] сводка").copy(rollovers = 2, snoozeUntil = t0 + 100)
        // «Отложить» снималось любым сохранением — так и осталось; больше ничего не меняется.
        val snoozed = TaskEdits.update(old, TaskDraft.of(old, today), today, t0 + 60_000)
        assertEquals(old.copy(snoozeUntil = null), snoozed.entries.getValue("1"))
        assertTrue(snoozed.added.isEmpty())
        assertTrue(snoozed.removed.isEmpty())
        // Нечего снимать — пустое изменение: иначе на другом устройстве «позднее побеждает» отбросило бы настоящую правку,
        // которую оно ещё не прочитало.
        val plain = old.copy(snoozeUntil = null)
        assertTrue(TaskEdits.update(plain, TaskDraft.of(plain, today), today, t0 + 60_000).isEmpty)
        // Регистр тегов и лишние пробелы в поле — те же теги.
        val tagged = task().copy(tags = "дом,работа")
        assertTrue(TaskEdits.update(tagged, TaskDraft.of(tagged, today).copy(tags = listOf(" Дом ", "работа")), today, t0 + 60_000).isEmpty)
        // А настоящая правка — как прежде.
        assertEquals(t0 + 60_000, TaskEdits.update(plain, TaskDraft.of(plain, today).copy(title = "Отчёт за год"), today, t0 + 60_000).entries.getValue("1").updatedAt)
    }

    @Test
    fun `повтор на закрытой задаче — серия после закрытого дня`() {
        val done = TaskEdits.setDone(task(), true, today, t0, null)!!.entries.getValue("1")
        // Выполнена сегодня: первый повтор — завтра. Повтор на сегодня закрылся бы пропуском в день, когда задача сделана.
        val daily = TaskEdits.update(done, TaskDraft.of(done, today).copy(repeat = RepeatRule.Daily), today, t0 + 1).entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, daily.status)
        assertEquals(today + 1, daily.originalDay)
        assertEquals(today + 1, daily.dueDay)
        assertEquals(today, daily.repeatAnchor)

        // Закрыта как «не получилось» сегодня — так же.
        val failed = TaskEdits.fail(task(), today, t0)!!.entries.getValue("1")
        assertEquals(today + 1, TaskEdits.update(failed, TaskDraft.of(failed, today).copy(repeat = RepeatRule.Daily), today, t0 + 1).entries.getValue("1").dueDay)

        // Выполнена неделю назад: первый повтор — не раньше сегодня, без пропусков за прошлое (среда → понедельник 9 ноября).
        val stale = done.copy(dueDay = today - 8, completedDay = today - 7)
        val weekly = TaskEdits.update(stale, TaskDraft.of(stale, today).copy(repeat = RepeatRule.parse("weekly mon")), today, t0 + 1).entries.getValue("1")
        assertEquals(today + 5, weekly.originalDay)
        assertEquals(TaskStatus.OPEN.name, weekly.status)
    }

    @Test
    fun `двойное «Выполнено» и «снять» в одну секунду — не вторая отметка`() {
        val weekly = task(RepeatRule.Weekly(setOf(java.time.DayOfWeek.WEDNESDAY))).copy(dueDay = today, originalDay = today)
        // Первое нажатие закрыло сегодняшний повтор и поставило следующий.
        val last = lastDone(today, t0, occurrenceDay = today)
        val next = TaskEdits.setDone(weekly, true, today, t0, null)!!.entries.getValue("1")
        assertEquals(today + 7, next.dueDay)
        // Второе нажатие через полсекунды по тому же месту экрана — не закрывает и следующий повтор.
        assertNull(TaskEdits.setDone(next, true, today, t0 + 500, last))
        assertTrue(TaskEdits.isDoubleDone(last, t0 + TaskEdits.DONE_REPEAT_GUARD_MS))
        // Следующее выполнение по правилу (после снятия и нового выполнения) — через минуты, не сразу.
        assertFalse(TaskEdits.isDoubleDone(last, t0 + TaskEdits.DONE_REPEAT_GUARD_MS + 1))
        assertFalse(TaskEdits.isDoubleDone(last.copy(event = JournalEvent.removed(JournalEvent.DONE)), t0 + 100))
        assertFalse(TaskEdits.isDoubleDone(null, t0 + 100))
    }

    @Test
    fun `праздник не выполняется, поздравление доступно в свой день и защищено при несовпадении дат`() {
        val holiday = task(RepeatRule.Yearly(11, 4)).copy(type = EntryType.HOLIDAY.name, dueDay = today, originalDay = today)
        assertNull(TaskEdits.setDone(holiday, true, today, t0, null))
        val birthday = task(RepeatRule.Yearly(11, 4)).copy(type = EntryType.BIRTHDAY.name, dueDay = today + 2, originalDay = today + 2)
        // Срок 6 ноября расходится с правилом «4 ноября». Досрочно закрывать такой повтор нельзя.
        assertNull(TaskEdits.setDone(birthday, true, today, t0, null))
        // В свой день — отмечается, следующий — через год.
        val onDay = TaskEdits.setDone(birthday, true, today + 2, t0, null)!!
        assertEquals(TaskStatus.OPEN.name, onDay.entries.getValue("1").status)
        assertEquals(LocalDate.of(2027, 11, 4).toEpochDay(), onDay.entries.getValue("1").dueDay)
    }

    @Test
    fun `снять отметку у задачи прошедшего дня — она возвращается на сегодня`() {
        val done = TaskEdits.setDone(task(day = today - 40), true, today - 39, t0, null)!!.entries.getValue("1")
        val last = lastDone(today - 39, t0, occurrenceDay = today - 40)
        val back = TaskEdits.setDone(done, false, today, t0 + 1_000, last)!!
        // Оставь её на том дне — ночной перенос досчитал бы сорок переносов задним числом.
        assertEquals(today, back.entries.getValue("1").dueDay)
        assertEquals(today - 40, back.entries.getValue("1").originalDay)
        assertEquals(TaskStatus.OPEN.name, back.entries.getValue("1").status)
        assertEquals(listOf(last), back.removed)
        // Ещё свой день — остаётся на нём.
        val recent = TaskEdits.setDone(task(day = today), true, today, t0, null)!!.entries.getValue("1")
        assertEquals(today, TaskEdits.setDone(recent, false, today, t0 + 1, lastDone(today, t0))!!.entries.getValue("1").dueDay)
    }

    @Test
    fun `план дню не подлежит — «на завтра» из планов ничего не меняет`() {
        val plan = TaskEdits.moveToPlans(task(), t0 + 1).entries.getValue("1")
        val c = TaskEdits.reschedule(plan, today + 1, t0 + 2)
        assertTrue(c.isEmpty)
        // Ничего не подвинулось — у плана нет даты.
        assertEquals(0, c.entries.size)
    }

    @Test
    fun `снятая отметка периодической открывает её даже если она застряла выполненной`() {
        // До 0.98 выполненной разовой задаче можно было задать повтор — «выполнена» оставалась у неё навсегда.
        val stuck = task(RepeatRule.Daily).copy(status = TaskStatus.DONE.name, completedAt = t0, completedDay = today)
        val back = TaskEdits.setDone(stuck, false, today, t0 + 1, lastDone(today, t0))!!.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, back.status)
        assertNull(back.completedDay)
        assertNull(back.completedAt)
    }

    @Test
    fun `перенос на день — новый план у разовой, тот же повтор у периодической`() {
        val one = TaskEdits.reschedule(task().copy(rollovers = 3), today + 2, t0 + 1, reason = "Жду ответ").entries.getValue("1")
        assertEquals(today + 2, one.dueDay)
        assertEquals(today + 2, one.originalDay)
        assertEquals(0, one.rollovers)
        val recurring = TaskEdits.reschedule(task(RepeatRule.Daily), today + 2, t0 + 1, reason = "Жду ответ").entries.getValue("1")
        assertEquals(today + 2, recurring.dueDay)
        assertEquals(today, recurring.originalDay)
    }

    @Test
    fun `в планах — без даты времени и повтора`() {
        val plan = TaskEdits.moveToPlans(task(RepeatRule.Daily).copy(rollovers = 2), t0 + 1).entries.getValue("1")
        assertEquals(EntryType.PLAN.name, plan.type)
        assertNull(plan.dueDay)
        assertNull(plan.originalDay)
        assertNull(plan.timeMinutes)
        assertNull(plan.repeatRule)
        assertNull(plan.repeatAnchor)
        assertEquals(0, plan.rollovers)
        assertEquals("someday", plan.planScope)
        assertEquals("Отчёт", plan.title)
    }

    @Test
    fun `пропуск повтора — событие пропуска и следующий повтор`() {
        val late = task(RepeatRule.Daily, day = today - 3).copy(dueDay = today - 3, rollovers = 2)
        val c = TaskEdits.skipOccurrence(late, today, t0)!!
        val next = c.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, next.status)
        assertEquals(today, next.originalDay)
        assertEquals(today, next.dueDay)
        assertEquals(0, next.rollovers)
        assertEquals(t0, next.updatedAt)
        val e = c.added.single()
        assertEquals(JournalEvent.MISSED, e.event)
        assertEquals(today - 3, e.day)
        assertEquals(today - 3, e.occurrenceDay)
        assertEquals(2, e.rollovers)
        assertEquals(t0, e.at)
        assertNull(TaskEdits.skipOccurrence(task(), today, t0))
    }

    @Test
    fun `описание важность и список — поля записи и время изменения`() {
        assertNull(TaskEdits.setBody(task(body = "старое"), "старое", t0 + 1))
        val body = TaskEdits.setBody(task(body = "старое"), "новое", t0 + 1)!!.entries.getValue("1")
        assertEquals("новое", body.body)
        assertEquals(t0 + 1, body.updatedAt)

        assertEquals(Priority.HIGH.level, TaskEdits.setPriority(task(), Priority.HIGH, t0 + 2).entries.getValue("1").priority)
        assertEquals("l1", TaskEdits.setList(task(), "l1", t0 + 3).entries.getValue("1").listId)
        assertNull(TaskEdits.setList(task().copy(listId = "l1"), null, t0 + 4).entries.getValue("1").listId)
    }

    @Test
    fun `отмеченный подпункт получает момент отметки — из строки задачи и из редактора`() {
        val body = "- [ ] Молоко\n- [x] Хлеб\n- [ ] Сыр [[Аня]]"
        val stamp = " ✅ " + MdDoc.formatInstant(t0 + 1)
        // Отметка прямо в строке задачи: экран перевернул галочку, момент записало правило.
        val fromList = TaskEdits.setBody(task(body = body), Markdown.toggleTask(body, 0), t0 + 1)!!.entries.getValue("1")
        assertEquals("- [x] Молоко$stamp\n- [x] Хлеб\n- [ ] Сыр [[Аня]]", fromList.body)
        assertEquals(t0 + 1, fromList.updatedAt)
        // Отмеченный прежде (старой версией) момента не получает; правка соседней строки своего не снимает.
        val edited = TaskEdits.setBody(fromList, fromList.body.replace("Хлеб", "Батон"), t0 + 2)!!.entries.getValue("1")
        assertEquals("- [x] Молоко$stamp\n- [x] Батон\n- [ ] Сыр [[Аня]]", edited.body)
        // Редактор: галочку поставили в предпросмотре — время отметки равно времени сохранения.
        val old = task(body = body)
        val saved = TaskEdits.update(old, TaskDraft.of(old, today).copy(body = Markdown.toggleTask(body, 2)), today, t0 + 3).entries.getValue("1")
        assertEquals("- [ ] Молоко\n- [x] Хлеб\n- [x] Сыр [[Аня]] ✅ " + MdDoc.formatInstant(t0 + 3), saved.body)
        // Сняли галочку — момент ушёл вместе с ней; отметили снова — новый момент.
        val cleared = TaskEdits.setBody(fromList, Markdown.toggleTask(fromList.body, 0), t0 + 4)!!.entries.getValue("1")
        assertEquals("- [ ] Молоко\n- [x] Хлеб\n- [ ] Сыр [[Аня]]", cleared.body)
        assertEquals(t0 + 4, cleared.updatedAt)
        assertEquals("- [x] Молоко ✅ " + MdDoc.formatInstant(t0 + 5) + "\n- [x] Хлеб\n- [ ] Сыр [[Аня]]", TaskEdits.setBody(cleared, Markdown.toggleTask(cleared.body, 0), t0 + 5)!!.entries.getValue("1").body)
    }

    @Test
    fun `выполненный повтор помнит моменты подпунктов, следующий начинается без них`() {
        val body = "- [ ] сводка\n- [ ] выводы"
        val checked = TaskEdits.setBody(task(RepeatRule.Daily, body), Markdown.toggleTask(body, 0), t0)!!.entries.getValue("1")
        val marked = "- [x] сводка ✅ " + MdDoc.formatInstant(t0) + "\n- [ ] выводы"
        assertEquals(marked, checked.body)
        val next = TaskEdits.setDone(checked, true, today, t0 + 60_000, null)!!.entries.getValue("1")
        assertEquals(body, next.body)
        assertEquals(marked, next.completedBody)
        // Снятие отметки возвращает галочки вместе с их моментами.
        val last = lastDone(today, t0 + 60_000)
        assertEquals(marked, TaskEdits.setDone(next, false, today, t0 + 120_000, last)!!.entries.getValue("1").body)
    }

    @Test
    fun `момент выполнения карточки — у периодической только у закрытого сегодня повтора`() {
        val done = TaskEdits.setDone(task(), true, today, t0, null)!!.entries.getValue("1")
        assertEquals(t0, done.completedMoment(done.toSnapshot()!!))
        val daily = TaskEdits.setDone(task(RepeatRule.Daily), true, today, t0, null)!!.entries.getValue("1")
        val closed = daily.toSnapshot()!!.copy(status = TaskStatus.DONE, currentDay = today, originalDay = today)
        assertEquals(t0, daily.completedMoment(closed))
        // Повтор прошедшего дня: у записи момент последнего выполнения — не его; открытая запись — не выполнена.
        assertNull(daily.completedMoment(closed.copy(currentDay = today - 1, originalDay = today - 1)))
        assertNull(daily.completedMoment(daily.toSnapshot()!!))
        // Момент не сохранился (отметка старой версии) — только день, как прежде.
        assertNull(done.copy(completedAt = null).completedMoment(done.toSnapshot()!!))
    }

    @Test
    fun `план становится задачей на день — запись та же`() {
        val plan = TaskEdits.moveToPlans(task(), t0 + 1).entries.getValue("1")
        val task = TaskEdits.planToTask(plan, today + 3, 9 * 60, t0 + 2).entries.getValue("1")
        assertEquals(EntryType.ONE_TIME.name, task.type)
        assertEquals(today + 3, task.dueDay)
        assertEquals(today + 3, task.originalDay)
        assertEquals(9 * 60, task.timeMinutes)
        assertNull(task.planScope)
        assertEquals(t0 + 2, task.updatedAt)
        assertNull(TaskEdits.planToTask(plan, today, null, t0 + 2)!!.entries.getValue("1").timeMinutes)
    }

    @Test
    fun `черновик открывается теми же полями что сохранили`() {
        val draft = TaskDraft("Отчёт", "текст", today, 18 * 60, Priority.HIGH, listOf("дом"), RepeatRule.parse("weekly mon"), remindBefore = 120, listId = "l1", reminders = listOf(120))
        val saved = TaskEdits.create(draft, t0, "1").entries.getValue("1")
        assertEquals(draft, TaskDraft.of(saved, today))
    }

    @Test
    fun `быстрое добавление — задача, а «@дом» кладёт в похожий список или в новый`() {
        var n = 0
        val newId = { "n${++n}" }
        val home = ListEntity("l1", "Дом", ListColor.RED.name, 0, createdAt = t0, updatedAt = t0)

        // Список находится по имени без регистра — новый не создаётся.
        val (found, id) = TaskEdits.quickAdd(listOf(home), QuickDraft("Купить хлеб @дом", today + 1, 18 * 60, Priority.HIGH, listOf("продукты"), list = "дом", recognized = listOf("завтра")), "", t0, newId)
        assertEquals("n1", id)
        assertEquals("l1", found.entries.getValue(id).listId)
        assertEquals("Купить хлеб @дом", found.entries.getValue(id).title)
        assertEquals(today + 1, found.entries.getValue(id).dueDay)
        assertEquals(18 * 60, found.entries.getValue(id).timeMinutes)
        assertEquals(Priority.HIGH.level, found.entries.getValue(id).priority)
        assertEquals("продукты", found.entries.getValue(id).tags)
        assertTrue(found.lists.isEmpty())
        assertEquals(1, n)

        // Незнакомое имя — новый список в конце порядка.
        val (created, second) = TaskEdits.quickAdd(listOf(home), QuickDraft("Позвонить", today, list = "работа"), "заметка", t0 + 1, newId)
        assertEquals("n3", second)
        assertEquals("n2", created.lists.getValue("n2").id)
        assertEquals("Работа", created.lists.getValue("n2").name)
        assertEquals(1, created.lists.getValue("n2").sortOrder)
        assertEquals("n2", created.entries.getValue(second).listId)
        assertEquals("заметка", created.entries.getValue(second).body)

        // Без списка — только задача, без описания — пустое.
        val (plain, third) = TaskEdits.quickAdd(listOf(home), QuickDraft("Просто", today), "", t0 + 2, newId)
        assertEquals("n4", third)
        assertTrue(plain.lists.isEmpty())
        assertNull(plain.entries.getValue(third).listId)
    }

    @Test
    fun `не получилось — разовая закрывается на своём дне, периодическая закрывает только повтор`() {
        // Разовая висела со вчера: закрывается «Не выполнено» — остаётся на своём дне, с описанием и списком.
        val one = task(body = "- [x] начато", day = today - 1).copy(dueDay = today, rollovers = 1)
        val c = TaskEdits.fail(one, today, t0 + 1)!!
        val closedTask = c.entries.getValue("1")
        assertEquals(TaskStatus.FAILED.name, closedTask.status)
        assertEquals(today, closedTask.dueDay)
        assertEquals(today - 1, closedTask.originalDay)
        assertEquals(1, closedTask.rollovers)
        assertEquals("- [x] начато", closedTask.body)
        assertEquals(t0 + 1, closedTask.updatedAt)
        val e = c.added.single()
        assertEquals(JournalEvent.FAILED, e.event)
        assertEquals(today, e.day)
        assertEquals(today - 1, e.occurrenceDay)
        assertEquals(1, e.rollovers)
        assertEquals(EntryType.ONE_TIME.name, e.kind)
        assertTrue(c.removed.isEmpty())

        // Периодическая: вчерашний повтор закрыт словом «не получилось», следующий — по правилу, с чистым списком.
        val late = task(RepeatRule.Daily, "- [x] начато\n- [ ] остальное", day = today - 1).copy(dueDay = today - 1)
        val r = TaskEdits.fail(late, today, t0 + 2)!!
        val next = r.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, next.status)
        assertEquals(today, next.originalDay)
        assertEquals(today, next.dueDay)
        assertEquals("- [ ] начато\n- [ ] остальное", next.body)
        val closed = r.added.single()
        assertEquals(JournalEvent.FAILED, closed.event)
        assertEquals(today - 1, closed.day)
        assertEquals(today - 1, closed.occurrenceDay)
        assertEquals(EntryType.RECURRING.name, closed.kind)

        // Еженедельная (по средам): не получилось в пятницу — следующий в следующую среду, как было запланировано.
        val weekly = TaskEdits.fail(task(RepeatRule.parse("weekly wed"), day = today).copy(dueDay = today), today + 2, t0 + 2)!!
        assertEquals(today + 7, weekly.entries.getValue("1").dueDay)
        assertEquals(today, weekly.added.single().occurrenceDay)

        // Нечего закрывать: будущая, выполненная, уже закрытая, без даты.
        assertNull(TaskEdits.fail(task(day = today + 3), today, t0))
        assertNull(TaskEdits.fail(TaskEdits.setDone(task(), true, today, t0, null)!!.entries.getValue("1"), today, t0))
        assertNull(TaskEdits.fail(closedTask, today, t0))
        assertNull(TaskEdits.fail(task().copy(dueDay = null), today, t0))
    }

    @Test
    fun `закрытую как «не получилось» можно вернуть — сразу без следа, позже новым планом`() {
        val one = task(body = "- [x] начато", day = today - 1).copy(dueDay = today, rollovers = 1)
        val closed = TaskEdits.fail(one, today, t0 + 1)!!.entries.getValue("1")
        val failed = cFailed(today, t0 + 1, rollovers = 1, occurrenceDay = today - 1)

        // Сразу после нажатия: задача как была — открытая на своём дне, запись «не получилось» снята.
        val undone = TaskEdits.unfail(closed, failed, t0 + 2)!!
        assertEquals(one.copy(updatedAt = t0 + 2), undone.entries.getValue("1"))
        assertEquals(listOf(failed), undone.removed)
        assertEquals(JournalEvent.removed(JournalEvent.FAILED), undone.added.single().event)
        // Не была закрыта — нечего снимать.
        assertNull(TaskEdits.unfail(one, failed, t0 + 2))
        // Записи в журнале нет — просто открыть.
        assertTrue(TaskEdits.unfail(closed, null, t0 + 2)!!.added.isEmpty())

        // В тот же день из «Все записи»: возвращается на свой день, запись остаётся.
        val sameDay = TaskEdits.setDone(closed, false, today, t0 + 3, null)!!
        assertEquals(closed.copy(status = TaskStatus.OPEN.name, updatedAt = t0 + 3), sameDay.entries.getValue("1"))
        assertTrue(sameDay.added.isEmpty())
        assertTrue(sameDay.removed.isEmpty())

        // Позже: новый план на сегодня — прошедшие ночи не становятся переносами, запись «не получилось» остаётся.
        val later = TaskEdits.setDone(closed, false, today + 3, t0 + 4, null)!!
        val back = later.entries.getValue("1")
        assertEquals(TaskStatus.OPEN.name, back.status)
        assertEquals(today + 3, back.dueDay)
        assertEquals(today + 3, back.originalDay)
        assertEquals(0, back.rollovers)
        assertEquals("- [x] начато", back.body)
        assertTrue(later.added.isEmpty())
        assertTrue(later.removed.isEmpty())

        // А можно отметить выполненной: с опозданием, запись «не получилось» остаётся.
        val done = TaskEdits.setDone(closed, true, today + 3, t0 + 5, null)!!
        assertEquals(TaskStatus.DONE.name, done.entries.getValue("1").status)
        assertFalse(done.added.single().onTime)

        // Смена дня в редакторе открывает; правка названия — нет.
        val draft = TaskDraft.of(closed, today)
        assertEquals(TaskStatus.OPEN.name, TaskEdits.update(closed, draft.copy(moveReason = "Жду ответ", day = today + 5), today, t0 + 6).entries.getValue("1").status)
        assertEquals(today + 5, TaskEdits.update(closed, draft.copy(moveReason = "Жду ответ", day = today + 5), today, t0 + 6).entries.getValue("1").dueDay)
        val edited = TaskEdits.update(closed, draft.copy(title = "Отчёт за квартал"), today, t0 + 6).entries.getValue("1")
        assertEquals(TaskStatus.FAILED.name, edited.status)
        assertEquals("Отчёт за квартал", edited.title)
    }

    /** Комментарии (1.20): добавляются в конец, удаляется заданный; момент — секунды, как в файле. */
    @Test
    fun `комментарий добавляется в конец и удаляется — время правки двигается`() {
        val task = task(body = "- [ ] собрать логи\n- [ ] сводка")
        // Пустой текст — правило ничего не пишет.
        assertNull(TaskEdits.addComment(task, "   ", now = t0 + 1_000))
        val first = TaskEdits.addComment(task, " позвонил ", now = t0 + 1_000)!!.entries.getValue("1")
        assertEquals(listOf(TaskComment(t0 + 1_000, "позвонил", null)), first.commentList)
        assertEquals(t0 + 1_000, first.updatedAt)
        // К пункту — по его тексту без галочки и разметки ([Markdown.itemText]).
        val second = TaskEdits.addComment(first, "логи готовы", Markdown.itemText(first.body, 0), t0 + 2_000)!!.entries.getValue("1")
        assertEquals(listOf(TaskComment(t0 + 1_000, "позвонил", null), TaskComment(t0 + 2_000, "логи готовы", "собрать логи")), second.commentList)
        // Для поиска — слова комментариев и названия пунктов.
        assertEquals("позвонил логи готовы собрать логи", second.commentsText())
        // Момент — секунды: доли секунды отбрасываются.
        assertEquals(t0 + 3_000, TaskEdits.addComment(task, "x", now = t0 + 3_999)!!.entries.getValue("1").commentList.single().at)
        // Удаление: такого комментария нет — правило отказает; последний — поле пустеет.
        val whole = TaskComment(t0 + 1_000, "позвонил", null)
        val item = TaskComment(t0 + 2_000, "логи готовы", "собрать логи")
        assertNull(TaskEdits.deleteComment(second, whole.copy(text = "нет такого"), t0 + 4_000))
        val gone = TaskEdits.deleteComment(second, whole, t0 + 4_000)!!.entries.getValue("1")
        assertEquals(listOf(item), gone.commentList)
        assertEquals(t0 + 4_000, gone.updatedAt)
        val empty = TaskEdits.deleteComment(gone, item, t0 + 5_000)!!.entries.getValue("1")
        assertNull(empty.comments)
        assertNull(TaskEdits.deleteComment(empty, item, t0 + 6_000))
    }

    /** Комментарии принадлежат повтору: следующий начинается без них, а записанное остаётся у задачи — для «Истории повторов». */
    @Test
    fun `комментарии принадлежат повтору — новый начинается без них, записанное остаётся в истории`() {
        val daily = task(rule = RepeatRule.parse("daily"), body = "- [ ] сводка")
        val first = TaskComment(t0 + 1_000, "первый прогон", null, today)
        // Новый комментарий — с днём текущего повтора: у текущего его и показывают, в истории — ничего.
        val with = TaskEdits.addComment(daily, "первый прогон", null, t0 + 1_000)!!.entries.getValue("1")
        assertEquals(listOf(first), with.commentList)
        assertEquals(listOf(first), with.shownComments())
        assertEquals(emptyMap<Long, List<TaskComment>>(), with.pastComments(with.commentOccurrence))
        // Выполнение закрывает повтор: список — с чистого листа, следующий повтор — без комментариев, записанное — в истории.
        val done = TaskEdits.setDone(with, true, today, t0 + 2_000, null)!!.entries.getValue("1")
        assertEquals(today + 1, done.dueDay)
        assertEquals(with.comments, done.comments)
        assertEquals(emptyList<TaskComment>(), done.shownComments())
        assertEquals(mapOf(today to listOf(first)), done.pastComments(done.commentOccurrence))
        // Строка закрытого повтора («Выполнено») показывает его записи.
        assertEquals(listOf(first), done.commentsFor(today))
        // Заметка к прошедшему повтору — из «Истории повторов»: с его днём, хотя задача уже на следующем.
        val late = TaskComment(t0 + 3_000, "дописал назавтра", null, today)
        val noted = TaskEdits.addComment(done, "дописал назавтра", null, t0 + 3_000, today)!!.entries.getValue("1")
        assertEquals(mapOf(today to listOf(first, late)), noted.pastComments(noted.commentOccurrence))
        assertEquals(emptyList<TaskComment>(), noted.shownComments())
        // Снятие отметки возвращает тот же повтор — с его записями.
        val reopened = TaskEdits.setDone(noted, false, today, t0 + 4_000, lastDone(today, t0 + 2_000))!!.entries.getValue("1")
        assertEquals(listOf(first, late), reopened.shownComments())
        // Новый повтор — свои комментарии, прошедшие не примешиваются.
        val second = TaskComment(t0 + 5_000, "второй прогон", null, today + 1)
        val next = TaskEdits.addComment(done, "второй прогон", null, t0 + 5_000)!!.entries.getValue("1")
        assertEquals(listOf(second), next.shownComments())
        assertEquals(mapOf(today to listOf(first)), next.pastComments(next.commentOccurrence))
        // Редактор меняет поля черновика — комментарии не трогает; пустое сохранение и время не двигает.
        val edited = TaskEdits.update(next, TaskDraft.of(next, today).copy(title = "Отчёт за неделю"), today, t0 + 6_000).entries.getValue("1")
        assertEquals("Отчёт за неделю", edited.title)
        assertEquals(next.comments, edited.comments)
        assertTrue(TaskEdits.update(next, TaskDraft.of(next, today), today, t0 + 7_000).isEmpty)
    }

    /** Комментарий без дня повтора (разовая задача, строка написана руками) у периодической задачи относится к её текущему повтору. */
    @Test
    fun `разовая задача с комментариями стала периодической — комментарии уходят её первому повтору`() {
        val note = TaskComment(t0 + 1_000, "позвонил", null)
        val with = TaskEdits.addComment(task(), "позвонил", null, t0 + 1_000)!!.entries.getValue("1")
        assertNull(with.commentOccurrence)
        assertEquals(listOf(note), with.shownComments())
        // Сделали ежедневной: первый повтор — сегодня, комментарии без дня — его.
        val daily = TaskEdits.update(with, TaskDraft.of(with, today).copy(repeat = RepeatRule.parse("daily")), today, t0 + 2_000).entries.getValue("1")
        assertEquals(listOf(note.copy(of = today)), daily.commentList)
        assertEquals(daily.commentList, daily.shownComments())
        // Новый план (другой день и правило): комментарии без дня уходят первому повтору нового плана.
        val moved = TaskEdits.update(with, TaskDraft.of(with, today).copy(moveReason = "Жду ответ", day = today + 3, repeat = RepeatRule.parse("weekly mon")), today, t0 + 2_000).entries.getValue("1")
        assertEquals(note.copy(of = moved.dueDay), moved.commentList.first())
        assertEquals(2, moved.commentList.size)
        assertEquals(moved.dueDay, moved.commentList.last().of)
        assertTrue(moved.commentList.last().text.endsWith("Жду ответ"))
        // Обратно в разовую: показывают все комментарии, как у всякой разовой.
        val plain = TaskEdits.update(daily, TaskDraft.of(daily, today).copy(repeat = null), today, t0 + 3_000).entries.getValue("1")
        assertEquals(EntryType.ONE_TIME, plain.entryType)
        assertEquals(daily.commentList, plain.shownComments())
    }

    /** Запись «не получилось» в журнале — как она хранится на телефоне (id из базы). */
    private fun cFailed(day: Long, at: Long, rollovers: Int = 0, occurrenceDay: Long = day) = JournalEntity(
        id = 43, entryId = "1", event = JournalEvent.FAILED, day = day, at = at, kind = EntryType.ONE_TIME.name,
        priority = Priority.NORMAL.level, rollovers = rollovers, occurrenceDay = occurrenceDay,
    )

    @Test fun moveWithOptionalReasonKeepsCommentsAndSupportsUndo() {
        val old = task().copy(timeMinutes = 570, rollovers = 3, snoozeUntil = t0 + 5000)
        val later = TaskDraft.of(old, today).copy(day = today + 1, title = "Заголовок")
        for (text in listOf("", "  ", "\n\t", "\u00a0")) {
            val quick = TaskEdits.reschedule(old, today + 1, t0, reason = text).entries.getValue("1")
            val evening = TaskEdits.reschedule(old, today, t0, 620, text).entries.getValue("1")
            val edited = TaskEdits.update(old, later.copy(moveReason = text), today, t0).entries.getValue("1")
            assertEquals(today + 1, quick.dueDay)
            assertEquals(620, evening.timeMinutes)
            assertEquals(today + 1, edited.dueDay)
            assertEquals(later.title, edited.title)
            for (entry in listOf(quick, evening, edited)) {
                assertNull(entry.comments)
                assertNull(entry.snoozeUntil)
            }
        }
        assertEquals(today + 1, TaskEdits.update(old, later, today, t0).entries.getValue("1").dueDay)
        val saved = TaskEdits.update(old, later.copy(moveReason = "  Жду | файл\nот отдела "), today, t0 + 2000).entries.getValue("1")
        assertEquals("2026-11-04 09:30 → 2026-11-05 09:30 · Жду | файл\nот отдела", saved.commentList.single().text)
        assertNull(saved.snoozeUntil)
        val again = TaskEdits.reschedule(saved, today + 2, t0 + 3000).entries.getValue("1")
        assertEquals(saved.comments, again.comments)
        val undo = TaskEdits.beforeDateEdit(old, saved)
        assertEquals("Заголовок", undo.title)
        assertNull(undo.comments)
        assertEquals(old.dueDay, undo.dueDay)
        val earlier = TaskEdits.reschedule(saved, today, t0 + 4000, reason = "Пришёл ответ").entries.getValue("1")
        assertEquals(2, earlier.commentList.size)
        val evening = TaskEdits.reschedule(earlier, today, t0 + 6000, 1080, "После встречи").entries.getValue("1")
        assertEquals("2026-11-04 09:30 → 2026-11-04 18:00 · После встречи", evening.commentList.last().text)
        assertEquals(570, TaskEdits.beforeDateEdit(earlier, evening).timeMinutes)
    }

    @Test fun initialSchedulingAndSameDayNeedNoReason() {
        val dated = task().copy(rollovers = 3)
        val initial = dated.copy(dueDay = null, originalDay = null)
        assertFalse(TaskEdits.isReschedule(initial, today + 2, null))
        assertFalse(TaskEdits.isReschedule(dated, today, 600))
        assertFalse(TaskEdits.isReschedule(dated.copy(timeMinutes = 600), today, null))
        assertTrue(TaskEdits.isReschedule(dated.copy(timeMinutes = 600), today, 630))
        val keep = TaskEdits.reschedule(dated, today, t0).entries.getValue("1")
        assertEquals(0, keep.rollovers)
        assertNull(keep.comments)
        val series = task(RepeatRule.Daily).copy(repeatAnchor = today - 10)
        assertFalse(TaskEdits.isReschedule(series, TaskDraft.of(series, today)))
        val moved = TaskEdits.reschedule(series, today + 1, t0, reason = "Мастер заболел").entries.getValue("1")
        assertEquals(today, moved.commentList.single().of)
        assertEquals(today - 10, moved.repeatAnchor)
        assertEquals(moved.shownComments(), moved.commentList)
    }

    @Test fun reviewStoresOneReasonAndShowsOnlyMovesOfThisOccurrence() {
        val old = task(day = today - 2).settledToday(today).copy(timeMinutes = 570)
        val earlier = "2026-10-30 → 2026-11-02 · В командировке"
        val entry = old.copy(comments = Comments.format(listOf(
            TaskComment(t0, earlier, null),
            TaskComment(t0 + 1, "Обычная заметка → без даты", null),
            TaskComment(t0 + 2, earlier, "Пункт"),
            TaskComment(t0 + 3, "2026-02-31 → 2026-11-03 · Опечатка", null),
        )))
        fun decide(action: ReviewAction) = TaskEdits.review(entry, action, today, t0 + 100)!!.entries.getValue("1")
        val kept = decide(ReviewAction.Keep(today, "  Жду | файл\nот отдела  "))
        assertEquals(0, kept.rollovers)
        assertEquals(today, kept.dueDay)
        assertEquals(5, kept.commentList.size)
        assertEquals(listOf(
            Comments.Move(today - 2, " 09:30", today, " 09:30", "Жду | файл\nот отдела"),
            Comments.Move(today - 5, "", today - 2, "", "В командировке"),
        ), Comments.moveHistory(kept.shownComments()))
        val later = decide(ReviewAction.Keep(today + 4, "Подпись"))
        assertEquals("2026-11-04 09:30 → 2026-11-08 09:30 · Подпись", later.commentList.last().text)
        assertEquals(5, later.commentList.size)
        for (day in listOf(today, today + 1)) {
            assertEquals(entry.comments, decide(ReviewAction.Keep(day, " \t ")).comments)
        }
        assertEquals(EntryType.PLAN, decide(ReviewAction.ToPlans("Пересмотр планов")).entryType)
        assertEquals("Пересмотр планов", Comments.moveHistory(decide(ReviewAction.ToPlans("Пересмотр планов")).shownComments()).first().reason)
        assertEquals(entry.comments, decide(ReviewAction.Delete).comments)
        assertNull(TaskEdits.review(kept, ReviewAction.Done("повторный щелчок"), today, t0 + 200))
        assertNull(TaskEdits.review(entry.copy(deleted = true), ReviewAction.Keep(today, "Не записывать"), today, t0))
    }

    @Test fun reviewKeepsClosedOccurrenceReasonsOutOfTheNextOne() {
        val weekly = task(RepeatRule.Weekly(setOf(java.time.DayOfWeek.MONDAY)), day = today - 2).settledToday(today)
        for (action in listOf(ReviewAction.Done("Нет связи"), ReviewAction.SkipOccurrence("Нет связи"))) {
            val next = TaskEdits.review(weekly, action, today, t0 + 1000)!!.entries.getValue("1")
            assertEquals(today - 2, next.commentList.single().of)
            assertEquals("Нет связи", Comments.moveHistory(next.commentList).single().reason)
            assertTrue(Comments.moveHistory(next.shownComments()).isEmpty())
        }
    }

    @Test fun untimedTasksStaySilentUntilAnExplicitReminder() {
        val plain = task()
        assertNull(plain.timeMinutes)
        assertTrue(plain.toSnapshot()!!.reminders.isEmpty())
        assertEquals(listOf(0), TaskDraft.of(plain, today).remindersFor(540))
        assertEquals(emptyList<Int>(), TaskDraft("Время", day = today, timeMinutes = 600).remindersFor(null))
        assertEquals(listOf(4320), TaskDraft("Время", day = today, timeMinutes = 600, reminders = listOf(4320)).remindersFor(null))
        for (raw in listOf(null, "0", "0,60")) {
            val old = plain.copy(reminders = raw)
            val draft = TaskDraft.of(old, today)
            assertTrue(draft.reminders.isEmpty())
            assertTrue(old.toSnapshot()!!.reminders.isEmpty())
            val renamed = TaskEdits.update(old, draft.copy(title = "Правка"), today, t0 + 1).entries.getValue("1")
            assertEquals(raw, renamed.reminders)
            assertTrue(renamed.activeReminders.isEmpty())
            val enabled = TaskEdits.update(old, draft.copy(reminders = listOf(0)), today, t0 + 2).entries.getValue("1")
            assertTrue(enabled.untimedReminders)
            assertEquals(listOf(0), enabled.toSnapshot()!!.reminders)
            assertNull(enabled.timeMinutes)
            val cleared = TaskEdits.update(enabled, draft, today, t0 + 3).entries.getValue("1")
            assertFalse(cleared.untimedReminders)
            assertTrue(cleared.activeReminders.isEmpty())
        }
        val added = TaskEdits.create(TaskDraft("Отчёт", day = today, reminders = listOf(4320)), t0, "1").entries.getValue("1")
        assertNull(added.timeMinutes)
        assertEquals(listOf(4320), TaskDraft.of(added, today).reminders)
        assertEquals(listOf(4320), TaskEdits.reschedule(added, today + 1, t0 + 1).entries.getValue("1").activeReminders)
    }

    @Test
    fun earlyBirthdayCompletion() {
        val day = today + 2
        val b = task(RepeatRule.Yearly(11, 6), day = day).copy(type = EntryType.BIRTHDAY.name)
        val change = requireNotNull(TaskEdits.setDone(b, true, today, t0, null))
        val mark = change.added.single()
        assertEquals(day, mark.occurrenceDay)
        assertEquals(today, mark.day)
        assertTrue(mark.onTime)
        val next = change.entries.getValue(b.id)
        assertEquals(LocalDate.of(2027, 11, 6).toEpochDay(), next.dueDay)
        assertNull(TaskEdits.setDone(next, true, today, t0 + 3000, mark))
        val undo = TaskEdits.setDone(next, false, today, t0 + 4000, mark)!!
        assertEquals(day, undo.entries.getValue(b.id).dueDay)
        assertEquals(mark, undo.removed.single())
    }

    @Test
    fun birthdayLeadIncludesReminderAndLeapYear() {
        val leap = LocalDate.of(2028, 2, 29).toEpochDay()
        val entry = task(RepeatRule.Yearly(2, 29), day = leap).copy(type = EntryType.BIRTHDAY.name, remindDays = "14,1")
        assertFalse(entry.canMarkBirthday(leap - 15))
        assertTrue(entry.canMarkBirthday(leap - 14))
        assertFalse(entry.copy(remindDays = "").canMarkBirthday(leap - 8))
        assertTrue(entry.copy(remindDays = "").canMarkBirthday(leap - 7))
        val next = TaskEdits.setDone(entry, true, leap - 2, t0, null)!!.entries.getValue(entry.id)
        assertEquals(LocalDate.of(2029, 2, 28).toEpochDay(), next.dueDay)
        assertEquals(listOf(leap), next.occasionDays(leap - 2, leap))
    }
}
