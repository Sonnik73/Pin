package com.sonnik.pin.desktop

import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.Printout
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskEdits
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.TaskComment
import java.awt.Color
import java.awt.Dimension
import java.awt.image.BufferedImage
import java.io.File
import java.time.LocalDate
import javax.print.PrintServiceLookup
import javax.print.attribute.HashPrintRequestAttributeSet
import javax.print.attribute.standard.Destination
import javax.swing.SwingUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Лист печати: что попадает в HTML и колонтитулы, и настоящая печать в PDF-файл — если на машине есть принтер, печатающий в PDF. */
class TaskPrinterTest {
    @Test fun notePreviewAndPrintHaveTheSamePages() {
        val note = com.sonnik.pin.data.NotePrint.from(
            com.sonnik.pin.data.NoteDraft("Имущество", (1..100).joinToString("\n") { "- [ ] Дрель $it — [[people/p|Ира]]" }),
            com.sonnik.pin.data.Documents(emptyList(), emptyList(), emptyList()))
        val pages = NotePrinter(note)
        assertEquals(3, pages.count)
        val format = java.awt.print.PageFormat()
        val image = BufferedImage(595, 842, BufferedImage.TYPE_INT_RGB)
        val g = image.createGraphics()
        try {
            for (i in 0 until pages.count) {
                g.color = Color.WHITE
                g.fillRect(0, 0, image.width, image.height)
                pages.draw(g, i)
                assertTrue((36..80).any { y -> (36..180).any { x -> image.getRGB(x, y) != Color.WHITE.rgb } })
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val file = File("build/screenshots/print-$i.png")
                    file.parentFile.mkdirs()
                    javax.imageio.ImageIO.write(image, "png", file)
                }
                assertEquals(java.awt.print.Printable.PAGE_EXISTS, pages.print(g, format, i))
            }
            assertEquals(java.awt.print.Printable.NO_SUCH_PAGE, pages.print(g, format, pages.count))
        } finally { g.dispose() }
    }

    /** Понедельник, 7 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 7).toEpochDay()

    private val sheet = Printout.of(
        TaskDraft(
            title = "Собрать <щиток> & \"проводку\"", day = today + 4, timeMinutes = 9 * 60, priority = Priority.HIGH, tags = listOf("ремонт"),
            body = "Перед работой: [инструкция](https://example.com/220) и https://example.com/scheme\n\n" +
                "- [ ] Выключить **автомат**\n" +
                "- [x] Купить розетку\n" +
                "  - [ ] Проверить `напряжение`\n" +
                "- Подложка\n\n" +
                "1. Первый шаг\n2. Второй\n\n" +
                "> Осторожно: 220 В\n\n" +
                "```\nL1 L2\n```\n\n## Материалы\n\n---",
        ),
        "Дом", listOf(Attachment("a1", "Щиток & схема.jpg")), today,
    )

    @Test
    fun `уменьшение даёт больше места строкам и сохраняет поля`() {
        val page = java.awt.print.PageFormat()
        val g = BufferedImage(640, 840, BufferedImage.TYPE_INT_RGB).createGraphics()
        try {
            val rows = java.awt.print.Printable { graphics, format, index ->
                val scale = (graphics as java.awt.Graphics2D).transform.scaleX
                assertEquals(page.imageableX, format.imageableX * scale, 0.001)
                assertEquals(page.imageableHeight, format.imageableHeight * scale, 0.001)
                if (index * format.imageableHeight < page.imageableHeight + 14) 0 else 1
            }
            assertEquals(0, TaskPrinter.scaled(rows, 100).print(g, page, 1))
            assertEquals(0, TaskPrinter.scaled(rows, 95).print(g, page, 0))
            assertEquals(1, TaskPrinter.scaled(rows, 95).print(g, page, 1))
            assertEquals(1.0, g.transform.scaleX, 0.001)
        } finally {
            g.dispose()
        }
    }

    private val para = { left: Int, top: Int -> "<p style=\"margin-left:$left; margin-top:$top; margin-bottom:0\">" }

    @Test
    fun `текст задачи в HTML экранирован, блоки описания — каждый своим видом`() {
        val html = TaskPrinter.html(sheet)
        assertTrue(html, html.contains("<b><font size=+2>Собрать &lt;щиток&gt; &amp; &quot;проводку&quot;</font></b>"))
        assertTrue(html, html.contains("Пятница, 11 декабря 2026 · в 09:00 · важно · Дом · #ремонт"))
        // У ссылки с текстом адрес дописан — на бумаге её не нажать; голая ссылка печатается один раз.
        assertTrue(html, html.contains("инструкция <font size=-1>https://example.com/220</font> и https://example.com/scheme"))
        // Пункты «- [ ]» — квадратами чуть крупнее текста; вложенный пункт сдвинут, отмеченный зачёркнут.
        assertTrue(html, html.contains(para(0, 5) + "<font size=+1>☐</font> Выключить <b>автомат</b></p>"))
        assertTrue(html, html.contains(para(0, 5) + "<font size=+1>☑</font> <strike>Купить розетку</strike></p>"))
        assertTrue(html, html.contains(para(20, 5) + "<font size=+1>☐</font> Проверить <code>напряжение</code></p>"))
        assertTrue(html, html.contains(para(12, 3) + "• Подложка</p>"))
        assertTrue(html, html.contains(para(12, 3) + "1. Первый шаг</p>"))
        assertTrue(html, html.contains(para(24, 8) + "<i>Осторожно: 220 В</i></p>"))
        assertTrue(html, html.contains("<pre>L1 L2</pre>"))
        assertTrue(html, html.contains(para(0, 14) + "<b><font size=+1>Материалы</font></b></p>"))
        assertTrue(html, html.contains("Вложения: Щиток &amp; схема.jpg"))
        // Дата печати — последней строкой листа: в нижнем колонтитуле место занято названием задачи.
        assertTrue(html, html.contains(para(0, 16) + "<font size=-1>Распечатано 7 декабря 2026</font></p></body>"))
        // Блоки идут в порядке описания.
        val order = listOf("Выключить <b>автомат", "<strike>Купить розетку", "Проверить <code>", "• Подложка", "<i>Осторожно", "<pre>L1", "Материалы", "Вложения", "Распечатано")
            .map { html.indexOf(it).also { i -> assertTrue("нет «$it»", i >= 0) } }
        assertEquals(order, order.sorted())
    }

    @Test
    fun `нижний колонтитул печатает текст задачи буквально и номер страницы`() {
        val tricky = Printout.of(TaskDraft(title = "Сделать {2} шт. 'тест' {0}", day = today), null, emptyList(), today)
        assertEquals("Pin · Сделать {2} шт. 'тест' {0} · стр. 7", TaskPrinter.footerFormat(tricky).format(arrayOf<Any>(7)))
    }

    /** Комментарии — разделом после описания и до вложений, только когда их попросили печатать ([Printout.of]). */
    @Test
    fun `комментарии на листе — разделом после описания, с датой и годом, к какому пункту`() {
        val zone = java.time.ZoneId.of("Europe/Moscow")
        fun at(day: Long, h: Int, m: Int) = LocalDate.ofEpochDay(day).atTime(h, m).atZone(zone).toInstant().toEpochMilli()
        val comments = listOf(
            TaskComment(at(today - 1, 9, 12), "позвонил — обещали <к пятнице>\nвторая строка", null),
            TaskComment(at(today, 10, 5), "логи за ноябрь пришли", "собрать **автомат**"),
            TaskComment(0L, "записано без момента", null),
        )
        val sheet = Printout.of(TaskDraft(title = "Счёт", day = today, body = "- [ ] Выключить автомат"), null, listOf(Attachment("a1", "Схема.pdf")), today, comments)
        val html = TaskPrinter.html(sheet, zone)
        assertTrue(html, html.contains(para(0, 12) + "<b>Комментарии</b></p>"))
        // Момент — датой с годом и временем: «вчера» на бумаге ничего не скажет; текст экранирован, строки — с новой строки.
        assertTrue(html, html.contains(para(12, 8) + "<font size=-1>6 декабря 2026, 09:12</font></p>"))
        assertTrue(html, html.contains(para(12, 1) + "позвонил — обещали &lt;к пятнице&gt;<br>вторая строка</p>"))
        assertTrue(html, html.contains(para(12, 8) + "<font size=-1>7 декабря 2026, 10:05 · к пункту «собрать **автомат**»</font></p>"))
        assertTrue(html, html.contains(para(12, 1) + "логи за ноябрь пришли</p>"))
        assertTrue(html, html.contains(para(12, 8) + "<font size=-1>—</font></p>" + para(12, 1) + "записано без момента</p>"))
        val order = listOf("Выключить автомат", "<b>Комментарии</b>", "Вложения:", "Распечатано").map { html.indexOf(it).also { i -> assertTrue("нет «$it»", i >= 0) } }
        assertEquals(order, order.sorted())
        // Комментарии не выбрали — раздела на листе нет.
        val plain = Printout.of(TaskDraft(title = "Счёт", day = today, body = "- [ ] Выключить автомат"), null, emptyList(), today)
        assertFalse(TaskPrinter.html(plain, zone).contains("Комментарии"))
        assertBlackAndWhite(sheet)
    }

    @Test
    fun `лист — чёрным по белому`() {
        assertBlackAndWhite(sheet)
    }

    @Test
    fun `лист человека — даты заголовками, задачи с неотмеченными пунктами, человек в скобках`() {
        val anya = PersonEntity("a", "Аня", Relation.WIFE.name, createdAt = 0, updatedAt = 0)
        val wash = TaskEdits.create(
            TaskDraft("Помыть машину", "- [ ] Кузов\n- [x] Коврики куплены\n- [ ] Салон [[Борис]]", today, 9 * 60, Priority.HIGH, personIds = listOf("a")), 0, "1",
        ).entries.getValue("1")
        val call = TaskEdits.create(TaskDraft("Звонок", day = today + 1, personIds = listOf("a")), 0, "2").entries.getValue("2")
        val sheet = Printout.forPerson(anya, Assignments.of(anya, listOf(anya), listOf(wash, call)), today)
        val html = TaskPrinter.html(sheet)
        assertTrue(html, html.contains("<b><font size=+2>Задачи: Аня</font></b>"))
        assertTrue(html, html.contains("2 задачи, 3 пункта"))
        // Дата — заголовком; под ней задача с её неотмеченными пунктами, отмеченный пункт не печатается.
        assertTrue(html, html.contains(para(0, 14) + "<b><font size=+1>Понедельник, 7 декабря 2026</font></b></p>"))
        assertTrue(html, html.contains(para(0, 8) + "<b>Помыть машину</b> · в 09:00 · важно</p>"))
        assertTrue(html, html.contains(para(0, 5) + "<font size=+1>☐</font> Кузов</p>"))
        assertTrue(html, html.contains(para(0, 5) + "<font size=+1>☐</font> Салон (Борис)</p>"))
        assertFalse(html, html.contains("Коврики"))
        // Задача без списка — сама квадратом; дата печати — последней строкой.
        assertTrue(html, html.contains(para(0, 14) + "<b><font size=+1>Вторник, 8 декабря 2026</font></b></p>"))
        assertTrue(html, html.contains(para(0, 5) + "<font size=+1>☐</font> Звонок</p>"))
        assertTrue(html, html.contains(para(0, 16) + "<font size=-1>Распечатано 7 декабря 2026</font></p></body>"))
        assertEquals("Pin · Задачи: Аня · стр. 1", TaskPrinter.footerFormat(sheet).format(arrayOf<Any>(1)))
        assertBlackAndWhite(sheet)
    }

    /**
     * Лист — чёрным по белым: принтер бывает чёрно-белый, серый на нём выходит бледным. В HTML нет ни одного цвета, линейки —
     * сплошные; цвета панели заданы явно, а не взяты из оформления Windows; и нарисованный лист без полос другого цвета
     * (линейку без noshade Swing рисует серым «в три линии»). Цвет самих букв проверяет HTML: сглаживание Windows подкрашивает
     * каёмки букв, по пикселям его не проверить.
     */
    private fun assertBlackAndWhite(sheet: Printout.Sheet) {
        val html = TaskPrinter.html(sheet)
        assertFalse(html, html.contains("color"))
        assertTrue(html, html.contains("<hr noshade size=1>"))
        val pane = TaskPrinter.document(sheet).first
        assertEquals(Color.WHITE, pane.background)
        assertEquals(Color.BLACK, pane.foreground)
        val image = BufferedImage(500, 900, BufferedImage.TYPE_INT_RGB)
        SwingUtilities.invokeAndWait {
            pane.size = Dimension(image.width, image.height)
            pane.printAll(image.createGraphics())
        }
        val white = Color.WHITE.rgb and 0xFFFFFF
        val black = Color.BLACK.rgb and 0xFFFFFF
        var whites = 0L
        var longestBlack = 0
        var longestOther = 0
        for (y in 0 until image.height) {
            var runValue = -1
            var run = 0
            for (x in 0 until image.width) {
                val p = image.getRGB(x, y) and 0xFFFFFF
                run = if (p == runValue) run + 1 else 1
                runValue = p
                if (p == white) whites++ else if (p == black) longestBlack = maxOf(longestBlack, run) else longestOther = maxOf(longestOther, run)
            }
        }
        assertTrue("белого меньше половины листа: $whites", whites > image.width.toLong() * image.height / 2)
        assertEquals(Color.WHITE, Color(image.getRGB(0, 0) and 0xFFFFFF))
        assertEquals(Color.WHITE, Color(image.getRGB(image.width - 1, image.height - 1) and 0xFFFFFF))
        assertTrue("самая длинная чёрная полоса $longestBlack", longestBlack >= 300)
        assertTrue("есть полоса другого цвета длиной $longestOther", longestOther < 100)
    }

    @Test
    fun `лист печатается в PDF`() {
        val pdf = PrintServiceLookup.lookupPrintServices(null, null)
            .firstOrNull { it.isAttributeCategorySupported(Destination::class.java) && it.name.contains("PDF", true) }
        assumeTrue("на машине нет принтера, печатающего в файл", pdf != null)
        // Короткий лист и длинный — из двух страниц: проверить, что строки не режутся и страницы нумеруются.
        val long = Printout.of(TaskDraft(title = "Длинный список", day = today, body = (1..110).joinToString("\n") { "- [ ] Пункт $it — проверить на объекте" }), null, emptyList(), today)
        for ((name, print) in listOf("short" to sheet, "long" to long)) {
            val file = File("build/print-$name.pdf").apply { delete() }
            val attributes = HashPrintRequestAttributeSet().apply { add(Destination(file.toURI())) }
            assertTrue("$name: печать не удалась", TaskPrinter.printSilently(print, pdf!!, attributes))
            assertTrue("$name: файл не создан", file.length() > 1000)
        }
    }
}
