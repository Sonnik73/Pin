package com.sonnik.pin.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.TaskDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

/**
 * Будильник уведомлений не ставится в прошедшее время; показанное напоминание привычки снимается, когда её отметили;
 * одновременные пересчёты (будильник при холодном старте и старт приложения) идут по одному и оба завершаются.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotifierTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()
    private val repo get() = app.repository
    private val notifications get() = shadowOf(app.getSystemService(NotificationManager::class.java))

    @Before
    fun notificationsAllowed() {
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    @Test
    fun `момент будильника не в прошлом`() {
        val now = 1_000_000L
        assertNull(alarmMoment(null, now))
        assertEquals("будущее время — как есть", now + 500L, alarmMoment(now + 500L, now))
        assertEquals("граница дня в прошлом (ночь перевода часов)", now + 60_000L, alarmMoment(now - 3_600_000L, now))
        assertEquals(now + 60_000L, alarmMoment(now, now))
    }

    /** Время за пять минут до сейчас, минут от полуночи. */
    private fun minutesAgo5(now: Long): Int =
        Instant.ofEpochMilli(now - 5 * 60_000L).atZone(ZoneId.systemDefault()).let { it.hour * 60 + it.minute }

    /** Дать фоновому пересчёту после правки данных закончиться, затем отметить «напоминания показаны до» час назад. */
    private suspend fun shownUntil(now: Long) {
        val until = System.currentTimeMillis() + 700
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
        repo.updateSettingsQuietly { it.copy(lastReminderAt = now - 60 * 60_000L) }
    }

    @Test
    fun `напоминание привычки снимается, когда её отметили в приложении`() = runBlocking {
        val now = repo.now()
        val habit = repo.saveHabit(null, "Зарядка", rule = null, remindAt = minutesAgo5(now))
        val id = Notifier.notificationId(habit)
        try {
            shownUntil(now)
            Notifier.deliver(app, repo)
            val shown = notifications.getNotification(id)
            assertNotNull("напоминание наступило — показано", shown)
            assertTrue("повторный показ того же напоминания не звенит", (shown!!.flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0)

            // Отметили привычку — напоминание уходит из шторки, а не висит до ручного удаления.
            repo.setHabit(habit, repo.logicalDay().today(), true)
            Notifier.deliver(app, repo)
            assertNull(notifications.getNotification(id))
        } finally {
            repo.delete(habit)
        }
    }

    @Test
    fun `старое напоминание снимается и его действия не меняют следующий повтор`() = runBlocking {
        val now = repo.now()
        val today = repo.logicalDay().today()
        val task = repo.create(TaskDraft("Отчёт", day = today, timeMinutes = minutesAgo5(now),
            repeat = com.sonnik.pin.engine.RepeatRule.Daily))
        val id = Notifier.notificationId(task)
        try {
            shownUntil(now)
            Notifier.deliver(app, repo)
            val shown = requireNotNull(notifications.getNotification(id))
            val tomorrow = shown.actions.single { shadowOf(it.actionIntent).savedIntent.action == AlarmReceiver.ACTION_TOMORROW }
            assertTrue(tomorrow.actionIntent.isActivity)
            assertTrue(tomorrow.actionIntent.isImmutable)
            val transfer = shadowOf(tomorrow.actionIntent).savedIntent
            assertEquals(com.sonnik.pin.ui.LauncherIcon.launcherComponent(app), transfer.component)
            assertEquals(task, transfer.getStringExtra(AlarmReceiver.EXTRA_ID))
            val intent = shadowOf(shown.actions.first().actionIntent).savedIntent
            val key = requireNotNull(intent.getStringExtra(AlarmReceiver.EXTRA_REVISION))
            assertEquals(key, transfer.getStringExtra(AlarmReceiver.EXTRA_REVISION))
            val request = com.sonnik.pin.ui.NoticeMove(task, key)
            val prompt = com.sonnik.pin.ui.MovePrompt()
            var answer: String? = null
            request.ask(repo.get(task), today + 1, prompt) { answer = it }
            assertNull(answer)
            prompt.confirm("")
            assertEquals("", answer)
            repo.setDone(task, true, expected = key)
            Notifier.deliver(app, repo)
            assertNull(notifications.getNotification(id))
            val next = requireNotNull(repo.get(task))
            assertEquals(today + 1, next.dueDay)
            request.ask(next, today + 2, prompt) { error("Устаревший запрос") }
            assertNull(prompt.pending)
            // Доставленная с задержкой команда может прийти уже после снятия карточки.
            repo.snooze(task, now + 900_000L, expected = key)
            repo.reschedule(task, today + 5, expected = key, reason = "Жду ответ")
            repo.setDone(task, true, expected = key)
            assertEquals(next, repo.get(task))
        } finally {
            repo.delete(task)
        }
    }

    @Test
    fun `два одновременных пересчёта завершаются, напоминание показано`() = runBlocking {
        val now = repo.now()
        val task = repo.create(TaskDraft("Позвонить", day = repo.logicalDay().today(), timeMinutes = minutesAgo5(now)))
        val id = Notifier.notificationId(task)
        try {
            shownUntil(now)
            // Будильник разбудил убитый процесс: пересчёт зовут и приёмник, и старт приложения — почти одновременно.
            // Пересчёты идут по одному (второй ждёт первого): оба завершаются, напоминание на месте.
            coroutineScope {
                launch(Dispatchers.Default) { Notifier.deliver(app, repo) }
                launch(Dispatchers.Default) { Notifier.deliver(app, repo) }
            }
            assertNotNull(notifications.getNotification(id))
        } finally {
            repo.delete(task)
        }
    }

    @Test fun untimedThreeDaysUsesSettingWithoutNotifyingOtherTasks() = runBlocking {
        val now = repo.now()
        val day = repo.logicalDay()
        val previous = repo.settings()
        // В том числе если при выполнении теста только что сменилась логическая дата.
        val target = day.dayOf(now - 5 * 60_000L) + 3
        val reminder = repo.create(TaskDraft("Отчёт", day = target, reminders = listOf(4320)))
        val silent = repo.create(TaskDraft("Без напоминания", day = day.today()))
        val id = Notifier.notificationId(reminder)
        try {
            repo.updateSettings { it.copy(untimedMinutes = minutesAgo5(now), remindersEnabled = true) }
            shownUntil(now)
            Notifier.deliver(app, repo)
            assertNotNull(notifications.getNotification(id))
            assertNull(notifications.getNotification(Notifier.notificationId(silent)))
            assertNull(repo.get(reminder)!!.timeMinutes)
            repo.update(reminder, TaskDraft("Отчёт", day = target))
            Notifier.deliver(app, repo)
            assertNull(notifications.getNotification(id))
        } finally {
            repo.delete(reminder)
            repo.delete(silent)
            repo.updateSettings { it.copy(untimedMinutes = previous.untimedMinutes, remindersEnabled = previous.remindersEnabled) }
        }
    }
}
