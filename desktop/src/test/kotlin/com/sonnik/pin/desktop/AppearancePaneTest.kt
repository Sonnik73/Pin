package com.sonnik.pin.desktop

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.DayProgress
import com.sonnik.pin.ui.ProgressLayout
import com.sonnik.pin.ui.TodayProgress
import com.sonnik.pin.ui.AppearanceFields
import com.sonnik.pin.ui.ThemeMode
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppearancePaneTest {
    @Test
    fun `кнопка в шапке вкладки меняет форму вместе с темой и остаётся доступной`() {
        val style = mutableStateOf(PinStyle.HACKER)
        val palette = ThemePalette.CRYSTAL
        var adds = 0
        Scene(380, 90, 2f) {
            PinTheme(dark = true, palette = palette, style = style.value) {
                PaneHeader("Планы", null, "План") { adds++ }
            }
        }.use { window ->
            val fill = palette.darkPrimary
            for (theme in PinStyle.entries + PinStyle.HACKER) {
                style.value = theme
                repeat(2) { window.render() }
                val button = checkNotNull(window.box(fill))
                val d = window.dp(3f)
                val corners = listOf(
                    window.has(button.left + d, button.top + d, fill),
                    window.has(button.right - d, button.top + d, fill),
                    window.has(button.left + d, button.bottom - d, fill),
                    window.has(button.right - d, button.bottom - d, fill),
                )
                val expected = when (theme) {
                    PinStyle.HACKER -> listOf(true, false, false, true)
                    PinStyle.NOTEBOOK -> List(4) { true }
                    else -> List(4) { false }
                }
                assertEquals(theme.name, expected, corners)
                val inset = window.dp(5f)
                assertEquals(theme.name, theme in listOf(PinStyle.NORTH, PinStyle.NOTEBOOK, PinStyle.HACKER),
                    window.has(button.left + inset, button.top + inset, fill))
            }
            window.click(checkNotNull(window.box(fill)))
            assertEquals(1, adds)
        }
    }

    @Test
    fun `шкала Хакера показывает выбранный акцент и заполняется при завершении дел`() {
        for (palette in listOf(ThemePalette.PHANTOM, ThemePalette.OVERDRIVE, ThemePalette.STEEL)) {
            val progress = mutableStateOf(DayProgress(1, 5))
            Scene(300, 184, 1f) {
                PinTheme(dark = true, palette = palette, style = PinStyle.HACKER) {
                    TodayProgress(progress.value, ProgressLayout.SIDE)
                }
            }.use { window ->
                fun pixels() = (0 until 150).sumOf { x ->
                    (0 until 150).count { y -> window.has(x, y, palette.darkPrimary) }
                }
                val before = pixels()
                assertTrue(palette.name, before > 0)
                progress.value = DayProgress(5, 5)
                repeat(6) { window.render() }
                assertTrue(palette.name, pixels() > before)
            }
        }
    }

    @Test
    fun `переключение вкладок и выбор палитры не меняют тему`() {
        val style = mutableStateOf(PinStyle.ENAMEL)
        val palette = mutableStateOf(ThemePalette.PIN)
        Scene(740, 720, 1f) {
            PinTheme(dark = false, palette = palette.value, style = style.value) {
                AppearanceFields(
                    ThemeMode.LIGHT, false, 100,
                    palettes = ThemePalette.entries - ThemePalette.DYNAMIC,
                    baseColors = { staticColorScheme(it, false) },
                    onStyle = { style.value = it }, onPalette = { palette.value = it },
                    onMode = {}, onBlack = {}, onScale = {},
                ) {}
            }
        }.use { window ->
            window.click(260, 155) // Вторая тема — «Север».
            assertEquals(PinStyle.NORTH, style.value)
            assertEquals(ThemePalette.PIN, palette.value)
            window.click(550, 24)
            window.click(190, 96) // Вторая схема — «Сталь».
            assertEquals(ThemePalette.STEEL, palette.value)
            assertEquals(PinStyle.NORTH, style.value)
            window.click(160, 24)
            window.click(260, 222)
            assertEquals(PinStyle.NOTEBOOK, style.value)
            assertEquals(ThemePalette.STEEL, palette.value)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun `из оформления можно вернуться стрелкой и клавишей Esc`() {
        var back = 0
        Scene(600, 540, 1f) {
            PinTheme(dark = true) { AppearancePane { back++ } }
        }.use { window ->
            val esc = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, 0, AwtKeyEvent.VK_ESCAPE, '\u001b')
            window.scene.sendKeyEvent(KeyEvent(Key.Escape, KeyEventType.KeyDown, 27, nativeEvent = esc))
            assertEquals(1, back)
            window.click(32, 36)
            assertEquals(2, back)
        }
    }
}
