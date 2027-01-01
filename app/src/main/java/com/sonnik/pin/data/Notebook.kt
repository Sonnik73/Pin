package com.sonnik.pin.data

import com.sonnik.pin.engine.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** Логические папки не участвуют в имени файла. Перемещение не создаёт вторую копию на Диске. */
data class NoteDraft(
    val title: String = "",
    val body: String = "",
    val tags: String = "",
    val folder: String = "",
    val icon: String = "",
    val color: Int = 0,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    val trashed: Boolean = false,
    val template: Boolean = false,
    val journalDay: Long? = null,
) {
    fun metadata(): Map<String, String> = buildMap {
        val path = folder.split('/').map(String::trim).filter(String::isNotBlank).joinToString("/")
        if (path.isNotEmpty()) {
            put("folder", path)
            if (icon.isNotBlank()) put("folder_icon", icon)
            if (color != 0) put("folder_color", color.toString())
        }
        if (pinned) put("pinned", "true")
        if (archived) put("archived", "true")
        if (trashed) put("trashed", "true")
        if (template) put("template", "true")
        journalDay?.let { put("journal_day", MdDoc.formatDay(it)) }
    }

    companion object {
        fun of(e: EntryEntity): NoteDraft {
            val m = MdFiles.decodeExtra(e.extra)
            return NoteDraft(e.title, e.body, e.tags, m["folder"].orEmpty(), m["folder_icon"].orEmpty(),
                m["folder_color"]?.toIntOrNull() ?: 0, m["pinned"].toBoolean(), m["archived"].toBoolean(),
                m["trashed"].toBoolean(), m["template"].toBoolean(),
                m["journal_day"]?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() })
        }
    }
}

val EntryEntity.inOrdinarySearch: Boolean get() = entryType != EntryType.NOTE ||
    NoteDraft.of(this).let { !it.archived && !it.trashed }

@Serializable
data class NoteRevision(val at: Long, val title: String, val body: String, val tags: String)

/** Ссылка проверяется по точному id ещё раз при записи. Повтор или дело без даты галочкой заметки не закрываем. */
private val EntryEntity.canSyncNoteCheck: Boolean
    get() = entryType == EntryType.ONE_TIME && dueDay != null && !deleted && !disabled

data class NoteCheck(val id: String, val done: Boolean) {
    fun matches(task: EntryEntity): Boolean = task.id == id && task.canSyncNoteCheck
}

data class NoteEdit(val id: String, val before: NoteDraft?, val after: NoteDraft,
                    val task: TaskDraft? = null, val taskId: String? = null, val check: NoteCheck? = null,
                    val purge: Boolean = false) {
    /** Сравниваем с сохранённой формой ввода. Пробел в конце названия не создаёт конфликт с самим собой. */
    fun opened(current: EntryEntity?): EntryEntity? {
        val n = before ?: return null
        if (current == null) return null
        val original = MdFiles.decodeExtra(current.extra)
        val extra = original - Notebook.fields + n.metadata()
        return current.copy(title = n.title.trim().ifBlank { tr("Без названия") }, body = n.body,
            tags = Tags.normalize(Tags.parse(n.tags)), extra = if (extra == original) current.extra else MdFiles.encodeExtra(extra))
    }
}

object Notebook {
    const val HISTORY = "note_history"
    val fields = setOf("folder", "folder_icon", "folder_color", "archived", "trashed", "pinned", "journal_day", "template")

    fun history(e: EntryEntity): List<NoteRevision> = history(MdFiles.decodeExtra(e.extra)[HISTORY])

    private fun history(raw: String?): List<NoteRevision> {
        if (raw == null) return emptyList()
        return runCatching { Json.decodeFromString<List<NoteRevision>>(raw) }.getOrDefault(emptyList())
    }

    // Не размножаем большие документы на каждое нажатие клавиши и в поле конфликта.
    private fun limited(revisions: List<NoteRevision>): List<NoteRevision> {
        var bytes = 0L
        return revisions.distinct().sortedWith(compareByDescending<NoteRevision> { it.at }
            .thenBy { it.title }.thenBy { it.body }.thenBy { it.tags }).take(24).takeWhile {
            bytes += (it.body.length.toLong() + it.title.length + it.tags.length) * 4
            bytes <= 512 * 1024
        }
    }

    fun mergeHistory(a: EntryEntity, b: EntryEntity, result: EntryEntity): EntryEntity {
        if (result.entryType != EntryType.NOTE) return result
        val list = limited(history(a) + history(b))
        if (list.isEmpty()) return result
        return result.copy(extra = MdFiles.encodeExtra(MdFiles.decodeExtra(result.extra) + (HISTORY to Json.encodeToString(list))))
    }

    /** Применяем лишь изменённые пользователем поля. Вложения и параллельные правки остаются в текущей записи. */
    fun save(old: EntryEntity?, edit: NoteEdit, now: Long): Change {
        if (old != null && (old.deleted || old.entryType != EntryType.NOTE || old.id != edit.id)) return Change()
        // Пока открыто подтверждение, заметку могли восстановить на другом устройстве.
        if (edit.purge) {
            if (old == null || edit.before?.trashed != true || !NoteDraft.of(old).trashed) return Change()
            return TaskEdits.delete(old, now)
        }
        val before = edit.before
        val after = edit.after
        val current = old ?: EntryEntity(edit.id, EntryType.NOTE.name, "", createdAt = now, updatedAt = now)
        val original = MdFiles.decodeExtra(current.extra)
        val meta = original.toMutableMap()
        val previous = before?.metadata()
        val updates = after.metadata()
        for (key in fields) if (previous == null || previous[key] != updates[key]) {
            meta.remove(key)
            updates[key]?.let { meta[key] = it }
        }
        val next = current.copy(
            title = if (before?.title == after.title) current.title else after.title.trim().ifBlank { tr("Без названия") },
            body = if (before?.body == after.body) current.body else after.body,
            tags = if (before?.tags == after.tags) current.tags else Tags.normalize(Tags.parse(after.tags)),
        )
        if (old != null && next != current) {
            val revision = NoteRevision(current.updatedAt, current.title, current.body, current.tags)
            val versions = history(original[HISTORY])
            if (versions.isEmpty() || now - versions.first().at >= 30_000 || before?.body != old.body ||
                next.title != current.title || next.body.isBlank() || versions.any { it.body == next.body }) {
                meta[HISTORY] = Json.encodeToString(limited(listOf(revision) + versions))
            }
        }
        // Пока не добавилась ревизия и не изменились свойства, оставляем исходный JSON.
        val saved = if (meta == original) next else next.copy(extra = MdFiles.encodeExtra(meta))
        val change = if (edit.task != null && edit.taskId != null) TaskEdits.create(edit.task, now, edit.taskId) else Change()
        if (saved != old) change.put(saved.copy(updatedAt = now))
        return change
    }

    /** Задача и ссылка появляются одной правкой. Обратная связь вычисляется по id. */
    fun task(id: String, note: NoteDraft, start: Int, end: Int, draft: TaskDraft, taskId: String): NoteEdit {
        val body = note.body
        val line = body.substring(0, start).count { it == '\n' }
        val target = DocumentRef.link("tasks", taskId, draft.title)
        val item = Markdown.parse(body).filterIsInstance<Markdown.Block.Task>().find { it.line == line }
        val changed = if (item != null && '\n' !in body.substring(start, end)) {
            val lines = body.lines().toMutableList()
            val raw = Markdown.withoutDoneMark(lines[line])
            val from = raw.indexOf(']') + 1
            val offset = body.lastIndexOf('\n', start - 1) + 1
            val linked = if (start == end || start - offset < from || end - offset > raw.length) target
                else raw.replaceRange(start - offset, end - offset, target).drop(from).trim()
            lines[line] = raw.substringBefore('[') + "[ ] " + linked
            lines.joinToString("\n")
        } else body.replaceRange(start, end, target)
        return NoteEdit(id, note, note.copy(body = changed), draft, taskId)
    }

    private fun linkedId(row: String): String? = DocumentRef.parse(row)
        .singleOrNull { !it.embed && (it.target.startsWith("tasks/") || it.target.startsWith("plans/")) }?.target?.substringAfter('/')

    /** Одна правка для редактора и хранилища, включая другие пункты той же задачи. */
    fun toggle(id: String, note: NoteDraft, line: Int, entries: Collection<EntryEntity>): NoteEdit? {
        if (note.trashed) return null
        val toggled = Markdown.toggleTask(note.body, line)
        if (toggled == note.body) return null
        val row = toggled.splitToSequence('\n').elementAt(line).removeSuffix("\r")
        val check = linkedId(row)?.let { target ->
            val item = Markdown.parse(row).singleOrNull() as? Markdown.Block.Task ?: return null
            NoteCheck(target, item.checked).takeIf { entries.any(it::matches) }
        }
        val body = if (check == null) toggled else syncChecks(toggled) { target ->
            if (target == check.id) check.done else null
        }
        return NoteEdit(id, note, note.copy(body = body), check = check)
    }

    /** Только явная связь пункта с задачей. Обычные галочки не зависят от совпадений заголовков. */
    fun checkedBody(body: String, tasks: Map<String, EntryEntity>): String = syncChecks(body) { id ->
        tasks[id]?.takeIf { it.canSyncNoteCheck }?.let { it.entryStatus == TaskStatus.DONE }
    }

    private inline fun syncChecks(body: String, done: (String) -> Boolean?): String {
        if ("[[tasks/" !in body && "[[plans/" !in body) return body
        val lines = body.split('\n').toMutableList()
        var changed = false
        for (item in Markdown.parse(body).filterIsInstance<Markdown.Block.Task>()) {
            val row = lines[item.line]
            val id = linkedId(row) ?: continue
            val checked = done(id) ?: continue
            if (item.checked != checked) {
                lines[item.line] = Markdown.toggleTask(row, 0)
                changed = true
            }
        }
        return if (changed) lines.joinToString("\n") else body
    }

    fun reflect(change: Change, notes: List<EntryEntity>) {
        for (e in notes) {
            if (e.deleted || e.entryType != EntryType.NOTE || e.id in change.entries) continue
            val body = checkedBody(e.body, change.entries)
            if (body != e.body) change.put(e.copy(body = body, updatedAt = maxOf(e.updatedAt, change.entries.values.maxOf { it.updatedAt })))
        }
    }

    fun journal(day: Long, entries: Collection<EntryEntity>, events: List<JournalEntity>): String {
        val done = events.filter { it.day == day && it.event == JournalEvent.DONE }.mapTo(hashSetOf()) { it.entryId }
        val rolled = events.filter { it.day == day && it.event == JournalEvent.ROLLED }.mapTo(hashSetOf()) { it.entryId }
        val groups = linkedMapOf<String, MutableList<String>>()
        fun add(group: String, text: String) { groups.getOrPut(group) { mutableListOf() }.add(text) }
        for (e in entries) {
            if (e.deleted || e.disabled || e.entryType == EntryType.NOTE) continue
            val link = DocumentRef.link(MdFiles.folderOf(e.entryType), e.id, e.title)
            if (e.id in done || e.completedDay == day) add(if (e.entryType == EntryType.HABIT) tr("Привычки") else tr("Выполнено"), link)
            val moves = Comments.moveHistory(e.commentList).filter { it.fromDay == day }
            for (move in moves) add(tr("Переносы"), "$link · " + move.dates() + " · " + move.reason)
            if (moves.isEmpty() && e.id in rolled) add(tr("Переносы"), link)
            val event = when (e.entryType) {
                EntryType.MOMENT -> e.momentDay == day || e.momentEnd == day
                EntryType.BIRTHDAY, EntryType.HOLIDAY -> e.dueDay == day ||
                    (e.rule as? RepeatRule.Yearly)?.inYear(LocalDate.ofEpochDay(day).year)?.toEpochDay() == day
                else -> false
            }
            if (event) add(tr("События"), link)
        }
        return buildString {
            groups.forEach { (title, items) -> append("## $title\n"); items.forEach { append("- $it\n") }; append('\n') }
            append("## " + tr("Мысли и итоги") + "\n")
        }
    }
}
