package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Поле в одну строку одной высоты — пустое оно или с текстом. Иначе первый введённый или последний удалённый символ
 * сдвигает всё, что ниже поля в форме. Рисуется без экрана, через тему приложения ([PinTheme]).
 */
class FieldHeightTest {
    private class Form(val fieldHeight: Int, val belowTop: Int)

    /** Поле с подписью и строка под ним — как в формах: высота поля и положение строки ниже. */
    private fun form(text: String, density: Float): Form {
        var fieldHeight = 0
        var belowTop = 0
        val scene = ImageComposeScene(620, 260, Density(density)) {
            PinTheme(dark = false) {
                Column(Modifier.padding(24.dp)) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = {},
                        label = { Text("Что сделать") },
                        singleLine = true,
                        textStyle = fieldTextStyle,
                        modifier = Modifier.fillMaxWidth().onSizeChanged { fieldHeight = it.height },
                    )
                    Text("Когда", Modifier.onGloballyPositioned { belowTop = it.positionInRoot().y.toInt() })
                }
            }
        }
        try {
            scene.render()
            scene.render(1_000_000_000L)
        } finally {
            scene.close()
        }
        return Form(fieldHeight, belowTop)
    }

    @Test
    fun `поле в одну строку одной высоты — пустое оно или с текстом`() {
        // Без стиля поля пустое было на пиксель выше (на масштабе от 150 % — на два), и строка под ним прыгала.
        val texts = listOf("", "о", "Позвонить маме", "о".repeat(80))
        for (density in listOf(1f, 1.25f, 1.5f, 1.75f, 2f)) {
            val scale = "масштаб ${(density * 100).toInt()}%"
            val empty = form("", density)
            for (text in texts.drop(1)) {
                val filled = form(text, density)
                assertEquals("$scale: высота поля с текстом «${text.take(20)}»", empty.fieldHeight, filled.fieldHeight)
                assertEquals("$scale: строка под полем с текстом «${text.take(20)}»", empty.belowTop, filled.belowTop)
            }
        }
    }

    /** Стиль работает, только пока каждое поле в одну строку его передаёт — поэтому проверяются и сами поля в исходниках. */
    @Test
    fun `каждое поле в одну строку получает стиль поля`() {
        val fields = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            Regex("singleLine = true").findAll(text).map { match ->
                val call = text.lastIndexOf("TextField(", match.range.first)
                val next = text.indexOf("TextField(", match.range.first).let { if (it < 0) text.length else it }
                val styled = call >= 0 && text.indexOf("textStyle = fieldTextStyle", call + 1) in (call + 1) until next
                "${file.name}:${text.substring(0, match.range.first).count { it == '\n' } + 1}" to styled
            }
        }.toList()
        assertTrue("в src/main/kotlin не нашлось ни одного поля в одну строку", fields.isNotEmpty())
        assertTrue("поля в одну строку без «textStyle = fieldTextStyle»: ${fields.filter { !it.second }.map { it.first }}", fields.all { it.second })
    }
}
