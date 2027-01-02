package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.TaskComment
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Чужой архив вне ограничений записи Pin. */
fun oversizedAttachmentZip(): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    java.util.zip.ZipOutputStream(out).use { zip ->
        zip.putNextEntry(java.util.zip.ZipEntry("Pin/attachments/id/a"))
        val block = ByteArray(1024)
        repeat(com.sonnik.pin.engine.Attachments.MAX_BYTES / block.size) { zip.write(block) }
        zip.write(1)
    }
    return out.toByteArray()
}

/** Прямой круговой разбор файлов людей, списков и записи с неизвестным типом: что не понял — не потерял. */
class MdFilesTest {
    @Test fun uniquePathsForRepeatedIdPrefix() {
        val tasks = (1..4).map { EntryEntity(id = "12345678-$it", title = "Дом", type = "ONE_TIME", createdAt = now, updatedAt = now) }
        val files = MdFiles.export(tasks, emptyList(), emptyList(), zone, includeDeleted = true)
        assertEquals(tasks.size, files.map { it.path.lowercase() }.distinct().size)
        assertEquals(tasks.size, Archive.readContent(Archive.toBytes(files).inputStream()).files.size)
    }

    @Test fun zipCountIncludesDirectoriesAndIgnoresSignatureInsideComment() {
        val out = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(out).use { zip ->
            zip.setComment("PK\u0005\u0006" + "x".repeat(26))
            for (name in listOf("Pin/", "Pin/other.txt", "Pin/notes/text.md")) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.closeEntry()
            }
        }
        val bytes = out.toByteArray()
        assertEquals(3L, Archive.entryCount(bytes))
        assertEquals(1, Archive.readContent(bytes.inputStream(), expectedEntries = 3).files.size)
        assertFalse(Archive.isComplete(bytes.copyOf(bytes.size - 1)))
    }

    @Test fun cannotWriteUnreadableMarkdown() {
        // Один байт сверх предела в UTF-8, хотя символов почти вдвое меньше.
        val file = MdFiles.File("notes/big.md", "я".repeat(Archive.MAX_FILE_BYTES / 2) + "!")
        val failure = runCatching { Archive.toBytes(listOf(file)) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
    }

    @Test fun cannotWriteOversizedAttachment() {
        val bytes = ByteArray(com.sonnik.pin.engine.Attachments.MAX_BYTES + 1)
        val failure = runCatching { Archive.toBytes(emptyList(), listOf("attachments/id/a" to bytes)) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
    }

    @Test fun archiveReusesBufferWithoutMixingEntries() {
        val long = "Я".repeat(150_000)
        val zip = Archive.toBytes(listOf(
            MdFiles.File("notes/large.md", long),
            MdFiles.File("notes/over.md", long + "x"),
            MdFiles.File("notes/short.md", "Склад 📦"),
            MdFiles.File("notes/empty.md", ""),
        ))
        val read = Archive.readContent(zip.inputStream(), maxFileBytes = long.toByteArray().size)
        assertEquals(listOf("notes/large.md" to long, "notes/short.md" to "Склад 📦", "notes/empty.md" to ""), read.files)
        assertEquals(listOf("Pin/notes/over.md"), read.skipped)
        val onlyEmpty = Archive.readContent(zip.inputStream(), maxFileBytes = 0)
        assertEquals(listOf("notes/empty.md" to ""), onlyEmpty.files)
        assertEquals(3, onlyEmpty.skipped.size)
    }

    private val zone = ZoneId.of("Europe/Moscow")
    private val now = LocalDateTime.of(2026, 11, 2, 12, 0).atZone(zone).toInstant().toEpochMilli()

    /** Как пишет Pin: чужие поля — в конце шапки, как у записи. */
    private val personText = "---\nid: p1\ntype: person\nname: Аня\nrelation: wife\n" +
        "created: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\nник: anya\nгород: Казань\n---\nлюбит кофе\n"

    @Test
    fun zipBufferGrowthKeepsStreamingBytes() {
        val files = List(48) { MdFiles.File("notes/заметка-$it.md", "Ссылка [[документ $it]]") }
        val attachments = listOf("attachments/id/данные.bin" to kotlin.random.Random(42).nextBytes(2_100_000))
        val streamed = java.io.ByteArrayOutputStream()
        Archive.write(streamed, files, attachments)
        val bytes = Archive.toBytes(files, attachments)
        org.junit.Assert.assertArrayEquals(streamed.toByteArray(), bytes)
        val restored = Archive.readContent(bytes.inputStream(), expectedEntries = Archive.entryCount(bytes))
        assertEquals(files.map { it.path to it.text }, restored.files)
        org.junit.Assert.assertArrayEquals(attachments.single().second, restored.blobs.single().second)
    }

    @Test
    fun `неизвестные поля человека читаются в extra и пишутся обратно`() {
        // В правленном руками файле чужие поля стояли где попало — Pin пишет их в конце шапки.
        val hand = personText.replace("ник: anya\nгород: Казань\n", "").replace("relation: wife\n", "relation: wife\nник: anya\nгород: Казань\n")
        val person = MdFiles.docToPerson(MdDoc.parse(hand), null, zone, now)!!
        assertEquals("Аня", person.name)
        assertEquals("WIFE", person.relation)
        assertEquals(mapOf("ник" to "anya", "город" to "Казань"), MdFiles.decodeExtra(person.extra))
        val back = MdFiles.personToDoc(person, zone).render()
        assertEquals(personText, back)
        // То же из записанного файла — и рядом с уже известным человеком.
        assertEquals(person, MdFiles.docToPerson(MdDoc.parse(back), null, zone, now + 1))
        assertEquals(person, MdFiles.docToPerson(MdDoc.parse(back), person, zone, now + 1))
        // Без чужих полей extra пусто, файл тот же, что прежде.
        val plain = person.copy(extra = null)
        assertNull(MdFiles.docToPerson(MdDoc.parse(MdFiles.personToDoc(plain, zone).render()), null, zone, now)!!.extra)
        assertEquals(personText.replace("ник: anya\nгород: Казань\n", ""), MdFiles.personToDoc(plain, zone).render())
    }

    /** Как пишет Pin. */
    private val listText = "---\nid: l1\ntype: list\nname: Дом\ncolor: green\norder: 3\n" +
        "created: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\nicon: house\n---\n"

    @Test
    fun `неизвестные поля списка читаются в extra и пишутся обратно`() {
        val hand = listText.replace("icon: house\n", "").replace("order: 3\n", "order: 3\nicon: house\n")
        val list = MdFiles.docToList(MdDoc.parse(hand), null, zone, now)!!
        assertEquals("GREEN", list.color)
        assertEquals(3, list.sortOrder)
        assertEquals(mapOf("icon" to "house"), MdFiles.decodeExtra(list.extra))
        val back = MdFiles.listToDoc(list, zone).render()
        assertEquals(listText, back)
        assertEquals(list, MdFiles.docToList(MdDoc.parse(back), null, zone, now + 1))
        assertEquals(list, MdFiles.docToList(MdDoc.parse(back), list, zone, now + 1))
    }

    @Test
    fun `неизвестный тип записи ведёт себя как выведенный и пишется в файл тем, каким был`() {
        val head = "---\nid: e1\ntype: recipe\ntitle: Борщ\ncreated: 2026-11-01T18:05:00Z\nupdated: 2026-11-05T05:12:44Z\n---\nСварить.\n"
        // Без даты — план, как заметка руками; папка файла — планов.
        val plan = MdFiles.docToEntry(MdDoc.parse(head), null, emptyList(), zone, now)!!
        assertEquals(EntryType.PLAN, plan.entryType)
        assertEquals(mapOf(MdFiles.UNKNOWN_TYPE to "recipe"), MdFiles.decodeExtra(plan.extra))
        assertEquals("plans", MdFiles.folderOf(plan.entryType))
        val out = MdFiles.entryToDoc(plan, emptyMap(), zone).render()
        assertTrue(out, out.contains("type: recipe\n"))
        assertFalse(out, out.contains(MdFiles.UNKNOWN_TYPE))
        assertEquals(plan, MdFiles.docToEntry(MdDoc.parse(out), null, emptyList(), zone, now))
        // С датой — одноразовая задача.
        val task = MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe\n", "type: recipe\ndue: 2026-11-05\n")), null, emptyList(), zone, now)!!
        assertEquals(EntryType.ONE_TIME, task.entryType)
        assertTrue(MdFiles.entryToDoc(task, emptyMap(), zone).render().contains("type: recipe\n"))
        assertEquals("tasks", MdFiles.folderOf(task.entryType))
        // Известный тип в файле — прежний неизвестный снимается; у известных типов extra по-прежнему пусто.
        val known = MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe", "type: plan")), plan, emptyList(), zone, now)!!
        assertNull(known.extra)
        assertNull(MdFiles.docToEntry(MdDoc.parse(head.replace("type: recipe", "type: plan")), null, emptyList(), zone, now)!!.extra)
    }

    /** Поле комментариев (1.20): элемент — «момент | пункт | текст» ([com.sonnik.pin.engine.Comments]). */
    @Test
    fun `комментарии — поле comments в шапке — списком пишутся, списком, блоком и строкой читаются`() {
        val entry = EntryEntity(
            id = "e1", type = EntryType.ONE_TIME.name, title = "Отчёт", dueDay = LocalDate.of(2026, 11, 5).toEpochDay(), originalDay = LocalDate.of(2026, 11, 5).toEpochDay(),
            createdAt = now, updatedAt = now,
            comments = "2026-11-05T06:30:00Z | | позвонил, обещали\n2026-11-05T06:31:00Z | собрать \"логи\" | готово | частично",
        )
        val text = MdFiles.entryToDoc(entry, emptyMap(), zone).render()
        // Запятая и кавычки — в кавычках; разделители полей внутри элемента остаются как есть.
        assertEquals(
            "comments: [\"2026-11-05T06:30:00Z | | позвонил, обещали\", \"2026-11-05T06:31:00Z | собрать \\\"логи\\\" | готово | частично\"]\n",
            text.lineSequence().first { it.startsWith("comments:") } + "\n",
        )
        assertEquals(entry, MdFiles.docToEntry(MdDoc.parse(text), null, emptyList(), zone, now))

        // Руками — блоком «- » под ключом: «момент | текст» читается комментарием к задаче, без момента — текстом без времени.
        val block = "comments:\n  - 2026-11-05T06:30:00Z | позвонил\n  - обещали к пятнице\n"
        val hand = "---\nid: e1\ntype: one_time\ntitle: Отчёт\ndue: 2026-11-05\n${block}created: 2026-11-02T09:00:00Z\nupdated: 2026-11-02T09:00:00Z\n---\n"
        val at = MdDoc.parseInstant("2026-11-05T06:30:00Z", zone)!!
        assertEquals(
            listOf(TaskComment(at, "позвонил", null), TaskComment(0L, "обещали к пятнице", null)),
            MdFiles.docToEntry(MdDoc.parse(hand), null, emptyList(), zone, now)!!.commentList,
        )
        // Одиночной строкой — один комментарий: запятые в нём не делят.
        val line = hand.replace(block, "comments: позвонил, обещали к пятнице\n")
        assertEquals(listOf(TaskComment(0L, "позвонил, обещали к пятнице", null)), MdFiles.docToEntry(MdDoc.parse(line), null, emptyList(), zone, now)!!.commentList)
        // Полный файл без поля — комментариев нет (их сняли на другом устройстве); короткий файл руками — прежние остаются.
        assertNull(MdFiles.docToEntry(MdDoc.parse(hand.replace(block, "")), entry, emptyList(), zone, now)!!.comments)
        assertEquals(entry.comments, MdFiles.docToEntry(MdDoc.parse("---\ntitle: Отчёт за ноябрь\n---\n"), entry, emptyList(), zone, now)!!.comments)
    }

    @Test
    fun mergedJournalUsesWholeSecondAndHonorsUndo() {
        val first = JournalEntity(entryId = "a", event = JournalEvent.DONE, day = 15, at = -950,
            kind = EntryType.ONE_TIME.name, priority = 1, rollovers = 0, occurrenceDay = 15)
        val same = first.copy(at = -1)
        val later = first.copy(at = 20)
        val other = first.copy(entryId = "b")
        val removed = first.copy(event = JournalEvent.removed(JournalEvent.DONE))
        assertEquals(listOf(first, other), MdFiles.purgeRemoved(listOf(first, same, other)))
        assertEquals(listOf(later, other, removed), MdFiles.mergeJournal(listOf(first, same, later, other, removed)))
        val winner = MdFiles.mergeJournal(listOf(later, first, same))
        assertEquals(first, winner.first())
        assertEquals(later.copy(event = removed.event), winner.last())
        assertEquals(winner, MdFiles.mergeJournal(winner + listOf(later, same)))
    }
}
