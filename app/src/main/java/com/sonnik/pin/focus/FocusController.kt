package com.sonnik.pin.focus

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.sonnik.pin.PinApp
import com.sonnik.pin.R
import com.sonnik.pin.engine.Focus
import com.sonnik.pin.engine.FocusPhase
import com.sonnik.pin.engine.FocusState
import com.sonnik.pin.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import com.sonnik.pin.engine.tr

/**
 * Фокус-таймер (помодоро). Состояние — в SharedPreferences, конец фазы — точный будильник, обратный отсчёт —
 * в постоянном уведомлении (системный хронометр, без фоновой службы). Минуты фокуса пишутся в журнал (`FOCUS`).
 */
class FocusController(private val context: Context) {
    private val prefs = context.getSharedPreferences("focus", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FocusState?> = _state.asStateFlow()

    /** Задача последнего рабочего отрезка: после перерыва состояние уже пусто, а «Ещё 25 минут» продолжает ту же задачу. */
    internal val lastTask: String? get() = prefs.getString("lastTask", null)

    private fun load(): FocusState? {
        val phase = prefs.getString("phase", null)?.let { p -> FocusPhase.entries.firstOrNull { it.name == p } } ?: return null
        return FocusState(phase, prefs.getLong("started", 0), prefs.getLong("ends", 0), prefs.getInt("round", 0), prefs.getString("task", null))
    }

    private fun save(s: FocusState?, finished: FocusState? = null) {
        prefs.edit().apply {
            if (s == null) {
                // «lastTask» переживает снятое состояние: «Ещё 25 минут» после перерыва продолжает ту же задачу.
                val keep = lastTask
                clear()
                putString("lastTask", keep)
                if (finished != null) {
                    putInt("round", finished.round)
                    putLong("started", finished.startedAt)
                }
            } else {
                putString("phase", s.phase.name).putLong("started", s.startedAt).putLong("ends", s.endsAt)
                    .putInt("round", s.round).putString("task", s.taskId)
            }
        }.apply()
        _state.value = s
        if (s == null) cancelAlarm() else scheduleAlarm(s.endsAt)
        showNotification(s)
    }

    fun start(taskId: String?) {
        val now = System.currentTimeMillis()
        val round = Focus.nextRound(_state.value, prefs.getInt("round", 0), prefs.getLong("started", 0L), now)
        prefs.edit().putString("lastTask", taskId).apply()
        save(Focus.start(now, taskId, round))
    }

    /** Остановить: отработанные минуты рабочей фазы засчитываются. Возвращает запись минут в журнал — её ждёт [FocusReceiver]. */
    fun stop(): Job? {
        val s = _state.value ?: return null
        val logged = log(s, Focus.finish(s, System.currentTimeMillis()).workedMinutes)
        save(null)
        return logged
    }

    /**
     * Будильник конца фазы. Возвращает запись минут в журнал (null — писать нечего): будильник мог разбудить убитый процесс,
     * и запись нельзя оставлять на потом — процесс умрёт вместе с приёмником.
     */
    fun onPhaseEnd(): Job? {
        val s = _state.value ?: return null
        val now = System.currentTimeMillis()
        if (now < s.endsAt) {
            scheduleAlarm(s.endsAt)
            return null
        }
        return endPhase(s, now, alert = true)
    }

    /** Фаза, кончившаяся ([now] не раньше её конца), закрывается: минуты работы — в журнал, дальше перерыв или конец серии. */
    private fun endPhase(s: FocusState, now: Long, alert: Boolean): Job? {
        val step = Focus.finish(s, now)
        val logged = log(s, step.workedMinutes)
        save(step.next, s)
        if (step.next == null && alert) showFinished()
        return logged
    }

    /**
     * Будильники очищаются при перезагрузке и замене пакета, а при переводе часов конец фазы сдвигается. Пока состояние
     * есть — будильник конца фазы ставится заново и возвращается постоянное уведомление. Фаза, кончившаяся без приложения
     * (телефон перезагружали или выключали), закрывается — иначе таймер висел бы на «00:00» до ручной остановки.
     *
     * @return true — только что кончилась рабочая фаза: пора сигналить о перерыве ([FocusReceiver.notifyBreak]).
     * Кончившуюся давно ([STALE_MS] и раньше) фазу закрывают молча: сигнал о перерыве через час ни к чему.
     */
    fun restore(now: Long = System.currentTimeMillis()): Boolean {
        if (_state.value == null) return false
        var workJustEnded = false
        while (true) {
            val s = _state.value ?: break
            val ago = now - s.endsAt
            if (ago < 1_000) break
            val fresh = ago <= STALE_MS
            if (s.phase == FocusPhase.WORK && fresh) workJustEnded = true
            endPhase(s, now, alert = fresh)
        }
        _state.value?.let {
            scheduleAlarm(it.endsAt)
            showNotification(it)
        }
        return workJustEnded
    }

    private fun log(s: FocusState, minutes: Int): Job? {
        if (s.phase != FocusPhase.WORK || minutes <= 0) return null
        val repo = (context.applicationContext as PinApp).repository
        return CoroutineScope(Dispatchers.Default).launch { repo.logFocus(s.taskId, minutes, s.startedAt) }
    }

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        41,
        Intent(context, FocusReceiver::class.java).setAction(ACTION_END),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleAlarm(at: Long) {
        val am = context.getSystemService(AlarmManager::class.java)
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        runCatching {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarmIntent())
        }
    }

    private fun cancelAlarm() {
        context.getSystemService(AlarmManager::class.java).cancel(alarmIntent())
    }

    private fun action(code: Int, action: String) = PendingIntent.getBroadcast(
        context,
        code,
        Intent(context, FocusReceiver::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Открыть экран фокуса — тем же компонентом, что запускает рабочий стол: в открытое окно, а не во второй экземпляр. */
    private fun openFocus() = PendingIntent.getActivity(
        context,
        44,
        com.sonnik.pin.ui.LauncherIcon.launchIntent(context, "focus")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    @SuppressLint("MissingPermission")
    private fun showNotification(s: FocusState?) {
        val nm = NotificationManagerCompat.from(context)
        if (s == null) {
            nm.cancel(NOTIFICATION_ID)
            return
        }
        if (!Notifier.canNotify(context)) return
        val title = when (s.phase) {
            FocusPhase.WORK -> tr("Фокус · {0} мин", s.minutes)
            FocusPhase.BREAK -> tr("Перерыв · {0} мин", s.minutes)
            FocusPhase.LONG_BREAK -> tr("Длинный перерыв · {0} мин", s.minutes)
        }
        val task = s.taskId?.let { (context.applicationContext as PinApp).focusTaskTitle(it) }
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(task ?: tr("Помодоро"))
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(s.endsAt)
            .setShowWhen(true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setContentIntent(openFocus())
            .addAction(0, tr("Стоп"), action(42, ACTION_STOP))
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, n) }
    }

    @SuppressLint("MissingPermission")
    private fun showFinished() {
        if (!Notifier.canNotify(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(tr("Перерыв окончен"))
            .setContentText(tr("Ещё один отрезок фокуса?"))
            .setContentIntent(openFocus())
            .addAction(0, tr("Ещё 25 минут"), action(43, ACTION_AGAIN))
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) }
    }

    companion object {
        const val CHANNEL = "focus"
        const val CHANNEL_DONE = "focus_done"
        private const val NOTIFICATION_ID = 4
        /** Фаза, кончившаяся раньше чем за столько, закрывается молча — сигнал о перерыве спустя часы ни к чему. */
        internal const val STALE_MS = 10 * 60_000L
        const val ACTION_END = "com.sonnik.pin.focus.END"
        const val ACTION_STOP = "com.sonnik.pin.focus.STOP"
        const val ACTION_AGAIN = "com.sonnik.pin.focus.AGAIN"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                // Названия и описания каналов — на языке интерфейса: система обновляет их при пересоздании.
                NotificationChannel(CHANNEL, tr("Фокус-таймер"), NotificationManager.IMPORTANCE_LOW).apply {
                    description = tr("Обратный отсчёт помодоро.")
                    setSound(null, null)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_DONE, tr("Конец фокуса и перерыва"), NotificationManager.IMPORTANCE_HIGH).apply {
                    description = tr("Сигнал, когда отрезок закончился.")
                },
            )
        }
    }
}

/**
 * Будильник конца фазы и кнопки уведомления. Минуты пишутся в журнал фоновой корутиной, поэтому приёмник держит процесс
 * (`goAsync`) до конца записи: с выключенным экраном процесс могли убить сразу после `onReceive`, и отрезок терялся.
 */
class FocusReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val focus = (context.applicationContext as PinApp).focus
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    FocusController.ACTION_END -> {
                        val before = focus.state.value?.phase
                        val logged = focus.onPhaseEnd()
                        // Конец работы — сигнал о перерыве.
                        if (before == FocusPhase.WORK) notifyBreak(context)
                        logged?.join()
                    }
                    FocusController.ACTION_STOP -> focus.stop()?.join()
                    // После перерыва состояние пусто: задачу помнят отдельно — «Ещё 25 минут» продолжает ту же задачу.
                    FocusController.ACTION_AGAIN -> focus.start(focus.state.value?.taskId ?: focus.lastTask)
                    else -> {}
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** «Отрезок фокуса закончен — время перерыва»: короткое, снимается само. */
        @SuppressLint("MissingPermission")
        fun notifyBreak(context: Context) {
            if (!Notifier.canNotify(context)) return
            val n = NotificationCompat.Builder(context, FocusController.CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(tr("Отрезок фокуса закончен"))
                .setContentText(tr("Время перерыва"))
                .setTimeoutAfter(60_000)
                .setAutoCancel(true)
                .build()
            runCatching { NotificationManagerCompat.from(context).notify(5, n) }
        }
    }
}
