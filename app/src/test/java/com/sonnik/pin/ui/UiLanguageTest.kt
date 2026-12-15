package com.sonnik.pin.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.window.Dialog
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.Lang
import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * Язык системных компонентов Material ([UiLanguage]): месяцы, дни недели и служебные подписи `DatePicker` — по языку
 * интерфейса, а не системы. Телефон русский (qualifiers=ru), интерфейс — английский: без подмены календарь оставался бы
 * русским. Окно Compose-диалога даёт содержимому локаль системы — поэтому внутри диалога [UiLanguage] вызывают ещё раз.
 * Контекст под подменой остаётся контекстом окна приложения.
 *
 * В окнах диалогов здесь нет полей ввода: `AlertDialog` с `OutlinedTextField` в Robolectric не останавливается.
 * Служебные подписи Material сверяем по несведённому дереву семантики: у Material буква дня недели — текст,
 * а само название дня и подписи кнопок — описания (`hasText` описания не смотрит). Русский месяц не сверяем:
 * перед «г.» Material ставит узкий неразрывный пробел.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class UiLanguageTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val settings get() = (compose.activity.application as PinApp).themeSettings

    /** Что увидел [Probe] в данном месте: метка → (конфигурация, язык ресурсов контекста). */
    private val seen = LinkedHashMap<String, Pair<Configuration, String>>()

    private lateinit var initial: Lang
    private var shown = 0

    @Before
    fun rememberLanguage() {
        initial = settings.language.value
    }

    @After
    fun restoreLanguage() {
        language(initial)
    }

    private fun language(value: Lang) {
        compose.runOnUiThread { settings.setLanguage(value) }
        compose.waitForIdle()
    }

    private fun show(content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { key(shown++) { content() } } }
        }
        compose.waitForIdle()
    }

    /** Запоминает, что здесь видят [LocalConfiguration] и [LocalContext]. */
    @Composable
    private fun Probe(tag: String) {
        val configuration = LocalConfiguration.current
        val context = LocalContext.current
        remember(configuration, context) {
            seen[tag] = configuration to context.resources.configuration.locales[0].language
            true
        }
        Text(tag)
    }

    private fun locales(tag: String): Pair<String, String> {
        val (configuration, resources) = seen.getValue(tag)
        return configuration.locales[0].language to resources
    }

    /** Сколько узлов несут в точности такой текст. */
    private fun texts(text: String): Int = compose.onAllNodesWithText(text, useUnmergedTree = true).fetchSemanticsNodes().size

    /** Сколько узлов несут в точности такое описание. */
    private fun descriptions(text: String): Int =
        compose.onAllNodesWithContentDescription(text, useUnmergedTree = true).fetchSemanticsNodes().size

    /** Показывает `DatePickerDialog` с календарём; `wrapped` — оборачивать ли содержимое в [UiLanguage]. */
    @OptIn(ExperimentalMaterial3Api::class)
    private fun showDateDialog(wrapped: Boolean) {
        show {
            DatePickerDialog(
                onDismissRequest = {},
                confirmButton = { TextButton(onClick = {}) { Text("OK") } },
            ) { if (wrapped) UiLanguage { Picker() } else Picker() }
        }
    }

    /** Подписи календаря Material по-английски — и ни одной русской. */
    private fun assertEnglishCalendar(where: String) {
        assertTrue("$where — подпись «Select date»", texts("Select date") > 0)
        assertTrue("$where — месяц «December 2026»", texts("December 2026") > 0)
        assertTrue("$where — день недели «Monday»", descriptions("Monday") > 0)
        assertTrue("$where — кнопка «Change to previous month»", descriptions("Change to previous month") > 0)
        assertEquals("$where — русских подписей нет", 0, texts("Выберите дату"))
        assertEquals("$where — русских названий дней нет", 0, descriptions("понедельник"))
        assertEquals("$where — русских кнопок нет", 0, descriptions("Перейти к предыдущему месяцу"))
    }

    /** Подписи календаря Material по-русски — и ни одной английской. */
    private fun assertRussianCalendar(where: String) {
        assertTrue("$where — подпись «Выберите дату»", texts("Выберите дату") > 0)
        assertTrue("$where — день недели «понедельник»", descriptions("понедельник") > 0)
        assertTrue("$where — кнопка «Перейти к предыдущему месяцу»", descriptions("Перейти к предыдущему месяцу") > 0)
        assertEquals("$where — английских подписей нет", 0, texts("Select date"))
        assertEquals("$where — английских названий дней нет", 0, descriptions("Monday"))
        assertEquals("$where — английских кнопок нет", 0, descriptions("Change to previous month"))
    }

    @Test
    fun `по-русски календарь в диалоге — русский, с подменой и без`() {
        showDateDialog(wrapped = false)
        assertRussianCalendar("в диалоге без UiLanguage")
        showDateDialog(wrapped = true)
        assertRussianCalendar("в диалоге под UiLanguage")
    }

    @Test
    fun `по-английски календарь под UiLanguage — английский, в корне и в диалоге`() {
        language(Lang.EN)
        // Корень: PinTheme уже даёт локаль интерфейса.
        show { Picker() }
        assertEnglishCalendar("в корне")

        // Окно диалога даёт содержимому локаль системы — подмена из корня туда не доходит.
        showDateDialog(wrapped = false)
        assertRussianCalendar("в диалоге без UiLanguage")

        showDateDialog(wrapped = true)
        assertEnglishCalendar("в диалоге под UiLanguage")
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun `в окне диалога — локаль системы, под UiLanguage — интерфейса, то же вокруг TimePicker`() {
        language(Lang.EN)
        show {
            Dialog(onDismissRequest = {}) {
                Probe("dialog")
                UiLanguage {
                    Probe("wrapped")
                    TimePicker(state = rememberTimePickerState(initialHour = 9, initialMinute = 0, is24Hour = false))
                }
            }
        }
        assertEquals("ru" to "ru", locales("dialog"))
        assertEquals("en" to "en", locales("wrapped"))
        // Часы в 12-часовом виде показывают «AM» и «PM» — значит, TimePicker составился под подменой.
        assertTrue("AM", texts("AM") > 0)
        assertTrue("PM", texts("PM") > 0)
    }

    @Test
    fun `контекст под подменой — по-прежнему окно приложения`() {
        language(Lang.EN)
        var window: Activity? = null
        var application: Any? = null
        var libraryText = ""
        var systemText = ""
        var ownString = ""
        show {
            val context = LocalContext.current
            val appName = stringResource(com.sonnik.pin.R.string.app_name)
            remember(context) {
                // Так ищет окно вход в Google Диск (SettingsScreen.findActivity): по цепочке обёрток до Activity.
                var c: Context = context
                while (c !is Activity && c is ContextWrapper) c = c.baseContext
                window = c as? Activity
                application = context.applicationContext
                // Служебная подпись самой библиотеки Material — из ресурсов контекста, а не из системных.
                libraryText = context.resources.getString(LIBRARY_HEADLINE)
                systemText = compose.activity.resources.getString(LIBRARY_HEADLINE)
                ownString = appName
                true
            }
            Probe("root")
        }
        assertSame(compose.activity, window)
        assertSame(compose.activity.application, application)
        assertEquals("Selected date", libraryText)
        assertNotEquals("у самих ресурсов окна язык системы", libraryText, systemText)
        assertEquals("Pin", ownString)
        assertEquals("en" to "en", locales("root"))
    }

    @Test
    fun `от контекста под подменой открывается экран настроек и показывается тост`() {
        language(Lang.EN)
        show {
            val context = LocalContext.current
            remember(context) {
                // Как в настройках приложения: экран сведений о приложении — от контекста без флага новой задачи.
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                Toast.makeText(context, "тост", Toast.LENGTH_SHORT).show()
                true
            }
            Text("x")
        }
        val started = shadowOf(compose.activity).nextStartedActivity
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, started?.action)
        assertEquals("package:" + compose.activity.packageName, started?.data.toString())
        assertEquals("тост", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `меняется только локаль, остальная конфигурация — как у системы`() {
        language(Lang.EN)
        show { Probe("root") }
        val system = compose.activity.resources.configuration
        val (ours, _) = seen.getValue("root")
        assertNotEquals("en", system.locales[0].language)
        assertEquals("en", ours.locales[0].language)
        assertEquals(system.screenWidthDp, ours.screenWidthDp)
        assertEquals(system.screenHeightDp, ours.screenHeightDp)
        assertEquals(system.fontScale, ours.fontScale, 0f)
        assertEquals(system.orientation, ours.orientation)
        assertEquals(system.densityDpi, ours.densityDpi)
    }

    @Test
    fun `смена языка пересоздаёт содержимое с новой локалью`() {
        show { Probe("root") }
        assertEquals("ru" to "ru", locales("root"))
        language(Lang.EN)
        assertEquals("en" to "en", locales("root"))
        language(Lang.SYSTEM)
        assertEquals("ru" to "ru", locales("root"))
    }

    private companion object {
        /** Подпись над календарём в Material («Selected date» / «Выбранная дата»). */
        val LIBRARY_HEADLINE = androidx.compose.material3.R.string.m3c_date_picker_headline
    }
}

/** Календарь Material на декабрь 2026, без переключателя режима ввода (как в быстром добавлении и разборе перенесённых). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Picker() {
    val state = rememberDatePickerState(initialSelectedDateMillis = LocalDate.of(2026, 12, 15).toEpochDay() * 86_400_000L)
    DatePicker(state = state, showModeToggle = false)
}
