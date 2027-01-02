package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.QuickAdd
import com.sonnik.pin.engine.QuickAdd.QuickMarkKind
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RepeatRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Строка быстрого добавления: чип «важная» снимает важность, взятую из «!» в строке; подсветка считается по текущей строке
 * (разные строки разбираются в одинаковый черновик); диалог повтора берёт дату «каждый год» из правила, а не из поля дня.
 * Окно — лёгкая [QuickAddActivity], экран кладём прямо на него.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class QuickAddFieldTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val today = 20_750L

    private var shown = 0

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { key(shown++) { content() } } }
        }
        compose.waitForIdle()
    }

    /** Стили, наложенные на текст поля (то, что видит пользователь). */
    private fun spans(): List<AnnotatedString.Range<SpanStyle>> {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.flatMap { it.layoutInput.text.spanStyles }
    }

    private fun add(added: MutableList<QuickDraft>) {
        compose.onNodeWithContentDescription("Добавить").performClick()
        compose.waitForIdle()
        assertEquals("добавилось ровно одна задача", 1, added.size)
    }

    @Test
    fun `чип «важная» снимает важность, взятую из «!» в строке`() {
        val added = mutableListOf<QuickDraft>()
        show { QuickAddField(today, onAdd = { added += it }, initialText = "! срочно позвонить") }
        compose.onNodeWithText("важная").assertExists()
        add(added)
        assertEquals("без правки чипом важность как в строке", Priority.HIGH, added.single().priority)

        // Передумали: тап по «важная» — задача станет обычной. Прежде чип записывал ту же важность, что уже в строке.
        added.clear()
        show { QuickAddField(today, onAdd = { added += it }, initialText = "! срочно позвонить") }
        compose.onNodeWithText("важная").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("+ важно").assertExists()
        add(added)
        assertEquals(Priority.NORMAL, added.single().priority)
    }

    @Test
    fun `подсветка считается по текущей строке, а не по прежней`() {
        // «позвонить  завтра» и «позвонить завтра» разбираются в одинаковый черновик: подсветка не пересчитывалась,
        // и «завтра» оставалось подсвеченным со сдвигом на пробел.
        show { QuickAddField(today, onAdd = {}, initialText = "позвонить  завтра") }
        compose.onNode(hasSetTextAction()).performTextReplacement("позвонить завтра")
        compose.waitForIdle()

        val text = "позвонить завтра"
        val word = text.indexOf("завтра")
        val marks = spans().filter { it.item.fontWeight == FontWeight.Medium }
        assertTrue("подсветка накрывает ровно «завтра»: ${marks.map { it.start to it.end }}", marks.any { it.start == word && it.end == word + "завтра".length })
        assertFalse("нет подсветки со сдвигом на прежний пробел", marks.any { it.start == word + 1 })
    }

    @Test
    fun `подсветка не падает на диапазонах длиннее строки`() {
        // Диапазоны считались по длинной строке, а применяются к короткой: раньше — «Reversed range is not supported».
        val highlight = QuickAddHighlight(
            listOf(QuickAdd.QuickMark(5, 40, QuickMarkKind.DATE), QuickAdd.QuickMark(2, 5, QuickMarkKind.TAG), QuickAdd.QuickMark(9, 12, QuickMarkKind.PRIORITY)),
            accent = androidx.compose.ui.graphics.Color.Red, second = androidx.compose.ui.graphics.Color.Blue,
        )
        val short = highlight.filter(AnnotatedString("ab")).text
        assertEquals("ab", short.text)
        assertTrue("вышедшие за конец строки диапазоны не подсвечиваются", short.spanStyles.isEmpty())

        val cut = highlight.filter(AnnotatedString("abcdefgh")).text
        // 2..5 умещается целиком; 5..40 обрезается до конца строки; 9..12 за концом — пропускается.
        assertEquals(setOf(2 to 5, 5 to 8), cut.spanStyles.map { it.start to it.end }.toSet())
    }

    @Test
    fun `«каждый год» в диалоге повтора — дата правила, а не поля дня`() {
        val day = LocalDate.of(2026, 12, 14).toEpochDay()
        var picked: RepeatRule? = null
        show { RepeatDialog(RepeatRule.Yearly(3, 8), day, onPick = { picked = it }, onDismiss = {}) }

        fun label(month: Int, day: Int) = "Каждый год, " + RepeatRule.describe(RepeatRule.Yearly(month, day)).removePrefix("ежегодно ")
        compose.onNodeWithText(label(3, 8)).assertExists()
        // «Готово» без намерения что-то менять не переписывает правило датой из поля дня (14 декабря).
        compose.onNodeWithText("Готово").performClick()
        compose.waitForIdle()
        assertEquals(RepeatRule.Yearly(3, 8), picked)
        assertFalse("$picked", picked == RepeatRule.Yearly(12, 14))
    }

    @Test fun tagsLoadOnlyWhileTypingHash() {
        var requests = 0
        show { QuickAddField(today, {}, rankedTags = { requests++; listOf("дом") }) }
        compose.onNode(hasSetTextAction()).performTextReplacement("Письмо")
        compose.waitForIdle()
        assertEquals(0, requests)
        compose.onNode(hasSetTextAction()).performTextReplacement("Письмо #до")
        compose.onNodeWithText("#дом").assertExists()
        assertTrue(requests > 0)
    }

    @Test
    fun enterUsesLatestTextBeforeNextFrame() {
        val added = mutableListOf<QuickDraft>()
        show { QuickAddField(today, onAdd = { added += it }, initialText = "Scroll") }
        val field = compose.onNode(hasSetTextAction()).fetchSemanticsNode().config
        compose.runOnIdle {
            field[SemanticsActions.SetText].action!!(AnnotatedString("Scrollrow24"))
            field[SemanticsActions.OnImeAction].action!!()
        }
        assertEquals("Scrollrow24", added.single().title)
    }
}
