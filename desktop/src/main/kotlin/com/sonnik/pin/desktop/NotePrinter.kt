package com.sonnik.pin.desktop

import com.sonnik.pin.data.NotePrint
import com.sonnik.pin.engine.tr
import java.awt.*
import java.awt.font.FontRenderContext
import java.awt.print.PageFormat
import java.awt.print.Printable
import java.awt.print.PrinterJob
import javax.swing.*
import kotlin.concurrent.thread

/** Предпросмотр и принтер рисуют одни и те же страницы A4. */
internal class NotePrinter(note: NotePrint) : Printable {
    private val metrics = FontRenderContext(null, true, true)
    private val fonts = mutableMapOf<Int, Font>()
    private fun font(size: Int) = fonts.getOrPut(size) { Font("SansSerif", if (size > 11) Font.BOLD else Font.PLAIN, size) }
    private val pages = note.pages(523, 752) { text, size -> font(size).getStringBounds(text, metrics).width }
    val count get() = pages.size

    fun draw(g: Graphics2D, index: Int) {
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = Color.BLACK
        for (row in pages[index]) {
            g.font = font(row.size)
            g.drawString(row.text, 36, 36 + row.baseline)
        }
        g.font = font(9)
        g.drawString("${index + 1} / $count", 36, 806)
    }

    override fun print(graphics: Graphics, format: PageFormat, index: Int): Int {
        if (index !in pages.indices) return Printable.NO_SUCH_PAGE
        val g = graphics.create() as Graphics2D
        try {
            val scale = minOf(format.imageableWidth / 523, format.imageableHeight / 770, 1.0)
            g.translate(format.imageableX + format.imageableWidth / 2, format.imageableY + format.imageableHeight / 2)
            g.scale(scale, scale)
            g.translate(-297.5, -421.0)
            draw(g, index)
        } finally {
            g.dispose()
        }
        return Printable.PAGE_EXISTS
    }
}

internal fun previewNote(note: NotePrint) {
    SwingUtilities.invokeLater {
        val pages = NotePrinter(note)
        var index = 0
        val sheet = object : JPanel() {
            override fun paintComponent(g: Graphics) {
                super.paintComponent(g)
                pages.draw(g as Graphics2D, index)
            }
        }.apply {
            preferredSize = Dimension(595, 842)
            background = Color.WHITE
        }
        val view = JScrollPane(sheet).apply {
            val screen = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
            preferredSize = Dimension(minOf(620, screen.width - 100), minOf(850, screen.height - 210))
            verticalScrollBar.unitIncrement = 24
        }
        val previous = JButton("←")
        val next = JButton("→")
        val counter = JLabel()
        fun show(i: Int) {
            index = i
            previous.isEnabled = i > 0
            next.isEnabled = i + 1 < pages.count
            counter.text = tr("Страница {0} из {1}", i + 1, pages.count)
            view.viewport.viewPosition = Point(0, 0)
            sheet.repaint()
        }
        previous.addActionListener { show(index - 1) }
        next.addActionListener { show(index + 1) }
        show(0)
        val panel = JPanel(BorderLayout()).apply {
            add(view, BorderLayout.CENTER)
            add(JPanel().apply { add(previous); add(counter); add(next) }, BorderLayout.SOUTH)
        }
        val options = arrayOf(tr("Печать…"), tr("Закрыть"))
        if (JOptionPane.showOptionDialog(null, panel, tr("Предпросмотр печати") + " · " + note.title,
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]) != 0) return@invokeLater
        thread(isDaemon = true, name = "pin-note-print") {
            try {
                val job = PrinterJob.getPrinterJob()
                job.jobName = note.title
                job.setPrintable(pages)
                if (job.printDialog()) job.print()
            } catch (e: Exception) {
                SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(null, tr("Не удалось напечатать заметку"), "Pin", JOptionPane.ERROR_MESSAGE)
                }
            }
        }
    }
}
