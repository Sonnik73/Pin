package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MarkdownContinueTest {
    /** Нажать Enter в позиции [at] текста [text]. */
    private fun enter(text: String, at: Int = text.length): Pair<String, Int>? =
        Markdown.continueList(text, text.substring(0, at) + "\n" + text.substring(at), at + 1)

    @Test
    fun `кнопка оформляет текущую строку один раз и оставляет курсор в тексте`() {
        assertEquals("- [ ] " to 6, Markdown.insertListItem("", 0, true))
        assertEquals("- [ ] " to 6, Markdown.insertListItem("- [ ] ", 6, true))
        assertEquals("- " to 2, Markdown.insertListItem("", 0, false))
        assertEquals("- " to 2, Markdown.insertListItem("- ", 2, false))
        assertEquals("- " to 2, Markdown.insertListItem("- [ ] ", 6, false))
        assertEquals("- [ ] " to 6, Markdown.insertListItem("- ", null, true))
        assertEquals("раз\n  - два\nтри" to 9, Markdown.insertListItem("раз\n  два\nтри", 7, false))
        assertEquals("  * [ ] хлеб" to 9, Markdown.insertListItem("  * хлеб", 5, true))
        assertEquals("2) [ ] хлеб" to 7, Markdown.insertListItem("2) хлеб", 0, true))
    }

    @Test
    fun `из просмотра новый пункт идёт в конец без изменения записанного`() {
        assertEquals("Обед\n- [ ] " to 11, Markdown.insertListItem("Обед", null, true))
        assertEquals("Обед\n- " to 7, Markdown.insertListItem("Обед\n", null, false))
        assertEquals("- хлеб\n- [ ] " to 13, Markdown.insertListItem("- хлеб", null, true))
    }

    @Test
    fun `продолжение не сбрасывает отметку и не переносит исполнителя на новый пункт`() {
        val first = "  9) [x] Хлеб [[Аня]] ✅ 2026-12-16T06:30:00Z"
        val added = "$first\r\n  10) [ ] "
        val (text, cursor) = Markdown.insertListItem("$first\r\nКонец", 12, true)
        assertEquals("$added\r\nКонец", text)
        assertEquals(added.length, cursor)
        assertEquals(1 to 2, Markdown.checklist(text))
        assertEquals("- [ ] сыр\n- " to 12, Markdown.insertListItem("- [ ] сыр", 9, false))
    }

    @Test
    fun `чекбокс продолжается пустым чекбоксом`() {
        assertEquals("- [x] хлеб\n- [ ] " to 17, enter("- [x] хлеб"))
    }

    @Test
    fun `маркированный и нумерованный список с отступом`() {
        assertEquals("  * сыр\n  * " to 12, enter("  * сыр"))
        assertEquals("1. раз\n2. " to 10, enter("1. раз"))
        assertEquals("9) девять\n10) " to 14, enter("9) девять"))
    }

    @Test
    fun `нумерованный чекбокс продолжается пустым чекбоксом со следующим номером`() {
        assertEquals("1. [x] сделано\n2. [ ] " to 22, enter("1. [x] сделано"))
        assertEquals("  3) [ ] пункт\n  4) [ ] " to 24, enter("  3) [ ] пункт"))
        assertEquals("9. [x] девять\n10. [ ] " to 22, enter("9. [x] девять"))
        // Пустой нумерованный чекбокс, как и пустой пункт, заканчивает список.
        assertEquals("" to 0, enter("1. [ ] "))
        assertEquals("- [ ] первый\n1. [x] второй\n2. [ ] " to 34, enter("- [ ] первый\n1. [x] второй"))
    }

    @Test
    fun `пустой пункт заканчивает список`() {
        assertEquals("- хлеб\n" to 7, enter("- хлеб\n- "))
    }

    @Test
    fun `обычный текст и не одиночный перенос — без изменений`() {
        assertNull(enter("просто строка"))
        assertNull(Markdown.continueList("- а", "- а\n\n", 5))
    }

    @Test
    fun `перенос в середине списка`() {
        val text = "- а\n- б"
        assertEquals("- а\n- \n- б" to 6, enter(text, 3))
    }
}
