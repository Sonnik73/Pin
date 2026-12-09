package com.sonnik.pin.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Вкладка помнит своё состояние, пока открыта другая вкладка или экран поверх (держатель состояния в AppRoot): календарь,
 * с которого ушли не с сегодняшнего месяца, возвращается на тот же месяц — и после другой вкладки, и после настроек.
 * Проверяется на настоящем приложении, как [LaunchIntentTest]: здесь важно, что вкладки уходят из композиции целиком.
 *
 * Тест по требованию, в общий прогон не входит — запускается один, как [PersonTasksTest] (экранные тесты Robolectric
 * с настоящим приложением мешают друг другу в одном JVM):
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.TabStateTest"`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class TabStateTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    /** Пункт нижней панели — единственный «Сегодня» с состоянием «выбран». */
    private val selectable = SemanticsMatcher("выбираемый") { it.config.contains(SemanticsProperties.Selected) }

    private fun tab(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, title: String) =
        compose.onNode(hasText(title) and selectable)

    /** Кнопка «Сегодня» в календаре: появляется, только когда календарь ушёл с сегодняшнего месяца или дня. */
    private fun backToToday(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>) =
        compose.onAllNodes(hasText("Сегодня") and SemanticsMatcher("не выбираемый") { !it.config.contains(SemanticsProperties.Selected) })

    @Test
    fun `вкладка помнит месяц календаря, пока открыта другая вкладка или экран поверх`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)

        // Приложение рисует вкладки, когда данные загружены; на медленной машине это дольше, чем занимает запуск правила.
        val calendarTab = hasText("Календарь") and selectable
        compose.waitUntil(15_000) { compose.onAllNodes(calendarTab).fetchSemanticsNodes().isNotEmpty() }

        tab(compose, "Календарь").performClick()
        compose.onNodeWithContentDescription("Следующий месяц").assertExists()
        // На сегодняшнем месяце кнопки «Сегодня» в календаре нет.
        backToToday(compose).assertCountEquals(0)

        compose.onNodeWithContentDescription("Следующий месяц").performClick()
        backToToday(compose).assertCountEquals(1)

        // Другая вкладка: календарь ушёл из композиции целиком.
        tab(compose, "Сегодня").performClick()
        compose.onAllNodesWithContentDescription("Следующий месяц").assertCountEquals(0)

        // Вернулись — тот же месяц.
        tab(compose, "Календарь").performClick()
        compose.onNodeWithContentDescription("Следующий месяц").assertExists()
        backToToday(compose).assertCountEquals(1)

        // Экран поверх вкладок — то же: вернувшись из настроек, календарь стоит на том же месяце.
        compose.onNodeWithContentDescription("Настройки").performClick()
        compose.onAllNodesWithContentDescription("Следующий месяц").assertCountEquals(0)
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onNodeWithContentDescription("Следующий месяц").assertExists()
        backToToday(compose).assertCountEquals(1)

        // А кнопка «Сегодня» в календаре возвращает на сегодняшний месяц.
        backToToday(compose).onFirst().performClick()
        backToToday(compose).assertCountEquals(0)
    }
}
