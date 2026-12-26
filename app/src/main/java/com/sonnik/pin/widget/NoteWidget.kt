package com.sonnik.pin.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.sonnik.pin.R
import com.sonnik.pin.ui.QuickAddActivity

class NoteWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = RemoteViews(context.packageName, R.layout.note_widget)
        views.setOnClickPendingIntent(R.id.note_add, open(context))
        manager.updateAppWidget(ids, views)
    }

    companion object {
        fun open(context: Context): PendingIntent = PendingIntent.getActivity(
            context, 139, Intent(context, QuickAddActivity::class.java).putExtra("quick_note", true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }
}
