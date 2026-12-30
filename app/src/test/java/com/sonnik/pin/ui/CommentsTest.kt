package com.sonnik.pin.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskComment
import org.junit.Assert.assertEquals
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
 * Комментарии к задаче (1.20) на настоящем приложении с настоящим хранилищем: чип «💬 N» в строке раскрывает описание
 * и комментарии, у каждого пункта описания — «💬», комментарий к пункту подписан этим пунктом, удаление — с вопросом.
 * У периодической задачи комментарии принадлежат повтору: следующий начинается без них, а строка закрытого повтора
 * показывает записи своего.
 *
 * Тест по требованию, в общий прогон не входит — запускается один, как [EntryListTest] (экранные тесты Robolectric
 * с настоящим приложением мешают друг другу в одном JVM, и в классе один такой тест: после первого модель окна ещё
 * дозагружает данные, и второй тест начинается с падения её работ):
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.CommentsTest"`.
 *
 * Сам диалог комментария здесь не открывают: `AlertDialog` с `OutlinedTextField` в Robolectric не останавливается
 * (окно диалога перерисовывается без конца, пока не кончится память — как в [UiLanguageTest]). Комментарий к пункту
 * добавляют тем же вызовом модели, каким его добавляет «Добавить» в диалоге, — с текстом пункта из описания.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class CommentsTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    /** Пункт нижней панели — единственный «Сегодня» с состоянием «выбран». */
    private val selectable = SemanticsMatcher("выбираемый") { it.config.contains(SemanticsProperties.Selected) }

    /** Узел открытого окна — внутри диалога. */
    private val inDialog = hasAnyAncestor(isDialog())

    /** Подождать условие, гоняя главную очередь и кадры (как в [EntryListTest]): работу модели и ответ хранилища исполняет главная очередь. */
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
    fun `комментарии в строке задачи — чип, список, подпись пункта и удаление`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val viewModel = ViewModelProvider(compose.activity)[PinViewModel::class.java]
        compose.waitUntil(15_000) { compose.onAllNodes(hasText("Календарь") and selectable).fetchSemanticsNodes().isNotEmpty() }
        val today = requireNotNull(viewModel.ui.value).today
        viewModel.save(null, TaskDraft(title = "Отчёт", body = "- [ ] собрать логи\n- [ ] свести таблицу", day = today))
        await(compose, "задачи на «Сегодня»") { compose.onAllNodesWithText("Отчёт").fetchSemanticsNodes().isNotEmpty() }
        val id = viewModel.ui.value!!.entries.values.first { it.title == "Отчёт" }.id
        // Без комментариев чипа нет: строку раскрывает только «☑ 0/2».
        compose.onAllNodesWithText("💬", substring = true).assertCountEquals(0)

        viewModel.addComment(id, "позвонил — обещали к пятнице")
        await(compose, "чипа «💬 1»") { compose.onAllNodesWithText("💬 1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("💬 1").performClick()
        compose.onNodeWithText("Комментарии").assertIsDisplayed()
        compose.onNodeWithText("позвонил — обещали к пятнице").assertIsDisplayed()
        // Строка раскрылась вместе с описанием, и у каждого пункта — свой «💬».
        val bubbles = compose.onAllNodes(hasText("💬") and hasClickAction())
        bubbles.assertCountEquals(2)
        bubbles.onFirst().assertIsDisplayed()

        // Комментарий к пункту — как его добавляет «Добавить» в диалоге: текст и текст пункта из описания.
        viewModel.addComment(id, "логи за ноябрь готовы", "собрать логи")
        await(compose, "чипа «💬 2»") { compose.onAllNodesWithText("💬 2").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("логи за ноябрь готовы").assertIsDisplayed()
        // Комментарий к пункту подписан пунктом, комментарий к задаче целиком — без подписи.
        compose.onNodeWithText("к пункту «собрать логи»", substring = true).assertIsDisplayed()
        compose.onNodeWithText("к пункту «свести таблицу»", substring = true).assertDoesNotExist()

        // Удаление — с вопросом; уходит тот, у которого нажали «×», — здесь первый, к задаче.
        compose.onAllNodesWithContentDescription("Удалить комментарий").onFirst().performClick()
        compose.onNode(hasText("Удалить комментарий?") and inDialog).assertIsDisplayed()
        compose.onNode(hasText("Да, удалить") and inDialog).performClick()
        await(compose, "удаления комментария") { viewModel.ui.value?.entries?.get(id)?.commentList?.size == 1 }
        compose.onAllNodesWithText("позвонил — обещали к пятнице").assertCountEquals(0)
        compose.onNodeWithText("💬 1").assertIsDisplayed()
        val left = viewModel.ui.value!!.entries.getValue(id).commentList.single()
        assertEquals("логи за ноябрь готовы", left.text)
        assertEquals("собрать логи", left.item)

        // У периодической задачи комментарии принадлежат повтору: следующий начинается без них, а строка закрытого повтора
        // (в «Выполнено») показывает записи своего.
        viewModel.save(null, TaskDraft(title = "Зарядка", day = today, repeat = RepeatRule.Daily))
        await(compose, "периодической на «Сегодня»") { compose.onAllNodesWithText("Зарядка").fetchSemanticsNodes().isNotEmpty() }
        val daily = viewModel.ui.value!!.entries.values.first { it.title == "Зарядка" }.id
        viewModel.addComment(daily, "первый прогон")
        await(compose, "чипа у периодической") { compose.onAllNodesWithText("💬 1").fetchSemanticsNodes().size == 2 }
        viewModel.setDone(daily, true)
        await(compose, "следующего повтора") { viewModel.ui.value?.entries?.get(daily)?.dueDay == today + 1 }
        val next = viewModel.ui.value!!.entries.getValue(daily)
        assertEquals(emptyList<TaskComment>(), next.shownComments())
        val past = next.pastComments(next.commentOccurrence)
        assertEquals(listOf(today), past.keys.toList())
        assertEquals("первый прогон", past.getValue(today).single().text)
        // Заметка к прошедшему повтору — как её добавит «Добавить» в диалоге из «Истории повторов»: с днём повтора.
        viewModel.addComment(daily, "дописал назавтра", of = today)
        await(compose, "заметки к прошедшему повтору") { viewModel.ui.value?.entries?.get(daily)?.pastComments(today + 1)?.get(today)?.size == 2 }
        // Раздел выполненных по умолчанию свёрнут. Открываем его, как на телефоне.
        compose.onAllNodesWithText("💬 2").assertCountEquals(0)
        // Лента праздников и раскрытая задача могут вытеснить заголовок за пределы LazyColumn.
        val list = compose.onNode(hasScrollToIndexAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
        list.performScrollToKey("header-Выполнено")
        compose.onNodeWithText("Выполнено").assertIsDisplayed().performClick()
        // Строка закрытого повтора осталась на «Сегодня» — с записями этого повтора (у «Отчёта» один комментарий, у «Зарядки» два).
        // Она внизу списка: прокручивают в экран — иначе щелчок по чипу попадает мимо экрана, — и так же записи под строкой.
        compose.waitUntil(15_000) { compose.onAllNodesWithText("💬 2").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("первый прогон").assertCountEquals(0)
        compose.onNodeWithText("💬 2").performScrollTo()
        compose.onNodeWithText("💬 2").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("первый прогон").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("первый прогон").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("дописал назавтра").assertExists()
    }
}
