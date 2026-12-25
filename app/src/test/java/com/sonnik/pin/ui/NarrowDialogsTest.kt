package com.sonnik.pin.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.engine.ReleaseInfo
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Узкий экран (320 dp): список границы дня прокручивается — последний вариант доступен; кнопки окна обновления
 * переносятся по одной, и главная («Установить») читается целиком, в одну строку.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-xxhdpi")
class NarrowDialogsTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { content() } }
        }
        compose.waitForIdle()
    }

    @Test
    fun `граница дня — список прокручивается до последнего варианта`() {
        show { DayBoundaryDialog(current = 4 * 60, onPick = {}, onDismiss = {}) }
        // Раньше нижние варианты обрезались окном: прокрутки у списка не было.
        compose.onNodeWithText("06:00").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("00:00").assertExists()
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w640dp-h320dp-land-xhdpi")
    fun `действия окна обновления в альбомной ориентации видны при каждом состоянии загрузки`() {
        val release = ReleaseInfo("v1.35", "https://example.org", "https://example.org/test.apk", "Строка описания\n".repeat(12))
        val download = androidx.compose.runtime.mutableStateOf<UpdateDownloadState>(UpdateDownloadState.Idle)
        show { UpdateDialog(release, "1.34", download.value, {}, {}, {}, {}) }
        for ((state, label) in listOf(
            UpdateDownloadState.Idle to "Скачать",
            UpdateDownloadState.Downloading(200, 400) to "Скрыть",
            UpdateDownloadState.Failed("Нет связи") to "Повторить",
            UpdateDownloadState.Ready(400) to "Установить",
        )) {
            compose.runOnIdle { download.value = state }
            compose.onNodeWithText(label).assertIsDisplayed()
            compose.onNodeWithText("Пропустить").assertIsDisplayed()
            if (state !is UpdateDownloadState.Downloading) compose.onNodeWithText("Позже").assertIsDisplayed()
        }
    }

    @Test
    fun `окно обновления на узком экране — «Установить» в одну строку`() {
        val release = ReleaseInfo("v0.99", "https://example.com/p", null, "Что нового")
        show {
            UpdateDialog(release, "0.36", UpdateDownloadState.Ready(12_000_000), onDownload = {}, onInstall = {}, onSkip = {}, onLater = {})
        }
        val install = compose.onNodeWithText("Установить")
        install.assertIsDisplayed()
        compose.onNodeWithText("Пропустить").assertIsDisplayed()
        compose.onNodeWithText("Позже").assertIsDisplayed()
        // Три кнопки в строку не лезут: главной доставался остаток ширины, и подпись шла в две строки.
        val height = install.fetchSemanticsNode().boundsInRoot.height
        val limit = with(compose.density) { 48.dp.toPx() }
        assertTrue("высота кнопки $height px больше одной строки ($limit px)", height <= limit)
    }
}
