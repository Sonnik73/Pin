package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Relation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Окна выбора людей без самого окна: карточку кладём прямо на экран и нажимаем кнопки. Окно с полем ввода Robolectric
 * не даёт успокоиться, поэтому содержимое вынесено из окна ([PeoplePickerCard], [PersonPickerCard]).
 *
 * Экран — лёгкое окно [QuickAddActivity], а не главное: у главного окна есть модель, которая при старте работает с базой
 * в корутинах; после теста отменённая корутина всё же начинала транзакцию уже в следующем тесте, с другой базой
 * Robolectric («Illegal connection pointer» падал на ни в чём не виноватом следующем экранном тесте).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class PeoplePickerTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private fun person(id: String, name: String) = PersonEntity(id, name, Relation.OTHER.name, createdAt = 0, updatedAt = 0)

    private val few = listOf(person("p1", "Аня"), person("p2", "Борис"), person("p3", "Мама"))

    private val many = few + listOf(
        person("p4", "Папа"), person("p5", "Вика"), person("p6", "Дядя Коля"), person("p7", "Тётя Света"),
        person("p8", "Иван Петров"), person("p9", "Ольга"), person("p10", "Сергей"),
    )

    /** Что окно вернуло: наборы от «Готово» (порядок важен — он становится порядком имён), выборы одного и сколько раз закрылось. */
    private class Steps {
        val done = mutableListOf<Set<String>>()
        var dismissed = 0
        val picked = mutableListOf<String?>()

        fun multi(people: List<PersonEntity>, selected: Set<String>, modifier: Modifier = Modifier): @Composable () -> Unit = {
            PeoplePickerCard(people, "Ответственные", selected, onChange = { done += it }, none = "Без ответственных", onDismiss = { dismissed++ }, modifier = modifier)
        }

        fun single(people: List<PersonEntity>, selected: String?): @Composable () -> Unit = {
            PersonPickerCard(people, "Кому поручить", selected, onPick = { picked += it }, onDismiss = { dismissed++ })
        }
    }

    // Экран один на все шаги: без ключа карточка помнила бы отметки прошлого шага.
    private var shown = 0

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { key(shown++) { content() } } }
        }
        compose.waitForIdle()
    }

    // Все шаги — в одном тесте: новое приложение на каждый тест оставляет фоновые работы с базой, и они мешают следующему.
    @Test
    fun picking() {
        marks()
        noneAndCancel()
        search()
        keyboard()
        tight()
        single()
        spouse()
    }

    private fun spouse() {
        val twin = person("p11", "Аня").copy(phone = "+7 (901) 123-45-67")
        var picked: String? = null
        var closed = 0
        show {
            SpouseSearch(many + twin, MaterialTheme.typography.bodyLarge, onClose = { closed++ }, onPick = { picked = it.id })
        }
        val search = compose.onNodeWithText("Имя или телефон")
        search.assertIsFocused().performTextInput("нет совпадений")
        compose.onNodeWithText("Никого не нашлось").assertIsDisplayed()
        compose.onNodeWithContentDescription("Очистить").performClick()
        search.performTextInput("901123")
        compose.onNodeWithText("Борис").assertDoesNotExist()
        compose.onNodeWithText("Аня").assertIsDisplayed().performClick()
        assertEquals(twin.id, picked)
        compose.onNodeWithContentDescription("Закрыть").performClick()
        assertEquals(1, closed)
    }

    private fun marks() {
        val s = Steps()
        show(s.multi(many, setOf("p2", "p1")))
        compose.onNodeWithText("Аня").assertIsSelected()
        compose.onNodeWithText("Борис").assertIsSelected()
        compose.onNodeWithText("Без ответственных").assertIsNotSelected()

        compose.onNodeWithText("Мама").performClick()
        compose.onNodeWithText("Мама").assertIsSelected()
        compose.onNodeWithText("Борис").performClick()
        compose.onNodeWithText("Борис").assertIsNotSelected()
        // Пока не нажали «Готово», ничего не применено.
        assertEquals(emptyList<Set<String>>(), s.done)
        compose.onNodeWithText("Готово").performClick()
        // Выбранные — в порядке отметок: Аня была, Маму отметили позже.
        assertEquals(listOf(listOf("p1", "p3")), s.done.map { it.toList() })
        assertEquals(1, s.dismissed)
    }

    private fun noneAndCancel() {
        val s = Steps()
        show(s.multi(few, setOf("p1", "p2")))
        compose.onNodeWithText("Без ответственных").performClick()
        compose.onNodeWithText("Без ответственных").assertIsSelected()
        compose.onNodeWithText("Аня").assertIsNotSelected()

        compose.onNodeWithText("Отмена").performClick()
        assertEquals(emptyList<Set<String>>(), s.done)
        assertEquals(1, s.dismissed)

        compose.onNodeWithText("Готово").performClick()
        assertEquals(listOf(emptyList<String>()), s.done.map { it.toList() })
    }

    private fun search() {
        val s = Steps()
        val twin = person("p11", "Аня").copy(phone = "+7 000")
        val deleted = person("p12", "Гриша").copy(deleted = true)
        show(s.multi(many + twin + deleted, setOf("p1")))
        compose.onNodeWithText("Гриша").assertDoesNotExist()
        // Обе карточки видны с разными подписями. Первая выбрана, вторая нет.
        compose.onNodeWithText("Аня · знакомый · №1").assertIsSelected()
        compose.onNodeWithText("Аня · +7 000 · №2").assertIsNotSelected()

        compose.onNode(hasSetTextAction()).performTextInput("петр")
        compose.onNodeWithText("Иван Петров").assertExists()
        compose.onNodeWithText("Мама").assertDoesNotExist()
        compose.onNodeWithText("Без ответственных").assertIsDisplayed()
        compose.onNodeWithText("Иван Петров").performClick()

        compose.onNodeWithText("Готово").performClick()
        // Отмеченная до поиска Аня осталась после фильтрации.
        assertEquals(listOf(listOf("p1", "p8")), s.done.map { it.toList() })
    }

    private fun keyboard() {
        show(Steps().multi(few, emptySet()))
        compose.onNode(hasSetTextAction()).assertIsNotFocused()
        show(Steps().multi(many, emptySet()))
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    private fun tight() {
        val s = Steps()
        show {
            Box(Modifier.fillMaxWidth().height(360.dp)) { s.multi(many, setOf("p1"))() }
        }
        // «Сергей» — последняя строка списка, за пределами видимого.
        compose.onNodeWithText("Сергей").performScrollTo().performClick()
        compose.onNodeWithText("Сергей").assertIsSelected()
        compose.onNodeWithText("Готово").assertIsDisplayed().performClick()
        compose.onNodeWithText("Отмена").assertIsDisplayed()
        assertEquals(listOf(listOf("p1", "p10")), s.done.map { it.toList() })
    }

    private fun single() {
        val s = Steps()
        show(s.single(few, "p1"))
        compose.onNodeWithText("Борис").performClick()
        compose.onNodeWithText("Никто").performClick()
        assertEquals(listOf("p2", null), s.picked)
        compose.onNodeWithText("Отмена").performClick()
        assertEquals(1, s.dismissed)
    }
}
