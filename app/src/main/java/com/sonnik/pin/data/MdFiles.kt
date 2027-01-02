package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.JournalTable
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive

/**
 * Перевод записей, людей и журнала в .md-файлы и обратно (docs/FORMAT.md).
 * Чистые функции без Android: их же использует синхронизация с Google Диском.
 */
object MdFiles {
    /** Файл: путь внутри папки «Pin», содержимое и постоянный ключ (запись, человек или месяц журнала). */
    data class File(val path: String, val text: String, val key: String = "") {
        val folder: String get() = path.substringBeforeLast('/', "")
        val name: String get() = path.substringAfterLast('/')
    }

    /** Вручную добавленный файл .md из notes/ без шапки получает один id на обоих устройствах. */
    fun parseFile(path: String, text: String): MdDoc {
        val doc = MdDoc.parse(text)
        if (!path.startsWith("notes/") || !path.endsWith(".md", true)) return doc
        if (doc.string("type")?.let { it != "note" } == true) return doc
        val title = path.substringAfterLast('/').dropLast(3)
        val fields = LinkedHashMap(doc.fields)
        fields.putIfAbsent("type", "note")
        fields.getOrPut("id") { UUID.nameUUIDFromBytes(("Pin/" + path).toByteArray()).toString() }
        fields.getOrPut("title") { doc.body.lineSequence().firstOrNull { it.startsWith("# ") }?.drop(2)?.trim() ?: title }
        val folder = path.substringAfter("notes/").substringBeforeLast('/', "")
        if (folder.isNotEmpty()) fields.putIfAbsent("folder", folder)
        return MdDoc(fields, doc.body)
    }

    fun entryKey(id: String) = "e:$id"
    fun personKey(id: String) = "p:$id"
    fun journalKey(month: String) = "j:$month"

    /** Поля, которые Pin понимает; остальные хранятся в [EntryEntity.extra] и записываются обратно. */
    private val ENTRY_KEYS = setOf(
        "id", "type", "title", "due", "original", "time", "priority", "tags", "rollovers", "status", "completed",
        "completed_day", "repeat", "repeat_from", "person", "person_id", "people", "people_id", "birth_year", "remind", "gift_status", "price",
        "link", "occasion", "plan", "disabled", "deleted", "created", "updated", "remind_before", "list", "list_id", "attachments",
        "reminders", "untimed_reminders", "date", "end", "group", "ongoing", "remind_every", "completed_body", "comments",
    )

    /** Служебный ключ в [EntryEntity.extra]: тип, которого эта версия не знает (файл из более новой) — пишется обратно вместо выведенного. */
    const val UNKNOWN_TYPE = "_type"

    /** Поля, которые Pin понимает у человека и списка; остальные — в extra и записываются обратно. */
    private val PERSON_KEYS = setOf(
        "id", "type", "name", "relation", "deleted", "created", "updated", "phone", "social_links", "spouse_id", "spouse_updated", "gender",
    )
    private val LIST_KEYS = setOf("id", "type", "name", "color", "order", "deleted", "created", "updated")
    fun folderOf(type: EntryType): String = when (type) {
        EntryType.ONE_TIME, EntryType.RECURRING -> "tasks"
        EntryType.BIRTHDAY -> "birthdays"
        EntryType.HOLIDAY -> "holidays"
        EntryType.PLAN -> "plans"
        EntryType.GIFT -> "gifts"
        EntryType.HABIT -> "habits"
        EntryType.MOMENT -> "moments"
        EntryType.NOTE -> "notes"
    }

    private fun priorityName(level: Int) = when (Priority.ofLevel(level)) {
        Priority.LOW -> "low"
        Priority.NORMAL -> "normal"
        Priority.HIGH -> "high"
    }

    fun entryToDoc(e: EntryEntity, people: Map<String, PersonEntity>, zone: ZoneId, lists: Map<String, ListEntity> = emptyMap()): MdDoc =
        entryToDoc(e, people, lists, ExportDates())

    // Близкие записи часто имеют одну дату, а created совпадает с updated.
    // Держим только последние значения на время одной выгрузки.
    private class ExportDates {
        private var lastDay: Long? = null
        private var dayText = ""
        private var lastSecond: Long? = null
        private var instantText = ""

        fun day(value: Long): String {
            if (value != lastDay) {
                dayText = MdDoc.formatDay(value)
                lastDay = value
            }
            return dayText
        }

        fun instant(value: Long): String {
            val second = Math.floorDiv(value, 1000L)
            if (second != lastSecond) {
                instantText = MdDoc.formatInstant(value)
                lastSecond = second
            }
            return instantText
        }
    }

    private fun entryToDoc(
        e: EntryEntity, people: Map<String, PersonEntity>, lists: Map<String, ListEntity>, dates: ExportDates,
    ): MdDoc {
        val type = e.entryType
        val f = LinkedHashMap<String, Any>(20)
        val extra = decodeExtra(e.extra)
        f["id"] = e.id
        // Тип, которого эта версия не знает (файл из более новой), лежит в extra и пишется обратно; папка файла — как у выведенного типа.
        f["type"] = extra[UNKNOWN_TYPE] ?: type.name.lowercase()
        f["title"] = e.title
        e.dueDay?.let { f["due"] = dates.day(it) }
        e.originalDay?.takeIf { it != e.dueDay }?.let { f["original"] = dates.day(it) }
        e.momentDay?.let { f["date"] = dates.day(it) }
        e.momentEnd?.let { f["end"] = dates.day(it) }
        e.momentGroup?.let { f["group"] = it }
        if (e.momentOngoing) f["ongoing"] = "true"
        e.momentRemind?.let { f["remind_every"] = it }
        e.timeMinutes?.let { f["time"] = RuText.time(it) }
        if (e.remindBefore > 0) f["remind_before"] = e.remindBefore
        // Несколько напоминаний; «remind_before» остаётся для старых версий. Пустой список — «не напоминать».
        if (e.untimedReminders) f["untimed_reminders"] = "true"
        e.reminders?.let { f["reminders"] = com.sonnik.pin.engine.Reminders.parse(it, 0) }
        if (type != EntryType.NOTE && type != EntryType.HOLIDAY && type != EntryType.GIFT && type != EntryType.MOMENT) f["priority"] = priorityName(e.priority)
        e.tagList.takeIf { it.isNotEmpty() }?.let { f["tags"] = it }
        com.sonnik.pin.engine.Attachments.parse(e.attachments).takeIf { it.isNotEmpty() }?.let { list ->
            f["attachments"] = list.map { "${it.id}/${it.name}" }
        }
        e.listId?.let { id ->
            lists[id]?.let { f["list"] = it.name }
            f["list_id"] = id
        }
        if (e.rollovers > 0) f["rollovers"] = e.rollovers
        if (e.dueDay != null && type != EntryType.HOLIDAY) f["status"] = e.status.lowercase()
        e.completedAt?.let { f["completed"] = dates.instant(it) }
        e.completedDay?.let { f["completed_day"] = dates.day(it) }
        e.completedBody?.let { f["completed_body"] = it }
        // Комментарии — списком, по элементу на комментарий ([com.sonnik.pin.engine.Comments]); руками пишут и блоком «- ».
        e.comments?.split('\n')?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }?.let { f["comments"] = it }
        e.repeatRule?.let { f["repeat"] = it }
        e.repeatAnchor?.let { f["repeat_from"] = dates.day(it) }
        val responsible = e.personIdList
        // Один ответственный — как раньше, в «person»/«person_id»; двое и больше (1.08) — списком в своих полях.
        if (responsible.size > 1) {
            val names = responsible.mapNotNull { id -> people[id]?.let { "[[${it.name}]]" } }
            if (names.isNotEmpty()) f["people"] = names
            f["people_id"] = responsible
        } else {
            responsible.firstOrNull()?.let { id ->
                people[id]?.let { f["person"] = "[[${it.name}]]" }
                f["person_id"] = id
            }
        }
        e.birthYear?.let { f["birth_year"] = it }
        e.remindDays?.let { f["remind"] = it.split(',').filter(String::isNotBlank) }
        e.giftStatus?.let { f["gift_status"] = it.lowercase() }
        e.price?.let { f["price"] = it }
        e.link?.let { f["link"] = it }
        e.occasionId?.let { f["occasion"] = it }
        e.planScope?.let { f["plan"] = it }
        if (e.disabled) f["disabled"] = "true"
        if (e.deleted) f["deleted"] = "true"
        f["created"] = dates.instant(e.createdAt)
        f["updated"] = dates.instant(e.updatedAt)
        if (type == EntryType.NOTE && extra["archived"] == "true") f["archived"] = true
        for ((k, v) in extra) if (k != UNKNOWN_TYPE && k !in f) f[k] = v
        return MdDoc(f, e.body)
    }

    /**
     * Запись из файла. Поля, которых в файле нет, берутся из [existing] (или по умолчанию) — файл, где руками
     * оставили только заголовок и дату, не сбрасывает остальное. null — файл не похож на запись.
     */
    /** Полный файл, записанный Pin (а не короткая заметка руками): в нём отсутствующее поле значит «пусто». */
    private fun isComplete(doc: MdDoc): Boolean = doc.fields.containsKey("created") && doc.fields.containsKey("updated") &&
        (doc.fields.containsKey("type") || doc.fields.containsKey("name"))

    fun docToEntry(
        doc: MdDoc,
        existing: EntryEntity?,
        people: List<PersonEntity>,
        zone: ZoneId,
        now: Long,
        lists: List<ListEntity> = emptyList(),
    ): EntryEntity? {
        val title = doc.string("title")
            ?: doc.body.lineSequence().firstOrNull { it.startsWith("# ") }?.removePrefix("# ")?.trim()
            ?: existing?.title
            ?: return null
        // Файл без типа и без даты (заметка, созданная руками в Obsidian) становится планом «когда-нибудь».
        // Тип, которого эта версия не знает, ведёт себя как выведенный, а сам сохраняется в extra ([UNKNOWN_TYPE]).
        val declared = doc.string("type")
        val knownType = EntryType.parse(declared)
        val type = knownType ?: existing?.entryType
            ?: if (doc.string("plan") != null || doc.day("due") == null) EntryType.PLAN else EntryType.ONE_TIME
        val base = existing ?: EntryEntity(
            id = doc.string("id") ?: UUID.randomUUID().toString(),
            type = type.name,
            title = title,
            createdAt = doc.instant("created", zone) ?: now,
            updatedAt = now,
        )
        fun has(key: String) = doc.fields.containsKey(key)
        // Файл, записанный Pin (есть «type», «created» и «updated»), описывает запись целиком: нет поля — значит,
        // оно пустое (время убрали, вложение сняли, список очистили — это должно доехать до других устройств).
        // В коротком файле, набранном руками, недостающие поля берутся из уже известной записи.
        val full = isComplete(doc)
        fun <T> field(key: String, read: () -> T, empty: T, old: T): T = when {
            has(key) -> read()
            full -> empty
            else -> old
        }
        // Ответственные задачи: несколько (1.08) — списком «people_id» (или «person_id» списком); id нет — имена «[[Имя]]»
        // из «people»/«person». Первый по имени — как раньше: точное совпадение.
        val personIds = (doc.list("people_id") + doc.list("person_id")).map(String::trim).filter(String::isNotEmpty).distinct()
        val (onePerson, manyPeople) = responsibleFields(personIds.ifEmpty {
            (doc.list("people") + listOfNotNull(doc.string("person"))).map { it.removePrefix("[[").removeSuffix("]]").trim() }
                .mapNotNull { name -> people.firstOrNull { it.name == name }?.id }
        })
        val due = if (type == EntryType.NOTE) null else field("due", { doc.day("due") }, null, base.dueDay)
        val imported = base.copy(
            type = type.name,
            title = title,
            body = doc.body.trimEnd('\n'),
            dueDay = due,
            originalDay = when {
                has("original") -> doc.day("original")
                full || has("due") -> due
                else -> base.originalDay
            },
            momentDay = field("date", { doc.day("date") }, null, base.momentDay),
            momentEnd = field("end", { doc.day("end") }, null, base.momentEnd),
            momentRemind = field(
                "remind_every",
                { com.sonnik.pin.engine.Moments.parseRemind(doc.string("remind_every"))?.let(com.sonnik.pin.engine.Moments::format) },
                null,
                base.momentRemind,
            ),
            momentOngoing = field("ongoing", { doc.bool("ongoing") == true }, false, base.momentOngoing),
            momentGroup = field("group", { com.sonnik.pin.engine.Moments.groupName(doc.string("group")) }, null, base.momentGroup),
            timeMinutes = field("time", { parseTime(doc.string("time")) }, null, base.timeMinutes),
            attachments = field(
                "attachments",
                { com.sonnik.pin.engine.Attachments.format(doc.list("attachments").mapNotNull(com.sonnik.pin.engine.Attachments::parseOne)) },
                null,
                base.attachments,
            ),
            listId = when {
                has("list_id") -> doc.string("list_id")
                has("list") -> doc.string("list")?.let { n -> lists.firstOrNull { !it.deleted && it.name.equals(n.trim(), ignoreCase = true) }?.id }
                full -> null
                else -> base.listId
            },
            reminders = field(
                "reminders",
                { com.sonnik.pin.engine.Reminders.format(doc.list("reminders").mapNotNull { it.trim().toIntOrNull() }) },
                null,
                base.reminders,
            ),
            untimedReminders = field("untimed_reminders", { doc.bool("untimed_reminders") == true }, false, base.untimedReminders),
            remindBefore = field("remind_before", { doc.int("remind_before")?.coerceIn(0, com.sonnik.pin.engine.Reminders.MAX_ADVANCE) ?: 0 }, 0, base.remindBefore),
            // Приоритет у праздников и подарков не пишется — тогда прежний.
            priority = if (has("priority")) Priority.parse(doc.string("priority")).level else base.priority,
            tags = field("tags", { com.sonnik.pin.engine.Tags.normalize(doc.list("tags")) }, "", base.tags),
            rollovers = field("rollovers", { doc.int("rollovers") ?: 0 }, 0, base.rollovers),
            status = if (has("status")) TaskStatus.parse(doc.string("status")).name else base.status,
            completedAt = field("completed", { doc.instant("completed", zone) }, null, base.completedAt),
            completedDay = field("completed_day", { doc.day("completed_day") }, null, base.completedDay),
            completedBody = field("completed_body", { doc.string("completed_body") }, null, base.completedBody),
            comments = field("comments", { commentLines(doc).joinToString("\n") }, null, base.comments),
            repeatRule = field("repeat", { doc.string("repeat") }, null, base.repeatRule),
            repeatAnchor = field("repeat_from", { doc.day("repeat_from") }, null, base.repeatAnchor),
            personId = if (has("person_id") || has("person") || has("people_id") || has("people")) onePerson else if (full) null else base.personId,
            personIds = if (has("person_id") || has("person") || has("people_id") || has("people")) manyPeople else if (full) null else base.personIds,
            birthYear = field("birth_year", { doc.int("birth_year") }, null, base.birthYear),
            remindDays = field("remind", { doc.list("remind").joinToString(",") }, null, base.remindDays),
            giftStatus = field("gift_status", { doc.string("gift_status")?.uppercase() }, null, base.giftStatus),
            price = field("price", { doc.string("price") }, null, base.price),
            link = field("link", { doc.string("link") }, null, base.link),
            occasionId = field("occasion", { doc.string("occasion") }, null, base.occasionId),
            planScope = field("plan", { doc.string("plan") }, null, base.planScope) ?: if (type == EntryType.PLAN) "someday" else null,
            disabled = field("disabled", { doc.bool("disabled") == true }, false, base.disabled),
            deleted = field("deleted", { doc.bool("deleted") == true }, false, base.deleted),
            updatedAt = doc.instant("updated", zone) ?: now,
            // Укороченная шапка из текстового редактора не снимает архив, папку и историю.
            // У полного экспорта Pin отсутствующий флаг по-прежнему означает сброс.
            extra = encodeExtra(
                (if (type == EntryType.NOTE && !full && base.entryType == EntryType.NOTE) decodeExtra(base.extra) else emptyMap()) +
                    unknownFields(doc, declared, knownType == null)
            ),
        )
        return imported.withLocalSnooze(base)
    }

    /** Чужие поля файла и — если тип записи этой версии не знаком — сам тип под служебным ключом [UNKNOWN_TYPE]. */
    private fun unknownFields(doc: MdDoc, declared: String?, unknownType: Boolean): Map<String, Any> {
        val extra = doc.fields.filterKeys { it !in ENTRY_KEYS }.toMutableMap()
        if (unknownType && declared != null) extra[UNKNOWN_TYPE] = declared
        return extra
    }

    /** Элементы поля «comments»: список — как есть (в скобках или блоком «- »), одиночная строка — один элемент, запятые в ней не делят. */
    private fun commentLines(doc: MdDoc): List<String> = when (val v = doc.fields["comments"]) {
        is List<*> -> v.map { it.toString() }.filter { it.isNotBlank() }
        else -> listOfNotNull(doc.string("comments")?.takeIf { it.isNotBlank() })
    }

    private val TIME = Regex("""^(\d{1,2}):(\d{2})$""")

    private fun parseTime(text: String?): Int? {
        val m = TIME.matchEntire(text?.trim() ?: return null) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }

    fun personToDoc(p: PersonEntity, zone: ZoneId): MdDoc {
        val f = LinkedHashMap<String, Any>()
        f["id"] = p.id
        f["type"] = "person"
        f["name"] = p.name
        // Встроенная категория — именем enum маленькими буквами, своя — как есть.
        f["relation"] = Relation.known(p.relation)?.name?.lowercase() ?: p.relation
        p.gender?.let { f["gender"] = it }
        p.phone?.let { f["phone"] = it }
        p.socialLinks?.let { f["social_links"] = it.lines() }
        p.spouseId?.let { f["spouse_id"] = it }
        p.spouseUpdatedAt?.let { f["spouse_updated"] = it }
        if (p.deleted) f["deleted"] = "true"
        f["created"] = MdDoc.formatInstant(p.createdAt)
        f["updated"] = java.time.Instant.ofEpochMilli(p.updatedAt).toString()
        decodeExtra(p.extra).forEach { (k, v) -> if (k !in f) f[k] = v }
        return MdDoc(f, p.note)
    }

    fun docToPerson(doc: MdDoc, existing: PersonEntity?, zone: ZoneId, now: Long): PersonEntity? {
        val name = doc.string("name") ?: doc.string("title") ?: existing?.name ?: return null
        val base = existing ?: PersonEntity(
            id = doc.string("id") ?: UUID.randomUUID().toString(),
            name = name,
            relation = "OTHER",
            createdAt = doc.instant("created", zone) ?: now,
            updatedAt = now,
        )
        // Полная карточка передаёт и очистку поля, в кратком файле отсутствующие поля не трогаем.
        val full = isComplete(doc)
        fun keep(key: String) = !full && key !in doc.fields
        val links = when (val value = doc.fields["social_links"]) {
            is List<*> -> value.joinToString("\n")
            else -> doc.string("social_links").orEmpty()
        }
        return base.copy(
            name = name,
            gender = if (keep("gender")) base.gender else doc.string("gender")?.trim()?.ifBlank { null },
            phone = if (keep("phone")) base.phone else doc.string("phone")?.trim()?.ifBlank { null },
            socialLinks = if (keep("social_links")) base.socialLinks else ContactDraft.cleanLinks(links),
            spouseId = if (keep("spouse_id")) base.spouseId else doc.string("spouse_id"),
            spouseUpdatedAt = if (keep("spouse_updated")) base.spouseUpdatedAt else doc.long("spouse_updated"),
            relation = doc.string("relation")?.let(Relation::key) ?: base.relation,
            note = doc.body.trimEnd('\n'),
            // Файл Pin пишет «deleted» только у удалённых: нет поля в полном файле — не удалён.
            deleted = if (doc.fields.containsKey("deleted")) doc.bool("deleted") == true else if (isComplete(doc)) false else base.deleted,
            updatedAt = doc.instant("updated", zone) ?: now,
            extra = encodeExtra(doc.fields.filterKeys { it !in PERSON_KEYS }),
        )
    }

    fun listToDoc(l: ListEntity, zone: ZoneId): MdDoc {
        val f = LinkedHashMap<String, Any>()
        f["id"] = l.id
        f["type"] = "list"
        f["name"] = l.name
        f["color"] = l.color.lowercase()
        f["order"] = l.sortOrder
        if (l.deleted) f["deleted"] = "true"
        f["created"] = MdDoc.formatInstant(l.createdAt)
        f["updated"] = java.time.Instant.ofEpochMilli(l.updatedAt).toString()
        decodeExtra(l.extra).forEach { (k, v) -> if (k !in f) f[k] = v }
        return MdDoc(f, "")
    }

    fun docToList(doc: MdDoc, existing: ListEntity?, zone: ZoneId, now: Long): ListEntity? {
        val name = doc.string("name") ?: doc.string("title") ?: existing?.name ?: return null
        val base = existing ?: ListEntity(
            id = doc.string("id") ?: UUID.randomUUID().toString(),
            name = name,
            color = "BLUE",
            createdAt = doc.instant("created", zone) ?: now,
            updatedAt = now,
        )
        return base.copy(
            name = name,
            color = doc.string("color")?.let { com.sonnik.pin.engine.ListColor.parse(it).name } ?: base.color,
            sortOrder = doc.int("order") ?: base.sortOrder,
            // Файл Pin пишет «deleted» только у удалённых: нет поля в полном файле — не удалён.
            deleted = if (doc.fields.containsKey("deleted")) doc.bool("deleted") == true else if (isComplete(doc)) false else base.deleted,
            updatedAt = doc.instant("updated", zone) ?: now,
            extra = encodeExtra(doc.fields.filterKeys { it !in LIST_KEYS }),
        )
    }

    fun isList(doc: MdDoc): Boolean = doc.string("type").equals("list", ignoreCase = true)

    fun listKey(id: String) = "l:$id"

    fun isPerson(doc: MdDoc): Boolean = doc.string("type").equals("person", ignoreCase = true)
    fun isJournal(path: String, doc: MdDoc?): Boolean =
        path.startsWith("journal/") || doc?.string("type").equals("journal", ignoreCase = true)

    fun journalRow(j: JournalEntity) =
        JournalTable.Row(j.day, j.event, j.entryId, j.at, j.kind, j.priority, j.rollovers, j.onTime, j.occurrenceDay, j.itemsDone, j.itemsTotal)

    fun journalEntity(r: JournalTable.Row) = JournalEntity(
        entryId = r.entryId, event = r.event, day = r.day, at = r.at, kind = r.kind, priority = r.priority,
        rollovers = r.rollovers, onTime = r.onTime, occurrenceDay = r.occurrence, itemsDone = r.itemsDone, itemsTotal = r.itemsTotal,
    )

    /** Ключ события журнала для слияния без дублей. */
    /**
     * Ключ события журнала. Время — с точностью до секунды: в файлы оно пишется без миллисекунд,
     * и своё же событие, вернувшееся из файла синхронизации, не должно стать вторым (так было до 0.38).
     */
    fun journalKey(entryId: String, event: String, day: Long, at: Long) = "$entryId|$event|$day|${Math.floorDiv(at, 1000L)}"

    /** Ключ события, которое снимает «надгробие» [tombstone]. */
    fun removedKey(tombstone: JournalEntity) =
        journalKey(tombstone.entryId, tombstone.event.removePrefix("-"), tombstone.day, tombstone.at)

    // Те же четыре поля, что в journalKey, без создания строк для каждой строки журнала.
    private data class EventKey(val id: String, val event: String, val day: Long, val second: Long)

    /** Журнал без снятых событий (сами «надгробия» остаются — их нужно передавать дальше) и без двойников. */
    fun purgeRemoved(events: List<JournalEntity>): List<JournalEntity> {
        fun key(e: JournalEntity, event: String) = EventKey(e.entryId, event, e.day, Math.floorDiv(e.at, 1000L))
        val removed = HashSet<EventKey>()
        for (e in events) if (JournalEvent.isRemoved(e.event)) removed.add(key(e, e.event.removePrefix("-")))
        val seen = HashSet<EventKey>(events.size)
        return events.filterTo(ArrayList(events.size)) { e ->
            val id = key(e, e.event)
            seen.add(id) && (removed.isEmpty() || JournalEvent.isRemoved(e.event) || id !in removed)
        }
    }

    /** Одно выполнение и один отказ на повтор независимо от порядка импорта.
     * Для поздней копии передаём отмену, иначе она воскреснет после снятия ранней отметки. */
    fun mergeJournal(events: List<JournalEntity>): List<JournalEntity> {
        val active = purgeRemoved(events)
        val first = HashMap<Triple<String, String, Long>, JournalEntity>()
        var conflict = false
        fun key(e: JournalEntity) = Triple(e.entryId, e.event, e.occurrenceDay ?: e.day)
        for (e in active) {
            if (e.event != JournalEvent.DONE && e.event != JournalEvent.FAILED) continue
            val k = key(e)
            val prev = first[k]
            if (prev != null) conflict = true
            if (prev == null || e.at < prev.at) first[k] = e
        }
        if (!conflict) return active
        val cancellations = mutableListOf<JournalEntity>()
        val kept = active.filter { e ->
            if (e.event != JournalEvent.DONE && e.event != JournalEvent.FAILED) return@filter true
            val winner = first[key(e)]
            val keep = winner == null || winner === e
            if (!keep) cancellations += e.copy(id = 0, event = JournalEvent.removed(e.event))
            keep
        }
        return if (cancellations.isEmpty()) kept else kept + cancellations.sortedBy { it.at }
    }

    /** Имя файла записи до очистки знаков: у одноразовой задачи с днём и у важной даты с днём впереди стоит дата, иначе — заголовок. */
    fun entryName(e: EntryEntity): String = entryName(e, ExportDates())

    private fun entryName(e: EntryEntity, dates: ExportDates): String = when {
        e.entryType == EntryType.NOTE -> e.id
        e.entryType == EntryType.ONE_TIME && e.dueDay != null -> "${dates.day(e.dueDay)} ${e.title}"
        e.entryType == EntryType.MOMENT && e.momentDay != null -> "${dates.day(e.momentDay)} ${e.title}"
        else -> e.title
    }

    /** Все файлы папки «Pin». Имена уникальны; [includeDeleted] — для синхронизации, где удаления передаются пометкой. */
    fun export(
        entries: List<EntryEntity>,
        people: List<PersonEntity>,
        journal: List<JournalEntity>,
        zone: ZoneId,
        includeDeleted: Boolean,
        lists: List<ListEntity> = emptyList(),
    ): List<File> {
        val files = ArrayList<File>(entries.size + people.size + lists.size + 64)
        val used = HashSet<String>(entries.size + people.size + lists.size)
        // [name] — уже по правилу имён ([MdDoc.fileName]): у записей он берётся из кэша вместе с текстом.
        fun unique(folder: String, name: String, id: String): String {
            var path = "$folder/$name.md"
            if (!used.add(path.lowercase())) {
                val base = "$folder/$name (${id.take(8)})"
                path = "$base.md"
                var suffix = 2
                while (!used.add(path.lowercase())) path = "$base (${suffix++}).md"
            }
            return path
        }
        val byId = people.associateBy { it.id }
        val listsById = lists.associateBy { it.id }
        // Кэша текстов должно хватать на все записи — меньший на каждой выгрузке проходит заново (см. [TextCache]).
        entryTexts.fit(entries.size)
        for (l in lists.sortedBy { it.sortOrder }) {
            if (l.deleted && !includeDeleted) continue
            files += File(unique("lists", MdDoc.fileName(l.name), l.id), listToDoc(l, zone).render(), listKey(l.id))
        }
        for (p in people.sortedBy { it.name }) {
            if (p.deleted && !includeDeleted) continue
            files += File(unique("people", MdDoc.fileName(p.name), p.id), personToDoc(p, zone).render(), personKey(p.id))
        }
        // Сравнение без упаковки Long в объект: на большом профиле это сотни тысяч сравнений за выгрузку.
        val dates = ExportDates()
        for (e in entries.sortedWith(BY_DAY_TITLE)) {
            if (e.deleted && !includeDeleted) continue
            // Имя и текст файла зависят только от записи, имён людей и списка и часового пояса — неизменные не пересчитываем.
            val names = if (e.personId == null && e.personIds == null) null
                else e.personIdList.mapNotNull { byId[it]?.name }.takeIf { it.isNotEmpty() }
            val key = EntryTextKey(e, names, e.listId?.let { listsById[it]?.name }, zone)
            val ready = entryTexts.get(key) { Rendered(MdDoc.fileName(entryName(e, dates)), entryToDoc(e, byId, listsById, dates).render()) }
            files += File(unique(folderOf(e.entryType), ready.name, e.id), ready.text, entryKey(e.id))
        }
        if (journal.isNotEmpty()) {
            // Дней в журнале в разы меньше, чем событий: месяц считается один раз на день, без LocalDate и строки на событие.
            val from = journal.minOf { it.day }
            val to = journal.maxOf { it.day }
            val months = if (to - from <= DAYS_IN_TABLE) arrayOfNulls<String>((to - from + 1).toInt()) else null
            fun month(day: Long): String {
                val i = (day - from).toInt()
                return months?.get(i) ?: LocalDate.ofEpochDay(day).toString().take(7).also { months?.set(i, it) }
            }
            journal.groupBy { month(it.day) }.toSortedMap().forEach { (month, rows) ->
                val text = journalTexts.get(Triple(month, rows, zone)) { JournalTable.render(month, rows.map(::journalRow), zone) }
                files += File("journal/$month.md", text, journalKey(month))
            }
        }
        return files
    }

    /** Записи по порядку выгрузки: по дню (без даты — в конце), затем по заголовку. */
    private val BY_DAY_TITLE = Comparator<EntryEntity> { a, b ->
        val dayA = a.dueDay ?: Long.MAX_VALUE
        val dayB = b.dueDay ?: Long.MAX_VALUE
        if (dayA != dayB) dayA.compareTo(dayB) else a.title.compareTo(b.title)
    }

    /** Столько дней месяца журнала запоминаются в таблице (около 270 лет); шире — редкий день считается отдельно. */
    private const val DAYS_IN_TABLE = 100_000L

    private data class EntryTextKey(val entry: EntryEntity, val people: List<String>?, val list: String?, val zone: ZoneId)

    /** Готовый файл записи: имя (без папки и без «.md») и текст. */
    private class Rendered(val name: String, val text: String)

    /**
     * Готовые файлы: синхронизация и сохранение на Windows выгружают всё заново при каждой правке.
     *
     * Кэша должно хватать на все записи сразу. Когда он меньше, выгрузка (а она каждый раз идёт по одному и тому же
     * порядку) вытесняет только что использованные тексты и на следующем проходе не попадает ни разу — на профиле
     * больше ёмкости повторная выгрузка стоит как первая. Поэтому ёмкость подгоняется под число записей ([fit]),
     * но не выше [MAX]: выше предела память дороже времени.
     */
    private class TextCache<V>(initial: Int) {
        private var max = initial
        private var map = build()

        // Доступ по давности: если ёмкости всё же не хватило, первыми уходят тексты, к которым дольше всех не обращались.
        private fun build() = object : LinkedHashMap<Any, V>(1024, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Any, V>?) = size > this@TextCache.max
        }

        @Synchronized
        fun get(key: Any, render: () -> V): V = map[key] ?: render().also { map[key] = it }

        /** Чтобы [count] текстов поместились все (с запасом на прежние варианты той же записи — до и после правки). */
        @Synchronized
        fun fit(count: Int) {
            if (count <= max) return
            max = minOf(count + count / 8 + 1_000, MAX)
            map = build().also { it.putAll(map) }
        }

        private companion object {
            /** Предел ёмкости: на профиле в 71 360 записей тексты записей — 21 млн знаков (около 45 МБ в памяти); вдвое больше держать уже дорого. */
            const val MAX = 150_000
        }
    }

    private val entryTexts = TextCache<Rendered>(50_000)
    private val journalTexts = TextCache<String>(600)

    private val json = Json { ignoreUnknownKeys = true }

    fun encodeExtra(map: Map<String, Any>): String? {
        if (map.isEmpty()) return null
        val obj = JsonObject(map.mapValues { (_, v) -> JsonPrimitive(if (v is List<*>) v.joinToString(", ") else v.toString()) })
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    fun decodeExtra(text: String?): Map<String, String> {
        if (text.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.parseToJsonElement(text).let { it as JsonObject }.mapValues { it.value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())
    }
}
