package com.sonnik.pin.data

import com.sonnik.pin.engine.reminderKey
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.sonnik.pin.engine.PeopleImport
import com.sonnik.pin.engine.SharedPerson
import androidx.room.withTransaction
import com.sonnik.pin.engine.DayStat
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.Stats
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.engine.GiftInfo
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.HabitAlarm
import com.sonnik.pin.engine.History
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.JournalTable
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Occasion
import com.sonnik.pin.engine.OccasionNotice
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.LogicalDay
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.Clock
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Данные на телефоне: источник истины — Room. Правила правок общие с Windows ([TaskEdits]); здесь остаётся
 * обстановка телефона: транзакция, время изменения, досчёт переноса после правки и уведомления.
 */
class PinRepository(
    private val db: PinDatabase,
    /** Папка вложений (на телефоне — files/attachments); null — вложения не хранятся (тесты без файлов). */
    private val attachmentsDir: java.io.File? = null,
    private val writer: String = "a-" + UUID.randomUUID(),
    private val clock: () -> Clock = { Clock.systemDefaultZone() },
) {
    private val entries = db.entries()
    private val journal = db.journal()
    private val settingsDao = db.settings()
    private val peopleDao = db.people()
    private val listDao = db.lists()

    /** Вызывается после любого изменения данных — переставить уведомления, обновить виджет. */
    var onChanged: (() -> Unit)? = null

    val datedEntries: Flow<List<EntryEntity>> = entries.observeDated()

    val allEntries: Flow<List<EntryEntity>> = entries.observeAll()

    val people: Flow<List<PersonEntity>> = peopleDao.observe()

    val journalAll: Flow<List<JournalEntity>> = journal.observeAll()

    /** Журнал с дня [from]: для «Итогов» и фокуса — весь журнал не нужен, он растёт бесконечно. */
    fun journalSince(from: Long): Flow<List<JournalEntity>> = journal.observeSince(from)

    val lists: Flow<List<ListEntity>> = listDao.observe()

    /** Для текущей и лучшей серий нужны отметки с начала ведения привычки. */
    val habitMarks = journal.observeHabitDoneSince(Long.MIN_VALUE).map {
        RecordEdits.habitMarks(it, clock().zone)
    }

    /** Отметки привычек: id → дни. Учитываются дни начиная с [from]. */
    fun habitDoneSince(from: Long): Flow<Map<String, Set<Long>>> = journal.observeHabitDoneSince(from).map { list ->
        list.groupBy({ it.entryId }, { it.day }).mapValues { it.value.toSet() }
    }

    val habitDone: Flow<Map<String, Set<Long>>> = habitDoneSince(Long.MIN_VALUE)

    // distinctUntilChanged: строка настроек одна на всё, и служебные записи в неё не должны перезапускать тяжёлый расчёт экрана.
    val settings: Flow<SettingsEntity> = settingsDao.observe().map { it ?: SettingsEntity() }.distinctUntilChanged()

    fun doneBetween(from: Long, to: Long): Flow<List<JournalEntity>> = journal.observeDone(from, to)

    suspend fun settings(): SettingsEntity = settingsDao.get() ?: SettingsEntity()

    /** Чтение и запись строки настроек — одной транзакцией: строка одна на всё, и две правки подряд не должны затирать друг друга. */
    suspend fun updateSettings(change: (SettingsEntity) -> SettingsEntity) {
        db.withTransaction { settingsDao.put(change(settings())) }
        onChanged?.invoke()
    }

    /** Служебные отметки (когда что показано) — без [onChanged], чтобы не зациклить уведомления. Тоже транзакцией. */
    suspend fun updateSettingsQuietly(change: (SettingsEntity) -> SettingsEntity) {
        db.withTransaction { settingsDao.put(change(settings())) }
    }

    suspend fun logicalDay(): LogicalDay = LogicalDay(clock(), settings().dayBoundaryMinutes)

    fun now(): Long = clock().millis()

    /**
     * Часы и пояс логического дня. Их же передают разбору чужого файла и сборке календаря: «завтра» в выгрузке считается
     * от того же момента и в том же поясе, что и сегодняшний день, иначе файл, прочитанный у границы дня, ставил бы задачи
     * на день раньше или позже.
     */
    fun dayClock(): Clock = clock()

    private suspend fun touch(at: Long = now()) {
        settingsDao.put(settings().copy(lastChangedAt = at))
    }

    /** Открытые записи с датой — для напоминаний. */
    suspend fun openDated(): List<EntryEntity> = entries.openDated()

    /** Все неудалённые записи — один снимок на цикл обновления (уведомления, поводы, важные даты). */
    suspend fun allEntries(): List<EntryEntity> = entries.all()

    suspend fun doneCount(day: Long): Int = entries.doneCount(day)

    /**
     * Досчитывает перенос невыполненных задач до сегодняшнего дня. Безопасно вызывать сколько угодно раз.
     * Другой повтор периодической задачи начинается с чистым списком в описании; заодно снимаются галочки,
     * унесённые на новый повтор прежними версиями (см. [withoutLeftoverChecks]), и открываются периодические,
     * застрявшие «выполненными» (см. [revived]).
     * @return сколько записей изменилось — перенесено или поправлено этими расчётами.
     */
    suspend fun rollover(): Int {
        val moved = db.withTransaction {
            val day = logicalDay()
            val today = day.today()
            // Зависшие «выполненными» периодические открываются на сегодняшний повтор — тем же расчётом, без правки времени.
            val revived = entries.doneRecurring().mapNotNull { e -> e.revived(today).takeIf { it != e } }
            if (revived.isNotEmpty()) entries.upsertAll(revived)
            val stale = entries.openBefore(today)
            val byId = stale.associateBy { it.id }
            val results = Rollover.applyAll(stale.mapNotNull { it.toSnapshot() }, today) { byId[it.id]?.schedule }
            val at = now()
            if (results.isNotEmpty()) {
                entries.upsertAll(
                    results.map { r ->
                        // Время изменения не трогаем: перенос — расчёт, который каждое устройство повторяет само.
                        // Иначе ночной перенос «новее» правки, сделанной вечером на другом устройстве, и затирает её.
                        byId.getValue(r.task.id).atOccurrence(r.task)
                    },
                )
                // Журнал: событие на каждую ночь и на каждый повтор, закрытый следующим. События детерминированы (ключ — запись,
                // тип, день и момент границы), поэтому уже записанные не вставляются вторично: иначе возврат задачи
                // на прошедший день (редактор, «На дату» в разборе) считал бы те же ночи ещё раз — и в «Итогах» перенос удваивался.
                val events = results.flatMap { r -> byId.getValue(r.task.id).rolloverEvents(r, day::startOf) }
                val ids = results.map { it.task.id }
                val known = HashSet<String>()
                val since = today - Rollover.MAX_BACKFILL_NIGHTS - 1
                for (chunk in ids.chunked(500)) journal.rolloverEventsOf(chunk, since).forEach { known += MdFiles.journalKey(it.entryId, it.event, it.day, it.at) }
                val fresh = events.filter { known.add(MdFiles.journalKey(it.entryId, it.event, it.day, it.at)) }
                if (fresh.isNotEmpty()) journal.insertAll(fresh)
            }
            // Галочки, унесённые на новый повтор прежними версиями, снимаются тем же расчётом — без правки времени.
            val settled = entries.openWithoutCompletedBody().mapNotNull { e -> e.withoutLeftoverChecks().takeIf { it != e } }
            if (settled.isNotEmpty()) entries.upsertAll(settled)
            val changed = results.isNotEmpty() || settled.isNotEmpty() || revived.isNotEmpty()
            // Строку настроек пишет только реальное изменение или смена дня: запись в таблицу перезапускает поток настроек,
            // а по нему — весь расчёт экрана. Перенос запускается после каждой правки и каждой отрисовки виджета.
            val s = settings()
            if (changed || s.lastRolloverDay != today) {
                settingsDao.put(s.copy(lastRolloverDay = today, lastChangedAt = if (changed) at else s.lastChangedAt))
            }
            results.size + settled.size + revived.size
        }
        if (moved > 0) onChanged?.invoke()
        return moved
    }

    suspend fun get(id: String): EntryEntity? = entries.get(id)

    /** История повторов периодической задачи — выполнения и пропуски из журнала, новые сверху. */
    fun history(entryId: String): Flow<OccurrenceHistory> =
        journal.observeHistory(entryId).map { list -> History.build(list.map { it.toStatEvent() }) }

    /** Применить общее правило в транзакции: записи, люди, списки, снятые события журнала, новые события. */
    private suspend fun apply(c: Change, opened: EntryEntity? = null): Map<String, EntryEntity> {
        val ids = c.entries.values.filter(TaskMerge::eligible).map { it.id }
        val previous = ids.chunked(500).flatMap { entries.byIds(it) }.associateBy { it.id }
        val saved = c.entries.mapValues { (id, e) -> TaskMerge.edited(previous[id], e, writer, opened) }
        if (saved.isNotEmpty()) entries.upsertAll(saved.values.toList())
        for (p in c.people.values) peopleDao.upsert(p)
        for (l in c.lists.values) listDao.upsert(l)
        for (e in c.removed) journal.deleteById(e.id)
        if (c.added.isNotEmpty()) journal.insertAll(c.added)
        return saved
    }

    suspend fun resolveConflict(conflict: TaskMerge.Conflict, index: Int): Boolean {
        val saved = db.withTransaction {
            val current = entries.get(conflict.id) ?: return@withTransaction false
            val at = now()
            val resolved = TaskMerge.resolve(current, conflict, index, writer, at) ?: return@withTransaction false
            entries.upsert(resolved)
            // Выбор в ту же миллисекунду тоже меняет отпечаток архива.
            touch(maxOf(at, settings().lastChangedAt + 1))
            true
        }
        if (saved) {
            rollover()
            onChanged?.invoke()
        }
        return saved
    }

    suspend fun create(draft: TaskDraft): String {
        val at = now()
        val id = UUID.randomUUID().toString()
        db.withTransaction {
            apply(TaskEdits.create(draft, at, id))
            touch(at)
        }
        onChanged?.invoke()
        return id
    }

    /** Быстрое добавление одной строкой: «@дом» кладёт в список (создаёт, если такого нет); [body] — описание (из «Поделиться»). */
    suspend fun quickAdd(d: com.sonnik.pin.engine.QuickDraft, body: String = ""): String {
        val at = now()
        val id = db.withTransaction {
            val (c, id) = TaskEdits.quickAdd(listDao.allWithDeleted(), d, body, at) { UUID.randomUUID().toString() }
            apply(c)
            touch(at)
            id
        }
        onChanged?.invoke()
        return id
    }

    /** Правка из редактора: смена дня или правила повтора — новый план (правило общее, [TaskEdits.update]). */
    suspend fun update(id: String, draft: TaskDraft): Pair<EntryEntity, EntryEntity>? {
        var move: Pair<EntryEntity, EntryEntity>? = null
        val today = logicalDay().today()
        var changed = false
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            if (old.deleted) return@withTransaction
            val c = TaskEdits.update(old, draft.rebased(old), today, at)
            val saved = apply(c, draft.opened)
            saved[id]?.let { next ->
                if (old.dueDay != next.dueDay && next.entryStatus == TaskStatus.OPEN && next.dueDay != null && next.dueDay >= today) {
                    move = TaskEdits.beforeDateEdit(old, next) to next
                }
            }
            // Сохранение без изменений: ни записи, ни отметки времени, ни пересборки экрана и файла.
            if (!c.isEmpty) {
                touch(at)
                changed = true
            }
        }
        if (changed) rollover()
        onChanged?.invoke()
        return move
    }

    suspend fun delete(id: String) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.delete(old, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    /**
     * Отметить выполнение или снять отметку (см. [TaskEdits.setDone]). У периодической задачи выполнение закрывает
     * текущий повтор и ставит следующий; снятие отметки возвращает выполненный повтор.
     */
    private fun EntryEntity.matchesNotice(expected: String) =
        !deleted && !disabled && entryStatus == TaskStatus.OPEN && toSnapshot()?.reminderKey == expected

    suspend fun setDone(id: String, done: Boolean, expected: String? = null) {
        val changed = db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction false
            if (expected != null && !old.matchesNotice(expected)) return@withTransaction false
            val day = logicalDay().today()
            val at = markAt(id, day)
            // Последнее выполнение из журнала: для снятия отметки и для защиты от двойного нажатия ([TaskEdits.isDoubleDone]).
            val c = TaskEdits.setDone(old, done, day, at, journal.lastDone(id)) ?: return@withTransaction false
            apply(c)
            touch(at)
            true
        }
        if (changed) {
            rollover()
            onChanged?.invoke()
        }
    }

    /**
     * Черновик редактора и отметка «выполнено» — одной транзакцией: у периодической задачи в `completedBody` уходит уже
     * поправленное описание, и подписчики не видят состояния «правка записана, отметки ещё нет».
     */
    suspend fun saveAndToggle(id: String, draft: TaskDraft?, done: Boolean) {
        val changed = db.withTransaction {
            val at = now()
            var any = false
            val old = entries.get(id) ?: return@withTransaction false
            if (old.deleted) return@withTransaction false
            val opened = draft?.opened
            // Сохраняем введённый текст, но отметка из старой формы не закрывает новый повтор.
            val occurrenceChanged = opened != null && opened.schedule != null &&
                (old.schedule == null || (opened.originalDay ?: opened.dueDay) != (old.originalDay ?: old.dueDay))
            if (draft != null) {
                val c = TaskEdits.update(old, draft.rebased(old), logicalDay().today(), at)
                if (!c.isEmpty) {
                    apply(c, draft.opened)
                    touch(at)
                    any = true
                }
            }
            if (occurrenceChanged) return@withTransaction any
            val current = if (any) entries.get(id) ?: return@withTransaction any else old
            val day = logicalDay().today()
            val mark = markAt(id, day)
            val c = TaskEdits.setDone(current, done, day, mark, journal.lastDone(id))
            if (c != null) {
                apply(c)
                touch(mark)
                any = true
            }
            any
        }
        if (changed) {
            rollover()
            onChanged?.invoke()
        }
    }

    /**
     * Момент новой отметки. В файлах время — с точностью до секунды, и отметка, поставленная в ту же секунду, что снятие
     * предыдущей (отметить → снять → отметить за одну секунду), получала ключ «надгробия» — и при следующем импорте
     * удалялась как снятая. Такая отметка сдвигается на следующую секунду.
     */
    private suspend fun markAt(entryId: String, day: Long): Long {
        val at = now()
        val sameSecond = journal.tombstonesOf(entryId, day).any { it.at / 1000 == at / 1000 }
        return if (sameSecond) (at / 1000 + 1) * 1000 else at
    }

    suspend fun setDayBoundary(minutes: Int) =
        updateSettings { it.copy(dayBoundaryMinutes = minutes.coerceIn(0, LogicalDay.MINUTES_PER_DAY - 1)) }

    // ---------- Люди, дни рождения, праздники, подарки, планы (0.3) ----------

    /** Встроенные праздники появляются в базе один раз; потом их можно только выключить. */
    suspend fun seedHolidays() {
        val today = logicalDay().today()
        val at = now()
        val added = db.withTransaction {
            // Существующие — включая удалённые и выключенные: id встроенного праздника уже занят.
            val have = Holidays.RU.filter { entries.get(it.entryId) != null }.mapTo(HashSet()) { it.entryId }
            val c = RecordEdits.seedHolidays(have, today, at)
            apply(c)
            !c.isEmpty
        }
        if (added) onChanged?.invoke()
    }

    /** Свой праздник (годовщина свадьбы и т. п.); [id] = null — новый. */
    suspend fun saveHoliday(id: String?, title: String, month: Int, day: Int, remindDays: List<Int>) {
        val today = logicalDay().today()
        val at = now()
        db.withTransaction {
            val old = id?.let { entries.get(it) }
            apply(RecordEdits.saveHoliday(old, id ?: UUID.randomUUID().toString(), title, month, day, remindDays, today, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    suspend fun setDisabled(id: String, disabled: Boolean) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            apply(RecordEdits.setDisabled(old, disabled, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    /** День рождения: месяц, число и (необязательно) год. */

    /** Справочник для общих правил людей: люди и их дни рождения, включая удалённые. */
    private suspend fun peopleBook() = RecordEdits.PeopleBook(peopleDao.allWithDeleted(), entries.birthdays())

    /** Люди для «Поделиться»: имя, кто это, заметка, день рождения и напоминания. Подарки не передаются. */
    suspend fun sharedPeople(ids: Collection<String>): List<SharedPerson> = RecordEdits.sharedPeople(peopleBook(), ids)

    /** Имя → есть ли день рождения: для плана импорта. */
    suspend fun peopleBirthdays(): Map<String, Boolean> = RecordEdits.peopleBirthdays(peopleBook())

    /** Добавить людей из файла по плану [PeopleImport.plan]; возвращает, сколько добавлено или дополнено. */
    suspend fun importPeople(items: List<SharedPerson>): Int {
        val today = logicalDay().today()
        val at = now()
        val done = db.withTransaction {
            val (c, n) = RecordEdits.importPeople(peopleBook(), items, today, at) { UUID.randomUUID().toString() }
            apply(c)
            if (n > 0) touch(at)
            n
        }
        if (done > 0) onChanged?.invoke()
        return done
    }

    // ---------- Импорт из Todoist, TickTick и календаря (1.17) ----------

    /**
     * Проба импорта: что выйдет из прочитанного чужого файла ([com.sonnik.pin.engine.ImportReport] от `PlannersImport`)
     * с переносом закрытых задач ([includeDone]) или без — ничего не записывая. Для окна предпросмотра; читает то же,
     * что и [importPlanners], поэтому совпадает с записью, пока базу не меняли.
     */
    suspend fun previewImport(report: com.sonnik.pin.engine.ImportReport, includeDone: Boolean): ImportTotals =
        db.withTransaction { importPlan(report, includeDone, now()).second }

    /**
     * Импорт прочитанного — одной транзакцией, как остальные правила. Правило общее ([ImportEdits.apply]); здесь — свежие
     * списки и записи, включая удалённые (удалённое после прошлого импорта снова не заводится), логический день, момент
     * и пояс. Ничего не стирает и не переписывает: добавляется только то, чего ещё нет. Открытые задачи с прошедшим днём
     * после записи переносятся на сегодня ([rollover]) — как после правки в редакторе и импорта из zip. Возвращает итог
     * для сообщения.
     */
    suspend fun importPlanners(report: com.sonnik.pin.engine.ImportReport, includeDone: Boolean): ImportTotals {
        var changed = false
        val totals = db.withTransaction {
            val at = now()
            val (c, totals) = importPlan(report, includeDone, at)
            if (!c.isEmpty) {
                apply(c)
                touch(at)
                changed = true
            }
            totals
        }
        if (changed) {
            rollover()
            onChanged?.invoke()
        }
        return totals
    }

    /** Что записать при импорте [report] на момент [at]: правило по спискам и записям базы, какие записи уже занесены — по ключам источников. */
    private suspend fun importPlan(report: com.sonnik.pin.engine.ImportReport, includeDone: Boolean, at: Long): Pair<Change, ImportTotals> {
        val day = logicalDay()
        return ImportEdits.apply(
            report, listDao.allWithDeleted(), day.today(), at, day.zone, { UUID.randomUUID().toString() }, includeDone,
            existing = ImportEdits.sourceKeys(entries.allWithDeleted()),
        )
    }

    /** Сохранить человека и его день рождения (null — без дня рождения). Возвращает id человека. [relation] — имя встроенной категории ([Relation]) или своя текстом. */
    suspend fun savePerson(
        id: String?, name: String, relation: String, note: String, birthday: RecordEdits.Birthday?, remindDays: List<Int>,
        contacts: ContactDraft? = null,
    ): String {
        val at = now()
        val today = logicalDay().today()
        val personId = db.withTransaction {
            // Записи — чтобы при смене имени переписать «[[Имя]]» в порученных пунктах.
            val (c, personId) = RecordEdits.savePerson(
                peopleBook(), id, name, relation, note, birthday, remindDays, today, at, { UUID.randomUUID().toString() },
                entries = entries.all(), contacts = contacts,
            )
            apply(c)
            touch(at)
            personId
        }
        onChanged?.invoke()
        return personId
    }

    /** Удалить человека: день рождения и подарки удаляются (пометкой), задачи остаются — он снимается с ответственных, другие остаются. */
    suspend fun deletePerson(id: String) {
        val at = now()
        db.withTransaction {
            val person = peopleDao.get(id) ?: return@withTransaction
            apply(RecordEdits.deletePerson(person, entries.forPerson(id), at, peopleDao.allWithDeleted()))
            touch(at)
        }
        onChanged?.invoke()
    }

    /**
     * Ответственные, оставшиеся в «чужих» полях записи версией до 1.08 ([RecordEdits.adoptResponsibles]), — в свои поля.
     * Вызывается при старте: исправляет только те записи, где ещё есть что переносить. Файл и [EntryEntity.updatedAt]
     * не меняются — в файле эти поля уже есть. Возвращает число исправленных записей.
     */
    suspend fun adoptResponsibles(): Int = db.withTransaction {
        val people = peopleDao.allWithDeleted()
        entries.withStrayResponsibles().mapNotNull { RecordEdits.adoptResponsibles(it, people) }.onEach { entries.upsert(it) }.size
    }

    /** Поля, которые пользователь задаёт в редакторе подарка. */

    suspend fun saveGift(id: String?, draft: RecordEdits.GiftDraft): String {
        val at = now()
        val giftId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            apply(RecordEdits.saveGift(entries.get(giftId), giftId, draft, at))
            touch(at)
        }
        onChanged?.invoke()
        return giftId
    }

    suspend fun setGiftStatus(id: String, status: GiftStatus) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            apply(RecordEdits.setGiftStatus(old, status, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    suspend fun savePlan(id: String?, title: String, body: String, scope: PlanScope, tags: List<String>): String {
        val at = now()
        val planId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            apply(RecordEdits.savePlan(entries.get(planId), planId, title, body, scope, tags, at))
            touch(at)
        }
        onChanged?.invoke()
        return planId
    }

    /** Важная дата или период ([end] — последний день; null — один день). */
    suspend fun saveMoment(
        id: String?, title: String, body: String, day: Long, end: Long?, tags: List<String>, group: String? = null, ongoing: Boolean = false,
        remind: com.sonnik.pin.engine.Moments.Remind? = null,
    ): String {
        val at = now()
        val momentId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            apply(RecordEdits.saveMoment(entries.get(momentId), momentId, title, body, day, end, tags, at, group, ongoing, remind))
            touch(at)
        }
        onChanged?.invoke()
        return momentId
    }

    /** План становится одноразовой задачей на [day] (запись та же — история и id сохраняются). */
    suspend fun planToTask(id: String, day: Long, timeMinutes: Int? = null) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.planToTask(old, day, timeMinutes, at))
            touch(at)
        }
        rollover()
        onChanged?.invoke()
    }

    /** Отложить напоминание до [until] (кнопки «+15 мин», «+1 ч» в уведомлении). Чтение и запись записи — одной транзакцией. */
    suspend fun snooze(id: String, until: Long, expected: String? = null) {
        var changed = false
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            if (expected != null && !old.matchesNotice(expected)) return@withTransaction
            entries.upsert(old.copy(snoozeUntil = until))
            changed = true
        }
        if (changed) onChanged?.invoke()
    }

    // ---------- Списки (2.8) ----------

    suspend fun saveList(id: String?, name: String, color: ListColor): String {
        val at = now()
        val listId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            val all = listDao.allWithDeleted()
            apply(RecordEdits.saveList(listDao.get(listId), listId, name, color, all.maxOfOrNull { it.sortOrder } ?: -1, at))
            touch(at)
        }
        onChanged?.invoke()
        return listId
    }

    /** Список по имени из «@дом»: похожий существующий или новый. */
    suspend fun listIdFor(name: String): String {
        val at = now()
        var created = false
        val listId = db.withTransaction {
            val (c, id) = RecordEdits.listIdFor(listDao.allWithDeleted(), name, at) { UUID.randomUUID().toString() }
            apply(c)
            created = !c.isEmpty
            if (created) touch(at)
            id
        }
        if (created) onChanged?.invoke()
        return listId
    }

    /** Удалить список: записи остаются, просто без списка. */
    suspend fun deleteList(id: String) {
        val at = now()
        db.withTransaction {
            val old = listDao.get(id) ?: return@withTransaction
            apply(RecordEdits.deleteList(old, entries.forList(id), at))
            touch(at)
        }
        onChanged?.invoke()
    }

    // ---------- Вложения (4.2) ----------

    /** Файл вложения на диске (может не существовать, если ещё не пришёл с другого телефона). */
    fun attachmentFile(a: com.sonnik.pin.engine.Attachment): java.io.File? = attachmentsDir?.let { java.io.File(it, "${a.id}/${a.name}") }

    /**
     * Файлы вложений — по одному: добавить, убрать, почистить и записать пришедшее не мешают друг другу. Без него чистка
     * (её запускает синхронизация) могла удалить папку только что добавленного файла — в момент, когда он уже записан, а записи о нём ещё нет.
     */
    private val attachmentMutex = Mutex()

    /**
     * Приложить файл к записи. Больше [com.sonnik.pin.engine.Attachments.MAX_BYTES] — ошибка. Файл пишет не поток интерфейса.
     * Запись читается уже после записи файла и в транзакции: за эти секунды задачу могли изменить, удалить или перенести
     * на другом устройстве — правка накладывается на свежую запись, а не на устаревшую копию, прочитанную до записи файла.
     */
    suspend fun addAttachment(entryId: String, name: String, bytes: ByteArray): com.sonnik.pin.engine.Attachment = withContext(Dispatchers.IO) {
        attachmentMutex.withLock {
            // Текст этой проверки и лимита общего архива (RecordEdits.addAttachment) экран показывает после «Не удалось
            // приложить файл: …» — поэтому он на языке интерфейса, а не только для программиста.
            require(bytes.size <= com.sonnik.pin.engine.Attachments.MAX_BYTES) { tr("файл больше 10 МБ") }
            val id = UUID.randomUUID().toString().take(8)
            val a = com.sonnik.pin.engine.Attachment(id, com.sonnik.pin.engine.Attachments.safeName(name))
            // Файл — первым и под временным именем: запись в базе не должна ссылаться на то, чего нет на диске,
            // а недобавленное (лимит, удалённая задача) не должно оставаться на диске.
            val target = attachmentFile(a)
            val tmp = target?.let { java.io.File(it.parentFile, it.name + ".part") }
            try {
                target?.parentFile?.mkdirs()
                tmp?.writeBytes(bytes)
                db.withTransaction {
                    val at = now()
                    val old = entries.get(entryId) ?: error(tr("запись не найдена"))
                    // Лимит считается здесь же, под взаимным исключением: два одновременных вложения не проходят его оба.
                    val edit = RecordEdits.addAttachment(old, name, bytes.size, attachmentsBytes(), id, at).first
                    // Публикуем файл до фиксации ссылки. При аварии может остаться только
                    // лишний файл, его позже уберёт pruneAttachments.
                    if (tmp != null) java.nio.file.Files.move(tmp.toPath(), target.toPath())
                    apply(edit)
                    touch(at)
                }
            } finally {
                tmp?.delete()
            }
            onChanged?.invoke()
            a
        }
    }

    suspend fun removeAttachment(entryId: String, attachmentId: String) {
        withContext(Dispatchers.IO) {
            attachmentMutex.withLock {
                var gone: com.sonnik.pin.engine.Attachment? = null
                db.withTransaction {
                    val old = entries.get(entryId) ?: return@withTransaction
                    val at = now()
                    val (c, g) = RecordEdits.removeAttachment(old, attachmentId, at)
                    gone = g
                    if (g != null) {
                        apply(c)
                        touch(at)
                    }
                }
                val g = gone ?: return@withLock
                if (entries.get(entryId)?.let { TaskMerge.attachments(it).contains(g) } != true) {
                    attachmentFile(g)?.parentFile?.deleteRecursively()
                }
                onChanged?.invoke()
            }
        }
    }

    /** Вложения неудалённых записей для архива: путь и байты (только те, что есть на диске). */
    suspend fun exportBlobs(): List<Pair<String, ByteArray>> = blobFiles().map { (path, f) -> path to f.readBytes() }

    /** Вложения неудалённых записей для архива: путь и файл (читаются потоком при записи архива). */
    suspend fun blobFiles(): List<Pair<String, java.io.File>> {
        if (attachmentsDir == null) return emptyList()
        return entries.all().flatMap(TaskMerge::attachments)
            .mapNotNull { a -> attachmentFile(a)?.takeIf { it.isFile }?.let { a.path to it } }
    }

    /** Сколько места занимают все вложения. */
    suspend fun attachmentsBytes(): Long = blobFiles().sumOf { it.second.length() }

    /** Записать одно пришедшее вложение потоком, если его ещё нет на этом телефоне. */
    fun importBlob(path: String, input: java.io.InputStream): Boolean {
        val a = com.sonnik.pin.engine.Attachments.fromPath(path) ?: return false
        val f = attachmentFile(a) ?: return false
        // У вложения постоянный id: если файл уже есть, он тот же.
        if (f.isFile && f.length() > 0) return false
        f.parentFile?.mkdirs()
        val tmp = java.io.File(f.parentFile, f.name + ".part")
        try {
            // Сначала под временным именем: оборванное или слишком большое (Archive бросит за пределом) не останется на диске половиной.
            tmp.outputStream().use { input.copyTo(it) }
        } catch (e: Throwable) {
            tmp.delete()
            throw e
        }
        if (!tmp.renameTo(f)) { tmp.copyTo(f, overwrite = true); tmp.delete() }
        return true
    }

    /** Убрать файлы вложений, которых нет ни у одной записи (сняли на другом устройстве). Возвращает, сколько убрано. */
    suspend fun pruneAttachments(): Int = withContext(Dispatchers.IO) {
        attachmentMutex.withLock {
            val dir = attachmentsDir ?: return@withLock 0
            val wanted = entries.all().flatMap(TaskMerge::attachments).mapTo(HashSet()) { it.id }
            // Папка, где ещё пишется файл (остался «.part»), не трогается: записи о вложении пока нет — оно в пути.
            val stale = dir.listFiles()?.filter { it.isDirectory && it.name !in wanted && it.listFiles()?.none { f -> f.name.endsWith(".part") } != false }.orEmpty()
            stale.forEach { it.deleteRecursively() }
            stale.size
        }
    }

    /** Записать пришедшие вложения, которых ещё нет на этом телефоне. Возвращает, сколько записано. */
    fun importBlobs(blobs: List<Pair<String, ByteArray>>): Int {
        if (attachmentsDir == null) return 0
        var n = 0
        for ((path, bytes) in blobs) {
            val a = com.sonnik.pin.engine.Attachments.fromPath(path) ?: continue
            val f = attachmentFile(a) ?: continue
            if (f.isFile && f.length() == bytes.size.toLong()) continue
            f.parentFile?.mkdirs()
            f.writeBytes(bytes)
            n++
        }
        return n
    }

    /** Описание задачи целиком — отметка подпунктов прямо из списка. */
    suspend fun setBody(entryId: String, body: String) = setBody(entryId) { body }

    /**
     * Описание задачи — правка поверх свежей записи: [change] применяется в транзакции к описанию из базы.
     * Так два быстрых тапа по разным пунктам не затирают друг друга: второй не считается от устаревшего снимка экрана.
     */
    suspend fun setBody(entryId: String, change: (oldBody: String) -> String) {
        db.withTransaction {
            val old = entries.get(entryId) ?: return@withTransaction
            val at = now()
            val c = TaskEdits.setBody(old, change(old.body), at) ?: return@withTransaction
            apply(c)
            touch(at)
        }
        onChanged?.invoke()
    }

    /**
     * Добавить комментарий — поверх свежей записи из базы: два комментария подряд не затирают друг друга. [of] — день повтора
     * периодической задачи; по умолчанию — её текущий повтор (запись в базе уже досчитана переносом).
     */
    suspend fun addComment(entryId: String, text: String, item: String? = null, of: Long? = null) {
        db.withTransaction {
            val old = entries.get(entryId) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.addComment(old, text, item, at, of ?: old.commentOccurrence) ?: return@withTransaction)
            touch(at)
        }
        onChanged?.invoke()
    }

    /** Удалить комментарий [gone] записи — какой именно, знают по экрану (у каждого повтора свои). */
    suspend fun deleteComment(entryId: String, gone: com.sonnik.pin.engine.TaskComment) {
        db.withTransaction {
            val old = entries.get(entryId) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.deleteComment(old, gone, at) ?: return@withTransaction)
            touch(at)
        }
        onChanged?.invoke()
    }

    /** Сменить важность (матрица Эйзенхауэра). */
    suspend fun setPriority(entryId: String, priority: Priority) {
        db.withTransaction {
            val old = entries.get(entryId) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.setPriority(old, priority, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    /** Перенести запись в список (или убрать из списка). */
    suspend fun setList(entryId: String, listId: String?) {
        db.withTransaction {
            val old = entries.get(entryId) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.setList(old, listId, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    // ---------- Привычки (2.4) ----------

    /** Создать или изменить привычку; [rule] = null — каждый день. Ведётся с сегодняшнего дня. */
    suspend fun saveHabit(id: String?, title: String, rule: RepeatRule?, remindAt: Int? = null, design: com.sonnik.pin.data.HabitDesign? = null): String {
        val at = now()
        val habitId = id ?: UUID.randomUUID().toString()
        db.withTransaction {
            apply(RecordEdits.saveHabit(entries.get(habitId), habitId, title, rule, remindAt, logicalDay().today(), at, design))
            touch(at)
        }
        onChanged?.invoke()
        return habitId
    }

    /**
     * Убрать задвоенные события журнала: одно и то же событие (запись, тип, день, время до секунды) — один раз.
     * Двойники появлялись при синхронизации до 0.38. Возвращает, сколько удалено.
     */
    suspend fun dedupeJournal(): Int {
        val removed = db.withTransaction {
            val seen = HashSet<String>()
            var count = 0
            for (e in journal.all().sortedBy { it.id }) {
                if (!seen.add(MdFiles.journalKey(e.entryId, e.event, e.day, e.at))) {
                    journal.deleteById(e.id)
                    count++
                }
            }
            if (count > 0) touch(now())
            count
        }
        if (removed > 0) onChanged?.invoke()
        return removed
    }

    /** Значки дней [from]..[to] для виджета календаря — по тем же правилам, что вкладка «Календарь». */
    suspend fun monthMarks(from: Long, to: Long): Map<Long, com.sonnik.pin.engine.DayMarks> {
        val all = entries.all().filter { !it.disabled }
        val byId = all.associateBy { it.id }
        val items = ArrayList<com.sonnik.pin.engine.MarkItem>()
        fun add(day: Long, kind: com.sonnik.pin.engine.MarkKind, e: EntryEntity) {
            if (day in from..to) {
                items += com.sonnik.pin.engine.MarkItem(
                    day, kind, e.entryType, e.entryPriority == Priority.HIGH,
                    dayOff = e.entryType != EntryType.HOLIDAY || Holidays.kindOf(e.id) == com.sonnik.pin.engine.HolidayKind.DAY_OFF,
                )
            }
        }
        for (e in all) {
            val due = e.dueDay ?: continue
            if (e.entryStatus != TaskStatus.OPEN) continue
            add(due, com.sonnik.pin.engine.MarkKind.OPEN, e)
            val schedule = e.schedule ?: continue
            val start = maxOf(e.originalDay ?: due, due)
            for (d in RepeatRule.occurrences(schedule.rule, schedule.anchor, maxOf(start + 1, from), to)) {
                add(d, com.sonnik.pin.engine.MarkKind.PROJECTED, e)
            }
        }
        for (ev in journal.between(from, to)) {
            if (ev.event != JournalEvent.DONE) continue
            val e = byId[ev.entryId] ?: continue
            add(ev.day, com.sonnik.pin.engine.MarkKind.DONE, e)
        }
        return com.sonnik.pin.engine.MonthMarks.build(items)
    }

    /** Дни рождения и праздники в [from]..[to] — подписи под виджетом календаря. */
    suspend fun monthEvents(from: Long, to: Long): List<com.sonnik.pin.engine.CalendarEvent> {
        val names = peopleDao.allWithDeleted().filter { !it.deleted }.associate { it.id to it.name }
        val result = ArrayList<com.sonnik.pin.engine.CalendarEvent>()
        for (e in entries.all()) {
            if (e.disabled || (e.entryType != EntryType.BIRTHDAY && e.entryType != EntryType.HOLIDAY)) continue
            val due = e.dueDay ?: continue
            val days = buildList {
                if (e.entryStatus == TaskStatus.OPEN) add(due)
                e.schedule?.let { s -> addAll(RepeatRule.occurrences(s.rule, s.anchor, maxOf(due + 1, from), to)) }
            }.filter { it in from..to }
            for (d in days) {
                result += if (e.entryType == EntryType.BIRTHDAY) {
                    val name = e.personId?.let(names::get) ?: e.title.removePrefix("Поздравить:").trim()
                    com.sonnik.pin.engine.CalendarEvent(d, true, name, Occasions.ageOn(e.birthYear, d))
                } else {
                    com.sonnik.pin.engine.CalendarEvent(d, false, e.title, emoji = Holidays.kindOf(e.id).emoji)
                }
            }
        }
        // Важные даты с напоминанием — в их дни.
        result += com.sonnik.pin.engine.Moments.calendarEvents(entries.all().mapNotNull { it.toMoment() }, from, to)
        return result
    }

    /** Привычки с напоминанием и их отметки вокруг сегодняшнего дня — для будильника. */
    suspend fun habitAlarms(): List<HabitAlarm> {
        val today = logicalDay().today()
        val habits = entries.all().filter { it.entryType == EntryType.HABIT && !it.disabled && it.timeMinutes != null }
        if (habits.isEmpty()) return emptyList()
        val done = journal.habitDoneBetween(today - 1, today + 1).groupBy({ it.entryId }, { it.day }).mapValues { it.value.toSet() }
        return habits.map { HabitAlarm(HabitInfo(it.id, it.rule, it.repeatAnchor ?: today, done[it.id].orEmpty(), breaks = it.habitDesign().breaks), it.title, it.timeMinutes!!) }
    }

    /** Отметить привычку за [day], если ещё не отмечена (кнопка в уведомлении). */
    suspend fun markHabit(id: String, day: Long) {
        if (journal.habitDoneOn(id, day) == null) setHabit(id, day, true)
    }

    /** Последнее переключение отметки по (привычка, день) → момент: тапы по одному кружку подряд — одно нажатие. */
    private val habitTaps = HashMap<Pair<String, Long>, Long>()

    /**
     * Отметить привычку за [day] или снять отметку. Будущие дни не отмечаются. Двойной тап по кружку — одно нажатие:
     * второе переключение того же дня раньше [RecordEdits.HABIT_TAP_GUARD_MS] после первого игнорируется, только что
     * поставленная отметка не снимается тут же. Явное состояние — [setHabit] (уведомление, виджет): там переключать нечего.
     */
    suspend fun toggleHabit(id: String, day: Long) {
        val key = id to day
        val at = now()
        synchronized(habitTaps) {
            val last = habitTaps[key]
            if (last != null && RecordEdits.isDoubleHabitTap(last, at)) return
            habitTaps[key] = at
            if (habitTaps.size > 256) habitTaps.entries.removeAll { at - it.value > RecordEdits.HABIT_TAP_GUARD_MS }
        }
        setHabit(id, day, journal.habitDoneOn(id, day) == null)
    }

    /**
     * Поставить отметку привычки за [day] в состояние [done] (не переключать): два быстрых тапа по одному кружку
     * оставляют отметку «поставлена», а не «поставлена и снята». Будущие дни не отмечаются.
     */
    suspend fun setHabit(id: String, day: Long, done: Boolean) {
        val today = logicalDay().today()
        if (day > today) return
        val at = markAt(id, day)
        db.withTransaction {
            val habit = entries.get(id) ?: return@withTransaction
            val c = RecordEdits.setHabit(habit, day, today, done, journal.habitDoneOn(id, day), at) ?: return@withTransaction
            apply(c)
            touch(at)
        }
        onChanged?.invoke()
    }

    // ---------- Фокус (2.5) ----------

    /** Записать минуты фокуса: событие журнала `FOCUS`, минуты — в поле rollovers (см. docs/FORMAT.md). */
    suspend fun logFocus(taskId: String?, minutes: Int, startedAt: Long) {
        val day = logicalDay().dayOf(startedAt)
        val at = now()
        db.withTransaction {
            val c = RecordEdits.logFocus(taskId?.let { entries.get(it) }, taskId, minutes, startedAt, day) ?: return@withTransaction
            apply(c)
            touch(at)
        }
        onChanged?.invoke()
    }

    /** Минуты и отрезки фокуса по дням — для Крепости. */
    suspend fun focusDays(from: Long, to: Long): List<Triple<Long, Int, Int>> {
        val byDay = journal.between(from, to).filter { it.event == JournalEvent.FOCUS }.groupBy { it.day }
        return (from..to).map { d -> byDay[d].orEmpty().let { Triple(d, it.sumOf { e -> e.rollovers }, it.size) } }
    }

    // ---------- «Разбор дня» (2.2) ----------

    /**
     * Задача остаётся на [day] осознанно: новый план — исходный день = [day], счётчик переносов обнуляется
     * (история переносов остаётся в журнале). У периодической день повтора не меняется. План дню не подлежит
     * (свайп «на завтра» по плану в списке квадранта): для него ничего не происходит.
     */
    suspend fun restoreMove(before: EntryEntity, after: EntryEntity) {
        db.withTransaction {
            if (entries.get(after.id) != after) return@withTransaction
            val at = now()
            apply(Change().put(before.copy(updatedAt = at)))
            touch(at)
        }
        rollover()
        onChanged?.invoke()
    }

    suspend fun reschedule(id: String, day: Long, minute: Int? = null, expected: String? = null): Pair<EntryEntity, EntryEntity>? {
        var moved: Pair<EntryEntity, EntryEntity>? = null
        var changed = false
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            if (expected != null && !old.matchesNotice(expected)) return@withTransaction
            val at = now()
            val c = TaskEdits.reschedule(old, day, at, minute)
            if (!c.isEmpty) {
                apply(c)[id]?.let { moved = old to it }
                touch(at)
                changed = true
            }
        }
        if (changed) rollover()
        onChanged?.invoke()
        return moved
    }

    /** Задача уходит в планы «когда-нибудь». */
    suspend fun moveToPlans(id: String) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val at = now()
            apply(TaskEdits.moveToPlans(old, at))
            touch(at)
        }
        onChanged?.invoke()
    }

    /** Пропустить текущий повтор периодической задачи ([TaskEdits.skipOccurrence]). */
    suspend fun skipOccurrence(id: String) {
        db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction
            val day = logicalDay()
            val at = now()
            val c = TaskEdits.skipOccurrence(old, day.today(), at) ?: return@withTransaction
            apply(c)
            touch(at)
        }
        onChanged?.invoke()
    }

    /** «Не получилось выполнить» ([TaskEdits.fail]). true — закрыта разовая задача, её можно вернуть ([unfail]). */
    suspend fun fail(id: String): Boolean {
        val oneTime = db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction false
            val day = logicalDay()
            val at = now()
            val c = TaskEdits.fail(old, day.today(), at) ?: return@withTransaction false
            apply(c)
            touch(at)
            old.schedule == null
        }
        onChanged?.invoke()
        return oneTime
    }

    /** Снятие «Не получилось» сразу после нажатия ([TaskEdits.unfail]). */
    suspend fun unfail(id: String) {
        val changed = db.withTransaction {
            val old = entries.get(id) ?: return@withTransaction false
            val at = now()
            val c = TaskEdits.unfail(old, journal.lastFailed(id), at) ?: return@withTransaction false
            apply(c)
            touch(at)
            true
        }
        if (changed) onChanged?.invoke()
    }

    /** Важные даты, о которых напомнить сегодня («каждый год», «каждый месяц», «каждую неделю»). */
    suspend fun momentNotices(today: Long): List<com.sonnik.pin.engine.Moments.Notice> =
        momentNotices(entries.all(), today)

    /** То же без повторного чтения базы — [all] уже прочитан вызывающим (один снимок на цикл обновления). */
    fun momentNotices(all: List<EntryEntity>, today: Long): List<com.sonnik.pin.engine.Moments.Notice> =
        com.sonnik.pin.engine.Moments.notices(all.mapNotNull { it.toMoment() }, today)

    /** Есть ли важные даты с напоминаниями — тогда будильник на утро нужен каждый день. */
    suspend fun hasMomentReminders(): Boolean = hasMomentReminders(entries.all())

    fun hasMomentReminders(all: List<EntryEntity>): Boolean =
        all.any { !it.deleted && it.entryType == EntryType.MOMENT && it.momentRemind != null }

    /** Поводы (дни рождения и включённые праздники) и подарки — для напоминаний. */
    suspend fun occasionNotices(today: Long): Pair<List<String>, List<OccasionNotice>> {
        val all = entries.all()
        return occasionNotices(all, peopleDao.allWithDeleted(), today)
    }

    /** То же без повторного чтения записей — [all] уже прочитан вызывающим (люди — крошечная таблица). */
    suspend fun occasionNoticesFor(all: List<EntryEntity>, today: Long): Pair<List<String>, List<OccasionNotice>> =
        occasionNotices(all, peopleDao.allWithDeleted(), today)

    // ---------- Данные для Крепости (0.7) ----------

    suspend fun courtyard(): List<Assignments.Resident> {
        val today = logicalDay().today()
        return db.withTransaction {
            val done = journal.doneSince(0L).groupingBy { it.entryId }.eachCount()
            Assignments.courtyard(peopleDao.allWithDeleted(), entries.allWithDeleted(), done, today)
        }
    }

    /** Сводки по дням для провайдера: те же цифры, что в «Итогах». */
    suspend fun dayStats(from: Long, to: Long): List<DayStat> {
        val today = logicalDay().today()
        val events = journal.between(from, to).map { it.toStatEvent() }
        val openToday = if (today in from..to) {
            TodayBoard.build(entries.openDated().filter { !it.disabled }.mapNotNull { it.toSnapshot() }, today, { null }).openCount
        } else {
            0
        }
        return Stats.days(events, from, to, mapOf(today to openToday))
    }

    /** Привычки по дням для Крепости: сколько отмечено и сколько было запланировано. */
    suspend fun habitDays(from: Long, to: Long): List<Triple<Long, Int, Int>> {
        val done = journal.habitDoneBetween(from, to).groupBy({ it.entryId }, { it.day }).mapValues { it.value.toSet() }
        val today = logicalDay().today()
        val habits = entries.all().filter { it.entryType == EntryType.HABIT }
            .map { HabitInfo(it.id, it.rule, it.repeatAnchor ?: today, done[it.id].orEmpty(), breaks = it.habitDesign().breaks) }
        return (from..to).map { d -> Habits.dayCounts(habits, d).let { (n, total) -> Triple(d, n, total) } }
    }

    suspend fun completionsSince(since: Long): List<JournalEntity> =
        journal.doneSince(since).filter { EntryType.parse(it.kind) != EntryType.HOLIDAY }

    // ---------- Файлы .md: экспорт, импорт (0.4), синхронизация (0.6) ----------

    data class ImportReport(
        val added: Int, val updated: Int, val unchanged: Int, val journal: Int, val skipped: List<String>,
        /** Записи, которые в файле те же, что в базе, только с другим временем изменения (та же секунда иначе записана): приняты из файла без счёта. */
        val sameContent: Int = 0,
        /** Задачи, для которых синхронизация по полям уже сохранила все изменения без спора. */
        val mergedKeys: Set<String> = emptySet(),
    ) {
        fun describe(): String = buildString {
            append(tr("Новых записей: {0}, обновлено: {1}, без изменений: {2}", added, updated, unchanged))
            if (journal > 0) append(tr(", событий журнала: {0}", journal))
            if (skipped.isNotEmpty()) append(tr(". Пропущено файлов: {0} ({1})", skipped.size, skipped.take(3).joinToString()))
        }
    }

    /** Когда менялась запись или человек по ключу файла (`e:<id>`, `p:<id>`). */
    suspend fun updatedAtOf(key: String): Long? = when {
        key.startsWith("e:") -> entries.get(key.removePrefix("e:"))?.updatedAt
        key.startsWith("p:") -> peopleDao.get(key.removePrefix("p:"))?.updatedAt
        key.startsWith("l:") -> listDao.get(key.removePrefix("l:"))?.updatedAt
        else -> null
    }

    /**
     * Отпечаток данных для синхронизации с файлом: меняется при любой правке записей, людей, списков, журнала
     * (правки всегда двигают updatedAt, перенос и снятие отметок — журнал и lastChangedAt) и при смене часового пояса.
     */
    suspend fun dataFingerprint(): String = withContext(Dispatchers.IO) {
        fun table(name: String) = "(SELECT COUNT(*) || ':' || IFNULL(MAX(updatedAt), 0) || ':' || IFNULL(SUM(updatedAt), 0) FROM $name)"
        val sql = "SELECT ${table("entries")} || '|' || ${table("people")} || '|' || ${table("lists")} || '|' || " +
            "(SELECT COUNT(*) || ':' || IFNULL(MAX(id), 0) || ':' || IFNULL(SUM(at), 0) FROM journal) || '|' || " +
            "IFNULL((SELECT lastChangedAt FROM settings WHERE id = 0), 0)"
        val data = db.query(sql, null).use { c -> if (c.moveToFirst()) c.getString(0) else "" }
        data + "|" + clock().zone.id
    }

    /** Одним снимком: за чтением четырёх таблиц запись не должна поменяться между ними — иначе файл вышел бы половиной от одной правки. */
    suspend fun exportFiles(includeDeleted: Boolean = false): List<MdFiles.File> {
        val zone = clock().zone
        var out: List<MdFiles.File> = emptyList()
        db.withTransaction {
            out = MdFiles.export(entries.allWithDeleted(), peopleDao.allWithDeleted(), journal.all(), zone, includeDeleted, listDao.allWithDeleted())
        }
        return out
    }

    /** Кого больше нет: удалённые списки и люди — их id не должны оставаться на живых записях. */
    private suspend fun deadReferences(): Pair<Set<String>, Set<String>> =
        listDao.allWithDeleted().filter { it.deleted }.mapTo(HashSet()) { it.id } to
            peopleDao.allWithDeleted().filter { it.deleted }.mapTo(HashSet()) { it.id }

    /** Следствие удалений — без правки времени записи: удалённого списка и удалённого человека на живой записи не остаётся, даже если сама запись новее (правилась на устройстве, которое удаления ещё не видело). */
    private fun detachDead(all: List<EntryEntity>, deadLists: Set<String>, deadPeople: Set<String>): List<EntryEntity> =
        if (deadLists.isEmpty() && deadPeople.isEmpty()) emptyList() else all.mapNotNull { e ->
            if (e.deleted) return@mapNotNull null
            val listGone = e.listId != null && e.listId in deadLists
            val peopleGone = e.personIdList.any { it in deadPeople }
            if (!listGone && !peopleGone) return@mapNotNull null
            val noList = if (listGone) e.copy(listId = null) else e
            if (peopleGone) noList.withResponsible(noList.personIdList - deadPeople) else noList
        }

    /**
     * Задачи с версиями сливаются по полям, прочие записи — по updated. События журнала добавляются без дублей.
     * Люди читаются первыми, чтобы ссылки `person: [[Имя]]` нашлись.
     *
     * Время в файле — с точностью до секунды, и одна секунда считается «одновременно»: правки с разных устройств
     * (или правка файла руками) в одну секунду иначе оставались бы неразрешёнными — каждое устройство держало бы своё
     * и переписывало общий файл без конца. При равенстве решает содержимое: то же самое — «без изменений», другое —
     * принимается из файла. Так все устройства сходятся к одной версии.
     */
    suspend fun importFiles(files: List<Pair<String, String>>): ImportReport {
        val zone = clock().zone
        val at = now()
        var added = 0
        var updated = 0
        var unchanged = 0
        var same = 0
        var journalAdded = 0
        var detached = 0
        val mergedKeys = mutableSetOf<String>()
        val skipped = ArrayList<String>()
        fun sec(ms: Long) = ms / 1000
        db.withTransaction {
            val docs = files.map { (path, text) -> Triple(path, text, runCatching { MdDoc.parse(text) }.getOrNull()) }
            val people = peopleDao.allWithDeleted().associateBy { it.id }.toMutableMap()
            for ((path, _, doc) in docs) {
                if (doc == null || !MdFiles.isPerson(doc)) continue
                val existing = doc.string("id")?.let { people[it] }
                val incoming = MdFiles.docToPerson(doc, existing, zone, at)
                if (incoming == null) { skipped += path; continue }
                val merged = when {
                    existing == null -> incoming
                    sec(incoming.updatedAt) >= sec(existing.updatedAt) -> Spouses.merge(incoming, existing)
                    else -> Spouses.merge(existing, incoming)
                }
                when {
                    existing == null -> { peopleDao.upsert(merged); added++ }
                    merged != existing -> { peopleDao.upsert(merged); updated++ }
                    else -> unchanged++
                }
                people[merged.id] = merged
            }
            for (p in Spouses.reconcile(people.values.toList())) {
                if (people[p.id] != p) {
                    peopleDao.upsert(p)
                    people[p.id] = p
                    updated++
                }
            }
            val lists = listDao.allWithDeleted().associateBy { it.id }.toMutableMap()
            for ((path, _, doc) in docs) {
                if (doc == null || !MdFiles.isList(doc)) continue
                val existing = doc.string("id")?.let { lists[it] }
                val incoming = MdFiles.docToList(doc, existing, zone, at)
                if (incoming == null) { skipped += path; continue }
                when {
                    existing == null -> { listDao.upsert(incoming); added++ }
                    sec(incoming.updatedAt) > sec(existing.updatedAt) -> { listDao.upsert(incoming); updated++ }
                    sec(incoming.updatedAt) == sec(existing.updatedAt) && incoming != existing -> { listDao.upsert(incoming); updated++ }
                    else -> unchanged++
                }
                lists[incoming.id] = incoming
            }
            val local = journal.all()
            val incomingRows = docs.filter { (path, _, doc) -> doc != null && MdFiles.isJournal(path, doc) }
                .flatMap { (_, text, _) -> JournalTable.parse(text, zone) }.map(MdFiles::journalEntity)
            val mergedJournal = MdFiles.mergeJournal(local + incomingRows)
            val keptIds = mergedJournal.mapTo(HashSet()) { it.id }
            val stale = local.filterNot { it.id in keptIds }
            stale.forEach { journal.deleteById(it.id) }
            journalAdded += stale.size
            // Все записи — одним запросом, а не по запросу на файл.
            val byId = entries.allWithDeleted().associateByTo(HashMap()) { it.id }
            val peopleList = people.values.toList()
            val listList = lists.values.toList()
            for ((path, _, doc) in docs) {
                if (doc == null) { skipped += path; continue }
                if (MdFiles.isPerson(doc) || MdFiles.isList(doc)) continue
                if (MdFiles.isJournal(path, doc)) continue
                if (path.startsWith(".pin/")) continue
                val existing = doc.string("id")?.let { byId[it] }
                // Даже в старом файле может быть поле, которого это устройство ещё не видело.
                val fileUpdated = if (existing != null) doc.instant("updated", zone) else null
                val tracked = existing?.extra?.contains(TaskMerge.KEY) == true && TaskMerge.KEY in doc.fields
                if (!tracked && existing != null && fileUpdated != null && sec(fileUpdated) < sec(existing.updatedAt)) { unchanged++; continue }
                val tie = existing != null && fileUpdated != null && sec(fileUpdated) == sec(existing.updatedAt)
                val incoming = MdFiles.docToEntry(doc, existing, peopleList, zone, at, listList)
                if (incoming == null) { skipped += path; continue }
                val merged = if (tracked) TaskMerge.merge(existing, incoming) else null
                when {
                    existing == null -> { entries.upsert(incoming); byId[incoming.id] = incoming; added++ }
                    merged != null -> {
                        if (TaskMerge.conflicts(merged).isEmpty()) mergedKeys += MdFiles.entryKey(merged.id)
                        if (sameContent(existing, merged) && sec(merged.updatedAt) == sec(existing.updatedAt)) same++
                        else { entries.upsert(merged); byId[merged.id] = merged; updated++ }
                    }
                    tie && TaskMerge.KEY !in doc.fields && existing.extra?.contains(TaskMerge.KEY) == true &&
                        TaskMerge.eligible(existing) && TaskMerge.eligible(incoming) -> unchanged++
                    tie && sameContent(incoming, existing) -> same++
                    incoming.updatedAt > existing.updatedAt || tie -> { entries.upsert(incoming); byId[incoming.id] = incoming; updated++ }
                    else -> unchanged++
                }
            }
            // У удалённых списков и людей записей не остаётся — даже у записей новее удаления (правка с устройства, которое его ещё не видело).
            val (deadLists, deadPeople) = deadReferences()
            val freed = detachDead(byId.values.toList(), deadLists, deadPeople)
            if (freed.isNotEmpty()) {
                entries.upsertAll(freed)
                freed.forEach { byId[it.id] = it }
                detached = freed.size
            }
            val fresh = mergedJournal.filter { it.id == 0L }
            journal.insertAll(fresh)
            journalAdded += fresh.size
            if (added + updated + journalAdded + detached > 0) touch(at)
        }
        // Ничего нового — без уведомления об изменении (иначе синхронизация с файлом зациклится).
        if (added + updated + journalAdded + detached > 0) {
            rollover()
            onChanged?.invoke()
        }
        return ImportReport(added, updated, unchanged, journalAdded, skipped, same, mergedKeys)
    }

    /** Одна и та же запись из файла и из базы: поля, которые хранит файл, равны (время создания и правки — не в счёт: в файле оно с точностью до секунды). */
    private fun sameContent(a: EntryEntity, b: EntryEntity): Boolean =
        a.copy(createdAt = 0, updatedAt = 0, snoozeUntil = null) == b.copy(createdAt = 0, updatedAt = 0, snoozeUntil = null)

    companion object {
        fun JournalEntity.toStatEvent() = StatEvent(
            entryId, event, day, EntryType.parse(kind) ?: EntryType.ONE_TIME, priority, rollovers, onTime, occurrenceDay, itemsDone, itemsTotal,
        )

        /** События дня: праздники сегодня; и напоминания о ближайших поводах. Чистая функция над записями. */
        fun occasionNotices(all: List<EntryEntity>, people: List<PersonEntity>, today: Long): Pair<List<String>, List<OccasionNotice>> {
            val names = people.associate { it.id to it.name }
            val occasionEntries = all.filter {
                !it.deleted && !it.disabled && (it.entryType == EntryType.BIRTHDAY || it.entryType == EntryType.HOLIDAY) && it.dueDay != null
            }
            val holidaysToday = occasionEntries.filter { it.entryType == EntryType.HOLIDAY && it.dueDay == today }.map { "🎉 " + it.title }
            val occasions = occasionEntries.map { e ->
                Occasion(
                    entryId = e.id,
                    type = e.entryType,
                    title = if (e.entryType == EntryType.BIRTHDAY) names[e.personId] ?: e.title else e.title,
                    day = e.dueDay!!,
                    personId = e.personId,
                    age = if (e.entryType == EntryType.BIRTHDAY) Occasions.ageOn(e.birthYear, e.dueDay) else null,
                )
            }
            val byId = occasionEntries.associateBy { it.id }
            val gifts = all.filter { !it.deleted && it.entryType == EntryType.GIFT }
                .map { GiftInfo(it.id, it.occasionId, it.personId, GiftStatus.parse(it.giftStatus), it.updatedAt) }
            val notices = Occasions.notices(occasions, { Occasions.parseRemindDays(byId[it.entryId]?.remindDays) }, gifts, today)
            return holidaysToday to notices
        }
    }
}
