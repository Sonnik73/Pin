package com.sonnik.pin.ui

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.PinApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Ссылки в описании: слушатель свой, а не системный обработчик `LinkAnnotation.Url`. Адрес без схемы открывается как сайт,
 * `file://` остаётся текстом (раньше нажатие роняло окно), неудачное открытие — сообщением.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class MarkdownLinkTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val app: PinApp = ApplicationProvider.getApplicationContext()

    private fun show(handler: UriHandler? = null, content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    if (handler == null) content() else CompositionLocalProvider(LocalUriHandler provides handler) { content() }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Тап по слову [word] в абзаце — по центру его первой буквы. */
    private fun tapWord(word: String) {
        val node = compose.onNode(hasText(word, substring = true))
        val results = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        val layout = results.single()
        node.performTouchInput { click(layout.getBoundingBox(layout.layoutInput.text.text.indexOf(word)).center) }
        compose.waitForIdle()
    }

    @Test
    fun `какие адреса считаются ссылками`() {
        assertEquals("https://example.com/a?b=1", safeLinkUrl("https://example.com/a?b=1"))
        assertEquals("как набрано, только без пробелов по краям", "HTTP://example.com", safeLinkUrl(" HTTP://example.com "))
        assertEquals("mailto:a@b.ru", safeLinkUrl("mailto:a@b.ru"))
        assertEquals("tel:+79001234567", safeLinkUrl("tel:+79001234567"))
        assertEquals("адрес без схемы — сайт", "https://example.com/page", safeLinkUrl("example.com/page"))
        assertNull("файл с другого устройства", safeLinkUrl("file:///C:/docs/отчёт.pdf"))
        assertNull("скрипт", safeLinkUrl("javascript:alert(1)"))
        assertNull("путь Windows", safeLinkUrl("C:\\docs\\отчёт.pdf"))
        assertNull("адрес с портом без схемы нельзя отличить от неизвестной схемы", safeLinkUrl("localhost:8080"))
        assertNull("просто слово", safeLinkUrl("отчёт.pdf"))
        assertNull("пусто", safeLinkUrl("  "))
    }

    @Test
    fun `обычная ссылка открывается, адрес без схемы — как сайт`() {
        show { MarkdownView("См. [сайт](https://example.com/page)") }
        tapWord("сайт")
        // nextStartedActivity забирает намерение из очереди: читаем один раз.
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, opened?.action)
        assertEquals("https://example.com/page", opened?.data.toString())

        show { MarkdownView("См. [сайт](example.com/page)") }
        tapWord("сайт")
        assertEquals("https://example.com/page", shadowOf(app).nextStartedActivity?.data.toString())
    }

    @Test
    fun `ссылка file остаётся текстом и ничего не запускает`() {
        // Описание пришло из Windows-версии: нажатие раньше уходило в системный обработчик и роняло окно.
        show { MarkdownView("[файл](file:///C:/docs/отчёт.pdf)") }
        compose.onNode(hasText("файл", substring = false)).assertExists()
        tapWord("файл")
        assertNull("система ничего не запускала", shadowOf(app).nextStartedActivity)
    }

    @Test
    fun `неудачное открытие — сообщение, окно остаётся`() {
        val failing = object : UriHandler {
            override fun openUri(uri: String): Unit = throw android.content.ActivityNotFoundException("нет приложения")
        }
        show(handler = failing) { MarkdownView("[сайт](https://example.com)") }
        tapWord("сайт")
        assertEquals("Не удалось открыть ссылку", ShadowToast.getTextOfLatestToast())
        compose.onNode(hasText("сайт", substring = false)).assertExists()
    }
}
