package com.sonnik.pin.data

import com.sonnik.pin.engine.*
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class NotebookTest {
    private val now = 1760000000000L
    private val note = NoteDraft("Смета", "## Краска\nДве банки\n## Свет\nЛампа", "дом", "Дом/Ремонт", "★", 2)
    private fun create(draft: NoteDraft = note, id: String = "n") =
        Notebook.save(null, NoteEdit(id, null, draft), now).entries.getValue(id)
    private fun save(old: EntryEntity, next: NoteDraft, author: String, delta: Long = 1000): EntryEntity {
        val edited = Notebook.save(old, NoteEdit(old.id, NoteDraft.of(old), next), now + delta)
        return TaskMerge.edited(old, edited.entries.getValue(old.id), author)
    }
    private fun roundtrip(e: EntryEntity): EntryEntity {
        val file = MdFiles.export(listOf(e), emptyList(), emptyList(), ZoneOffset.UTC, true).single()
        assertEquals("notes/n.md", file.path)
        return MdFiles.docToEntry(MdDoc.parse(file.text), null, emptyList(), ZoneOffset.UTC, now)!!
    }

    @Test fun archivedTextHidesPinMetadataBeforeCuttingLinks() {
        val id = "11111111-2222-3333-4444-555555555555"
        val item = "- [x] [[tasks/$id|Позвонить в сервис]] ✅ 2026-12-16T06:30:00Z"
        val file = MdFiles.export(listOf(create(note.copy(body = item, archived = true))), emptyList(),
            emptyList(), ZoneOffset.UTC, true).single().text.replace("\n", "\r\n")
        val shown = DocumentRef.previewBody(file)
        assertEquals(file.lines().indexOf(item), shown.lines().indexOf(item))
        assertEquals("☑ Позвонить в сервис", DocumentRef.excerpt(file))
        val longLine = "а".repeat(500) + " [[tasks/$id|Позвонить в сервис]]"
        assertFalse(DocumentRef.excerpt(longLine, "сервис").contains("55555"))
        assertTrue(DocumentRef.excerpt(longLine, "сервис").endsWith("Позвонить в сервис"))
        val docs = Documents(listOf(create(id = id)), emptyList(), emptyList())
        assertEquals(note.title, DocumentRef.excerpt("[[notes/$id]]", documents = docs))
        assertFalse(DocumentRef.excerpt("[[notes/$id]]").contains(id))
        val manual = "---\nauthor: Алексей\n---\nПример"
        assertEquals(manual, DocumentRef.previewBody(manual))
        assertEquals(item, MdDoc.parse(file).body.trimEnd())
    }

    @Test fun backlinksSeparateHousesByFloorCount() {
        val nine = create(NoteDraft("Девятиэтажный"), "nine")
        val five = create(NoteDraft("Пятиэтажный"), "five")
        val rows = listOf(
            "Рябикова 6 — [[Девятиэтажный]]",
            "  - Рябикова 4 - [[Пятиэтажный]]",
            "  - [ ] Рябикова 9-[[notes/nine|9 этажей]]",
            "1. [x] Рябикова 17 – [[Девятиэтажный]] ✅ 2026-12-10T12:00:00Z",
            "* [[Пятиэтажный]] — Рябикова 12",
            "2) [[notes/five|Соседний дом]] и Рябикова 23 — [[Девятиэтажный]]",
            "~~~", "Рябикова 99 — [[Девятиэтажный]]", "~~~",
        )
        val houses = create(NoteDraft("Дома", rows.joinToString("\r\n")), "r")
        val docs = Documents(listOf(nine, five, houses), emptyList(), emptyList())
        val links = docs.backlinks("notes/nine")
        assertEquals(listOf("Рябикова 6", "Рябикова 9", "Рябикова 17", "Соседний дом и Рябикова 23"), links.map { it.context })
        assertEquals(listOf(0, 2, 3, 5), links.map { it.sourceLine })
        assertEquals(listOf("Рябикова 4", "Рябикова 12", "Соседний дом и Рябикова 23 — Девятиэтажный"),
            docs.backlinks("notes/five").map { it.context })
    }

    @Test fun backlinksKeepPathsOccurrencesAndExactSection() {
        val body = "[[Смета]]\r\n# Дом\r\n## Стены\r\n[[notes/n#Краска|Список]]\r\n" +
            "~~~\r\n# Пример\r\n[[Смета]]\r\n~~~\r\n# Сад\r\n## Стены\r\n" +
            "Улица ![[Смета#Краска]] и [[Смета]]\r\n# Конец\r\n`[[Смета]]`"
        val source = create(NoteDraft("Ремонт", body), "r")
        val docs = Documents(listOf(create(), source, source.copy(id = "gone", deleted = true)), emptyList(), emptyList())
        val links = docs.backlinks("notes/n")
        assertEquals(listOf("Ремонт", "Ремонт/Дом/Стены", "Ремонт/Сад/Стены", "Ремонт/Сад/Стены"),
            links.map { it.path })
        assertEquals(links.slice(1..2), docs.backlinks("notes/n", "краска"))
        val h = requireNotNull(links[2].heading)
        assertEquals("Улица ![[Смета#Краска]] и [[Смета]]", DocumentRef.sectionWithPosition(body, h.title, h.line).text)
        assertEquals(setOf("notes/r" to "notes/n"), docs.edges)
    }

    @Test fun purgeOnlyWhileStillInTrash() {
        val archived = note.copy(archived = true)
        val trash = archived.copy(trashed = true)
        val old = create(trash)
        val confirm = NoteEdit("n", trash, trash, purge = true)
        assertTrue(Notebook.save(null, confirm, now).isEmpty)
        assertTrue(Notebook.save(old, confirm.copy(before = archived), now).isEmpty)
        val restored = save(old, archived, "other")
        assertTrue(Notebook.save(restored, confirm, now + 2000).isEmpty)
        val removed = roundtrip(Notebook.save(old, confirm, now + 3000).entries.getValue("n"))
        assertTrue(removed.deleted)
        assertTrue(Documents(listOf(removed), emptyList(), emptyList()).all.isEmpty())
        assertTrue(Notebook.save(removed, NoteEdit("n", trash, archived), now + 4000).isEmpty)
    }

    @Test fun suggestOtherNotesBeforeTasksEvenWhenManyMatch() {
        val tasks = (1..16).map { create(id = "t$it").copy(type = EntryType.ONE_TIME.name, title = "Смета $it") }
        val docs = Documents(tasks + listOf(create(), create(id = "other"),
            create(note.copy(archived = true), "archive")), emptyList(), emptyList())
        val choices = docs.suggestions("Сме", editingNote = "n")
        assertEquals("other", choices.first().id)
        assertEquals(12, choices.size)
        assertTrue(choices.drop(1).all { it.kind == "tasks" })
        assertEquals(listOf("other") + (1..11).map { "t$it" }, docs.suggestions("", "n").map { it.id })
        assertEquals(listOf("n", "other"), docs.suggestions("", embed = true).map { it.id })
        assertEquals((1..12).map { "t$it" }, docs.suggestions("").map { it.id })
        assertEquals(listOf("other"), docs.suggestions("", editingNote = "n", embed = true).map { it.id })
    }

    @Test fun outlineKeepsWindowsOffsetsAndDuplicateHeadings() {
        val text = "## Утро\r\n#тег\r\n~~~\r\n## Код\r\n~~~\r\n  ### Утро\r\n# Вечер"
        val headings = DocumentRef.outline(text)
        assertEquals(listOf("Утро", "Утро", "Вечер"), headings.map { it.title })
        assertEquals(listOf(0, 5, 6), headings.map { it.line })
        assertEquals(listOf(2, 3, 1), headings.map { it.level })
        assertEquals("  ### Утро", text.substring(headings[1].offset).substringBefore('\r'))
    }

    @Test fun bodySearchUsesVisibleWordsAndPrioritizesTitles() {
        val key = "182c0502-fafb-4970-96ab-82317300a8ea"
        val body = "Комплект\n- [ ] Дрель — [[people/$key|Фёдор]]"
        val docs = Documents(listOf(create(NoteDraft("Склад", body)), create(NoteDraft("Дрель"), "d")), emptyList(), emptyList())
        assertEquals(listOf("d", "n"), docs.quickNotes("дрель", listOf("n")).map { it.id })
        assertEquals("n", docs.quickNotes("склад Федор", emptyList()).single().id)
        assertTrue(docs.quickNotes(key, emptyList()).isEmpty())
    }

    @Test fun searchFollowsLinkLabelsAcrossSnapshots() {
        val source = NoteDraft("Склад", "Кран [[notes/target]]", "учёт", "Цех")
        val entry = create(source)
        fun snapshot(title: String, disabled: Set<Feature> = emptySet()) = Documents(
            listOf(entry, create(NoteDraft(title), "target")), emptyList(), emptyList(), disabled)
        val before = snapshot("Подъёмник")
        val query = Search.words("цех   подъемник")
        assertTrue(before.matchesNote(source, query))
        assertEquals("n", before.quickNotes("учет ПОДЪЕМНИК", emptyList()).single().id)
        assertTrue(before.quickNotes("target", emptyList()).isEmpty())
        val after = snapshot("Лебёдка", setOf(Feature.TAGS))
        assertTrue(after.quickNotes("склад подъемник", emptyList()).isEmpty())
        assertFalse(after.matchesNote(source, query))
        assertTrue(after.matchesNote(source, Search.words("цех лебедка")))
        assertTrue(after.quickNotes("учет лебедка", emptyList()).isEmpty())
        assertTrue(before.matchesNote(source, query))
    }

    @Test fun searchAndBacklinksReadTheSameLinks() {
        val text = "Заголовок\r\n[[notes/a|А]]\r\n\\[[notes/b|Б]]\n![[notes/c#Глава|В]]\r[[незакрытая\nстрока]]"
        val visible = "Заголовок\r\nА\r\n\\[[notes/b|Б]]\nВ\r[[незакрытая\nстрока]]"
        for (suffix in listOf("", "\n`[[код]]`", "\n~~~\n[[код]]\n~~~")) {
            val body = text + suffix
            val byLine = mutableListOf<DocumentRef>()
            DocumentRef.visitLinks(body) { ref, _, _, _ -> byLine.add(ref) }
            assertEquals(listOf("notes/a", "notes/c"), byLine.map { it.target })
            val targets = mutableListOf<String>()
            DocumentRef.visitTargets(body) { targets.add(it) }
            assertEquals(byLine.map { it.target }, targets)
            assertEquals(byLine, DocumentRef.parse(body))
            assertEquals(visible + suffix, DocumentRef.readableLinks(body))
        }
    }

    @Test fun suggestionsKeepPrefixOrderAndLateMatches() {
        val others = (1..16).map { create(NoteDraft("На склад $it"), "n$it") }
        val docs = Documents(others + create(NoteDraft("Склад"), "first"), emptyList(), emptyList())
        assertEquals(listOf("first") + (1..11).map { "n$it" }, docs.suggestions("склад").map { it.id })
        assertEquals((1..12).map { "n$it" }, docs.suggestions("склад", "first").map { it.id })
        assertEquals(listOf("n16"), docs.suggestions("СКЛАД 16").map { it.id })
    }

    @Test fun printLayoutKeepsVisibleLabelsChecksAndLongLines() {
        val draft = NoteDraft("Склад", "## Инструменты\r\n- [x] Пила — [[people/p|Ира]] ✅ 2026-04-04T15:00:00Z\n" +
            "- [ ] Дрель\n" + "я".repeat(145) + "🔧")
        val paper = NotePrint.from(draft, Documents(emptyList(), emptyList(), emptyList()))
        val pages = paper.pages(32, 60) { text, _ -> text.length.toDouble() }
        val rows = pages.flatten()
        assertTrue(pages.size > 2)
        assertTrue(pages.all { it.isNotEmpty() && it.last().baseline <= 60 })
        assertEquals(listOf("Склад", "Инструменты", "[x] Пила — Ира", "[ ] Дрель"), rows.take(4).map { it.text })
        assertEquals("я".repeat(145) + "🔧", rows.drop(4).joinToString("") { it.text })
        assertEquals(pages, paper.pages(32, 60) { text, _ -> text.length.toDouble() })
    }

    @Test fun relatedKeepsGraphOrderAndBacklinkFilters() {
        val p = PersonEntity("p", "Ира", "other", createdAt = now, updatedAt = now)
        val active = create(NoteDraft("Склад", "А — [[Ира]]\nБ — [[notes/z]]\nВ — [[people/p.md#Акт|Ира]]"), "a")
        val archived = create(NoteDraft("Архив", "Г — [[Ира]]", archived = true), "z")
        val task = create(id = "t").copy(type = "ONE_TIME", personId = "p", body = "`[[Ира]]`")
        val docs = Documents(listOf(active, task, archived), listOf(p), emptyList())
        val key = "people/p"
        val sources = docs.related(key, true)
        assertEquals(listOf("a", "t", "z"), sources.map { it.id })
        assertEquals(listOf(key, "notes/z"), docs.related("notes/a", false).map { it.key })
        assertEquals(listOf("А", "В"), docs.backlinks(key, sources = sources.filterNot { it.archived }).map { it.context })
        assertEquals(listOf("А", "В", "Г"), docs.backlinks(key).map { it.context })
        assertEquals(listOf("В"), docs.backlinks(key, "Акт").map { it.context })
        assertEquals(listOf("А", "В", "Г"), docs.backlinks(key).map { it.context })
        for (doc in docs.all) {
            assertEquals(docs.edges.filter { it.second == doc.key }.map { it.first }, docs.related(doc.key, true).map { it.key })
            assertEquals(docs.edges.filter { it.first == doc.key }.map { it.second }, docs.related(doc.key, false).map { it.key })
        }
    }

    @Test fun searchBeyondCacheAndExcerptAfterRename() {
        val body = "Строка 1\n[[notes/a]]\nТекст\nОтдельно"
        fun docs(title: String) = Documents(listOf(create(NoteDraft(title), "a")), emptyList(), emptyList())
        val original = docs("Ключи")
        assertTrue(original.excerpt(body, "").contains("Ключи"))
        assertEquals("Отдельно", original.excerpt(body, "отдельно"))
        repeat(2100) { i ->
            val n = NoteDraft("Документ", "Я".repeat(1100) + " Стеллаж $i")
            assertTrue(original.matchesNote(n, Search.words("стеллаж $i")))
        }
        assertTrue(original.excerpt(body, "").contains("Ключи"))
        assertTrue(docs("Инструменты").excerpt(body, "").contains("Инструменты"))
    }

    @Test fun autosavePreservesHistoryAndConcurrentMetadata() {
        val original = create()
        val first = save(original, note.copy(body = "А"), "телефон")
        val opened = NoteDraft.of(first)
        val moved = save(first, opened.copy(pinned = true, folder = "Склад", color = 3), "пк", 2000)
        val edit = NoteEdit(first.id, opened, opened.copy(body = "АБ"))
        val change = Notebook.save(moved, edit, now + 2500).entries.getValue(first.id)
        assertSame(moved.extra, change.extra)
        val saved = TaskMerge.edited(moved, change, "телефон", edit.opened(moved))
        assertEquals(NoteDraft.of(moved).copy(body = "АБ"), NoteDraft.of(saved))
        assertEquals(Notebook.history(first), Notebook.history(saved))
        assertTrue(TaskMerge.conflicts(saved).isEmpty())
        val later = save(saved, NoteDraft.of(saved).copy(body = "АБВ"), "телефон", 40_000)
        assertEquals("АБ", Notebook.history(later).first().body)
    }

    @Test fun personReferencesCountEveryItemInOneNote() {
        val body = "# Склад\n- Дрель — [[people/p|Ира]]\n- [x] Пила — [[Ира]]\nСтол — [[people/p|Ирина]]\n" +
            "Телефон — [[people/b|Борис]]\n`[[Ира]]`"
        val person = PersonEntity("p", "Ира", "other", createdAt = now, updatedAt = now)
        val docs = Documents(listOf(create(NoteDraft("Имущество", body)),
            create(NoteDraft("Списано", body, trashed = true), "old")), listOf(person), emptyList())
        val refs = docs.backlinks("people/p")
        assertEquals(listOf("Дрель", "Пила", "Стол"), refs.map { it.context })
        assertEquals(listOf(1, 2, 3), refs.map { it.sourceLine })
        assertTrue(refs.all { it.path == "Имущество/Склад" })
    }

    @Test fun quickSwitchPrioritizesTitleAndSkipsArchivedAndTrashed() {
        val renamed = save(create(), note.copy(title = "Ремонт"), "test")
        val docs = Documents(listOf(renamed, create(note.copy(title = "Ёлка"), "tree"),
            create(note.copy(title = "Смета", archived = true), "old"),
            create(note.copy(title = "Смета", trashed = true), "trash")), emptyList(), emptyList())
        val recent = listOf("old", "tree", "n")
        assertEquals(listOf("tree", "n"), docs.quickNotes("", recent).map { it.id })
        assertEquals("n", docs.quickNotes("смета", recent).single().id)
        assertEquals("n", docs.quickNotes("ремонт", recent).first().id)
        assertEquals("tree", docs.quickNotes("дом ел", recent).single().id)
        assertEquals(listOf("tree", "n"), docs.quickNotes("Банки", recent).map { it.id })
    }

    @Test fun shortNoteSurvivesReassignment() {
        val people = listOf("Аня", "Иван")
        val item = "- [ ] Сверить [[Смета#Краска|цены]] [[Аня]]"
        val assigned = Markdown.setMention(item, 0, "Иван", people::contains)
        assertEquals("- [ ] Сверить [[Смета#Краска|цены]] [[Иван]]", assigned)
        val cleared = Markdown.setMention(assigned, 0, null, people::contains)
        assertEquals("- [ ] Сверить [[Смета#Краска|цены]]", cleared)
        val inserted = Markdown.insertMention(cleared, cleared.length, "Аня", people::contains)!!.first
        assertEquals(item, inserted)
    }

    @Test fun windowsClipboardKeepsLinkOffsets() {
        val text = "Список\r\n\r\n- [ ] [[notes/n|Смета]]\r\n![[notes/n#Краска|Цена]]"
        val refs = DocumentRef.parse(text)
        assertEquals("[[notes/n|Смета]]", text.substring(refs[0].range))
        assertEquals("![[notes/n#Краска|Цена]]", text.substring(refs[1].range))
        assertEquals("Список\n☐ Смета\nЦена", DocumentRef.excerpt(text))
    }

    @Test fun sectionSkipsFencedHeadingsAndHashesInText() {
        val text = "~~~md\n## Краска\nНе раздел\n~~~\n## Краска\n#дом\nДве банки\n```\n## Код\n```\n## Свет"
        assertEquals("#дом\nДве банки\n```\n## Код\n```", DocumentRef.section(text, "Краска"))
    }

    @Test fun partialMarkdownEditRetainsArchivedStateAndRevisions() {
        val edited = save(create(), note.copy(title = "Закупки", archived = true, pinned = true), "phone")
        val partial = MdFiles.parseFile("notes/n.md", "---\nid: n\ntitle: Закупки\n---\nНовая цена")
        val updated = MdFiles.docToEntry(partial, edited, emptyList(), ZoneOffset.UTC, now + 2000)!!
        assertEquals("Новая цена", updated.body)
        assertEquals(NoteDraft.of(edited).copy(body = "Новая цена"), NoteDraft.of(updated))
        assertEquals(Notebook.history(edited), Notebook.history(updated))
        assertEquals("n", Documents(listOf(updated), emptyList(), emptyList()).resolve("Смета")?.id)
        // Отсутствие поля у полного файла Pin означает, что другая сторона сняла флаг.
        val restored = save(edited, note.copy(folder = ""), "phone", 3000)
        val full = MdFiles.entryToDoc(restored, emptyMap(), ZoneOffset.UTC)
        val imported = MdFiles.docToEntry(MdDoc.parse(full.render()), edited, emptyList(), ZoneOffset.UTC, now + 4000)!!
        assertFalse(NoteDraft.of(imported).archived)
        assertEquals("", NoteDraft.of(imported).folder)
    }

    @Test fun plainMarkdownInNotesHasStableId() {
        val doc = MdFiles.parseFile("notes/Дом/Смета.md", "Краска")
        assertEquals("note", doc.string("type"))
        assertEquals("Дом", doc.string("folder"))
        assertEquals("Смета", doc.string("title"))
        assertEquals(doc.string("id"), MdFiles.parseFile("notes/Дом/Смета.md", "Другой текст").string("id"))
        assertNull(MdFiles.parseFile("plans/Дом.md", "# План").string("type"))
    }

    @Test fun archiveTrashRestoreAndHistorySurviveSync() {
        val original = create().copy(attachments = "abc/Краска.png", extra = MdFiles.encodeExtra(note.metadata() + ("custom" to "kept")))
        val edited = save(original, note.copy(body = "Новый текст"), "a")
        val archived = roundtrip(save(edited, NoteDraft.of(edited).copy(archived = true), "a", 2000))
        assertTrue(MdFiles.entryToDoc(archived, emptyMap(), ZoneOffset.UTC).render().contains("archived: true"))
        assertFalse(archived.inOrdinarySearch)
        assertFalse(archived.deleted)
        assertNull(archived.toSnapshot())
        val trash = roundtrip(save(archived, NoteDraft.of(archived).copy(trashed = true), "b", 3000))
        assertTrue(Documents(listOf(trash), emptyList(), emptyList()).all.isEmpty())
        val restored = roundtrip(save(trash, note.copy(body = "Новый текст"), "b", 4000))
        assertTrue(restored.inOrdinarySearch)
        assertEquals(note.folder, NoteDraft.of(restored).folder)
        assertEquals(original.attachments, restored.attachments)
        assertEquals(note.body, Notebook.history(restored).first().body)
        assertEquals("kept", MdFiles.decodeExtra(restored.extra)["custom"])
    }

    @Test fun parallelArchiveKeepsBodyAndConflictOffersBothEdits() {
        val a = create()
        val left = roundtrip(save(a, note.copy(archived = true, body = "Телефон"), "phone"))
        val right = roundtrip(save(a, note.copy(pinned = true, body = "ПК"), "desktop"))
        val both = roundtrip(TaskMerge.merge(left, right)!!)
        assertTrue(NoteDraft.of(both).archived && NoteDraft.of(both).pinned)
        val conflict = TaskMerge.conflicts(both).single()
        assertEquals(TaskMerge.Field.BODY, conflict.field)
        assertEquals(setOf("Телефон", "ПК"), conflict.options.map { it.entry.body }.toSet())
        val resolved = TaskMerge.resolve(both, conflict, 1, "desktop", now + 2000)!!
        assertTrue(TaskMerge.conflicts(roundtrip(resolved)).isEmpty())
    }

    @Test fun linksAreTypedAndPeopleKeepAssignments() {
        val person = PersonEntity("p", "Смета", "other", createdAt = now, updatedAt = now)
        val task = EntryEntity("t", "ONE_TIME", "Покрасить", "- [ ] [[Смета]] [[notes/n|Смета]]", createdAt = now, updatedAt = now)
        val docs = Documents(listOf(task, create()), listOf(person), emptyList())
        assertEquals("people/p", docs.resolve("Смета")?.key)
        assertEquals("notes/n", docs.resolve("notes/n")?.key)
        assertEquals(2, docs.suggestions("Смета").size)
        assertEquals("t", docs.related("notes/n", true).single().id)
        assertEquals(1, Assignments.of(person, listOf(person), listOf(task)).size)
        assertEquals("- [ ] [[notes/n|Смета]]", Markdown.setMention(task.body, 0, null))
        assertNull(Markdown.renameMention("[[notes/n|Смета]]", "n", "Б"))
        val renamed = save(create(), note.copy(title = "Закупки", folder = "Дом"), "a")
        val index = Documents(listOf(roundtrip(renamed)), emptyList(), emptyList())
        assertEquals("n", index.resolve("Смета")?.id)
        assertEquals("Закупки", index.resolve("notes/n")?.title)
        val ref = DocumentRef.parse("![[Смета#Краска|Купить]] `[[код]]`\n```\n[[код]]\n```").single()
        assertTrue(ref.embed)
        assertEquals("Купить", ref.label)
        assertEquals("Две банки", DocumentRef.section(note.body, ref.heading))
    }

    @Test fun previewOnlyCompletesAnUnambiguousDatedTask() {
        val task = EntryEntity("t", "ONE_TIME", "Краска", dueDay = 20000, createdAt = now, updatedAt = now)
        val body = "- [ ] [[tasks/t|Краска]]\r\n1. [ ] [[tasks/t]]\r\n~~~\r\n- [ ] [[tasks/t]]\r\n~~~"
        val n = note.copy(body = body)
        val edit = Notebook.toggle("n", n, 1, listOf(task))!!
        assertEquals(NoteCheck("t", true), edit.check)
        assertEquals(body.replaceFirst("[ ]", "[x]").replace("1. [ ]", "1. [x]"), edit.after.body)
        val undo = Notebook.toggle("n", edit.after, 0, listOf(task))!!
        assertEquals(NoteCheck("t", false), undo.check)
        assertEquals(n, undo.after)
        assertNull(Notebook.toggle("n", n, 3, listOf(task)))
        assertNull(Notebook.toggle("n", n.copy(trashed = true), 1, listOf(task)))
        for (other in listOf(task.copy(id = "other", title = "t"), task.copy(deleted = true),
            task.copy(disabled = true), task.copy(dueDay = null), task.copy(type = "RECURRING"))) {
            val local = Notebook.toggle("n", n, 0, listOf(other))!!
            assertNull(local.check)
            assertEquals(body.replaceFirst("[ ]", "[x]"), local.after.body)
        }
        for (text in listOf("[[Краска]]", "![[tasks/t]]", "[[tasks/t]] [[tasks/u]]")) {
            assertNull(Notebook.toggle("n", note.copy(body = "- [ ] $text"), 0, listOf(task))!!.check)
        }
    }

    @Test fun linkedCheckReflectsDoneUndoAndOrdinaryCheckIsLocal() {
        val before = note.copy(body = "- [ ] Купить краску\n- [x] Список")
        val draft = TaskDraft("Купить краску", day = 20000, reminders = listOf(4320), personIds = listOf("p"))
        val edit = Notebook.task("n", before, 9, 9, draft, "t")
        val change = Notebook.save(create(before), edit, now)
        val t = change.entries.getValue("t")
        assertEquals(20000L, t.dueDay)
        assertEquals(listOf(4320), t.activeReminders)
        assertEquals("p", t.personId)
        val body = change.entries.getValue("n").body
        val done = Notebook.checkedBody(body, mapOf("t" to t.copy(status = TaskStatus.DONE.name)))
        assertEquals("- [x] [[tasks/t|Купить краску]]\n- [x] Список", done)
        assertEquals(body, Notebook.checkedBody(done, mapOf("t" to t)))
        assertEquals("n", Documents(change.entries.values, emptyList(), emptyList()).related("tasks/t", true).single().id)
    }

    @Test fun linkCaptionsAndNonDestructiveSelection() {
        val raw = note.copy(body = "Нужно купить банку краски.")
        val edit = Notebook.task("n", raw, 6, 12, TaskDraft("Купить", day = 20000), "t")
        assertEquals("Нужно [[tasks/t|Купить]] банку краски.", edit.after.body)
        assertEquals("Нужно Купить банку краски.", DocumentRef.excerpt(edit.after.body))
        val archived = create(note.copy(archived = true))
        val docs = Documents(listOf(archived), emptyList(), emptyList())
        assertTrue(docs.suggestions("Смета").isEmpty())
        assertEquals(archived.id, docs.resolve("Смета")?.id)
        assertTrue(Documents(listOf(archived), emptyList(), emptyList(), setOf(Feature.NOTES)).all.isEmpty())
    }

    @Test fun simultaneousFolderMovesCanBeResolved() {
        val a = create()
        val left = roundtrip(save(a, note.copy(folder = "Дом/Бюджет"), "phone"))
        val right = roundtrip(save(a, note.copy(folder = "Финансы", color = 1), "desktop"))
        val merged = roundtrip(TaskMerge.merge(left, right)!!)
        val conflict = TaskMerge.conflicts(merged).single()
        assertEquals(TaskMerge.Field.NOTE_FOLDER, conflict.field)
        assertEquals(setOf("Дом/Бюджет", "Финансы"), conflict.options.map { NoteDraft.of(it.entry).folder }.toSet())
    }

    @Test fun dailyJournalUsesSelectedLogicalDay() {
        val task = EntryEntity("t", "ONE_TIME", "Подготовить", createdAt = now, updatedAt = now,
            comments = Comments.with(null, now, Comments.moveText(20000, null, 20002, null, "Жду ответ")))
        val habit = task.copy(type = "HABIT", id = "h", comments = null, title = "Зарядка")
        val event = JournalEntity(entryId = "h", event = JournalEvent.DONE, day = 20000, at = now, kind = "HABIT", priority = 1, rollovers = 0)
        val date = java.time.LocalDate.ofEpochDay(20000)
        val birthday = task.copy(type = "BIRTHDAY", id = "b", title = "Именинник", dueDay = date.plusYears(1).toEpochDay(),
            repeatRule = RepeatRule.format(RepeatRule.Yearly(date.monthValue, date.dayOfMonth)), comments = null)
        val journal = Notebook.journal(20000, listOf(task, habit, birthday), listOf(event))
        assertTrue("Именинник" in journal)
        assertTrue("Зарядка" in journal && "Жду ответ" in journal)
        assertFalse("Зарядка" in Notebook.journal(20001, listOf(habit), listOf(event)))
    }

    @Test fun linksSurviveTaskPlanConversion() {
        val task = TaskEdits.create(TaskDraft("Отчёт", day = 20000L), now, "t").entries.getValue("t")
        val plan = TaskEdits.moveToPlans(TaskEdits.snooze(task, now + 60_000).entries.getValue("t"), now + 1).entries.getValue("t")
        assertNull(plan.snoozeUntil)
        val link = create(note.copy(body = "[[tasks/t|Отчёт]]"))
        val plans = Documents(listOf(plan, link), emptyList(), emptyList())
        assertEquals("plans/t", plans.resolve("tasks/t")?.key)
        assertEquals(1, plans.backlinks("plans/t").size)
        val restored = TaskEdits.planToTask(plan.copy(snoozeUntil = now + 60_000), 20007, null, now + 2).entries.getValue("t")
        val row = "- [ ] [[plans/t|Отчёт]]"
        val draft = note.copy(body = row)
        val tasks = Documents(listOf(restored, create(draft)), emptyList(), emptyList())
        assertEquals(1, tasks.backlinks("tasks/t").size)
        assertEquals(NoteCheck("t", true), Notebook.toggle("n", draft, 0, listOf(restored))?.check)
        assertFalse(Reminders.moments(restored.toSnapshot()!!, ZoneOffset.UTC, 240).any { it.first == now + 60_000 })
    }

    @Test fun undatedAndDisabledTasksKeepLocalChecks() {
        val row = "- [ ] [[tasks/t|Полка]]"
        val task = EntryEntity("t", "ONE_TIME", "Полка", createdAt = now, updatedAt = now)
        for (entry in listOf(task, task.copy(dueDay = 20000, disabled = true))) {
            val edit = Notebook.toggle("n", note.copy(body = row), 0, listOf(entry))!!
            assertNull(edit.check)
            assertTrue(edit.after.body.startsWith("- [x]"))
            assertEquals(edit.after.body, Notebook.checkedBody(edit.after.body, mapOf("t" to entry)))
        }
    }

    @Test fun searchIndexesFolderAndVisibleLabels() {
        val n = create(note.copy(body = "краска [[tasks/hidden-id|Кисть]]"))
        val items = buildSearchItems(mapOf(n.id to n), emptyList(), emptyMap())
        assertEquals(1, Search.filter(items, SearchFilter("ремонт краска кисть"), 20000L).size)
        assertTrue(Search.filter(items, SearchFilter("hidden-id"), 20000L).isEmpty())
    }
}
