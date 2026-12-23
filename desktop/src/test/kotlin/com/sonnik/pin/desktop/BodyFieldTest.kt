package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Test

class BodyFieldTest {
    @Test
    fun `обе кнопки работают без списка людей и оставляют курсор после маркера`() {
        val body = mutableStateOf(TextFieldValue(""))
        Scene(560, 420, 1f) {
            PinTheme(dark = true) {
                Column {
                    BodyField(
                        body = { body.value }, onBody = { body.value = it }, who = emptyList(),
                        onAssignAtCursor = {}, onAssignLine = { _, _ -> }, onPickLine = {}, onOpenPerson = {},
                    )
                }
            }
        }.use { screen ->
            screen.click(500, 24)
            assertEquals(TextFieldValue("- ", TextRange(2)), body.value)
            screen.click(390, 24)
            assertEquals(TextFieldValue("- [ ] ", TextRange(6)), body.value)
            screen.click(390, 24)
            assertEquals(TextFieldValue("- [ ] ", TextRange(6)), body.value)
        }
    }
}
