package com.sonnik.pin.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sonnik.pin.MainActivity
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import kotlinx.coroutines.flow.first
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

    /** Язык выбирается до запуска окна — как на телефоне, где его выбрали в прошлый раз; окно сразу рисуется по-английски. */
    private val english = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                InstrumentationRegistry.getInstrumentation().targetContext
                    .getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("language", "EN").commit()
                try {
                    base.evaluate()
                } finally {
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
    fun `на каждой вкладке и в настройках — ни одной русской надписи, кроме данных`() {
        assumeTrue(onDemand)
        val compose = requireNotNull(screen)
        val app = compose.activity.application as com.sonnik.pin.PinApp

        // Приложение рисует вкладки, когда данные загружены; на медленной машине это дольше, чем занимает запуск правила.
        compose.waitUntil(20_000) { compose.onAllNodes(tab).fetchSemanticsNodes().isNotEmpty() }

        // Что не переводится: названия записей, имена, списки и теги пользователя.
        val data = runBlocking {
            val repo = app.repository
            (repo.allEntries.first().map { it.title } + repo.people.first().mapNotNull { it.name } + repo.lists.first().map { it.name })
                .filter { it.isNotBlank() }
        }
        val problems = ArrayList<String>()
        fun check(where: String) {
            compose.waitForIdle()
            compose.onAllNodes(spoken, useUnmergedTree = true).fetchSemanticsNodes().forEach { node ->
                val texts = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                texts.filter { t -> t.any { it in CYRILLIC } && data.none { t.contains(it) } }.forEach { problems += "$where: «$it»" }
            }
        }

        val tabs = compose.onAllNodes(tab).fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
        assertTrue("вкладки нижней панели", tabs.isNotEmpty())
        for (title in tabs) {
            compose.onAllNodes(hasText(title) and tab)[0].performClick()
            check("вкладка $title")
        }

        compose.onNodeWithContentDescription("Settings").performClick()
        repeat(10) {
            check("настройки")
            compose.onRoot().performTouchInput { swipeUp() }
        }

        assertTrue("русские надписи в английском интерфейсе:\n" + problems.distinct().joinToString("\n"), problems.isEmpty())
    }

    private companion object {
        val CYRILLIC = '\u0400'..'\u04FF'
    }
}
