package com.sonnik.pin.desktop

import androidx.compose.ui.window.TrayState
import java.awt.Frame
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Значок в трее вызывает окно: каким оно выходит из свёрнутого состояния, каким открывается и какой щелчок по значку его открывает. */
class WindowShowTest {
    /** Ноутбук 1366×768: рабочая область без панели задач. */
    private val laptop = Screen(0, 0, 1366, 728)

    /** 1920×1080 при масштабе 150 %: 1280 на 720, без панели задач. */
    private val scaled = Screen(0, 0, 1280, 672)

    /** Большой монитор без панели задач. */
    private val desktop = Screen(0, 0, 1920, 1040)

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

    @Test
    fun `окно не выше рабочей области — на ноутбуке и при масштабе 150 процентов`() {
        // Ничего не запоминали: по центру экрана и не выше него (прежде всегда было 1180×860 — низ уходил за экран).
        assertEquals(WindowPlace(93, 0, 1180, 728), openingPlace(null, listOf(laptop)))
        assertEquals(WindowPlace(50, 0, 1180, 672), openingPlace(null, listOf(scaled)))
        assertEquals("на большом экране — как задавали всегда", WindowPlace(370, 90, 1180, 860), openingPlace(null, listOf(desktop)))

        // Запомнили на большом мониторе, открыли на ноутбуке: влезает целиком, ни низом за панель задач, ни верхом за экраном.
        assertEquals(WindowPlace(0, 0, 1366, 728), openingPlace(WindowPlace(100, -200, 1600, 1000), listOf(laptop)))
        assertEquals(WindowPlace(10, 0, 1180, 728), openingPlace(WindowPlace(10, 10, 1180, 860), listOf(laptop)))
        // Торчит наружу правым или нижним краем — пододвинуто внутрь.
        assertEquals(WindowPlace(186, 0, 1180, 728), openingPlace(WindowPlace(1000, 600, 1180, 860), listOf(laptop)))
        assertEquals(WindowPlace(0, 400, 500, 328), openingPlace(WindowPlace(-60, 700, 500, 328), listOf(laptop)))
        // Случайно сжали до точки: меньше минимума не запоминают.
        assertEquals(WindowPlace(5, 5, 320, 320), openingPlace(WindowPlace(5, 5, 50, 40), listOf(laptop)))
        // «На весь экран» сохраняется.
        assertEquals(WindowPlace(10, 0, 1180, 728, maximized = true), openingPlace(WindowPlace(10, 10, 1180, 860, maximized = true), listOf(laptop)))
    }

    @Test
    fun `окно, оставленное вне экранов, открывается на главном`() {
        val second = Screen(1920, -200, 1920, 1040)
        // На своём мониторе — как оставили, хоть и с отрицательными координатами.
        assertEquals(WindowPlace(2000, 100, 800, 600), openingPlace(WindowPlace(2000, 100, 800, 600), listOf(desktop, second)))
        assertEquals(WindowPlace(2000, -150, 700, 600), openingPlace(WindowPlace(2000, -150, 700, 600), listOf(desktop, second)))
        // Монитор отключили.
        assertEquals(WindowPlace(370, 90, 1180, 860), openingPlace(WindowPlace(2000, 100, 800, 600), listOf(desktop)))
        // Вовсе вне экранов.
        assertEquals(WindowPlace(93, 0, 1180, 728), openingPlace(WindowPlace(-5000, -5000, 800, 600), listOf(laptop)))
        assertEquals(WindowPlace(93, 0, 1180, 728, maximized = true), openingPlace(WindowPlace(3000, 100, 800, 600, maximized = true), listOf(laptop)))
        // Экранов не узнать (графическая среда недоступна): как запомнено, а без запомненного — как задавали всегда.
        assertEquals(WindowPlace(5, 6, 700, 500), openingPlace(WindowPlace(5, 6, 700, 500), emptyList()))
        assertEquals(WindowPlace(0, 0, 1180, 860), openingPlace(null, emptyList()))
    }

    @Test
    fun `положение окна — в настройках одной строкой`() {
        val place = WindowPlace(12, -34, 1180, 860, maximized = true)
        assertEquals("12,-34,1180,860,1", place.format())
        assertEquals(place, WindowPlace.parse(place.format()))
        assertEquals(WindowPlace(1, 2, 3, 4), WindowPlace.parse("1, 2,3,4,0"))
        assertEquals(WindowPlace(1, 2, 3, 4), WindowPlace.parse("1,2,3,4,7"))
        assertNull("ещё не запоминали", WindowPlace.parse(null))
        assertNull("пусто", WindowPlace.parse(""))
        assertNull("не число", WindowPlace.parse("a,b,c,d,0"))
        assertNull("мало полей", WindowPlace.parse("1,2,3,4"))
        assertNull("нулевая высота", WindowPlace.parse("1,2,300,0,0"))
        assertNull("отрицательная ширина", WindowPlace.parse("1,2,-300,400,0"))
    }

    @Test
    fun `где окно стоит сейчас — свёрнутое не запоминают, развёрнутому ставят отметку`() {
        assumeTrue("нужен экран", !java.awt.GraphicsEnvironment.isHeadless())
        val frame = Frame()
        try {
            frame.bounds = java.awt.Rectangle(10, 20, 300, 400)
            assertEquals(WindowPlace(10, 20, 300, 400), placeOf(frame))
            frame.extendedState = Frame.MAXIMIZED_BOTH
            assertTrue("«на весь экран» узнают по рамке", placeOf(frame)!!.maximized)
            frame.extendedState = Frame.ICONIFIED
            assertNull("свёрнутое окно стоит «в минус тысячах» — его не запоминают", placeOf(frame))
        } finally {
            frame.dispose()
        }
    }

    @Test
    fun `фоновый цикл переживает ошибку и не кружит после неё`() = runBlocking {
        // Без значка в трее сообщение об ошибке иначе пищит динамиком; здесь его просто некому показать.
        val tray = Notifier.tray
        Notifier.tray = TrayState()
        try {
            var rounds = 0
            val job = launch {
                looping(pauseMs = 20) {
                    rounds++
                    if (rounds == 1) throw IllegalStateException("беда в данных")
                }
            }
            withTimeoutOrNull(5_000) { while (rounds < 3) delay(10) }
            assertTrue("после ошибки цикл пошёл дальше, а не умер до перезапуска", rounds >= 3)
            job.cancelAndJoin()
            val stopped = rounds
            delay(100)
            assertEquals("отменённый цикл не кружит", stopped, rounds)
        } finally {
            Notifier.tray = tray
        }
    }
}
