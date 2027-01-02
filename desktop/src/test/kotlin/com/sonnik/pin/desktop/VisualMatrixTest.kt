package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import com.sonnik.pin.engine.BirthdayText
import com.sonnik.pin.engine.SharedPerson
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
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
    fun narrowImportKeepsPrimaryAction() {
        val people = listOf(SharedPerson("Аня", month = 11, day = 7), SharedPerson("Игорь", month = 12, day = 2))
        for (width in listOf(320, 680)) {
            var primary = Color.Unspecified
            val imports = mutableListOf<List<SharedPerson>>()
            Scene(width, 480, 1f) {
                PinTheme(dark = false) {
                    primary = MaterialTheme.colorScheme.primary
                    Surface {
                        ImportPeopleContent(PinData.EMPTY, BirthdayText.Result(people, emptyList()), imports::add, { error("Отмена") })
                    }
                }
            }.use { window ->
                // У «Выбрать всех» тот же цвет текста, ищем сплошную заливку кнопки.
                val button = (400 until 480).mapNotNull { y ->
                    window.spans(y) { x -> window.has(x, y, primary) }.firstOrNull { it.count() >= 90 }?.let { it to y }
                }
                assertTrue("Ширина $width", button.size >= 12)
                val (span, y) = button.first()
                window.click((span.first + span.last) / 2, y + 6)
                assertEquals("Ширина $width", listOf(people), imports)
            }
        }
    }

    @Test
    fun longFileNameLeavesRemoveAndConfirmation() {
        val file = Attachment("a1", "Договор на поставку и монтаж оборудования за ноябрь 2026 года.pdf")
        val item = EntryEntity("e1", "ONE_TIME", "Склад", attachments = Attachments.format(listOf(file)), createdAt = 1, updatedAt = 1)
        val removed = mutableListOf<Pair<String, String>>()
        var primary = Color.Unspecified
        var error = Color.Unspecified
        Scene(280, 400, 1f) {
            PinTheme(dark = false) {
                primary = MaterialTheme.colorScheme.primary
                error = MaterialTheme.colorScheme.error
                Surface {
                    Column {
                        AttachmentsFields(item, PinData.EMPTY, { null }, { _, _, _ -> },
                            { id, attachment -> removed.add(id to attachment) }, { error(it) })
                    }
                }
            }
        }.use { window ->
            val remove = requireNotNull(window.box(primary, yTo = 72))
            assertTrue(remove.left > 180)
            window.click(remove)
            assertTrue(removed.isEmpty())
            window.click(requireNotNull(window.box(error)))
            assertEquals(listOf(item.id to file.id), removed)
        }
    }

    @Test
    fun momentStatsWithGroupsFitBothLayouts() {
        val today = LocalDate.of(2026, 12, 14).toEpochDay()
        val entry = com.sonnik.pin.engine.Moments.Entry(
            "work", "Работаю в мастерской", today - 800, ongoing = true, group = "Работа",
        )
        for (width in listOf(320, 900)) {
            val clicks = mutableListOf<String>()
            Scene(width, 600, 1f) {
                PinTheme(dark = false) {
                    androidx.compose.foundation.layout.Column {
                        com.sonnik.pin.ui.MomentStatsBlock(listOf(entry), today) { clicks += it }
                    }
                }
            }.use { window ->
                for (y in 5 until 250 step 10) {
                    window.click(20, y)
                    if (clicks.isNotEmpty()) break
                }
                assertEquals("Ширина $width", listOf(entry.id), clicks)
            }
        }
    }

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
