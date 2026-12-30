package com.sonnik.pin.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import com.sonnik.pin.data.DocumentRef
import com.sonnik.pin.data.Documents
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.NoteDraft
import com.sonnik.pin.data.NoteEdit
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class PlannerLinkInputTest {
    @Test fun flushKeepsTypingDuringSave() {
        val original = NoteDraft("Список")
        val first = original.copy(body = "Краска")
        val next = first.copy(body = "Краска и кисть")
        val edits = mutableListOf<NoteEdit>()
        lateinit var buffer: NoteBuffer
        buffer = NoteBuffer("n", original) {
            edits.add(it)
            if (edits.size == 1) buffer.replace(next)
        }
        buffer.replace(first)
        buffer.flush()
        buffer.accept(first)
        buffer.flush()
        buffer.flush()
        assertEquals(listOf(NoteEdit("n", original, first), NoteEdit("n", first, next)), edits)
    }

    @Test fun noteFindOrdersVisibleMatchesAndWraps() {
        val find = NoteFind()
        find.parts[FindPart(2, 1)] = "всё"
        find.parts[FindPart(2, 0)] = "все все"
        find.parts[FindPart(-1)] = "📌 ВСЁ"
        find.change("все")
        assertEquals(4, find.hits.size)
        assertEquals(FindHit(FindPart(-1), 3, 6), find.current)
        find.step(false)
        assertEquals(FindPart(2, 1), find.current?.part)
        find.step(true)
        assertEquals(0, find.index)
        find.step(true)
        find.step(true)
        assertEquals(FindHit(FindPart(2), 4, 7), find.current)
        find.change(".*")
        find.step(false)
        assertNull(find.current)
        find.change(" ")
        assertTrue(find.hits.isEmpty())
    }

    @Test fun selectionRejectsCodeMultilineAndExistingLinks() {
        for (text in listOf("   ", "a\nb", "[a]", "!abc", "`abc`", "[[notes/a|abc]]")) {
            val start = text.indexOf("abc").coerceAtLeast(0)
            assertNull(text, TextFieldValue(text, TextRange(start, start + 3)).selectedNoteLink())
        }
    }

    private fun field(text: String, cursor: Int = text.length) = TextFieldValue(text, TextRange(cursor))
    private fun TextFieldValue.type(raw: String): TextFieldValue {
        val at = selection.start
        return markdownChange(field(text.replaceRange(at, at, raw), at + raw.length))
    }

    @Test fun closingBracketsAndCursorSurviveTypingPickingAndDeleting() {
        val base = field("См.  завтра", 4)
        val opened = base.type("[").type("[")
        assertEquals(field("См. [[]] завтра", 6), opened)
        assertEquals(opened, base.insertWikiLink())
        assertEquals(opened, base.type("[["))
        assertEquals(base, opened.markdownChange(field("См. []] завтра", 5)))
        val query = opened.type("Сме")
        val input = requireNotNull(query.wikiInput())
        assertEquals("Сме", input.query)
        val link = "[[notes/n|Смета]]"
        assertEquals(field("См. $link завтра", 4 + link.length), input.replace(query, link))
        val closed = query.type("]").type("]")
        assertEquals(field("См. [[Сме]] завтра", 11), closed)
        assertNull(closed.wikiInput())
        assertEquals(closed, query.type("]]"))
        assertEquals(field("См. [[Сме]]! завтра", 12), closed.type("!"))
    }

    @Test fun editingTheLabelKeepsTheAddressHidden() {
        val address = "notes/12345678-1234-1234-1234-123456789abc#Свет"
        val prefix = "См. [[$address|"
        val raw = prefix + "Смета]]"
        val markup = NoteMarkup(Color.Red)
        fun shown(value: TextFieldValue) = markup.filter(AnnotatedString(value.text)).text.text
        val original = field(raw, prefix.length)
        assertEquals("См. [[Смета]]", shown(original))
        val selected = original.copy(selection = TextRange(prefix.length, prefix.length + 5))
        val cleared = selected.noteLinkChange(field(prefix + "]]", prefix.length))
        assertEquals("См. [[]]", shown(cleared))
        val edited = cleared.noteLinkChange(field(prefix + "Цена]]", prefix.length + 4))
        assertEquals("См. [[Цена]]", shown(edited))
        assertEquals(address, DocumentRef.parse(edited.text).single().let { it.target + "#" + it.heading })
        val left = original.noteLinkChange(field(raw, prefix.length - 1))
        assertEquals(5, left.selection.start)
        assertEquals(original, left.noteLinkChange(field(raw, 6)))
        assertEquals("См. [[Смета]", original.noteLinkChange(field(raw.dropLast(1))).text)
        assertEquals(raw, original.noteLinkChange(field(raw.removeRange(prefix.length - 1, prefix.length))).text)
    }

    @Test fun pasteOverSelectedLinkKeepsNewAddress() {
        val raw = "[[notes/a|Дом]]"
        val selected = TextFieldValue(raw, TextRange(0, raw.length))
        val replacement = field("[[notes/b|Сад]]")
        assertEquals(replacement, selected.noteLinkChange(replacement))
    }

    @Test fun legacyLinkShowsTitleWithoutLeakingId() {
        val id = "12345678-1234-1234-1234-123456789abc"
        val docs = Documents(listOf(EntryEntity(id, "NOTE", "Смета", "", createdAt = 1, updatedAt = 1)), emptyList(), emptyList())
        val raw = AnnotatedString("![[notes/$id#Свет]] и [[tasks/t|Заказ]]")
        assertEquals("![[Смета]] и [[Заказ]]", NoteMarkup(Color.Red, docs).filter(raw).text.text)
        assertFalse(NoteMarkup(Color.Red).filter(raw).text.text.contains(id))
        val legacy = field("[[notes/$id#Свет]]")
        assertNull(legacy.copy(selection = TextRange(legacy.text.length - 2)).wikiInput())
        val edited = legacy.noteLinkChange(field("[[Итог]]", 6), docs)
        assertEquals("[[notes/$id#Свет|Итог]]", edited.text)
        assertEquals("[[Дом/Сад]]", NoteMarkup(Color.Red).filter(AnnotatedString("[[Дом/Сад]]")).text.text)
    }

    @Test fun buttonWrapsSelectionAndCodeIsLeftAlone() {
        val selected = TextFieldValue("Смета и план", TextRange(5, 0))
        assertEquals(field("[[Смета]] и план", 7), selected.insertWikiLink())
        assertEquals(field("![[Смета]] и план", 8), selected.insertWikiLink(embed = true))
        val partial = field("[[Смета]] и план", 4)
        assertEquals("[[Маршрут]] и план", partial.wikiInput()!!.replace(partial, "[[Маршрут]]").text)
        for (prefix in listOf("\\", "`код ", "~~~kt\r\n")) {
            val typed = field(prefix).type("[[")
            assertEquals(prefix + "[[", typed.text)
            assertNull(typed.wikiInput())
        }
        assertEquals("[[Смета]]", field("").type("[[Смета]]").text)
        assertEquals("- [ ] ", field("- ").type("[ ] ").text)
    }
}
