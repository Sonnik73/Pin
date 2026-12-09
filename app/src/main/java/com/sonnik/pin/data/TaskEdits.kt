package com.sonnik.pin.data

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
/** Поля, которые пользователь задаёт в редакторе. */
data class TaskDraft(
    val title: String,
    val body: String = "",
    /** Для одноразовой — её день; для периодической — с какого дня начинать повторы. */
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
    val reminders: List<Int> = listOf(remindBefore),
) {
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
            reminders = e.reminderList,
        )
    }
}

/**
 * Правила работы с задачей — «что есть → что записать». Чистые функции: на входе запись (уже на сегодняшнем дне)
 * и момент времени, на выходе [Change]. Обстановка остаётся платформе: телефон досчитывает перенос после правки,
 * Windows приводит запись к сегодняшнему дню перед ней (Edits.rolled).
 */
object TaskEdits {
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
     */
    fun update(old: EntryEntity, draft: TaskDraft, today: Long, now: Long): Change {
        val rule = draft.repeat
        val ruleText = rule?.let { RepeatRule.format(it) }
        val oldStart = if (old.repeatRule != null) old.repeatAnchor ?: old.dueDay else old.dueDay
        val dayChanged = oldStart != draft.day
        val ruleChanged = ruleText != old.repeatRule
        // День нового плана: тот, что стоит в поле; при смене правила у периодической без смены дня — сегодня.
        val start = if (ruleChanged && !dayChanged && old.repeatRule != null) today else draft.day
        val replanned = dayChanged || ruleChanged
        val becameRecurring = rule != null && old.entryType != EntryType.RECURRING
        val first = rule?.let { firstOccurrence(it, start) } ?: start
        val (person, people) = responsibleFields(draft.personIds)
        return Change().put(
            old.copy(
                type = when {
                    rule != null -> EntryType.RECURRING.name
                    old.entryType == EntryType.RECURRING -> EntryType.ONE_TIME.name
                    else -> old.type
                },
                status = if (becameRecurring || (old.entryStatus == TaskStatus.FAILED && replanned)) TaskStatus.OPEN.name else old.status,
                title = draft.title.trim(),
                body = draft.body,
                dueDay = if (replanned) first else old.dueDay,
                originalDay = if (replanned) first else old.originalDay,
                rollovers = if (replanned) 0 else old.rollovers,
                timeMinutes = draft.timeMinutes,
                priority = draft.priority.level,
                tags = Tags.normalize(draft.tags),
                repeatRule = ruleText,
                repeatAnchor = rule?.let { start },
                remindBefore = Reminders.normalize(draft.reminders).firstOrNull() ?: 0,
                reminders = Reminders.format(draft.reminders),
                snoozeUntil = null,
                listId = draft.listId,
                personId = person,
                personIds = people,
                updatedAt = now,
            ),
        )
    }

    /** Удаление пометкой — нужно для синхронизации. */
    fun delete(old: EntryEntity, now: Long): Change = Change().put(old.copy(deleted = true, updatedAt = now))

    /**
     * Отметить выполнение или снять отметку. У периодической задачи выполнение закрывает текущий повтор
     * и ставит следующий; снятие отметки возвращает выполненный повтор. [lastDone] — последнее выполнение
     * из журнала; нужно только для снятия отметки, поэтому при `done = true` передают null. null — делать нечего.
     * Задача, закрытая как «Не выполнено», отмечается выполненной как есть, а снятие отметки возвращает её в работу
     * ([reopen]).
     */
    fun setDone(old: EntryEntity, done: Boolean, today: Long, now: Long, lastDone: JournalEntity?): Change? {
        val schedule = old.schedule
        return when {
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
                // Галочки выполненного повтора возвращаются, только если с отметки запись не правили:
                // иначе в описании — уже работа над следующим повтором, её не затираем.
                val restored = if (old.updatedAt == old.completedAt) old.completedBody ?: old.body else old.body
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
                val change = Change().put(old.copy(status = TaskStatus.OPEN.name, completedAt = null, completedDay = null, updatedAt = now))
                // Если день выполнения уже прошёл, задача вернётся на сегодня при следующем переносе.
                if (last == null) change else change.removeEvent(last)
            }
            else -> null
        }
    }

    /**
     * Задача остаётся на [day] осознанно: новый план — исходный день = [day], счётчик переносов обнуляется
     * (история переносов остаётся в журнале). У периодической день повтора не меняется.
     */
    fun reschedule(old: EntryEntity, day: Long, now: Long): Change {
        val recurring = old.schedule != null
        return Change().put(
            old.copy(
                dueDay = day,
                originalDay = if (recurring) old.originalDay else day,
                rollovers = 0,
                updatedAt = now,
            ),
        )
    }

    /** Задача уходит в планы «когда-нибудь». План — открытый: закрытая как «не получилось» задача не приносит в планы закрытое состояние. */
    fun moveToPlans(old: EntryEntity, now: Long): Change = Change().put(
        old.copy(
            type = EntryType.PLAN.name,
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

    /** Новое описание (пункты списка отмечаются прямо в строке задачи). null — описание то же. */
    fun setBody(old: EntryEntity, body: String, now: Long): Change? {
        if (old.body == body) return null
        return Change().put(old.copy(body = body, updatedAt = now))
    }

    /** Сменить важность (матрица Эйзенхауэра). Переносы по приоритету при этом не меняются. */
    fun setPriority(old: EntryEntity, priority: Priority, now: Long): Change =
        Change().put(old.copy(priority = priority.level, updatedAt = now))

    /** Перенести запись в список (или убрать из списка). */
    fun setList(old: EntryEntity, listId: String?, now: Long): Change = Change().put(old.copy(listId = listId, updatedAt = now))

    /** План становится одноразовой задачей на [day] (запись та же — история и id сохраняются); задача из плана — открытая. */
    fun planToTask(old: EntryEntity, day: Long, timeMinutes: Int?, now: Long): Change = Change().put(
        old.copy(
            type = EntryType.ONE_TIME.name, status = TaskStatus.OPEN.name, dueDay = day, originalDay = day, planScope = null, rollovers = 0,
            timeMinutes = timeMinutes, updatedAt = now,
        ),
    )
}
