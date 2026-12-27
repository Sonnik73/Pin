package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import com.sonnik.pin.engine.*
import com.sonnik.pin.ui.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class SupportInviteDesktopTest {
    @Test fun onlyExplicitClicksOpenLinks() = checkActions(810, 550)
    @Test fun smallWindow() = checkActions(320, 480)

    private fun checkActions(width: Int, height: Int) {
        val opened = mutableListOf<String>()
        var closed = 0
        var later = 0
        Scene(width, height, 1f) {
            PinTheme(dark = true, palette = ThemePalette.CRYSTAL, style = PinStyle.HACKER) {
                Surface(Modifier.fillMaxSize()) {
                    Dialog(onDismissRequest = {}) {
                        SupportInviteCard({ opened.add(it) }, { later++ }, { closed++ })
                    }
                }
            }
        }.use { window ->
            // Неоновый кот справа от заголовка декоративный, щелчок по нему ничего не открывает.
            val cat = requireNotNull(window.box(ThemePalette.CRYSTAL.darkPrimary, 70, 185))
            assertTrue(cat.left > window.image.width / 2 && cat.height > 30)
            window.click(cat)
            assertTrue(opened.isEmpty())
            assertEquals(0, later)
            assertEquals(0, closed)
            val center = width / 2
            val actions = height / 2 + 165
            window.click(center + 75, actions)
            assertEquals(1, later)
            assertEquals(0, closed)
            window.click(center - 75, actions)
            assertEquals(1, closed)
            assertTrue(opened.isEmpty())
            window.click(center, height / 2)
            assertEquals(listOf(PIN_REPOSITORY), opened)
            window.click(center, height / 2 + 52)
            assertEquals(listOf(PIN_REPOSITORY, TELEGRAM_CHANNEL), opened)
            window.click(center, height / 2 + 104)
            assertEquals(listOf(PIN_REPOSITORY, TELEGRAM_CHANNEL, TELEGRAM_GROUP), opened)
            assertEquals(4, closed)
            assertEquals(1, later)
        }
    }
}
