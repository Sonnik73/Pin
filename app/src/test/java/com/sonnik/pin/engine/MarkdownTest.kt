package com.sonnik.pin.engine

import com.sonnik.pin.engine.Markdown.Block
import com.sonnik.pin.engine.Markdown.Inline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    @Test
    fun `блоки`() {
        val text = """
            # Покупки
            Купить **хлеб** и *молоко*,
            а ещё _сыр_.

            - [ ] хлеб
            - [x] молоко
              - [X] вложенный
            - обычный пункт
            1. первый
            > цитата
            ---
            ```
            код **не разбирается**
            ```
        """.trimIndent()
        val blocks = Markdown.parse(text)
        assertEquals(Block.Heading(1, listOf(Inline.Plain("Покупки"))), blocks[0])
        assertEquals(
            Block.Paragraph(
                listOf(
                    Inline.Plain("Купить "), Inline.Bold("хлеб"), Inline.Plain(" и "), Inline.Italic("молоко"),
                    Inline.Plain(", а ещё "), Inline.Italic("сыр"), Inline.Plain("."),
                ),
            ),
            blocks[1],
        )
        assertEquals(Block.Task(0, false, listOf(Inline.Plain("хлеб")), 4), blocks[2])
        assertEquals(Block.Task(0, true, listOf(Inline.Plain("молоко")), 5), blocks[3])
        assertEquals(Block.Task(1, true, listOf(Inline.Plain("вложенный")), 6), blocks[4])
        assertEquals(Block.Item(0, "•", listOf(Inline.Plain("обычный пункт"))), blocks[5])
        assertEquals(Block.Item(0, "1.", listOf(Inline.Plain("первый"))), blocks[6])
        assertTrue(blocks[7] is Block.Quote)
        assertEquals(Block.Rule, blocks[8])
        assertEquals(Block.Code("код **не разбирается**"), blocks[9])
    }

    @Test
    fun `ссылки и код`() {
        assertEquals(
            listOf(Inline.Plain("см. "), Inline.Link("сайт", "https://ya.ru"), Inline.Plain(" и "), Inline.Link("https://x.org/a", "https://x.org/a"), Inline.Plain(".")),
            Markdown.inline("см. [сайт](https://ya.ru) и https://x.org/a."),
        )
        assertEquals(listOf(Inline.Code("a*b*c")), Markdown.inline("`a*b*c`"))
        assertEquals(listOf(Inline.Plain("2 * 3 * 4")), Markdown.inline("2 * 3 * 4"))
        assertEquals(listOf(Inline.Plain("snake_case_name")), Markdown.inline("snake_case_name"))
        assertEquals(listOf(Inline.BoldItalic("всё"), Inline.Plain(" "), Inline.Strike("нет")), Markdown.inline("***всё*** ~~нет~~"))
    }

    @Test
    fun `человек в тексте — имя в двойных скобках`() {
        assertEquals(listOf(Inline.Plain("Позвонить "), Inline.Mention("Аня")), Markdown.inline("Позвонить [[Аня]]"))
        // Подпись после имени, как в ссылках Obsidian, — не имя; пробелы вокруг имени убираются.
        assertEquals(listOf(Inline.Mention("Аня")), Markdown.inline("[[ Аня|А. ]]"))
        // В коде упоминания нет; ссылка как была ссылкой.
        assertEquals(listOf(Inline.Code("[[Аня]]")), Markdown.inline("`[[Аня]]`"))
        assertEquals(listOf(Inline.Link("сайт", "https://ya.ru")), Markdown.inline("[сайт](https://ya.ru)"))
        // Два имени в одной строке — два упоминания.
        assertEquals(listOf(Inline.Mention("Аня"), Inline.Plain(" "), Inline.Mention("Мама")), Markdown.inline("[[Аня]] [[Мама]]"))
        assertTrue(Markdown.sameName(" аня ", "Аня"))
        assertFalse(Markdown.sameName("Аня", "Аня Петрова"))
    }

    @Test
    fun `переименование человека — имя в двойных скобках переписывается`() {
        val text = "- [ ] Выключить автомат [[Аня]]\n- [ ] Позвонить [[аня|А.]]\nСсылка [[сайт]] и [[Аня Петрова]]"
        assertEquals("- [ ] Выключить автомат [[Мама]]\n- [ ] Позвонить [[Мама]]\nСсылка [[сайт]] и [[Аня Петрова]]", Markdown.renameMention(text, "Аня", "Мама"))
        assertNull(Markdown.renameMention(text, "Борис", "Боба"))
    }

    @Test
    fun `человек в строке чекбокса — поставить, заменить, снять`() {
        val text = "- [ ] Выключить автомат\n  - [x] Проверить\nТекст [[Аня]]\n- [ ] Вынуть [[Борис]] полку"
        val set = "- [ ] Выключить автомат [[Аня]]\n  - [x] Проверить\nТекст [[Аня]]\n- [ ] Вынуть [[Борис]] полку"
        assertEquals(set, Markdown.setMention(text, 0, "Аня"))
        assertEquals("- [ ] Выключить автомат\n  - [x] Проверить [[Аня]]\nТекст [[Аня]]\n- [ ] Вынуть [[Борис]] полку", Markdown.setMention(text, 1, " Аня "))
        // Замена и снятие: двойных пробелов на месте имени не остаётся, отступ строки цел.
        assertEquals("- [ ] Вынуть полку [[Аня]]", Markdown.setMention("- [ ] Вынуть [[Борис]] полку", 0, "Аня"))
        assertEquals("- [ ] Вынуть полку", Markdown.setMention("- [ ] Вынуть [[Борис]] полку", 0, null))
        assertEquals("  - [x] Проверить", Markdown.setMention("  - [x] Проверить [[Аня]]", 0, null))
        assertEquals("- [ ] [[Аня]]", Markdown.setMention("- [ ]", 0, "Аня"))
        assertEquals("- [x] Сделано\r\n- [ ] Дальше", Markdown.setMention("- [x] Сделано [[Аня]]\r\n- [ ] Дальше", 0, null))
        // Не чекбокс, нет такой строки или снимать нечего — тот же текст.
        assertTrue(Markdown.setMention(text, 2, "Аня") === text)
        assertTrue(Markdown.setMention(text, 99, "Аня") === text)
        assertTrue(Markdown.setMention(text, 0, null) === text)
        assertTrue(Markdown.setMention(text, 0, "  ") === text)
    }

    @Test
    fun `человек на строку с курсором — строка становится пунктом`() {
        // Пустая строка под курсором — новый пункт; курсор — сразу после имени.
        assertEquals("- [ ] Первый\n- [ ] [[Аня]]\nТретий" to 26, Markdown.insertMention("- [ ] Первый\n\nТретий", 13, " Аня "))
        assertEquals("- [x] Было [[Аня]]" to 18, Markdown.insertMention("- [x] Было", 99, "Аня"))
        // Прежнее имя заменяется, где бы оно ни стояло.
        assertEquals("- [ ] Вынуть полку [[Аня]]" to 26, Markdown.insertMention("- [ ] Вынуть [[Борис]] полку", 5, "Аня"))
        // Пункт списка и просто текст становятся чекбоксом; отступ и маркер остаются.
        assertEquals("  * [ ] Вынести мусор [[Аня]]" to 29, Markdown.insertMention("  * Вынести мусор", 0, "Аня"))
        assertEquals("- [ ] Полить цветы [[Аня]]" to 26, Markdown.insertMention("Полить цветы", 4, "Аня"))
        assertEquals("- [x] Было [[Аня]]\r\nДальше" to 18, Markdown.insertMention("- [x] Было\r\nДальше", 3, "Аня"))
        // Из скобок в имени упоминания не собрать.
        assertNull(Markdown.insertMention("- [ ] a", 0, "А[ня]"))
        assertNull(Markdown.insertMention("- [ ] a", 0, "А|ня"))
        assertNull(Markdown.insertMention("- [ ] a", 0, " "))
    }

    @Test
    fun `чекбокс переключается в исходном тексте`() {
        val text = "Список:\n- [ ] хлеб\n  * [x] молоко\nконец"
        val once = Markdown.toggleTask(text, 1)
        assertEquals("Список:\n- [x] хлеб\n  * [x] молоко\nконец", once)
        assertEquals("Список:\n- [x] хлеб\n  * [ ] молоко\nконец", Markdown.toggleTask(once, 2))
        assertEquals(text, Markdown.toggleTask(text, 0))
        assertEquals(text, Markdown.toggleTask(text, 99))
        assertEquals(2 to 2, Markdown.checklist(Markdown.toggleTask(text, 1)))
        assertEquals(1 to 2, Markdown.checklist(text))
        assertEquals(0 to 0, Markdown.checklist("нет списка"))
    }

    @Test
    fun `новый повтор начинается с чистого списка`() {
        val text = "Список:\r\n- [x] хлеб\r\n  * [X] молоко\r\n    - [Х] сыр\r\n+ [х] чай\n- обычный пункт\n1. нумерованный\n"
        assertEquals("Список:\r\n- [ ] хлеб\r\n  * [ ] молоко\r\n    - [ ] сыр\r\n+ [ ] чай\n- обычный пункт\n1. нумерованный\n", Markdown.resetChecklist(text))
        // Нечего снимать — тот же текст, а не копия.
        val clean = "- [ ] хлеб\n\nТекст [x] в скобках не трогаем: `- [x] не список`"
        assertTrue(Markdown.resetChecklist(clean) === clean)
        assertEquals(4 to 4, Markdown.checklist(text))
        assertEquals(0 to 4, Markdown.checklist(Markdown.resetChecklist(text)))
    }
}
