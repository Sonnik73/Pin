package com.sonnik.pin.ui

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Замок приложения: выключенный — не запирает; включённый запирает после ухода окна с экрана и переживает перезапуск
 * процесса; подтверждение спрашивают один раз за запирание (после отмены — только кнопка), а незапертому оно не нужно.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class AppLockTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `выключенный замок не запирает ни при старте, ни после ухода с экрана`() {
        val lock = AppLock(context)
        assertFalse(lock.enabled.value)
        assertFalse("при старте незаперто", lock.locked.value)
        lock.lock()
        assertFalse(lock.locked.value)
        assertFalse("незапертому подтверждение не нужно", lock.askOnce())
    }

    @Test
    fun `включённый замок запирает после ухода с экрана и спрашивает подтверждение один раз`() {
        val lock = AppLock(context)
        lock.setEnabled(true)
        assertTrue(lock.enabled.value)
        assertFalse("включение не запирает сразу — человек ещё в настройках", lock.locked.value)
        assertFalse(lock.askOnce())
        lock.lock()
        assertTrue(lock.locked.value)
        assertTrue("при возврате подтверждение появляется само", lock.askOnce())
        assertFalse("после отмены второй раз само не появляется", lock.askOnce())
        lock.unlock()
        assertFalse(lock.locked.value)
        assertFalse(lock.askOnce())
    }

    @Test
    fun `запирание переживает перезапуск процесса — а выключение переживает и уход с экрана`() {
        AppLock(context).apply {
            setEnabled(true)
            lock()
        }
        val restarted = AppLock(context)
        assertTrue(restarted.enabled.value)
        assertTrue("после перезапуска процесс заперт", restarted.locked.value)
        assertTrue(restarted.askOnce())
        restarted.setEnabled(false)
        val off = AppLock(context)
        assertFalse(off.enabled.value)
        assertFalse(off.locked.value)
        off.lock()
        assertFalse("выключенный замок больше не запирает", off.locked.value)
    }

    @Test
    fun `снова ушло с экрана — подтверждение спрашивают снова`() {
        val lock = AppLock(context)
        lock.setEnabled(true)
        lock.lock()
        assertTrue(lock.askOnce())
        assertFalse(lock.askOnce())
        lock.lock()
        assertTrue(lock.askOnce())
    }

    @Test
    fun `пока система показывает подтверждение, уход окна с экрана не спрашивает его заново`() {
        val lock = AppLock(context)
        lock.setEnabled(true)
        lock.lock()
        assertTrue(lock.askOnce())
        // На некоторых телефонах окно подтверждения закрывает окно приложения — это не уход с экрана.
        lock.prompting = true
        lock.lock()
        assertFalse("после отмены подтверждение не появляется снова само", lock.askOnce())
    }
}

/**
 * Пока заперто — экран с замком, а не данные; подтверждение показывается само при возврате и по кнопке после отмены;
 * состояние приложения (счётчик на `rememberSaveable`) переживает запирание и отпирание.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class LockGateTest {
    @get:Rule
    val compose: androidx.compose.ui.test.junit4.AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Composable
    private fun Content() {
        var taps by rememberSaveable { mutableIntStateOf(0) }
        Column {
            Text("Данные: $taps")
            Button(onClick = { taps++ }) { Text("Ещё") }
        }
    }

    private fun show(lock: AppLock, unlock: SystemUnlock) {
        compose.runOnUiThread {
            compose.activity.setContent { PinTheme { LockGate(lock, unlock) { Content() } } }
        }
        compose.waitForIdle()
    }

    @Test
    fun `заперто — замок вместо данных, подтверждение само один раз и по кнопке, состояние переживает`() {
        val lock = AppLock(context)
        lock.setEnabled(true)
        lock.lock()
        var asked = 0
        show(lock, SystemUnlock { asked++ })

        compose.onNodeWithText("Pin заблокирован").assertIsDisplayed()
        compose.onNodeWithText("Данные: 0").assertDoesNotExist()

        compose.runOnIdle { assertEquals("при открытии подтверждение появилось само", 1, asked) }
        // Отменили подтверждение, окно снова на экране — само оно больше не появляется.
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED).moveToState(Lifecycle.State.RESUMED)
        compose.runOnIdle { assertEquals("после отмены ждут кнопку", 1, asked) }
        compose.onNodeWithText("Открыть").performClick()
        compose.runOnIdle { assertEquals("по кнопке спрашивают ещё раз", 2, asked) }

        // Подтвердили — данные на месте.
        compose.runOnUiThread { lock.unlock() }
        compose.onNodeWithText("Данные: 0").assertIsDisplayed()
        compose.onNodeWithText("Pin заблокирован").assertDoesNotExist()
        compose.onNodeWithText("Ещё").performClick()
        compose.onNodeWithText("Данные: 1").assertIsDisplayed()

        // Снова ушло с экрана и вернулось — данные те же: запирание не сбрасывает состояние.
        compose.runOnUiThread { lock.lock() }
        compose.onNodeWithText("Pin заблокирован").assertIsDisplayed()
        compose.onNodeWithText("Данные: 1").assertDoesNotExist()
        compose.runOnUiThread { lock.unlock() }
        compose.onNodeWithText("Данные: 1").assertIsDisplayed()
    }

    @Test
    fun `сбой системы показан на экране с замком`() {
        val lock = AppLock(context)
        lock.setEnabled(true)
        lock.lock()
        var asked = 0
        lateinit var unlock: SystemUnlock
        unlock = SystemUnlock {
            asked++
            it("Система не показала подтверждение")
        }
        show(lock, unlock)
        compose.runOnIdle { assertEquals(1, asked) }
        compose.onNodeWithText("Система не показала подтверждение").assertIsDisplayed()
    }
}
