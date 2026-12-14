package com.sonnik.pin.data

import com.sonnik.pin.engine.ImportReport
import com.sonnik.pin.engine.ImportedMoment
import com.sonnik.pin.engine.ImportedTask
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.Instant
import java.time.ZoneId

/** Сколько чего вышло из импорта — для итогового сообщения. */
data class ImportTotals(
    val tasks: Int = 0,
    val moments: Int = 0,
    /** Заведено новых списков. */
    val lists: Int = 0,
    /** Прочитанные записи уже были занесены прошлым импортом — не созданы заново. */
    val already: Int = 0,
    /** Закрытые (выполненные, отменённые) не перенесены, потому что `includeDone = false`. */
    val closedSkipped: Int = 0,
) {
    /** Строка итога для окна: «Задач: 5 · Важных дат: 1 · Списков: 2 · Уже было: 3». */
    fun summary(): String = listOfNotNull(
        tr("Задач: {0}", tasks),
        moments.takeIf { it > 0 }?.let { tr("Важных дат: {0}", it) },
        lists.takeIf { it > 0 }?.let { tr("Списков: {0}", it) },
        already.takeIf { it > 0 }?.let { tr("Уже было: {0}", it) },
        closedSkipped.takeIf { it > 0 }?.let { tr("Закрытые не перенесены: {0}", it) },
    ).joinToString(" · ")
}

/**
 * Импорт из других планировщиков: прочитанное ([ImportReport] от `PlannersImport`) → что записать ([Change]).
 * Одна копия для телефона и Windows, как [TaskEdits] и [RecordEdits]: правило чистое — ни базы, ни окон, всё
 * нужное платформа вычитывает заранее.
 *
 * - Списки заводятся по имени без учёта регистра, в порядке появления; совпало с живым списком — тот переиспользуется.
 * - Задачи — через [TaskEdits.create]. Повторяющаяся встаёт якорем не раньше сегодня, как задача с повтором из
 *   редактора, и всегда открыта: выполненный повтор у неё не переносится. Задача без дня остаётся без дня.
 * - Выполненная — `DONE` со временем, днём и событием журнала (как отметка), отменённая — «Не получилось» со своим
 *   событием; и те и другие — только при `includeDone = true`.
 * - Ежегодное событие — важная дата с напоминанием раз в год ([RecordEdits.saveMoment]).
 * - Повторный импорт того же файла не заводит двойников: ключ источника ([ImportedTask.sourceKey]) сохраняется
 *   в [EntryEntity.extra] (`source`, `source_id`). Запись с таким ключом уже есть — она не создаётся и не
 *   перезаписывается (правки пользователя важнее) и считается «уже было». Какие записи уже есть, правилу даёт
 *   карта [existing] — её собирает [sourceKeys] по записям, включая удалённые: то, что пользователь удалил,
 *   снова не заводится.
 */
object ImportEdits {
    /** Поля [EntryEntity.extra] записи, принесённой импортом: откуда она и её ключ в источнике. */
    const val EXTRA_SOURCE = "source"
    const val EXTRA_SOURCE_ID = "source_id"

    /**
     * [lists] — списки Pin, которые уже есть (все, включая удалённые); [today] — сегодняшний логический день; [now] —
     * момент импорта (время правки новых записей); [zone] — пояс, в котором время выполнения из файла превращается
     * в день; [newId] — генератор id; [existing] — «ключ источника → id записи» ([sourceKeys]).
     */
    fun apply(
        report: ImportReport,
        lists: List<ListEntity>,
        today: Long,
        now: Long,
        zone: ZoneId,
        newId: () -> String,
        includeDone: Boolean = true,
        existing: Map<String, String> = emptyMap(),
    ): Pair<Change, ImportTotals> {
        val c = Change()
        val known = ArrayList(lists)
        val seen = HashSet<String>(existing.keys)
        val listIds = HashMap<String, String>()
        var tasks = 0
        var moments = 0
        var createdLists = 0
        var already = 0
        var closedSkipped = 0
        for ((i, t) in report.tasks.withIndex()) {
            val closed = (t.done && t.repeat == null) || t.abandoned
            if (closed && !includeDone) {
                closedSkipped++
                continue
            }
            val key = report.taskKeys.getOrNull(i)
            if (key == null || !seen.add(key)) {
                already++
                continue
            }
            // Одно имя (без регистра) — один список: и среди существующих, и среди заведённых этим же импортом.
            val listId = t.listName?.let { name ->
                listIds.getOrPut(Search.normalize(name)) {
                    known.firstOrNull { !it.deleted && Search.normalize(it.name) == Search.normalize(name) }?.id
                        ?: newList(c, known, name, now, newId).also { createdLists++ }.id
                }
            }
            c.absorb(task(t, report.source.key, key, listId, today, now, zone, newId()))
            tasks++
        }
        for ((i, m) in report.moments.withIndex()) {
            val key = report.momentKeys.getOrNull(i)
            if (key == null || !seen.add(key)) {
                already++
                continue
            }
            c.absorb(moment(m, report.source.key, key, now, newId()))
            moments++
        }
        return c to ImportTotals(tasks, moments, createdLists, already, closedSkipped)
    }

    /** Ключ источника из «чужих» полей записи; null — запись принесена не импортом. */
    fun sourceKeyOf(extra: String?): String? {
        val fields = MdFiles.decodeExtra(extra)
        val source = fields[EXTRA_SOURCE]?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return source + ":" + fields[EXTRA_SOURCE_ID]?.trim().orEmpty()
    }

    /** «Ключ источника → id записи» по записям Pin — всё, включая удалённые: их параметр [existing] в [apply]. */
    fun sourceKeys(entries: Iterable<EntryEntity>): Map<String, String> {
        val out = HashMap<String, String>()
        for (e in entries) sourceKeyOf(e.extra)?.let { out.putIfAbsent(it, e.id) }
        return out
    }

    /** Новый список в конце порядка существующих; пишет его в [c] и запоминает в [known]. */
    private fun newList(c: Change, known: MutableList<ListEntity>, name: String, now: Long, newId: () -> String): ListEntity {
        val live = known.filter { !it.deleted }
        val list = RecordEdits.saveList(null, newId(), name.trim(), ListColor.next(live.map { it.color }), known.maxOfOrNull { it.sortOrder } ?: -1, now)
            .lists.values.first()
        c.put(list)
        known += list
        return list
    }

    /** День календаря (epoch day) момента [millis] в поясе [zone]. */
    private fun dayOf(millis: Long, zone: ZoneId): Long = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().toEpochDay()

    /** «Чужие» поля записи — ключ источника, каким он вычислен при импорте: по нему запись узнаёт себя при повторном импорте. */
    private fun extraOf(source: String, key: String): String? =
        MdFiles.encodeExtra(mapOf(EXTRA_SOURCE to source, EXTRA_SOURCE_ID to key.substringAfter(':')))

    /** Задача: открытая, выполненная или отменённая — закрытая со своим событием журнала. */
    private fun task(t: ImportedTask, source: String, key: String, listId: String?, today: Long, now: Long, zone: ZoneId, id: String): Change {
        val rule = t.repeat
        // Повторяющейся нужен день отсчёта: ряд начинается не раньше сегодня, иначе прошедшие повторы ночным переносом
        // посчитались бы пропусками. Задаче без дня редактор дня не ставит — день ниже обнуляется.
        val day = t.dueDay?.let { if (rule != null) maxOf(it, today) else it } ?: today
        val draft = TaskDraft(
            title = t.title, body = t.body, day = day, timeMinutes = t.timeMinutes.takeIf { t.dueDay != null }, priority = Priority.ofLevel(t.priority),
            tags = t.tags, repeat = rule, listId = listId,
        )
        val created = TaskEdits.create(draft, now, id).entries.values.first()
        // Время создания — из файла, когда оно разумно (не из будущего); время правки — момент импорта. День — как он вышел
        // из создания: у повторяющейся это первый повтор, а не прошедший день из файла; у задачи без дня — ничего.
        var entry = created.copy(
            dueDay = t.dueDay?.let { created.dueDay },
            originalDay = if (t.dueDay == null) null else created.originalDay,
            createdAt = t.createdAt?.takeIf { it > 0 && it <= now } ?: now,
            extra = extraOf(source, key),
        )
        val c = Change()
        // Повторяющаяся всегда открыта: выполненный повтор у неё не переносится.
        val event = when {
            rule != null -> null
            t.abandoned -> JournalEvent.FAILED
            t.done -> JournalEvent.DONE
            else -> null
        }
        if (event == null) return c.put(entry)
        val done = event == JournalEvent.DONE
        val hasTime = t.completedAt != null && t.completedAt <= now && t.completedAt > 0
        val at = if (hasTime) t.completedAt else now
        // День закрытия — из времени выполнения; его нет — день задачи (её и закрывали в её день), не позже сегодня.
        val closedDay = (if (hasTime) dayOf(at, zone) else t.dueDay?.takeIf { it <= today } ?: today).coerceAtMost(today)
        entry = entry.copy(
            status = (if (done) TaskStatus.DONE else TaskStatus.FAILED).name,
            completedAt = if (done) at else null,
            completedDay = if (done) closedDay else null,
        )
        // Пункты списка на момент выполнения — «История повторов» и «Подпункты» в «Итогах» (как у отметки).
        val (itemsDone, itemsTotal) = Markdown.checklist(entry.body)
        return c.put(entry).add(
            JournalEntity(
                entryId = id,
                event = event,
                day = closedDay,
                at = at,
                kind = entry.type,
                priority = entry.priority,
                rollovers = 0,
                onTime = done && (entry.originalDay == null || closedDay <= entry.originalDay),
                occurrenceDay = entry.originalDay,
                itemsDone = itemsDone.takeIf { done && itemsTotal > 0 },
                itemsTotal = itemsTotal.takeIf { done && itemsTotal > 0 },
            ),
        )
    }

    /** Ежегодное событие → важная дата, напоминающая каждый год. */
    private fun moment(m: ImportedMoment, source: String, key: String, now: Long, id: String): Change {
        val entry = RecordEdits.saveMoment(null, id, m.title, m.body, m.day, null, m.tags, now, remind = Moments.Remind(Moments.Every.YEAR))
            .entries.getValue(id)
        // Важной дате в файле нечем хранить время создания — ставится момент импорта, как у записи из редактора.
        return Change().put(entry.copy(extra = extraOf(source, key)))
    }
}
