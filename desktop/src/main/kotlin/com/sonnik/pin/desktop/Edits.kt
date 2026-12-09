package com.sonnik.pin.desktop

import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.Change
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskEdits
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.atOccurrence
import com.sonnik.pin.data.revived
import com.sonnik.pin.data.withoutLeftoverChecks
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.PeopleImport
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import java.time.ZoneId
import java.util.UUID

/** Задача из окна правки — та же, что на телефоне. */
typealias Draft = TaskDraft

/**
 * Правки на компьютере. Правила общие с телефоном ([TaskEdits], [RecordEdits] — «что есть → что записать»); здесь
 * остаётся обстановка Windows: результат применяется к данным в памяти, а изменяемая запись прежде приводится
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

    /**
     * Черновик, с которым открывается правка (и который уходит на лист по «Печать…» из меню строки): запись на сегодняшнем дне,
     * как её показывает карточка; задача без дня открывается на [today] — как на телефоне.
     */
    fun draftOf(e: EntryEntity, today: Long): Draft = Draft.of(rolled(e, today), today)

    fun create(data: PinData, draft: Draft, now: Long): Pair<PinData, String> {
        val id = UUID.randomUUID().toString()
        return data.withChange(TaskEdits.create(draft, now, id)) to id
    }

    /** Быстрое добавление строкой; «@дом» — список (новый создаётся). */
    fun quickAdd(data: PinData, d: QuickDraft, now: Long): Pair<PinData, String> {
        val (c, id) = TaskEdits.quickAdd(data.lists, d, "", now) { UUID.randomUUID().toString() }
        return data.withChange(c) to id
    }

    /** Правка — поверх записи на сегодня: смена даты или правила повтора — новый план (исходный день и счётчик переносов сбрасываются). */
    fun update(data: PinData, id: String, draft: Draft, today: Long, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.update(rolled(old, today), draft, today, now))
    }

    /**
     * «Выполнено» / «Вернуть в работу» из окна правки — одной записью: сперва набранное ([draft]; null — поля не трогали),
     * затем отметка уже по сохранённой записи. Когда черновик не менялся, запись не правится: снятие отметки с выполненного
     * повтора возвращает его галочки, только если с отметки запись не меняли.
     */
    fun saveAndToggle(data: PinData, id: String, draft: Draft?, done: Boolean, today: Long, now: Long): PinData {
        val saved = if (draft == null) data else update(data, id, draft, today, now)
        return setDone(saved, id, done, today, now)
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

    /**
     * «Не получилось выполнить»: разовая закрывается со статусом «Не выполнено», у периодической закрывается только
     * сегодняшний повтор; в журнале — событие «не получилось». Вернуть закрытую в работу — [setDone] с `done = false`.
     */
    fun fail(data: PinData, id: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.fail(old, today, now) ?: return data)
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
        val c = RecordEdits.logFocus(taskId?.let(data.byId::get), taskId, minutes, startedAt, day) ?: return data
        return data.withChange(c)
    }

    /** Фокус без задачи — тот же id, что у телефона. */
    const val FOCUS_NO_TASK = RecordEdits.FOCUS_NO_TASK

    private fun lastDone(data: PinData, id: String): JournalEntity? =
        data.journal.filter { it.entryId == id && it.event == JournalEvent.DONE }.maxByOrNull { it.at }

    fun addAttachment(data: PinData, id: String, name: String, bytes: ByteArray, now: Long): PinData {
        val old = data.byId[id] ?: return data
        val used = data.blobs.values.sumOf { it.size.toLong() }
        val (c, a) = RecordEdits.addAttachment(old, name, bytes.size, used, UUID.randomUUID().toString().take(8), now)
        return data.withChange(c).with(blobs = data.blobs + (a.path to bytes))
    }

    fun removeAttachment(data: PinData, id: String, attachmentId: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        val (c, gone) = RecordEdits.removeAttachment(old, attachmentId, now)
        if (gone == null) return data
        return data.withChange(c).with(blobs = data.blobs - gone.path)
    }

    // ---------- Люди и дни рождения ----------
    /** День рождения человека из его записи BIRTHDAY. */
    fun birthdayOf(data: PinData, personId: String): RecordEdits.Birthday? = RecordEdits.birthdayOf(data.entries, personId)

    /** Сохранить человека и его день рождения (null — без дня рождения). */
    fun savePerson(
        data: PinData, id: String?, name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>, today: Long, now: Long,
    ): Pair<PinData, String> {
        // Записи — чтобы при смене имени переписать «[[Имя]]» в порученных пунктах.
        val (c, personId) =
            RecordEdits.savePerson(peopleBook(data), id, name, relation, note, birthday, remindDays, today, now, { UUID.randomUUID().toString() }, data.entries)
        return data.withChange(c) to personId
    }

    /** Удалить человека: день рождения и подарки удаляются (пометкой), задачи остаются — он снимается с ответственных, другие остаются. */
    fun deletePerson(data: PinData, id: String, now: Long): PinData {
        val person = data.people.firstOrNull { it.id == id } ?: return data
        return data.withChange(RecordEdits.deletePerson(person, data.entries.filter { id in it.personIdList }, now))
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
        val c = RecordEdits.saveMoment(data.byId[momentId], momentId, title, body, day, end, tags, now, group, ongoing, remind)
        return data.withChange(c) to momentId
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
        return data.withChange(RecordEdits.saveHabit(data.byId[habitId], habitId, title, rule, remindAt, today, now)) to habitId
    }

    /** Отметить привычку за [day] или снять отметку. Будущие дни не отмечаются. */
    fun toggleHabit(data: PinData, id: String, day: Long, today: Long, now: Long): PinData {
        if (day > today) return data
        val habit = data.byId[id] ?: return data
        val existing = data.journal.firstOrNull { it.entryId == id && it.event == JournalEvent.DONE && it.day == day }
        return data.withChange(RecordEdits.toggleHabit(habit, day, today, existing, now) ?: return data)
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
