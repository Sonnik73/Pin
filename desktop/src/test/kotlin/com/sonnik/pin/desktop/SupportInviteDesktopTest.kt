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
    @Test fun onlyExplicitClicksOpenLinks() {
        val opened = mutableListOf<String>()
        var closed = 0
        var later = 0
        Scene(810, 550, 1f) {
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
            window.click(500, 431)
            assertEquals(1, later)
            assertEquals(0, closed)
            window.click(310, 431)
            assertEquals(1, closed)
            assertTrue(opened.isEmpty())
            window.click(405, 296)
            assertEquals(listOf(PIN_REPOSITORY), opened)
            window.click(405, 356)
            assertEquals(listOf(PIN_REPOSITORY, TELEGRAM_CHANNEL), opened)
            assertEquals(3, closed)
            assertEquals(1, later)
        }
    }
}
