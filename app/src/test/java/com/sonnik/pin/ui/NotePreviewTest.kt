package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h720dp-xhdpi")
class NotePreviewTest {
    @get:Rule val compose = createAndroidComposeRule<QuickAddActivity>()
    private val navigation = NoteNavigation {}
    private val changes = mutableListOf<NoteEdit>()
    private val opened = mutableListOf<String>()

    private fun preview(body: String, heading: String = "") {
        val entries = listOf(
            EntryEntity("n", "NOTE", "Список", body, createdAt = 1, updatedAt = 1),
            EntryEntity("t", "ONE_TIME", "Краска", dueDay = 20000, createdAt = 1, updatedAt = 1),
            EntryEntity("s", "NOTE", "Вставка", "- [ ] Чужая строка", createdAt = 1, updatedAt = 1),
        )
        val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) { opened.add(it.key) }
        navigation.show("n", heading = heading)
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides access) {
                        Surface { NotesPane(entries, emptyList(), emptyList(), 20000, false, changes::add, { _, _ -> }, files = {}) }
                    }
                }
            }
        }
    }

    @Test fun sectionChecksOnlyItsOwnLineAndKeepsEmbedsReadOnly() {
        val body = "- [ ] Кисть\r\n## Покупки\r\n1. [ ] Кисть\r\n![[Вставка]]\r\n## Дом\r\n- [ ] Кисть"
        preview(body, "Покупки")
        val item = compose.onNode(isToggleable())
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
        item.assertIsOff().performTouchInput { click() }
        item.assertIsOn()
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals(body.replace("1. [ ]", "1. [x]"), changes.single().after.body)
        compose.onNodeWithText("Кисть", useUnmergedTree = true).performTouchInput { click() }
        item.assertIsOff()
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals(body, changes.last().after.body)
    }

    @Test fun linkOpensTaskAndCheckboxStaysInPreview() {
        preview("- [ ] [[tasks/t|Краска]]")
        compose.onNodeWithText("Краска", useUnmergedTree = true).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("tasks/t"), opened)
        val item = compose.onNode(isToggleable())
        item.assertIsOff().performTouchInput { click(center.copy(x = 24.dp.toPx())) }
        item.assertIsOn()
        assertEquals(listOf("tasks/t"), opened)
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals("- [x] [[tasks/t|Краска]]", changes.single().after.body)
    }
}
