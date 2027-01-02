package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.ImportAction
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Lists
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.PeopleImport
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.TaskListRef
import com.sonnik.pin.engine.tr

/**
 * Правила остальных записей — люди и дни рождения, праздники, подарки, планы, важные даты, списки, привычки, фокус
 * и вложения — «что есть → что записать», одна копия для телефона и Windows (как [TaskEdits] у задач). Чистые функции:
 * на выходе [Change], обстановка (транзакция, время изменения, уведомления) остаётся платформе.
 */
object RecordEdits {
    // ---------- Люди и дни рождения ----------

    /** День рождения: месяц, число и (необязательно) год. */
    data class Birthday(val month: Int, val day: Int, val year: Int?)

    /**
     * Справочник людей, как его видят правила: люди и их дни рождения, включая удалённые — удалённого человека
     * или день рождения правило воскрешает, а не задаёт двойника. Вычитывается целиком: таблицы крошечные.
     */
    class PeopleBook(people: List<PersonEntity>, birthdays: List<EntryEntity>) {
        val people: List<PersonEntity> = people
        private val byId = HashMap<String, PersonEntity>().also { m -> people.forEach { m.putIfAbsent(it.id, it) } }

        /** День рождения человека по id человека — запись BIRTHDAY, включая удалённую. */
        private val birthday = HashMap<String, EntryEntity>().also { m ->
            birthdays.filter { it.entryType == EntryType.BIRTHDAY }.forEach { e -> e.personId?.let { m.putIfAbsent(it, e) } }
        }

        /** Живые люди — в порядке справочника. */
        val live: List<PersonEntity> get() = people.filter { !it.deleted }

        fun person(id: String): PersonEntity? = byId[id]

        fun birthdayOf(personId: String): EntryEntity? = birthday[personId]
    }

    /**
     * Сохранить человека и его день рождения (null — без дня рождения). [relation] — имя встроенной категории ([Relation])
     * или своя текстом. [entries] — все записи: если имя сменилось, «[[Старое имя]]» в описаниях становится «[[Новое имя]]» —
     * иначе порученные человеку пункты остались бы на прежнем имени.
     */
    fun savePerson(
        book: PeopleBook, id: String?, name: String, relation: String, note: String, birthday: Birthday?, remindDays: List<Int>,
        today: Long, now: Long, newId: () -> String, entries: List<EntryEntity> = emptyList(),
        contacts: ContactDraft? = null,
    ): Pair<Change, String> {
        val c = Change()
        if (id != null && book.person(id)?.deleted != false) return c to id
        val personId = personInto(c, book, id, name, relation, note, birthday, remindDays, today, now, newId)
        if (contacts != null) Spouses.save(c, book, personId, contacts, now, newId)
        val was = book.person(personId)?.name
        if (was != null && !Markdown.sameName(was, name) && Assignments.personIdFor(was, book.people) == id) {
            val stable = Assignments.needsAddress(personId, name, book.people)
            renameMentionsInto(c, entries, was, name.trim(), personId.takeIf { stable })
        }
        return c to personId
    }

    /**
     * Имя человека сменилось: в описаниях живых записей «[[Старое имя]]» → «[[Новое имя]]»; записи без прежнего имени не трогаются.
     * Время правки записей не двигается: это следствие переименования, а не правка задачи. Записи с новым временем
     * у устройства, отставшего от синхронизации, перебивали бы настоящие правки, сделанные на другом («позднее побеждает»).
     * На другие устройства новое имя уезжает с самой записью человека, а упоминания в задачах — с их текстом при слиянии.
     */
    private fun renameMentionsInto(c: Change, entries: List<EntryEntity>, was: String, became: String, personId: String?) {
        for (entry in entries) {
            val e = c.entries[entry.id] ?: entry
            if (e.deleted) continue
            val body = Markdown.renameMention(e.body, was, became, personId)
            val done = e.completedBody?.let { Markdown.renameMention(it, was, became, personId) }
            if (body == null && done == null) continue
            c.put(e.copy(body = body ?: e.body, completedBody = done ?: e.completedBody))
        }
    }

    /** Пишет человека в [c] и возвращает id человека. */
    private fun personInto(
        c: Change, book: PeopleBook, id: String?, name: String, relation: String, note: String, birthday: Birthday?, remindDays: List<Int>,
        today: Long, now: Long, newId: () -> String,
    ): String {
        val personId = id ?: newId()
        // Одно написание для всех: «е» одним знаком и «е» с ударением — одна и та же буква.
        val clean = RuText.nfc(name).trim()
        c.put(
            (book.person(personId) ?: PersonEntity(personId, clean, Relation.key(relation), createdAt = now, updatedAt = now))
                .copy(name = clean, relation = Relation.key(relation), note = note, updatedAt = now, deleted = false),
        )
        val existing = book.birthdayOf(personId)
        if (birthday == null) {
            existing?.let { c.put(it.copy(deleted = true, updatedAt = now)) }
        } else {
            val rule = RepeatRule.Yearly(birthday.month, birthday.day)
            val ruleText = RepeatRule.format(rule)
            // Та же дата — запись остаётся на своём повторе; другая — встаёт на ближайший с сегодняшнего дня.
            val sameDate = existing != null && !existing.deleted && existing.repeatRule == ruleText
            val first = rule.nextAfter(today - 1, today)
            val base = existing ?: EntryEntity(
                id = newId(), type = EntryType.BIRTHDAY.name, title = "", personId = personId, createdAt = now, updatedAt = now,
            )
            c.put(
                base.copy(
                    title = "Поздравить: ${RuText.nfc(name).trim()}",
                    dueDay = if (sameDate) base.dueDay else first,
                    originalDay = if (sameDate) base.originalDay else first,
                    repeatRule = ruleText,
                    repeatAnchor = if (sameDate) base.repeatAnchor else first,
                    birthYear = birthday.year,
                    remindDays = Occasions.formatRemindDays(remindDays),
                    priority = Priority.HIGH.level,
                    deleted = false,
                    updatedAt = now,
                ),
            )
        }
        return personId
    }

    /**
     * Удалить человека. Его день рождения и подарки удаляются (пометкой). Задачи остаются — он снимается
     * с ответственных, другие ответственные остаются: дело никуда не делось, пусть и без его имени.
     * [own] — все записи, в том числе поручения только в тексте, включая удалённое; уже удалённое не трогается.
     *
     * С записей человека снимает без нового времени правки: у устройства, отставшего от синхронизации, записи старые
     * (ещё «открытые», когда на другом их уже выполнили), и с новым временем они перебивали бы настоящие правки.
     */
    fun deletePerson(person: PersonEntity, own: List<EntryEntity>, now: Long, people: List<PersonEntity> = emptyList()): Change {
        val c = Change().put(person.copy(deleted = true, updatedAt = now))
        Spouses.unlink(c, person, people, now)
        for (e in own) {
            if (e.deleted || person.id !in e.personIdList) continue
            val ownRecord = e.entryType == EntryType.BIRTHDAY || e.entryType == EntryType.GIFT
            c.put(if (ownRecord) e.copy(deleted = true, updatedAt = now) else e.withResponsible(e.personIdList - person.id))
        }
        // Сохраняем подпись, но тёзка не должен унаследовать ссылки после удаления.
        if (Assignments.personIdFor(person.name, people) == person.id)
            renameMentionsInto(c, own, person.name, person.name, person.id)
        return c
    }

    /**
     * Ответственные из «чужих» полей записи ([EntryEntity.extra]) — в свои. Версии до 1.08, прочитав файл с несколькими
     * ответственными, держали их поля «people»/«people_id» как чужие и не видели ответственных. null — переносить нечего.
     * Имена из «people» берутся, только когда id нет, — как при чтении файла.
     */
    fun adoptResponsibles(e: EntryEntity, people: List<PersonEntity>): EntryEntity? {
        val stray = MdFiles.decodeExtra(e.extra)
        val idsText = stray["people_id"]
        val namesText = stray["people"]
        if (idsText == null && namesText == null) return null
        val byIds = (idsText.orEmpty().split(',') + e.personIdList).map(String::trim).filter(String::isNotEmpty).distinct()
        val named = namesText.orEmpty().let { text ->
            Regex("""\[\[(.+?)\]\]""").findAll(text).map { it.groupValues[1] }.toList().ifEmpty { text.split(',') }
        }.map(String::trim).mapNotNull { name -> people.firstOrNull { it.name == name }?.id }
        val (one, many) = responsibleFields(byIds.ifEmpty { named })
        return e.copy(personId = one, personIds = many, extra = MdFiles.encodeExtra(stray - setOf("people_id", "people")))
    }

    /** День рождения человека из его записи BIRTHDAY; null — дня рождения нет или запись не yearly-правило. */
    fun birthdayOf(entries: List<EntryEntity>, personId: String): Birthday? {
        val e = entries.firstOrNull { !it.deleted && it.entryType == EntryType.BIRTHDAY && it.personId == personId } ?: return null
        val rule = e.rule as? RepeatRule.Yearly ?: return null
        return Birthday(rule.month, rule.day, e.birthYear)
    }

    /** Имя → есть ли день рождения: для плана импорта. */
    fun peopleBirthdays(book: PeopleBook): Map<String, Boolean> {
        val withBirthday = book.people.mapNotNull { p -> p.id.takeIf { id -> book.birthdayOf(id)?.deleted == false } }.toSet()
        return book.live.associate { it.name to (it.id in withBirthday) }
    }

    /** Люди для «Поделиться»: имя, кто это, заметка, день рождения и напоминания. Подарки не передаются. */
    fun sharedPeople(book: PeopleBook, ids: Collection<String>): List<SharedPerson> =
        book.live.filter { it.id in ids }.sortedBy { it.name }.map { p ->
            val b = book.birthdayOf(p.id)?.takeIf { !it.deleted }
            val rule = b?.rule as? RepeatRule.Yearly
            SharedPerson(
                name = p.name,
                relation = p.relation,
                note = p.note,
                month = rule?.month,
                day = rule?.day,
                year = b?.birthYear,
                remindDays = b?.let { Occasions.parseRemindDays(it.remindDays) }.orEmpty(),
            )
        }

    /** Добавить людей из файла по плану [PeopleImport.plan]: новых — целиком, у своих — только день рождения. Возвращает изменения и сколько добавлено или дополнено. */
    fun importPeople(book: PeopleBook, items: List<SharedPerson>, today: Long, now: Long, newId: () -> String): Pair<Change, Int> {
        val plan = PeopleImport.plan(peopleBirthdays(book), items)
        val people = book.live
        val c = Change()
        var done = 0
        for ((p, action) in plan) {
            val birthday = if (p.hasBirthday) Birthday(p.month!!, p.day!!, p.year) else null
            val remind = p.remindDays.ifEmpty { listOf(7, 1) }
            when (action) {
                ImportAction.ADD -> personInto(c, book, null, p.name, p.relation, p.note, birthday, remind, today, now, newId)
                ImportAction.ADD_BIRTHDAY -> {
                    val own = people.firstOrNull { Search.normalize(it.name) == Search.normalize(p.name) } ?: continue
                    personInto(c, book, own.id, own.name, own.relation, own.note, birthday, remind, today, now, newId)
                }
                ImportAction.SKIP -> continue
            }
            done++
        }
        return c to done
    }

    // ---------- Подарки ----------

    /** Поля, которые пользователь задаёт в редакторе подарка. */
    data class GiftDraft(
        val title: String,
        val personId: String?,
        val occasionId: String?,
        val price: String,
        val link: String,
        val status: GiftStatus,
        val body: String = "",
    )

    /** Проверяется в той же транзакции, что и запись, в том числе при открытом редакторе. */
    fun checkGift(id: String?, old: EntryEntity?, owner: PersonEntity?) {
        require(owner?.deleted == false) { tr("Карточка человека удалена. Изменения не сохранены.") }
        require(id == null || (old != null && !old.deleted && old.entryType == EntryType.GIFT && old.personId == owner.id)) {
            tr("Этой записи нет в файле — её удалили на другом устройстве. Изменения не сохранены.")
        }
    }

    /** Сохранить подарок; [old] = null — новый с id [id]. */
    fun saveGift(old: EntryEntity?, id: String, gift: GiftDraft, now: Long): Change = Change().put(
        (old ?: EntryEntity(id = id, type = EntryType.GIFT.name, title = "", createdAt = now, updatedAt = now)).copy(
            title = gift.title.trim(),
            personId = gift.personId,
            occasionId = gift.occasionId,
            price = gift.price.trim().ifEmpty { null },
            link = gift.link.trim().ifEmpty { null },
            giftStatus = gift.status.name,
            body = gift.body,
            updatedAt = now,
        ),
    )

    /** Статус подарка (идея, куплен, подарен…). */
    fun setGiftStatus(old: EntryEntity, status: GiftStatus, now: Long): Change =
        Change().put(old.copy(giftStatus = status.name, updatedAt = now))

    // ---------- Планы ----------

    /** Сохранить план; [old] = null — новый с id [id]. */
    fun savePlan(old: EntryEntity?, id: String, title: String, body: String, scope: PlanScope, tags: List<String>, now: Long): Change =
        Change().put(
            (old ?: EntryEntity(id = id, type = EntryType.PLAN.name, title = "", createdAt = now, updatedAt = now)).copy(
                title = title.trim(),
                body = body,
                planScope = PlanScope.format(scope),
                tags = Tags.normalize(tags),
                updatedAt = now,
            ),
        )

    /** Важная дата или период ([end] — последний день; null — один день); [old] = null — новая с id [id]. Саму запись строит [momentEntry]. */
    fun saveMoment(
        old: EntryEntity?, id: String, title: String, body: String, day: Long, end: Long?, tags: List<String>, now: Long,
        group: String? = null, ongoing: Boolean = false, remind: Moments.Remind? = null,
    ): Change = Change().put(momentEntry(old, id, title, body, day, end, Tags.normalize(tags), now, group, ongoing, remind))

    // ---------- Праздники ----------

    /** Свой праздник (годовщина свадьбы и т. п.) — каждый год; [old] = null — новый с id [id]. */
    fun saveHoliday(
        old: EntryEntity?, id: String, title: String, month: Int, day: Int, remindDays: List<Int>, today: Long, now: Long,
    ): Change {
        val rule = RepeatRule.Yearly(month, day)
        val first = rule.nextAfter(today - 1, today)
        return Change().put(
            (old ?: EntryEntity(id = id, type = EntryType.HOLIDAY.name, title = "", createdAt = now, updatedAt = now)).copy(
                title = title.trim(),
                dueDay = first,
                originalDay = first,
                repeatRule = RepeatRule.format(rule),
                repeatAnchor = first,
                remindDays = Occasions.formatRemindDays(remindDays),
                updatedAt = now,
            ),
        )
    }

    /** Включить или выключить запись (праздник): данные остаются. */
    fun setDisabled(old: EntryEntity, disabled: Boolean, now: Long): Change = Change().put(old.copy(disabled = disabled, updatedAt = now))

    /**
     * Встроенные праздники РФ, которых ещё нет ([have] — id существующих записей, включая удалённые и выключенные).
     * Напоминание — за день, чтобы оно не зависело от того, какое устройство добавило праздник первым.
     *
     * Время у посеянного праздника — постоянное и древнее ([SEEDED_AT]), а не «сейчас»: с «сейчас» праздник, посеянный
     * при первом старте нового устройства, оказывался новее копии из файла и включал обратно то, что на прежнем
     * устройстве выключили, — и расходился с ним. Теперь любая копия из файла новее посева.
     */
    fun seedHolidays(have: Set<String>, today: Long, now: Long): Change {
        val c = Change()
        for (h in Holidays.RU) {
            if (h.entryId in have) continue
            val first = h.rule.nextAfter(today - 1, today)
            c.put(
                EntryEntity(
                    id = h.entryId,
                    type = EntryType.HOLIDAY.name,
                    title = h.title,
                    dueDay = first,
                    originalDay = first,
                    repeatRule = RepeatRule.format(h.rule),
                    repeatAnchor = first,
                    remindDays = "1",
                    createdAt = SEEDED_AT,
                    updatedAt = SEEDED_AT,
                ),
            )
        }
        return c
    }

    /** Время записи, созданной не пользователем, а посевом: раньше любой настоящей правки. */
    const val SEEDED_AT = 0L

    // ---------- Списки (проекты) ----------

    /** Сохранить список; [old] = null — новый с id [id], в конце порядка ([lastOrder] — порядок последнего списка, считая удалённые). */
    fun saveList(old: ListEntity?, id: String, name: String, color: ListColor, lastOrder: Int, now: Long): Change {
        val order = old?.sortOrder ?: lastOrder + 1
        return Change().put(
            (old ?: ListEntity(id, name, color.name, order, createdAt = now, updatedAt = now))
                .copy(name = name.trim(), color = color.name, updatedAt = now, deleted = false),
        )
    }

    /** Список по имени из «@дом» ([lists] — все, включая удалённые): похожий живой или новый. Возвращает изменения и id списка. */
    fun listIdFor(lists: List<ListEntity>, name: String, now: Long, newId: () -> String): Pair<Change, String> {
        val live = lists.filter { !it.deleted }
        Lists.match(live.map { TaskListRef(it.id, it.name) }, name)?.let { return Change() to it.id }
        val title = name.trim().replaceFirstChar { it.titlecase() }
        val id = newId()
        val c = saveList(null, id, title, ListColor.next(live.map { it.color }), lists.maxOfOrNull { it.sortOrder } ?: -1, now)
        return c to id
    }

    /**
     * Удалить список: записи остаются, просто без списка. [members] — записи списка, включая удалённые.
     * С записей список снимается без нового времени правки: у устройства, отставшего от синхронизации, записи старые
     * (ещё «открытые», когда на другом телефоне задача уже выполнена), и с новым временем они возвращали бы
     * выполненные задачи в открытые. На другие устройства «без списка» уезжает с текстом самих записей при слиянии.
     */
    fun deleteList(old: ListEntity, members: List<EntryEntity>, now: Long): Change {
        val c = Change().put(old.copy(deleted = true, updatedAt = now))
        for (e in members) if (e.listId != null) c.put(e.copy(listId = null))
        return c
    }

    // ---------- Привычки ----------

    /** Создать или изменить привычку; [rule] = null — каждый день. Новая ведётся с [today]. */
    fun saveHabit(old: EntryEntity?, id: String, title: String, rule: RepeatRule?, remindAt: Int?, today: Long, now: Long, design: com.sonnik.pin.data.HabitDesign? = null): Change = Change().put(
        (old ?: EntryEntity(id = id, type = EntryType.HABIT.name, title = "", repeatAnchor = today, createdAt = now, updatedAt = now))
            .copy(extra = if (design == null) old?.extra else design.encode(old?.extra), title = title.trim(), repeatRule = rule?.let { RepeatRule.format(it) }, timeMinutes = remindAt, updatedAt = now),
    )

    /** Меняем только паузу в актуальной записи. Ноль дней означает досрочное возобновление. */
    fun pauseHabit(habit: EntryEntity, today: Long, days: Int, now: Long): Change? {
        if (habit.deleted || habit.entryType != EntryType.HABIT || days < 0) return null
        val design = habit.habitDesign()
        if (Habits.remainingPauseDays(design.breaks, today) == days.toLong()) return null
        val extra = design.pause(today, days).encode(habit.extra)
        return Change().put(habit.copy(extra = extra, updatedAt = now))
    }

    /**
     * Отметить привычку за [day] или снять отметку ([existing] — отметка за этот день из журнала, null — её нет).
     * Будущие дни не отмечаются: null — делать нечего.
     */
    fun toggleHabit(habit: EntryEntity, day: Long, today: Long, existing: JournalEntity?, now: Long): Change? =
        setHabit(habit, day, today, existing == null, existing, now)

    data class HabitMark(val entryId: String, val day: Long, val at: Long)

    fun habitMarks(events: List<JournalEntity>, zone: java.time.ZoneId): Map<String, Map<Long, Int>> =
        habitTimes(events.asSequence()
            .filter { it.kind == EntryType.HABIT.name && it.event == JournalEvent.DONE }
            .map { HabitMark(it.entryId, it.day, it.at) }, zone)

    /** Берём ранний момент до перевода в местное время. Не строим список на каждый день. */
    fun habitTimes(events: Sequence<HabitMark>, zone: java.time.ZoneId): Map<String, Map<Long, Int>> {
        val earliest = HashMap<String, MutableMap<Long, Long>>()
        for ((id, day, at) in events) {
            val marks = earliest.getOrPut(id) { LinkedHashMap() }
            val old = marks[day]
            if (old == null || at < old) marks[day] = at
        }
        return earliest.mapValues { (_, marks) -> marks.mapValues { (_, at) ->
            java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalTime().toSecondOfDay() / 60
        } }
    }

    /** Второй тап по тому же кружку привычки раньше этого срока после первого — двойное нажатие, а не «снять отметку». */
    const val HABIT_TAP_GUARD_MS = 600L

    fun isDoubleHabitTap(lastTapAt: Long, now: Long): Boolean = now - lastTapAt in 0 until HABIT_TAP_GUARD_MS

    /**
     * Привести отметку привычки за [day] к состоянию [done]: отметка уже такая — null (без записи в базу и лишнего
     * обновления экрана). Переключение «поставить и тут же снять» двумя быстрыми тапами так не теряется.
     */
    fun setHabit(habit: EntryEntity, day: Long, today: Long, done: Boolean, existing: JournalEntity?, now: Long): Change? {
        if (day > today) return null
        if (done == (existing != null)) return null
        if (existing != null) return Change().removeEvent(existing)
        if (day < (habit.repeatAnchor ?: today)) return null
        return Change().add(
            JournalEntity(
                entryId = habit.id,
                event = JournalEvent.DONE,
                day = day,
                at = now,
                kind = EntryType.HABIT.name,
                priority = habit.priority,
                rollovers = 0,
                onTime = day == today,
                occurrenceDay = day,
            ),
        )
    }

    // ---------- Фокус ----------

    /** Отрезок фокуса без задачи — entryId события журнала. */
    const val FOCUS_NO_TASK = "focus"

    /**
     * Записать минуты фокус-таймера: событие журнала FOCUS, минуты — в поле rollovers. Без задачи — entryId [FOCUS_NO_TASK];
     * [task] — запись задачи, если она есть. null — минут нет.
     */
    fun logFocus(task: EntryEntity?, taskId: String?, minutes: Int, startedAt: Long, day: Long): Change? {
        if (minutes <= 0) return null
        return Change().add(
            JournalEntity(
                entryId = taskId ?: FOCUS_NO_TASK,
                event = JournalEvent.FOCUS,
                day = day,
                at = startedAt,
                kind = task?.type ?: JournalEvent.FOCUS,
                priority = task?.priority ?: Priority.NORMAL.level,
                rollovers = minutes,
            ),
        )
    }

    // ---------- Вложения ----------

    /**
     * Приложить файл к записи. Больше [Attachments.MAX_BYTES] — ошибка; [used] — сколько уже занимают все вложения
     * (всего в Pin.zip помещается [Attachments.MAX_TOTAL_BYTES]); [id] — id нового вложения. Возвращает изменения
     * и вложение: его байты платформа сохраняет сама.
     */
    fun addAttachment(old: EntryEntity, name: String, bytes: Int, used: Long, id: String, now: Long): Pair<Change, Attachment> {
        // Тексты отказов показывает экран (сообщение после «Не удалось приложить файл: …»): они на языке интерфейса.
        require(bytes <= Attachments.MAX_BYTES) { tr("файл больше 10 МБ") }
        require(used + bytes <= Attachments.MAX_TOTAL_BYTES) {
            tr("вложения уже занимают {0} МБ, а всего в Pin.zip помещается 50 МБ", Attachments.megabytes(used))
        }
        val a = Attachment(id, Attachments.safeName(name))
        return Change().put(old.copy(attachments = Attachments.format(Attachments.parse(old.attachments) + a), updatedAt = now)) to a
    }

    /** Убрать вложение из записи. Возвращает изменения и убранное вложение (null — его в записи нет): файл удаляет платформа. */
    fun removeAttachment(old: EntryEntity, attachmentId: String, now: Long): Pair<Change, Attachment?> {
        val gone = Attachments.parse(old.attachments).firstOrNull { it.id == attachmentId } ?: return Change() to null
        return Change().put(old.copy(attachments = Attachments.format(Attachments.parse(old.attachments) - gone), updatedAt = now)) to gone
    }
}

/** Метаданные привычки синхронизируются через сохраняемые поля Markdown без миграции Room. */
data class HabitDesign(val icon: String = "", val color: Int = 0, val breaks: List<LongRange> = emptyList()) {
    fun pause(today: Long, days: Int): HabitDesign {
        val past = breaks.mapNotNull { r -> if (r.first < today) r.first..minOf(today - 1, r.last) else null }
        return copy(breaks = if (days == 0) past else past + listOf(today..today + days - 1))
    }

    fun encode(extra: String?): String? = MdFiles.encodeExtra(MdFiles.decodeExtra(extra).toMutableMap().apply {
        put("habit_icon", icon)
        put("habit_color", color.toString())
        put("habit_breaks", breaks.joinToString(";") { "${it.first}:${it.last}" })
        entries.removeAll { it.key in listOf("habit_icon", "habit_color", "habit_breaks") && (it.value.isEmpty() || it.value == "0") }
    })
}

internal fun EntryEntity.habitInfo(today: Long, marks: Map<Long, Int>): HabitInfo {
    val start = repeatAnchor ?: today
    val tracked = marks.filterKeys { it in start..today }
    val style = habitDesign()
    return HabitInfo(id, rule, start, tracked.keys, tracked, style.breaks, style.icon, style.color)
}

fun EntryEntity.habitDesign(): HabitDesign {
    return decodeHabitDesign(extra)
}

fun decodeHabitDesign(extra: String?): HabitDesign {
    val fields = MdFiles.decodeExtra(extra)
    return HabitDesign(fields["habit_icon"].orEmpty(), fields["habit_color"]?.toIntOrNull() ?: 0,
        fields["habit_breaks"].orEmpty().split(';').mapNotNull { pair ->
            val start = pair.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
            val end = pair.substringAfter(':').toLongOrNull() ?: return@mapNotNull null
            (start..end).takeIf { start <= end && start >= java.time.LocalDate.MIN.toEpochDay() && end < java.time.LocalDate.MAX.toEpochDay() }
        })
}
