package com.sonnik.pin.ui

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.PlanScope
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard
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
 * Поиск и «Все записи»: задачи — теми же строками, что на «Сегодня» ([TaskLine]): галочка отмечает прямо в результате,
 * «Выполнено · Отменить» показывается тут же, тег в строке ведёт своим списком; план остаётся строкой результата.
 * Выполненная задача — в фильтре «Выполнено» той же строкой, галочка возвращает её в работу. На настоящем приложении
 * с настоящим хранилищем.
 *
 * Тест по требованию, в общий прогон не входит — запускается один, как [EntryListTest]:
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.SearchRowsTest"`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class SearchRowsTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    private val selectable = SemanticsMatcher("выбираемый") { it.config.contains(SemanticsProperties.Selected) }

    /** Фильтр состояния в поиске: название — у выбранного и у невыбранного признак «выбран» есть, различаются значением. */
    private fun stateFilter(title: String, selected: Boolean): SemanticsMatcher =
        hasText(title, ignoreCase = false) and SemanticsMatcher(if (selected) "выбранный фильтр" else "невыбранный фильтр") { it.config.getOrNull(SemanticsProperties.Selected) == selected }

    /** Список результатов (строки фильтров прокручиваются тоже, поэтому ищем по счётчику «Найдено»). */
    private val resultsList = hasScrollAction() and hasAnyDescendant(hasText("Найдено:", substring = true))

    /** Элемент в строке результата с таким названием: сама строка сводит свой текст, так что название — её предок. */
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

    @Test
    fun `задачи в поиске — строками «Сегодня», план — прежней строкой результата`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val viewModel = ViewModelProvider(compose.activity)[PinViewModel::class.java]

        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val today = requireNotNull(viewModel.ui.value).today
        viewModel.save(null, TaskDraft(title = "Отчёт", day = today, tags = listOf("работа")))
        viewModel.save(null, TaskDraft(title = "Созвон", day = today + 1, timeMinutes = 11 * 60, tags = listOf("работа")))
        viewModel.save(null, TaskDraft(title = "Вчера", day = today - 1))
        viewModel.savePlan(null, "Прочитать книгу", "", PlanScope.Someday, emptyList())
        await(compose, "задачи на «Сегодня»") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isNotEmpty() }

        compose.onNodeWithContentDescription("Поиск и все записи").performClick()
        compose.onNodeWithText("Все записи").assertIsDisplayed()

        // Новый запрос и очистка не должны дожидаться ответа на старый запрос.
        val searchField = compose.onNode(hasSetTextAction())
        searchField.performTextReplacement("неттакойзадачи")
        searchField.performTextReplacement("созв")
        await(compose, "результата последнего запроса") {
            compose.onAllNodesWithText("Найдено: 1").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodesWithText("Отчёт").assertCountEquals(0)
        searchField.performTextReplacement("неттакойзадачи")
        searchField.performTextClearance()
        await(compose, "возврата всех задач после очистки") {
            compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isNotEmpty()
        }

        // Открытые задачи — строка с галочкой, день при каждой; у плана галочки нет — он остался строкой результата.
        inRow(compose, "Отчёт", isToggleable()).assertExists()
        compose.onNode(resultsList).performScrollToNode(hasText("Вчера"))
        inRow(compose, "Созвон", isToggleable()).assertExists()
        inRow(compose, "Вчера", isToggleable()).assertExists()
        compose.onNode(resultsList).performScrollToNode(hasText("Прочитать книгу"))
        inRow(compose, "Прочитать книгу", isToggleable()).assertDoesNotExist()

        // Тег ведёт своим списком. При возврате в поиск сохраняется выбор обоих типов задач.
        compose.onNode(resultsList).performScrollToNode(hasText("Все задачи"))
        compose.onNode(stateFilter("Все задачи", selected = false)).performScrollTo().performClick()
        compose.onNode(resultsList).performScrollToNode(hasText("Отчёт"))
        inRow(compose, "Отчёт", hasText("#работа")).performClick()
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isNotEmpty())
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onAllNodesWithText("ТЕГ").assertCountEquals(0)
        compose.onNodeWithText("Все записи").assertIsDisplayed()
        compose.onNode(stateFilter("Все задачи", selected = true)).assertExists()

        // Галочка отмечает прямо в результате: плашка «Выполнено · Отменить» — тут же, в поиске.
        inRow(compose, "Отчёт", isToggleable()).performScrollTo().performClick()
        await(compose, "плашки «Выполнено» в поиске") { compose.onAllNodesWithText("Выполнено: Отчёт").fetchSemanticsNodes().isNotEmpty() }
        await(compose, "записи выполнения") { statusIs(viewModel, "Отчёт", TaskStatus.DONE) }

        // Фильтр «Открытые»: выполненная ушла из результатов, остальные на месте.
        compose.onNode(stateFilter("Открытые", selected = false)).performScrollTo().performClick()
        await(compose, "ухода выполненной из открытых") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isEmpty() }
        compose.onNode(resultsList).performScrollToNode(hasText("Созвон"))
        inRow(compose, "Созвон", isToggleable()).assertExists()

        // Фильтр «Выполнено»: выполненная — той же строкой задачи (сведения, когда выполнена, при ней); галочка возвращает в работу.
        compose.onNode(stateFilter("Выполнено", selected = false)).performScrollTo().performClick()
        await(compose, "выполненной в архиве") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isEmpty())
        inRow(compose, "Отчёт", isToggleable()).performScrollTo().performClick()
        await(compose, "возврата в работу") { statusIs(viewModel, "Отчёт", TaskStatus.OPEN) }
        await(compose, "ухода возвращённой из архива") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isEmpty() }

        // Задача без дня (такую создаёт Windows): в поиске у неё нет ни галочки, ни «1 января 1970» — написано «без даты».
        // Экран задаём прямо на пробных данных: в хранилище телефона такую запись не создать.
        val bare = EntryEntity(id = "bare", type = EntryType.ONE_TIME.name, title = "Идея", dueDay = null, originalDay = null, createdAt = 1L, updatedAt = 1L)
        val undated = PinUi(today = today, board = TodayBoard.build(emptyList(), today, { null }), entries = mapOf("bare" to bare), settings = SettingsEntity())
        compose.activity.setContent {
            PinTheme {
                Surface(Modifier.fillMaxSize()) { AllEntriesScreen(undated, {}, {}) }
            }
        }
        await(compose, "строки без дня") { compose.onAllNodesWithText("Идея").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("1970", substring = true).assertCountEquals(0)
        // Простой текст строки сводится в саму строку — ищем оба слова в одном узле.
        compose.onNode(hasText("Идея") and hasText("без даты")).assertExists()
        compose.onAllNodes(isToggleable()).assertCountEquals(0)
        Unit
    }
}
