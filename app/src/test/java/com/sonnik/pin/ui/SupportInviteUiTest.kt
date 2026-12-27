package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w320dp-h568dp-xhdpi")
class SupportInviteUiTest {
    @get:Rule val compose = createAndroidComposeRule<QuickAddActivity>()
    private val saved = mutableMapOf<String, String>()
    private var day = 50L
    private var foreground by mutableStateOf(false)
    private var ready by mutableStateOf(true)
    private var generation by mutableIntStateOf(0)
    private val opened = mutableListOf<String>()
    private var browser = true

    private fun start() {
        saved[SupportInvite.KEY] = SupportInvite.later(day - 1)
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    key(generation) {
                        val planner = remember { PlannerOptions({ saved[it].orEmpty() }, { k, v -> saved[k] = v }) }
                        CompositionLocalProvider(LocalPlanner provides planner) {
                            SupportInvitation(ready, foreground, { day }) { opened.add(it); browser }
                        }
                    }
                }
            }
        }
    }

    private fun enter(restart: Boolean = false) {
        compose.runOnIdle {
            if (restart) generation++
            foreground = true
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1600)
        compose.waitForIdle()
    }

    private fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().assertIsDisplayed().performClick()

    @Test fun builtInHolidaysAndDeletedItemsDoNotStartTheCounter() {
        val defaults = Holidays.RU.map {
            EntryEntity(it.entryId, EntryType.HOLIDAY.name, it.title, createdAt = 1, updatedAt = 1)
        }
        val note = EntryEntity("n", EntryType.NOTE.name, "Заметка", createdAt = 1, updatedAt = 1)
        val person = PersonEntity("p", "Анна", "", createdAt = 1, updatedAt = 1)
        val list = ListEntity("l", "Дом", "", createdAt = 1, updatedAt = 1)
        assertFalse(hasPersonalContent(defaults, emptyList(), emptyList()))
        assertFalse(hasPersonalContent(defaults + note.copy(deleted = true),
            listOf(person.copy(deleted = true)), listOf(list.copy(deleted = true))))
        assertTrue(hasPersonalContent(defaults + note, emptyList(), emptyList()))
        assertTrue(hasPersonalContent(defaults + note.copy(type = EntryType.HOLIDAY.name), emptyList(), emptyList()))
        assertTrue(hasPersonalContent(defaults, listOf(person), emptyList()))
        assertTrue(hasPersonalContent(defaults, emptyList(), listOf(list)))
    }

    @Test fun interruptionBeforeShowingDoesNotConsumeInvitation() {
        start()
        compose.waitForIdle()
        // waitForIdle с автоматическими часами может промотать паузу показа целиком.
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnUiThread { foreground = true }
            compose.mainClock.advanceTimeBy(400)
            compose.runOnUiThread { ready = false }
            compose.mainClock.advanceTimeBy(1600)
        } finally {
            compose.mainClock.autoAdvance = true
        }
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        assertEquals(SupportInvite.later(day - 1), saved[SupportInvite.KEY])
        ready = true
        enter()
        compose.onNodeWithText("Нравится Pin?").assertIsDisplayed()
        assertTrue(opened.isEmpty())
    }

    @Test
    @Config(qualifiers = "ru-w320dp-h480dp-mdpi")
    fun allActionsFitWithCatHeader() {
        start()
        enter()
        val scroll = compose.onNode(hasScrollAction() and hasAnyDescendant(hasText("Нравится Pin?")))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals(0f, scroll.maxValue(), 0f)
        listOf("Нравится Pin?", "Поставить звезду на GitHub", "Подписаться на Telegram-канал",
            "Вступить в Telegram-группу", "Никогда", "Позже", "Напомнить завтра")
            .forEach { compose.onNodeWithText(it).assertIsDisplayed() }
        assertTrue(opened.isEmpty())
    }

    @Test fun laterSurvivesRestartThenNeverStopsReminders() {
        start()
        compose.mainClock.advanceTimeBy(1600)
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        ready = false
        enter()
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        ready = true
        enter()
        compose.onNodeWithText("Нравится Pin?").assertIsDisplayed()
        tap("Позже")
        enter(restart = true)
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        day++
        enter(restart = true)
        tap("Никогда")
        day += 10
        enter(restart = true)
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        assertTrue(opened.isEmpty())
    }

    private fun follow(label: String, url: String) {
        start()
        enter()
        browser = false
        tap(label)
        compose.onNodeWithText("Не удалось открыть браузер").assertExists()
        browser = true
        tap(label)
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        day++
        enter(restart = true)
        compose.onNodeWithText("Нравится Pin?").assertDoesNotExist()
        assertEquals(listOf(url, url), opened)
    }

    @Test fun githubStopsReminders() = follow("Поставить звезду на GitHub", "https://github.com/Sonnik73/Pin")
    @Test fun telegramStopsReminders() = follow("Подписаться на Telegram-канал", "https://t.me/PinPlannerApp")
    @Test fun groupStopsReminders() = follow("Вступить в Telegram-группу", "https://t.me/PinPlannerChat")

    @Test fun settingsOnlySuppressAfterSuccessfulVisitToRepoOrChannel() {
        for (url in listOf(PIN_REPOSITORY, TELEGRAM_CHANNEL)) {
            val planner = PlannerOptions()
            planner.openSupportLink(TELEGRAM_GROUP) { true }
            planner.openSupportLink(url) { false }
            assertEquals("", planner[SupportInvite.KEY])
            planner.openSupportLink(url) { true }
            assertEquals(SupportInvite.CLOSED, planner[SupportInvite.KEY])
        }
    }
}
