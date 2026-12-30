package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.activity.compose.BackHandler
import androidx.lifecycle.lifecycleScope
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.MainActivity
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.TodayBoard
import java.time.LocalDate
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Стопка человека (PersonStack — то, что показывает AppRoot из вкладки «Люди»): карточка, список задач над ней, список
 * другого человека над ним, задача над всем. Проверяются слои и «назад», что недописанное в карточке не пропадает, что
 * закрытый слой не виден для спец. экранов, что строки без дня не отмечаются, что «Отменить» показывается прямо в списке
 * и что метка человека ведёт другим списком, а не чужой карточкой.
 *
 * Тест по требованию, в общий прогон не входит — запускается один:
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.PersonTasksTest"`.
 * Экранные тесты Robolectric с настоящим приложением мешают друг другу в одном JVM: Robolectric после теста сбрасывает
 * таблицу подключений SQLite, не успевшая закончиться работа приложения с базой падает («Illegal connection pointer»), и
 * ошибку приписывают следующему экранному тесту — «UncaughtExceptionsBeforeTest» ещё до его начала (проверено 2026-12-09
 * с PeoplePickerTest: поодиночке зелёные, вместе падает тот, что вторым, в любом порядке). Без PIN_UI экранное правило не
 * создаётся: тест просто пропускается и не собирает на себя ничьих ошибок.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class PersonTasksTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    @get:Rule
    val rule: TestRule = screen ?: TestRule { base, _ -> base }

    /** Вторник, 8 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 8).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun person(id: String, name: String) = PersonEntity(id, name, Relation.OTHER.name, createdAt = t0, updatedAt = t0)

    private fun entry(id: String, title: String, day: Long? = today, rollovers: Int = 0, body: String = "", personId: String? = "a", type: EntryType = EntryType.ONE_TIME) =
        EntryEntity(
            id = id, type = type.name, title = title, body = body, dueDay = day, originalDay = day, rollovers = rollovers,
            personId = personId, createdAt = t0 + id.hashCode(), updatedAt = t0,
        )

    /** Меню строки за «⋮»: в нём «Не получилось выполнить» (прежде — своя кнопка в строке, с одной подписью действия). */
    private fun rowMenu() = hasContentDescription("Ещё")

    private fun ui(entries: List<EntryEntity>, people: List<PersonEntity>): PinUi {
        val byId = entries.associateBy { it.id }
        return PinUi(today = today, board = TodayBoard.build(emptyList(), today, { null }), entries = byId, settings = SettingsEntity(), people = people)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-xhdpi")
    fun phoneInPeopleListOpensPerson() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val number = "+7 (000) 123-45-67 доб. 12345"
        val people = listOf(person("a", "Анна").copy(phone = " $number "), person("b", "Борис"))
        val state = ui(emptyList(), people)
        var opened: String? = null
        compose.activity.setContent {
            PinTheme { PeopleScreen(state, { opened = it }, {}, {}) }
        }
        compose.onNodeWithText(number).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals("a", opened) }
        compose.onNodeWithText("Борис").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText(number).assertCountEquals(1)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-xhdpi")
    fun personCardEditInPlace() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val anna = person("a", "Анна").copy(phone = "+7 000", note = "  ")
        val state = ui(emptyList(), listOf(anna))
        compose.activity.setContent {
            PinTheme {
                PersonScreen(state, "a", { _, _, _, _, _, _ -> error("Сохранение без подтверждения") },
                    {}, { _, _, _ -> }, { _, _ -> }, {}, { error("Карточка закрылась") })
            }
        }
        compose.onNodeWithText("+7 000").assertIsDisplayed()
        for (label in listOf("Заметка", "Супруг или супруга", "День рождения", "Пол", "Подарки", "Имя")) {
            compose.onNodeWithText(label).assertDoesNotExist()
        }
        compose.onNodeWithText("Редактировать").assertIsDisplayed().performClick()
        compose.onNodeWithText("Имя").assertIsDisplayed()
        compose.onNodeWithText("Заметка").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("+7 000").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Редактировать").assertIsDisplayed().performClick()
        compose.onNodeWithText("Имя").performTextInput("123")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Продолжить редактирование").performClick()
        compose.onNodeWithText("123", substring = true).assertExists()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Не сохранять").performClick()
        compose.onNodeWithText("Редактировать").assertIsDisplayed()
        compose.onNodeWithText("123", substring = true).assertDoesNotExist()
    }

    @Test
    fun `задачи человека — слои над карточкой, разделы как на «Сегодня», назад — уровень за уровнем`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val people = listOf(person("a", "Аня"), person("b", "Борис"))
        val ui = ui(
            listOf(
                entry("1", "Помыть машину", rollovers = 3, body = "- [ ] Кузов\n- [ ] Салон"),
                // Чужая задача: у Ани здесь только один пункт — строка раскрыта сразу.
                entry("9", "Ремонт", rollovers = 1, body = "- [ ] Выключить автомат [[Аня]]\n- [ ] Провода", personId = "b"),
                entry("2", "Звонок"),
                entry("4", "Зарядка", body = "- [x] Разминка\n- [ ] Пресс", type = EntryType.RECURRING),
                entry("6", "Завтра", day = today + 1),
                // Без дня: правила закрыть её не могут — строка только открывает.
                entry("7", "Без дня", day = null),
                entry("8", "Чужое", personId = "b"),
            ),
            people,
        )
        val opened = mutableListOf<String>()
        val toggled = mutableListOf<Pair<String, Boolean>>()
        val failed = mutableListOf<String>()
        val rootOpened = mutableListOf<String>()
        var closed = 0
        val snackbar = SnackbarHostState()
        compose.activity.setContent {
            PinTheme {
                // Как в AppRoot: метки людей знает корневой поиск и открывает карточкой — список перехватывает метку у себя.
                CompositionLocalProvider(LocalPeople provides PeopleLookup(people) { rootOpened += it }) {
                    Surface(Modifier.fillMaxSize()) {
                        var editorShown by remember { mutableStateOf(false) }
                        PersonStack(
                            personId = "a",
                            alive = { id -> people.any { it.id == id } },
                            snackbar = snackbar,
                            // Вместо редактора и быстрой правки: экран с тем же «назад».
                            editor = if (editorShown) ({
                                Box(Modifier.fillMaxSize().background(Color.White)) {
                                    BackHandler { editorShown = false }
                                    Text("РЕДАКТОР")
                                }
                            }) else null,
                            card = { onOpenTasks ->
                                PersonScreen(
                                    ui, "a",
                                    onSave = { _, _, _, _, _, _ -> }, onDelete = {}, onSaveGift = { _, _, _ -> }, onGiftStatus = { _, _ -> },
                                    onDeleteEntry = {}, onClose = { closed++ }, onOpenTasks = onOpenTasks,
                                )
                            },
                            list = { pid, back ->
                                PersonTasksScreen(
                                    ui, pid, onBack = back,
                                    onOpen = { opened += it; editorShown = true }, onToggle = { id, done -> toggled += id to done },
                                    onFail = { failed += it },
                                )
                            },
                        )
                    }
                }
            }
        }

        // В карточке — счётчик, сходящийся со списком, а не прежний список задач.
        compose.onNodeWithText("Задачи · 6").assertExists()
        compose.onNodeWithText("Помыть машину").assertDoesNotExist()
        compose.onNodeWithText("Номер телефона").assertDoesNotExist()
        compose.onNodeWithText("Заметка").assertDoesNotExist()
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNodeWithText("Заметка").performTextInput("Любит пионы")

        fun openList() {
            compose.onNodeWithText("Задачи · 6").performScrollTo().performClick()
            compose.onAllNodesWithText("Перенесённые").onFirst().assertIsDisplayed()
        }
        openList()

        // Карточка под списком для спец. экранов (и для теста) закрыта: до её кнопок и полей не достать.
        compose.onNodeWithText("Сохранить").assertDoesNotExist()
        compose.onNodeWithText("Заметка").assertDoesNotExist()
        compose.onAllNodesWithContentDescription("Назад").assertCountEquals(1)

        // Разделы — как на «Сегодня», в том же порядке; без дня — последним.
        fun y(text: String) = compose.onAllNodesWithText(text).onLast().fetchSemanticsNode().positionInRoot.y
        assertTrue(y("Перенесённые") < y("Помыть машину"))
        assertTrue(y("Помыть машину") < y("Ремонт"))
        assertTrue(y("Ремонт") < y("На сегодня"))
        assertTrue(y("На сегодня") < y("Звонок"))
        assertTrue(y("Зарядка") < y("Скоро"))
        assertTrue(y("Скоро") < y("Завтра"))
        compose.onNodeWithText("Чужое").assertDoesNotExist()
        compose.onNodeWithText("День не поставлен", substring = true).assertExists()
        // Своя задача со списком свёрнута, чужая с её пунктом — раскрыта сразу.
        compose.onNodeWithText("☑ 0/2  ▼").assertExists()
        compose.onNodeWithText("☑ 0/2  ▲").assertExists()
        compose.onAllNodesWithText("Выключить автомат", substring = true).onFirst().assertExists()

        // Строка без дня: ни галочки, ни меню с «Не получилось» — открыть и унести «на завтра» остаётся.
        compose.onNodeWithText("Без дня").performScrollTo()
        val bare = compose.onNodeWithText("Без дня").fetchSemanticsNode().boundsInRoot.center.y
        fun sameRow(other: Float) = other in (bare - 100)..(bare + 100)
        compose.onAllNodes(isToggleable()).fetchSemanticsNodes().forEach { assertFalse("галочка в строке без дня", sameRow(it.boundsInRoot.center.y)) }
        compose.onAllNodes(rowMenu()).fetchSemanticsNodes().forEach { assertFalse("меню действий в строке без дня", sameRow(it.boundsInRoot.center.y)) }
        // У датированных строк раздела оно есть.
        compose.onNode(rowMenu() and hasAnyAncestor(hasText("Зарядка"))).performScrollTo().assertExists()

        // Задача из списка — экраном над ним: список для спец. экранов закрыт, «назад» возвращает к списку.
        compose.onNodeWithText("Без дня").performClick()
        compose.onNodeWithText("РЕДАКТОР").assertIsDisplayed()
        compose.onAllNodesWithText("Перенесённые").assertCountEquals(0)
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onAllNodesWithText("Перенесённые").onFirst().assertIsDisplayed()
        compose.onNodeWithText("Ремонт").performScrollTo().performClick()
        compose.onNodeWithText("РЕДАКТОР").assertIsDisplayed()
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onAllNodesWithText("Перенесённые").onFirst().assertIsDisplayed()
        assertEquals("без дня и датированная открываются одинаково", listOf("7", "9"), opened)

        // Галочка первой строки («Помыть машину») отмечает; «Не получилось» у периодической с отметками спрашивает.
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        // Галочка сначала закрашивается, отметка уходит в хранилище через мгновение.
        compose.waitUntil(5_000) { toggled.size == 1 }
        compose.onNode(rowMenu() and hasAnyAncestor(hasText("Зарядка"))).performScrollTo().performClick()
        compose.onNodeWithText("Не получилось выполнить").performClick()
        compose.onNodeWithText("Не получилось выполнить?").assertIsDisplayed()
        compose.onNodeWithText("Не получилось").performClick()
        assertEquals(listOf("1" to true), toggled)
        assertEquals(listOf("4"), failed)

        // «Выполнено · Отменить» показывается прямо в списке: случайную отметку снимают, не уходя из него.
        val results = mutableListOf<SnackbarResult>()
        compose.activity.lifecycleScope.launch { results += snackbar.showSnackbar("Выполнено: Помыть машину", actionLabel = "Отменить") }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Выполнено: Помыть машину").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Отменить").assertIsDisplayed().performClick()
        compose.waitUntil(5_000) { results.isNotEmpty() }
        assertEquals(listOf(SnackbarResult.ActionPerformed), results)

        // Метка человека в строке ведёт другим списком здесь же: карточку под ним никто не меняет.
        compose.onNodeWithText("👤 Борис").performScrollTo().performClick()
        compose.onNodeWithText("Борис").assertExists()
        compose.onNodeWithText("Чужое").assertExists()
        compose.onNodeWithText("Помыть машину").assertDoesNotExist()
        assertEquals("корневой поиск меток не звали", emptyList<String>(), rootOpened)
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onNodeWithText("Аня").assertExists()
        compose.onNodeWithText("Помыть машину").assertExists()

        // «Назад» в списке закрывает список, а не карточку; написанное в карточке без «Сохранить» — на месте.
        compose.activity.onBackPressedDispatcher.onBackPressed()
        compose.onAllNodesWithText("Перенесённые").assertCountEquals(0)
        compose.onNodeWithText("Любит пионы").assertExists()
        assertEquals("карточка осталась открыта", 0, closed)
        compose.onNodeWithText("Сохранить").assertExists()

        openList()
        compose.onAllNodesWithContentDescription("Назад").onLast().performClick()
        compose.onAllNodesWithText("Перенесённые").assertCountEquals(0)
        // Черновик по-прежнему в редакторе. Отказ возвращает к просмотру.
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Не сохранять").performClick()
        compose.onNodeWithText("Редактировать").assertExists()
        assertEquals(0, closed)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, closed)

        // Задач нет — сказано, откуда они берутся.
        val idle = person("c", "Вика")
        compose.activity.setContent {
            PinTheme {
                Surface(Modifier.fillMaxSize()) {
                    PersonTasksScreen(ui(emptyList(), listOf(idle)), "c", onBack = {}, onOpen = {}, onToggle = { _, _ -> })
                }
            }
        }
        compose.onAllNodesWithText("Задач нет.", substring = true).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText("Перенесённые").assertCountEquals(0)
    }
}
