package com.sonnik.pin.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sonnik.pin.MainActivity
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.annotation.Config

/**
 * Английский интерфейс на настоящем приложении: на каждой вкладке и в настройках ни одной русской надписи, кроме данных —
 * названий задач, имён, праздников и списков (данные не переводятся). Это конец перевода: `LocalizationTest` видит литералы
 * в исходниках, а здесь — то, что реально оказалось на экране, в том числе строки, собранные из ядра и системных компонентов.
 *
 * Тест по требованию, в общий прогон не входит — экранные тесты Robolectric с настоящим приложением мешают друг другу в одном JVM:
 * `PIN_UI=1 ./gradlew testReleaseUnitTest --tests "com.sonnik.pin.ui.EnglishUiTest"`.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class EnglishUiTest {
    private val onDemand = System.getenv("PIN_UI") == "1"
    private val screen: AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>? =
        if (onDemand) createAndroidComposeRule<MainActivity>() else null

    /**
     * Язык — английский, до запуска окна. Задаётся настройками приложения, а не только файлом настроек: Robolectric, как
     * и телефон, создаёт приложение раньше правил теста, и `PinApp` успевает прочитать прежнее значение. Старт процесса
     * со сохранённым языком проверяет `ThemeSettingsTest`.
     */
    private val english = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                val settings = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as PinApp).themeSettings
                val before = settings.language.value
                settings.setLanguage(Lang.EN)
                try {
                    base.evaluate()
                } finally {
                    settings.setLanguage(before)
                    Strings.setLang(Lang.RU)
                }
            }
        }
    }

    @get:Rule
    val rule: TestRule = if (screen == null) TestRule { base, _ -> base } else RuleChain.outerRule(english).around(screen)

    /** Пункт нижней панели — единственный выбираемый текст на главном экране. */
    private val tab = SemanticsMatcher("вкладка") { it.config.contains(SemanticsProperties.Selected) }
    private val spoken = SemanticsMatcher("текст или описание") {
        it.config.contains(SemanticsProperties.Text) || it.config.contains(SemanticsProperties.ContentDescription)
    }

    @Test
    fun compareTaskVersionsDeferThenChooseFromToday() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val repo = (compose.activity.application as PinApp).repository
        val id = runBlocking {
            val day = repo.logicalDay().today()
            val task = repo.create(TaskDraft("Original", day = day))
            val base = repo.get(task)!!
            repo.update(task, TaskDraft("Phone revision", day = day))
            val pc = TaskMerge.edited(base, base.copy(title = "PC revision", body = "Also keep", updatedAt = repo.now() + 5000), "w-test")
            val text = MdFiles.entryToDoc(pc, emptyMap(), java.time.ZoneOffset.UTC).render()
            repo.importFiles(listOf("tasks/task.md" to text))
            task
        }
        val compare = hasText("Compare task versions (1)")
        compose.waitUntil(20_000) { compose.onAllNodes(compare).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(compare).performClick()
        compose.onNode(hasText("Save") and hasClickAction()).assertIsNotEnabled()
        compose.onNode(hasText("Later")).performClick()
        compose.onNode(compare).performClick()
        compose.onNode(hasText("Phone revision") and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText("Save") and hasClickAction()).performClick()
        compose.waitUntil(20_000) { compose.onAllNodes(compare).fetchSemanticsNodes().isEmpty() }
        val chosen = runBlocking { repo.get(id)!! }
        assertTrue(chosen.title == "Phone revision" && chosen.body == "Also keep")
        assertTrue(TaskMerge.conflicts(chosen).isEmpty())
    }

    @Test
    fun `на каждой вкладке и в настройках — ни одной русской надписи, кроме данных`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        // Вкладки могут появиться до записи встроенных праздников. Берём названия из того же
        // состояния, что показывает экран, когда в нём уже появились все праздники.
        val model = ViewModelProvider(compose.activity)[PinViewModel::class.java]
        compose.waitUntil(20_000) {
            compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() &&
                model.ui.value?.entries?.let { entries -> Holidays.RU.all { it.entryId in entries } } == true
        }

        // Что не переводится: названия записей, имена, списки и теги пользователя.
        val ui = requireNotNull(model.ui.value)
        val data = (ui.entries.values.map { it.title } + ui.people.mapNotNull { it.name } + ui.lists.map { it.name })
            .filter { it.isNotBlank() }
        val problems = ArrayList<String>()
        var checked = 0
        fun check(where: String) {
            compose.waitForIdle()
            compose.onAllNodes(spoken, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
                val texts = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                checked += texts.size
                texts.filter { t -> t.any { it in CYRILLIC } && data.none { t.contains(it) } }.forEach { problems += "$where: «$it»" }
            }
        }

        val tabs = compose.onAllNodes(tab).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        assertTrue("вкладки нижней панели", tabs.isNotEmpty())
        for (title in tabs) {
            compose.onAllNodes(hasText(title) and tab)[0].performClick()
            check("вкладка $title")
        }

        // Кнопка настроек ищется и по-английски, и по-русски: пока перевод не закончен, тест должен перечислить русские
        // надписи, а не свалиться на навигации.
        val settings = SemanticsMatcher("кнопка настроек") { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "Settings" || it == "Настройки" } == true
        }
        compose.onAllNodes(settings).onFirst().performClick()
        repeat(10) {
            check("настройки")
            compose.onRoot().performTouchInput { swipeUp() }
        }

        // Страховка от пустого прохождения: надписей на вкладках и в настройках — сотни.
        assertTrue("проверено надписей: $checked", checked >= 50)
        assertTrue("русские надписи в английском интерфейсе:\n" + problems.distinct().joinToString("\n"), problems.isEmpty())
    }

    private companion object {
        val CYRILLIC = '\u0400'..'\u04FF'
    }
}
