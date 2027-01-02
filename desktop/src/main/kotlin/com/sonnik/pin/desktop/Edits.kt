package com.sonnik.pin.desktop

import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.data.absorb
import com.sonnik.pin.data.removeEvent
import com.sonnik.pin.data.put
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.Change
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.Spouses
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskEdits
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.data.DeletedTargets
import com.sonnik.pin.data.RecordMerge
import com.sonnik.pin.data.SyncConflict
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.settledToday
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.PeopleImport
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskStatus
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

    /**
     * Применить общее правило: записи, люди и списки, снятые события журнала с «надгробиями», новые события.
     * Пустое изменение — те же данные: время записи не двигается, файл не переписывается, «не сохранено» не загорается.
     */
    private fun PinData.withChange(c: Change, settled: EntryEntity? = null, opened: EntryEntity? = null): PinData {
        if (c.isEmpty) return this
        if ((c.added + c.removed).any { it.event == JournalEvent.DONE && it.kind == EntryType.ONE_TIME.name })
            com.sonnik.pin.data.Notebook.reflect(c, entries)
        // Новое встаёт на место прежнего с тем же id или в конец; нетронутое не копируется.
        fun <T> List<T>.replaced(fresh: Map<String, T>, id: (T) -> String): List<T> {
            if (fresh.isEmpty()) return this
            // При обычной правке меняется одна строка. Запоминаем только её id,
            // не строим заново множество всех id архива.
            val replaced = HashSet<String>()
            val result = ArrayList<T>(size + fresh.size)
            for (item in this) {
                val key = id(item)
                val next = fresh[key]
                if (next != null) replaced.add(key)
                result.add(next ?: item)
            }
            for ((key, item) in fresh) if (key !in replaced) result.add(item)
            return result
        }
        // Запись, удалённую на другом устройстве, не правят: правило держит её удалённой, и правка ушла бы молча в надгробие.
        // Воскресить запись правило может (тот же id у человека или дня рождения) — такая не удалена.
        val live = c.entries.filter { (id, e) -> !(e.deleted && byId[id]?.deleted == true) }
        if (live.isEmpty() && c.people.isEmpty() && c.lists.isEmpty() && c.removed.isEmpty() && c.added.isEmpty()) return this
        // Снятые события уходят, вместо каждого — «надгробие». Его кладёт само правило (Change.removeEvent — снятие
        // и надгробие в одном изменении): своего поверх него не добавляем — иначе в журнале лежали бы две строки.
        val journal = when {
            c.removed.isEmpty() && c.added.isEmpty() -> this.journal
            c.removed.isEmpty() -> this.journal + c.added
            else -> {
                val removed = if (c.removed.size == 1) c.removed else c.removed.toHashSet()
                val buried = c.added.filter { JournalEvent.isRemoved(it.event) }.mapTo(HashSet(), MdFiles::removedKey)
                val result = ArrayList<JournalEntity>(this.journal.size + c.added.size)
                this.journal.filterNotTo(result) { it in removed }
                for (event in c.removed) {
                    if (MdFiles.journalKey(event.entryId, event.event, event.day, event.at) !in buried)
                        result.add(event.copy(event = JournalEvent.removed(event.event), onTime = false))
                }
                result.addAll(c.added)
                result
            }
        }
        val saved = live.mapValues { (id, e) ->
            // Досчёт на сегодня сам по себе не является правкой поля «Срок».
            val before = settled?.takeIf { it.id == id } ?: byId[id]
            TaskMerge.edited(before, e, DesktopPrefs.syncWriter, opened)
        }
        return with(
            entries = entries.replaced(saved) { it.id },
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
     * Сам расчёт — общий ([settledToday]): так же запись встаёт на сегодня на «Сегодня» и в списке задач человека.
     */
    fun rolled(e: EntryEntity, today: Long): EntryEntity = e.settledToday(today)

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
        val raw = data.byId[id] ?: return data
        val old = rolled(raw, today)
        val change = TaskEdits.update(old, draft, today, now)
        // Окно пережило ночь. Даже без правок сохранить досчитанный день, не меняя время правки и версию полей.
        if (change.isEmpty && old != raw) change.put(old)
        return data.withChange(change, old)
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
        return data.withChange(TaskEdits.delete(old, now)).dropAttachments(old)
    }

    private fun PinData.dropAttachments(old: EntryEntity): PinData {
        // Один и тот же файл может оставаться в заметке после удаления задачи.
        val gone = TaskMerge.attachments(old).map { it.path }.filter { it in blobs }
            .filterNot { path -> entries.any { e -> !e.deleted && TaskMerge.attachments(e).any { it.path == path } } }
        return if (gone.isEmpty()) this else with(blobs = blobs - gone)
    }

    /** Второе «Выполнено» по той же записи раньше этого срока после предыдущего — двойной щелчок по галочке, а не новое выполнение (то же правило, что в ядре — `TaskEdits.isDoubleDone`). */
    internal const val DONE_REPEAT_GUARD_MS = 1_500L

    internal fun doubleDone(lastDone: JournalEntity?, now: Long): Boolean =
        lastDone != null && now - lastDone.at in 0..DONE_REPEAT_GUARD_MS

    /** Отметить выполнение или снять отметку (как setDone на телефоне). */
    fun setDone(data: PinData, id: String, done: Boolean, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        val last = lastDone(data, id)
        // Второй щелчок по галочке у периодической закрывал бы уже следующий повтор: правка применяется в ту же секунду,
        // и выполнение только что записано в журнале.
        if (done && doubleDone(last, now)) return data
        // Последнее выполнение правилу нужно и при «Выполнено»: по нему ядро узнаёт двойное нажатие.
        val c = TaskEdits.setDone(old, done, today, now, last) ?: return data
        // Повтор, который уже закрыт следующим, остаётся в прошлом: телефон, приняв запись, закроет его
        // пропуском в журнале и досчитает перенос — как после снятия отметки у себя.
        return data.withChange(c, old)
    }

    fun undoTask(data: PinData, before: EntryEntity, after: EntryEntity, added: List<JournalEntity>, now: Long): PinData {
        if (data.byId[after.id] != after || !data.journal.containsAll(added)) return data
        val change = Change().put(before.copy(updatedAt = now))
        added.forEach { change.removeEvent(it) }
        return data.withChange(change)
    }

    /** Переносим показанный в календаре повтор, даже если телефон ещё не досчитал ночь. */
    fun reschedule(data: PinData, id: String, day: Long, now: Long, minute: Int? = null, today: Long? = null, reason: String = ""): PinData {
        val raw = data.byId[id] ?: return data
        val old = if (today != null) rolled(raw, today) else raw
        if (old.deleted || old.disabled || old.entryStatus != TaskStatus.OPEN) return data
        return data.withChange(TaskEdits.reschedule(old, day, now, minute, reason), old)
    }

    /** Как и в Room, сохраняем решение и его причину одной правкой, включая ещё не записанные ночи. */
    fun review(data: PinData, id: String, action: ReviewAction, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        val last = if (action is ReviewAction.Done) lastDone(data, id) else null
        val change = TaskEdits.review(old, action, today, now, last) ?: return data
        val result = data.withChange(change, old)
        return if (action == ReviewAction.Delete) result.dropAttachments(old) else result
    }

    /** Задача уходит в планы «когда-нибудь». */
    fun moveToPlans(data: PinData, id: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.moveToPlans(old, now))
    }

    /** Пропустить текущий повтор периодической: в журнал — пропуск, задача — на следующий повтор. */
    fun skipOccurrence(data: PinData, id: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.skipOccurrence(old, today, now) ?: return data, old)
    }

    /**
     * «Не получилось выполнить»: разовая закрывается со статусом «Не выполнено», у периодической закрывается только
     * сегодняшний повтор; в журнале — событие «не получилось». Вернуть закрытую в работу — [setDone] с `done = false`.
     */
    fun fail(data: PinData, id: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.fail(old, today, now) ?: return data, old)
    }

    /** Новое описание (пункты списка отмечаются прямо в строке задачи) — как всякая правка, поверх записи на сегодня. */
    fun setBody(data: PinData, id: String, body: String, today: Long, now: Long): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.setBody(old, body, now) ?: return data, old)
    }

    /** Сменить важность (матрица Эйзенхауэра). */
    fun setPriority(data: PinData, id: String, priority: Priority, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.setPriority(old, priority, now))
    }

    /**
     * Комментарий — к подпункту [item] или к задаче целиком; пустой текст ничего не меняет. Комментарий принадлежит повтору:
     * [of] — его день, по умолчанию текущий повтор записи на сегодня (у разовой задачи — единственный). Как всякая правка,
     * поверх записи на сегодня.
     */
    fun addComment(data: PinData, id: String, text: String, item: String?, now: Long, today: Long, of: Long? = null): PinData {
        val old = rolled(data.byId[id] ?: return data, today)
        return data.withChange(TaskEdits.addComment(old, text, item, now, of ?: old.commentOccurrence) ?: return data, old)
    }

    /** Удалить комментарий [gone] задачи — какой именно, знает экран (у каждого повтора свои). */
    fun deleteComment(data: PinData, id: String, gone: com.sonnik.pin.engine.TaskComment, now: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.deleteComment(old, gone, now) ?: return data)
    }

    /** «Через 10 мин» в окне напоминаний: у задачи — время, до которого о ней не напоминают (как «+15 мин» на телефоне). */
    fun snooze(data: PinData, id: String, until: Long): PinData {
        val old = data.byId[id] ?: return data
        return data.withChange(TaskEdits.snooze(old, until))
    }

    /** Записать минуты фокус-таймера в журнал (как на телефоне: событие FOCUS, минуты — в rollovers). */
    fun logFocus(data: PinData, taskId: String?, minutes: Int, startedAt: Long, day: Long): PinData {
        val c = RecordEdits.logFocus(taskId?.let(data.byId::get), taskId, minutes, startedAt, day) ?: return data
        return data.withChange(c)
    }

    private fun lastDone(data: PinData, id: String): JournalEntity? =
        data.journal.filter { it.entryId == id && it.event == JournalEvent.DONE }.maxByOrNull { it.at }

    fun addAttachment(data: PinData, id: String, name: String, bytes: ByteArray, now: Long): PinData {
        val old = data.byId[id] ?: return data
        // Лимит — по тому, что реально лежит в архиве: вложения неудалённых записей. Удалённые туда не пишутся.
        val used = wantedAttachments(data.entries).sumOf { data.blob(it)?.size?.toLong() ?: 0L }
        val (c, a) = RecordEdits.addAttachment(old, name, bytes.size, used, UUID.randomUUID().toString().take(8), now)
        return data.withChange(c).with(blobs = data.blobs + (a.path to bytes))
    }

    fun removeAttachment(data: PinData, id: String, attachmentId: String, now: Long): PinData {
        val old = data.byId[id] ?: return data
        val (c, gone) = RecordEdits.removeAttachment(old, attachmentId, now)
        if (gone == null) return data
        val next = data.withChange(c)
        return if (next.entries.any { !it.deleted && gone in TaskMerge.attachments(it) }) next else next.with(blobs = data.blobs - gone.path)
    }

    // ---------- Люди и дни рождения ----------
    /** День рождения человека из его записи BIRTHDAY. */
    fun birthdayOf(data: PinData, personId: String): RecordEdits.Birthday? = RecordEdits.birthdayOf(data.entries, personId)

    /** Сохранить человека и его день рождения (null — без дня рождения). */
    fun savePerson(
        data: PinData, id: String?, name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>, today: Long, now: Long,
        contacts: ContactDraft? = null,
    ): Pair<PinData, String> {
        // Записи — чтобы при смене имени переписать «[[Имя]]» в порученных пунктах.
        val (c, personId) =
            RecordEdits.savePerson(peopleBook(data), id, name, relation, note, birthday, remindDays, today, now, { UUID.randomUUID().toString() }, data.entries, contacts)
        return data.withChange(c) to personId
    }

    /** Удалить человека: день рождения и подарки удаляются (пометкой), задачи остаются — он снимается с ответственных, другие остаются. */
    fun deletePerson(data: PinData, id: String, now: Long): PinData {
        val person = data.people.firstOrNull { it.id == id } ?: return data
        return data.withChange(RecordEdits.deletePerson(person, data.entries, now, data.people))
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

    // ---------- Импорт из других планировщиков ----------

    /**
     * Задачи, важные даты и списки из выгрузки Todoist или TickTick либо из календаря `.ics` (прочитанное — [ImportReport]
     * от `PlannersImport`) — общим правилом ([ImportEdits.apply]), без людей. «Уже было» считается по всем записям [data],
     * включая удалённые: удалённое после прошлого импорта снова не заводится. Возвращает новые данные и итог; проба для
     * предпросмотра — тот же вызов без `store.commit`: прежние данные не меняются, а пустое изменение даёт те же данные.
     */
    fun importPlanners(
        data: PinData, report: com.sonnik.pin.engine.ImportReport, includeDone: Boolean, today: Long, now: Long, zone: ZoneId,
    ): Pair<PinData, com.sonnik.pin.data.ImportTotals> {
        val (c, totals) = com.sonnik.pin.data.ImportEdits.apply(
            report, data.lists, today, now, zone, { UUID.randomUUID().toString() }, includeDone,
            existing = com.sonnik.pin.data.ImportEdits.sourceKeys(data.entries),
        )
        return data.withChange(c) to totals
    }

    // ---------- Подарки ----------


    fun saveGift(data: PinData, id: String?, gift: RecordEdits.GiftDraft, now: Long): Pair<PinData, String> {
        val giftId = id ?: UUID.randomUUID().toString()
        val old = data.byId[giftId]
        RecordEdits.checkGift(id, old, data.people.firstOrNull { it.id == gift.personId })
        return data.withChange(RecordEdits.saveGift(old, giftId, gift, now)) to giftId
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

    internal fun importChatNotes(data: PinData, notes: List<com.sonnik.pin.data.ChatNote>, now: Long): Pair<PinData, Int> {
        val change = com.sonnik.pin.data.ChatNotes.additions(notes, data.byId.keys, now)
        return data.withChange(change) to change.entries.size
    }

    fun saveNote(data: PinData, edit: com.sonnik.pin.data.NoteEdit, now: Long, today: Long = currentDay()): PinData {
        val old = data.byId[edit.id]
        val change = com.sonnik.pin.data.Notebook.save(old, edit, now)
        if (change.isEmpty) return data
        if (edit.purge && old != null) return data.withChange(change).dropAttachments(old)
        val check = edit.check
        val task = check?.let { data.byId[it.id]?.takeIf(it::matches)?.let { e -> rolled(e, today) } }
        if (check != null && task != null) {
            TaskEdits.setDone(task, check.done, today, now, lastDone(data, task.id))?.let(change::absorb)
        }
        return data.withChange(change, settled = task, opened = edit.opened(old))
    }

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
    fun saveHabit(data: PinData, id: String?, title: String, rule: RepeatRule?, remindAt: Int?, today: Long, now: Long, design: com.sonnik.pin.data.HabitDesign? = null): Pair<PinData, String> {
        val habitId = id ?: UUID.randomUUID().toString()
        return data.withChange(RecordEdits.saveHabit(data.byId[habitId], habitId, title, rule, remindAt, today, now, design)) to habitId
    }

    fun pauseHabit(data: PinData, id: String, days: Int, today: Long, now: Long): PinData {
        val habit = data.byId[id] ?: return data
        return data.withChange(RecordEdits.pauseHabit(habit, today, days, now) ?: return data)
    }

    /** Отметить привычку за [day] или снять отметку. Будущие дни не отмечаются. */
    fun toggleHabit(data: PinData, id: String, day: Long, today: Long, now: Long): PinData {
        if (day > today) return data
        val habit = data.byId[id] ?: return data
        val existing = data.journal.firstOrNull { it.entryId == id && it.event == JournalEvent.DONE && it.day == day }
        return data.withChange(RecordEdits.toggleHabit(habit, day, today, existing, now) ?: return data)
    }

    fun resolveConflict(data: PinData, conflict: SyncConflict, index: Int, now: Long): PinData {
        if (conflict is RecordMerge.Conflict) {
            val change = RecordMerge.resolve(conflict, index, now,
                data.people.find { it.id == conflict.id }, data.lists.find { it.id == conflict.id }) ?: return data
            return data.withChange(change)
        }
        if (conflict !is TaskMerge.Conflict) return data
        val current = data.byId[conflict.id] ?: return data
        val selected = TaskMerge.resolve(current, conflict, index, DesktopPrefs.syncWriter, now) ?: return data
        val resolved = DeletedTargets(data.people, data.lists).detach(selected)
        return data.with(entries = data.entries.map { if (it.id == current.id) resolved else it })
    }

    /**
     * Диск может заменить файл после успешной записи на ПК. Возвращаем пропущенные правки тех же задач, людей и списков,
     * не добавляя отсутствующие в новом файле записи из старой копии.
     */
    fun reconcile(file: PinData, previous: PinData): PinData {
        val changed = mutableSetOf<String>()
        val entries = file.entries.map { e ->
            val local = previous.byId[e.id] ?: return@map e
            if (local == e) return@map e
            // Диск может прислать и исходную задачу до первой правки. У неё ещё нет версий полей.
            val baseline = TaskMerge.eligible(local) && TaskMerge.eligible(e) && local.updatedAt >= e.updatedAt &&
                local.extra?.contains(TaskMerge.KEY) == true && e.extra?.contains(TaskMerge.KEY) != true
            val merged = if (baseline) local else TaskMerge.merge(e, local) ?: return@map e
            if (merged.extra == e.extra) return@map e
            changed += e.id
            merged
        }
        val oldPeople = previous.people.associateBy { it.id }
        val oldLists = previous.lists.associateBy { it.id }
        val people = Spouses.reconcile(file.people.map { RecordMerge.person(oldPeople[it.id], it) })
        val lists = file.lists.map { RecordMerge.list(oldLists[it.id], it) }
        val clean = DeletedTargets(people, lists).clean(entries)
        if (changed.isEmpty()) {
            if (people == file.people && lists == file.lists && clean == file.entries) return file
            return file.with(people = people, lists = lists, entries = clean)
        }
        val wanted = wantedAttachments(clean).mapTo(HashSet()) { it.path }
        val events = previous.journal.filter { it.entryId in changed }
        return file.with(
            entries = clean,
            people = people,
            lists = lists,
            journal = MdFiles.mergeJournal(file.journal + events),
            blobs = (previous.blobs + file.blobs).filterKeys { it in wanted },
        )
    }

    /**
     * Слияние с тем, что сейчас лежит в файле: задачи по полям, остальные записи, люди и списки —
     * у кого `updated` новее; журнал — без дублей и с одним выполнением на повтор; вложения — все нужные живым записям.
     */
    fun merge(local: PinData, file: PinData): PinData {
        fun <T> union(a: List<T>, b: List<T>, id: (T) -> String, combine: (T?, T) -> T): List<T> {
            val result = a.associateByTo(linkedMapOf(), id)
            for (incoming in b) {
                val key = id(incoming)
                result[key] = combine(result[key], incoming)
            }
            return result.values.toList()
        }
        val people = Spouses.reconcile(union(local.people, file.people, { it.id }, RecordMerge::person))
        val lists = union(local.lists, file.lists, { it.id }, RecordMerge::list)
        val entries = union(local.entries, file.entries, { it.id }) { a, b ->
            if (a == null) b else TaskMerge.merge(a, b) ?: if (a.updatedAt >= b.updatedAt) a else b
        }
        val clean = DeletedTargets(people, lists).clean(entries)
        // У отметки журнал — прежние события и новая строка. Даже при совпадении начала
        // оставляем проверку отмен и конфликтов внутри самого журнала.
        val history = if (local.journal === file.journal ||
            (local.journal.size >= file.journal.size && local.journal.subList(0, file.journal.size) == file.journal)
        ) local.journal else local.journal + file.journal
        val blobs = if (local.blobs.isEmpty() && file.blobs.isEmpty()) emptyMap() else {
            val wanted = wantedAttachments(clean).mapTo(HashSet()) { it.path }
            (file.blobs + local.blobs).filterKeys { it in wanted }
        }
        return PinData(
            entries = clean,
            people = people,
            lists = lists,
            journal = MdFiles.mergeJournal(history),
            blobs = blobs,
        )
    }

    /** Вложения неудалённых записей — то, что попадает в архив ([toBytes]) и занимает его лимит. */
    private fun wantedAttachments(entries: List<EntryEntity>): List<Attachment> =
        entries.filter { !it.deleted }.flatMap(TaskMerge::attachments).distinctBy { it.path }

    /** Архив Pin.zip: те же файлы и порядок, что пишет телефон, и вложения неудалённых записей. */
    fun toBytes(data: PinData, zone: ZoneId): ByteArray {
        val files = MdFiles.export(data.entries, data.people, data.journal, zone, includeDeleted = true, lists = data.lists)
        if (data.blobs.isEmpty()) return Archive.toBytes(files)
        val wanted = wantedAttachments(data.entries).mapTo(HashSet()) { it.path }
        return Archive.toBytes(files, data.blobs.filterKeys { it in wanted }.toList())
    }
}
