package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import java.time.ZoneOffset
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Отсрочка принадлежит локальному расписанию. Переименование её не отменяет. */
internal fun EntryEntity.withLocalSnooze(local: EntryEntity): EntryEntity {
    val until = local.snoozeUntil?.takeIf {
        !deleted && type == local.type && status == local.status && dueDay == local.dueDay &&
            timeMinutes == local.timeMinutes && activeReminders == local.activeReminders &&
            repeatRule == local.repeatRule && repeatAnchor == local.repeatAnchor
    }
    return if (until == snoozeUntil) this else copy(snoozeUntil = until)
}

sealed interface SyncConflict

/**
 * Версии полей задачи (multi-value register). Установка нумерует свои правки каждой задачи.
 * seen хранит наибольший известный номер для каждого автора. Если второй снимок видел правку,
 * но уже не содержит её в этом поле, она замещена. Иначе обе правки остаются до выбора.
 * Время нужно лишь для показа и порядка вариантов, а не для определения причинности.
 */
object TaskMerge {
    const val KEY = "pin_merge_v1"

    @Serializable
    private data class Dot(val writer: String, val n: Long, val at: Long, val alt: String? = null)

    @Serializable
    private data class State(
        val seen: Map<String, Long> = emptyMap(),
        val fields: Map<String, List<Dot>> = emptyMap(),
        val updated: Long = 0L,
    )

    // Поля, которые имеет смысл выбирать только вместе, образуют одну версию. В частности,
    // нельзя соединить текущий повтор с правилом и отметкой выполнения от другого повтора.
    enum class Field(internal val metadata: Set<String> = emptySet()) {
        TITLE, BODY, SCHEDULE, TIME, REMINDERS, PRIORITY, TAGS, LIST, ASSIGNEES, COMMENTS, ATTACHMENTS,
        NOTE_FOLDER(setOf("folder", "folder_icon", "folder_color")),
        NOTE_PIN(setOf("pinned")), NOTE_ARCHIVE(setOf("archived")),
        NOTE_TRASH(setOf("trashed")), NOTE_TEMPLATE(setOf("template"));

        fun put(from: EntryEntity, into: EntryEntity): EntryEntity = when (this) {
            TITLE -> into.copy(title = from.title)
            BODY -> into.copy(body = from.body)
            SCHEDULE -> into.copy(
                type = from.type, dueDay = from.dueDay, originalDay = from.originalDay, rollovers = from.rollovers,
                repeatRule = from.repeatRule, repeatAnchor = from.repeatAnchor, status = from.status,
                completedAt = from.completedAt, completedDay = from.completedDay, completedBody = from.completedBody,
            )
            TIME -> into.copy(timeMinutes = from.timeMinutes)
            REMINDERS -> into.copy(reminders = from.reminders, remindBefore = from.remindBefore, untimedReminders = from.untimedReminders)
            PRIORITY -> into.copy(priority = from.priority)
            TAGS -> into.copy(tags = from.tags)
            LIST -> into.copy(listId = from.listId)
            ASSIGNEES -> into.copy(personId = from.personId, personIds = from.personIds)
            COMMENTS -> into.copy(comments = from.comments)
            ATTACHMENTS -> into.copy(attachments = from.attachments)
            NOTE_FOLDER, NOTE_PIN, NOTE_ARCHIVE, NOTE_TRASH, NOTE_TEMPLATE -> {
                if (from.entryType != EntryType.NOTE && into.entryType != EntryType.NOTE) into
                else {
                    val keys = metadata
                    val original = MdFiles.decodeExtra(into.extra)
                    val extra = original - keys + MdFiles.decodeExtra(from.extra).filterKeys { it in keys }
                    if (extra == original) into else into.copy(extra = MdFiles.encodeExtra(extra))
                }
            }
        }

        // В alt попадает только спорное поле, без чужих данных и без рекурсивных копий extra.
        fun snapshot(e: EntryEntity): String = MdFiles.entryToDoc(put(e, blank), emptyMap(), ZoneOffset.UTC).render()
    }

    private val blank = EntryEntity("-", EntryType.ONE_TIME.name, "-", createdAt = 0, updatedAt = 0)
    private fun Dot.value(e: EntryEntity, field: Field): EntryEntity {
        val text = alt ?: return e
        val parsed = MdFiles.docToEntry(MdDoc.parse(text), blank, emptyList(), ZoneOffset.UTC, 0) ?: return e
        return field.put(parsed, e)
    }

    data class Option(val writer: String, val at: Long, val entry: EntryEntity)
    data class Conflict(val id: String, val field: Field, val options: List<Option>) : SyncConflict

    fun eligible(e: EntryEntity) = !e.deleted && (e.type == EntryType.ONE_TIME.name || e.type == EntryType.RECURRING.name || e.type == EntryType.NOTE.name)

    private fun read(e: EntryEntity): State? {
        if (e.extra?.contains(KEY) != true) return null
        val raw = MdFiles.decodeExtra(e.extra)[KEY] ?: return null
        return runCatching {
            Json.decodeFromString<State>(raw).takeIf { s ->
                s.seen.values.all { it in 1 until Long.MAX_VALUE } && s.fields.isNotEmpty() &&
                    s.fields.all { (key, dots) ->
                        Field.entries.any { it.name == key } && dots.firstOrNull()?.alt == null && dots.isNotEmpty() &&
                            dots.all { it.n in 1L..(s.seen[it.writer] ?: 0L) }
                    }
            }
        }.getOrNull()
    }

    private fun save(e: EntryEntity, state: State): EntryEntity {
        val sorted = State(state.seen.toSortedMap(), state.fields.toSortedMap(), e.updatedAt / 1000)
        val extra = MdFiles.decodeExtra(e.extra) + (KEY to Json.encodeToString(sorted))
        return e.copy(extra = MdFiles.encodeExtra(extra))
    }

    /** Новая запись — общая исходная версия, отметки нужны только с первой правки. */
    fun edited(old: EntryEntity?, next: EntryEntity, writer: String, opened: EntryEntity? = null): EntryEntity {
        if (old == null || next.entryType != EntryType.NOTE || old.title == next.title || old.title.isBlank()) return editedFields(old, next, writer, opened)
        val fields = MdFiles.decodeExtra(next.extra)
        val aliases = (fields["pin_aliases"].orEmpty().lines() + old.title).filter(String::isNotBlank).distinct()
        val renamed = next.copy(extra = MdFiles.encodeExtra(fields + ("pin_aliases" to aliases.joinToString("\n"))))
        return editedFields(old, renamed, writer, opened)
    }

    private fun editedFields(old: EntryEntity?, next: EntryEntity, writer: String, opened: EntryEntity?): EntryEntity {
        if (old == null || !eligible(old) || !eligible(next)) return next
        // В extra хранится вся история. Для пяти полей заметки читаем её максимум один раз
        // с каждой стороны. Неизвестные ключи и сама история не являются правкой этих полей.
        val compareNotes = (old.entryType == EntryType.NOTE || next.entryType == EntryType.NOTE) && old.extra != next.extra
        val before = if (compareNotes) MdFiles.decodeExtra(old.extra) else emptyMap()
        val after = if (compareNotes) MdFiles.decodeExtra(next.extra) else emptyMap()
        val changes = Field.entries.filter { field ->
            val keys = field.metadata
            when {
                keys.isNotEmpty() -> compareNotes && keys.any { before[it] != after[it] }
                // Старое единственное напоминание и его современная запись списком означают одно и то же.
                field == Field.REMINDERS -> next.reminderList != old.reminderList || next.untimedReminders != old.untimedReminders
                else -> field.put(next, old) != old
            }
        }
        var state = read(old) ?: State()
        if (changes.isEmpty()) return if (state.fields.isEmpty() || old.updatedAt == next.updatedAt) next else save(next, state)
        // Пользователь правил то же поле, что и второе устройство. Прежнее рабочее
        // значение становится вариантом в штатном диалоге разрешения конфликтов.
        if (opened != null && opened.id == old.id) {
            for (field in changes) {
                if (field == Field.COMMENTS || field == Field.ATTACHMENTS) continue
                if (field.put(opened.copy(completedBody = old.completedBody), old) == old) continue
                if (state.fields[field.name].isNullOrEmpty()) {
                    state = writeState(state, old, listOf(field), writer, false)
                }
                val options = state.fields.getValue(field.name)
                val previous = options.first().copy(alt = field.snapshot(old))
                state = state.copy(fields = state.fields + (field.name to (listOf(previous) + options.drop(1))))
            }
        }
        return write(state, next, changes, writer, resolving = false)
    }

    private fun write(state: State, e: EntryEntity, fields: List<Field>, writer: String, resolving: Boolean): EntryEntity =
        save(e, writeState(state, e, fields, writer, resolving))

    private fun writeState(state: State, e: EntryEntity, fields: List<Field>, writer: String, resolving: Boolean): State {
        val counter = (state.seen[writer] ?: 0L) + 1
        val dot = Dot(writer, counter, e.updatedAt)
        val versions = state.fields.toMutableMap()
        for (field in fields) {
            // Обычная правка меняет рабочий вариант. Другие не теряются, пока пользователь их не разобрал.
            val keep = if (resolving) emptyList() else versions[field.name].orEmpty().filter { it.alt != null }
            versions[field.name] = listOf(dot) + keep.map { if (it.alt == field.snapshot(e)) it.copy(alt = null) else it }
        }
        return State(state.seen + (writer to counter), versions)
    }

    private fun State.survivors(field: String, other: State): List<Dot> =
        fields[field].orEmpty().filter { d ->
            d.n > (other.seen[d.writer] ?: 0) || other.fields[field].orEmpty().any { it.writer == d.writer && it.n == d.n }
        }

    /** null — старый формат, удаление или другой вид записи, для них остаётся правило платформы. */
    fun merge(a: EntryEntity, b: EntryEntity): EntryEntity? {
        if (a === b || a.extra == null || b.extra == null || a.id != b.id || !eligible(a) || !eligible(b) || a == b) return null
        if ((a.entryType == EntryType.NOTE) != (b.entryType == EntryType.NOTE)) return null
        val left = read(a) ?: return null
        val right = read(b) ?: return null
        // Редактор .md или старая версия могли поменять updated и оставить прежнюю служебную строку.
        // В таком случае по прежним номерам уже нельзя достоверно определить, что именно изменилось.
        if (left.updated != a.updatedAt / 1000 || right.updated != b.updatedAt / 1000) return null
        // При повторном чтении .md точность времени ограничена секундой.
        val first = if (a.updatedAt / 1000 >= b.updatedAt / 1000) a else b
        if (left == right && left.fields.keys.all { Field.valueOf(it).put(b, a) == a }) return null
        val seen = (left.seen.keys + right.seen.keys).associateWith { maxOf(left.seen[it] ?: 0, right.seen[it] ?: 0) }
        val fields = mutableMapOf<String, List<Dot>>()
        var result = first
        for (key in left.fields.keys + right.fields.keys) {
            val field = Field.valueOf(key)
            val candidates = left.survivors(key, right).map { it to a } + right.survivors(key, left).map { it to b }
            // Старые копии Portable делили writer и счётчик. При совпадении сравниваем и
            // содержимое поля. Оба варианта имеют исходный номер, выбор погасит оба.
            val active = candidates.sortedWith(
                compareByDescending<Pair<Dot, EntryEntity>> { it.first.at }
                    .thenBy { it.first.writer }.thenByDescending { it.first.n }
                    .thenBy { (dot, owner) -> dot.alt ?: field.snapshot(owner) },
            ).let { sorted ->
                if (sorted.size < 2) sorted else sorted.distinctBy { (dot, owner) ->
                    Triple(dot.writer, dot.n, dot.alt ?: field.snapshot(owner))
                }
            }
            if (active.isEmpty()) return null
            val (winner, source) = active.first()
            val current = winner.value(source, field)
            result = field.put(current, result)
            fields[key] = active.map { (dot, owner) ->
                val value = dot.value(owner, field)
                val alt = if (field.put(value, current) == current) null else field.snapshot(value).takeUnless { it == field.snapshot(current) }
                dot.copy(alt = alt)
            }
        }
        return save(Notebook.mergeHistory(a, b, result).copy(updatedAt = maxOf(a.updatedAt, b.updatedAt)), State(seen, fields)).withLocalSnooze(a)
    }

    fun conflicts(e: EntryEntity): List<Conflict> {
        if (!eligible(e) || e.extra?.contains("\\\"alt\\\"") != true) return emptyList()
        val state = read(e) ?: return emptyList()
        return state.fields.mapNotNull { (key, dots) ->
            if (dots.none { it.alt != null }) return@mapNotNull null
            val field = Field.valueOf(key)
            val options = dots.distinctBy { it.alt }.map { Option(it.writer, it.at, it.value(e, field)) }
            Conflict(e.id, field, options)
        }
    }

    /** Проверяем показанные варианты по свежей записи в транзакции. Другие поля остаются как есть. */
    fun resolve(e: EntryEntity, conflict: Conflict, index: Int, writer: String, now: Long): EntryEntity? {
        if (conflict !in conflicts(e)) return null
        val chosen = conflict.options.getOrNull(index)?.entry ?: return null
        val next = conflict.field.put(chosen, e).copy(updatedAt = now).withLocalSnooze(e)
        return write(read(e) ?: return null, next, listOf(conflict.field), writer, resolving = true)
    }

    /** Архив и очистка хранят файлы всех доступных вариантов. */
    fun attachments(e: EntryEntity): List<Attachment> {
        val current = Attachments.parse(e.attachments)
        val other = conflicts(e).firstOrNull { it.field == Field.ATTACHMENTS } ?: return current
        return other.options.flatMap { Attachments.parse(it.entry.attachments) }.distinctBy { it.path }
    }
}
