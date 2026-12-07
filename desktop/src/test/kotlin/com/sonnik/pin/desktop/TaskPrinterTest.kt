package com.sonnik.pin.desktop

import com.sonnik.pin.data.Printout
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Priority
import java.io.File
import java.time.LocalDate
import javax.print.PrintServiceLookup
import javax.print.attribute.HashPrintRequestAttributeSet
import javax.print.attribute.standard.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Лист печати: что попадает в HTML и колонтитулы, и настоящая печать в PDF-файл — если на машине есть принтер, печатающий в PDF. */
class TaskPrinterTest {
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

    private val para = { left: Int, top: Int -> "<p style=\"margin-left:$left; margin-top:$top; margin-bottom:0\">" }

    @Test
    fun `текст задачи в HTML экранирован, блоки описания — каждый своим видом`() {
        val html = TaskPrinter.html(sheet)
        assertTrue(html, html.contains("<b><font size=+2>Собрать &lt;щиток&gt; &amp; &quot;проводку&quot;</font></b>"))
        assertTrue(html, html.contains("Пятница, 11 декабря 2026 · в 09:00 · важно · Дом · #ремонт"))
        // У ссылки с текстом адрес дописан — на бумаге её не нажать; голая ссылка печатается один раз.
        assertTrue(html, html.contains("инструкция <font size=-1 color=\"#555555\">https://example.com/220</font> и https://example.com/scheme"))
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
        assertTrue(html, html.contains(para(0, 16) + "<font size=-1 color=\"#666666\">Распечатано 7 декабря 2026</font></p></body>"))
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
