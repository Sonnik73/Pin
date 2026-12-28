package com.sonnik.pin.ui

import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.NoteDraft
import com.sonnik.pin.data.NoteEdit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
    fun notesRespectSystemBars() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Заметки") and selectable).fetchSemanticsNodes().isNotEmpty() }
        tab(compose, "Заметки").performClick()
        // У Robolectric по умолчанию системные панели могут иметь нулевую высоту.
        val top = 108
        val side = 72
        fun checkHeader(action: String) {
            compose.runOnIdle {
                val root = compose.activity.findViewById<android.view.View>(android.R.id.content)
                val bars = WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, top, 0, 0))
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(side, 0, 0, 0))
                    .build()
                ViewCompat.dispatchApplyWindowInsets(root, bars)
            }
            val bounds = compose.onNodeWithContentDescription(action).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("$action: $bounds", bounds.top >= top && bounds.left >= side)
        }
        checkHeader("Разделы и папки")
        compose.onNodeWithText("Граф").performClick()
        checkHeader("Назад")
        compose.onNodeWithText("Фильтры графа").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("+ Заметка").performClick()
        checkHeader("К списку заметок")
    }

    @Test
    fun systemBackRetracesNoteLinks() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Заметки") and selectable).fetchSemanticsNodes().isNotEmpty() }
        tab(compose, "Заметки").performClick()
        compose.onNodeWithText("+ Заметка").assertIsDisplayed()
        compose.runOnIdle {
            val model = ViewModelProvider(compose.activity)[PinViewModel::class.java]
            model.saveNote(NoteEdit("sizes", null, NoteDraft("Обмеры", "Ширина 120 см")))
            model.saveNote(NoteEdit("kitchen", null, NoteDraft("Кухня", "[[notes/sizes|К размерам]]")))
            model.saveNote(NoteEdit("flat", null, NoteDraft("Квартира", "[[notes/kitchen|К кухне]]")))
        }
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Квартира")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Квартира").performClick()
        fun follow(label: String) = compose.onNodeWithText(label, useUnmergedTree = true).performTouchInput { click() }
        fun back() = compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        follow("К кухне")
        follow("К размерам")
        compose.onNodeWithText("Ширина 120 см").assertIsDisplayed()
        back()
        compose.onNodeWithContentDescription("Назад").assertIsDisplayed()
        compose.onNodeWithText("К размерам").assertIsDisplayed()
        back()
        compose.onNodeWithContentDescription("К списку заметок").assertIsDisplayed()
        compose.onNodeWithText("К кухне").assertIsDisplayed()
        back()
        compose.onNodeWithText("+ Заметка").assertIsDisplayed()
    }

    @Test
    fun notePauseThenFollowSuggestionAndBacklink() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Заметки") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[PinViewModel::class.java] }
        tab(compose, "Заметки").performClick()
        compose.onNodeWithText("+ Заметка").performClick()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("Смета")
        fields[1].performTextReplacement("## Материалы\nКраска")
        // Сворачивание не уничтожает композицию. В базе уже должна быть последняя правка.
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
        compose.waitUntil(15_000) {
            // На паузе нет перерисовок, Room и ViewModel завершают работу через очередь главного потока.
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            model.ui.value?.entries?.values?.any { it.title == "Смета" && it.body.endsWith("Краска") } == true
        }
        compose.activityRule.scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
        compose.onNodeWithContentDescription("К списку заметок").performClick()
        compose.onNodeWithText("+ Заметка").performClick()
        fields[0].performTextReplacement("Ремонт")
        fields[1].performTextReplacement("См. [[Смет")
        compose.onNodeWithText("Заметки · Смета").performClick()
        compose.onNodeWithText("Просмотр").performClick()
        compose.onNodeWithText("См. Смета").assertIsDisplayed()
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("▸ Связи · 1")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("▸ Связи · 1").performClick()
        compose.onNodeWithText("↗ Заметки · Смета").performClick()
        compose.onNodeWithText("Краска").assertIsDisplayed()
        compose.onNodeWithText("Обратные ссылки · 1").assertIsDisplayed()
        compose.onNodeWithText("↙ Заметки · Ремонт").performClick()
        compose.onNodeWithText("См. Смета").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Краска").assertIsDisplayed()
        compose.onNodeWithContentDescription("Быстрый переход").performClick()
        compose.onNodeWithText("Название, текст или папка").performTextReplacement("См.")
        compose.onNodeWithText("Ремонт").performClick()
        compose.onNodeWithText("См. Смета").assertIsDisplayed()
    }

    @Test
    fun jumpToHeadingAndReturnFromProperties() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Заметки") and selectable).fetchSemanticsNodes().isNotEmpty() }
        tab(compose, "Заметки").performClick()
        compose.onNodeWithText("+ Заметка").performClick()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("Сад")
        fields[1].performTextReplacement("# Весна\n" + "Строка\n".repeat(54) + "## Лето\nПолив")
        compose.onNodeWithText("Просмотр").performClick()
        compose.onNodeWithContentDescription("Оглавление").performClick()
        compose.onAllNodes(hasText("Лето"))[1].performClick()
        compose.onNodeWithText("Полив").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ещё").performClick()
        compose.onNodeWithText("Свойства").performClick()
        compose.onNodeWithText("Готово").performClick()
        compose.onNodeWithText("Полив").assertIsDisplayed()
    }

    @Test
    fun notesArchiveAndRestore() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Заметки") and selectable).fetchSemanticsNodes().isNotEmpty() }
        tab(compose, "Заметки").performClick()
        compose.onNodeWithText("+ Заметка").performClick()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("Покупки")
        fields[1].performTextReplacement("- [ ] Краска")
        compose.onNodeWithText("Просмотр").performClick()
        compose.onNodeWithText("Краска").assertIsDisplayed()
        compose.onNodeWithContentDescription("Ещё").performClick()
        compose.onNodeWithText("В архив").performClick()
        compose.onNodeWithContentDescription("Разделы и папки").performClick()
        compose.onNodeWithText("Архив").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Покупки")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Покупки").performClick()
        compose.onNodeWithContentDescription("Ещё").performClick()
        compose.onNodeWithText("Из архива").performClick()
        compose.onNodeWithContentDescription("Разделы и папки").performClick()
        compose.onNodeWithText("Все заметки").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Покупки")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `план открывается целым экраном с полями той же ширины, что у задачи`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Планы") and selectable).fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithText("Задача").performClick()
        val title = compose.onNodeWithText("Что сделать")
        val taskWidth = title.fetchSemanticsNode().size.width
        compose.onNodeWithContentDescription("Закрыть").performClick()
        tab(compose, "Планы").performClick()
        compose.onNodeWithText("План", useUnmergedTree = true).performClick()
        compose.onNodeWithText("Новый план").assertIsDisplayed()
        tab(compose, "Календарь").assertDoesNotExist()
        val fields = compose.onAllNodes(hasSetTextAction())
        assertEquals("название, теги и описание", List(3) { taskWidth }, fields.fetchSemanticsNodes().map { it.size.width })
        val save = compose.onNodeWithText("Сохранить")
        save.assertIsNotEnabled()
        title.performTextInput("Поездка в горы")
        fields[1].performScrollTo().performTextInput("отдых")
        fields[2].performScrollTo().performTextInput("Подобрать маршрут")
        // Если поверх открылось уведомление, «назад» возвращает все поля черновика.
        compose.runOnIdle { ViewModelProvider(compose.activity)[PinViewModel::class.java].pendingScreen.value = SCREEN_REVIEW }
        compose.onNodeWithText("Разбор перенесённых").assertIsDisplayed()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onNodeWithText("Новый план").assertIsDisplayed()
        save.assertIsDisplayed().performClick()

        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText("Поездка в горы")).fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Поездка в горы").performClick()
        tab(compose, "Календарь").assertDoesNotExist()
        assertEquals(taskWidth, title.fetchSemanticsNode().size.width)
        compose.onNodeWithText("отдых").assertExists()
        compose.onNodeWithText("Подобрать маршрут").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Превратить в задачу…").performScrollTo().assertIsDisplayed()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onNodeWithText("Поездка в горы").assertIsDisplayed()
        compose.onNodeWithText("План", useUnmergedTree = true).performClick()
        save.assertIsNotEnabled()
        compose.onNodeWithContentDescription("Закрыть").performClick()
        compose.onNodeWithText("Поездка в горы").assertIsDisplayed()
    }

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
