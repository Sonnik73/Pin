package com.sonnik.pin.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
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
}
