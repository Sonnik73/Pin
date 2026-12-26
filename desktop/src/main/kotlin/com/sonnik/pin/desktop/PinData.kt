package com.sonnik.pin.desktop

import com.sonnik.pin.data.habitDesign
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.DeletedTargets
import com.sonnik.pin.data.RecordMerge
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.settledToday
import com.sonnik.pin.data.toMoment
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.CalendarEvent
import com.sonnik.pin.engine.DayMarks
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Habits
import com.sonnik.pin.engine.HolidayKind
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.Moments
import com.sonnik.pin.engine.JournalTable
import com.sonnik.pin.engine.MarkItem
import com.sonnik.pin.engine.MarkKind
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.MonthMarks
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.engine.tr
import java.io.ByteArrayInputStream
import java.time.ZoneId

/**
 * Всё содержимое Pin.zip в памяти: записи, люди, списки, журнал и вложения.
 * Чистые функции без окон — те же правила, что на телефоне (вкладки «Сегодня» и «Календарь»).
 */
class PinData(
    val entries: List<EntryEntity>,
    val people: List<PersonEntity>,
    val lists: List<ListEntity>,
    val journal: List<JournalEntity>,
    /** Вложения: путь в архиве (attachments/<id>/<имя>) → байты. */
    val blobs: Map<String, ByteArray>,
) {
    /** Только для чтения в календаре и на «Сегодня»; изменения всегда применяются к полным данным. */
    fun calendarView(disabled: Set<com.sonnik.pin.engine.Feature>): PinData {
        if (disabled.isEmpty()) return this
        val shown = entries.filter { com.sonnik.pin.engine.Feature.visible(it.entryType, disabled) }
        return if (shown.size == entries.size) this else PinData(shown, people, lists, journal, blobs)
    }

    val byId: Map<String, EntryEntity> = entries.associateBy { it.id }
    val listsById: Map<String, ListEntity> = lists.filter { !it.deleted }.associateBy { it.id }
    private val names: Map<String, String> = people.filter { !it.deleted }.associate { it.id to it.name }

    /** Видимые записи: не удалённые и не выключенные. */
    val rankedTags by lazy { com.sonnik.pin.engine.Tags.ranked(entries.filterNot { it.deleted }.flatMap { it.tagList }) }
    private val live: List<EntryEntity> = entries.filter { !it.deleted && !it.disabled }

    fun blob(a: Attachment): ByteArray? = blobs[a.path]

    /**
     * Экран «Сегодня». Если телефон давно не синхронизировался, перенос досчитывается здесь же —
     * только для показа, в файл ничего не пишется.
     */
    fun board(today: Long): TodayBoard {
        // Зависшая «выполненной» периодическая показывается открытой на сегодняшнем повторе — телефон откроет её при переносе;
        // невыполненная с прошлых дней — перенесённой на сегодня. Расчёт общий (settledToday) — тот же, что в карточке и правке.
        val dated = live.filter { it.dueDay != null }.map { it.settledToday(today) }
        val snapshots = dated.mapNotNull { it.toSnapshot() }
        val doneRecurring = dated
            .filter { it.schedule != null && it.completedDay == today }
            .mapNotNull { e -> e.toSnapshot()?.copy(status = TaskStatus.DONE, currentDay = today, originalDay = today, rollovers = 0) }
        return TodayBoard.build(snapshots + doneRecurring, today, doneDayOf = { byId[it.id]?.completedDay })
    }

    private val habitMarks by lazy { com.sonnik.pin.data.RecordEdits.habitMarks(journal, systemZone()) }
    val habitDays by lazy { habitMarks.mapValues { it.value.keys } }

    fun habitInfo(e: EntryEntity, today: Long): HabitInfo {
        val marks = habitMarks[e.id].orEmpty()
        return e.habitDesign().let { style -> HabitInfo(e.id, e.rule, e.repeatAnchor ?: today, marks.keys, marks, style.breaks, style.icon, style.color) }
    }

    /** Привычки на «Сегодня»: по расписанию на сегодня или уже отмеченные сегодня. */
    fun habitsFor(today: Long): List<Pair<EntryEntity, HabitInfo>> =
        live.filter { it.entryType == EntryType.HABIT }.sortedBy { it.createdAt }
            .map { it to habitInfo(it, today) }
            .filter { (_, info) -> Habits.isScheduled(info, today) || today in info.doneDays }

    /** Подпись записи для экрана: у дня рождения — имя человека. */
    fun titleOf(e: EntryEntity): String =
        if (e.entryType == EntryType.BIRTHDAY) e.personId?.let(names::get)?.let { "🎂 $it" } ?: e.title else e.title

    /** Значки дней [from]..[to] — как у вкладки «Календарь» и виджета. */
    fun monthMarks(from: Long, to: Long, today: Long): Map<Long, DayMarks> {
        val items = ArrayList<MarkItem>()
        for ((day, kind, e) in dayItemsBetween(from, to, today)) {
            items += MarkItem(
                day, kind, e.entryType, e.entryPriority == Priority.HIGH,
                dayOff = e.entryType != EntryType.HOLIDAY || Holidays.kindOf(e.id) == HolidayKind.DAY_OFF,
            )
        }
        return MonthMarks.build(items)
    }

    /** Что стоит на день: открытое (с учётом переноса на сегодня), будущие повторы и выполненное. */
    data class DayItem(val day: Long, val kind: MarkKind, val entry: EntryEntity)

    fun dayItemsBetween(from: Long, to: Long, today: Long): List<DayItem> {
        val result = ArrayList<DayItem>()
        for (raw in live) {
            if (raw.entryType == EntryType.HABIT || raw.dueDay == null) continue
            // Как на телефоне после ночного переноса: невыполненное — на сегодня, прошедший повтор — на следующий.
            val e = Edits.rolled(raw, today)
            val due = e.dueDay ?: continue
            if (e.entryStatus == TaskStatus.OPEN && due in from..to) result += DayItem(due, MarkKind.OPEN, raw)
            val schedule = e.schedule ?: continue
            val start = maxOf(e.originalDay ?: due, due)
            for (d in RepeatRule.occurrences(schedule.rule, schedule.anchor, maxOf(start + 1, from), to)) {
                result += DayItem(d, MarkKind.PROJECTED, raw)
            }
        }
        for (ev in journal) {
            if (ev.event != JournalEvent.DONE || ev.day !in from..to) continue
            val e = byId[ev.entryId] ?: continue
            if (e.deleted || e.entryType == EntryType.HABIT) continue
            result += DayItem(ev.day, MarkKind.DONE, e)
        }
        return result.distinctBy { Triple(it.day, it.kind, it.entry.id) }
    }

    /** Дни рождения и праздники в [from]..[to]. */
    fun monthEvents(from: Long, to: Long, withMoments: Boolean = true): List<CalendarEvent> {
        val result = ArrayList<CalendarEvent>()
        for (raw in live) {
            if (raw.entryType != EntryType.BIRTHDAY && raw.entryType != EntryType.HOLIDAY || raw.dueDay == null) continue
            val e = Edits.rolled(raw, today = from.coerceAtLeast(raw.dueDay))
            val due = e.dueDay ?: continue
            val days = buildList {
                if (e.entryStatus == TaskStatus.OPEN) add(due)
                e.schedule?.let { s -> addAll(RepeatRule.occurrences(s.rule, s.anchor, maxOf(due + 1, from), to)) }
            }.filter { it in from..to }
            for (d in days) {
                result += if (e.entryType == EntryType.BIRTHDAY) {
                    // «Поздравить: » — приставка в названии записи, которую пишет телефон (RecordEdits): данные, не интерфейс.
                    val name = e.personId?.let(names::get) ?: e.title.removePrefix("Поздравить:").trim()
                    CalendarEvent(d, true, name, Occasions.ageOn(e.birthYear, d))
                } else {
                    CalendarEvent(d, false, e.title, emoji = Holidays.kindOf(e.id).emoji)
                }
            }
        }
        // Важные даты с напоминанием — в их дни.
        if (withMoments) result += Moments.calendarEvents(live.mapNotNull { it.toMoment() }, from, to)
        return result.sortedBy { it.day }
    }

    /**
     * Ближайшие дни рождения и праздники — для шапки «Сегодня»; важные даты — как в «Сегодня» на телефоне
     * (годовщина за неделю, ежемесячное накануне, еженедельное в сам день).
     */
    fun upcomingEvents(today: Long, days: Int = 14): List<CalendarEvent> =
        (
            monthEvents(today, today + days, withMoments = false) +
                Moments.upcoming(live.mapNotNull { it.toMoment() }, today).map { (d, m) ->
                    CalendarEvent(d, false, m.title + " · " + Moments.span(m.start, d), emoji = "📍")
                }
            ).sortedBy { it.day }

    companion object {
        val EMPTY = PinData(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())

        /** Прочитать Pin.zip. Неизвестные поля и файлы пропускаются; при повторах одной записи побеждает более новая. */
        fun read(bytes: ByteArray, zone: ZoneId, now: Long = System.currentTimeMillis()): PinData {
            // Пустой файл — не пустой Pin, а испорченный: свой пустой архив Pin пишет 22 байтами (одна запись «конец каталога»).
            if (bytes.isEmpty()) throw java.util.zip.ZipException(tr("файл пуст — в нём нет архива"))
            // Оборванный архив может молча прочитаться наполовину — такой считаем испорченным.
            if (!Archive.isComplete(bytes)) throw java.util.zip.ZipException(tr("архив оборван"))
            val content = Archive.readContent(ByteArrayInputStream(bytes))
            return fromFiles(content.files, content.blobs, zone, now)
        }

        /** Элемент архива больше этих пределов не читается — как в [Archive.readContent]. */
        private const val MAX_FILE_BYTES = 2 * 1024 * 1024

        /**
         * Что удалось прочитать из испорченного Pin.zip: элементы архива до первого повреждённого — целые записи, людей,
         * списки, журнал и вложения. Запись в файл идёт по порядку, и при оборванной записи почти всё в нём цело, только
         * конец оборван. Элемент, на котором архив сломался, отбрасывается: он неполный. null — не читается вовсе.
         */
        fun salvage(bytes: ByteArray, zone: ZoneId, now: Long = System.currentTimeMillis()): PinData? {
            if (bytes.isEmpty()) return null
            val md = ArrayList<Pair<String, String>>()
            val blobs = ArrayList<Pair<String, ByteArray>>()
            val blobLimit = com.sonnik.pin.engine.Attachments.MAX_BYTES
            try {
                java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val name = entry.name.replace('\\', '/')
                        if (entry.isDirectory || name.contains("../")) continue
                        // «Pin/attachments/<id>/<имя>» или «attachments/<id>/<имя>» — вложение.
                        val at = name.indexOf("attachments/")
                        val attachment = if (at == 0 || (at > 0 && name[at - 1] == '/')) {
                            com.sonnik.pin.engine.Attachments.fromPath(name.substring(at))
                        } else {
                            null
                        }
                        when {
                            attachment != null -> zip.readNBytes(blobLimit + 1).takeIf { it.size <= blobLimit }?.let { blobs += attachment.path to it }
                            name.endsWith(".md", ignoreCase = true) ->
                                zip.readNBytes(MAX_FILE_BYTES + 1).takeIf { it.size <= MAX_FILE_BYTES }?.let { md += name to it.toString(Charsets.UTF_8) }
                        }
                    }
                }
            } catch (e: java.io.IOException) {
                // Дальше архив не читается: берём то, что прочиталось целым.
            }
            if (md.isEmpty() && blobs.isEmpty()) return null
            return fromFiles(Archive.stripCommonRoot(md), blobs, zone, now)
        }

        fun fromFiles(files: List<Pair<String, String>>, blobs: List<Pair<String, ByteArray>>, zone: ZoneId, now: Long): PinData {
            val docs = files.map { (path, text) -> Triple(path, text, runCatching { MdFiles.parseFile(path, text) }.getOrNull()) }
            val people = LinkedHashMap<String, PersonEntity>()
            val lists = LinkedHashMap<String, ListEntity>()
            val entries = LinkedHashMap<String, EntryEntity>()
            val journal = ArrayList<JournalEntity>()
            val seen = HashSet<String>()
            for ((_, _, doc) in docs) {
                if (doc == null || !MdFiles.isPerson(doc)) continue
                val p = MdFiles.docToPerson(doc, null, zone, now) ?: continue
                people[p.id] = RecordMerge.person(people[p.id], p)
            }
            for ((_, _, doc) in docs) {
                if (doc == null || !MdFiles.isList(doc)) continue
                val l = MdFiles.docToList(doc, null, zone, now) ?: continue
                lists[l.id] = RecordMerge.list(lists[l.id], l)
            }
            for ((path, text, doc) in docs) {
                if (doc == null || MdFiles.isPerson(doc) || MdFiles.isList(doc)) continue
                if (MdFiles.isJournal(path, doc)) {
                    JournalTable.parse(text, zone).forEach { r ->
                        if (seen.add(MdFiles.journalKey(r.entryId, r.event, r.day, r.at))) journal += MdFiles.journalEntity(r)
                    }
                    continue
                }
                if (path.startsWith(".pin/")) continue
                val e = MdFiles.docToEntry(doc, null, people.values.toList(), zone, now, lists.values.toList()) ?: continue
                val old = entries[e.id]
                entries[e.id] = if (old == null) e else com.sonnik.pin.data.TaskMerge.merge(old, e)
                    ?: if (old.updatedAt < e.updatedAt) e else old
            }
            val linked = com.sonnik.pin.data.Spouses.reconcile(people.values.toList())
            val clean = DeletedTargets(linked, lists.values).clean(entries.values.toList())
            return PinData(clean, linked, lists.values.toList(), MdFiles.purgeRemoved(journal), blobs.toMap())
        }
    }
}
