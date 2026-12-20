package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorTagsTest {
    @Test
    fun `выбор тегов открывается, применяется по Готово и отменяется щелчком мимо`() {
        val tags = mutableStateOf("")
        Scene(560, 600, 1f) {
            PinTheme(dark = false) {
                Column { EditorTags(tags.value, listOf("дом", "работа", "покупки")) { tags.value = it } }
            }
        }.use { f ->
            fun open() = f.click(500, 35)
            fun done() = f.click(470, 322)
            fun row(index: Int) = f.click(315, 177 + index * 46)

            // В 1.25 падала уже отрисовка панели при первом щелчке.
            open()
            row(0)
            row(1)
            assertEquals("", tags.value)
            done()
            assertEquals("дом, работа", tags.value)

            open()
            row(0)
            f.click(90, 400)
            assertEquals("дом, работа", tags.value)
            open()
            row(1)
            done()
            assertEquals("дом", tags.value)
        }
    }

    @Test
    @OptIn(InternalComposeUiApi::class)
    fun `в маленьком окне поиск с клавиатуры находит тег за пределами видимых строк`() {
        val tags = mutableStateOf("")
        val known = (1..200).map { "тег$it" } + "zebra"
        Scene(420, 360, 1f) {
            PinTheme(dark = false) {
                Column { EditorTags(tags.value, known) { tags.value = it } }
            }
        }.use { f ->
            f.click(365, 35) // Выбрать теги
            f.click(190, 60) // Поиск
            val typed = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, 'z')
            f.scene.sendKeyEvent(KeyEvent(Key.Z, KeyEventType.Unknown, 'z'.code, nativeEvent = typed))
            f.render()
            f.render()
            f.click(220, 231) // #zebra под кнопкой «Создать #z»
            f.click(340, 284) // Готово
            assertEquals("zebra", tags.value)
        }
    }
}
