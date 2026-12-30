package com.sonnik.pin.engine

import com.sonnik.pin.engine.Markdown.Block
import com.sonnik.pin.engine.Markdown.Inline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownTest {
    /** 16 декабря 2026, 06:30 UTC — момент отметки подпункта и как он записан в строке. */
    private val at = java.time.OffsetDateTime.parse("2026-12-16T06:30:00Z").toInstant().toEpochMilli()
    private val mark = " ✅ 2026-12-16T06:30:00Z"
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

    @Test
    fun `момент отметки в конце строки пункта — не текст пункта`() {
        val text = "- [x] Молоко$mark\n- [x] Хлеб [[Аня]]$mark\n- [ ] Сыр$mark\n- [x] Только дата ✅ 2026-12-16\n- [x] Не момент ✅ 2026-12-16T25:99:00Z"
        val items = Markdown.parse(text).filterIsInstance<Block.Task>()
        assertEquals(Block.Task(0, true, listOf(Inline.Plain("Молоко")), 0, null, at), items[0])
        assertEquals(Block.Task(0, true, listOf(Inline.Plain("Хлеб "), Inline.Mention("Аня")), 1, null, at), items[1])
        // Снятая галочка с оставшейся меткой: метка не показывается, момента нет.
        assertEquals(Block.Task(0, false, listOf(Inline.Plain("Сыр")), 2), items[2])
        // Только дата или непонятное — не момент: остаётся текстом пункта.
        assertEquals(listOf(Inline.Plain("Только дата ✅ 2026-12-16")), items[3].inlines)
        assertNull(items[3].doneAt)
        assertEquals(listOf(Inline.Plain("Не момент ✅ 2026-12-16T25:99:00Z")), items[4].inlines)
        assertEquals(4 to 5, Markdown.checklist(text))
        // Со смещением пояса — тот же момент; нумерованный пункт — тот же чекбокс.
        val offset = Markdown.parse("1. [x] Сделано ✅ 2026-12-16T09:30:00+03:00").single() as Block.Task
        assertEquals(at, offset.doneAt)
        assertEquals("1.", offset.number)
        assertEquals("Сделано", offset.inlines.single().text)
    }

    @Test
    fun `снятая галочка теряет момент отметки, новый повтор — без моментов`() {
        val text = "- [x] Молоко$mark\r\n  * [X] Хлеб [[Аня]]$mark\r\n- [ ] Сыр"
        assertEquals("- [ ] Молоко\r\n  * [X] Хлеб [[Аня]]$mark\r\n- [ ] Сыр", Markdown.toggleTask(text, 0))
        // Сняли галочку у порученного пункта: момент ушёл, человек при пункте остался.
        assertEquals("- [x] Молоко$mark\r\n  * [ ] Хлеб [[Аня]]\r\n- [ ] Сыр", Markdown.toggleTask(text, 1))
        assertEquals("- [ ] Молоко\r\n  * [ ] Хлеб [[Аня]]\r\n- [ ] Сыр", Markdown.resetChecklist(text))
        // Не отмеченная строка с устаревшей меткой — тоже чистится; без меток — тот же текст.
        assertEquals("- [ ] Молоко", Markdown.resetChecklist("- [ ] Молоко$mark"))
        val clean = "- [ ] Молоко\n- [ ] Сыр"
        assertTrue(Markdown.resetChecklist(clean) === clean)
    }

    @Test
    fun `момент получает строка, отмеченная этой правкой, — и только она`() {
        val old = "- [ ] Молоко\n- [x] Хлеб\n- [ ] Сыр [[Аня]]\nТекст"
        val next = "- [x] Молоко\n- [x] Хлеб\n- [X] Сыр [[Аня]]\nТекст"
        // «Хлеб» был отмечен прежде (старой версией) — остаётся без момента.
        assertEquals("- [x] Молоко$mark\n- [x] Хлеб\n- [X] Сыр [[Аня]]$mark\nТекст", Markdown.stampChecks(old, next, at))
        // Нечего менять — та же строка, а не копия.
        assertTrue(Markdown.stampChecks(old, old, at) === old)
        val text = old.replace("Текст", "Иное")
        assertTrue(Markdown.stampChecks(old, text, at) === text)
        // Свой момент у строки уже есть — не перезаписывается.
        val kept = "- [x] Молоко ✅ 2026-12-15T10:00:00Z\n- [x] Хлеб\n- [ ] Сыр [[Аня]]\nТекст"
        assertTrue(Markdown.stampChecks(old, kept, at) === kept)
        // Выше добавили пункт: тот же номер строки — уже другой пункт, момента не ставит.
        val shifted = "- [ ] Новый\n- [x] Молоко\n- [x] Хлеб\n- [ ] Сыр [[Аня]]\nТекст"
        assertEquals(shifted, Markdown.stampChecks(old, shifted, at))
        // Отметили и тут же переименовали — уже не тот же текст: без момента.
        assertEquals("- [x] Молоко свежее", Markdown.stampChecks("- [ ] Молоко", "- [x] Молоко свежее", at))
        // Не отмеченная строка с устаревшей меткой — метка снимается.
        assertEquals("- [ ] Молоко", Markdown.stampChecks("- [x] Молоко$mark", "- [ ] Молоко$mark", at))
        // Пример в блоке кода — не пункт.
        val code = "```\n- [x] Молоко\n```"
        assertTrue(Markdown.stampChecks("```\n- [ ] Молоко\n```", code, at) === code)
    }

    @Test
    fun `человек в строке пункта — перед моментом отметки`() {
        assertEquals("- [x] Позвонить [[Аня]]$mark", Markdown.setMention("- [x] Позвонить$mark", 0, "Аня"))
        assertEquals("- [x] Позвонить$mark", Markdown.setMention("- [x] Позвонить [[Борис]]$mark", 0, null))
        assertEquals("- [x] Позвонить [[Аня]]$mark", Markdown.setMention("- [x] Позвонить [[Борис]]$mark", 0, "Аня"))
        assertEquals("- [x] Позвонить [[Борис]] и [[Вика]] [[Аня]]$mark", Markdown.setMention("- [x] Позвонить [[Борис]] и [[Вика]]$mark", 0, "Аня"))
        // Курсор — сразу после имени, перед моментом.
        assertEquals("- [x] Было [[Аня]]$mark" to 18, Markdown.insertMention("- [x] Было$mark", 3, "Аня"))
        assertEquals("- [x] Было [[Аня]]$mark" to 18, Markdown.insertMention("- [x] Было$mark", 99, "Аня"))
    }

    @Test
    fun `описание без моментов отметки — для календаря`() {
        assertEquals("- [x] Молоко\n- [ ] Сыр\nТекст ✅", Markdown.withoutDoneMarks("- [x] Молоко$mark\n- [ ] Сыр$mark\nТекст ✅"))
        val clean = "- [x] Молоко\nТекст"
        assertTrue(Markdown.withoutDoneMarks(clean) === clean)
    }

    /** Все случаи прежней сверки с общим выражением — теперь с явным ожиданием; изменившиеся правила — в следующих проверках. */
    @Test
    fun `ссылки, люди и выделение — явные случаи`() {
        fun link(text: String, url: String) = listOf(Inline.Link(text, url))
        fun plain(text: String) = listOf(Inline.Plain(text))
        // Адрес без схемы, который не файл и не сайт, safeUrl не открывает — поэтому почти везде адрес с «https://».
        val cases = listOf(
            "[сайт](https://ya.ru)" to link("сайт", "https://ya.ru"),
            "[[Аня]]" to listOf(Inline.Mention("Аня")),
            // Упоминание — не текст ссылки: за ним идёт обычный текст.
            "[[Аня]](https://ya.ru)" to listOf(Inline.Mention("Аня"), Inline.Plain("("), Inline.Link("https://ya.ru", "https://ya.ru"), Inline.Plain(")")),
            "[[Аня|А.]]" to listOf(Inline.Mention("Аня")),
            "[[Люди/Аня#Заметки]](x)" to listOf(Inline.Mention("Аня"), Inline.Plain("(x)")),
            "[a](https://b)[c](https://d)" to listOf(Inline.Link("a", "https://b"), Inline.Link("c", "https://d")),
            // Кусок, начавшийся раньше, накрывает начало найденного позже.
            "*a [b](https://c) d*" to listOf(Inline.Italic("a [b](https://c) d")),
            "`[a](https://b)`" to listOf(Inline.Code("[a](https://b)")),
            "**[a](https://b)**" to listOf(Inline.Bold("[a](https://b)")),
            "[*a*](https://b)" to listOf(Inline.Link("*a*", "https://b")),
            "[a [b](https://c) d](https://e)" to listOf(Inline.Link("a [b", "https://c"), Inline.Plain(" d](https://e)")),
            "[](https://b)" to plain("[](https://b)"),
            "[a]()" to plain("[a]()"),
            "[a](b c)" to plain("[a](b c)"),
            "[a](b\n)" to plain("[a](b\n)"),
            " [a](https://b)" to listOf(Inline.Plain(" "), Inline.Link("a", "https://b")),
            "x[a](https://b)" to listOf(Inline.Plain("x"), Inline.Link("a", "https://b")),
            "[a](javascript:x)" to plain("[a](javascript:x)"),
            "[файл](C:\\Docs\\a.pdf)" to link("файл", "C:\\Docs\\a.pdf"),
            "[a](https://x/(y))" to link("a", "https://x/(y)"),
            "[a](https://b)c](https://d)" to listOf(Inline.Link("a", "https://b"), Inline.Plain("c](https://d)")),
            "см. [сайт](https://ya.ru) и https://x.org/a." to listOf(
                Inline.Plain("см. "), Inline.Link("сайт", "https://ya.ru"), Inline.Plain(" и "),
                Inline.Link("https://x.org/a", "https://x.org/a"), Inline.Plain("."),
            ),
            "[[a]]](b)" to listOf(Inline.Mention("a"), Inline.Plain("](b)")),
            "[a](b]]" to plain("[a](b]]"),
            "~~[a](https://b)~~" to listOf(Inline.Strike("[a](https://b)")),
            "__[a](https://b)__" to listOf(Inline.Bold("[a](https://b)")),
            "_[a](https://b)_" to listOf(Inline.Italic("[a](https://b)")),
            "[[a]](b)" to listOf(Inline.Mention("a"), Inline.Plain("(b)")),
            "[a]](b)" to plain("[a]](b)"),
            "[a](https://b)[[a]]" to listOf(Inline.Link("a", "https://b"), Inline.Mention("a")),
            "[[[a]]](b)" to listOf(Inline.Plain("["), Inline.Mention("a"), Inline.Plain("](b)")),
            "[a\t](https://b)" to link("a\t", "https://b"),
            "[a](b\t)" to plain("[a](b\t)"),
            "[a](b\r\n)" to plain("[a](b\r\n)"),
            // Адрес без схемы, не файл и не сайт, — текст, нажимать нечего.
            "[a](b)" to plain("[a](b)"),
        )
        for ((text, expected) in cases) assertEquals(text, expected, Markdown.inline(text))
    }

    /**
     * Сверки с прежним выражением больше нет: оно закрепляло правила, которые изменились (границы «__», Юникод в курсиве,
     * скобки в адресе). Те же 30 000 случайных строк — без исключений, куски идут по тексту.
     */
    @Test
    fun `случайные скобки и звёздочки разбираются без исключений, куски идут по тексту`() {
        val r = kotlin.random.Random(7)
        val tokens = listOf("[", "]", "(", ")", "a", " ", "*", "**", "***", "_", "__", "~", "`", "|", "1", "а", "\t", "\n", "https://x.y", "h", "[[", "]]")
        repeat(30_000) {
            val text = buildString { repeat(r.nextInt(0, 16)) { append(tokens[r.nextInt(tokens.size)]) } }
            val inlines = Markdown.inline(text)
            // Каждый кусок — часть исходной строки не раньше конца предыдущего; пустым бывает только упоминание без имени («[[ ]]»).
            var from = 0
            for (piece in inlines) {
                assertTrue("$text → $inlines", piece is Inline.Plain || piece is Inline.Mention || piece.text.isNotEmpty())
                val at = text.indexOf(piece.text, from)
                assertTrue("$text → $inlines", at >= 0)
                from = at + piece.text.length
            }
        }
    }

    @Test
    fun `жирный «__текст__» — только по границам слова`() {
        fun plain(text: String) = assertEquals(text, listOf(Inline.Plain(text)), Markdown.inline(text))
        plain("foo__bar__baz")
        plain("слово__жирный__слово")
        // Перед открывающим и после закрывающего — не буква и не цифра любого алфавита.
        plain("5__a__b")
        plain("__a__5")
        plain("__init__x")
        plain("__жирный__слово")
        assertEquals(listOf(Inline.Bold("init")), Markdown.inline("__init__"))
        assertEquals(listOf(Inline.Bold("жирный")), Markdown.inline("__жирный__"))
        assertEquals(listOf(Inline.Plain("("), Inline.Bold("init"), Inline.Plain(")")), Markdown.inline("(__init__)"))
        assertEquals(listOf(Inline.Plain("x "), Inline.Bold("жирный"), Inline.Plain(" y")), Markdown.inline("x __жирный__ y"))
        // Закрывающий — первый подходящий: за «__», перед которым буква, жирный идёт дальше.
        assertEquals(listOf(Inline.Bold("a__1 b")), Markdown.inline("__a__1 b__"))
        // Через конец строки не переносится; у «**» правила границ нет, как и прежде.
        plain("__a\nb__")
        assertEquals(listOf(Inline.Bold("a"), Inline.Plain("b")), Markdown.inline("**a**b"))
    }

    @Test
    fun `границы курсива — по Юникоду`() {
        fun plain(text: String) = assertEquals(text, listOf(Inline.Plain(text)), Markdown.inline(text))
        plain("слово*курсив*слово")
        plain("word*italic*word")
        plain("слово_курсив_слово")
        plain("日本語_курсив_日本語")
        plain("5*ц*")
        plain("*ц*5")
        assertEquals(listOf(Inline.Italic("курсив")), Markdown.inline("*курсив*"))
        assertEquals(listOf(Inline.Italic("курсив")), Markdown.inline("_курсив_"))
        assertEquals(listOf(Inline.Plain("слово "), Inline.Italic("курсив"), Inline.Plain(" слово")), Markdown.inline("слово *курсив* слово"))
        assertEquals(listOf(Inline.Italic("日")), Markdown.inline("*日*"))
    }

    @Test
    fun `скобки в адресе ссылки считаются парами`() {
        fun link(text: String, url: String) = listOf(Inline.Link(text, url))
        fun plain(text: String) = listOf(Inline.Plain(text))
        val cases = listOf(
            "[a](https://x/(y))" to link("a", "https://x/(y)"),
            // Непарная «)» по-прежнему заканчивает адрес.
            "[a](https://x/y) текст" to listOf(Inline.Link("a", "https://x/y"), Inline.Plain(" текст")),
            "[a](https://x/a(b)c)" to link("a", "https://x/a(b)c"),
            "[a](https://x/((y))z)" to link("a", "https://x/((y))z"),
            "[a](https://x/(b))" to link("a", "https://x/(b)"),
            "[a](https://b)(c)" to listOf(Inline.Link("a", "https://b"), Inline.Plain("(c)")),
            // Непарная «(» — не адрес.
            "[a]((b)" to plain("[a]((b)"),
            // В угловых скобках скобки адреса не считаются, сами скобки в адрес не входят.
            "[a](<https://x/(y)>)" to link("a", "https://x/(y)"),
            "[a](<https://x>)" to link("a", "https://x"),
            "[a](<>)" to plain("[a](<>)"),
            "[a](<b c>)" to plain("[a](<b c>)"),
            "[a](<b> c)" to plain("[a](<b> c)"),
            "[a](<x>y)" to plain("[a](<x>y)"),
            "[a](<javascript:x>)" to plain("[a](<javascript:x>)"),
            // Схема по-прежнему проверяется safeUrl.
            "[s](javascript:a(b))" to plain("[s](javascript:a(b))"),
            "[a](https://x) [b](https://y(z))" to listOf(Inline.Link("a", "https://x"), Inline.Plain(" "), Inline.Link("b", "https://y(z)")),
            // Первая ссылка не сложилась — вторая в том же слове читается правильно.
            "[a](x(y)[b](https://z)" to listOf(Inline.Plain("[a](x(y)"), Inline.Link("b", "https://z")),
        )
        for ((text, expected) in cases) assertEquals(text, expected, Markdown.inline(text))
    }

    @Test
    fun `нумерованный пункт с галочкой — тот же чекбокс, что маркированный`() {
        val text = "1. [ ] задача\n2. [x] сделано\n  3) [X] вложенный\n- [/] не галочка\n- [!] тоже\n1. [/] пункт"
        val blocks = Markdown.parse(text)
        assertEquals(Block.Task(0, false, listOf(Inline.Plain("задача")), 0, "1."), blocks[0])
        assertEquals(Block.Task(0, true, listOf(Inline.Plain("сделано")), 1, "2."), blocks[1])
        assertEquals(Block.Task(1, true, listOf(Inline.Plain("вложенный")), 2, "3)"), blocks[2])
        // «[/]» и «[!]» — не галочки Pin: обычные пункты.
        assertEquals(Block.Item(0, "•", listOf(Inline.Plain("[/] не галочка"))), blocks[3])
        assertEquals(Block.Item(0, "•", listOf(Inline.Plain("[!] тоже"))), blocks[4])
        assertEquals(Block.Item(0, "1.", listOf(Inline.Plain("[/] пункт"))), blocks[5])
        assertEquals(2 to 3, Markdown.checklist(text))
        // Переключается; номер, отступ и текст пункта не меняются.
        val once = Markdown.toggleTask(text, 0)
        assertEquals("1. [x] задача\n2. [x] сделано\n  3) [X] вложенный\n- [/] не галочка\n- [!] тоже\n1. [/] пункт", once)
        assertEquals("1. [x] задача\n2. [ ] сделано\n  3) [X] вложенный\n- [/] не галочка\n- [!] тоже\n1. [/] пункт", Markdown.toggleTask(once, 1))
        assertTrue(Markdown.toggleTask(text, 3) === text)
        assertTrue(Markdown.toggleTask(text, 4) === text)
        assertTrue(Markdown.toggleTask(text, 5) === text)
        assertEquals(3 to 3, Markdown.checklist(once))
        // Новый повтор снимает галочки.
        assertEquals("1. [ ] задача\n2. [ ] сделано\n  3) [ ] вложенный\n- [/] не галочка\n- [!] тоже\n1. [/] пункт", Markdown.resetChecklist(text))
        // Пример в блоке кода — не пункт.
        val code = "```\n1. [x] пример\n```\n2. [ ] настоящее"
        assertEquals(0 to 1, Markdown.checklist(code))
        assertTrue(Markdown.resetChecklist(code) === code)
        // Упоминание ставится и снимается, номер на месте; пункт без галочки им не становится.
        assertEquals("1. [ ] задача [[Аня]]", Markdown.setMention("1. [ ] задача", 0, "Аня"))
        assertEquals("1. [x] задача", Markdown.setMention("1. [x] задача [[Аня]]", 0, null))
        val noCheck = "1. [/] пункт"
        assertTrue(Markdown.setMention(noCheck, 0, "Аня") === noCheck)
        assertEquals("2. [ ] Позвонить [[Аня]]" to 24, Markdown.insertMention("2. Позвонить", 0, "Аня"))
        assertEquals("2. [x] Было [[Аня]]" to 19, Markdown.insertMention("2. [x] Было", 99, "Аня"))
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
        // Жирный «__» с границами слова: открывающие без подходящей пары — каждый не ищет закрывающий до конца строки.
        val bold = "x __a".repeat(40_000)
        assertEquals(listOf(Inline.Plain(bold)), Markdown.inline(bold))
        // Ссылки со скобками: пары в слове считаются один раз, а не заново от каждой «[».
        val parens = "[a](x(y)".repeat(25_000)
        assertEquals(listOf(Inline.Plain(parens)), Markdown.inline(parens))
        val closed = "[a](x(y)".repeat(25_000) + "[b](https://z)"
        assertEquals("https://z", Markdown.inline(closed).last().let { (it as Inline.Link).url })
    }

    @Test
    fun `текст подпункта для комментария — без галочки, момента и разметки`() {
        val text = "- [x] собрать **логи**$mark\n- [ ] сводка [[Аня]]\n\nАбзац"
        assertEquals("собрать логи", Markdown.itemText(text, 0))
        assertEquals("сводка Аня", Markdown.itemText(text, 1))
        assertNull(Markdown.itemText(text, 2))
        assertNull(Markdown.itemText(text, 3))
    }

    @Test fun literalExamplesStayIntact() {
        val body = "~~~~\r\n~~~\r\n[[Аня]]\r\n~~~~\r\n"
        assertEquals(body + "[[Яна]]", Markdown.renameMention(body + "[[Аня]]", "Аня", "Яна"))
    }
    @Test fun changeOnlyLiveAssignments() {
        val body = "- [ ] Пример `[[Аня]]` и \\[[Аня]]"
        assertEquals(body, Markdown.setMention("$body [[people/anna|Аня]]", 0, null))
    }
    @Test fun doubleBacktickExample() {
        val body = "``[[Аня]]`` и "
        assertEquals(body + "[[Яна]]", Markdown.renameMention(body + "[[Аня]]", "Аня", "Яна"))
    }
}
