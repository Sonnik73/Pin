package com.sonnik.pin.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Rollover
import com.sonnik.pin.engine.RolloverResult
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Schedule
import com.sonnik.pin.engine.StatEvent
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.engine.tr
import java.time.ZoneId

// Сущности без Android: этот файл вместе с MdFiles.kt и Archive.kt собирается и в программу для Windows (модуль desktop).
/**
 * Запись (задача, день рождения, план…). Дни — логические эпохальные дни.
 * id — UUID: он же станет id в .md-файле и при синхронизации.
 */
// Индексы — под реальные запросы: (deleted, dueDay) — «Сегодня»/календарь/виджеты, personId — экран «Люди»,
// completedDay — счётчик выполненных за день (doneCount и статистика).
@Entity(tableName = "entries", indices = [Index("dueDay"), Index("status"), Index("deleted", "dueDay"), Index("personId"), Index("completedDay")])
data class EntryEntity(
    @PrimaryKey val id: String,
    /** Имя [EntryType]. */
    val type: String,
    val title: String,
    /** Описание в markdown. */
    val body: String = "",
    /** День, на котором запись стоит сейчас (после переносов). null — без даты. */
    val dueDay: Long? = null,
    /** День, на который запись поставили изначально. */
    val originalDay: Long? = null,
    /** Время в минутах от полуночи; null — без времени. */
    val timeMinutes: Int? = null,
    /** [Priority.level]. */
    val priority: Int = Priority.NORMAL.level,
    /** Теги через запятую, без «#». */
    val tags: String = "",
    val rollovers: Int = 0,
    /** Имя [TaskStatus]. */
    val status: String = TaskStatus.OPEN.name,
    val completedAt: Long? = null,
    /** Логический день выполнения. */
    val completedDay: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** Удаление пометкой — нужно для синхронизации. */
    val deleted: Boolean = false,
    /** Правило повтора ([RepeatRule.format]) для периодических; для них [originalDay] — день текущего повтора. */
    val repeatRule: String? = null,
    /** День, от которого отсчитываются повторы. */
    val repeatAnchor: Long? = null,
    /** Человек: у дня рождения и подарка — чей он; у задачи — ответственный, когда он один ([com.sonnik.pin.data.Assignments]). */
    val personId: String? = null,
    /** Ответственные задачи, когда их двое и больше (1.08): id через запятую. Один ответственный лежит в [personId], как раньше. */
    val personIds: String? = null,
    /** Год рождения — для возраста. */
    val birthYear: Int? = null,
    /** За сколько дней напоминать о поводе: «7,1». */
    val remindDays: String? = null,
    /** Подарок: [GiftStatus], цена (как ввели), ссылка, повод (id записи дня рождения или праздника). */
    val giftStatus: String? = null,
    val price: String? = null,
    val link: String? = null,
    val occasionId: String? = null,
    /** План: горизонт ([PlanScope.format]). */
    val planScope: String? = null,
    /** Выключенный праздник: не показывается и не напоминает. */
    val disabled: Boolean = false,
    /** Неизвестные поля из .md-файла (JSON), чтобы записать их обратно без потерь. */
    val extra: String? = null,
    /** Напомнить заранее, минут до времени задачи (первое из напоминаний — для старых версий). */
    val remindBefore: Int = 0,
    /** «Отложить» из уведомления: напомнить не раньше этого момента. На этом устройстве, в файлы не пишется. */
    val snoozeUntil: Long? = null,
    /** Список (проект): «Дом», «Работа»… */
    val listId: String? = null,
    /** Вложения: «id/имя» через перевод строки ([com.sonnik.pin.engine.Attachments]). Файлы — в папке attachments. */
    val attachments: String? = null,
    /**
     * Напоминания: минуты до времени задачи через запятую («0,120,1440»), до пяти; "" — не напоминать;
     * null — запись из старой версии, тогда одно напоминание за [remindBefore].
     */
    val reminders: String? = null,
    /** Важная дата: день события ([EntryType.MOMENT]; у них нет [dueDay] — это не задача). */
    val momentDay: Long? = null,
    /** Важная дата-период: последний день (включительно); null — один день. */
    val momentEnd: Long? = null,
    /** Группа важной даты: «Отпуска», «Награды»; null — без группы. */
    val momentGroup: String? = null,
    /** Важная дата-период «по настоящее время»: окончания ещё нет ([momentEnd] пуст), дни идут. */
    val momentOngoing: Boolean = false,
    /** «Напоминать каждый…» у важной даты: «year», «month», «week:2»; null — не напоминать. */
    val momentRemind: String? = null,
    /**
     * Описание повтора периодической задачи на момент отметки выполнения (0.97). С этого момента в [body] — чистый
     * список следующего повтора, а по этому «Выполнено» показывает, что было отмечено, и возвращаются галочки,
     * если отметку снять. null — описание было пустым или повтор закрыла старая версия.
     */
    val completedBody: String? = null,
    /**
     * Комментарии к задаче (1.20) — по строке на комментарий ([com.sonnik.pin.engine.Comments]): появляются, когда задачу
     * выполняют или уточняют её данные, вместо правки описания. Комментарии принадлежат повтору: у периодической задачи каждый
     * помнит день своего повтора ([com.sonnik.pin.engine.TaskComment.of]) — новый повтор начинается без них, а записанное
     * за прошедшие повторы остаётся в записи. null — комментариев нет.
     */
    val comments: String? = null,
    /** В прежних задачах без времени хранилось «0» даже без выбора напоминания. */
    val untimedReminders: Boolean = false,
) : java.io.Serializable {
    val reminderList: List<Int> get() = com.sonnik.pin.engine.Reminders.parse(reminders, remindBefore)

    /** Не включать скрытые напоминания старых задач при обновлении, импорте и редактировании. */
    val activeReminders: List<Int>
        get() = if (timeMinutes != null || untimedReminders) reminderList else emptyList()

    /** Все комментарии записи по порядку добавления — всех повторов ([comments]). */
    val commentList: List<com.sonnik.pin.engine.TaskComment> get() = com.sonnik.pin.engine.Comments.parse(comments)

    /**
     * Повтор, к которому относятся новые комментарии: у периодической — день текущего повтора ([originalDay] записи,
     * досчитанной переносом на сегодня), у остальных записей — null. По нему же отбирают комментарии для экрана ([commentsFor]).
     */
    val commentOccurrence: Long? get() = if (entryType == EntryType.RECURRING) originalDay ?: dueDay else null

    /** Комментарии повтора [occurrence]: записанные в нём и те, что без дня; null — у разовой задачи все комментарии. */
    fun commentsFor(occurrence: Long?): List<com.sonnik.pin.engine.TaskComment> =
        if (occurrence == null) commentList else commentList.filter { it.of == null || it.of == occurrence }

    /** Комментарии текущего повтора — то, что показывают окно правки и лист печати. */
    fun shownComments(): List<com.sonnik.pin.engine.TaskComment> = commentsFor(commentOccurrence)

    /** Комментарии повтора, который показывает строка задачи: закрытый отметкой — своего дня, остальные — текущего ([shownComments]). */
    fun rowComments(task: TaskSnapshot): List<com.sonnik.pin.engine.TaskComment> =
        if (isCompletedOccurrence(task)) commentsFor(task.currentDay) else shownComments()

    /** Комментарии прошедших повторов — по дням повтора; текущий [occurrence] не входит. Для «Истории повторов». */
    fun pastComments(occurrence: Long?): Map<Long, List<com.sonnik.pin.engine.TaskComment>> =
        com.sonnik.pin.engine.Comments.byOccurrence(commentList).filterKeys { it != occurrence }

    /** Комментарии как текст для поиска: слова комментария и название его пункта всех повторов, без моментов; пусто — комментариев нет. */
    fun commentsText(): String = commentList.joinToString(" ") { c -> c.text + (c.item?.let { " $it" } ?: "") }

    val rule: RepeatRule? get() = RepeatRule.parse(repeatRule)

    /** Расписание периодической записи; null — запись не повторяется. */
    val schedule: Schedule?
        get() {
            if (entryType !in Rollover.SCHEDULED_TYPES) return null
            val r = rule ?: return null
            return Schedule(r, repeatAnchor ?: originalDay ?: dueDay ?: 0L, rollsOver = entryType == EntryType.RECURRING)
        }

    val entryType: EntryType get() = EntryType.parse(type) ?: EntryType.ONE_TIME
    val entryStatus: TaskStatus get() = TaskStatus.parse(status)
    val entryPriority: Priority get() = Priority.ofLevel(priority)
    val tagList: List<String>
        get() = when {
            tags.isEmpty() -> emptyList()
            ',' !in tags -> listOfNotNull(tags.trim().takeIf { it.isNotEmpty() })
            else -> tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }

    /** Ответственные задачи: несколько из [personIds], иначе один из [personId] — как [tagList] для тегов. */
    val personIdList: List<String>
        get() = personIds?.split(',')?.map(String::trim)?.filter(String::isNotEmpty) ?: listOfNotNull(personId)

    fun toSnapshot(): TaskSnapshot? {
        val day = dueDay ?: return null
        return TaskSnapshot(
            id = id,
            type = entryType,
            status = entryStatus,
            originalDay = originalDay ?: day,
            currentDay = day,
            timeMinutes = timeMinutes,
            priority = entryPriority,
            rollovers = rollovers,
            createdAt = createdAt,
            title = title,
            reminders = activeReminders,
            snoozeUntil = snoozeUntil,
        )
    }
}

/** У повтора уже может быть следующий срок. Добавляем его сегодняшнее выполнение
 * только если оно ещё не представлено самой записью. */
internal fun todayBoard(
    entries: Collection<EntryEntity>, byId: Map<String, EntryEntity>, today: Long, settle: Boolean = false,
): TodayBoard {
    val tasks = buildList {
        for (raw in entries) {
            val due = raw.dueDay ?: continue
            if (raw.deleted || raw.disabled || raw.entryType == EntryType.HOLIDAY) continue
            // Файл Windows может содержать завершённый повтор, который пора открыть.
            // Остальные старые выполнения и далёкие сроки не нужны на первом экране.
            val revive = settle && raw.entryStatus == TaskStatus.DONE && raw.entryType == EntryType.RECURRING
            if (!revive && raw.completedDay != today &&
                (raw.entryStatus != TaskStatus.OPEN || due > today + TodayBoard.UPCOMING_DAYS)) continue
            val entry = if (settle) raw.settledToday(today) else raw
            val task = entry.toSnapshot() ?: continue
            add(task)
            if (entry.completedDay == today && task.status != TaskStatus.DONE && entry.schedule != null) {
                add(task.copy(status = TaskStatus.DONE, currentDay = today, originalDay = today, rollovers = 0))
            }
        }
    }
    return TodayBoard.build(tasks, today, doneDayOf = { byId[it.id]?.completedDay })
}

/**
 * Поля ответственных задачи. Один ответственный лежит в [EntryEntity.personId] — как в версиях до 1.08, чтобы
 * старые файлы и записи не менялись; двое и больше — списком в [EntryEntity.personIds]. Первое — [EntryEntity.personId],
 * второе — [EntryEntity.personIds].
 */
fun responsibleFields(ids: List<String>): Pair<String?, String?> {
    val unique = ids.map(String::trim).filter(String::isNotEmpty).distinct()
    return unique.singleOrNull() to unique.takeIf { it.size > 1 }?.joinToString(",")
}

/** Назначить задачу людям [ids] — в том порядке, как их выбрали. */
fun EntryEntity.withResponsible(ids: List<String>): EntryEntity {
    val (one, many) = responsibleFields(ids)
    return copy(personId = one, personIds = many)
}

/**
 * Запись периодической задачи встала на повтор [occurrence] (результат [Rollover]). Другой повтор начинается
 * с чистого списка: галочки в описании снимаются, текст пунктов остаётся. Тот же повтор (переносится, не закрывшись) —
 * описание не трогается. Время изменения не меняется: ночной перенос — расчёт, его устройство повторяет само.
 */
fun EntryEntity.atOccurrence(occurrence: TaskSnapshot): EntryEntity {
    val same = occurrence.originalDay == (originalDay ?: dueDay)
    return copy(
        dueDay = occurrence.currentDay,
        originalDay = occurrence.originalDay,
        rollovers = occurrence.rollovers,
        body = if (same) body else Markdown.resetChecklist(body),
    )
}

/**
 * Галочки, перенесённые на новый повтор прежними версиями: до 0.97 выполненный повтор уводил задачу на следующий,
 * не снимая их. Если с отметки запись не правили (`updatedAt` равен моменту отметки), отмеченные пункты —
 * наследство выполненного повтора: они снимаются, а его описание запоминается как [EntryEntity.completedBody].
 * Расчёт, а не правка: `updatedAt` не меняется, каждое устройство приводит свою копию к тому же виду.
 */
fun EntryEntity.withoutLeftoverChecks(): EntryEntity {
    if (completedBody != null || completedAt == null || updatedAt != completedAt || entryStatus != TaskStatus.OPEN || schedule == null) return this
    val fresh = Markdown.resetChecklist(body)
    if (fresh == body) return this
    return copy(body = fresh, completedBody = body)
}

/**
 * Периодическая задача, застрявшая «выполненной»: до 0.98 выполненной разовой задаче можно было задать повтор,
 * и она оставалась со статусом DONE — не переносилась, не показывалась на «Сегодня» и не напоминала.
 * Открывается на ближайший повтор с сегодняшнего дня, как новый план: пропуски за прошлое не считаются.
 * Расчёт, а не правка: `updatedAt` не меняется.
 */
fun EntryEntity.revived(today: Long): EntryEntity {
    if (entryType != EntryType.RECURRING || entryStatus != TaskStatus.DONE) return this
    // Правило не разбирается — открывать не на что: такая задача закрывается отметкой как разовая и остаётся выполненной.
    val first = schedule?.let { s -> s.rule.nextAfter(today - 1, s.anchor) } ?: return this
    return copy(status = TaskStatus.OPEN.name, originalDay = first, dueDay = first, rollovers = 0)
}

/**
 * Запись на [today] — расчётом, без журнала (журнал пишет ночной перенос хранилища, а [Rollover.apply] там тот же):
 * застрявшая «выполненной» периодическая открыта на ближайший повтор ([revived]), чек-лист повтора — с чистого листа
 * ([withoutLeftoverChecks], а на новом повторе — [atOccurrence]), невыполненная с прошлых дней перенесена на сегодня.
 * Одно место для всех, кто показывает и правит запись до того, как её перенесли: Windows читает файл, который переносит
 * телефон; телефону с уже перенесёнными записями это ничего не меняет.
 */
fun EntryEntity.settledToday(today: Long): EntryEntity {
    val settled = revived(today).withoutLeftoverChecks()
    val snapshot = settled.toSnapshot() ?: return settled
    val result = Rollover.apply(snapshot, today, settled.schedule) ?: return settled
    return settled.atOccurrence(result.task)
}

/**
 * События журнала за переносы одной записи — по расчёту [result] ([Rollover.apply] от сохранённого состояния записи):
 * ROLLED на каждую ночь и MISSED на каждый повтор, закрытый следующим. Счётчик переносов идёт от сохранённого, обнуляясь
 * на пропущенных повторах. Праздник — событие, а не задача: в журнал и статистику не попадает.
 * Время события — момент границы логического дня ([startOf]), когда перенос «случился», а не момент досчёта.
 */
fun EntryEntity.rolloverEvents(result: RolloverResult, startOf: (day: Long) -> Long): List<JournalEntity> {
    if (entryType == EntryType.HOLIDAY) return emptyList()
    var counter = rollovers
    var occurrence = originalDay ?: dueDay
    val timeline = (result.events.map { it.toDay to null } + result.missed.map { it.closedOn to it }).sortedBy { it.first }
    val events = ArrayList<JournalEntity>()
    for ((toDay, missed) in timeline) {
        if (missed != null) {
            events += JournalEntity(
                entryId = id,
                event = JournalEvent.MISSED,
                day = missed.occurrenceDay,
                at = startOf(missed.closedOn),
                kind = type,
                priority = priority,
                rollovers = missed.rollovers,
                occurrenceDay = missed.occurrenceDay,
            )
            counter = 0
            occurrence = missed.closedOn
        } else {
            counter++
            events += JournalEntity(
                entryId = id,
                event = JournalEvent.ROLLED,
                day = toDay - 1,
                at = startOf(toDay),
                kind = type,
                priority = priority,
                rollovers = counter,
                occurrenceDay = occurrence,
            )
        }
    }
    return events
}

/** Карточка показывает повтор периодической задачи, закрытый отметкой в день [task.currentDay]. */
fun EntryEntity.isCompletedOccurrence(task: TaskSnapshot): Boolean =
    task.status == TaskStatus.DONE && schedule != null && completedDay == task.currentDay

/** Описание для карточки [task]: выполненный повтор — каким оно было в момент отметки, в [EntryEntity.body] уже следующий. */
fun EntryEntity.bodyFor(task: TaskSnapshot): String = if (isCompletedOccurrence(task)) completedBody ?: body else body

/**
 * Когда выполнена показанная карточкой [task] задача (epoch millis) — для подписи «выполнено …». У периодической записи один
 * момент на все повторы — последний: он принадлежит только повтору, закрытому в день [task.currentDay]; у прочих повторов
 * день известен из журнала, а время — нет. null — задача не выполнена или момент не сохранился (отметка старой версии).
 */
fun EntryEntity.completedMoment(task: TaskSnapshot): Long? =
    completedAt?.takeIf { task.status == TaskStatus.DONE && (schedule == null || completedDay == task.currentDay) }

/**
 * Подпись «выполнено …» для карточки [task]: «выполнено вчера в 09:05», когда момент сохранился ([completedMoment]);
 * у отметки старой версии момента нет — только день, как прежде. null — не выполнена или это прошедший повтор периодической
 * (у записи момент последнего выполнения — не его). [today] и [zone] — сегодняшние день и пояс устройства.
 */
fun EntryEntity.doneLabel(task: TaskSnapshot, today: Long, zone: ZoneId): String? {
    if (task.status != TaskStatus.DONE) return null
    val at = completedMoment(task)
    return when {
        at != null -> RuText.done(at, today, zone)
        completedAt == null -> completedDay?.let { tr("выполнено {0}", RuText.relativeDay(it, today)) }
        else -> null
    }
}

/**
 * Важная дата или период — одно правило для телефона и Windows. [end] раньше или равен [day] — просто дата.
 * Новая запись — с id [id]; прежняя [old] сохраняет id, создание и всё прочее.
 */
fun momentEntry(
    old: EntryEntity?,
    id: String,
    title: String,
    body: String,
    day: Long,
    end: Long?,
    tags: String,
    now: Long,
    group: String? = null,
    ongoing: Boolean = false,
    remind: com.sonnik.pin.engine.Moments.Remind? = null,
): EntryEntity =
    (old ?: EntryEntity(id = id, type = EntryType.MOMENT.name, title = "", createdAt = now, updatedAt = now)).copy(
        type = EntryType.MOMENT.name,
        title = title.trim(),
        body = body,
        momentDay = day,
        momentEnd = end?.takeIf { it > day && !ongoing }?.coerceAtMost(day + com.sonnik.pin.engine.Moments.MAX_PERIOD_DAYS - 1),
        momentOngoing = ongoing,
        momentRemind = remind?.let(com.sonnik.pin.engine.Moments::format),
        momentGroup = com.sonnik.pin.engine.Moments.groupName(group),
        tags = tags,
        updatedAt = now,
    )

/** Важная дата для статистики; null — запись не важная дата (или без дня). */
fun EntryEntity.toMoment(): com.sonnik.pin.engine.Moments.Entry? {
    if (entryType != EntryType.MOMENT || deleted) return null
    val day = momentDay ?: return null
    return com.sonnik.pin.engine.Moments.Entry(
        id, title, day, momentEnd, momentOngoing, momentGroup, com.sonnik.pin.engine.Moments.parseRemind(momentRemind),
    )
}

/**
 * Журнал событий: выполнения, переносы, пропуски. Из него считается статистика
 * и отдаются данные Крепости; в .md он выгружается помесячно (journal/2026-11.md).
 */
@Entity(tableName = "journal", indices = [Index("day"), Index("entryId"), Index("at")])
data class JournalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val entryId: String,
    /** [JournalEvent]. */
    val event: String,
    /** Логический день события: для DONE — день выполнения, для ROLLED и MISSED — день, который не выполнен. */
    val day: Long,
    /** Момент записи события, epoch millis. */
    val at: Long,
    /** Тип записи на момент события. */
    val kind: String,
    val priority: Int,
    /** Сколько раз запись переносилась к моменту события. */
    val rollovers: Int,
    /** Для DONE: выполнено не позже исходного дня. */
    val onTime: Boolean = false,
    /** День повтора (для периодических) или исходный день задачи. */
    val occurrenceDay: Long? = null,
    /**
     * Для DONE: отмечено пунктов списка в описании из скольких на момент выполнения (0.98) — «История повторов»
     * и «Подпункты» в «Итогах». null — списка не было или событие записано старой версией.
     */
    val itemsDone: Int? = null,
    val itemsTotal: Int? = null,
)

fun JournalEntity.toStatEvent() = StatEvent(
    entryId, event, day, EntryType.parse(kind) ?: EntryType.ONE_TIME, priority, rollovers, onTime,
    occurrenceDay, itemsDone, itemsTotal, timestamp = at,
)

object JournalEvent {
    const val DONE = "DONE"
    const val ROLLED = "ROLLED"
    const val MISSED = "MISSED"

    /** «Не получилось выполнить» (1.02): попытка была, сделать не вышло. День — как у DONE и MISSED. */
    const val FAILED = "FAILED"
    /** Отрезок фокус-таймера; минуты — в поле rollovers. */
    const val FOCUS = "FOCUS"

    /**
     * «Надгробие» снятой отметки: то же событие с минусом («-DONE»), те же запись, день и время.
     * Журнал между устройствами только складывается, поэтому снятие тоже передаётся записью: увидев её,
     * каждое устройство удаляет у себя исходное событие и больше его не принимает.
     */
    fun removed(event: String): String = "-$event"

    fun isRemoved(event: String): Boolean = event.startsWith("-")
}

/** Человек из справочника: к нему привязаны день рождения и подарки; ему же поручают задачи и их пункты. */
@Entity(tableName = "people")
data class PersonEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** [com.sonnik.pin.engine.Relation]. */
    val relation: String,
    val note: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    /** Неизвестные поля из .md-файла (JSON), чтобы записать их обратно без потерь — как у записи ([EntryEntity.extra]). */
    val extra: String? = null,
    /** Телефон хранится текстом, с международным префиксом и форматированием. */
    val phone: String? = null,
    /** Одна ссылка на строку. */
    val socialLinks: String? = null,
    /** Ссылка на вторую карточку. Категория relation описывает отношение человека к владельцу Pin. */
    val spouseId: String? = null,
    /** Момент установки или снятия связи, независимый от правок самой карточки. */
    val spouseUpdatedAt: Long? = null,
    /** Необязательное значение из карточки. Старые записи остаются без отметки. */
    val gender: String? = null,
)

/** Список (проект) записей с цветом. */
@Entity(tableName = "lists")
data class ListEntity(
    @PrimaryKey val id: String,
    val name: String,
    /** [com.sonnik.pin.engine.ListColor]. */
    val color: String,
    val sortOrder: Int = 0,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    /** Неизвестные поля из .md-файла (JSON), чтобы записать их обратно без потерь — как у записи ([EntryEntity.extra]). */
    val extra: String? = null,
)

/** Настройки: одна строка с id = 0. */
@Entity(tableName = "settings")
data class SettingsEntity(
    @PrimaryKey val id: Int = 0,
    /** Начало логического дня, минуты от полуночи. */
    val dayBoundaryMinutes: Int = 4 * 60,
    /** Последний день, до которого досчитан перенос. */
    val lastRolloverDay: Long = 0,
    /** Последнее изменение данных — для info.last_changed_at. */
    val lastChangedAt: Long = 0,
    /** Утренняя сводка: включена и во сколько (минуты от полуночи). */
    val morningEnabled: Boolean = true,
    val morningMinutes: Int = 8 * 60,
    /** Последний логический день, за который показана утренняя сводка. */
    val lastMorningDay: Long = 0,
    /** Напоминания по времени задач. */
    val remindersEnabled: Boolean = true,
    /** До какого момента напоминания уже показаны. */
    val lastReminderAt: Long = 0,
    /** Разрешение на уведомления уже спрашивали. */
    val notificationsAsked: Boolean = false,
    /** Синхронизация с Google Диском включена. */
    val syncEnabled: Boolean = false,
    /** Момент начала последней успешной синхронизации. */
    val lastSyncAt: Long = 0,
    /** Ошибка последней синхронизации; null — всё хорошо. */
    val lastSyncError: String? = null,
    /**
     * MD5 файла Pin.zip после последней синхронизации с ним (прочитан и слит или записан).
     * Файл не изменился, а база — тоже: синхронизация ничего не делает (0.85). null — сверять полностью.
     */
    val fileSyncHash: String? = null,
    /**
     * Размер и время изменения документа «размер#время» при прошлой синхронизации (0.91): совпадают —
     * файл не читаем и не хэшируем вовсе. null или нули в данных — провайдер не отдаёт, сверяем как раньше.
     */
    val fileSyncStat: String? = null,
    /** Локальное время отсчёта для задач без времени на этом устройстве. */
    val untimedMinutes: Int = com.sonnik.pin.engine.Reminders.DEFAULT_UNTIMED_MINUTES,
)

/** Поздравление доступно с появления в «Скоро» или с более раннего напоминания.
 * Дальнюю дату не отмечаем повторно, когда запись уже перешла на следующий год. */
internal fun EntryEntity.canMarkBirthday(today: Long): Boolean {
    if (entryType != EntryType.BIRTHDAY) return true
    val day = dueDay ?: return false
    if (day == today) return true
    val lead = maxOf(TodayBoard.UPCOMING_DAYS, Occasions.parseRemindDays(remindDays).firstOrNull() ?: 0)
    if (day <= today || day - today > lead || (originalDay ?: day) != day) return false
    val yearly = rule as? RepeatRule.Yearly ?: return false
    return yearly.nextAfter(today - 1, repeatAnchor ?: day) == day
}

/** Статистика учитывает фактический день отметки, календарь показывает торт в день рождения. */
internal val JournalEntity.calendarDay: Long
    get() = if (kind == EntryType.BIRTHDAY.name && event == JournalEvent.DONE && occurrenceDay != null &&
        occurrenceDay - day in 1L..Occasions.MAX_REMIND_DAYS.toLong()) occurrenceDay else day

/** Подпись события остаётся в календаре после досрочного поздравления.
 * Для напоминаний используется только очередной незакрытый повтор. */
internal fun EntryEntity.occasionDays(from: Long, to: Long): List<Long> {
    val due = dueDay ?: return emptyList()
    val schedule = schedule
    return buildList {
        if (entryType == EntryType.BIRTHDAY && completedDay != null && schedule?.rule is RepeatRule.Yearly) {
            val marked = schedule.rule.nextAfter(completedDay - 1, schedule.anchor)
            if (marked > completedDay && marked < due && marked in from..to &&
                marked - completedDay <= Occasions.MAX_REMIND_DAYS) add(marked)
        }
        if (entryStatus == TaskStatus.OPEN && due in from..to) add(due)
        if (schedule != null) addAll(RepeatRule.occurrences(schedule.rule, schedule.anchor, maxOf(due + 1, from), to))
    }
}
