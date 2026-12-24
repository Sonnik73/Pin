package com.sonnik.pin.widget

import android.content.Context

/** Заливка обоих виджетов и отдельный рисунок календаря сохраняются только на этом устройстве. */
object WidgetLook {
    private const val PREFS = "widgets"
    private const val KEY_OPACITY = "opacity"
    private const val KEY_CALENDAR_ART = "calendar_art"
    private const val KEY_CALENDAR_TRANSPARENCY = "calendar_art_transparency"
    const val DEFAULT_OPACITY = 95

    fun opacity(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_OPACITY, DEFAULT_OPACITY).coerceIn(0, 100)

    fun setOpacity(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_OPACITY, percent.coerceIn(0, 100)).apply()
    }

    /** 0–255 для ImageView.setImageAlpha. */
    fun alpha(context: Context): Int = opacity(context) * 255 / 100

    fun calendarArtworkEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_CALENDAR_ART, true)

    fun setCalendarArtworkEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_CALENDAR_ART, enabled).apply()
    }

    fun calendarArtworkTransparency(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_CALENDAR_TRANSPARENCY, 55).coerceIn(0, 100)

    fun setCalendarArtworkTransparency(context: Context, percent: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt(KEY_CALENDAR_TRANSPARENCY, percent.coerceIn(0, 100)).apply()
    }

    fun calendarArtworkAlpha(context: Context): Int =
        if (calendarArtworkEnabled(context)) (100 - calendarArtworkTransparency(context)) * 255 / 100 else 0
}
