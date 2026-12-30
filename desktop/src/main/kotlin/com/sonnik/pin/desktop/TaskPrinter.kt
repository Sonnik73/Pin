package com.sonnik.pin.desktop

import com.sonnik.pin.data.Printout
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr
import java.awt.Color
import java.awt.Font
import java.awt.Graphics2D
import java.awt.print.PageFormat
import java.awt.print.Printable
import java.awt.print.PrinterJob
import java.text.MessageFormat
import java.time.Instant
import java.time.ZoneId
import javax.print.PrintService
import javax.print.attribute.PrintRequestAttributeSet
import javax.swing.JOptionPane
import javax.swing.JTextPane
import javax.swing.SwingUtilities
import kotlin.concurrent.thread

/**
 * Печать листа на принтере: задачи или все открытые задачи человека. Лист из [Printout] собирается в HTML и уходит через штатную
 * печать Java: текстовая панель Swing сама переносит строки и разбивает лист по страницам, окно печати — стандартное, в нём
 * выбирают принтер и число копий. Пункты «- [ ]» печатаются квадратами — их отмечают ручкой на объекте и переносят в программу.
 *
 * Лист — только чёрным по белому: печатают на чёрно-белом принтере, серый на нём выходит бледным. Поэтому в HTML нет
 * ни одного цвета, а цвета панели заданы явно в [document].
 */
internal object TaskPrinter {
    /** Квадрат для отметки ручкой и квадрат с галочкой — как в описании на экране. */
    private const val BOX = "☐"
    private const val TICKED = "☑"

    /** Линейка — сплошная чёрная: без `noshade` Swing рисует её серым в три линии. */
    private const val RULE = "<hr noshade size=1>"

    fun html(sheet: Printout.Sheet, zone: ZoneId = systemZone()): String = buildString {
        // Поля страницы задаёт печать Java (по дюйму с каждой стороны), поэтому отступы текста маленькие.
        append("<html><body style=\"font-family:'Segoe UI'; margin-left:10; margin-right:10; margin-top:0; margin-bottom:16\">")
        append("<p style=\"margin-top:0; margin-bottom:2\"><b><font size=+2>${escape(sheet.title)}</font></b></p>")
        if (sheet.details.isNotEmpty()) {
            append("<p style=\"margin-top:0; margin-bottom:10\"><font size=-1>${escape(sheet.details.joinToString(" · "))}</font></p>")
        }
        append(RULE)
        for (block in sheet.blocks) append(render(block))
        // Комментарии — разделом после описания, и только когда их попросили печатать ([Printout.of]).
        if (sheet.comments.isNotEmpty()) append(comments(sheet.comments, zone))
        if (sheet.attachments.isNotEmpty()) {
            append(paragraph(0, 16, "<font size=-1>" + tr("Вложения: {0}", escape(sheet.attachments.joinToString(", "))) + "</font>"))
        }
        append(paragraph(0, 16, "<font size=-1>" + escape(sheet.printed.replaceFirstChar { it.uppercaseChar() }) + "</font>"))
        append("</body></html>")
    }

    private fun render(b: Markdown.Block): String = when (b) {
        // Заголовки первых двух уровней — крупнее; остальные просто жирные.
        is Markdown.Block.Heading -> {
            val big = b.level <= 2
            paragraph(0, 14, "<b>" + (if (big) "<font size=+1>" else "") + spans(b.inlines) + (if (big) "</font>" else "") + "</b>")
        }
        is Markdown.Block.Paragraph -> paragraph(0, 8, spans(b.inlines))
        is Markdown.Block.Item -> paragraph(b.indent * 20 + 12, 3, escape(b.marker) + " " + spans(b.inlines))
        is Markdown.Block.Task -> {
            // Квадрат чуть крупнее текста — по нему попадают ручкой.
            val text = spans(b.inlines)
            paragraph(b.indent * 20, 5, "<font size=+1>" + (if (b.checked) TICKED else BOX) + "</font> " + (if (b.checked) "<strike>$text</strike>" else text))
        }
        is Markdown.Block.Quote -> paragraph(24, 8, "<i>" + spans(b.inlines) + "</i>")
        is Markdown.Block.Code -> "<pre>" + escape(b.text) + "</pre>"
        Markdown.Block.Rule -> RULE
    }

    /** Абзац с отступом слева и просветом сверху; снизу просвета нет — его задаёт следующий абзац. */
    private fun paragraph(left: Int, top: Int, body: String) = "<p style=\"margin-left:$left; margin-top:$top; margin-bottom:0\">$body</p>"

    /**
     * Комментарии — разделом после описания, в порядке добавления: когда добавлен, к какому пункту и что записано.
     * Момент — датой с годом и временем: лист живёт дольше экрана, и «вчера» на бумаге ничего не скажет.
     */
    private fun comments(list: List<TaskComment>, zone: ZoneId): String = buildString {
        append(paragraph(0, 12, "<b>" + escape(tr("Комментарии")) + "</b>"))
        for (c in list) {
            val at = Instant.ofEpochMilli(c.at).atZone(zone)
            val moment = if (c.undated) "—" else RuText.dateWithYear(at.toLocalDate().toEpochDay()) + ", " + RuText.time(at.hour * 60 + at.minute)
            val where = moment + (c.item?.let { " · " + tr("к пункту «{0}»", it) } ?: "")
            append(paragraph(12, 8, "<font size=-1>" + escape(where) + "</font>"))
            append(paragraph(12, 1, escape(c.text).replace("\n", "<br>")))
        }
    }

    /** Текст абзаца с разметкой; у ссылки, чей адрес не совпадает с текстом, адрес дописан — на бумаге её не нажать. */
    private fun spans(list: List<Markdown.Inline>): String = buildString {
        for (i in list) {
            append(
                when (i) {
                    is Markdown.Inline.Plain -> escape(i.text)
                    is Markdown.Inline.Bold -> "<b>" + escape(i.text) + "</b>"
                    is Markdown.Inline.Italic -> "<i>" + escape(i.text) + "</i>"
                    is Markdown.Inline.BoldItalic -> "<b><i>" + escape(i.text) + "</i></b>"
                    is Markdown.Inline.Strike -> "<strike>" + escape(i.text) + "</strike>"
                    is Markdown.Inline.Code -> "<code>" + escape(i.text) + "</code>"
                    is Markdown.Inline.Link -> escape(i.text) + if (i.url == i.text) "" else " <font size=-1>" + escape(i.url) + "</font>"
                    // Кто выполняет пункт — в скобках: на бумаге не нажать, но видно, чьё это дело.
                    is Markdown.Inline.Mention -> "(" + escape(i.label) + ")"
                },
            )
        }
    }

    private fun escape(text: String) = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** MessageFormat считает фигурные скобки полями, а апостроф — экранирующим символом: текст задачи берём буквально. */
    private fun literal(text: String) = text.replace("'", "''").replace("{", "'{'").replace("}", "'}'")

    /**
     * Нижний колонтитул — название задачи и номер страницы, на каждой странице. Верхнего нет: печать Java набирает его
     * крупным жирным шрифтом, и он спорил бы с заголовком листа.
     */
    // «{0}» — номер страницы: его подставит печать (MessageFormat), а не tr, поэтому строка идёт в tr без подстановок.
    internal fun footerFormat(sheet: Printout.Sheet) = MessageFormat(literal("Pin · " + sheet.title.take(80)) + tr(" · стр. {0}"))

    internal fun document(sheet: Printout.Sheet): Pair<JTextPane, MessageFormat> {
        val pane = JTextPane()
        // Чёрным по белому независимо от оформления Windows: без этого Java взяла бы цвета панели из него, и при тёмной
        // схеме или схеме с высокой контрастностью лист вышел бы тёмным. Цвет текста панели идёт и в нижний колонтитул.
        pane.isOpaque = true
        pane.background = Color.WHITE
        pane.foreground = Color.BLACK
        pane.font = Font("Segoe UI", Font.PLAIN, 12)
        pane.contentType = "text/html"
        pane.text = html(sheet)
        pane.name = sheet.title.take(60)
        return Pair(pane, footerFormat(sheet))
    }

    /** Swing сначала разбивает текст на страницы. Меняем и область вёрстки, и масштаб рисунка. */
    internal fun scaled(content: Printable, percent: Int): Printable {
        require(percent in 50..120)
        if (percent == 100) return content
        val scale = percent / 100.0
        return Printable { graphics, page, index ->
            val virtual = page.clone() as PageFormat
            val paper = page.paper
            paper.setSize(paper.width / scale, paper.height / scale)
            paper.setImageableArea(paper.imageableX / scale, paper.imageableY / scale,
                paper.imageableWidth / scale, paper.imageableHeight / scale)
            virtual.paper = paper
            val copy = graphics.create() as Graphics2D
            try {
                copy.scale(scale, scale)
                content.print(copy, virtual, index)
            } finally {
                copy.dispose()
            }
        }
    }

    /** Окно печати; печать идёт на фоне, окно задачи не ждёт. */
    fun print(sheet: Printout.Sheet) {
        val percent = JOptionPane.showInputDialog(
            null, tr("Масштаб печати, %"), sheet.title, JOptionPane.QUESTION_MESSAGE,
            null, (120 downTo 50 step 5).toList().toTypedArray(), 100,
        ) as? Int ?: return
        val (pane, footer) = document(sheet)
        val pages = scaled(pane.getPrintable(null, footer), percent)
        thread(isDaemon = true, name = "pin-print") {
            try {
                val job = PrinterJob.getPrinterJob()
                job.jobName = pane.name
                job.setPrintable(pages)
                if (job.printDialog()) job.print()
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(null, tr("Не удалось напечатать лист.\n{0}", e.message.orEmpty()), "Pin", JOptionPane.ERROR_MESSAGE)
                }
            }
        }
    }

    /** Печать без окна на [service] с [attributes] — так тест печатает лист в PDF-файл и лист можно посмотреть. */
    internal fun printSilently(sheet: Printout.Sheet, service: PrintService, attributes: PrintRequestAttributeSet): Boolean {
        val (pane, footer) = document(sheet)
        return pane.print(null, footer, false, service, attributes, false)
    }
}
