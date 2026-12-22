package com.sonnik.pin.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import com.sonnik.pin.ui.ThemePalette
import kotlin.math.ceil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertWindowTest {
    @Test
    fun `при нехватке места на экране часть напоминаний уходит под счётчик`() {
        assertEquals(3, visibleAlerts(5, 720, 1.1f))
        assertEquals(2, visibleAlerts(5, 520, 1.1f))
        assertEquals(1, visibleAlerts(5, 360, 1.1f))
        assertEquals(1, visibleAlerts(1, 720, 1f))
    }

    @Test
    fun `у стопки прозрачные поля и доступные кнопки даже у последней двухстрочной задачи`() {
        val task = Alert("Pin", "Длинное напоминание о задаче ".repeat(5), "test", Alert.Kind.TASK)
        val shown = listOf(task.copy(kind = Alert.Kind.HABIT), task.copy(kind = Alert.Kind.INFO), task)
        // Размер окна и плотность содержимого растут вместе с масштабом Pin и Windows.
        for ((palette, density) in listOf(ThemePalette.PIN to 0.9f, ThemePalette.TEMINAL to 1.1f, ThemePalette.PIN to 1.1f * 1.5f)) {
            var measured = 0
            var label = Color.Unspecified
            fun stack(height: Int) = Scene(ALERT_WIDTH, height, density) {
                PinTheme(dark = density > 1f, palette = palette, transparent = true) {
                    label = MaterialTheme.colorScheme.onSurface
                    AlertStack(shown, 2) { measured = it }
                }
            }
            // Сначала окно размером в одну карточку. Стопка должна запросить полную высоту.
            stack(160).use { assertTrue(measured > it.dp(500f)) }
            val height = ceil(measured / density).toInt()
            stack(height).use { s ->
                assertEquals(0, s.image.getRGB(0, 0) ushr 24)
                assertTrue((s.image.getRGB(s.dp(190f), s.dp(64f)) ushr 24) < 100)
                val y = s.image.height - s.dp(44f)
                // Справа от «Через 10 мин» должна быть видна надпись «Закрыть».
                assertTrue((s.dp(275f)..s.dp(355f)).any { x ->
                    (y - s.dp(8f)..y + s.dp(8f)).any { s.has(x, it, label, 30) }
                })
                try {
                    Alerts.items += task
                    s.click(s.dp(315f), y)
                    assertFalse("Закрыть", task in Alerts.items)
                    Alerts.items += task
                    Alerts.onDone = { it == task }
                    s.click(s.dp(55f), y)
                    assertFalse("Готово", task in Alerts.items)
                    Alerts.items += task
                    s.click(s.dp(155f), y)
                    assertEquals(listOf(task), Alerts.dueSnoozed(Long.MAX_VALUE))
                } finally {
                    Alerts.onDone = null
                    Alerts.items.remove(task)
                    Alerts.dueSnoozed(Long.MAX_VALUE)
                }
            }
        }
    }
}
