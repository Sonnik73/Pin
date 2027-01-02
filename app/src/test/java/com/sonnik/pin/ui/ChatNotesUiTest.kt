package com.sonnik.pin.ui

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.ChatNote
import com.sonnik.pin.data.ChatNotes
import com.sonnik.pin.data.ChatNotesTest
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.engine.peopleTxtExample
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h720dp-xhdpi")
class ChatNotesUiTest {
    @get:Rule val compose = createAndroidComposeRule<QuickAddActivity>()

    private fun clipboard() = compose.runOnIdle {
        compose.activity.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.text?.toString()
    }

    @Test fun previewBeforeSavingAndLocalLinksOnlyAfterSelection() {
        val saved = mutableListOf<ChatNote>()
        val task = EntryEntity("my-task", "ONE_TIME", "Встреча в сервисе", createdAt = 1, updatedAt = 1,
            completedDay = java.time.LocalDate.parse("2026-11-04").toEpochDay())
        val archive = ChatNotesTest.archive()
        var done = false
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    ChatNotesButton(listOf(task), emptyList(), { saved.addAll(it); it.size }, { done = true }) { picked ->
                        { picked { archive.inputStream() } }
                    }
                }
            }
        }
        fun preview() {
            compose.onNodeWithText("Заметки из переписки").performClick()
            compose.onNodeWithText("Скопировать запрос").performClick()
            assertEquals(ChatNotes.prompt, clipboard())
            compose.onNodeWithText("Выбрать ZIP").assertIsDisplayed().performClick()
            // Чтение ZIP и поиск задач завершаются в разных фоновых очередях.
            // Как в EntryListTest, доставляем ответы в главную очередь Robolectric между кадрами.
            compose.waitUntil(10_000) {
                shadowOf(Looper.getMainLooper()).idle()
                compose.onAllNodes(hasText("Добавить заметки") or hasText("Не удалось прочитать", substring = true))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Добавить заметки").assertIsDisplayed()
            compose.onNodeWithText("Ролик").assertIsDisplayed()
            assertTrue(saved.isEmpty())
        }
        preview()
        compose.onNodeWithText("Отмена").performClick()
        assertFalse(done)
        preview()
        compose.onNode(isToggleable()).assertIsOff().performClick()
        compose.onNodeWithText(task.title, substring = true).assertExists()
        compose.onAllNodesWithText("tasks/my-task", substring = true).assertCountEquals(0)
        compose.onNodeWithText("Добавить заметки").performClick()
        compose.onNodeWithText("Готово").performClick()
        compose.waitForIdle()
        assertTrue(done)
        assertTrue(saved.single().draft.body.contains("[[tasks/my-task|Встреча в сервисе]]"))
        assertEquals(ChatNotes.prompt, clipboard())
    }

    @Test fun peopleExampleCopiesOnlyTwoLines() {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { HelpDialog(HelpTopic.PEOPLE, false) {} } }
        }
        compose.onNodeWithText("Скопировать пример TXT").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(peopleTxtExample, clipboard())
    }
}
