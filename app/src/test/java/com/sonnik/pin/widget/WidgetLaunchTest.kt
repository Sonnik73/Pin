package com.sonnik.pin.widget

import android.app.Application
import android.content.ComponentName
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.ui.LauncherIcon
import com.sonnik.pin.ui.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Виджеты и уведомления открывают приложение тем же компонентом, что и рабочий стол (включённый алиас значка), — иначе
 * поверх запущенного окна вставал второй экземпляр. Обычное Application, без PinApp — как [com.sonnik.pin.ui.LauncherIconTest].
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class WidgetLaunchTest {
    private val context: Application = ApplicationProvider.getApplicationContext()

    @Test
    fun `намерение открыть приложение идёт включённым алиасом`() {
        assertEquals(ComponentName(context, "com.sonnik.pin.LauncherPin"), LauncherIcon.launcherComponent(context))
        assertNull("без экрана — просто открыть", LauncherIcon.launchIntent(context).getStringExtra(com.sonnik.pin.EXTRA_SCREEN))
        LauncherIcon.apply(context, ThemePalette.CYBER)
        assertEquals(ComponentName(context, "com.sonnik.pin.LauncherCyber"), LauncherIcon.launchIntent(context).component)

        val day = java.time.LocalDate.of(2026, 12, 14).toEpochDay()
        val intent = LauncherIcon.launchIntent(context, "calendar:$day")
        assertEquals(ComponentName(context, "com.sonnik.pin.LauncherCyber"), intent.component)
        assertEquals("calendar:$day", intent.getStringExtra(com.sonnik.pin.EXTRA_SCREEN))
        assertEquals(android.content.Intent.ACTION_MAIN, intent.action)

        LauncherIcon.apply(context, ThemePalette.PIN)
    }
}

/** День и ночь по системе: виджеты перекрашиваются на каждую смену ночного бита, первый замер её не считает. */
class NightModeTrackerTest {
    private val light = Configuration.UI_MODE_NIGHT_NO
    private val dark = Configuration.UI_MODE_NIGHT_YES

    @Test
    fun `перерисовка — только когда ночь сменилась`() {
        var flips = 0
        val tracker = NightModeTracker { flips++ }
        // Старт процесса: только запомнили.
        assertEquals(false, tracker.update(light))
        assertEquals(false, tracker.update(light))
        // Закат: светлое → тёмное.
        assertEquals(true, tracker.update(dark))
        assertEquals(false, tracker.update(dark))
        // Рассвет.
        assertEquals(true, tracker.update(light))
        assertEquals(2, flips)
    }
}
