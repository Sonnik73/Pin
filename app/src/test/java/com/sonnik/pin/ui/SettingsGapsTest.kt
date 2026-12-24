package com.sonnik.pin.ui

import androidx.compose.ui.test.onNodeWithContentDescription
import com.sonnik.pin.engine.PinStyle
import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performTextInput
import com.sonnik.pin.engine.FeedbackInfo
import com.sonnik.pin.engine.FeedbackKind
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.ecosystem.PinProvider
import com.sonnik.pin.engine.ChangelogEntry
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.widget.WidgetLook
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Настройки: при выключенной функции «Google Диск по сети» оставшееся подключение всё равно можно закрыть; после отказа
 * в календаре есть путь в настройки приложения; пустой журнал выпусков объясняет себя и не падает на повторе версии.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class SettingsGapsTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val app: PinApp = ApplicationProvider.getApplicationContext()

    @Before
    fun noPhoneCalendar() {
        shadowOf(app).denyPermissions(Manifest.permission.READ_CALENDAR)
    }

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { content() } }
        }
        compose.waitForIdle()
    }

    private fun settings(syncEnabled: Boolean = false, onDriveDisconnect: () -> Unit = {}) = @Composable {
        SettingsScreen(
            SettingsEntity(syncEnabled = syncEnabled),
            onDayBoundary = {}, onChange = {}, onHolidays = {}, onExport = {}, onImport = {}, onDriveConnected = {},
            onDriveDisconnect = onDriveDisconnect, onSyncNow = {}, onMessage = {}, onChangelog = {}, onClose = {},
        )
    }

    @Test
    fun calendarArtworkHasItsOwnSwitchAndTransparency() {
        val planner = app.themeSettings.planner
        val enabled = planner["wallpaper"]
        val opacity = WidgetLook.opacity(app)
        show { settings()() }
        val toggle = compose.onNodeWithText("Рисунок на виджете календаря")
        val slider = compose.onNodeWithContentDescription("Прозрачность рисунка")
        slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(72f) }
        compose.onNodeWithText("72%").performScrollTo().assertIsDisplayed()
        assertEquals(72, WidgetLook.calendarArtworkTransparency(app))
        toggle.performScrollTo().performClick()
        slider.assertDoesNotExist()
        assertEquals(false, WidgetLook.calendarArtworkEnabled(app))
        toggle.performScrollTo().performClick()
        compose.onNodeWithText("72%").performScrollTo().assertIsDisplayed()
        assertEquals(true, WidgetLook.calendarArtworkEnabled(app))
        assertEquals(enabled, planner["wallpaper"])
        assertEquals(opacity, WidgetLook.opacity(app))
    }

    @Test
    fun wallpaperChangesAreSavedAndSharedByTheTwoAppearanceTabs() {
        val settings = app.themeSettings
        val style = settings.style.value
        val key = "wallpaper.${style.name}"
        val original = settings.planner[key]
        val enabled = settings.planner["wallpaper"]
        try {
            show { settings()() }
            openAppearance()
            val slider = compose.onNodeWithContentDescription("Интенсивность фона")
            slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(37f) }
            compose.onNodeWithText("37%").assertIsDisplayed()
            assertEquals(37, ThemeSettings(app).planner.wallpaperLevel(style))
            compose.onNodeWithText("Цветовые схемы").performClick()
            val toggle = compose.onNodeWithText("Фоновый рисунок")
            toggle.performScrollTo().performClick()
            slider.assertDoesNotExist()
            assertEquals(false, ThemeSettings(app).planner.wallpaperEnabled)
            toggle.performScrollTo().performClick()
            compose.onNodeWithText("37%").performScrollTo().assertIsDisplayed()
            assertEquals(true, ThemeSettings(app).planner.wallpaperEnabled)
            slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(0f) }
            compose.waitForIdle()
            assertEquals(0, ThemeSettings(app).planner.wallpaperLevel(style))
        } finally {
            settings.planner[key] = original
            settings.planner["wallpaper"] = enabled
        }
    }

    @Test
    fun courtyardFamiliesRequireSeparateConsentAfterReopening() {
        show { settings()() }
        val courtyard = compose.onNodeWithText("Внутренний двор Крепости")
        val families = compose.onNodeWithText("Семьи в Крепости")
        fun checkFamilies(expected: Boolean) {
            compose.waitForIdle()
            assertEquals(expected, PinProvider.familiesEnabled(app))
        }
        families.performScrollTo().assertIsNotEnabled()
        courtyard.performScrollTo().performClick()
        checkFamilies(false)
        families.performScrollTo().performClick()
        checkFamilies(true)
        courtyard.performScrollTo().performClick()
        families.performScrollTo().assertIsNotEnabled()
        courtyard.performScrollTo().performClick()
        checkFamilies(false)
        families.performScrollTo().performClick()
        checkFamilies(true)
        families.performClick()
        checkFamilies(false)
    }

    @Test
    fun telegramButtonsOpenTheChannelAndSupportGroup() {
        show { settings()() }
        for ((label, url) in listOf(
            "Новости Pin в Telegram" to "https://t.me/PinPlannerApp",
            "Чат поддержки Pin в Telegram" to "https://t.me/PinPlannerChat",
        )) {
            compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().performClick()
            compose.waitForIdle()
            val opened = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, opened?.action)
            assertEquals(url, opened?.dataString)
        }
    }

    @Test
    fun feedbackUsesOnlyExplicitlySelectedDetails() {
        val links = mutableListOf<String>()
        val info = FeedbackInfo("1.24 (128)", "Android 15", "Crystal", true, PinStyle.SOFT, 105)
        // Robolectric не завершает отрисовку Dialog с OutlinedTextField (см. CommentsTest).
        show { FeedbackForm(FeedbackKind.BUG, info.preview(), { links.add(it) }, { "" }, {}) }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        compose.onNodeWithText("Открыть GitHub Issues").assertIsNotEnabled()
        compose.onNodeWithText("Что произошло?").performTextInput("A & B")
        tap("Открыть GitHub Issues")
        assertEquals(true, links.single().endsWith("&body=A%20%26%20B"))
        tap("Добавить техническую информацию")
        tap("Открыть письмо")
        assertEquals(true, links.last().startsWith("mailto:"))
        assertEquals(true, links.last().contains("Android%2015"))
        assertEquals(2, links.size)
    }

    @Test
    fun privateFeedbackHasNoPublicAction() {
        show { FeedbackForm(FeedbackKind.MESSAGE, "Android", { false }, { "" }, {}) }
        compose.onAllNodesWithText("Открыть GitHub Issues").assertCountEquals(0)
        compose.onNodeWithText("Открыть письмо").assertIsNotEnabled()
    }

    private fun openAppearance() {
        compose.onNodeWithText("Оформление").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Темы").assertIsSelected()
    }

    private fun backToSettings() {
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Настройки").assertIsDisplayed()
    }

    @Test
    fun themesAndColorSchemesAreSeparateAndKeepEachOthersSelection() {
        val settings = app.themeSettings
        val style = settings.style.value
        val palette = settings.palette.value
        try {
            show { settings()() }
            compose.onNodeWithText("Язык").assertIsDisplayed()
            compose.onNodeWithText("Масштаб интерфейса").assertDoesNotExist()
            openAppearance()
            compose.onNodeWithText("Север").performClick()
            compose.onNodeWithText("Кристалл").assertDoesNotExist()
            compose.onNodeWithText("Цветовые схемы").performClick().assertIsSelected()
            compose.onNodeWithText("Север").assertDoesNotExist()
            compose.onNodeWithText("Кристалл").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("Темы").performClick()
            compose.onNodeWithText("Север").assertIsSelected()
            compose.onNodeWithText("Блокнот").performClick().assertIsSelected()
            compose.onNodeWithText("Цветовые схемы").performClick()
            compose.onNodeWithText("Кристалл").assertIsSelected()
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("Настройки").assertIsDisplayed()
            compose.onNodeWithText("Блокнот · Кристалл", substring = true).assertIsDisplayed()
            openAppearance()
            compose.onNodeWithText("Блокнот").assertIsSelected()
            backToSettings()
            val restored = ThemeSettings(app)
            assertEquals(PinStyle.NOTEBOOK, restored.style.value)
            assertEquals(ThemePalette.CRYSTAL, restored.palette.value)
        } finally {
            settings.setStyle(style)
            settings.setPalette(palette)
        }
    }

    @Test
    fun hackerAndNewPalettesAreIndependent() {
        val settings = app.themeSettings
        val style = settings.style.value
        val palette = settings.palette.value
        try {
            settings.setPalette(ThemePalette.FOREST)
            show { settings()() }
            openAppearance()
            compose.onNodeWithText("Хакер").performScrollTo().performClick().assertIsSelected()
            compose.onNodeWithText("Цветовые схемы").performClick()
            compose.onNodeWithText("Лес").assertIsSelected()
            for (p in listOf(ThemePalette.PHANTOM, ThemePalette.OVERDRIVE)) {
                compose.onNodeWithText(p.title).performScrollTo().performClick().assertIsSelected()
                compose.waitForIdle()
                val restored = ThemeSettings(app)
                assertEquals(PinStyle.HACKER, restored.style.value)
                assertEquals(p, restored.palette.value)
            }
            compose.onNodeWithText("Темы").performClick()
            compose.onNodeWithText("Эмаль").performScrollTo().performClick()
            backToSettings()
            compose.onNodeWithText("Эмаль · Форсаж", substring = true).assertIsDisplayed()
        } finally {
            settings.setStyle(style)
            settings.setPalette(palette)
        }
    }

    @Test
    fun scaleChangesLayoutAndSurvivesReopeningSettings() {
        val before = app.themeSettings.uiScale.value
        try {
            app.themeSettings.setUiScale(100)
            show { settings()() }
            openAppearance()
            val label = compose.onNodeWithText("Масштаб интерфейса")
            val normal = label.performScrollTo().fetchSemanticsNode().size.width
            val feedback = compose.onNodeWithText("Сообщить об ошибке")
            val caption = compose.onNodeWithText("Сообщить об ошибке", useUnmergedTree = true)
            val heading = compose.onNodeWithText("Обратная связь и поддержка")
            for (scale in listOf(90, 95, 105, 110, 100)) {
                val chip = compose.onNodeWithText("$scale%")
                chip.performScrollTo().performClick()
                compose.waitForIdle()
                chip.assertIsSelected()
                assertEquals(scale, ThemeSettings(app).uiScale.value)
                val width = label.performScrollTo().fetchSemanticsNode().size.width
                assertEquals(normal * scale / 100f, width.toFloat(), 4f)
                backToSettings()
                // Однострочная кнопка занимает 48 dp в масштабе Pin, подпись выровнена по заголовку.
                val row = feedback.performScrollTo().assertHasClickAction().fetchSemanticsNode()
                assertEquals(48f * compose.density.density * scale / 100f, row.size.height.toFloat(), 1f)
                assertEquals(heading.fetchSemanticsNode().positionInRoot.x, caption.fetchSemanticsNode().positionInRoot.x, 1f)
                openAppearance()
                chip.assertIsSelected()
            }
        } finally {
            app.themeSettings.setUiScale(before)
        }
    }

    @Test
    fun `Диск выключен в «Функциях», а подключение осталось — его можно отключить`() {
        var disconnected = 0
        show { CompositionLocalProvider(LocalDisabledFeatures provides setOf(Feature.DRIVE_NETWORK)) { settings(syncEnabled = true, onDriveDisconnect = { disconnected++ })() } }
        // Раньше раздел скрывался целиком — вместе с «Отключить»: закрыть подключение из интерфейса было нельзя.
        compose.onAllNodesWithText("Подключить Google Диск").assertCountEquals(0)
        if (com.sonnik.pin.BuildConfig.FDROID) {
            compose.onAllNodesWithText("Отключить Google Диск").assertCountEquals(0)
            compose.onAllNodesWithText("Проверить сейчас").assertCountEquals(0)
            compose.onNodeWithText("Создать Pin.zip").performScrollTo().assertIsDisplayed()
            return
        }
        compose.onNodeWithText("Отключить Google Диск").performScrollTo().assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(1, disconnected)
    }

    @Test
    fun `стиль меняется сразу и доступен после открытия настроек`() {
        val before = app.themeSettings.style.value
        try {
            show { settings()() }
            openAppearance()
            for (style in PinStyle.entries) {
                val title = style.title
                compose.onNodeWithText(title).performScrollTo().performClick()
                compose.waitForIdle()
                compose.onNodeWithText(title).assertIsSelected()
                assertEquals(style, ThemeSettings(app).style.value)
            }
        } finally {
            app.themeSettings.setStyle(before)
        }
    }

    @Test
    fun `после отказа в календаре — ссылка в настройки приложения`() {
        show { settings()() }
        compose.onNodeWithText("Календарь телефона").performScrollTo().performClick()
        compose.waitForIdle()
        val row = compose.onNodeWithText("Доступ к календарю запрещён")
        row.performScrollTo().assertIsDisplayed()
        row.performClick()
        compose.waitForIdle()
        val opened = shadowOf(app).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, opened?.action)
        assertEquals("package:com.sonnik.pin", opened?.data.toString())
    }

    @Test
    fun `пустой журнал выпусков объясняет себя`() {
        show { ChangelogScreen(onClose = {}, loaded = emptyList()) }
        compose.onNodeWithText("История версий недоступна", substring = true).assertIsDisplayed()
        compose.onAllNodesWithText("Версия", substring = true).assertCountEquals(0)
    }

    @Test
    fun `повтор версии в журнале не роняет список`() {
        // Ключом была версия: вторая «1.0» падала на дубликате ключа.
        show { ChangelogScreen(onClose = {}, loaded = listOf(ChangelogEntry("1.0", listOf("Первое")), ChangelogEntry("1.0", listOf("Второе")))) }
        compose.onAllNodesWithText("Версия 1.0").assertCountEquals(2)
        compose.onNodeWithText("Второе").assertIsDisplayed()
    }

    @Test
    fun `имя файла документов недоступно — запасное имя, без исключения`() {
        // Так бывает у облачного провайдера: запрос ничего не вернул. Вызов блокирующий — его зовут только с IO.
        assertEquals("Pin.zip", documentName(app, "content://no.such.provider/document/x"))
        assertEquals("Pin.zip", documentName(app, "file:///нет-такого.zip"))
    }
}
