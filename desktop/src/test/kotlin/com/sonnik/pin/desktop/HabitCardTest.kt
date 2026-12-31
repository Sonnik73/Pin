package com.sonnik.pin.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.Color
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.ui.PinColors
import com.sonnik.pin.ui.ThemePalette
import java.time.DayOfWeek
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class HabitCardTest {
    private val today = 20_804L
    private val design = HabitDesign("💧", 2)
    private val sample = Edits.saveHabit(PinData.EMPTY, null, "Вода", null, 480, today - 60, 1000L, design)
    private val id = sample.second
    private val data = Edits.toggleHabit(sample.first, id, today - 12, today, 2000L)

    @Test
    fun todayRowOpensDetailsAndOnlyTheCircleToggles() {
        val entry = data.byId.getValue(id)
        val opened = mutableListOf<String>()
        var marks = 0
        val actions = Actions(open = { opened += it.id })
        Scene(400, 160, 1f) {
            PinTheme(dark = true) {
                CompositionLocalProvider(LocalActions provides actions) {
                    HabitTodayRow(entry, false, 0, info = data.habitInfo(entry, today), today = today) { marks++ }
                }
            }
        }.use { window ->
            window.click(110, 26)
            assertEquals(listOf(id), opened)
            assertEquals(0, marks)
            window.click(34, 30)
            assertEquals(listOf(id), opened)
            assertEquals(1, marks)
        }
    }

    @Test
    fun pauseFromDetailsThenResumeWithoutOpeningTheEditor() {
        val current = mutableStateOf(data)
        val requests = mutableListOf<Int>()
        Scene(560, 720, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER) {
                Surface {
                    HabitContent(current.value, id, today, onSave = { _, _, _, _ -> error("save") },
                        onPause = { days ->
                            requests += days
                            current.value = Edits.pauseHabit(current.value, id, days, today, 3000L)
                        },
                        onToggle = { error("toggle") }, onDelete = { error("delete") }, onClose = { error("close") })
                }
            }
        }.use { window ->
            window.click(495, 51) // Пауза
            window.click(194, 391) // 7 дней
            assertTrue(requests.isEmpty())
            window.click(426, 461) // Готово
            assertEquals(listOf(7), requests)
            window.click(87, 137) // Снять паузу
            assertEquals(listOf(7, 0), requests)
            assertEquals(data.journal, current.value.journal)
        }
    }

    @Test
    fun openViewEditScheduleThenReturnToView() {
        var primary = Color.Transparent
        val saved = mutableListOf<RepeatRule?>()
        Scene(560, 720, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER) {
                primary = MaterialTheme.colorScheme.primary
                Surface {
                    HabitContent(data, id, today, onSave = { _, rule, _, appearance ->
                        assertEquals(design, appearance)
                        saved += rule
                        true
                    }, onPause = { error("pause") }, onToggle = { error("toggle") },
                        onDelete = { error("delete") }, onClose = { error("close") })
                }
            }
        }.use { window ->
            fun button() = requireNotNull(window.box(primary, yFrom = 650))
            // Отметка двенадцать дней назад видна только на годовой схеме.
            val mark = requireNotNull(window.box(PinColors.DoneMark, yFrom = 300, yTo = 425))
            fun marked() = window.has(mark.center.x, mark.center.y, PinColors.DoneMark)
            assertTrue(marked())
            window.click(mark)
            window.click(button())
            assertFalse(marked())
            assertTrue(saved.isEmpty())
            window.click(44, 160) // В исходном ежедневном расписании снимаем понедельник.
            window.click(button())
            assertEquals(listOf(RepeatRule.Weekly(DayOfWeek.entries.toSet() - DayOfWeek.MONDAY)), saved)
            assertTrue(marked())
        }
    }
}
