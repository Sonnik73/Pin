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
        // Ссылка Obsidian с папкой и частью после «#» или «^»: меняется только имя.
        assertEquals("[[Люди/Мама#Заметки]] и [[Мама^12]] и [[папа]]", Markdown.renameMention("[[Люди/аня#Заметки]] и [[Аня^12]] и [[папа]]", "аня", "Мама"))
    }

    @Test
    fun `блок кода — не список`() {
        val text = "Пример:\n```\n- [x] сделано\n- [ ] не сделано\n```\n- [x] настоящее"
        // В предпросмотре одна задача — счётчик, снятие галочек и переключение видят то же.
        assertEquals(1 to 1, Markdown.checklist(text))
        assertTrue(Markdown.toggleTask(text, 2) === text)
        // Снимается только настоящая задача, образец внутри забора не тронут.
        assertEquals("Пример:\n```\n- [x] сделано\n- [ ] не сделано\n```\n- [ ] настоящее", Markdown.resetChecklist(text))
        assertEquals("- [ ] настоящее", Markdown.toggleTask(text, 5).lines()[5])
        // Забор из четырёх бэктиков не закрывается тремя изнутри; тильды — тоже забор.
        val four = "````\n```\n- [x] пример\n```\n````\n- [ ] дело"
        assertEquals(0 to 1, Markdown.checklist(four))
        assertTrue(Markdown.resetChecklist(four) === four)
        assertEquals(0 to 0, Markdown.checklist("~~~\n- [x] в тильдах\n~~~"))
        val blocks = Markdown.parse(text)
        assertEquals(1, blocks.count { it is Markdown.Block.Code })
        assertEquals(1, blocks.count { it is Markdown.Block.Task })
    }

    @Test
    fun `ссылка — сайт, почта, телефон или файл на компьютере, остальное — текст`() {
        assertEquals("https://example.com/a", Markdown.safeUrl("https://example.com/a"))
        assertEquals("mailto:a@b.ru", Markdown.safeUrl(" mailto:a@b.ru "))
        assertEquals("TEL:+7900", Markdown.safeUrl("TEL:+7900"))
        assertNull(Markdown.safeUrl("javascript:alert(1)"))
        assertNull(Markdown.safeUrl("localhost:8080"))
        assertNull(Markdown.safeUrl("notes/план.md"))
        assertNull(Markdown.safeUrl(null))
        // Файл на компьютере — ссылка: чем его открыть, решает платформа; сетевой file:// — нет.
        assertEquals("file:///C:/Windows/notepad.exe", Markdown.safeUrl("file:///C:/Windows/notepad.exe"))
        assertEquals("C:\\docs\\a.pdf", Markdown.safeUrl(" C:\\docs\\a.pdf "))
        assertEquals("\\\\server\\share\\a.pdf", Markdown.safeUrl("\\\\server\\share\\a.pdf"))
        assertNull(Markdown.safeUrl("file://server/share/a.pdf"))
        // Адрес без схемы, если выглядит доменом, — сайт.
        assertEquals("https://example.com/page", Markdown.safeUrl(" example.com/page "))
        assertNull(Markdown.safeUrl("отчёт.pdf"))
        val inlines = Markdown.inline("[скрипт](javascript:x) и [сайт](https://example.com), см. [страница](example.com/page) и [файл](file:///C:/secret.txt).")
        assertEquals(3, inlines.count { it is Markdown.Inline.Link })
        assertTrue(inlines.any { it is Inline.Plain && it.text.contains("[скрипт](javascript:x)") })
        assertEquals(Inline.Link("страница", "https://example.com/page"), inlines.first { it is Inline.Link && it.text == "страница" })
        assertEquals(Inline.Link("файл", "file:///C:/secret.txt"), inlines.first { it is Inline.Link && it.text == "файл" })
        // Схема с заглавной буквы — та же ссылка.
        assertEquals(listOf(Inline.Link("HTTPS://ya.ru/x", "HTTPS://ya.ru/x"), Inline.Plain(".")), Markdown.inline("HTTPS://ya.ru/x."))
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
        // Несколько упоминаний: все остаются, новый человек добавляется в конец (прежде новая фамилия стирала их все).
        assertEquals("- [ ] Позвонить [[Борис]] и [[Вика]] [[Дед]] [[Аня]]", Markdown.setMention("- [ ] Позвонить [[Борис]] и [[Вика]] [[Дед]]", 0, "Аня"))
        assertEquals("- [ ] Позвонить [[Борис]] и [[Вика]] [[Аня]]", Markdown.setMention("- [ ] Позвонить [[Борис]] и [[Вика]]", 0, "Аня"))
        // Уже упомянут в тексте пункта — вторая ссылка не нужна.
        val both = "- [ ] Позвонить [[Борис]] и [[Вика]]"
        assertTrue(Markdown.setMention(both, 0, "Вика") === both)
        // Снятие убирает все (лишние пробелы схлопываются).
        assertEquals("- [ ] Позвонить и", Markdown.setMention(both, 0, null))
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

    /** Прежнее общее выражение (ссылка «[текст](адрес)» была одной из его веток) — сверка: новый разбор обязан давать то же самое. */
    private fun formerInline(text: String): List<Inline> {
        val former = Regex(
            """\*\*\*(.+?)\*\*\*|\*\*(.+?)\*\*|__(.+?)__""" +
                """|(?<![\w*])\*(?!\s)(.+?)(?<!\s)\*(?!\w)|(?<!\w)_(?!\s)(.+?)(?<!\s)_(?!\w)""" +
                """|~~(.+?)~~|`([^`]+)`|\[([^\]]+)]\(([^)\s]+)\)""" +
                """|((?i:https?)://[^\s<>()]+[^\s<>().,;:!?'"»])|\[\[([^\[\]|]+)(?:\|[^\[\]]*)?]]""",
        )
        val out = ArrayList<Inline>()
        var pos = 0
        for (m in former.findAll(text)) {
            if (m.range.first > pos) out += Inline.Plain(text.substring(pos, m.range.first))
            val g = m.groupValues
            out += when {
                g[1].isNotEmpty() -> Inline.BoldItalic(g[1])
                g[2].isNotEmpty() -> Inline.Bold(g[2])
                g[3].isNotEmpty() -> Inline.Bold(g[3])
                g[4].isNotEmpty() -> Inline.Italic(g[4])
                g[5].isNotEmpty() -> Inline.Italic(g[5])
                g[6].isNotEmpty() -> Inline.Strike(g[6])
                g[7].isNotEmpty() -> Inline.Code(g[7])
                g[8].isNotEmpty() -> Markdown.safeUrl(g[9])?.let { Inline.Link(g[8], it) } ?: Inline.Plain(m.value)
                g[10].isNotEmpty() -> Inline.Link(g[10], g[10])
                else -> Inline.Mention(Markdown.mentionName(g[11]))
            }
            pos = m.range.last + 1
        }
        if (pos < text.length) out += Inline.Plain(text.substring(pos))
        return out
    }

    @Test
    fun `ссылки, люди и выделение — как в прежнем общем выражении`() {
        val cases = listOf(
            "[сайт](https://ya.ru)", "[[Аня]]", "[[Аня]](https://ya.ru)", "[[Аня|А.]]", "[[Люди/Аня#Заметки]](x)", "[a](b)[c](d)",
            "*a [b](c) d*", "`[a](b)`", "**[a](b)**", "[*a*](b)", "[a [b](c) d](e)", "[](b)", "[a]()", "[a](b c)", "[a](b\n)",
            " [a](b)", "x[a](b)", "[a](javascript:x)", "[файл](C:\\Docs\\a.pdf)", "[a](https://x/(y))", "[a](b)c](d)",
            "см. [сайт](https://ya.ru) и https://x.org/a.", "[[a]]](b)", "[a](b]]", "~~[a](b)~~", "__[a](b)__", "_[a](b)_",
            "[[a]](b)", "[a]](b)", "[a](b)[[a]]", "[[[a]]](b)", "[a\t](b)", "[a](b\t)", "[a](b\r\n)",
        )
        for (text in cases) assertEquals(text, formerInline(text), Markdown.inline(text))
    }

    @Test
    fun `разбор строки тот же, что у прежнего выражения, на случайных скобках и звёздочках`() {
        val r = kotlin.random.Random(7)
        val tokens = listOf("[", "]", "(", ")", "a", " ", "*", "**", "***", "_", "__", "~", "`", "|", "1", "а", "\t", "\n", "https://x.y", "h", "[[", "]]")
        repeat(30_000) {
            val text = buildString { repeat(r.nextInt(0, 16)) { append(tokens[r.nextInt(tokens.size)]) } }
            assertEquals(text, formerInline(text), Markdown.inline(text))
        }
    }

    @Test
    fun `строка из сотен тысяч скобок и звёздочек разбирается, а не зависает`() {
        // Прежнее выражение на 50 000 «[» работало 15 секунд: от каждой скобки оно искало «]» до конца строки.
        val brackets = "[".repeat(200_000)
        assertEquals(listOf(Inline.Plain(brackets)), Markdown.inline(brackets))
        val opened = "[".repeat(100_000) + "[сайт](https://ya.ru)"
        assertEquals("https://ya.ru", Markdown.inline(opened).single().let { (it as Inline.Link).url })
        // Незакрытый курсив: у закрывающего «*» есть условия, и каждый открывающий искал его до конца строки.
        val stars = " *a".repeat(200_000)
        assertEquals(listOf(Inline.Plain(stars)), Markdown.inline(stars))
        // Пара находится и у открывающего, перед которым другие остались без пары.
        assertEquals(listOf(Inline.Plain(" "), Inline.Italic("a *a b"), Inline.Plain(" c*")), Markdown.inline(" *a *a b* c*"))
        assertEquals(listOf(Block.Paragraph(listOf(Inline.Plain(brackets)))), Markdown.parse(brackets))
    }
}
