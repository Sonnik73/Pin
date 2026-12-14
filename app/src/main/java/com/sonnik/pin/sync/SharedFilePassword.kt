package com.sonnik.pin.sync

import android.content.Context
import com.sonnik.pin.data.SecretStore
import com.sonnik.pin.data.SharedFileSecret

/**
 * Пароль общего файла `Pin.zip` на этом телефоне — под ключом хранилища ключей Android ([KeystoreSecretStore]). Заданный
 * пароль закрывает файл шифром при каждом сохранении; тот же пароль вводят на остальных устройствах.
 * Убранный пароль телефон помнит, пока синхронизация не прочтёт открытый файл ([forget]).
 */
class SharedFilePassword(context: Context) : SharedFileSecret {
    /** Хранилище секретов телефона: пароль лежит в нём под именем [NAME]. */
    val store: SecretStore = KeystoreSecretStore(context)
    private val prefs = context.getSharedPreferences("shared_file", Context.MODE_PRIVATE)

    override fun password(): String? = store.get(NAME)

    override fun encrypt(): Boolean = prefs.getBoolean(KEY_ENCRYPT, false)

    override fun set(password: String) {
        store.put(NAME, password)
        prefs.edit().putBoolean(KEY_ENCRYPT, true).apply()
    }

    override fun remove() {
        prefs.edit().putBoolean(KEY_ENCRYPT, false).apply()
    }

    override fun forget() {
        // Зовётся при каждом чтении открытого файла: без сохранённого пароля ничего не делать.
        if (!encrypt() && store.get(NAME) != null) store.put(NAME, null)
    }

    companion object {
        const val NAME = "shared-file-password"
        private const val KEY_ENCRYPT = "encrypt"
    }
}
