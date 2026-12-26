package com.sonnik.pin.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sonnik.pin.PinApp
import com.sonnik.pin.widget.TodayWidget
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Будильник уведомлений и кнопка «Готово» в напоминании. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as PinApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    ACTION_DONE -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                        val key = intent.getStringExtra(EXTRA_REVISION) ?: return@let
                        app.repository.setDone(id, true, expected = key)
                    }
                    ACTION_HABIT -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                        Notifier.cancel(context, id)
                        val day = intent.getLongExtra(EXTRA_DAY, Long.MIN_VALUE).takeIf { it != Long.MIN_VALUE }
                            ?: app.repository.logicalDay().today()
                        app.repository.markHabit(id, day)
                    }
                    ACTION_SNOOZE -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                        val key = intent.getStringExtra(EXTRA_REVISION) ?: return@let
                        val minutes = intent.getIntExtra(EXTRA_MINUTES, 15)
                        app.repository.snooze(id, app.repository.now() + minutes * 60_000L, expected = key)
                    }
                    // Для уже показанных уведомлений старой версии. Новые открывают окно Pin.
                    ACTION_TOMORROW -> intent.getStringExtra(EXTRA_ID)?.let { id ->
                        val key = intent.getStringExtra(EXTRA_REVISION) ?: return@let
                        val reason = androidx.core.app.RemoteInput.getResultsFromIntent(intent)
                            ?.getCharSequence(MOVE_REASON)?.toString()?.trim().orEmpty()
                        app.repository.reschedule(id, app.repository.logicalDay().today() + 1, expected = key, reason = reason)
                    }
                    else -> {
                        Notifier.deliver(context, app.repository)
                        // Будильник ставится и на границу дня — заодно обновить виджет.
                        TodayWidget.refresh(context, app.repository)
                        com.sonnik.pin.widget.CalendarWidget.refresh(context, app.repository)
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_FIRE = "com.sonnik.pin.action.FIRE"
        const val ACTION_DONE = "com.sonnik.pin.action.DONE"
        const val ACTION_SNOOZE = "com.sonnik.pin.action.SNOOZE"
        const val MOVE_REASON = "move_reason"
        const val ACTION_TOMORROW = "com.sonnik.pin.action.TOMORROW"
        const val ACTION_HABIT = "com.sonnik.pin.action.HABIT"
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_DAY = "day"
        const val EXTRA_REVISION = "task_revision"
        const val EXTRA_ID = "id"
    }
}

/**
 * После перезагрузки, обновления и смены времени будильник надо поставить заново. Приёмник получает системные
 * широковещательные сообщения; чужое действие (явным намерением прислал кто угодно) не исполняется.
 */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in ACTIONS) return
        val app = context.applicationContext as PinApp
        val pending = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                Notifier.deliver(context, app.repository)
                // Фокус-таймер: будильник конца фазы очищается при перезагрузке и замене пакета, а при переводе часов сдвигается.
                if (app.focus.restore()) com.sonnik.pin.focus.FocusReceiver.notifyBreak(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
        )
    }
}

/** Extras не входят в сравнение PendingIntent. У каждого повтора должен быть свой Intent. */
internal fun Intent.forTask(id: String, revision: String): Intent =
    setData(android.net.Uri.Builder().scheme("pin").authority("task").appendPath(id).appendPath(revision).build())
        .putExtra(AlarmReceiver.EXTRA_ID, id)
        .putExtra(AlarmReceiver.EXTRA_REVISION, revision)
