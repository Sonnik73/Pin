package com.sonnik.pin.sync

import android.content.Context
import com.sonnik.pin.data.SecretStore

/**
 * Пароль общего файла `Pin.zip` на этом телефоне — под ключом хранилища ключей Android ([KeystoreSecretStore]). Заданный
 * пароль закрывает файл шифром при каждом сохранении; тот же пароль вводят на остальных устройствах.
 */
class SharedFilePassword(context: Context) {
    /** Хранилище секретов телефона: пароль лежит в нём под именем [NAME]. */
    val store: SecretStore = KeystoreSecretStore(context)

    /** Пароль или null — не задан (либо ключ хранилища недоступен: тогда пароль попросят задать заново). */
    fun get(): String? = store.get(NAME)

    /** Задать или убрать (null). Хранилище ключей недоступно — [IllegalStateException], прежний пароль остаётся. */
    fun set(value: String?) = store.put(NAME, value)

    companion object {
        const val NAME = "shared-file-password"
    }
}
