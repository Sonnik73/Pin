package com.sonnik.pin.ui

import android.os.Looper
import org.junit.Assert.fail
import org.robolectric.Shadows.shadowOf

/**
 * Подождать условие, гоняя главную очередь: работу модели окна и подписки на данные исполняет главный поток.
 * Как `await` в [LaunchIntentTest] и `EntryListTest`, — для тестов без экрана.
 */
internal fun awaitMain(what: String, timeoutMs: Long = 15_000, cond: () -> Boolean) {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (!cond()) {
        shadowOf(Looper.getMainLooper()).idle()
        if (System.currentTimeMillis() > deadline) fail("не дождался: $what")
        Thread.sleep(20)
    }
}
