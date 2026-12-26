package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Кнопки внизу редактора («Отметить выполненной», «Вернуть в невыполненные», «Фокус на задаче») сперва сохраняют
 * набранное — раньше правки, сделанные в редакторе, пропадали вместе с экраном. У задачи без дня отметки нет:
 * правила закрыть её не могут. «Развернуть» в панели быстрой правки передаёт набранное в полный редактор.
 * Экран кладём прямо на лёгкое окно [QuickAddActivity], как [PeoplePickerTest]; данные не нужны. Главное окно не
 * берём: его модель держит фоновые работы с базой, и они мешают следующему тесту.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class EditorDraftTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val moves = MovePrompt()
    private val today = 20_750L
    private val day = today + 1L

    /** Что редактор отправил наружу. */
    private class Steps {
        var toggled: Pair<TaskDraft?, Boolean>? = null
        var focused: TaskDraft? = null
        var closed = 0
    }

    private fun entry(dueDay: Long? = day, status: TaskStatus = TaskStatus.OPEN, rule: String? = null) = EntryEntity(
        id = "1", type = if (rule == null) "ONE_TIME" else "RECURRING", title = "Старое название", dueDay = dueDay, originalDay = dueDay,
        status = status.name, repeatRule = rule, repeatAnchor = if (rule == null) null else day, createdAt = 0, updatedAt = 0,
    )

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { androidx.compose.runtime.CompositionLocalProvider(LocalMovePrompt provides moves) { content() } } }
        }
        compose.waitForIdle()
    }

    private fun editor(e: EntryEntity?, steps: Steps, withFocus: Boolean = false, draft: TaskDraft? = null) {
        show {
            EditorScreen(
                e, today, draft = draft,
                onSave = {}, onDelete = {},
                onSaveAndToggle = { draft, done -> steps.toggled = draft to done },
                onClose = { steps.closed++ },
                onFocus = if (withFocus) ({ draft -> steps.focused = draft }) else null,
            )
        }
    }

    private fun title() = compose.onNode(hasSetTextAction() and hasText("Что сделать"))

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w640dp-h320dp-land-xhdpi")
    fun `длинное название не выталкивает кнопки быстрой правки`() {
        val long = entry().copy(title = "Купить подарок и забрать заказ. ".repeat(12).trim())
        var saved: TaskDraft? = null
        show { QuickEditSheet(long, today, { saved = it }, {}, {}) }
        compose.onNodeWithText("Развернуть", substring = true).assertIsDisplayed()
        // У нижней панели собственное окно. Так же, как при выборе тегов, нажимаем её через семантику.
        compose.onNodeWithText("Сохранить").assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertEquals(long.title, saved?.title)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w320dp-h568dp-xhdpi")
    fun `список людей прокручивается независимо от подтверждения`() {
        val people = List(25) { com.sonnik.pin.engine.SharedPerson("Тест $it", month = 10, day = 10) }
        var count = 0
        show { ImportPeopleDialog(people.map { it to com.sonnik.pin.engine.ImportAction.ADD }, { count = it.size }, {}) }
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        compose.onNodeWithText("Добавить · 25").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(25, count)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w640dp-h320dp-land-xhdpi")
    fun `в альбомном окне можно запустить таймер`() {
        var started = false
        show { FocusScreen(null, null, 0, { started = true }, {}, {}) }
        compose.onNodeWithText("Начать 25 минут").assertIsDisplayed().performClick()
        compose.waitForIdle()
        org.junit.Assert.assertTrue(started)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w640dp-h320dp-land-xhdpi")
    fun `в альбомном окне можно выбрать дату из последней недели`() {
        val october = LocalDate.of(2026, 10, 24).toEpochDay()
        show { EditorScreen(null, october, onSave = {}, onDelete = {}, onClose = {}) }
        compose.onAllNodesWithText("Другой день", substring = true)[0].performScrollTo().performClick()
        // В календаре есть горизонтальная прокрутка месяцев и вертикальная прокрутка окна.
        // performScrollTo выбирает ближайшую, поэтому листаем окно вертикальным жестом.
        repeat(2) {
            compose.onNode(isDialog()).performTouchInput {
                swipe(Offset(centerX, height * .75f), Offset(centerX, height * .38f), durationMillis = 550)
            }
            compose.waitForIdle()
        }
        compose.onAllNodesWithText("31 октября", substring = true, useUnmergedTree = true)[0]
            .assertIsDisplayed().performTouchInput { click() }
        compose.waitForIdle()
        compose.onAllNodesWithText("31 окт.", substring = true, useUnmergedTree = true)[0].assertIsDisplayed()
    }

    @Test fun listButtonsOpenDescriptionFromPreviewAndKeepTypingInTheItem() {
        var saved: TaskDraft? = null
        show {
            EditorScreen(
                entry().copy(body = "К ужину"), today,
                onSave = { saved = it }, onDelete = {}, onClose = {},
            )
        }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        tap("☐ пункт")
        compose.onNode(hasSetTextAction() and hasText("К ужину\n- [ ] ")).assertIsFocused().performTextInput("Хлеб")
        tap("• список")
        compose.onNode(hasSetTextAction() and hasText("К ужину\n- [ ] Хлеб\n- ")).assertIsFocused().performTextInput("Чай")
        tap("Просмотр")
        compose.onNodeWithText("Хлеб").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals("К ужину\n- [ ] Хлеб\n- Чай", saved?.body)
    }

    @Test fun completedQuickEditOffersReopen() {
        var saved: TaskDraft? = null
        show { QuickEditContent(entry(today, TaskStatus.DONE), today, onSave = { saved = it }) }
        compose.onNodeWithText("Завтра").performClick()
        compose.onNodeWithText("Сохранить").performClick()
        assertNull(saved)
        compose.onNodeWithText("Вернуть в работу").performClick()
        compose.runOnIdle { moves.confirm("   ") }
        assertNull(saved?.moveReason)
        assertEquals(com.sonnik.pin.data.DateEdit.REOPEN, saved?.dateEdit)
        assertEquals(day, saved?.day)
    }

    @Test fun pickerCreatesAndTogglesTags() {
        var result = ""
        show { TagChoices("дом", listOf("дом", "работа")) { result = it } }
        compose.onNodeWithText("#дом").performClick()
        compose.onNodeWithText("#работа").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("спорт")
        compose.onNodeWithText("Создать #спорт").performClick()
        compose.onNodeWithText("Готово · 2").performClick()
        assertEquals("работа, спорт", result)
    }

    @Test fun tagFieldOpensPickerAndAppliesSearchResult() {
        val tags = mutableStateOf("")
        val known = listOf("дом") + (1..200).map { "тег$it" }
        show { Column { TagField(tags.value, { tags.value = it }, known) } }
        compose.onNodeWithText("Выбрать теги").performClick()
        // В отдельном окне нижней панели обращаемся к действиям строк по подписи.
        fun tap(text: String) = compose.onNodeWithText(text).assertIsDisplayed().performSemanticsAction(SemanticsActions.OnClick)
        tap("#дом")
        compose.onNodeWithText("Найти или создать тег").performTextReplacement("тег200")
        tap("#тег200")
        assertEquals("", tags.value)
        tap("Готово · 2")
        compose.waitForIdle()
        assertEquals("дом, тег200", tags.value)
    }

    @Test fun recurringSaveAsksBeforeRescheduling() {
        val e = entry(today, rule = "daily").copy(repeatAnchor = today - 10)
        var saved: TaskDraft? = null
        show { EditorScreen(e, today, onSave = { saved = it }, onDelete = {}, onClose = {}) }
        compose.onNodeWithText("Завтра").performScrollTo().performClick()
        compose.onNodeWithText("Сохранить").performClick()
        assertNull(saved)
        compose.onNodeWithText("Только этот повтор").performClick()
        assertNull(saved)
        compose.runOnIdle { moves.confirm("  Жду ответ  ") }
        assertEquals("Жду ответ", saved?.moveReason)
        assertEquals(com.sonnik.pin.data.DateEdit.OCCURRENCE, saved?.dateEdit)
        assertEquals(day, saved?.day)
    }

    @Test
    fun `«Отметить выполненной» сначала сохраняет набранное, затем отмечает и закрывает`() {
        val steps = Steps()
        editor(entry(), steps)
        title().performTextReplacement("Новое название")

        compose.onNodeWithText("Отметить выполненной").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("Новое название", steps.toggled?.first?.title)
        assertEquals(true, steps.toggled?.second)
        assertEquals(1, steps.closed)
    }

    @Test
    fun `поля не трогали — только отметка, запись не правится`() {
        val steps = Steps()
        editor(entry(), steps)
        compose.onAllNodesWithText("Вернуть в невыполненные").assertCountEquals(0)

        compose.onNodeWithText("Отметить выполненной").performScrollTo().performClick()
        compose.waitForIdle()
        assertNull("черновик не менялся", steps.toggled?.first)
        assertEquals(true, steps.toggled?.second)
    }

    @Test
    fun `«Вернуть в невыполненные» тоже сохраняет набранное`() {
        val steps = Steps()
        editor(entry(status = TaskStatus.DONE), steps)
        title().performTextReplacement("Переименовано")

        compose.onNodeWithText("Вернуть в невыполненные").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("Переименовано", steps.toggled?.first?.title)
        assertEquals(false, steps.toggled?.second)
        assertEquals(1, steps.closed)
    }

    @Test
    fun `у задачи без дня отметки нет — её правила закрыть не могут`() {
        editor(entry(dueDay = null), Steps())
        compose.onAllNodesWithText("Отметить выполненной").assertCountEquals(0)
    }

    @Test
    fun `пустое название — набранное не выбрасывает и отметку не ставит`() {
        val steps = Steps()
        editor(entry(), steps)
        title().performTextReplacement("   ")

        compose.onNodeWithText("Отметить выполненной").performScrollTo().performClick()
        compose.waitForIdle()
        assertNull(steps.toggled)
        assertEquals("редактор остаётся открытым", 0, steps.closed)
        compose.onNodeWithText("Напишите, что сделать", substring = true).assertIsDisplayed()
    }

    @Test
    fun `«Фокус на задаче» сохраняет набранное`() {
        val steps = Steps()
        editor(entry(), steps, withFocus = true)
        title().performTextReplacement("С сохранением")

        compose.onNodeWithText("⏱ Фокус на задаче — 25 минут").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("С сохранением", steps.focused?.title)
        assertEquals("экран фокуса открывает корень, а не редактор", 0, steps.closed)
    }

    @Test
    fun `«Развернуть» передаёт набранное в панели в полный редактор`() {
        var expanded: TaskDraft? = null
        show { QuickEditContent(entry(), today, onSave = {}, onExpand = { expanded = it }) }
        compose.onNode(hasSetTextAction() and hasText("Что сделать")).performTextReplacement("Набранное в панели")
        compose.onNodeWithText("Развернуть ↗").performClick()
        compose.waitForIdle()
        assertEquals("Набранное в панели", expanded?.title)
        assertNull("разовая задача остаётся разовой", expanded?.repeat)
    }

    @Test
    fun `панель быстрой правки не снимает повтор с периодической задачи`() {
        var saved: TaskDraft? = null
        show { QuickEditContent(entry(rule = "daily"), today, onSave = { saved = it }, onExpand = {}) }
        compose.onNodeWithText("Сохранить").performClick()
        compose.waitForIdle()
        assertEquals(RepeatRule.Daily, saved?.repeat)
    }

    @Test
    fun `редактор начинается с черновика панели, а не с сохранённой записи`() {
        val steps = Steps()
        val start = TaskDraft("Набранное в панели", body = "- [ ] дело", day = day, timeMinutes = 9 * 60, repeat = RepeatRule.Daily)
        editor(entry(rule = "daily"), steps, draft = start)
        title().assertTextContains("Набранное в панели")
        compose.onNodeWithText("Отметить выполненной").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("поля не трогали после «Развернуть» — записи вернётся то же, что набрали", start.copy(remindBefore = 0, opened = entry(rule = "daily")), steps.toggled?.first)
        assertEquals(true, steps.toggled?.second)
    }

    @Test
    fun `день вне 1900–2100 — календарь открывается, а не падает`() {
        // «через 999 месяцев» или данные с синхронизации: у календаря Material3 годы по умолчанию 1900–2100.
        val far = LocalDate.of(2110, 6, 1).toEpochDay()
        editor(entry(dueDay = far), Steps())
        compose.onNodeWithText(RuText.relativeDayWithDate(far, today)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Готово").assertIsDisplayed()
    }

    @Test fun moveReasonFieldAcceptsText() {
        val request = MovePrompt.Request(entry(today), day, null) {}
        var result: String? = null
        show { MoveReasonPanel(request, { result = it }, {}) }
        compose.onNodeWithText("Старое название").assertIsDisplayed()
        val field = compose.onNode(hasSetTextAction() and hasText("Причина (необязательно)"))
        compose.onNodeWithText("Перенести").assertIsEnabled().performClick()
        assertEquals("", result)
        field.performTextInput("   ")
        compose.onNodeWithText("Перенести").assertIsEnabled()
        field.performTextReplacement("Нужны данные")
        compose.onNodeWithText("Перенести").performClick()
        assertEquals("Нужны данные", result)
    }

    @Test fun cancelMoveKeepsEditsAndDoesNotCompleteTask() {
        val steps = Steps()
        editor(entry(today), steps)
        title().performTextReplacement("Поправка")
        compose.onNodeWithText("Завтра").performScrollTo().performClick()
        compose.onNodeWithText("Отметить выполненной").performScrollTo().performClick()
        assertEquals(day, moves.pending?.day)
        compose.runOnIdle { moves.cancel() }
        assertNull(steps.toggled)
        assertEquals(0, steps.closed)
        title().assertTextContains("Поправка")
    }

    @Test fun untimedEditorOffersThreeDaysAndCancelDoesNotOptIn() {
        var saved: TaskDraft? = null
        show { EditorScreen(entry(), today, onSave = { saved = it }, onDelete = {}, onClose = {}, untimedMinutes = 11 * 60 + 15) }
        compose.onNodeWithText("Отсчёт от 11:15. Время можно изменить в настройках.").performScrollTo().assertIsDisplayed()
        fun add() = compose.onNodeWithText("+ Добавить напоминание").performScrollTo().performClick()
        add()
        compose.onNodeWithText("Отмена").performClick()
        compose.onAllNodesWithText("🔔 Напомнить в срок").assertCountEquals(0)
        add()
        compose.onNodeWithText("за 3 дня").performScrollTo().performClick()
        compose.onNodeWithText("🔔 Напомнить за 3 дня").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Сохранить").performClick()
        compose.waitForIdle()
        assertEquals(listOf(4320), saved?.reminders)
        assertNull(saved?.timeMinutes)
    }

    @Test fun nextNoticeFollowsUntimedSettingWithoutChangingTask() {
        val today = LocalDate.now().toEpochDay()
        val task = requireNotNull(entry(today + 5).copy(untimedReminders = true, reminders = "4320").toSnapshot())
        val minutes = mutableStateOf(9 * 60)
        show { NextNotice(listOf(task), today, 240, emptyList(), minutes.value, phone = true) }
        compose.onNodeWithText("09:00 · Старое название", substring = true).assertIsDisplayed()
        compose.runOnIdle { minutes.value = 11 * 60 + 15 }
        compose.onNodeWithText("11:15 · Старое название", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("09:00 · Старое название", substring = true).assertCountEquals(0)
    }

    @Test fun helpKeepsDraftAndOpensCalendarFromIndex() {
        var saved: TaskDraft? = null
        show { EditorScreen(entry(), today, onSave = { saved = it }, onDelete = {}, onClose = {}) }
        title().performTextReplacement("Новый черновик")
        compose.onNodeWithContentDescription("Справка по разделу «Редактор задачи»").performClick()
        compose.onNodeWithText("Редактор задачи").assertIsDisplayed()
        compose.onNodeWithText("Все разделы").performClick()
        compose.onNodeWithText("Календарь").performScrollTo().performClick()
        compose.onNodeWithText("Листайте сетку", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Закрыть").performClick()
        title().assertTextContains("Новый черновик")
        assertNull(saved)
        compose.onNodeWithText("Сохранить").performClick()
        compose.waitForIdle()
        assertEquals("Новый черновик", saved?.title)
    }
}
