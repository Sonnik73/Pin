package com.sonnik.pin.desktop

import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.Change
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.RecordEdits.GiftDraft
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskEdits
import com.sonnik.pin.data.momentEntry
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.atOccurrence
import com.sonnik.pin.data.revived
import com.sonnik.pin.data.withoutLeftoverChecks
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.PeopleImport
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.Tags
import java.time.ZoneId
import java.util.UUID

/** Задача из окна правки — та же, что на телефоне. */
typealias Draft = TaskDraft

/**
 * Правки на компьютере. Правила общие с телефоном ([TaskEdits], «что есть → что записать»); здесь остаётся
 * обстановка Windows: результат применяется к данным в памяти, а изменяемая запись прежде приводится
 * к сегодняшнему дню ([rolled]), чтобы телефон получил её уже на сегодняшнем повторе.
 */
object Edits {
    private fun PinData.with(
        entries: List<EntryEntity> = this.entries,
        people: List<PersonEntity> = this.people,
        lists: List<ListEntity> = this.lists,
        journal: List<JournalEntity> = this.journal,
        blobs: Map<String, ByteArray> = this.blobs,
    ) = PinData(entries, people, lists, journal, blobs)

    private fun PinData.put(e: EntryEntity): PinData =
        with(entries = if (byId.containsKey(e.id)) entries.map { if (it.id == e.id) e else it } else entries + e)

    /** Применить общее правило: записи, люди и списки, снятые события журнала с «надгробиями», новые события. */
    private fun PinData.withChange(c: Change): PinData {
        // Новое встаёт на место прежнего с тем же id или в конец; нетронутое не копируется.
        fun <T> List<T>.replaced(fresh: Map<String, T>, id: (T) -> String): List<T> {
            if (fresh.isEmpty()) return this
            val known = mapTo(HashSet(), id)
            return map { fresh[id(it)] ?: it } + fresh.values.filter { id(it) !in known }
        }
        val journal = if (c.removed.isEmpty() && c.added.isEmpty()) this.journal else c.removed.fold(this.journal) { acc, e -> acc.withRemoved(e) } + c.added
        return with(
            entries = entries.replaced(c.entries) { it.id },
            people = people.replaced(c.people) { it.id },
            lists = lists.replaced(c.lists) { it.id },
            journal = journal,
        )
    }

    /**
     * Запись на сегодня (без событий журнала — их пишет телефон): с досчитанным переносом и чек-листом текущего повтора —
     * пропущенный повтор начинается с чистого списка, галочки от прежних версий сняты, застрявшая «выполненной»
     * периодическая открыта на сегодняшний повтор. Отставшую от переноса запись правят и показывают через неё:
     * иначе телефон, получив её на прежнем повторе, закроет его как пропущенный и снимет галочки уже вместе с правкой.
     */
    fun rolled(e: EntryEntity, today: Long): EntryEntity {
        val settled = e.revived(today).withoutLeftoverChecks()
        val snapshot = settled.toSnapshot() ?: return settled
        val r = Rollover.apply(snapshot, today, settled.schedule) ?: return settled
        return settled.atOccurrence(r.task)
    }

    fun create(data: PinData, draft: Draft, now: Long): Pair<PinData, String> {
        val id = UUID.randomUUID().toString()
        return data.withChange(TaskEdits.create(draft, now, id)) to id
    }

    /** Быстрое добавление строкой; «@дом» — список (новый создаётся). */
    fun quickAdd(data: PinData, d: QuickDraft, now: Long): Pair<PinData, String> {
        var current = data
        val listId = d.list?.let { name -> listIdFor(current, name, now).also { current = it.first }.second }
        return create(current, Draft(title = d.title, day = d.day, timeMinutes = d.timeMinutes, priority = d.priority, tags = d.tags, listId = listId), now)
    }

    /** Правка — поверх записи на сегодня: смена даты или правила повтора — новый план (исходный день и счётчик переносов сбрасываются). */
    fun update(data: PinData, id: String, draft: Draft, today: Long, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.update(rolled(old, today), draft, now))
    }

    fun delete(data: PinData, id: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.delete(old, now))
    }

    /** Отметить выполнение или снять отметку (как setDone на телефоне). */
    fun setDone(data: PinData, id: String, done: Boolean, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        val c = TaskEdits.setDone(old, done, today, now, if (done) null else lastDone(data, id)) ?: return data
        // Повтор, который уже закрыт следующим, остаётся в прошлом: телефон, приняв запись, закроет его
        // пропуском в журнале и досчитает перенос — как после снятия отметки у себя.
        return data.withChange(c)
    }

    /** Перенести на [day] (как «на завтра» и «на дату» в разборе): у одноразовой — новый исходный день. */
    fun reschedule(data: PinData, id: String, day: Long, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.reschedule(old, day, now))
    }

    /** Задача уходит в планы «когда-нибудь». */
    fun moveToPlans(data: PinData, id: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.moveToPlans(old, now))
    }

    /** Пропустить текущий повтор периодической: в журнал — пропуск, задача — на следующий повтор. */
    fun skipOccurrence(data: PinData, id: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.skipOccurrence(old, today, now) ?: return data)
    }

    /** Новое описание (пункты списка отмечаются прямо в строке задачи) — как всякая правка, поверх записи на сегодня. */
    fun setBody(data: PinData, id: String, body: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.setBody(old, body, now) ?: return data)
    }

    /** Сменить важность (матрица Эйзенхауэра). */
    fun setPriority(data: PinData, id: String, priority: Priority, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.setPriority(old, priority, now))
    }

    /** Записать минуты фокус-таймера в журнал (как на телефоне: событие FOCUS, минуты — в rollovers). */
    fun logFocus(data: PinData, taskId: String?, minutes: Int, startedAt: Long, day: Long): PinData {
        if (minutes <= 0) return data
        val task = taskId?.let(data.byId::get)
        val event = JournalEntity(
            entryId = taskId ?: FOCUS_NO_TASK, event = JournalEvent.FOCUS, day = day, at = startedAt,
            kind = task?.type ?: JournalEvent.FOCUS, priority = task?.priority ?: Priority.NORMAL.level, rollovers = minutes,
        )
        return data.with(journal = data.journal + event)
    }

    /** Фокус без задачи — тот же id, что у телефона. */
    const val FOCUS_NO_TASK = "focus"

    private fun lastDone(data: PinData, id: String): JournalEntity? =
        data.journal.filter { it.entryId == id && it.event == JournalEvent.DONE }.maxByOrNull { it.at }

    fun addAttachment(data: PinData, id: String, name: String, bytes: ByteArray, now: Long): PinData {
        require(bytes.size <= Attachments.MAX_BYTES) { "файл больше 10 МБ" }
        val used = data.blobs.values.sumOf { it.size.toLong() }
        require(used + bytes.size <= Attachments.MAX_TOTAL_BYTES) {
            "вложения уже занимают ${Attachments.megabytes(used)} МБ, а всего в Pin.zip помещается 50 МБ"
        }
        val old = data.byId[id] ?: return data
        val a = Attachment(UUID.randomUUID().toString().take(8), Attachments.safeName(name))
        val list = Attachments.parse(old.attachments) + a
        return data.put(old.copy(attachments = Attachments.format(list), updatedAt = now)).let { it.with(blobs = it.blobs + (a.path to bytes)) }
    }

    fun removeAttachment(data: PinData, id: String, attachmentId: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        val list = Attachments.parse(old.attachments)
        val gone = list.firstOrNull { it.id == attachmentId } ?: return data
        return data.put(old.copy(attachments = Attachments.format(list - gone), updatedAt = now)).let { it.with(blobs = it.blobs - gone.path) }
    }

    // ---------- Люди и дни рождения ----------

    /** День рождения: год может быть неизвестен. */

    /** День рождения человека из его записи BIRTHDAY. */
    fun birthdayOf(data: PinData, personId: String): RecordEdits.Birthday? = RecordEdits.birthdayOf(data.entries, personId)

    /** Сохранить человека и его день рождения (null — без дня рождения). */
    fun savePerson(
        data: PinData, id: String?, name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>, today: Long, now: Long,
    ): Pair<PinData, String> {
        val (c, personId) =
            RecordEdits.savePerson(peopleBook(data), id, name, relation, note, birthday, remindDays, today, now) { UUID.randomUUID().toString() }
        return data.withChange(c) to personId
    }

    /** Удалить человека вместе с его днём рождения и подарками (пометкой). */
    fun deletePerson(data: PinData, id: String, now: Long): PinData {
        val person = data.people.firstOrNull { it.id == id } ?: return data
        return data.withChange(RecordEdits.deletePerson(person, data.entries.filter { it.personId == id }, now))
    }

    private fun peopleBook(data: PinData) = RecordEdits.PeopleBook(data.people, data.entries)

    /** Имя → есть ли день рождения: для плана импорта. */
    fun peopleBirthdays(data: PinData): Map<String, Boolean> = RecordEdits.peopleBirthdays(peopleBook(data))

    /** Люди для «Поделиться»: имя, категория, заметка, день рождения и напоминания. */
    fun sharedPeople(data: PinData, ids: Collection<String>): List<SharedPerson> = RecordEdits.sharedPeople(peopleBook(data), ids)

    /** Добавить выбранных людей из файла по плану [PeopleImport.plan]: новых — целиком, у своих — только день рождения. */
    fun importPeople(data: PinData, items: List<SharedPerson>, today: Long, now: Long): Pair<PinData, Int> {
        val (c, done) = RecordEdits.importPeople(peopleBook(data), items, today, now) { UUID.randomUUID().toString() }
        return data.withChange(c) to done
    }

    // ---------- Подарки ----------


    fun saveGift(data: PinData, id: String?, gift: RecordEdits.GiftDraft, now: Long): Pair<PinData, String> {
        val giftId = id ?: UUID.randomUUID().toString()
        return data.withChange(RecordEdits.saveGift(data.byId[giftId], giftId, gift, now)) to giftId
    }

    fun setGiftStatus(data: PinData, id: String, status: GiftStatus, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(RecordEdits.setGiftStatus(old, status, now))
    }

    // ---------- Праздники ----------

    /** Свой праздник (или правка своего): дата каждый год. Дни напоминания — как на телефоне, по умолчанию за день. */
    fun saveHoliday(
        data: PinData, id: String?, title: String, month: Int, day: Int, today: Long, now: Long, remindDays: List<Int> = listOf(1),
    ): PinData {
        val holidayId = id ?: UUID.randomUUID().toString()
        return data.withChange(RecordEdits.saveHoliday(id?.let(data.byId::get), holidayId, title, month, day, remindDays, today, now))
    }

    /** Включить или выключить запись (праздник): данные остаются. */
    fun setDisabled(data: PinData, id: String, disabled: Boolean, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(RecordEdits.setDisabled(old, disabled, now))
    }

    /** Встроенные праздники РФ, которых ещё нет в файле (те же id, поэтому телефон не задвоит). Выключенные не трогаются. */
    fun seedHolidays(data: PinData, today: Long, now: Long): PinData =
        data.withChange(RecordEdits.seedHolidays(data.byId.keys, today, now))

    // ---------- Списки ----------

    fun saveList(data: PinData, id: String?, name: String, color: ListColor, now: Long): Pair<PinData, String> {
        val listId = id ?: UUID.randomUUID().toString()
        val c = RecordEdits.saveList(data.lists.firstOrNull { it.id == listId }, listId, name, color, data.lists.maxOfOrNull { it.sortOrder } ?: -1, now)
        return data.withChange(c) to listId
    }

    /** Список по имени из «@дом»: похожий существующий или новый. */
    fun listIdFor(data: PinData, name: String, now: Long): Pair<PinData, String> {
        val (c, id) = RecordEdits.listIdFor(data.lists, name, now) { UUID.randomUUID().toString() }
        return data.withChange(c) to id
    }

    /** Удалить список: задачи остаются, только без списка. */
    fun deleteList(data: PinData, id: String, now: Long): PinData {
        val old = data.lists.firstOrNull { it.id == id } ?: return data
        return data.withChange(RecordEdits.deleteList(old, data.entries.filter { it.listId == id }, now))
    }

    // ---------- Планы ----------

    fun savePlan(data: PinData, id: String?, title: String, body: String, scope: PlanScope, tags: List<String>, now: Long): Pair<PinData, String> {
        val planId = id ?: UUID.randomUUID().toString()
        return data.withChange(RecordEdits.savePlan(data.byId[planId], planId, title, body, scope, tags, now)) to planId
    }

    /** Важная дата или период ([end] — последний день; null — один день), как saveMoment на телефоне. */
    fun saveMoment(
        data: PinData, id: String?, title: String, body: String, day: Long, end: Long?, tags: List<String>, now: Long, group: String? = null,
        ongoing: Boolean = false,
        remind: com.sonnik.pin.engine.Moments.Remind? = null,
    ): Pair<PinData, String> {
        val momentId = id ?: UUID.randomUUID().toString()
        return data.put(momentEntry(data.byId[momentId], momentId, title, body, day, end, Tags.normalize(tags), now, group, ongoing, remind)) to momentId
    }

    /** План становится одноразовой задачей на [day] (запись та же — история и id сохраняются). */
    fun planToTask(data: PinData, id: String, day: Long, timeMinutes: Int?, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.planToTask(old, day, timeMinutes, now))
    }

    // ---------- Привычки ----------

    /** Создать или изменить привычку; [rule] = null — каждый день. Новая ведётся с сегодняшнего дня. */
    fun saveHabit(data: PinData, id: String?, title: String, rule: RepeatRule?, remindAt: Int?, today: Long, now: Long): Pair<PinData, String> {
        val habitId = id ?: UUID.randomUUID().toString()
        val old = data.byId[habitId]
        val habit = (old ?: EntryEntity(id = habitId, type = EntryType.HABIT.name, title = "", repeatAnchor = today, createdAt = now, updatedAt = now))
            .copy(title = title.trim(), repeatRule = rule?.let { RepeatRule.format(it) }, timeMinutes = remindAt, updatedAt = now)
        return data.put(habit) to habitId
    }

    /** Отметить привычку за [day] или снять отметку. Будущие дни не отмечаются. */
    fun toggleHabit(data: PinData, id: String, day: Long, today: Long, now: Long): PinData {
        if (day > today) return data
        val habit = data.byId[id] ?: return data
        val existing = data.journal.firstOrNull { it.entryId == id && it.event == JournalEvent.DONE && it.day == day }
        val journal = if (existing != null) {
            data.journal.withRemoved(existing)
        } else {
            data.journal + JournalEntity(
                entryId = id,
                event = JournalEvent.DONE,
                day = day,
                at = now,
                kind = EntryType.HABIT.name,
                priority = habit.priority,
                rollovers = 0,
                onTime = day == today,
                occurrenceDay = day,
            )
        }
        return PinData(data.entries, data.people, data.lists, journal, data.blobs)
    }

    /**
     * Слияние с тем, что сейчас лежит в файле (телефон мог успеть записать своё): запись, человек и список —
     * у кого `updated` новее; журнал — без дублей; вложения — все.
     */
    fun merge(local: PinData, file: PinData): PinData {
        fun <T> pick(a: List<T>, b: List<T>, id: (T) -> String, updated: (T) -> Long): List<T> {
            val result = LinkedHashMap<String, T>()
            for (x in a + b) {
                val prev = result[id(x)]
                if (prev == null || updated(x) > updated(prev)) result[id(x)] = x
            }
            return result.values.toList()
        }
        // Снятые отметки («надгробия») убирают свои события, откуда бы те ни пришли.
        val journal = MdFiles.purgeRemoved(local.journal + file.journal)
        return PinData(
            entries = pick(local.entries, file.entries, { it.id }, { it.updatedAt }),
            people = pick(local.people, file.people, { it.id }, { it.updatedAt }),
            lists = pick(local.lists, file.lists, { it.id }, { it.updatedAt }),
            journal = journal,
            blobs = file.blobs + local.blobs,
        )
    }

    /** Снять событие: оно уходит, вместо него — «надгробие», чтобы снятие доехало до других устройств. */
    private fun List<JournalEntity>.withRemoved(e: JournalEntity): List<JournalEntity> =
        (this - e) + e.copy(event = JournalEvent.removed(e.event), onTime = false)

    /** Архив Pin.zip: те же файлы и порядок, что пишет телефон, и вложения неудалённых записей. */
    fun toBytes(data: PinData, zone: ZoneId): ByteArray {
        val files = MdFiles.export(data.entries, data.people, data.journal, zone, includeDeleted = true, lists = data.lists)
        val wanted = data.entries.filter { !it.deleted }.flatMap { Attachments.parse(it.attachments) }.mapTo(HashSet()) { it.path }
        return Archive.toBytes(files, data.blobs.filterKeys { it in wanted }.toList())
    }
}
