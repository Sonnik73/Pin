package com.sonnik.pin.engine

/** Английские тексты защиты: пароль на общий файл (шифрование) и блокировка приложения. */
internal object EnSecurity {
    val map: Map<String, String> = mapOf(
        "Пароль короче {0} знаков" to "The password is shorter than {0} characters",
        "Неверный пароль к общему файлу" to "Wrong password for the shared file",
        "Общий файл защищён паролем, но не читается: испорчен или записан не полностью" to "The shared file is password-protected, but cannot be read: it is corrupt or was not written completely",
    )
}
