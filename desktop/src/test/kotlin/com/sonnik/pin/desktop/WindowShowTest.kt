package com.sonnik.pin.desktop

import java.awt.Frame
import org.junit.Assert.assertEquals
import org.junit.Test

/** Значок в трее вызывает окно: каким оно выходит из свёрнутого состояния и какой щелчок по значку его открывает. */
class WindowShowTest {
    @Test
    fun `развёрнутое окно теряет только «свёрнуто», а «на весь экран» остаётся`() {
        assertEquals(Frame.NORMAL, restoredState(Frame.NORMAL))
        assertEquals(Frame.NORMAL, restoredState(Frame.ICONIFIED))
        assertEquals(Frame.MAXIMIZED_BOTH, restoredState(Frame.MAXIMIZED_BOTH or Frame.ICONIFIED))
        assertEquals(Frame.MAXIMIZED_HORIZ, restoredState(Frame.MAXIMIZED_HORIZ or Frame.ICONIFIED))
    }

    @Test
    fun `окно открывает только щелчок левой кнопкой по значку, правая и средняя — нет`() {
        var opened = 0
        val listener = trayClickListener { opened++ }
        val source = java.awt.Canvas()
        fun click(button: Int) = listener.mouseClicked(
            java.awt.event.MouseEvent(source, java.awt.event.MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, 1, false, button),
        )
        click(java.awt.event.MouseEvent.BUTTON1)
        assertEquals(1, opened)
        click(java.awt.event.MouseEvent.BUTTON3)
        click(java.awt.event.MouseEvent.BUTTON2)
        assertEquals("правая и средняя кнопки окно не открывают", 1, opened)
    }
}
