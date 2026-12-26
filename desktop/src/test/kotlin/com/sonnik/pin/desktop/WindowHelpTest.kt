package com.sonnik.pin.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.HelpTopic
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import org.junit.Assert.*
import org.junit.Test

class WindowHelpTest {
    @OptIn(InternalComposeUiApi::class)
    @Test fun contextAndF1() {
        for (tab in Tab.entries) {
            assertEquals(tab.name, tab.helpTopic(false, false, false).name)
        }
        assertEquals(HelpTopic.ARCHIVE, Tab.SEARCH.helpTopic(true, false, false))
        assertEquals(HelpTopic.FILES, Tab.TODAY.helpTopic(false, true, false))
        assertEquals(HelpTopic.APPEARANCE, Tab.SETTINGS.helpTopic(false, true, true))
        val parent = WindowHelp()
        val editor = WindowHelp()
        fun press(key: Key, code: Int) = KeyEvent(key, KeyEventType.KeyDown, 0,
            nativeEvent = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, 0, code, AwtKeyEvent.CHAR_UNDEFINED))
        assertFalse(editor.onKey(press(Key.Escape, AwtKeyEvent.VK_ESCAPE)))
        assertFalse(editor.open)
        assertTrue(editor.onKey(press(Key.F1, AwtKeyEvent.VK_F1)))
        assertTrue(editor.open)
        assertFalse(parent.open)
    }

    @Test fun helpStaysAtTopRight() {
        for (width in listOf(480, 1140)) {
            val help = WindowHelp()
            var noticeClicked = false
            var bodyClicked = false
            Scene(width, 480, 1f) {
                PinTheme(dark = width == 480) {
                    CompositionLocalProvider(LocalMainHelp provides help) {
                        MainWindowLayout(Tab.CALENDAR, {}, offline = false, unsaved = false, notices = {
                            if (width == 480) {
                                Box(Modifier.fillMaxWidth().height(80.dp).clickable { noticeClicked = true })
                            }
                        }) {
                            Box(Modifier.fillMaxSize().clickable { bodyClicked = true })
                        }
                    }
                }
            }.use { window ->
                window.click(56, 30) // Раньше «?» был рядом с булавкой.
                assertFalse(help.open)
                if (width == 480) {
                    window.click(width - 110, 20)
                    assertTrue(noticeClicked)
                }
                window.click(width - 28, 20)
                assertTrue("Справка при ширине $width", help.open)
                assertFalse(bodyClicked)
            }
        }
    }
}
