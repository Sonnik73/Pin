package com.sonnik.pin.data

import com.sonnik.pin.engine.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ChatNotesTest {
    companion object {
        const val path = "notes/Истории/e2ad55dd-fcf3-4a43-873d-e4ef9fe34e61.md"
        const val body = """Свист при холодном пуске. Ролик заменён.

## 2026-11-02
Водитель впервые услышал свист. Об этом он написал 4 ноября.

## 2026-11-04
Мастер предположил износ подшипника.
- [x] Проверили натяжение

## 2026-11-06
- [x] Заменили ролик
- [ ] Проверить шум утром

## Дата неизвестна
Водитель ранее замечал вибрацию."""
        val file = MdFiles.File(path, "# Ролик\n$body\n")
        fun archive() = Archive.toBytes(listOf(file))
    }

    @Test fun datedHistoryUsesOnlyMatchingCompletions() {
        val notes = ChatNotes.read(archive().inputStream())
        val n = notes.single()
        assertEquals(NoteDraft("Ролик", body, folder = "Истории"), n.draft)
        assertEquals(MdFiles.parseFile(path, file.text).string("id"), n.id)
        val day = LocalDate.parse("2026-11-02").toEpochDay()
        val task = EntryEntity("t", EntryType.ONE_TIME.name, "Проверка", completedDay = day + 2, createdAt = 1, updatedAt = 2)
        val tasks = listOf(task, task.copy(id = "d", deleted = true), task.copy(id = "h", type = EntryType.HABIT.name),
            task.copy(id = "r", type = EntryType.RECURRING.name, completedDay = day + 5),
            task.copy(id = "later", completedDay = null, dueDay = day))
        fun event(id: String, date: Long) = JournalEntity(entryId = id, day = date, at = 0, event = JournalEvent.DONE,
            kind = EntryType.ONE_TIME.name, priority = 1, rollovers = 0)
        val events = listOf(event("t", day + 2), event("r", day + 4), event("later", day).copy(event = JournalEvent.ROLLED))
        val linked = ChatNotes.withTasks(notes, tasks, events).single()
        assertEquals(listOf("tasks/t", "tasks/r"), DocumentRef.parse(linked.draft.body).map { it.target })
        assertTrue(DocumentRef.section(linked.draft.body, "2026-11-04").contains("[[tasks/t|Проверка]]"))
        assertTrue(DocumentRef.section(linked.draft.body, "2026-11-06").contains("[[tasks/r|Проверка]]"))
        assertEquals(body, n.draft.body)
        assertEquals(listOf(true, true, false), Markdown.parse(linked.draft.body).filterIsInstance<Markdown.Block.Task>().map { it.checked })
        val noDays = listOf(n.copy(draft = n.draft.copy(body = "## Дата неизвестна\n~~~\n## 2026-11-04\n~~~")))
        assertEquals(noDays, ChatNotes.withTasks(noDays, tasks, events))
    }

    @Test fun repeatImportDoesNotOverwriteOrResurrect() {
        val second = MdFiles.File("notes/Планы/trip.md", "\uFEFF# Поездка\r\n## Дата неизвестна\r\nВ отпуск\r\n")
        val notes = ChatNotes.read(Archive.toBytes(listOf(file, second)).inputStream())
        val change = ChatNotes.additions(notes, setOf(notes[0].id), 100)
        assertEquals("Поездка", change.entries.values.single().title)
        assertEquals("Планы", NoteDraft.of(change.entries.values.single()).folder)
        assertTrue(ChatNotes.additions(notes, notes.map { it.id }.toSet(), 200).isEmpty)
    }

    @Test fun damagedMixedAndOversizedArchivesAreRejectedAsAWhole() {
        fun rejected(bytes: ByteArray) {
            assertTrue(runCatching { ChatNotes.read(bytes.inputStream()) }.isFailure)
        }
        rejected(archive().dropLast(1).toByteArray())
        rejected(Archive.toBytes(emptyList()))
        for (invalid in listOf(
            MdFiles.File("tasks/x.md", "# Задача\nТекст"),
            MdFiles.File("notes/../people/x.md", "# Человек\nТекст"),
            MdFiles.File("notes/b.md", "---\nid: old\ntype: note\ndeleted: true\n---\nСтереть"),
            MdFiles.File("notes/b.md", "# Без тела"),
            MdFiles.File("notes/b.md", "# Длинный\n" + "a".repeat(262145)),
        )) rejected(Archive.toBytes(listOf(file, invalid)))
        rejected(Archive.toBytes((1..101).map { file.copy(path = "notes/$it.md") }))
    }
}
