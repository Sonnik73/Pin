package com.sonnik.pin.widget

import android.content.ComponentCallbacks
import android.content.res.Configuration

/**
 * День и ночь по системе — смена ночного бита конфигурации. Цвета виджетов зашиты в `RemoteViews` числами при отрисовке:
 * системные `values-night` их не пересчитывают, и при теме «как в системе» виджет оставался светлым ночью (и наоборот)
 * до следующего открытия приложения. [flipped] зовут на каждую смену — по нему виджеты перерисовывают.
 * Первый вызов только запоминает текущий режим (при старте процесса виджеты и так рисуются заново).
 */
internal class NightModeTracker(private val flipped: () -> Unit) : ComponentCallbacks {
    private var night = -1

    /** Ночной бит новой конфигурации ([Configuration.UI_MODE_NIGHT_MASK]); true — он сменился не в первый раз. */
    fun update(uiMode: Int): Boolean {
        val mode = uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (mode == night) return false
        val first = night == -1
        night = mode
        if (!first) flipped()
        return !first
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        update(newConfig.uiMode)
    }

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {}
}
