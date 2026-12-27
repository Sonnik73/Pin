package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*

/** Образец старого формата без истории полей. Не строим эталон тем кодом, который проверяем. */
internal object ArchiveSample {
    val day = LocalDate.of(2026, 11, 12).toEpochDay()
    val now = day * 86_400_000 + 43_200_000
    val zone = ZoneOffset.UTC
    val file = Attachment("abc-123", "План.txt")
    val bytes = "Материалы встречи".toByteArray()
    val exchange = System.getenv("PIN_EXCHANGE") == "1"
    const val phone = "Изменено на телефоне"
    const val pc = "Изменено на компьютере"

    fun input(other: String): ByteArray {
        if (exchange) return File("../$other/build/exchange/Pin.zip").readBytes()
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(path: String, data: ByteArray) {
                zip.putNextEntry(ZipEntry("Pin/$path"))
                zip.write(data)
                zip.closeEntry()
            }
            put("people/Ирина.md", """---
id: p1
type: person
name: Ирина
relation: friend
gender: female
created: 2026-11-01T12:00:00Z
updated: 2026-11-05T12:00:00Z
---
""".toByteArray())
            put("tasks/Отчёт.md", """---
id: task1
type: one_time
title: Отчёт
due: 2026-11-12
original: 2026-11-10
tags: [дом, работа]
attachments: [abc-123/План.txt]
other_app: сохранить
created: 2026-11-01T12:00:00Z
updated: 2026-11-05T12:00:00Z
---
Описание
""".toByteArray())
            put("tasks/Встреча.md", """---
id: task2
type: one_time
title: Встреча
due: 2026-11-15
original: 2026-11-15
reminders: [4320]
untimed_reminders: true
created: 2026-11-01T12:00:00Z
updated: 2026-11-05T12:00:00Z
---
""".toByteArray())
            put("tasks/Удалено.md", """---
id: gone
type: one_time
title: Удалено
due: 2026-11-10
deleted: true
created: 2026-11-01T12:00:00Z
updated: 2026-11-05T12:00:00Z
---
""".toByteArray())
            put("notes/n1.md", """---
id: n1
type: note
title: Поездка
folder: Дом/Лето
archived: true
tags: [отдых]
attachments: [abc-123/План.txt]
created: 2026-11-01T12:00:00Z
updated: 2026-11-05T12:00:00Z
---
[[tasks/task1|Отчёт]]
""".toByteArray())
            put(file.path, bytes)
        }
        return out.toByteArray()
    }

    fun verify(entries: List<EntryEntity>, blob: ByteArray?, body: String) {
        assertEquals(4, entries.size)
        val note = entries.single { it.id == "n1" }
        assertTrue(NoteDraft.of(note).archived)
        assertFalse(note.inOrdinarySearch)
        assertEquals("Дом/Лето", NoteDraft.of(note).folder)
        val suffix = if (exchange) "\n$body" else ""
        assertEquals("[[tasks/task1|Отчёт]]$suffix", note.body)
        if (exchange) assertEquals("[[tasks/task1|Отчёт]]", Notebook.history(note).first().body)
        assertEquals("abc-123/План.txt", note.attachments)
        val untimed = entries.single { it.id == "task2" }
        assertNull(untimed.timeMinutes)
        assertEquals(listOf(4320), untimed.activeReminders)
        assertTrue(entries.single { it.id == "gone" }.deleted)
        val task = entries.single { it.id == "task1" }
        assertFalse(task.deleted)
        assertTrue(task.activeReminders.isEmpty())
        assertEquals("Отчёт", task.title)
        assertEquals(body, task.body.trimEnd())
        assertEquals(day, task.dueDay)
        assertEquals(day - 2, task.originalDay)
        assertEquals(listOf("дом", "работа"), task.tagList)
        assertEquals("сохранить", MdFiles.decodeExtra(task.extra)["other_app"])
        assertEquals("abc-123/План.txt", task.attachments)
        assertArrayEquals(bytes, blob)
    }

    fun editNote(e: EntryEntity, text: String): NoteEdit {
        val n = NoteDraft.of(e)
        return NoteEdit(e.id, n, n.copy(body = n.body + "\n" + text))
    }

    fun save(zip: ByteArray) {
        File("build/exchange/Pin.zip").apply { parentFile?.mkdirs(); writeBytes(zip) }
    }
}
