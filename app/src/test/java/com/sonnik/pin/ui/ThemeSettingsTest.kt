package com.sonnik.pin.ui

import com.sonnik.pin.engine.PinStyle
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.notify.Notifier
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Язык при старте процесса и при смене языка телефона. `PinApp` применяет сохранённый выбор первым делом: окна,
 * уведомления и виджеты нового процесса пишут на нём с первой строки. При выборе «как в системе» язык разбирается
 * заново, когда язык телефона сменили при работающем процессе.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru")
class ThemeSettingsTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val app: PinApp get() = context.applicationContext as PinApp
    private val prefs get() = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    @Test
    fun `стиль сохраняется отдельно от палитры и чёрного фона`() {
        val settings = ThemeSettings(context)
        val before = settings.style.value
        val palette = settings.palette.value
        val black = settings.pureBlack.value
        try {
            for (style in PinStyle.entries) {
                settings.setStyle(style)
                val restored = ThemeSettings(context)
                assertEquals(style, restored.style.value)
                assertEquals(palette, restored.palette.value)
                assertEquals(black, restored.pureBlack.value)
            }
        } finally {
            settings.setStyle(before)
        }
    }

    @Test
    fun `новые палитры восстанавливаются по имени и сохраняют стиль`() {
        val settings = ThemeSettings(context)
        val before = settings.palette.value
        try {
            for (palette in ThemePalette.available) {
                settings.setPalette(palette)
                val restored = ThemeSettings(context)
                assertEquals(palette, restored.palette.value)
                assertEquals(settings.style.value, restored.style.value)
            }
        } finally {
            settings.setPalette(before)
        }
    }

    @Test
    fun `настройки до появления стилей и неизвестное имя не ломают запуск`() {
        val saved = prefs.getString("pin_style", null)
        val old = prefs.all["soft_depth"] as? Boolean
        try {
            prefs.edit().remove("pin_style").remove("soft_depth").commit()
            assertEquals(PinStyle.ENAMEL, ThemeSettings(context).style.value)
            prefs.edit().putBoolean("soft_depth", true).commit()
            assertEquals(PinStyle.ENAMEL, ThemeSettings(context).style.value)
            prefs.edit().putBoolean("soft_depth", false).commit()
            assertEquals(PinStyle.CLASSIC, ThemeSettings(context).style.value)
            prefs.edit().putString("pin_style", "future").commit()
            assertEquals(PinStyle.CLASSIC, ThemeSettings(context).style.value)
            ThemeSettings(context).setStyle(PinStyle.NORTH)
            assertEquals(PinStyle.NORTH, ThemeSettings(context).style.value)
        } finally {
            prefs.edit().putString("pin_style", saved).apply {
                if (old == null) remove("soft_depth") else putBoolean("soft_depth", old)
            }.commit()
        }
    }

    private var saved: String? = null
    private lateinit var locale: Locale

    @Before
    fun remember() {
        saved = prefs.getString("language", null)
        locale = Locale.getDefault()
    }

    @After
    fun restore() {
        prefs.edit().apply { if (saved == null) remove("language") else putString("language", saved) }.commit()
        Locale.setDefault(locale)
        Strings.setLang(Lang.RU)
    }

    @Test
    fun `язык, выбранный в прошлый раз, — язык процесса с первой строки`() {
        prefs.edit().putString("language", "EN").commit()
        val settings = ThemeSettings(context)
        assertEquals(Lang.EN, settings.language.value)
        settings.applyLanguage()
        assertEquals(Lang.EN, Strings.lang)
        assertEquals("en", Strings.locale().language)
    }

    @Test
    fun `кто ставит впервые — как в системе, кто обновился с версии без выбора — русский, как был интерфейс`() {
        fun installed(first: Long, last: Long) {
            shadowOf(context.packageManager).installPackage(PackageInfo().apply {
                packageName = context.packageName
                firstInstallTime = first
                lastUpdateTime = last
            })
        }
        prefs.edit().remove("language").commit()
        installed(1_000L, 1_000L)
        assertEquals(Lang.SYSTEM, ThemeSettings(context).language.value)

        prefs.edit().remove("language").commit()
        installed(1_000L, 2_000L)
        assertEquals(Lang.RU, ThemeSettings(context).language.value)
        assertEquals("выбор записан: при следующем старте его выводят заново", "RU", prefs.getString("language", null))
    }

    @Test
    fun `«как в системе» следует за языком телефона и при смене языка при работающем процессе, выбранный — нет`() {
        app.themeSettings.setLanguage(Lang.SYSTEM)
        assertEquals(Lang.RU, Strings.lang)

        // Система меняет языки процесса раньше, чем извещает приложение.
        Locale.setDefault(Locale.ENGLISH)
        app.onConfigurationChanged(Configuration())
        assertEquals(Lang.EN, Strings.lang)

        Locale.setDefault(Locale.forLanguageTag("ru"))
        app.onConfigurationChanged(Configuration())
        assertEquals(Lang.RU, Strings.lang)

        app.themeSettings.setLanguage(Lang.EN)
        app.onConfigurationChanged(Configuration())
        assertEquals(Lang.EN, Strings.lang)
    }

    @Test
    fun `названия каналов уведомлений — на новом языке сразу, а не после перезапуска`() {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun morning() = manager.getNotificationChannel(Notifier.CHANNEL_MORNING).name.toString()
        fun foreign(text: String) = text.any { it in '\u0400'..'\u04FF' }

        assertEquals("Утренняя сводка", morning())
        // Пересоздание каналов идёт в фоновой корутине приложения — ждём, не крутя главный поток.
        app.themeSettings.setLanguage(Lang.EN)
        var english = morning()
        val until = System.currentTimeMillis() + 10_000
        while (english == "Утренняя сводка" && System.currentTimeMillis() < until) {
            Thread.sleep(20)
            english = morning()
        }
        assertTrue(
            "канал после смены языка: $english (язык строк ${Strings.lang}, выбрано ${app.themeSettings.language.value})",
            english != "Утренняя сводка" && !foreign(english),
        )

        // Тот же путь — при выборе «как в системе» и смене языка телефона при работающем процессе.
        app.themeSettings.setLanguage(Lang.SYSTEM)
        Locale.setDefault(Locale.ENGLISH)
        app.onConfigurationChanged(Configuration())
        assertTrue("канал после смены языка телефона: ${morning()}", !foreign(morning()))
    }
}
