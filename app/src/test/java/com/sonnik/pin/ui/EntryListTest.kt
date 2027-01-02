package com.sonnik.pin.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Relation
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Тег и список в строке задачи открывают свои задачи строками «Сегодня» — стопкой над экраном ([ListStack], её собирает
 * [AppRoot]): «Назад» снимает слой за слоем и возвращает на «Сегодня», экран под стопкой закрыт для спец. экранов, метка
 * человека и тег в таком списке ведут ещё одним слоем сюда же, а задача, открытая из списка полным редактором, закрывает
 * стопку и возвращает к ней. Проверяется на настоящем приложении с настоящим хранилищем: задачи добавляют через модель.
 *
 * Тест по требованию, в общий прогон не входит — запускается один, как [PersonTasksTest] (экранные тесты Robolectric
 * с настоящим приложением мешают друг другу в одном JVM):
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.EntryListTest"`.
 */
@RunWith(AndroidJUnit4::class)
// В первой строке группы разные радиусы углов. Для нажатия на тег нужен Android Path.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class EntryListTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    /** Пункт нижней панели — единственный «Сегодня» с состоянием «выбран»; пока открыта стопка списков, его нет. */
    private val selectable = SemanticsMatcher("выбираемый") { it.config.contains(SemanticsProperties.Selected) }

    private fun tab(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, title: String) =
        compose.onNode(hasText(title) and selectable)

    /** Сведения в строке задачи [title]: тег, список или метка человека — нажатие открывает их список. */
    private fun labelIn(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, title: String, label: String) =
        compose.onNode(hasText(label) and hasAnyAncestor(hasText(title)))

    private fun back(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>) {
        compose.activity.onBackPressedDispatcher.onBackPressed()
    }

    /**
     * Подождать условие, гоняя главную очередь и кадры: работу, начатую моделью окна, и ответ хранилища главная очередь
     * исполняет, только когда её крутят (как в [LaunchIntentTest]); кадры нужны, чтобы ответ дошёл до экрана.
     */
    private fun await(compose: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>, what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.mainClock.advanceTimeByFrame()
            if (System.currentTimeMillis() > deadline) fail("не дождался: $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `тег и список в строке открывают свои задачи — слоями, назад — уровень за уровнем`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val viewModel = ViewModelProvider(compose.activity)[PinViewModel::class.java]

        // Приложение рисует вкладки, когда данные загружены; на медленной машине это дольше, чем занимает запуск правила.
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val today = requireNotNull(viewModel.ui.value).today
        viewModel.saveList(null, "Дом", ListColor.GREEN)
        viewModel.savePerson(null, "Борис", Relation.OTHER.name, "", null, emptyList())
        await(compose, "списка и человека в хранилище") { viewModel.ui.value?.lists?.any { it.name == "Дом" } == true && viewModel.ui.value?.people?.any { it.name == "Борис" } == true }
        val home = viewModel.ui.value!!.lists.first { it.name == "Дом" }.id
        val boris = viewModel.ui.value!!.people.first { it.name == "Борис" }.id
        viewModel.save(null, TaskDraft(title = "Отчёт", day = today, tags = listOf("работа"), listId = home, personIds = listOf(boris)))
        viewModel.save(null, TaskDraft(title = "Созвон", day = today + 1, timeMinutes = 11 * 60, tags = listOf("работа")))
        viewModel.save(null, TaskDraft(title = "Лампа", day = today, listId = home))
        // Периодическая открывается полным редактором, а не быстрой правкой.
        viewModel.save(null, TaskDraft(title = "Зарядка", day = today, tags = listOf("работа"), repeat = RepeatRule.Daily))
        // Своему тегу — одна задача: отметив её, увидим пустой список.
        viewModel.save(null, TaskDraft(title = "Черновик", day = today, tags = listOf("прочее")))
        await(compose, "задач на «Сегодня»") { compose.onAllNodesWithText("Зарядка").fetchSemanticsNodes().isNotEmpty() }

        // Тег в строке «Сегодня» — его задачи строками «Сегодня»: раздел «На сегодня» и «Скоро» с днём при задаче.
        labelIn(compose, "Отчёт", "#работа").performClick()
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        compose.onAllNodesWithText("На сегодня").onFirst().assertIsDisplayed()
        compose.onAllNodesWithText("Скоро").onFirst().assertExists()
        assertTrue("завтрашняя — в «Скоро»", compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isNotEmpty())
        assertTrue("задача без тега в списке тега нет", compose.onAllNodesWithText("Лампа").fetchSemanticsNodes().isEmpty())
        // Экран под стопкой закрыт: до нижней панели не добраться.
        tab(compose, "Календарь").assertDoesNotExist()

        // Метка человека в таком списке ведёт его задачами ещё одним слоем сюда же — не карточкой под стопкой.
        labelIn(compose, "Отчёт", "👤 Борис").performScrollTo().performClick()
        compose.onNodeWithText("ЗАДАЧИ").assertIsDisplayed()
        compose.onNodeWithText("Борис").assertExists()
        assertTrue("на Борисе только «Отчёт»", compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isEmpty())
        back(compose)
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isNotEmpty())
        // Тег в строке его же списка — тот же слой, что уже открыт: второй не кладётся, «назад» ведёт сразу на «Сегодня».
        labelIn(compose, "Созвон", "#работа").performScrollTo().performClick()
        compose.onAllNodesWithContentDescription("Назад").assertCountEquals(1)
        back(compose)
        compose.onAllNodesWithText("ТЕГ").assertCountEquals(0)
        tab(compose, "Календарь").assertExists()

        // Список в строке — то же для списка: только его задачи.
        labelIn(compose, "Отчёт", "● Дом").performClick()
        compose.onNodeWithText("СПИСОК").assertIsDisplayed()
        compose.onNodeWithText("Дом").assertExists()
        assertTrue(compose.onAllNodesWithText("Лампа").fetchSemanticsNodes().isNotEmpty())
        assertTrue("задача другого списка не входит", compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isEmpty())
        // Из списка — тег ещё одним слоем: «назад» возвращает к списку, ещё раз — на «Сегодня».
        labelIn(compose, "Отчёт", "#работа").performClick()
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        back(compose)
        compose.onNodeWithText("СПИСОК").assertIsDisplayed()
        back(compose)
        compose.onAllNodesWithText("СПИСОК").assertCountEquals(0)
        tab(compose, "Календарь").assertExists()

        // Задача, открытая из списка полным редактором, закрывает стопку, а «назад» в редакторе возвращает к списку.
        labelIn(compose, "Отчёт", "#работа").performClick()
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        // В верхней трети строки — название. В центре в зону касания может попасть тег.
        compose.onNodeWithText("Зарядка").performScrollTo().assertIsDisplayed()
            .performTouchInput { click(percentOffset(0.3f, 0.33f)) }
        // Редактор встаёт на место экрана под стопкой и не наследует его «закрытость»: его поля доступны спец. экранам
        // (сведённое дерево) и принимают фокус.
        compose.onNodeWithText("Что сделать").performClick().assertIsFocused()
        compose.onAllNodesWithText("ТЕГ").assertCountEquals(0)
        back(compose)
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()

        // Галочка в списке отмечает задачу: строка уходит, а «Выполнено · Отменить» показывается прямо в списке.
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Отчёт"))).performClick()
        await(compose, "плашки «Выполнено» в списке") { compose.onAllNodesWithText("Выполнено:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        await(compose, "ухода отмеченной строки") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isEmpty() }
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Созвон"))).performClick()
        await(compose, "ухода второй отмеченной строки") { compose.onAllNodesWithText("Созвон").fetchSemanticsNodes().isEmpty() }
        // Выполненный повтор периодической уходит на завтра — с прежним тегом: она остаётся в списке тега, но уже под «Скоро».
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Зарядка"))).performClick()
        await(compose, "ухода периодической с сегодняшнего дня") { compose.onAllNodesWithText("На сегодня").fetchSemanticsNodes().isEmpty() }
        assertTrue("периодическая с тегом остаётся на завтрашнем повторе", compose.onAllNodesWithText("Зарядка").fetchSemanticsNodes().isNotEmpty())
        back(compose)
        compose.onAllNodesWithText("ТЕГ").assertCountEquals(0)

        // Открытых задач тега не осталось — сказано, откуда берутся теги.
        labelIn(compose, "Черновик", "#прочее").performClick()
        compose.onNodeWithText("ТЕГ").assertIsDisplayed()
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Черновик"))).performClick()
        await(compose, "пустого списка тега") { compose.onAllNodesWithText("Задач с тегом #прочее нет.", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("На сегодня").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("Назад").onFirst().performClick()
        compose.onAllNodesWithText("Задач с тегом #прочее нет.", substring = true).assertCountEquals(0)
        tab(compose, "Календарь").assertExists()
        Unit
    }

    @Test
    fun birthdayFromUpcoming() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val vm = ViewModelProvider(compose.activity)[PinViewModel::class.java]
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val today = vm.ui.value!!.today
        val date = java.time.LocalDate.ofEpochDay(today + 2)
        vm.savePerson(null, "Мила", Relation.FRIEND.name, "",
            com.sonnik.pin.data.RecordEdits.Birthday(date.monthValue, date.dayOfMonth, 1990), listOf(7, 1))
        val title = "Поздравить: Мила"
        await(compose, "поздравление в «Скоро»") { vm.ui.value!!.board.upcoming.any { it.title == title } }
        val vertical = SemanticsMatcher("вертикальный список") { it.config.contains(SemanticsProperties.VerticalScrollAxisRange) }
        compose.onNode(hasScrollToIndexAction() and vertical).performScrollToNode(hasText(title))
        compose.onNode(isToggleable() and hasAnyAncestor(hasText(title))).performClick()
        await(compose, "поздравление в выполненных") { vm.ui.value!!.board.done.any { it.title == title } }
        compose.mainClock.advanceTimeBy(REJECT_RESET_MS + ROW_HOLD_MS)
        compose.waitForIdle()
        assertTrue(vm.ui.value!!.board.done.any { it.title == title })
        assertTrue(vm.ui.value!!.board.upcoming.none { it.title == title })
    }
}
