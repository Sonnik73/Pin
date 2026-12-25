package com.sonnik.pin.widget

import com.sonnik.pin.engine.reminderKey
import com.sonnik.pin.notify.forTask
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.sonnik.pin.PinApp
import com.sonnik.pin.R
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TodayBoard
import com.sonnik.pin.notify.AlarmReceiver
import com.sonnik.pin.notify.Notifier
import com.sonnik.pin.ui.QuickAddActivity
import com.sonnik.pin.engine.tr

/** Строка виджета. */
data class WidgetLine(val id: String, val title: String, val meta: String, val rolled: Boolean)

/** Что показать в виджете: открытые задачи дня (перенесённые сверху) и сколько не поместилось. */
fun widgetLines(board: TodayBoard, limit: Int): Pair<List<WidgetLine>, Int> {
    val open: List<TaskSnapshot> = board.rolledOver + board.today
    val lines = open.take(limit).map { t ->
        val meta = buildList {
            t.timeMinutes?.let { add(RuText.time(it)) }
            if (t.rollovers > 0) add("↷${t.rollovers}")
        }.joinToString(" · ")
        WidgetLine(t.id, t.title, meta, t.rollovers > 0)
    }
    return lines to (open.size - lines.size).coerceAtLeast(0)
}

/** Виджет «Сегодня»: задачи дня, отметка кружком, «+» — быстрое добавление. */
class TodayWidget : AppWidgetProvider() {
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, newOptions: android.os.Bundle) {
        // Размер виджета поменяли — пересчитать шрифт и сколько задач помещается.
        onUpdate(context, manager, intArrayOf(id))
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // В очереди виджетов: ошибка рисования не роняет процесс, броадкаст отпускается всегда.
        val pending = goAsync()
        widgetQueue.post(pending::finish) { render(context, (context.applicationContext as PinApp).repository, manager, ids) }
    }

    companion object {

        /** Перерисовать все виджеты (после изменения данных и на границе дня). */
        suspend fun refresh(context: Context, repo: PinRepository) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
            // В общей очереди с рисованием из броадкастов: по одному за раз.
            if (ids.isNotEmpty()) widgetQueue.draw { render(context, repo, manager, ids) }
        }

        private suspend fun render(context: Context, repo: PinRepository, manager: AppWidgetManager, ids: IntArray) {
            repo.rollover()
            val today = repo.logicalDay().today()
            val open = repo.openDated().filter { !it.disabled }.mapNotNull { it.toSnapshot() }
            val keys = open.associate { it.id to it.reminderKey }
            val board = TodayBoard.build(open, today, doneDayOf = { null })
            val (holidays, notices) = repo.occasionNotices(today)
            val event = (holidays + notices.map { com.sonnik.pin.engine.Occasions.describe(it) }).firstOrNull()
            val doneCount = repo.doneCount(today)
            // У каждого виджета свой размер — свой шрифт и своё число строк.
            for (id in ids) {
                manager.updateAppWidget(
                    id,
                    sizedViews(manager, id) { width, height ->
                        val sizes = TodaySizes.of(width, height, hasEvent = event != null)
                        val (lines, more) = widgetLines(board, sizes.rows)
                        buildViews(context, today, board.openCount, lines, more, event, sizes, doneCount = doneCount, keys = keys)
                    },
                )
            }
        }

        /** Разметка виджета — отдельно от данных, чтобы рисовать её в скриншот-тесте. */
        fun buildViews(
            context: Context,
            today: Long,
            openCount: Int,
            lines: List<WidgetLine>,
            more: Int,
            event: String?,
            sizes: TodaySizes = TodaySizes.of(320, 300, event != null),
            colors: WidgetColors = WidgetColors.current(context),
            doneCount: Int = 0,
            keys: Map<String, String> = emptyMap(),
        ): RemoteViews {
            val sp = android.util.TypedValue.COMPLEX_UNIT_SP
            val views = RemoteViews(context.packageName, R.layout.widget_today)
            views.setInt(R.id.widget_bg, "setImageAlpha", WidgetLook.alpha(context))
            // Цвета выбранной темы приложения.
            views.setInt(R.id.widget_bg, "setColorFilter", colors.background)
            views.setTextColor(R.id.widget_title, colors.text)
            views.setTextColor(R.id.widget_count, colors.second)
            views.setTextColor(R.id.widget_event, colors.second)
            views.setTextColor(R.id.widget_footer, colors.muted)
            // Тонкая полоска «выполнено из запланированного»: зелёная, под палитру красится с Android 12.
            val total = openCount + doneCount
            views.setProgressBar(R.id.widget_progress, total.coerceAtLeast(1), doneCount, false)
            views.setViewVisibility(R.id.widget_progress, if (total > 0) View.VISIBLE else View.GONE)
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                views.setColorStateList(R.id.widget_progress, "setProgressTintList", android.content.res.ColorStateList.valueOf(colors.done))
                views.setColorStateList(R.id.widget_progress, "setProgressBackgroundTintList", android.content.res.ColorStateList.valueOf(colors.muted))
            }
            tintBackground(views, R.id.widget_add, colors.accent)
            // «+» на акцентной кнопке: на светлых акцентах («Киберпанк») — тёмный, иначе белый.
            views.setTextColor(R.id.widget_add, colors.onAccent)
            views.setTextViewTextSize(R.id.widget_title, sp, sizes.title)
            views.setTextViewTextSize(R.id.widget_count, sp, sizes.title)
            views.setTextViewTextSize(R.id.widget_event, sp, sizes.meta)
            views.setTextViewTextSize(R.id.widget_footer, sp, sizes.meta)
            views.setTextViewText(R.id.widget_title, RuText.headline(today))
            views.setTextViewText(R.id.widget_count, if (openCount == 0) "" else openCount.toString())
            views.setOnClickPendingIntent(R.id.widget_header, openApp(context))
            views.setOnClickPendingIntent(R.id.widget_add, quickAdd(context))
            views.removeAllViews(R.id.widget_rows)
            for (line in lines) {
                val row = RemoteViews(context.packageName, R.layout.widget_row)
                row.setTextViewText(R.id.row_title, line.title)
                row.setTextViewTextSize(R.id.row_title, sp, sizes.text)
                row.setTextViewTextSize(R.id.row_meta, sp, sizes.meta)
                row.setTextViewTextSize(R.id.row_check, sp, sizes.check)
                row.setTextViewText(R.id.row_meta, line.meta)
                row.setViewVisibility(R.id.row_meta, if (line.meta.isEmpty()) View.GONE else View.VISIBLE)
                row.setTextColor(R.id.row_meta, if (line.rolled) colors.second else colors.muted)
                row.setTextColor(R.id.row_title, colors.text)
                row.setTextColor(R.id.row_check, colors.accent)
                row.setOnClickPendingIntent(R.id.row_check, markDone(context, line.id, keys[line.id].orEmpty()))
                row.setOnClickPendingIntent(R.id.row_title, openApp(context))
                views.addView(R.id.widget_rows, row)
            }
            val footer = when {
                lines.isEmpty() -> tr("На сегодня всё 📌")
                more > 0 -> tr("и ещё {0}", more)
                else -> ""
            }
            views.setTextViewText(R.id.widget_footer, footer)
            views.setViewVisibility(R.id.widget_footer, if (footer.isEmpty()) View.GONE else View.VISIBLE)
            views.setTextViewText(R.id.widget_event, event ?: "")
            views.setViewVisibility(R.id.widget_event, if (event == null) View.GONE else View.VISIBLE)
            return views
        }

        /** Открыть приложение тем же компонентом, что и рабочий стол (включённый алиас значка) — иначе вставал второй экземпляр окна. */
        private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            1,
            com.sonnik.pin.ui.LauncherIcon.launchIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun quickAdd(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            2,
            Intent(context, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        private fun markDone(context: Context, taskId: String, key: String): PendingIntent = PendingIntent.getBroadcast(
            context,
            Notifier.notificationId(taskId) + 1,
            Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_DONE).forTask(taskId, key),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}

/**
 * Шрифт виджета «Сегодня» под его размер и сколько строк задач помещается по высоте.
 * Чистая функция — проверяется тестом.
 */
data class TodaySizes(val text: Float, val meta: Float, val title: Float, val check: Float, val rows: Int) {
    companion object {
        fun of(widthDp: Int, heightDp: Int, hasEvent: Boolean): TodaySizes {
            val text = minOf(widthDp / 20f, heightDp / 11f).coerceIn(14f, 21f)
            val meta = (text * 0.85f).coerceIn(12f, 18f)
            // Высота строки ≈ 2,5 размера шрифта; поля, заголовок, событие и подпись внизу — сверху и снизу.
            val reserved = 24f + text * 2.6f + (if (hasEvent) meta * 1.6f else 0f) + meta * 1.6f
            val rows = ((heightDp - reserved) / (text * 2.5f)).toInt().coerceIn(1, 10)
            return TodaySizes(text = text, meta = meta, title = (text * 1.07f).coerceIn(15f, 22f), check = (text * 1.4f).coerceIn(20f, 28f), rows = rows)
        }
    }
}

/** Перекрасить фон-кружок кнопки (только Android 12+, раньше остаётся цвет из ресурсов). */
internal fun tintBackground(views: RemoteViews, id: Int, color: Int) {
    if (android.os.Build.VERSION.SDK_INT >= 31) {
        views.setColorStateList(id, "setBackgroundTintList", android.content.res.ColorStateList.valueOf(color))
    }
}
