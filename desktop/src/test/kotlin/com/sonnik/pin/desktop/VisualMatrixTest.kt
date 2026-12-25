package com.sonnik.pin.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.ui.VisualCase
import java.time.LocalDate
import javax.imageio.ImageIO
import org.junit.Assert.*
import org.junit.Test

class VisualMatrixTest {
    @Test
    fun todayActions() {
        val today = LocalDate.of(2026, 12, 14).toEpochDay()
        val scale = Appearance.uiScale
        val language = Strings.lang
        try {
            for (case in VisualCase.matrix(phone = false)) {
                Appearance.changeUiScale(case.scale)
                Strings.setLang(case.lang)
                val data = PinData(case.tasks(today), emptyList(), emptyList(), emptyList(), emptyMap())
                val clicks = mutableListOf<Long>()
                var fill = Color.Unspecified
                var ink = Color.Unspecified
                Scene(case.width, case.height, 1f) {
                    PinTheme(dark = case.dark, palette = case.palette, style = case.style) {
                        fill = MaterialTheme.colorScheme.primary
                        ink = MaterialTheme.colorScheme.onPrimary
                        CompositionLocalProvider(LocalActions provides Actions(add = { clicks += it })) {
                            TodayPane(data, today)
                        }
                    }
                }.use { window ->
                    val image = window.image
                    ImageIO.write(image, "png", case.output)
                    // Первая сплошная полоса акцента в заголовке — верх кнопки. Берём
                    // её центр по горизонтали, чтобы не зависеть от ширины боковой колонки.
                    val (x, y) = (0 until 125).firstNotNullOfOrNull { y ->
                        window.spans(y) { window.has(it, y, fill) }.firstOrNull { it.last - it.first >= 56 }
                            ?.let { (it.first + it.last) / 2 to y }
                    } ?: error("Нет кнопки на снимке ${case.name}")
                    val mid = y + case.scale / 5
                    val inkPixels = (mid - 10..mid + 10).sumOf { row ->
                        (x until minOf(x + 42, case.width)).count { window.has(it, row, ink, 36) }
                    }
                    assertTrue("Нет подписи ${case.name}", inkPixels > 6)
                    window.click(x, mid)
                    assertEquals(case.name, listOf(today), clicks)
                }
            }
        } finally {
            Appearance.changeUiScale(scale)
            Strings.setLang(language)
        }
    }
}
