package com.sonnik.pin.notify

import com.sonnik.pin.engine.reminderKey
import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sonnik.pin.R
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.engine.MorningSummary
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.PinnedNotice
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.TodayBoard
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.sonnik.pin.engine.tr

/**
 * Уведомления: утренняя сводка и напоминания по времени задач.
 * Будильник один — на ближайшее событие. При срабатывании [deliver] показывает всё наступившее
 * и ставит следующий. Расписание считает [Reminders] (чистые функции, покрыты тестами).
 */
/** Сколько минут осталось до времени дня [timeMinutes] от момента [at] (уже прошло — 0 или меньше). */
internal object RemindersTime {
    fun minutesUntil(timeMinutes: Int, at: Long, zone: java.time.ZoneId): Int {
        val local = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalTime()
        return timeMinutes - (local.hour * 60 + local.minute)
    }
}

/** Минимальная отсрочка будильника, если рассчитанный момент уже прошёл. */
internal const val MIN_ALARM_DELAY_MS = 60_000L

/**
 * Момент для AlarmManager: прошедший ([at] не позже [now]) не ставится — иначе будильник срабатывает тут же, снова
 * вычисляет то же самое время и крутится по кругу (транзакция, чтение, запись настроек, виджеты). Так было в ночь
 * перевода часов осенью: граница дня оказывалась в прошлом. Будущее время не сдвигается.
 */
internal fun alarmMoment(at: Long?, now: Long): Long? = at?.let { if (it <= now) now + MIN_ALARM_DELAY_MS else it }

object Notifier {
    const val CHANNEL_MORNING = "morning"
    const val CHANNEL_REMINDERS = "reminders"
    const val CHANNEL_PINNED = "pinned"
    private const val MORNING_ID = 1
    private const val PINNED_ID = 2
    private const val MOMENT_ID = 4
    /** Напоминание не показывается, если пропущено больше чем на столько (телефон был выключен). */
    private const val STALE_MS = 6 * 60 * 60 * 1000L
    private const val PREFS = "pin_notify"
    private const val KEY_SHOWN_HABITS = "shown_habits"

    /** Один пересчёт за раз: будильник при холодном старте и старт приложения звали [deliver] одновременно — напоминания шли по два раза (и по два звука). */
    private val delivering = Mutex()

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            // Названия и описания каналов — на языке интерфейса: система обновляет их при пересоздании.
            NotificationChannel(CHANNEL_MORNING, tr("Утренняя сводка"), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = tr("Что запланировано на день.")
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_REMINDERS, tr("Напоминания"), NotificationManager.IMPORTANCE_HIGH).apply {
                description = tr("Задачи со временем.")
            },
        )
        // Минимальная важность — узкая свёрнутая строка внизу шторки, без звука и всплываний.
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_PINNED, tr("Постоянное уведомление"), NotificationManager.IMPORTANCE_MIN).apply {
                description = tr("Сколько дел на сегодня — коротко, всё время в шторке.")
                setShowBadge(false)
            },
        )
    }

    /** Постоянное уведомление: показать свежее или убрать, если функцию выключили. */
    private fun updatePinned(context: Context, notice: PinnedNotice?) {
        val nm = NotificationManagerCompat.from(context)
        if (notice == null || !canNotify(context)) {
            nm.cancel(PINNED_ID)
            return
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_PINNED)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(notice.title)
            .setContentText(notice.text)
            // Раскрыли — каждая задача с новой строки.
            .apply { if (notice.lines.isNotEmpty()) setStyle(NotificationCompat.BigTextStyle().bigText(notice.lines.joinToString("\n"))) }
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .apply {
                if ((context.applicationContext as? com.sonnik.pin.PinApp)?.featureSettings?.isOn(com.sonnik.pin.engine.Feature.NOTES) == true)
                    addAction(0, tr("Заметка"), com.sonnik.pin.widget.NoteWidget.open(context))
            }
            .setContentIntent(openApp(context))
            .build()
        try { nm.notify(PINNED_ID, notification) } catch (_: SecurityException) { /* Разрешение отозвано. */ }
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Показать наступившее и поставить будильник на следующее событие. Пересчёты не идут одновременно: второй ждёт первого. */
    suspend fun deliver(context: Context, repo: PinRepository) = delivering.withLock { deliverNow(context, repo) }

    private suspend fun deliverNow(context: Context, repo: PinRepository) {
        repo.rollover()
        val now = repo.now()
        var settings = repo.settings()
        val day = repo.logicalDay()
        val today = day.today()
        val open = repo.openDated().filterNot { it.disabled }.mapNotNull { it.toSnapshot() }
        val habitsOn = (context.applicationContext as? com.sonnik.pin.PinApp)?.featureSettings?.isOn(com.sonnik.pin.engine.Feature.HABITS) ?: true
        val habits = if (habitsOn) repo.habitAlarms() else emptyList()

        // Показанное напоминание привычки снимается, когда привычку отметили, у неё убрали время или напоминания выключили:
        // иначе оно висело в шторке, пока его не смахнут.
        cancelHabitNotices(context, if (settings.remindersEnabled) habits.filter { today !in it.habit.doneDays }.map { it.habit.id }.toSet() else emptySet())

        val byId = open.associateBy { it.id }
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.forEach { shown ->
            val extras = shown.notification.extras
            val task = extras.getString(AlarmReceiver.EXTRA_ID) ?: return@forEach
            val key = extras.getString(AlarmReceiver.EXTRA_REVISION) ?: return@forEach
            if (!settings.remindersEnabled || byId[task]?.reminderKey != key) manager.cancel(shown.id)
        }

        // Первый запуск или напоминания только что включили — прошлое не догоняем.
        val after = maxOf(if (settings.lastReminderAt == 0L) now else settings.lastReminderAt, now - STALE_MS)
        if (settings.remindersEnabled) {
            val due = Reminders.due(open, after, now, day.zone, day.boundaryMinutes, settings.untimedMinutes)
            if (canNotify(context)) due.forEach { r ->
                val item = byId[r.taskId] ?: return@forEach
                showReminder(context, r.taskId, r.title, r.at, item.timeMinutes, r.before, day.zone, item.reminderKey)
            }
            val habitDue = Reminders.habitsDue(habits, today, after, now, day.zone, day.boundaryMinutes)
            if (canNotify(context)) habitDue.forEach { r -> showHabit(context, r.taskId, r.title, day.dayOf(r.at)) }
        }
        val morningDue = settings.morningEnabled &&
            Reminders.morningDue(today, settings.lastMorningDay, now, settings.morningMinutes, day.zone, day.boundaryMinutes)
        // Один снимок записей на сводку, важные даты и постоянное уведомление — вместо чтения таблицы на каждое.
        val all = if (morningDue || settings.remindersEnabled) repo.allEntries() else emptyList()
        val board by lazy { TodayBoard.build(open, today, doneDayOf = { null }) }
        if (morningDue && canNotify(context)) {
            val (holidays, notices) = repo.occasionNoticesFor(all, today)
            MorningSummary.of(board, holidays + notices.map(Occasions::describe))?.let { showMorning(context, it, board.rolledOver.size) }
        }
        // Важные даты «каждый год/месяц/неделю» — утром, во время сводки (даже если сама сводка выключена).
        val momentsOn = (context.applicationContext as? com.sonnik.pin.PinApp)?.featureSettings
            ?.isOn(com.sonnik.pin.engine.Feature.MOMENTS) ?: true
        val momentPrefs = context.getSharedPreferences("pin_moments", Context.MODE_PRIVATE)
        var lastMomentDay = momentPrefs.getLong("last_notice_day", Long.MIN_VALUE)
        val momentReminders = momentsOn && settings.remindersEnabled && repo.hasMomentReminders(all)
        if (momentReminders && Reminders.morningDue(today, lastMomentDay, now, settings.morningMinutes, day.zone, day.boundaryMinutes)) {
            // День отмечается показанным только когда уведомление действительно ушло:
            // без разрешения на уведомления повод не теряется и покажется, когда разрешение выдадут.
            if (canNotify(context)) {
                repo.momentNotices(all, today).forEach { showMoment(context, it) }
                lastMomentDay = today
                momentPrefs.edit().putLong("last_notice_day", today).apply()
            }
        }
        val pinnedOn = (context.applicationContext as? com.sonnik.pin.PinApp)?.featureSettings
            ?.isOn(com.sonnik.pin.engine.Feature.PINNED_NOTICE) ?: false
        updatePinned(context, if (pinnedOn) PinnedNotice.of(board, repo.doneCount(today)) else null)
        repo.updateSettingsQuietly {
            // Сводка считается показанной, только если уведомление действительно ушло (см. моменты выше).
            it.copy(lastReminderAt = now, lastMorningDay = if (morningDue && canNotify(context)) today else it.lastMorningDay)
        }
        settings = repo.settings()

        val next = listOfNotNull(
            if (settings.remindersEnabled) Reminders.nextReminder(open, now, day.zone, day.boundaryMinutes, settings.untimedMinutes) else null,
            if (settings.remindersEnabled) Reminders.nextHabit(habits, today, now, day.zone, day.boundaryMinutes) else null,
            if (settings.morningEnabled) {
                Reminders.nextMorning(today, settings.lastMorningDay, now, settings.morningMinutes, day.zone, day.boundaryMinutes)
            } else {
                null
            },
            if (momentReminders) Reminders.nextMorning(today, lastMomentDay, now, settings.morningMinutes, day.zone, day.boundaryMinutes) else null,
            // На границе дня — перенос и пересчёт напоминаний перенесённых задач.
            day.nextBoundary(),
        ).minOrNull()
        // Расчёт мог дать прошедшее время (перевод часов, долгий пересчёт): будильник — только на будущее.
        schedule(context, alarmMoment(next, repo.now()))
    }

    private fun schedule(context: Context, at: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_FIRE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        am.cancel(pi)
        if (at == null) return
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        try {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    /** Открыть приложение тем же компонентом, что и рабочий стол (включённый алиас значка) — иначе поверх запущенного окна вставал второй экземпляр. */
    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        com.sonnik.pin.ui.LauncherIcon.launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun notificationId(taskId: String): Int = 1000 + (taskId.hashCode() and 0x3fffffff)

    /** Показанные напоминания привычек (id привычек) — их снимают, когда напоминание больше неактуально. */
    private fun shownHabits(context: Context): Set<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_SHOWN_HABITS, null).orEmpty()

    private fun shownHabits(context: Context, ids: Collection<String>) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_SHOWN_HABITS, ids.toSet()).apply()
    }

    /** Снять показанные напоминания привычек, которых нет в [relevant]: привычку отметили, у неё убрали время или напоминания выключили. */
    private fun cancelHabitNotices(context: Context, relevant: Set<String>) {
        val shown = shownHabits(context)
        if (shown.isEmpty()) return
        val keep = shown.intersect(relevant)
        if (keep.size == shown.size) return
        val nm = NotificationManagerCompat.from(context)
        (shown - keep).forEach { nm.cancel(notificationId(it)) }
        shownHabits(context, keep)
    }

    @SuppressLint("MissingPermission") // Проверено в canNotify.
    private fun showReminder(context: Context, taskId: String, title: String, at: Long, timeMinutes: Int?, before: Int?, zone: java.time.ZoneId, revision: String) {
        fun action(code: Int, action: String, extra: (Intent) -> Unit = {}): PendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId(taskId) * 4 + code,
            Intent(context, AlarmReceiver::class.java).setAction(action)
                .forTask(taskId, revision).also(extra),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val done = action(0, AlarmReceiver.ACTION_DONE)
        val snooze15 = action(1, AlarmReceiver.ACTION_SNOOZE) { it.putExtra(AlarmReceiver.EXTRA_MINUTES, 15) }
        val snooze60 = action(2, AlarmReceiver.ACTION_SNOOZE) { it.putExtra(AlarmReceiver.EXTRA_MINUTES, 60) }
        // Системный быстрый ответ нельзя отправить пустым. Открываем такое же окно, как для свайпа.
        val tomorrow = PendingIntent.getActivity(
            context, notificationId(taskId) * 4 + 3,
            com.sonnik.pin.ui.LauncherIcon.launchIntent(context)
                .setAction(AlarmReceiver.ACTION_TOMORROW).forTask(taskId, revision)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = com.sonnik.pin.engine.Reminders.noticeText(before, timeMinutes) ?: when {
            timeMinutes == null -> tr("Напоминание")
            else -> {
                val left = RemindersTime.minutesUntil(timeMinutes, at, zone)
                if (left in 1..180) tr("В {0} — через {1} мин", com.sonnik.pin.engine.RuText.time(timeMinutes), left) else tr("Пора: на {0}", com.sonnik.pin.engine.RuText.time(timeMinutes))
            }
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setWhen(at)
            .setShowWhen(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openApp(context))
            .addAction(0, tr("Готово"), done)
            .addAction(0, tr("+15 мин"), snooze15)
            .addAction(0, tr("Завтра"), tomorrow)
            .addAction(0, tr("+1 ч"), snooze60)
            // Повторный показ того же напоминания (два пересчёта подряд) не звенит второй раз.
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        notification.extras.putString(AlarmReceiver.EXTRA_ID, taskId)
        notification.extras.putString(AlarmReceiver.EXTRA_REVISION, revision)
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(taskId), notification) }
    }

    /** Напоминание привычки: «Отмечено» ставит отметку за этот день, не открывая приложение. */
    @SuppressLint("MissingPermission")
    private fun showHabit(context: Context, habitId: String, title: String, day: Long) {
        val mark = PendingIntent.getBroadcast(
            context,
            notificationId(habitId) * 4,
            Intent(context, AlarmReceiver::class.java)
                .setAction(AlarmReceiver.ACTION_HABIT)
                .putExtra(AlarmReceiver.EXTRA_ID, habitId)
                .putExtra(AlarmReceiver.EXTRA_DAY, day),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("🔥 $title")
            .setContentText(tr("Привычка на сегодня — не прервите серию"))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(openApp(context))
            .addAction(0, tr("Отмечено"), mark)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notificationId(habitId), notification) }
        // Помним, что оно показано: когда привычку отметят в приложении, напоминание снимается.
        shownHabits(context, shownHabits(context) + habitId)
    }

    @SuppressLint("MissingPermission")
    private fun showMorning(context: Context, summary: MorningSummary, rolledOver: Int) {
        // Тем же компонентом, что запускает рабочий стол: попадаем в открытое окно, а не во второй экземпляр.
        val review = PendingIntent.getActivity(
            context,
            3,
            com.sonnik.pin.ui.LauncherIcon.launchIntent(context, com.sonnik.pin.ui.SCREEN_REVIEW)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(summary.title)
            .setContentText(summary.text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(summary.text))
            .setContentIntent(openApp(context))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .apply { if (rolledOver > 0) addAction(0, tr("Разобрать перенесённые"), review) }
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(MORNING_ID, notification) }
    }

    /** Напоминание о важной дате: «📍 Переехали» / «Прошло 1 год (365 дней) · 10 ноября 2025». */
    @SuppressLint("MissingPermission") // Проверено в canNotify.
    private fun showMoment(context: Context, n: com.sonnik.pin.engine.Moments.Notice) {
        val notification = NotificationCompat.Builder(context, CHANNEL_MORNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(n.title)
            .setContentText(n.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(n.text))
            .setContentIntent(openApp(context))
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify("moment:" + n.id, MOMENT_ID, notification) }
    }

    /** Снять напоминание записи (кнопка в нём) — и напоминание привычки, если это она. */
    fun cancel(context: Context, taskId: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(taskId))
        if (taskId in shownHabits(context)) shownHabits(context, shownHabits(context) - taskId)
    }
}
