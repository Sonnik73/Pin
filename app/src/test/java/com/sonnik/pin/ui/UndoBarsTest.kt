package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Плашки отмены ([UndoBars]): «Отменить» возвращает выполненную задачу, «Вернуть» — закрытую как «Не получилось»; новая
 * плашка заменяет прежнюю; ушедшая сама (истекла) снимает запрос без отмены.
 *
 * Тест по требованию, в общий прогон не входит — как [PersonTasksTest] (экранные тесты Robolectric мешают друг другу
 * в одном JVM): `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.UndoBarsTest"`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class UndoBarsTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    @Test
    fun `плашки отмены — «Отменить» и «Вернуть» исполняются, новая заменяет прежнюю, истёкшая снимает запрос`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val snackbar = SnackbarHostState()
        val done = mutableStateOf<Undo?>(null)
        val failed = mutableStateOf<Undo?>(null)
        val undone = mutableListOf<Undo>()
        val returned = mutableListOf<Undo>()
        val shown = mutableListOf<Boolean>()
        compose.activity.setContent {
            PinTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        SnackbarHost(snackbar)
                        UndoBars(
                            done.value, failed.value, snackbar,
                            onUndoDone = { undone += it }, onUndoFailed = { returned += it }, onShown = { shown += it },
                        )
                    }
                }
            }
        }

        // Отметили задачу — плашка «Выполнено · Отменить»; нажали — задача возвращена, запрос снят.
        compose.runOnIdle { done.value = Undo("1", "Помыть машину") }
        compose.onNodeWithText("Выполнено: Помыть машину").assertIsDisplayed()
        compose.onNodeWithText("Отменить").performClick()
        compose.waitForIdle()
        assertEquals(listOf(Undo("1", "Помыть машину")), undone)
        assertEquals(listOf(true), shown)
        compose.onAllNodesWithText("Отменить").assertCountEquals(0)

        // Отметили другую, не дождавшись, и тут же третью: прежнюю плашку заменяет только последняя просьба.
        compose.runOnIdle { done.value = Undo("2", "Звонок") }
        compose.onNodeWithText("Выполнено: Звонок").assertIsDisplayed()
        compose.runOnIdle { done.value = Undo("3", "Купить хлеб") }
        compose.onNodeWithText("Выполнено: Купить хлеб").assertIsDisplayed()
        compose.onAllNodesWithText("Выполнено: Звонок").assertCountEquals(0)

        // Плашка истекла — запрос снят, отмены не было.
        compose.mainClock.advanceTimeBy(6_000)
        compose.waitForIdle()
        assertEquals(2, shown.count { it })
        assertEquals(1, undone.size)
        compose.onAllNodesWithText("Выполнено: Купить хлеб").assertCountEquals(0)

        // Закрыли разовую задачу как «Не получилось» — «Вернуть» возвращает её.
        compose.runOnIdle { failed.value = Undo("4", "Позвонить маме") }
        compose.onNodeWithText("Не выполнено: Позвонить маме").assertIsDisplayed()
        compose.onNodeWithText("Вернуть").performClick()
        compose.waitForIdle()
        assertEquals(listOf(Undo("4", "Позвонить маме")), returned)
        assertEquals(listOf(false), shown.filter { !it })
        compose.onAllNodesWithText("Вернуть").assertCountEquals(0)
    }
}
