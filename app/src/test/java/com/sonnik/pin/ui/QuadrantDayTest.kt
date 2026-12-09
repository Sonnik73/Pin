package com.sonnik.pin.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.TaskStatus
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Поле матрицы и день календаря открываются списками строк «Сегодня» — на настоящем приложении с настоящим хранилищем.
 * Заголовок поля — список его задач со звёздочкой: она уводит задачу в другое поле, и строка уходит из списка.
 * Строка «Задачи · N» в панели дня — задачи этого дня: отмеченная уходит из списка, счётчик в панели уменьшается.
 *
 * Тест по требованию, в общий прогон не входит — запускается один, как [EntryListTest]:
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.QuadrantDayTest"`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class QuadrantDayTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    private val selectable = SemanticsMatcher("выбираемый") { it.config.contains(SemanticsProperties.Selected) }

    /** Элемент в строке задачи с таким названием: строка сводит свой текст, так что название — предок галочки и звёздочки. */
    private fun inRow(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, title: String, what: SemanticsMatcher) =
        compose.onNode(what and hasAnyAncestor(hasText(title)))

    /** Подождать условие, гоняя главную очередь и кадры — работу модели окна исполняет главная очередь (как в [EntryListTest]). */
    private fun await(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeByFrame()
            if (System.currentTimeMillis() > deadline) fail("не дождался: $what")
            Thread.sleep(20)
        }
    }

    private fun statusIs(viewModel: PinViewModel, title: String, status: TaskStatus): Boolean =
        viewModel.ui.value?.entries?.values?.any { it.title == title && it.entryStatus == status } == true

    private fun importantIs(viewModel: PinViewModel, title: String, priority: Priority): Boolean =
        viewModel.ui.value?.entries?.values?.any { it.title == title && it.entryPriority == priority } == true

    private fun shown(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, text: String): Boolean =
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    /** Текст на экране (не только в дереве): у календаря раскладка панели дня догоняет открытие списка на кадр позже. */
    private fun shownDisplayed(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, text: String): Boolean =
        runCatching { compose.onNodeWithText(text).assertIsDisplayed(); true }.getOrDefault(false)

    @Test
    fun `заголовок поля матрицы и строка «Задачи» в панели дня открывают списки строк «Сегодня»`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val viewModel = ViewModelProvider(compose.activity)[PinViewModel::class.java]

        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val today = requireNotNull(viewModel.ui.value).today
        viewModel.save(null, TaskDraft(title = "Созвон", day = today, timeMinutes = 11 * 60))
        viewModel.save(null, TaskDraft(title = "Отчёт", day = today))
        await(compose, "задач на «Сегодня»") { shown(compose, "Созвон") }

        // Матрица: обе задачи на сегодня и не важные — в «Сделать быстро». Заголовок поля — его задачи строками «Сегодня»:
        // у каждой строки галочка, день и звёздочка важности, как в самом поле.
        compose.onNodeWithContentDescription("Матрица Эйзенхауэра").performClick()
        compose.onNodeWithText("Матрица").assertIsDisplayed()
        compose.onNode(hasText("Сделать быстро") and hasClickAction()).performClick()
        compose.onNodeWithText("МАТРИЦА").assertIsDisplayed()
        inRow(compose, "Созвон", isToggleable()).assertExists()
        inRow(compose, "Отчёт", isToggleable()).assertExists()
        inRow(compose, "Отчёт", hasContentDescription("Сделать важной")).assertExists()

        // Звёздочка переносит задачу в другое поле — из этого списка она уходит; сосед остаётся.
        inRow(compose, "Отчёт", hasContentDescription("Сделать важной")).performClick()
        await(compose, "записи важности") { importantIs(viewModel, "Отчёт", Priority.HIGH) }
        await(compose, "ухода задачи в другое поле") { !shown(compose, "Отчёт") }
        inRow(compose, "Созвон", isToggleable()).assertExists()

        // «Назад» возвращает в матрицу; в «Сделать сейчас» задача, ставшая важной, — со звёздочкой «Сделать не важной».
        compose.activity.onBackPressedDispatcher.onBackPressed()
        await(compose, "возврата в матрицу") { !shown(compose, "МАТРИЦА") }

        // План без даты лежит в «Отложить или убрать»: в списке поля он строкой с пометкой «💡 план» — без галочки, со звёздочкой
        // и без «1 января 1970» (у снимка записи без дня день нулевой).
        viewModel.savePlan(null, "Прочитать книгу", "", PlanScope.Someday, emptyList())
        await(compose, "плана в хранилище") { viewModel.ui.value?.entries?.values?.any { it.title == "Прочитать книгу" } == true }
        compose.onNode(hasText("Отложить или убрать") and hasClickAction()).performClick()
        await(compose, "списка поля с планом") { shown(compose, "💡 план") }
        inRow(compose, "Прочитать книгу", isToggleable()).assertDoesNotExist()
        inRow(compose, "Прочитать книгу", hasContentDescription("Сделать важной")).assertExists()
        compose.onNode(hasText("Прочитать книгу") and hasText("💡 план")).assertExists()
        compose.onAllNodesWithText("1970", substring = true).assertCountEquals(0)
        compose.activity.onBackPressedDispatcher.onBackPressed()
        await(compose, "возврата в матрицу") { !shown(compose, "💡 план") }
        compose.onNode(hasText("Сделать сейчас") and hasText("1")).assertExists()
        compose.onNode(hasText("Сделать сейчас") and hasClickAction()).performClick()
        inRow(compose, "Отчёт", hasContentDescription("Сделать не важной")).assertExists()
        assertTrue(!shown(compose, "Созвон"))
        compose.activity.onBackPressedDispatcher.onBackPressed()
        await(compose, "закрытия списка") { !shown(compose, "МАТРИЦА") }
        compose.activity.onBackPressedDispatcher.onBackPressed()
        await(compose, "закрытия матрицы") { !shown(compose, "Матрица") }

        // Календарь: в панели дня — строка «Задачи · 2»; она открывает задачи этого дня списком строк «Сегодня».
        compose.onNode(hasText("Календарь") and selectable).performClick()
        await(compose, "строки «Задачи · 2» в панели дня") { shown(compose, "Задачи · 2") }
        // Действие строки вызываем напрямую: в Robolectric касание не доходит до содержимого нижней панели календаря —
        // так же ведёт себя и прежняя кнопка «Задача» в этой панели. Сам открыватель и список проверяются сполна.
        compose.onNode(hasText("Задачи · 2") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        await(compose, "списка дня") { shownDisplayed(compose, "ДЕНЬ") }
        // Календарь пересчитывает раскладку панели дня, когда над ним открывается список, — ждём, пока список встанет на экран.
        await(compose, "списка дня") { shownDisplayed(compose, "ДЕНЬ") }
        inRow(compose, "Созвон", isToggleable()).assertExists()
        inRow(compose, "Отчёт", isToggleable()).assertExists()

        // Отмеченная прямо в списке уходит из него; «назад» — в календарь, где счётчик уже «Задачи · 1».
        inRow(compose, "Созвон", isToggleable()).performClick()
        await(compose, "записи выполнения") { statusIs(viewModel, "Созвон", TaskStatus.DONE) }
        await(compose, "ухода выполненной из списка дня") { !shown(compose, "Созвон") }
        inRow(compose, "Отчёт", isToggleable()).assertExists()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        await(compose, "возврата в календарь") { !shown(compose, "ДЕНЬ") }
        await(compose, "счётчика «Задачи · 1»") { shown(compose, "Задачи · 1") }
        Unit
    }
}
