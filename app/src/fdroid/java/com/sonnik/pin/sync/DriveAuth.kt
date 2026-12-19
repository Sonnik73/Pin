package com.sonnik.pin.sync

import android.content.Context

// Вариант без Google Play Services. Даже восстановленное задание не получит токен.
internal object DriveAuth {
    fun tokenBlocking(context: Context): String = throw NeedsSignInException()
}
