package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.CityToday
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.cityShadow
import com.sonnik.pin.ui.staticColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CityTest {
    @Test
    fun `панорама меняет цвет вместе с палитрой и исчезает в других темах`() {
        val style = mutableStateOf(PinStyle.HACKER)
        val palette = mutableStateOf(ThemePalette.CRYSTAL)
        val dark = mutableStateOf(true)
        Scene(400, 300, 1f) {
            PinTheme(dark.value, palette.value, style.value) {
                CityToday { canvas -> Box(Modifier.fillMaxSize().then(canvas)) }
            }
        }.use { window ->
            for (night in listOf(true, false)) {
                dark.value = night
                val seen = mutableSetOf<Int>()
                for (p in ThemePalette.entries - ThemePalette.DYNAMIC) {
                    palette.value = p
                    // Первый кадр может ещё содержать предыдущую композицию, как после клика в Scene.
                    repeat(2) { window.render() }
                    // Полоса небоскрёбов справа, без интерфейса и текста.
                    val pixels = window.image.getRGB(280, 210, 110, 75, null, 0, 110)
                    assertTrue(p.name, pixels.distinct().size > 100)
                    assertTrue(p.name, seen.add(pixels.contentHashCode()))
                }
            }
            style.value = PinStyle.CLASSIC
            repeat(2) { window.render() }
            val plain = staticColorScheme(palette.value, false).background
            assertTrue(window.has(340, 262, plain))
            assertEquals(1, window.image.getRGB(280, 210, 110, 75, null, 0, 110).distinct().size)
        }
    }

    @Test
    fun `градиент следует за кнопкой и убирается вместе с ней`() {
        val anchor = mutableStateOf<Alignment?>(null)
        Scene(400, 300, 1f) {
            PinTheme(true, ThemePalette.CRYSTAL, PinStyle.HACKER) {
                CityToday { canvas ->
                    Box(Modifier.fillMaxSize().then(canvas)) {
                        anchor.value?.let { Box(Modifier.align(it).size(110.dp, 72.dp).cityShadow()) }
                    }
                }
            }
        }.use { window ->
            fun blue(x: Int): Int = window.image.getRGB(x, 248, 30, 26, null, 0, 30).sumOf { it and 255 }
            fun move(to: Alignment?) {
                anchor.value = to
                repeat(2) { window.render() }
            }
            val left = blue(40)
            val right = blue(330)
            move(Alignment.BottomEnd)
            assertTrue(blue(330) < right / 2)
            assertEquals(left, blue(40))
            move(Alignment.BottomStart)
            assertEquals(right, blue(330))
            assertTrue(blue(40) < left / 2)
            move(null)
            assertEquals(left, blue(40))
        }
    }
}
