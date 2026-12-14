package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Галочка в списке и двойной щелчок. После первого щелчка строка уходит из списка, и на её место встаёт соседняя — второй
 * щелчок двойного попадал уже в чужую галочку и отмечал соседнюю задачу. Защита ([ToggleSpot]) узнаёт второй щелчок по месту
 * и времени: щелчки по другим точкам проходят подряд без ограничений.
 */
class ToggleSpotTest {
    @Test
    fun `защита галочки смотрит на место и время щелчка`() {
        val clock = AtomicLong(1_000)
        val spot = ToggleSpot(now = clock::get)
        assertTrue(spot.admit(100f, 100f, 12f))
        assertFalse("та же точка через мгновение", spot.admit(104f, 108f, 12f))
        assertTrue("другая строка — сразу", spot.admit(100f, 160f, 12f))
        assertFalse("и по ней второй щелчок двойного не срабатывает", spot.admit(100f, 164f, 12f))
        clock.set(1_300)
        assertTrue("после паузы", spot.admit(100f, 100f, 12f))
        clock.set(1_899)
        assertFalse(spot.admit(100f, 100f, 12f))
        clock.set(1_900)
        assertTrue(spot.admit(100f, 100f, 12f))
    }

    /** Настоящие галочки: строка «a» уходит после отметки, «b» встаёт на её место — щелчок по той же точке её не трогает. */
    @Test
    fun `второй щелчок двойного по галочке не отмечает соседнюю строку`() {
        val clock = AtomicLong(5_000)
        val spot = ToggleSpot(now = clock::get)
        // Отмеченные строки уходят из списка — как в настоящем списке. Список должен быть состоянием, иначе кадр не перерисуется.
        lateinit var acted: SnapshotStateList<String>
        val frames = AtomicInteger()
        Scene(120, 120, 1f) {
            val list = remember { mutableStateListOf<String>() }
            SideEffect {
                acted = list
                frames.incrementAndGet()
            }
            Box(Modifier.padding(20.dp)) {
                Column {
                    if ("a" !in list) StatusMark(false, { list += "a" }, spot)
                    StatusMark(false, { list += "b" }, spot)
                    Spacer(Modifier.height(12.dp))
                    StatusMark(false, { list += "c" }, spot)
                }
            }
        }.use { scene ->
            // Перерисовка приходит в своём потоке: кадры — по одному, с настоящей паузой между ними.
            fun settle(framesWanted: Int) {
                repeat(50) {
                    if (frames.get() < framesWanted) {
                        Thread.sleep(20)
                        scene.render()
                    }
                }
                assertTrue("список не перерисовался после отметки (${frames.get()} кадров)", frames.get() >= framesWanted)
            }
            scene.click(30, 30)
            assertEquals(listOf("a"), acted)
            settle(2)
            scene.click(30, 30)
            assertEquals("второй щелчок двойного отметил соседнюю строку", listOf("a"), acted)
            clock.set(5_000 + DOUBLE_CLICK_GAP_MS)
            scene.click(30, 30)
            assertEquals("после паузы галочка снова работает", listOf("a", "b"), acted)
        }
        // Другие строки — подряд, без паузы.
        val other = mutableListOf<String>()
        Scene(120, 120, 1f) {
            Box(Modifier.padding(20.dp)) {
                Column {
                    StatusMark(false, { other += "x" }, spot)
                    Spacer(Modifier.height(40.dp))
                    StatusMark(false, { other += "y" }, spot)
                }
            }
        }.use { scene ->
            // Первая галочка — 20–40 px от верха, вторая (после разделителя 40 px) — 80–100.
            clock.set(50_000)
            scene.click(30, 30)
            scene.click(30, 90)
            assertEquals(listOf("x", "y"), other)
        }
    }
}
