package com.sonnik.pin.engine

/** Английские тексты защиты: пароль на общий файл (шифрование) и блокировка приложения. */
internal object EnSecurity {
    val map: Map<String, String> = mapOf(
        "Пароль короче {0} знаков" to "The password is shorter than {0} characters",
        "Неверный пароль к общему файлу" to "Wrong password for the shared file",
        "Общий файл защищён паролем, но не читается: испорчен или записан не полностью" to "The shared file is password-protected, but cannot be read: it is corrupt or was not written completely",

        // Замок приложения (телефон).
        "Защита" to "Security",
        "Блокировка при открытии" to "Lock on open",
        "При возвращении в Pin — отпечаток, лицо или PIN телефона" to "When you return to Pin: fingerprint, face or the phone's PIN",
        "На телефоне не задан PIN, ключ или пароль — задайте его в настройках Android" to "This phone has no PIN, pattern or password — set one in Android settings",
        "Pin заблокирован" to "Pin is locked",
        "Откройте отпечатком, лицом или PIN телефона" to "Unlock with your fingerprint, face or the phone's PIN",
        "Открыть" to "Unlock",
        "Система не показала подтверждение" to "The system could not show the confirmation",
    )
}
