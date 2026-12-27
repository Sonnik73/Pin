package com.sonnik.pin.ui

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.*
import org.junit.Test

class PlannerLinkInputTest {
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
