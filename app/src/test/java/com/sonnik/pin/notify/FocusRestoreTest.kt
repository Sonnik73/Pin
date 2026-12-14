package com.sonnik.pin.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.PinApp
import com.sonnik.pin.focus.FocusController
import com.sonnik.pin.focus.FocusReceiver
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * Фокус-таймер переживает перезагрузку, обновление и смену времени: будильник конца фазы и постоянное уведомление
 * ставятся заново, а фаза, кончившаяся без приложения, закрывается (раньше таймер висел на «00:00» до ручной остановки).
 * Состояние таймера лежит в SharedPreferences — его кладут прямо, как оставила бы прерванная работа приложения.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FocusRestoreTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()
    private val prefs get() = app.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))
    private val repo get() = app.repository

    @Before
    fun notificationsAllowed() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun saved(phase: com.sonnik.pin.engine.FocusPhase, startedAt: Long, endsAt: Long, task: String? = null) {
        prefs.edit().putString("phase", phase.name).putLong("started", startedAt).putLong("ends", endsAt).putInt("round", 0).putString("task", task).commit()
    }

    private fun focusAlarm(): PendingIntent = PendingIntent.getBroadcast(
        app, 41, Intent(app, FocusReceiver::class.java).setAction(FocusController.ACTION_END),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun minutesLogged(day: Long): Int? = runBlocking { repo.focusDays(day, day).firstOrNull()?.second }

    private fun await(what: String, cond: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 15_000
        while (!cond()) {
            shadowOf(Looper.getMainLooper()).idle()
            if (System.currentTimeMillis() > deadline) fail("не дождался: $what")
            Thread.sleep(20)
        }
    }

    @Test
    fun `идущая фаза после перезагрузки — будильник и уведомление возвращаются`() {
        val now = System.currentTimeMillis()
        saved(com.sonnik.pin.engine.FocusPhase.WORK, now - 5 * 60_000, now + 20 * 60_000, task = "t1")
        val focus = FocusController(app)

        assertFalse("рабочая фаза не кончилась", focus.restore(now))
        assertEquals(com.sonnik.pin.engine.FocusState(com.sonnik.pin.engine.FocusPhase.WORK, now - 5 * 60_000, now + 20 * 60_000, 0, "t1"), focus.state.value)
        val alarm = alarms.scheduledAlarms.firstOrNull { it.operation == focusAlarm() }
        assertNotNull("будильник конца фазы поставлен", alarm)
        assertEquals(now + 20 * 60_000, alarm!!.triggerAtTime)
        assertEquals("Фокус · 25 мин", shadowOf(notifications.getNotification(4))?.contentTitle?.toString())
    }

    @Test
    fun `рабочая фаза, кончившаяся без приложения, закрывается и минуты записываются`() {
        val now = System.currentTimeMillis()
        val startedAt = now - 120 * 60_000
        saved(com.sonnik.pin.engine.FocusPhase.WORK, startedAt, startedAt + 25 * 60_000, task = "t1")
        val focus = FocusController(app)

        assertFalse("кончилась давно — без сигнала о перерыве", focus.restore(now))
        assertNull("серия давно закончилась — таймер снят", focus.state.value)
        assertTrue("будильника конца фазы больше нет", alarms.scheduledAlarms.none { it.operation == focusAlarm() })
        assertNull(notifications.getNotification(4))
        assertNull(notifications.getNotification(5))

        val day = runBlocking { repo.logicalDay().dayOf(startedAt) }
        await("минуты фокуса в журнале") { minutesLogged(day) == 25 }
    }

    @Test
    fun `рабочая фаза, кончившаяся только что — перерыв, будильник на его конец и сигнал`() {
        val now = System.currentTimeMillis()
        val ended = now - 2 * 60_000
        saved(com.sonnik.pin.engine.FocusPhase.WORK, ended - 25 * 60_000, ended, task = "t1")
        val focus = FocusController(app)

        assertTrue("пора сигналить о перерыве", focus.restore(now))
        assertEquals(com.sonnik.pin.engine.FocusPhase.BREAK, focus.state.value?.phase)
        assertEquals(ended + 5 * 60_000, alarms.scheduledAlarms.firstOrNull { it.operation == focusAlarm() }?.triggerAtTime)
        assertEquals("Перерыв · 5 мин", shadowOf(notifications.getNotification(4))?.contentTitle?.toString())
    }

    @Test
    fun `«Ещё 25 минут» продолжает ту же задачу`() {
        val focus = app.focus
        focus.start("t1")
        assertEquals("t1", focus.state.value?.taskId)
        // Серия кончилась (перерыв прошёл, состояние снято) — уведомление предлагает ещё отрезок.
        focus.stop()
        assertNull(focus.state.value)

        app.sendBroadcast(Intent(app, FocusReceiver::class.java).setAction(FocusController.ACTION_AGAIN))
        await("новый отрезок") { focus.state.value != null }
        assertEquals("та же задача, что и в прошлом отрезке", "t1", focus.state.value?.taskId)
        focus.stop()
    }

    @Test
    fun `приёмник пересчёта исполняет только системные действия`() = runBlocking {
        // Пересчёт на старте приложения двигает отметку «напоминания показаны до» на сейчас: даём ему закончиться,
        // иначе он перебьёт контрольную отметку в любом из следующих шагов.
        await("пересчёт на старте") { runBlocking { repo.settings().lastReminderAt } > 0L }
        repo.updateSettingsQuietly { it.copy(lastReminderAt = 123L) }
        val until = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals(123L, repo.settings().lastReminderAt)

        RescheduleReceiver().onReceive(app, Intent("some.other.app.WAKE_UP"))
        val again = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < again) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        assertEquals("чужое действие ничего не пересчитывает", 123L, repo.settings().lastReminderAt)

        app.sendBroadcast(Intent(app, RescheduleReceiver::class.java).setAction(Intent.ACTION_TIME_CHANGED))
        await("пересчёт по системному действию") { runBlocking { repo.settings().lastReminderAt } > 123L }
    }
}
