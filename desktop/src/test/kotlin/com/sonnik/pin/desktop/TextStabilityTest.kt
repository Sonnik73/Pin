package com.sonnik.pin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import org.jetbrains.skia.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Текст в поле ввода не «плывёт» при наборе: слово рисуется попиксельно одинаково, где бы ни стояло.
 * Рисуется без экрана, через тему приложения ([PinTheme]) и обычное поле — как в редакторе.
 */
class TextStabilityTest {
    private val word = "текст"

    private fun lum(c: Int): Double {
        val r = (c shr 16) and 255
        val g = (c shr 8) and 255
        val b = c and 255
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    @Composable
    private fun invisibleChrome() = OutlinedTextFieldDefaults.colors(
        unfocusedBorderColor = Color.Transparent,
        focusedBorderColor = Color.Transparent,
        unfocusedContainerColor = Color.Transparent,
        focusedContainerColor = Color.Transparent,
        cursorColor = Color.Transparent,
    )

    /** «Чернота» пикселей сцены, где набран [text]: рамка поля и курсор невидимы, фон белый. */
    private fun ink(text: String, density: Float): Array<DoubleArray> {
        val scene = ImageComposeScene(800, 160, Density(density)) {
            PinTheme(dark = false) {
                Box(Modifier.fillMaxSize().background(Color.White).padding(start = 20.dp, top = 12.dp)) {
                    OutlinedTextField(
                        value = TextFieldValue(text),
                        onValueChange = {},
                        singleLine = true,
                        textStyle = LocalTextStyle.current,
                        colors = invisibleChrome(),
                        modifier = Modifier.width(560.dp),
                    )
                }
            }
        }
        try {
            scene.render()
            val image = scene.render(1_000_000_000L)
            val bitmap = Bitmap()
            bitmap.allocN32Pixels(image.width, image.height, false)
            check(image.readPixels(bitmap)) { "readPixels failed" }
            return Array(image.height) { y -> DoubleArray(image.width) { x -> 255.0 - lum(bitmap.getColor(x, y)) } }
        } finally {
            scene.close()
        }
    }

    /** Насколько картинка слова отличается от первого кадра: слово прижато к правому краю набранного текста, сдвиг — только на целые пиксели. */
    private fun differenceFromFirst(inks: List<Array<DoubleArray>>): List<Double> {
        // У поля нет onTextLayout: границы текста ищем по черноте. Слово во всех кадрах одно и то же — берём его ширину из первого.
        val bounds = inks.map { ink -> ink[0].indices.filter { x -> ink.any { r -> r[x] > 8.0 } } }
        val wordWidth = bounds[0].last() - bounds[0].first() + 1
        val rows = inks[0].indices.filter { y -> inks[0][y].any { it > 8.0 } }
        val top = rows.min()
        val bottom = rows.max() + 1
        val crops = inks.mapIndexed { i, ink ->
            // По три пикселя запаса слева (там хвост чужой буквы) и справа.
            Array(bottom - top) { y -> DoubleArray(wordWidth + 7) { x -> ink[top + y][bounds[i].last() - wordWidth - 3 + x] } }
        }
        val first = crops[0]
        assertTrue("слово не нарисовано", first.sumOf { r -> r.sum() } > 1000.0)
        val firstInk = first.sumOf { r -> r.sum() }
        return crops.drop(1).map { crop ->
            (-3..3).minOf { shift ->
                var diff = 0.0
                for (y in first.indices) {
                    for (x in 6 until first[y].size - 3) {
                        val cx = x + shift
                        diff += abs(first[y][x] - (if (cx in crop[y].indices) crop[y][cx] else 0.0))
                    }
                }
                diff / firstInk
            }
        }
    }

    @Test
    fun `при наборе текст не плывёт — буквы на целых пикселях`() {
        // Перед словом дописывают одну, две… пять букв. Без правки слово менялось в среднем на 13–30 % своей «черноты»
        // (200 % и 100 % масштаба), с правкой — попиксельно одинаково.
        for (density in listOf(1f, 1.25f, 1.5f, 1.75f, 2f)) {
            val frames = (0..5).map { k -> ink("l".repeat(k) + word, density) }
            val scale = "масштаб ${(density * 100).toInt()}%"
            // Кадры отличаются: с каждой дописанной буквой текст шире — значит, набор действительно нарисован.
            val widths = frames.map { frame -> frame[0].indices.count { x -> frame.any { r -> r[x] > 8.0 } } }
            assertTrue("$scale: кадры не отличаются", widths.zipWithNext().all { (a, b) -> a < b })
            for (d in differenceFromFirst(frames)) assertEquals("$scale: слово изменилось", 0.0, d, 1e-6)
        }
    }
}
