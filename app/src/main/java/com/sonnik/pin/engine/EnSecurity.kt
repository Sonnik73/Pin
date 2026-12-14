package com.sonnik.pin.engine

/** Английские тексты защиты: пароль на общий файл (шифрование) и блокировка приложения. */
internal object EnSecurity {
    val map: Map<String, String> = mapOf(
        "Пароль короче {0} знаков" to "The password is shorter than {0} characters",
        "Неверный пароль к общему файлу" to "Wrong password for the shared file",
        "Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»" to "Wrong password for the shared file — change it in Settings, section Security",
        "Общий файл защищён паролем — введите его в настройках, в разделе «Защита»" to "The shared file is password-protected — enter its password in Settings, section Security",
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

        // Пароль на общий файл Pin.zip (телефон и Windows).
        "Пароль на общий файл" to "Shared file password",
        "Пароль задан: Pin.zip закрыт шифром при сохранении" to "Password set: Pin.zip is encrypted when saved",
        "Пароль не задан: Pin.zip лежит открытым" to "No password: Pin.zip is stored unencrypted",
        "С паролем Pin.zip закрывается шифром при каждом сохранении — открыть его без пароля нельзя, даже сняв копию с Диска. Тот же пароль введите на каждом телефоне и компьютере, где открыт этот файл. Забытый пароль восстановить нельзя." to
            "With a password, Pin.zip is encrypted on every save — it cannot be opened without the password, not even from a copy taken off Drive. Enter the same password on every phone and computer where this file is opened. A forgotten password cannot be recovered.",
        "Pin.zip закрывается шифром при каждом сохранении. Тот же пароль введите на каждом телефоне и компьютере, где открыт этот файл. Забытый пароль восстановить нельзя." to
            "Pin.zip is encrypted on every save. Enter the same password on every phone and computer where this file is opened. A forgotten password cannot be recovered.",
        "Задать…" to "Set…",
        "Сменить…" to "Change…",
        "Новый пароль" to "New password",
        "Ещё раз" to "Repeat",
        "Показать пароль" to "Show password",
        "Пароли не совпадают" to "The passwords do not match",
        "Оставьте пустым, чтобы убрать пароль" to "Leave empty to remove the password",
        "Сохранить" to "Save",
        "Отмена" to "Cancel",
        "Не удалось сохранить пароль" to "Could not save the password",
    )
}
