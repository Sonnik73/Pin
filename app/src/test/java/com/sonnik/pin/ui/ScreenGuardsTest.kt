package com.sonnik.pin.ui

import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.foundation.layout.width
import androidx.compose.ui.test.click
import com.sonnik.pin.data.ReviewAction
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.data.momentEntry
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.GiftStatus
import com.sonnik.pin.engine.HabitInfo
import com.sonnik.pin.engine.Occurrence
import com.sonnik.pin.engine.OccurrenceHistory
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard
import java.time.DayOfWeek
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Защиты экранов на пробных данных: экран собирается прямо на окне с готовым [PinUi] (без хранилища и настоящих списков),
 * нажимаются его кнопки и проверяется, что ушло наружу — отметки, удаления, статусы. Часы теста стоят на шагах про
 * двойное нажатие: так второе нажатие приходит раньше кадра, как и бывает при настоящем двойном касании.
 *
 * Все шаги — в одном тесте, как [PeoplePickerTest]. Окно — лёгкая [QuickAddActivity], а не главное: у главного окна есть
 * модель, которая при старте работает с базой в корутинах, и после теста они мешают следующему тесту в том же JVM.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class ScreenGuardsTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    /** Понедельник, 14 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun entry(
        id: String,
        title: String,
        day: Long? = today,
        type: EntryType = EntryType.ONE_TIME,
        status: TaskStatus = TaskStatus.OPEN,
        original: Long? = day,
        rollovers: Int = 0,
        completedDay: Long? = null,
    ) = EntryEntity(
        id = id, type = type.name, title = title, dueDay = day, originalDay = original, rollovers = rollovers,
        status = status.name, completedDay = completedDay, createdAt = t0 + id.hashCode(), updatedAt = t0,
    )

    private fun person(id: String, name: String) = PersonEntity(id, name, Relation.FRIEND.name, createdAt = t0, updatedAt = t0)

    private fun ui(entries: List<EntryEntity>, people: List<PersonEntity> = emptyList(), habits: List<HabitInfo> = emptyList()): PinUi {
        val byId = entries.associateBy { it.id }
        return PinUi(
            today = today,
            board = TodayBoard.build(entries.mapNotNull { it.toSnapshot() }, today, doneDayOf = { byId[it.id]?.completedDay }),
            entries = byId,
            settings = SettingsEntity(),
            people = people,
            habits = habits,
        )
    }

    private val errored = SemanticsMatcher("поле с ошибкой") { it.config.contains(SemanticsProperties.Error) }

    /** Чип состояния в поиске: название — и у выбранного, и у невыбранного, различаются признаком «выбран». */
    private fun stateChip(title: String, selected: Boolean): SemanticsMatcher =
        hasText(title, ignoreCase = false) and SemanticsMatcher(if (selected) "выбранный фильтр" else "невыбранный фильтр") { it.config.getOrNull(SemanticsProperties.Selected) == selected }

    /** Нажимаемое с таким текстом — строка задачи (открыть) или чип: текст входит в семантику самого нажимаемого. */
    private fun clickableText(text: String): SemanticsMatcher = hasClickAction() and hasText(text)

    /** «Нажать» галочку действием семантики — без касания и кадров: у toggleable нажатие — это OnClick. */
    private fun SemanticsNodeInteraction.toggle() = performSemanticsAction(SemanticsActions.OnClick)

    /** Очистить поле ввода действием семантики — без касания: поле может быть за краем прокрутки. */
    private fun SemanticsNodeInteraction.clearText() = performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("")) }

    // Экран один на все шаги: без ключа он помнил бы состояние прошлого шага.
    private var shown = 0

    private fun show(content: @Composable () -> Unit) {
        compose.mainClock.autoAdvance = true
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { key(shown++) { content() } } }
        }
        compose.waitForIdle()
    }

    private fun step(name: String) = println("ScreenGuardsTest: $name")

    @Test
    fun fixes() {
        rowMarkedAtOnce()
        planIsNotSwipedTomorrow()
        calendarFollowsMonth()
        reviewIgnoresDoubleTap()
        reviewKeepsButtonsWithLongBody()
        matrixCheckboxOnce()
        habitBeforeStart()
        personNameAndDate()
        personContacts()
        taskTypeFilters()
        archiveReset()
        attachmentRemovalAsks()
        historyStaysExpanded()
        momentsGroupGone()
        personStackReturnsToLayer()
    }

    /** lists №2 и №5: отметка уходит сразу (не по таймеру внутри строки), двойное нажатие не отправляется, список держит строку с галочкой. */
    private fun rowMarkedAtOnce() {
        step("строка: отметка сразу")
        var state by mutableStateOf(ui(listOf(entry("1", "Созвон"))))
        val toggled = mutableListOf<Pair<String, Boolean>>()
        fun groups(s: PinUi) = listOf(RowGroup("Задачи", EntryList(EntryList.Kind.DAY, "$today").rows(s.entries.values, s.today)))
        show {
            Surface(Modifier.fillMaxSize()) {
                RowListScreen(
                    state, "ДЕНЬ", "Понедельник, 14 декабря",
                    groups = groups(state), emptyText = "В этот день задач нет.",
                    onBack = {}, onOpen = {}, onToggle = { id, done -> toggled += id to done },
                )
            }
        }
        compose.onAllNodes(isToggleable()).assertCountEquals(1)

        // Часы стоят: кадры не идут, а отметка уже ушла наружу.
        compose.mainClock.autoAdvance = false
        compose.onNode(isToggleable()).toggle()
        assertEquals("отметка уходит в базу сразу", listOf("1" to true), toggled)
        compose.onNode(isToggleable()).toggle()
        assertEquals("второе нажатие, пока строка «уходится», не отправляется", 1, toggled.size)

        // База ответила: список ещё держит прежние данные — строку с галочкой видно, прежде чем она уйдёт из списка.
        compose.runOnUiThread { state = ui(listOf(entry("1", "Созвон", status = TaskStatus.DONE, completedDay = today))) }
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Созвон").assertExists()
        compose.mainClock.advanceTimeBy(ROW_HOLD_MS)
        compose.onAllNodesWithText("Созвон").assertCountEquals(0)
        compose.onNodeWithText("В этот день задач нет.").assertExists()
    }

    /** lists №2: свайп влево по плану не предлагает «на завтра» — правило переноса записало бы плану день. */
    private fun planIsNotSwipedTomorrow() {
        step("план: свайп влево")
        val state = ui(listOf(entry("p", "Прочитать книгу", day = null, type = EntryType.PLAN), entry("t", "Позвонить")))
        fun line(e: EntryEntity) = EntryList.Row(Assignments.Line(e, Assignments.snapshotOf(e), emptyList()))
        val tomorrow = mutableListOf<String>()
        show {
            Surface(Modifier.fillMaxSize()) {
                RowListScreen(
                    state, "МАТРИЦА", "Отложить или убрать",
                    groups = listOf(RowGroup(null, listOf(line(state.entries.getValue("t")), line(state.entries.getValue("p"))), showDay = true)),
                    look = { t ->
                        RowLook(canToggle = if (t.type == EntryType.PLAN) false else null, notes = if (t.type == EntryType.PLAN) listOf("💡 план") else emptyList())
                    },
                    emptyText = "", onBack = {}, onOpen = {}, onToggle = { _, _ -> }, onTomorrow = { tomorrow += it },
                )
            }
        }
        compose.onNode(clickableText("Позвонить")).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals("обычная задача уходит «на завтра»", listOf("t"), tomorrow)
        compose.onNode(clickableText("Прочитать книгу")).performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals("плану свайп «на завтра» не предлагают", listOf("t"), tomorrow)
    }

    /** lists №1 и №3: панель дня вслед за листанием месяцев показывает выделенный день из сетки; повторное нажатие по галочке не отправляется. */
    private fun calendarFollowsMonth() {
        step("календарь: листание месяцев")
        val january14 = LocalDate.of(2027, 1, 14).toEpochDay()
        val january1 = LocalDate.of(2027, 1, 1).toEpochDay()
        val state = ui(listOf(
            entry("1", "Сегодняшняя"), entry("2", "Январская", day = january14),
            entry("3", "Салют", day = january1), entry("4", "Ёлка", day = january1 - 1),
        ))
        val toggled = mutableListOf<Pair<String, Boolean>>()
        show { CalendarScreen(state, { _, _ -> flowOf(emptyList()) }, {}, {}, { id, done -> toggled += id to done }, {}) }
        compose.onNodeWithText(RuText.headline(today)).assertExists()
        compose.onAllNodesWithText("Сегодняшняя").assertCountEquals(2) // сетка и панель дня
        compose.onAllNodesWithText("Сегодня").assertCountEquals(0)

        compose.onNodeWithContentDescription("Следующий месяц").performClick()
        compose.onNodeWithText("Январь 2027").assertExists()
        // Панель — о дне из показанного месяца, и данные в ней его же (раньше заголовок оставался «14 декабря» с пустой панелью).
        compose.onNodeWithText(RuText.headline(january14)).assertExists()
        compose.onAllNodesWithText("Январская").assertCountEquals(2) // сетка и панель дня
        compose.onAllNodesWithText("Сегодняшняя").assertCountEquals(0)
        compose.onNodeWithText("Сегодня").assertExists()

        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        compose.onNode(isToggleable()).toggle()
        compose.onNode(isToggleable()).toggle()
        compose.mainClock.autoAdvance = true
        assertEquals("двойное нажатие по галочке панели — одна отметка", listOf("2" to true), toggled)

        compose.onNodeWithContentDescription("Предыдущий месяц").performClick()
        compose.onNodeWithText("Декабрь 2026").assertExists()
        compose.onNodeWithText(RuText.headline(today)).assertExists()
        compose.onAllNodesWithText("Сегодняшняя").assertCountEquals(2) // сетка и панель дня
        compose.onAllNodesWithText("Январская").assertCountEquals(0)
        compose.onAllNodesWithText("Сегодня").assertCountEquals(0)

        // Видны задачи по обе стороны границы года. Нажатие по подписи меняет месяц и день панели.
        compose.onNodeWithText("Салют").assertIsDisplayed().performClick()
        compose.onNodeWithText("Январь 2027").assertExists()
        compose.onNodeWithText(RuText.headline(january1)).assertExists()
        compose.onNodeWithText("Ёлка").assertIsDisplayed().performClick()
        compose.onNodeWithText("Декабрь 2026").assertExists()
        compose.onNodeWithText(RuText.headline(january1 - 1)).assertExists()
        compose.onNodeWithText("Неделя").performClick()
        compose.onNodeWithText("Салют").assertIsDisplayed()
    }

    /** lists №4 и №11: двойное нажатие в разборе не действует на следующую задачу; задачу, которую уже не нужно разбирать, пропускают. */
    private fun reviewIgnoresDoubleTap() {
        step("разбор: двойное нажатие")
        fun rolled(id: String, title: String) = entry(id, title, original = today - 3, rollovers = 2)
        var state by mutableStateOf(ui(listOf(rolled("a", "Первая"), rolled("b", "Вторая"), rolled("c", "Третья"), rolled("d", "Четвёртая"))))
        val actions = mutableListOf<Pair<String, ReviewAction>>()
        show { ReviewScreen(state, { id, action -> actions += id to action }, {}) }
        compose.onNodeWithText("Первая").assertExists()

        compose.mainClock.autoAdvance = false
        val delete = compose.onNodeWithText("Удалить")
        delete.performSemanticsAction(SemanticsActions.OnClick)
        delete.performSemanticsAction(SemanticsActions.OnClick)
        compose.mainClock.autoAdvance = true
        assertEquals("двойное нажатие — одно действие", listOf("a" to ReviewAction.Delete), actions)

        compose.mainClock.advanceTimeBy(REVIEW_ACT_GAP_MS + 200)
        compose.onNodeWithText("Вторая").assertExists()
        compose.onNodeWithText("Удалить").performClick()
        assertEquals(listOf("a" to ReviewAction.Delete, "b" to ReviewAction.Delete), actions)

        // «Третью» выполнили в другом месте, пока шёл разбор: она не предлагается с кнопками — сразу «Четвёртая».
        compose.runOnUiThread { state = ui(listOf(rolled("d", "Четвёртая"), entry("c", "Третья", status = TaskStatus.DONE, completedDay = today))) }
        compose.waitForIdle()
        compose.onNodeWithText("Четвёртая").assertExists()
        compose.onAllNodesWithText("Третья").assertCountEquals(0)
    }

    /** Длинное описание не уводит кнопки разбора за экран: карточка занимает место, какое осталось после кнопок, и прокручивается сама. */
    private fun reviewKeepsButtonsWithLongBody() {
        step("разбор: длинное описание")
        val body = (1..30).joinToString("\n\n") { "Пояснение $it: что нужно сделать по задаче, что уточнить и в каком порядке." } +
            "\n\n- [ ] первый подпункт\n- [ ] второй подпункт"
        val long = entry("long", "Сделать комментарии к задачам и подпунктам задач", original = today - 3, rollovers = 2).copy(body = body)
        show { ReviewScreen(ui(listOf(long)), { _, _ -> }, {}) }
        compose.onNodeWithText("Сделать комментарии к задачам и подпунктам задач").assertIsDisplayed()
        // Все действия — на экране под карточкой, какое бы длинное ни было описание (карточка схлопывала их в нулевую высоту).
        for (label in listOf("Сделаю сегодня", "Завтра", "На дату…", "Уже сделано", "В планы", "Удалить", "Не сейчас →")) {
            compose.onNodeWithText(label).assertIsDisplayed()
        }
        // Хвост описания — за краем карточки; доезжает прокруткой внутри неё, кнопки при этом остаются на месте.
        val tail = compose.onNodeWithText("Подпункты: 0 из 2")
        tail.assertIsNotDisplayed()
        tail.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Сделаю сегодня").assertIsDisplayed()
    }

    /** secondary №12: двойное нажатие на галочку матрицы — одна отметка (иначе закрывались два повтора). */
    private fun matrixCheckboxOnce() {
        step("матрица: галочка")
        val toggled = mutableListOf<Pair<String, Boolean>>()
        show { MatrixScreen(ui(listOf(entry("m", "Звонок"))), {}, { id, done -> toggled += id to done }, { _, _ -> }, {}) }
        compose.onAllNodes(isToggleable()).assertCountEquals(1)
        compose.mainClock.autoAdvance = false
        compose.onNode(isToggleable()).toggle()
        compose.onNode(isToggleable()).toggle()
        compose.mainClock.autoAdvance = true
        assertEquals("двойное нажатие — одна отметка", listOf("m" to true), toggled)
    }

    /** secondary №7 и №12 (кружок привычки) и правило привычки: дни до начала не нажимаются; двойное нажатие — одна отметка; правило другого вида не становится «каждый день». */
    private fun habitBeforeStart() {
        step("привычка: дни до начала")
        val rule = RepeatRule.EveryNDays(3)
        val habit = entry("h", "Зарядка", day = null, type = EntryType.HABIT).copy(repeatRule = RepeatRule.format(rule), repeatAnchor = today - 3)
        val state = ui(listOf(habit), habits = listOf(HabitInfo("h", rule, startDay = today - 3, doneDays = emptySet())))
        val toggled = mutableListOf<Long>()
        var saved: RepeatRule? = null
        show {
            HabitScreen(state, "h", onSave = { _, r, _ -> saved = r }, onPause = {}, onToggle = { toggled += it }, onDelete = {}, onClose = {})
        }
        // Привычку начали вести в пятницу 11-го: понедельник–среда (8, 9, 10) кружки не нажимаются.
        compose.onNodeWithText("8").performScrollTo().assertHasNoClickAction()
        compose.onNodeWithText("10").assertHasNoClickAction()
        compose.onNodeWithText("11").assertHasClickAction()
        // Часы стоят: второе нажатие приходит, пока база не ответила, — «отметить» и следом «снять» отменяли бы друг друга.
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("11").toggle()
        compose.onNodeWithText("11").toggle()
        compose.mainClock.autoAdvance = true
        assertEquals("двойное нажатие по кружку — одна отметка", listOf(today - 3), toggled)

        // Правило «каждые 3 дня» пришло из файла: карточка умеет только «каждый день» и дни недели — пока дни не выбраны,
        // сохраняется прежнее расписание, а не «каждый день».
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNode(clickableText("Каждый день")).assertIsNotSelected()
        compose.onNode(clickableText("вт")).assertIsNotSelected()
        compose.onNodeWithText("каждые 3 дня", substring = true).assertExists()
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals(rule, saved)
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNode(clickableText("вт")).performClick()
        compose.onNode(clickableText("вт")).assertIsSelected()
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals(RepeatRule.Weekly(setOf(DayOfWeek.TUESDAY)), saved)
    }

    /** secondary №8, №9 и имя: ошибка у дописанной даты, будущий год — ошибка; имя со знаками [ ] | не сохраняется; тёзка — с предупреждением; чип подарка не идёт по кругу. */
    private fun personContacts() {
        step("человек: контакты и выбор супруга")
        val people = listOf(person("a", "Аня"), person("b", "Борис"))
        var saved: com.sonnik.pin.data.ContactDraft? = null
        show {
            Surface(Modifier.fillMaxSize()) {
                PersonScreen(ui(emptyList(), people), "a", onSave = { _, _, _, _, _, c -> saved = c },
                    onDelete = {}, onSaveGift = { _, _, _ -> }, onGiftStatus = { _, _ -> }, onDeleteEntry = {}, onClose = {})
            }
        }
        compose.onNodeWithText("Номер телефона").assertDoesNotExist()
        compose.onNodeWithText("Заметка").assertDoesNotExist()
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNodeWithContentDescription("Найти супруга").performScrollTo().assertHasClickAction()
        compose.onNodeWithText("Супруг или супруга").performTextInput("Бор")
        compose.onNodeWithText("Борис").performClick()
        compose.onNodeWithText("Номер телефона").performScrollTo().performTextInput("+7 901")
        compose.onNodeWithText("Ссылки на соцсети").performScrollTo().performTextInput("https://example.org")
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals("b", saved?.spouseId)
        assertEquals("+7 901", saved?.phone)
        assertEquals("https://example.org", saved?.socialLinks)
        compose.onNodeWithContentDescription("Убрать супруга").performScrollTo().performClick()
        compose.onNodeWithText("Супруг или супруга").performScrollTo().performTextInput("Николай")
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals("Николай", saved?.spouseName)
    }

    private fun personNameAndDate() {
        step("человек: имя и дата")
        val anya = person("p1", "Аня")
        val savedNames = mutableListOf<String>()
        show {
            Surface(Modifier.fillMaxSize()) {
                PersonScreen(ui(emptyList(), listOf(anya)), null, onSave = { name, _, _, _, _, _ -> savedNames += name }, onDelete = {}, onSaveGift = { _, _, _ -> }, onGiftStatus = { _, _ -> }, onDeleteEntry = {}, onClose = {})
            }
        }
        fun nameField() = compose.onAllNodes(hasSetTextAction())[0]
        fun dateField() = compose.onAllNodes(hasSetTextAction())[1]

        // Имя со знаками, из которых не собрать «[[Имя]]», поле объясняет, а «Сохранить» выключен.
        nameField().performTextInput("А[ня]")
        nameField().assert(errored)
        compose.onNodeWithText("Имя не может содержать знаки [ ] |").assertExists()
        compose.onNodeWithText("Сохранить").assertIsNotEnabled()

        // Дата: 5–7 цифр (год на половине) — не ошибка; дописанная неверная — ошибка.
        dateField().performTextInput("1011")
        dateField().assert(errored.not())
        dateField().performTextInput("9")
        dateField().assert(errored.not())
        dateField().performTextInput("77")
        dateField().assert(errored.not())
        dateField().clearText()
        dateField().performTextInput("10112027")
        dateField().assert(errored)
        compose.onNodeWithText("Год рождения в будущем").assertExists()
        dateField().clearText()
        dateField().performTextInput("10111850")
        compose.onNodeWithText("Год — от 1900 до 2100").assertExists()
        dateField().clearText()
        dateField().performTextInput("10111997")
        dateField().assert(errored.not())

        // Тёзка: с двумя Анями «[[Аня]]» перестаёт обозначать человека — не сохранять молча.
        nameField().clearText()
        nameField().performTextInput("аня")
        compose.onNodeWithText("Сохранить").assertIsEnabled().performClick()
        compose.onNodeWithText("Уже есть человек с таким именем").assertExists()
        assertEquals(emptyList<String>(), savedNames)
        compose.onNodeWithText("Всё равно сохранить").performClick()
        assertEquals(listOf("аня"), savedNames)

        // Чип статуса подарка идёт вперёд и не возвращается в «идею» нажатием на «подарен».
        val gifts = listOf(
            EntryEntity(id = "g1", type = EntryType.GIFT.name, title = "Книга", dueDay = null, personId = "p1", giftStatus = GiftStatus.GIVEN.name, createdAt = t0, updatedAt = t0),
            EntryEntity(id = "g2", type = EntryType.GIFT.name, title = "Шарф", dueDay = null, personId = "p1", giftStatus = GiftStatus.IDEA.name, createdAt = t0 + 1, updatedAt = t0),
        )
        val statuses = mutableListOf<Pair<String, GiftStatus>>()
        show {
            Surface(Modifier.fillMaxSize()) {
                PersonScreen(ui(gifts, listOf(anya)), "p1", onSave = { _, _, _, _, _, _ -> }, onDelete = {}, onSaveGift = { _, _, _ -> }, onGiftStatus = { id, s -> statuses += id to s }, onDeleteEntry = {}, onClose = {})
            }
        }
        compose.onNodeWithText("+ Идея").assertDoesNotExist()
        compose.onNodeWithText("подарен").assertExists()
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNodeWithText("подарен").performScrollTo().performClick()
        assertEquals("«подарен» не возвращается в «идею»", emptyList<Pair<String, GiftStatus>>(), statuses)
        compose.onNodeWithText("идея").performScrollTo().performClick()
        assertEquals(listOf("g2" to GiftStatus.BOUGHT), statuses)
    }

    private fun taskTypeFilters() {
        step("поиск: все задачи, разовые и периодические")
        val state = ui(listOf(
            entry("one", "Заказать билеты", day = today + 90),
            entry("later", "Выбрать книгу", day = null),
            entry("series", "Проверить почту", type = EntryType.RECURRING).copy(repeatRule = "daily", repeatAnchor = today),
            entry("plan", "Поездка", day = null, type = EntryType.PLAN),
            entry("deleted", "Удалённая").copy(deleted = true),
        ))
        show { Surface(Modifier.fillMaxSize()) { AllEntriesScreen(state, {}, {}) } }
        fun choose(label: String, count: Int) {
            compose.onNode(stateChip(label, false)).performScrollTo().performClick()
            compose.onNode(stateChip(label, true)).assertExists()
            compose.onNodeWithText("Найдено: $count").assertExists()
        }
        compose.onNodeWithText("Найдено: 4").assertExists()
        choose("Все задачи", 3)
        compose.onAllNodesWithText("Поездка").assertCountEquals(0)
        choose("Разовые", 2)
        compose.onNodeWithText("Выбрать книгу").assertExists()
        choose("Периодические", 1)
        compose.onNodeWithText("Проверить почту").assertExists()
        choose("Без даты", 0)
        choose("Все задачи", 1)
        compose.onNodeWithText("Выбрать книгу").assertExists()
        compose.onNodeWithText("Сбросить").performClick()
        compose.onNodeWithText("Найдено: 4").assertExists()
        compose.onNode(stateChip("Все задачи", false)).assertExists()
    }

    /** lists №7: в архиве «Сбросить» возвращает к архиву, а не ко всем записям под заголовком архива; заголовок следует содержанию. */
    private fun archiveReset() {
        step("архив: сброс")
        show {
            Surface(Modifier.fillMaxSize()) {
                AllEntriesScreen(ui(listOf(entry("o", "Открытая"), entry("d", "Сделанная", status = TaskStatus.DONE, completedDay = today))), {}, {}, initialState = SearchState.DONE)
            }
        }
        compose.onNodeWithText("Архив выполненных").assertExists()
        compose.onNodeWithText("Сделанная").assertExists()
        compose.onAllNodesWithText("Открытая").assertCountEquals(0)
        compose.onAllNodesWithText("Сбросить").assertCountEquals(0)
        compose.onNode(stateChip("Выполнено", selected = true)).assertExists()

        compose.onNode(stateChip("Все", selected = false)).performScrollTo().performClick()
        compose.onNodeWithText("Все записи").assertExists()
        compose.onNodeWithText("Открытая").assertExists()
        compose.onNodeWithText("Сбросить").performClick()
        compose.onNodeWithText("Архив выполненных").assertExists()
        compose.onAllNodesWithText("Открытая").assertCountEquals(0)
        compose.onNode(stateChip("Выполнено", selected = true)).assertExists()
        compose.onAllNodesWithText("Сбросить").assertCountEquals(0)
    }

    /** secondary №4: чип вложения только открывает; «Убрать» — отдельная кнопка и с вопросом. */
    private fun attachmentRemovalAsks() {
        step("вложения: убрать с вопросом")
        val file = Attachment("a1", "Договор на поставку и монтаж оборудования за ноябрь 2026 года.pdf")
        val opened = mutableListOf<Attachment>()
        val removed = mutableListOf<Attachment>()
        show {
            Box(Modifier.width(280.dp)) {
                AttachmentsSection(listOf(file), onAdd = null, onOpen = { opened += it }, onRemove = { removed += it })
            }
        }
        compose.onNodeWithText(file.name, substring = true).assertIsDisplayed().performTouchInput { click() }
        assertEquals("чип открывает файл", listOf(file), opened)
        compose.onAllNodesWithContentDescription("Убрать «${file.name}»").assertCountEquals(1)
        compose.onNodeWithContentDescription("Убрать «${file.name}»").assertWidthIsAtLeast(40.dp).assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithText("Убрать вложение?").assertExists()
        assertEquals("пока не подтвердили — ничего не убрано", emptyList<Attachment>(), removed)
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(emptyList<Attachment>(), removed)
        compose.onNodeWithContentDescription("Убрать «${file.name}»").performTouchInput { click() }
        compose.onNodeWithText("Убрать").performClick()
        assertEquals(listOf(file), opened)
        assertEquals(listOf(file), removed)
    }

    /**
     * Развёрнутая история переживает пересоздание окна. Пересоздание — через держатель сохраняемого состояния, как у
     * настоящих окон и экранов навигации: когда блок уходит из сборки, его состояние пишется в держатель, когда тот же ключ
     * собирается снова — читается из держателя. Обычное `remember` в блоке такого перехода не переживает — сборка под ключом
     * создаётся заново. Встроенный тестер восстановления сюда не годится: он требует пустое окно, а у главной активности
     * оно уже занято.
     */
    private fun historyStaysExpanded() {
        step("история: развёрнута после поворота")
        val occurrences = (1..7).map {
            Occurrence(day = today - it, completedDay = today - it, onTime = true, rollovers = 0, itemsDone = null, itemsTotal = null)
        }
        var mounted by mutableStateOf(true)
        show {
            val holder = rememberSaveableStateHolder()
            if (mounted) holder.SaveableStateProvider("history") { HistoryBlock(OccurrenceHistory(occurrences), today) }
        }
        compose.onNodeWithText("Ещё 2").performClick()
        compose.onNodeWithText("Свернуть").assertExists()

        // «Повернули»: блок ушёл из сборки и собрался заново под тем же ключом.
        compose.runOnUiThread { mounted = false }
        compose.waitForIdle()
        compose.onAllNodesWithText("Свернуть").assertCountEquals(0)
        compose.runOnUiThread { mounted = true }
        compose.waitForIdle()
        compose.onNodeWithText("Свернуть").assertExists()
        compose.onAllNodesWithText("Ещё 2").assertCountEquals(0)
    }

    /** Фильтр по группе, которой больше нет, не оставляет пустой список: показаны все записи с отмеченным «Все». */
    private fun momentsGroupGone() {
        step("моменты: исчезнувшая группа")
        val vacation = momentEntry(null, "m1", "Отпуск", "", today - 2, null, "", 0, "Отпуска")
        show { MomentsScreen(ui(listOf(vacation)), { _, _, _, _, _, _, _, _, _ -> }, {}, {}, initialGroup = "Награды") }
        compose.onNodeWithText("Отпуск").assertExists()
        compose.onNodeWithText("Все").assertIsSelected()
        compose.onAllNodesWithText("Ничего не нашлось.").assertCountEquals(0)
    }

    /** lists №10: человек уже в стопке — возвращаемся к его слою, а не кладём второй; «назад» ведёт сразу к карточке. */
    private fun personStackReturnsToLayer() {
        step("стопка: без второго слоя")
        val people = listOf(person("a", "Аня"), person("b", "Борис"))
        // Ответственные — оба: в списке каждого строка несёт метку другого.
        val state = ui(listOf(entry("1", "Общее дело").copy(personId = "b", personIds = "b,a")), people)
        var closed = 0
        show {
            Surface(Modifier.fillMaxSize()) {
                CompositionLocalProvider(LocalPeople provides PeopleLookup(people) {}) {
                    PersonStack(
                        personId = "a",
                        alive = { id -> people.any { it.id == id } },
                        snackbar = SnackbarHostState(),
                        editor = null,
                        card = { onOpenTasks ->
                            PersonScreen(
                                state, "a",
                                onSave = { _, _, _, _, _, _ -> }, onDelete = {}, onSaveGift = { _, _, _ -> }, onGiftStatus = { _, _ -> },
                                onDeleteEntry = {}, onClose = { closed++ }, onOpenTasks = onOpenTasks,
                            )
                        },
                        list = { pid, back -> PersonTasksScreen(state, pid, onBack = back, onOpen = {}, onToggle = { _, _ -> }) },
                    )
                }
            }
        }
        compose.onNodeWithText("Задачи · 1").performScrollTo().performClick()
        compose.onNodeWithText("ЗАДАЧИ").assertExists()
        compose.onNodeWithText("👤 Борис").performScrollTo().performClick()
        compose.onNodeWithText("Борис").assertExists()
        compose.onNodeWithText("👤 Аня").performScrollTo().performClick()
        compose.onAllNodesWithText("Борис").assertCountEquals(0)
        compose.onNodeWithText("ЗАДАЧИ").assertExists()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onAllNodesWithText("ЗАДАЧИ").assertCountEquals(0)
        compose.onAllNodesWithText("Борис").assertCountEquals(0)
        assertEquals("за списком — карточка, её не закрывали", 0, closed)
    }
}
