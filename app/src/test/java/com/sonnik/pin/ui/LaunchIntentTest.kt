package com.sonnik.pin.ui

import android.content.Intent
import android.os.Bundle
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.EXTRA_SCREEN
import com.sonnik.pin.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Экран, заказанный при запуске (кнопка уведомления, виджет), открывается один раз за запуск, а не при каждом пересоздании
 * окна: Intent остаётся у окна, и без оговорки поворот или смена темы открывали бы этот экран заново и закрывали редактор.
 *
 * Тест по требованию (`PIN_UI=1`), как [PersonTasksTest]: запускает настоящее приложение, а такие тесты мешают друг другу
 * в одном JVM. Экранного правила здесь нет — окно создаётся по шагам, а заказ читается прямо из модели окна: после create()
 * Intent уже исполнен, а композиции, которая этот заказ снимает, ещё нет.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class LaunchIntentTest {
    private val onDemand = System.getenv("PIN_UI") == "1"

    @Before
    fun onlyOnDemand() {
        assumeTrue(onDemand)
    }

    private fun pending(activity: MainActivity): String? = ViewModelProvider(activity)[PinViewModel::class.java].pendingScreen.value

    /** Подождать условие, гоняя главную очередь — на ней композиция, которая исполняет заказ. */
    private fun await(what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) fail("не дождался: $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `экран из Intent открывается один раз за запуск — поворот его не повторяет`() {
        val launch = Intent(ApplicationProvider.getApplicationContext(), MainActivity::class.java).putExtra(EXTRA_SCREEN, SCREEN_REVIEW)
        val controller = Robolectric.buildActivity(MainActivity::class.java, launch).create()
        try {
            assertEquals("при запуске экран заказан", SCREEN_REVIEW, pending(controller.get()))

            // Окно показалось — заказ исполнен: экран «Разобрать» открыт, запрос снят.
            controller.start().resume().visible()
            await("первый запрос исполнен") { pending(controller.get()) == null }

            // Поворот или смена темы: окно пересоздаётся с тем же Intent и сохранённым состоянием — экран не заказывают заново.
            val saved = Bundle()
            controller.saveInstanceState(saved).pause().stop()
            val again = Robolectric.buildActivity(MainActivity::class.java, launch).create(saved)
            try {
                assertEquals("при пересоздании экран не заказывают заново", null, pending(again.get()))
            } finally {
                again.close()
            }
        } finally {
            controller.close()
        }
    }
}
