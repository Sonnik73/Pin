package com.sonnik.pin.data

import com.sonnik.pin.engine.Comments
import com.sonnik.pin.engine.Completion
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.TaskStatus

// Правки задач — одно правило для телефона и Windows: этот файл, как Entities.kt и MdFiles.kt, собирается в оба модуля.
enum class DateEdit { DEFAULT, OCCURRENCE, SERIES, REOPEN }

/** Одно решение в разборе. Текст сохраняется вместе с действием над показанным повтором. */
sealed interface ReviewAction {
    val reason: String
    data class Keep(val day: Long, override val reason: String) : ReviewAction
    data class Done(override val reason: String) : ReviewAction
    data class ToPlans(override val reason: String) : ReviewAction
    data class SkipOccurrence(override val reason: String) : ReviewAction
    data object Delete : ReviewAction { override val reason = "" }
}

/** Поля, которые пользователь задаёт в редакторе. */
data class TaskDraft(
    val title: String,
    val body: String = "",
    /** День задачи или начало серии. Для OCCURRENCE — новый срок текущего повтора. */
    val day: Long,
    val timeMinutes: Int? = null,
    val priority: Priority = Priority.NORMAL,
    val tags: List<String> = emptyList(),
    val repeat: RepeatRule? = null,
    /** Напомнить заранее, минут (одно напоминание; для нескольких — [reminders]). */
    val remindBefore: Int = 0,
    /** Список (проект). */
    val listId: String? = null,
    /** Ответственные за задачу — люди из «Людей», в порядке выбора; пусто — ответственных нет. */
    val personIds: List<String> = emptyList(),
    /** Напоминания: за сколько минут до времени задачи, до пяти; пусто — не напоминать. */
    val reminders: List<Int> = if (timeMinutes == null && remindBefore == 0) emptyList() else listOf(remindBefore),
    val dateEdit: DateEdit = DateEdit.DEFAULT,
    /** Снимок полей на момент открытия формы. Не попадает в базу и в файлы. */
    val opened: EntryEntity? = null,
    /** Только для данного сохранения. Непустая причина останется в комментариях нужного повтора. */
    val moveReason: String? = null,
) {
    /** Пока список не правили, «в срок» предлагается только при назначении времени. */
    fun remindersFor(time: Int?): List<Int> = when {
        time == null && timeMinutes != null && reminders == listOf(0) -> emptyList()
        time != null && timeMinutes == null && reminders.isEmpty() -> listOf(0)
        else -> reminders
    }

    /** Неправленные поля берём из текущей записи внутри транзакции, включая начало серии. */
    fun rebased(current: EntryEntity): TaskDraft {
        val base = opened?.takeIf { it.id == current.id } ?: return this
        val initial = of(base, day)
        val actual = of(current, day)
        val scheduleEdited = dateEdit != DateEdit.DEFAULT || day != initial.day || repeat != initial.repeat
        return copy(
            title = if (title == initial.title) actual.title else title,
            body = if (body == initial.body) actual.body else body,
            day = if (scheduleEdited) day else actual.day,
            repeat = if (scheduleEdited) repeat else actual.repeat,
            timeMinutes = if (timeMinutes == initial.timeMinutes) actual.timeMinutes else timeMinutes,
            priority = if (priority == initial.priority) actual.priority else priority,
            tags = if (tags == initial.tags) actual.tags else tags,
            listId = if (listId == initial.listId) actual.listId else listId,
            personIds = if (personIds == initial.personIds) actual.personIds else personIds,
            reminders = if (reminders == initial.reminders) actual.reminders else reminders,
        )
    }

    /** Перенос всей серии начинается с выбранной даты, включая смену дня недели. */
    fun shiftedSeries(entry: EntryEntity): TaskDraft {
        val date = java.time.LocalDate.ofEpochDay(day)
        val shifted = when (val rule = repeat) {
            is RepeatRule.Weekly -> {
                val offset = day - (entry.originalDay ?: entry.dueDay ?: day)
                RepeatRule.Weekly(rule.days.map { it.plus(offset) }.toSet())
            }
            is RepeatRule.Monthly -> if (rule.lastDay && date.dayOfMonth == date.lengthOfMonth()) rule
                else RepeatRule.Monthly(date.dayOfMonth)
            is RepeatRule.Yearly -> RepeatRule.Yearly(date.monthValue, date.dayOfMonth)
            else -> rule
        }
        return copy(repeat = shifted, dateEdit = DateEdit.SERIES)
    }

    companion object {
        /**
         * Редактор открывается на записи: те же поля, что в ней. Задаче без дня подставляется [undated] — день, который
         * покажет поле (сегодня): иначе черновик без дня принёс бы в [update] 1 января 1970 года.
         */
        fun of(e: EntryEntity, undated: Long): TaskDraft = TaskDraft(
            title = e.title,
            body = e.body,
            day = if (e.repeatRule != null) e.repeatAnchor ?: e.dueDay ?: undated else e.dueDay ?: undated,
            timeMinutes = e.timeMinutes,
            priority = e.entryPriority,
            tags = e.tagList,
            repeat = e.rule,
            listId = e.listId,
            personIds = e.personIdList,
            remindBefore = e.remindBefore,
            reminders = e.activeReminders,
        )
    }
}

/**
 * Правила работы с задачей — «что есть → что записать». Чистые функции: на входе запись (уже на сегодняшнем дне)
 * и момент времени, на выходе [Change]. Обстановка остаётся платформе: телефон досчитывает перенос после правки,
 * Windows приводит запись к сегодняшнему дню перед ней (Edits.rolled).
 */
object TaskEdits {
    /** Отмена переноса из редактора не откатывает правки названия, описания и тегов. */
    fun beforeDateEdit(before: EntryEntity, after: EntryEntity) = before.copy(
        title = after.title, body = after.body, priority = after.priority, tags = after.tags,
        personId = after.personId, personIds = after.personIds, listId = after.listId,
        reminders = after.reminders, remindBefore = after.remindBefore, untimedReminders = after.untimedReminders,
    )

    /** Установка первого срока, снятие времени и «Оставить на сегодня» не переносят задачу. */
    fun isReschedule(old: EntryEntity, day: Long, minute: Int?): Boolean =
        old.dueDay != null && (old.dueDay != day ||
            (old.timeMinutes != null && minute != null && old.timeMinutes != minute))

    /** День у нетронутой серии в черновике — якорь, а на экране — текущий повтор. */
    fun isReschedule(old: EntryEntity, draft: TaskDraft): Boolean {
        val anchor = if (old.repeatRule != null) old.repeatAnchor ?: old.dueDay else old.dueDay
        val day = if (draft.dateEdit == DateEdit.DEFAULT && draft.day == anchor) old.dueDay else draft.day
        return day != null && isReschedule(old, day, draft.timeMinutes)
    }

    /** Вместе со сроком, одной правкой. Формат комментария читается и прежними версиями Pin. */
    private fun EntryEntity.recordMove(old: EntryEntity, reason: String?, now: Long, fromDay: Long? = old.dueDay): EntryEntity {
        if (reason.isNullOrBlank()) return this
        val text = Comments.moveText(requireNotNull(fromDay), old.timeMinutes, requireNotNull(dueDay), timeMinutes, reason)
        return copy(comments = Comments.with(comments, now, text, of = commentOccurrence))
    }

    /**
     * Для новой даты причина описывает ручной перенос. Если оставили задачу на сегодня или закрываем
     * повтор, объясняем уже случившийся ночной перенос, пока у записи ещё его даты и номер повтора.
     */
    fun review(old: EntryEntity, action: ReviewAction, today: Long, now: Long, lastDone: JournalEntity? = null): Change? {
        if (old.deleted || old.disabled || old.entryStatus != TaskStatus.OPEN || old.dueDay != today || old.rollovers <= 0) return null
        if (action is ReviewAction.Keep && action.day != today) {
            return reschedule(old, action.day, now, reason = action.reason)
        }
        // После ручного переноса исходный день серии может быть раньше последнего назначенного срока.
        val noted = old.recordMove(old, action.reason, now, fromDay = today - old.rollovers)
        return when (action) {
            is ReviewAction.Keep -> reschedule(noted, today, now)
            is ReviewAction.Done -> setDone(noted, true, today, now, lastDone)
            is ReviewAction.ToPlans -> if (old.rule == null) moveToPlans(noted, now) else null
            is ReviewAction.SkipOccurrence -> skipOccurrence(noted, today, now)
            ReviewAction.Delete -> delete(old, now)
        }
    }

    /** Первый повтор правила начиная с [day] включительно. */
    private fun firstOccurrence(rule: RepeatRule, day: Long): Long = rule.nextAfter(day - 1, day)

    /** Новая задача с id [id]. */
    fun create(draft: TaskDraft, now: Long, id: String): Change {
        val rule = draft.repeat
        val first = rule?.let { firstOccurrence(it, draft.day) } ?: draft.day
        val (person, people) = responsibleFields(draft.personIds)
        return Change().put(
            EntryEntity(
                id = id,
                type = (if (rule != null) EntryType.RECURRING else EntryType.ONE_TIME).name,
                title = draft.title.trim(),
                body = draft.body,
                dueDay = first,
                originalDay = first,
                timeMinutes = draft.timeMinutes,
                priority = draft.priority.level,
                tags = Tags.normalize(draft.tags),
                createdAt = now,
                updatedAt = now,
                repeatRule = rule?.let { RepeatRule.format(it) },
                repeatAnchor = rule?.let { draft.day },
                remindBefore = Reminders.normalize(draft.reminders).firstOrNull() ?: 0,
                reminders = Reminders.format(draft.reminders),
                untimedReminders = draft.timeMinutes == null && draft.reminders.isNotEmpty(),
                listId = draft.listId,
                personId = person,
                personIds = people,
            ),
        )
    }

    /** Быстрое добавление строкой; «@дом» — список, похожий существующий или новый ([RecordEdits.listIdFor]). Возвращает изменения и id задачи. */
    fun quickAdd(lists: List<ListEntity>, d: QuickDraft, body: String, now: Long, newId: () -> String): Pair<Change, String> {
        val (list, listId) = if (d.list == null) Change() to null else RecordEdits.listIdFor(lists, d.list, now, newId)
        val draft = TaskDraft(
            title = d.title, body = body, day = d.day, timeMinutes = d.timeMinutes, priority = d.priority, tags = d.tags, listId = listId,
        )
        val id = newId()
        return list.absorb(create(draft, now, id)) to id
    }

    /**
     * Правка. Если пользователь сам сменил дату или правило повтора — это новый план: исходный день
     * и счётчик переносов сбрасываются. Разовая задача, став периодической, открывается:
     * «выполнена» осталась бы у неё навсегда. Закрытая как «не получилось» открывается, если у неё сменили день.
     *
     * Правило у периодической задачи сменили, а день в поле не трогали: в поле стоял прежний день отсчёта, часто давно
     * прошедший. Новый план начинается с [today] — иначе прошедшие недели запись посчитала бы пропусками.
     *
     * Сохранение без изменений (черновик равен записи) возвращает пустой `Change`: время правки не двигается. Иначе на другом
     * устройстве «позднее побеждает» отбросило бы настоящую правку, которую это устройство ещё не прочитало, — а общий файл
     * перезаписывался бы от каждого лишнего «Сохранить».
     */
    fun update(old: EntryEntity, draft: TaskDraft, today: Long, now: Long): Change {
        val moved = isReschedule(old, draft)
        // Открытие старой задачи без времени не должно будить скрытый «0» или переписывать архив.
        val preserveHidden = old.timeMinutes == null && !old.untimedReminders &&
            draft.timeMinutes == null && draft.reminders.isEmpty()
        val rule = draft.repeat
        val ruleText = rule?.let { RepeatRule.format(it) }
        val oldStart = if (old.repeatRule != null) old.repeatAnchor ?: old.dueDay else old.dueDay
        val single = draft.dateEdit == DateEdit.OCCURRENCE && old.schedule != null && rule == old.rule
        val dayChanged = !single && (oldStart != draft.day || draft.dateEdit == DateEdit.SERIES)
        val reopen = draft.dateEdit == DateEdit.REOPEN && old.entryStatus == TaskStatus.DONE && rule == null
        val ruleChanged = !single && ruleText != old.repeatRule
        // День нового плана: тот, что стоит в поле; при смене правила у периодической без смены дня — сегодня.
        val start = when {
            single -> oldStart ?: draft.day
            ruleChanged && !dayChanged && old.repeatRule != null -> today
            else -> draft.day
        }
        val replanned = dayChanged || ruleChanged
        val becameRecurring = rule != null && old.entryType != EntryType.RECURRING
        val first = rule?.let { firstOccurrence(it, start, old, today) } ?: start
        // Текущий повтор записи после сохранения: новый план — с первого его повтора, иначе прежний.
        val occurrence = (if (replanned) first else old.originalDay) ?: old.dueDay
        val (person, people) = responsibleFields(draft.personIds)
        val next = old.copy(
            type = when {
                rule != null -> EntryType.RECURRING.name
                old.entryType == EntryType.RECURRING -> EntryType.ONE_TIME.name
                else -> old.type
            },
            completedDay = if (reopen) null else old.completedDay,
            completedAt = if (reopen) null else old.completedAt,
            status = if (reopen || becameRecurring || (old.entryStatus == TaskStatus.FAILED && replanned)) TaskStatus.OPEN.name else old.status,
            title = draft.title.trim(),
            // Отмеченная в редакторе строка списка получает момент отметки — время сохранения.
            body = Markdown.stampChecks(old.body, draft.body, now),
            dueDay = if (single) draft.day else if (replanned) first else old.dueDay,
            originalDay = if (replanned) first else old.originalDay,
            rollovers = if (single || replanned) 0 else old.rollovers,
            timeMinutes = draft.timeMinutes,
            priority = draft.priority.level,
            tags = Tags.normalize(draft.tags),
            repeatRule = ruleText,
            repeatAnchor = if (single) old.repeatAnchor else rule?.let { start },
            remindBefore = if (preserveHidden) old.remindBefore else Reminders.normalize(draft.reminders).firstOrNull() ?: 0,
            reminders = if (preserveHidden) old.reminders else Reminders.format(draft.reminders),
            untimedReminders = draft.timeMinutes == null && draft.reminders.isNotEmpty(),
            snoozeUntil = null,
            listId = draft.listId,
            personId = person,
            personIds = people,
            // Комментарий без дня повтора у периодической задачи относится к её текущему повтору: разовая задача с комментариями
            // стала периодической, или строка написана руками без дня.
            comments = if (rule == null || occurrence == null) old.comments else com.sonnik.pin.engine.Comments.atOccurrence(old.comments, occurrence),
            updatedAt = now,
        )
        if (next.copy(updatedAt = old.updatedAt, snoozeUntil = old.snoozeUntil) == old) {
            // Единственное, что меняет пустое сохранение, — снятое «отложить»: оно и раньше снималось любым сохранением.
            return if (old.snoozeUntil == null) Change() else Change().put(old.copy(snoozeUntil = null))
        }
        return Change().put(if (moved) next.recordMove(old, draft.moveReason, now) else next)
    }

    /**
     * Первый повтор нового плана — в день [start] или первый после него. Повтор задали закрытой задаче (выполненной или
     * «не получилось»): её день уже закрыт событием журнала, и повтор на нём же ночным переносом закрылся бы как пропущенный —
     * в день, когда задача на самом деле сделана. Серия начинается после закрытого дня: закрыта сегодня — с завтрашнего,
     * раньше — не раньше сегодняшнего, без пропусков за прошлое.
     */
    private fun firstOccurrence(rule: RepeatRule, start: Long, old: EntryEntity, today: Long): Long {
        val closed = when (old.entryStatus) {
            TaskStatus.DONE -> old.completedDay ?: start
            TaskStatus.FAILED -> old.dueDay ?: start
            else -> return rule.nextAfter(start - 1, start)
        }
        if (old.entryType == EntryType.RECURRING) return rule.nextAfter(start - 1, start)
        return if (closed >= today) rule.nextAfter(closed, closed) else rule.nextAfter(today - 1, today)
    }

    /** Удаление пометкой — нужно для синхронизации. */
    fun delete(old: EntryEntity, now: Long): Change = Change().put(old.copy(deleted = true, updatedAt = now))

    /** Второе «Выполнено» по той же записи раньше этого срока после предыдущего — двойное нажатие, а не новое выполнение. */
    const val DONE_REPEAT_GUARD_MS = 1_500L

    /** Двойное нажатие: выполнение той же записи записано только что ([lastDone] моложе [DONE_REPEAT_GUARD_MS]). */
    fun isDoubleDone(lastDone: JournalEntity?, now: Long): Boolean =
        lastDone != null && lastDone.event == JournalEvent.DONE && now - lastDone.at in 0..DONE_REPEAT_GUARD_MS

    /**
     * Отметить выполнение или снять отметку. У периодической задачи выполнение закрывает текущий повтор
     * и ставит следующий; снятие отметки возвращает выполненный повтор. [lastDone] — последнее выполнение из журнала:
     * нужно для снятия отметки, а при `done = true` защищает от двойного нажатия ([isDoubleDone]: иначе у периодической
     * закрывались бы два повтора подряд). null — делать нечего.
     * Задача, закрытая как «Не выполнено», отмечается выполненной как есть, а снятие отметки возвращает её в работу
     * ([reopen]). Снятие отметки у задачи, день которой прошёл, ставит её на сегодня: прошедшие ночи не достаются переносами
     * задним числом. Праздник — событие дня, а не задача: не выполняется; день рождения — только в свой день.
     */
    fun setDone(old: EntryEntity, done: Boolean, today: Long, now: Long, lastDone: JournalEntity?): Change? {
        if (old.entryType == EntryType.NOTE) return null
        val schedule = old.schedule
        return when {
            // Праздник не задача: отметка писала бы в журнал событие DONE и уводила запись на следующий год.
            done && (old.entryType == EntryType.HOLIDAY || (old.entryType == EntryType.BIRTHDAY && old.dueDay != today)) -> null
            done && isDoubleDone(lastDone, now) -> null
            done && (old.entryStatus == TaskStatus.OPEN || old.entryStatus == TaskStatus.FAILED) -> {
                val snapshot = old.toSnapshot() ?: return null
                // Пункты списка на момент выполнения — «История повторов» и «Подпункты» в «Итогах».
                val (itemsDone, itemsTotal) = Markdown.checklist(old.body)
                val event = JournalEntity(
                    entryId = old.id,
                    event = JournalEvent.DONE,
                    day = today,
                    at = now,
                    kind = old.type,
                    priority = old.priority,
                    rollovers = old.rollovers,
                    onTime = Completion.isOnTime(snapshot, today),
                    occurrenceDay = snapshot.originalDay,
                    itemsDone = itemsDone.takeIf { itemsTotal > 0 },
                    itemsTotal = itemsTotal.takeIf { it > 0 },
                )
                val updated = if (schedule != null) {
                    val next = Rollover.nextOccurrence(snapshot, today, schedule)
                    // Следующий повтор — с чистым списком; описание выполненного хранится для «Выполнено» и снятия отметки.
                    old.atOccurrence(next).copy(completedBody = old.body.ifBlank { null }, completedAt = now, completedDay = today, updatedAt = now)
                } else {
                    old.copy(status = TaskStatus.DONE.name, completedAt = now, completedDay = today, updatedAt = now)
                }
                Change().put(updated).add(event)
            }
            !done && schedule != null && old.completedDay != null -> {
                val last = lastDone ?: return null
                val occurrence = last.occurrenceDay ?: last.day
                // Галочки выполненного повтора возвращаются, только если описание с отметки не правили: иначе в нём — уже работа
                // над следующим повтором, её не затираем. «Не правили» — текущее описание и есть чистый список выполненного:
                // правка названия, важности, списка или имени человека (упоминание переименовывается и в сохранённом описании)
                // возврату не мешает — прежде такая правка времени записи его отключала.
                val stored = old.completedBody
                val restored = if (stored != null && Markdown.resetChecklist(stored) == old.body) stored else old.body
                Change()
                    .put(
                        old.copy(
                            // Периодическая всегда открыта: «выполнена» могла остаться от разовой задачи, которой задали повтор (до 0.98).
                            status = TaskStatus.OPEN.name,
                            originalDay = occurrence,
                            dueDay = occurrence + last.rollovers,
                            rollovers = last.rollovers,
                            body = restored,
                            completedBody = null,
                            completedAt = null,
                            completedDay = null,
                            updatedAt = now,
                        ),
                    )
                    .removeEvent(last)
            }
            !done && old.entryStatus == TaskStatus.FAILED -> reopen(old, today, now)
            !done && old.entryStatus == TaskStatus.DONE -> {
                val last = lastDone
                // День задачи прошёл (сняли отметку в архиве у задачи недельной давности): задача возвращается на сегодня.
                // Оставь её на прошедшем дне — ночной перенос досчитает все ночи задним числом: у задачи месячной давности
                // в журнале появилось бы тридцать переносов, а у задачи с датой-опечаткой — сотни тысяч.
                val stale = old.dueDay != null && old.dueDay < today
                Change()
                    .put(
                        old.copy(
                            status = TaskStatus.OPEN.name,
                            dueDay = if (stale) today else old.dueDay,
                            completedAt = null,
                            completedDay = null,
                            updatedAt = now,
                        ),
                    )
                    .let { if (last == null) it else it.removeEvent(last) }
            }
            else -> null
        }
    }

    /**
     * Задача остаётся на [day] осознанно: новый план — исходный день = [day], счётчик переносов обнуляется
     * (история переносов остаётся в журнале). У периодической день повтора не меняется.
     * План дню не подлежит («на завтра» из списка квадранта не должен превращать его в задачу): пустой `Change`.
     */
    fun reschedule(old: EntryEntity, day: Long, now: Long, minute: Int? = null, reason: String = ""): Change {
        if (old.entryType == EntryType.PLAN || old.deleted || old.disabled || old.entryStatus != TaskStatus.OPEN) return Change()
        val moved = isReschedule(old, day, minute)
        val next = old.copy(
            dueDay = day,
            originalDay = if (old.schedule != null) old.originalDay else day,
            timeMinutes = minute ?: old.timeMinutes,
            reminders = if (minute != null && old.timeMinutes == null && !old.untimedReminders) "0" else old.reminders,
            remindBefore = if (minute != null && old.timeMinutes == null && !old.untimedReminders) 0 else old.remindBefore,
            untimedReminders = minute == null && old.untimedReminders,
            snoozeUntil = null,
            rollovers = 0,
            updatedAt = now,
        )
        return Change().put(if (moved) next.recordMove(old, reason, now) else next)
    }

    /** Задача уходит в планы «когда-нибудь». План — открытый: закрытая как «не получилось» задача не приносит в планы закрытое состояние. */
    fun moveToPlans(old: EntryEntity, now: Long): Change = Change().put(
        old.copy(
            type = EntryType.PLAN.name,
            snoozeUntil = null,
            status = TaskStatus.OPEN.name,
            dueDay = null,
            originalDay = null,
            timeMinutes = null,
            rollovers = 0,
            repeatRule = null,
            repeatAnchor = null,
            planScope = PlanScope.format(PlanScope.Someday),
            updatedAt = now,
        ),
    )

    /** Пропустить текущий повтор периодической задачи: в журнал — пропуск, задача — на следующий повтор. null — она не повторяется. */
    fun skipOccurrence(old: EntryEntity, today: Long, now: Long): Change? {
        val schedule = old.schedule ?: return null
        val snapshot = old.toSnapshot() ?: return null
        val (next, missed) = Rollover.skipOccurrence(snapshot, today, schedule)
        val event = JournalEntity(
            entryId = old.id,
            event = JournalEvent.MISSED,
            day = missed.occurrenceDay,
            at = now,
            kind = old.type,
            priority = old.priority,
            rollovers = missed.rollovers,
            occurrenceDay = missed.occurrenceDay,
        )
        // Пропущенный повтор закрыт: следующий начинается с чистого списка.
        return Change().put(old.atOccurrence(next).copy(updatedAt = now)).add(event)
    }

    /**
     * «Не получилось выполнить»: попытка была, сделать не вышло. Разовая задача закрывается со статусом «Не выполнено» —
     * остаётся на своём дне с описанием и списком, но в списке задач больше не появляется (её можно вернуть — [reopen]);
     * у периодической закрывается только сегодняшний повтор — как при пропуске, только словом «не получилось» —
     * а следующий встаёт по правилу, с чистым списком. В журнал — событие FAILED. null — делать нечего: задача
     * уже закрыта или стоит на будущем дне.
     */
    fun fail(old: EntryEntity, today: Long, now: Long): Change? {
        if (old.entryStatus != TaskStatus.OPEN || old.dueDay == null || old.dueDay > today) return null
        val snapshot = old.toSnapshot() ?: return null
        val schedule = old.schedule
        return if (schedule != null) {
            val (next, closed) = Rollover.skipOccurrence(snapshot, today, schedule)
            // Следующий повтор — с чистым списком, как после пропуска.
            Change().put(old.atOccurrence(next).copy(updatedAt = now)).add(
                JournalEntity(
                    entryId = old.id,
                    event = JournalEvent.FAILED,
                    day = closed.occurrenceDay,
                    at = now,
                    kind = old.type,
                    priority = old.priority,
                    rollovers = closed.rollovers,
                    occurrenceDay = closed.occurrenceDay,
                ),
            )
        } else {
            Change().put(old.copy(status = TaskStatus.FAILED.name, updatedAt = now)).add(
                JournalEntity(
                    entryId = old.id,
                    event = JournalEvent.FAILED,
                    day = today,
                    at = now,
                    kind = old.type,
                    priority = old.priority,
                    rollovers = old.rollovers,
                    occurrenceDay = snapshot.originalDay,
                ),
            )
        }
    }

    /**
     * Снятие «Не получилось» — сразу после нажатия: разовая задача снова открытая на своём дне (день, переносы
     * и описание не менялись), запись FAILED ([last]) удаляется из журнала — день остаётся без «не получилось».
     * null — задача не была закрыта.
     */
    fun unfail(old: EntryEntity, last: JournalEntity?, now: Long): Change? {
        if (old.entryStatus != TaskStatus.FAILED) return null
        val change = Change().put(old.copy(status = TaskStatus.OPEN.name, updatedAt = now))
        return if (last == null) change else change.removeEvent(last)
    }

    /**
     * Вернуть в работу задачу, закрытую как «Не выполнено»: новый план на сегодня — прошедшие дни не достаются
     * переносами задним числом. Запись «не получилось» остаётся в журнале: в тот день задача и правда сделана не была.
     * День на сегодня или позже — задача возвращается на него. null — задача не была закрыта.
     */
    fun reopen(old: EntryEntity, today: Long, now: Long): Change? {
        if (old.entryStatus != TaskStatus.FAILED) return null
        val day = old.dueDay ?: today
        val fresh = day < today
        return Change().put(
            old.copy(
                status = TaskStatus.OPEN.name,
                dueDay = if (fresh) today else day,
                originalDay = if (fresh) today else old.originalDay ?: day,
                rollovers = if (fresh) 0 else old.rollovers,
                updatedAt = now,
            ),
        )
    }

    /**
     * Новое описание (пункты списка отмечаются прямо в строке задачи): null — описание то же. Строка, отмеченная этой правкой,
     * получает момент отметки — [now] ([Markdown.stampChecks]); снятая — теряет его. Одно правило для отметки из списка,
     * из редактора и с Windows: экран только переворачивает галочку.
     */
    fun setBody(old: EntryEntity, body: String, now: Long): Change? {
        val next = Markdown.stampChecks(old.body, body, now)
        if (old.body == next) return null
        return Change().put(old.copy(body = next, updatedAt = now))
    }

    /** Сменить важность (матрица Эйзенхауэра). Переносы по приоритету при этом не меняются. */
    fun setPriority(old: EntryEntity, priority: Priority, now: Long): Change =
        Change().put(old.copy(priority = priority.level, updatedAt = now))

    /**
     * Добавить комментарий — [item] — текст подпункта описания, null — к задаче целиком. Сохраняется сразу, а не с полями
     * черновика, — как вложение. null — текст пустой. Комментарий принадлежит повтору: [of] — его день, по умолчанию текущий
     * повтор периодической задачи ([EntryEntity.commentOccurrence] записи, досчитанной переносом); у разовой задачи — null.
     * Так новый повтор периодической задачи начинается без комментариев, а записанное за прошедшие — остаётся в записи.
     */
    fun addComment(old: EntryEntity, text: String, item: String? = null, now: Long, of: Long? = old.commentOccurrence): Change? =
        com.sonnik.pin.engine.Comments.with(old.comments, now, text, item, of)?.let { Change().put(old.copy(comments = it, updatedAt = now)) }

    /** Удалить комментарий [gone] (первый такой же в списке); null — его нет, запись не меняется. Последний — поле пустеет. */
    fun deleteComment(old: EntryEntity, gone: com.sonnik.pin.engine.TaskComment, now: Long): Change? =
        com.sonnik.pin.engine.Comments.without(old.comments, gone)?.let { rest ->
            Change().put(old.copy(comments = com.sonnik.pin.engine.Comments.format(rest), updatedAt = now))
        }

    /** Перенести запись в список (или убрать из списка). */
    fun setList(old: EntryEntity, listId: String?, now: Long): Change = Change().put(old.copy(listId = listId, updatedAt = now))

    /**
     * Отложить напоминания о задаче до [until] («Через 10 мин» в окне напоминаний Windows, «+15 мин» в уведомлении телефона).
     * Меняется только время напоминания, без отметки времени правки: отложенное на одном устройстве не спорит с файлом на другом.
     */
    fun snooze(old: EntryEntity, until: Long): Change = Change().put(old.copy(snoozeUntil = until))

    /** План становится одноразовой задачей на [day] (запись та же — история и id сохраняются); задача из плана — открытая. */
    fun planToTask(old: EntryEntity, day: Long, timeMinutes: Int?, now: Long): Change = Change().put(
        old.copy(
            type = EntryType.ONE_TIME.name, status = TaskStatus.OPEN.name, dueDay = day, originalDay = day, planScope = null, rollovers = 0,
            timeMinutes = timeMinutes, snoozeUntil = null, updatedAt = now,
        ),
    )
}
