package com.sonnik.pin.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class QuickInputTest {
    @OptIn(ExperimentalComposeUiApi::class, InternalComposeUiApi::class)
    @Test
    fun enterUsesLatestTextBeforeNextFrame() {
        val line = mutableStateOf("Scrollrow2")
        val added = mutableListOf<String>()
        val actions = Actions(quickAdd = { added += it.title })
        Scene(700, 300, 1f) {
            PinTheme {
                CompositionLocalProvider(LocalActions provides actions) {
                    QuickAddField(20_750L, line.value, { line.value = it })
                }
            }
        }.use { window ->
            window.click(260, 30)
            val keyboard = Canvas()
            val typed = AwtKeyEvent(keyboard, AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, '4')
            window.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, '4'.code, nativeEvent = typed))
            assertEquals("Scrollrow24", line.value)
            val enter = AwtKeyEvent(keyboard, AwtKeyEvent.KEY_PRESSED, 0, 0, AwtKeyEvent.VK_ENTER, AwtKeyEvent.CHAR_UNDEFINED)
            window.scene.sendKeyEvent(KeyEvent(Key.Enter, KeyEventType.KeyDown, 0, nativeEvent = enter))
            window.render()
            assertEquals(listOf("Scrollrow24"), added)
            assertEquals("", line.value)
        }
    }
}
