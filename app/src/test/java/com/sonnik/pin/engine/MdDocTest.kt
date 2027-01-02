package com.sonnik.pin.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MdDocTest {
    private val zone = ZoneId.of("Europe/Moscow")

    @Test
    fun canonicalTimesKeepIsoPrecisionAndDateFallback() {
        for (iso in listOf("0000-01-01T00:00:00Z", "1969-12-31T23:59:59Z", "2024-02-29T05:06:07Z",
            "2024-02-29T05:06:07.683Z", "2024-02-29T05:06:07-02:30", "9999-12-31T23:59:59Z")) {
            assertEquals(java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli(), MdDoc.parseInstant(iso, zone))
        }
        assertNull(MdDoc.parseInstant("2023-02-29T06:00:00Z", zone))
        assertNull(MdDoc.parseInstant("20a6-10-10T00:00:00Z", zone))
        val local = LocalDate.of(2026, 10, 10)
        assertEquals(local.atStartOfDay(zone).toInstant().toEpochMilli(), MdDoc.parseInstant("2026-10-10T25:00:00Z", zone))
        assertEquals(local.toEpochDay(), MdDoc.parse("---\nday: 2026-10-10T12:00Z\n---\n").day("day"))
    }

    @Test
    fun simpleScalarsKeepYamlQuotingAndIndentedListSyntax() {
        val tags = listOf("0123", "12.000", "Задача 12", "1: вещь", "False", "название #1", "abcde-", " a,b", "yes", "1.2.3.4")
        val doc = MdDoc(linkedMapOf("tags" to tags), "")
        assertTrue(doc.render().contains("""[0123, "12.000", Задача 12, "1: вещь", "False", "название #1", abcde-, " a,b", "yes", "1.2.3.4"]"""))
        assertEquals(tags, MdDoc.parse(doc.render()).list("tags"))
        val source = "\uFEFF---\r\nitems:\r\n- плоский\r\n  - с отступом\r\n---\r\n"
        assertEquals(listOf("плоский", "с отступом"), MdDoc.parse(source).list("items"))
    }

    @Test
    fun `запись и чтение туда и обратно`() {
        val doc = MdDoc(
            linkedMapOf(
                "id" to "6f1c",
                "type" to "one_time",
                "title" to "Купить: хлеб, \"бородинский\"",
                "due" to "2026-11-05",
                "time" to "18:30",
                "tags" to listOf("дом", "магазин"),
                "rollovers" to 2,
                "flag" to "true",
            ),
            "Тело\n\n- [ ] пункт\n",
        )
        val text = doc.render()
        assertTrue(text.contains("due: 2026-11-05\n"))
        assertTrue(text.contains("time: \"18:30\"\n"))
        assertTrue(text.contains("tags: [дом, магазин]\n"))
        val back = MdDoc.parse(text)
        assertEquals("Купить: хлеб, \"бородинский\"", back.string("title"))
        assertEquals(LocalDate.of(2026, 11, 5).toEpochDay(), back.day("due"))
        assertEquals("18:30", back.string("time"))
        assertEquals(listOf("дом", "магазин"), back.list("tags"))
        assertEquals(2, back.int("rollovers"))
        assertEquals("true", back.string("flag"))
        assertEquals("Тело\n\n- [ ] пункт\n", back.body)
    }

    @Test
    fun `ручная правка, списки через дефис, комментарии и CRLF`() {
        val text = "---\r\nid: abc\r\ntitle: 'Ман''ка'\r\ntags:\r\n  - дом\r\n  - \"сад\"\r\nempty:\r\npriority: high # важно\r\n---\r\n# Заголовок\r\n"
        val doc = MdDoc.parse(text)
        assertEquals("abc", doc.string("id"))
        assertEquals("Ман'ка", doc.string("title"))
        assertEquals(listOf("дом", "сад"), doc.list("tags"))
        assertNull(doc.string("empty"))
        assertEquals("high", doc.string("priority"))
        assertEquals("# Заголовок\n", doc.body)
    }

    @Test
    fun `рукописный YAML — как его пишут люди и другие инструменты`() {
        // Прежде такие поля читались пустыми или искажёнными, а следующим экспортом Pin записывал уже искажённое.
        val doc = MdDoc.parse(
            "--- \nid: x\ntitle: \"Купить\" # комментарий\ntags:\n- дом\n- сад # это комментарий\nkitchen: [дом, сад] # летом\n" +
                "person: [[Аня]]\npeople: [[[Борис]], [[Аня]]]\ncompleted_body: |-\n  - [x] первый\n  - [ ] второй\n" +
                "note: >-\n  Внимание: важно\nsubject: Очень длинный\n  заголовок\n---\nтекст\n",
        )
        assertEquals("x", doc.string("id")) // разделитель с пробелом в конце — тоже шапка
        assertEquals("Купить", doc.string("title")) // комментарий после закрывающей кавычки
        assertEquals(listOf("дом", "сад"), doc.list("tags")) // элементы без отступа, комментарий у элемента
        assertEquals(listOf("дом", "сад"), doc.list("kitchen")) // комментарий после поток-списка
        assertEquals("[[Аня]]", doc.string("person")) // одиночная ссылка — не список «[Имя]»
        assertEquals(listOf("[[Борис]]", "[[Аня]]"), doc.list("people"))
        assertEquals("- [x] первый\n- [ ] второй", doc.string("completed_body")) // блок «|-»
        assertEquals("Внимание: важно", doc.string("note")) // блок «>-»
        assertEquals("Очень длинный заголовок", doc.string("subject")) // продолжение на строке с отступом
        assertEquals("текст\n", doc.body)
    }

    @Test
    fun `кавычка или апостроф в элементе списка не склеивает соседние`() {
        // «запись → чтение» самого Pin: теги 3" и дом писались как [3", дом] и читались одним тегом.
        for (tags in listOf(listOf("3\"", "дом"), listOf("don't", "дом"), listOf("о'к", "дача"), listOf("a,b", "c]d"))) {
            val text = MdDoc(linkedMapOf("id" to "q", "tags" to tags), "").render()
            assertEquals(tags, MdDoc.parse(text).list("tags"))
        }
        assertEquals(listOf("3\"", "дом"), MdDoc.parse("---\nid: q\ntags: [3\", дом]\n---\n").list("tags"))
        assertEquals(listOf("don't", "дом"), MdDoc.parse("---\nid: q\ntags: [don't, дом]\n---\n").list("tags"))
    }

    @Test
    fun `скобка внутри элемента списка не ломает список`() {
        // Фуззинг: из 5 000 записей 151 возвращалась из файла с тегами «[monthly,last,…]» одним значением.
        val tags = listOf("monthly", "last", "ы[[", "’ц4ymxэ", "5l]д}")
        val text = MdDoc(linkedMapOf("id" to "q", "tags" to tags), "").render()
        assertTrue("в файле: $text", text.contains("tags: [monthly, last, \"ы[[\", ’ц4ymxэ, \"5l]д}\"]\n"))
        assertEquals(tags, MdDoc.parse(text).list("tags"))
        // Так писали руки и старые версии: элемент со скобкой — без кавычек.
        assertEquals(listOf("a[b"), MdDoc.parse("---\nid: q\ntags: [a[b]\n---\n").list("tags"))
        assertEquals(tags, MdDoc.parse("---\nid: q\ntags: [monthly,last,ы[[, ’ц4ymxэ, \"5l]д}\"] # комментарий\n---\n").list("tags"))
        // Ссылка на человека одним значением — не список.
        assertEquals("[[Имя]]", MdDoc.parse("---\nid: q\nperson: [[Имя]]\n---\n").string("person"))
        assertEquals(listOf("[[Борис]]", "[[Аня]]"), MdDoc.parse("---\nid: q\npeople: [\"[[Борис]]\", \"[[Аня]]\"]\n---\n").list("people"))
        // Управляющий знак, непарный суррогат и разделитель строк перед «#» (фуззинг): без кавычек «#» читался комментарием.
        val odd = listOf("\u0001ъ", "д\udc00\u2029#", "ш7z0шweekly", "sun")
        val rendered = MdDoc(linkedMapOf("id" to "q", "tags" to odd), "").render()
        assertTrue("в файле: $rendered", rendered.contains("tags: [\"\u0001ъ\", \"д\udc00\u2029#\", ш7z0шweekly, sun]\n"))
        assertEquals(odd, MdDoc.parse(rendered).list("tags"))
    }

    @Test
    fun `одиночный CR в описании не склеивает строки`() {
        // Концы строк CRLF становятся LF, последний перевод строки убирается (как читает MdFiles); одиночный CR в середине
        // описания остаётся собой — строки не склеиваются.
        for (body in listOf("a\rb", "\r", "a\r\nb\rc\n", "строка\r\n")) {
            val back = MdDoc.parse(MdDoc(linkedMapOf("id" to "q"), body).render()).body.trimEnd('\n')
            val expected = (body + if (body.endsWith("\n")) "" else "\n").replace("\r\n", "\n").trimEnd('\n')
            assertEquals(expected, back)
        }
        assertEquals("a\rb", MdDoc.parse(MdDoc(linkedMapOf("id" to "q"), "a\rb").render()).body.trimEnd('\n'))
    }

    @Test
    fun `файл без шапки и даты`() {
        assertEquals("просто текст", MdDoc.parse("просто текст").body)
        assertTrue(MdDoc.parse("просто текст").fields.isEmpty())
        val at = LocalDateTime.of(2026, 11, 5, 8, 12, 44).atZone(zone).toInstant().toEpochMilli()
        // Момент пишется в UTC на любом устройстве: одинаковые данные — одинаковые байты в любом поясе.
        assertEquals("2026-11-05T05:12:44Z", MdDoc.formatInstant(at))
        assertEquals(at, MdDoc.parseInstant("2026-11-05T08:12:44+03:00", zone))
        assertEquals(at, MdDoc.parseInstant("2026-11-05T05:12:44Z", zone))
        assertEquals(at, MdDoc.parseInstant("2026-11-05T08:12:44", zone))
        assertEquals("Отчёт за 05 11", MdDoc.fileName("Отчёт: за 05/11"))
        assertEquals("без названия", MdDoc.fileName("  ...  "))
        // «#», «^», «[», «]» ломают ссылки Obsidian («[[Заказ #1234]]» — ссылка на заголовок): на их месте пробел.
        assertEquals("Заказ 1234", MdDoc.fileName("Заказ #1234"))
        assertEquals("Анна 1", MdDoc.fileName("Анна #1"))
        assertEquals("x 2", MdDoc.fileName("x^2"))
        assertEquals("a 1 b", MdDoc.fileName("a[1]b"))
        assertEquals("Ссылка", MdDoc.fileName("[[Ссылка]]"))
        assertEquals("C", MdDoc.fileName("C#"))
        // Имя устройства Windows — как у вложений ([Attachments.safeName]).
        assertEquals("CON_", MdDoc.fileName("CON"))
        assertEquals("nul_", MdDoc.fileName("nul"))
        assertEquals("Обычное имя", MdDoc.fileName("Обычное имя"))
    }

    @Test
    fun journalWithLegacyColumnsAndOffset() {
        val table = "| id | event | day | at | custom | occurrence |\r\n" +
            "| --- | --- | --- | --- | --- | --- |\r\n" +
            "| a | done | 2024-02-29 | 2024-02-29T01:02:03.456+03:00 | текст | 2024-02-27 |\r\n" +
            "| a | done | 2024-02-30 |  | | |\r\n| b | failed | 2024-02-29 | | | |"
        val rows = JournalTable.parse(table, zone)
        assertEquals(listOf("a", "b"), rows.map { it.entryId })
        assertEquals(java.time.Instant.parse("2024-02-28T22:02:03.456Z").toEpochMilli(), rows[0].at)
        assertEquals(LocalDate.parse("2024-02-27").toEpochDay(), rows[0].occurrence)
        assertEquals(LocalDate.parse("2024-02-29").atStartOfDay(zone).toInstant().toEpochMilli(), rows[1].at)
        assertNull(rows[1].occurrence)
        assertEquals("1969-12-31T23:59:59Z", MdDoc.formatInstant(-1))
    }

    @Test
    fun `журнал месяца`() {
        val day = LocalDate.of(2026, 11, 3).toEpochDay()
        val rows = listOf(
            JournalTable.Row(day, "ROLLED", "id-1", 1_000_000L, "ONE_TIME", 1, 1, false, day),
            JournalTable.Row(day + 2, "DONE", "id-1", 2_000_000L, "RECURRING", 2, 2, true, day, 2, 3),
        )
        val text = JournalTable.render("2026-11", rows, zone)
        assertTrue(text.contains("| day | event | id | at | kind | priority | rollovers | on_time | occurrence | items_done | items_total |"))
        assertTrue(text.contains("| true | 2026-11-03 | 2 | 3 |"))
        assertEquals(rows, JournalTable.parse(text, zone))
        // Столбцы в другом порядке и мусорные строки; старого файла без пунктов — null.
        val manual = "| id | event | day |\n|---|---|---|\n| x | done | 2026-11-01 |\n| | | |\n"
        val parsed = JournalTable.parse(manual, zone).single()
        assertEquals("DONE", parsed.event)
        assertEquals(LocalDate.of(2026, 11, 1).toEpochDay(), parsed.day)
        assertNull(parsed.itemsDone)
        assertNull(parsed.itemsTotal)
    }

    @Test fun utcSecondsAcrossEpochAndLargeYears() {
        val random = kotlin.random.Random(42)
        val limits = listOf(Long.MIN_VALUE, Long.MAX_VALUE, -86400001, -1001, -999, -1, 0, 1, 1000, 86399999)
        for (ms in limits + List(500) { random.nextLong() }) {
            val expected = java.time.Instant.ofEpochSecond(Math.floorDiv(ms, 1000L)).toString()
            assertEquals(expected, MdDoc.formatInstant(ms))
        }
    }

    @Test fun journalShortRowsDoNotInheritCells() {
        val rows = JournalTable.parse("""| id | event | day | kind | priority | rollovers | on_time | occurrence | items_done |
            | a | DONE | 2024-02-29 | gift | 2 | 4 | true | 2024-02-28 | 4 |
            | b | DoNe | 2024-03-01 |
            | c | MISSED | 2024-03-02 | plan | | 1 | |
        """, java.time.ZoneOffset.UTC)
        assertEquals(3, rows.size)
        assertEquals("ONE_TIME", rows[1].kind)
        assertEquals(0, rows[1].rollovers)
        assertEquals(false, rows[1].onTime)
        assertNull(rows[1].occurrence)
        assertNull(rows[1].itemsDone)
        assertEquals("PLAN", rows[2].kind)
    }
}
