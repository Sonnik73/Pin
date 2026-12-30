package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.ui.ContactFields
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class SpouseSearchTest {
    @Test
    @OptIn(InternalComposeUiApi::class)
    fun `поиск супруга не меняет пару до выбора и находит человека за пределами видимых строк`() {
        fun person(id: String, name: String) = PersonEntity(id, name, "OTHER", createdAt = 1, updatedAt = 1)
        val people = List(100) { person("id$it", "Виктор $it") } +
            listOf(person("a", "Алёна Никитина"), person("b", "Алёна Смирнова"))
        val original = ContactDraft(spouseName = "Виктор 5", spouseId = "id5")
        val draft = mutableStateOf(original)
        Scene(520, 510, 1.25f) {
            PinTheme(dark = true) {
                Column {
                    val choice = draft.value.match(people, "id10", "Виктор 10")
                    ContactFields(people, "id10", draft.value, choice, fieldTextStyle) { draft.value = it }
                }
            }
        }.use { f ->
            fun key(key: Key, code: Int) {
                for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) {
                    val event = if (type == KeyEventType.KeyDown) AwtKeyEvent.KEY_PRESSED else AwtKeyEvent.KEY_RELEASED
                    val input = AwtKeyEvent(Canvas(), event, 0, 0, code, AwtKeyEvent.CHAR_UNDEFINED)
                    f.scene.sendKeyEvent(KeyEvent(key, type, 0, nativeEvent = input))
                    f.render()
                }
                f.render()
            }
            fun search(query: String) {
                f.click(f.dp(493f), f.dp(34f))
                for (ch in query) {
                    val typed = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                    f.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = typed))
                    f.render()
                }
                f.render()
            }
            search("смир")
            key(Key.Escape, AwtKeyEvent.VK_ESCAPE)
            assertEquals(original, draft.value)
            search("ален смир")
            assertEquals(original, draft.value)
            key(Key.Enter, AwtKeyEvent.VK_ENTER)
            assertEquals(original.copy(spouseId = "b", spouseName = "Алёна Смирнова"), draft.value)
        }
    }
}
