package com.sonnik.pin.desktop

import com.sonnik.pin.data.SecretStore
import java.util.concurrent.TimeUnit
import java.util.prefs.Preferences

/**
 * Секреты этого компьютера — под защитой учётной записи Windows (DPAPI, «текущий пользователь»): раскрыть может только тот же
 * пользователь на этом же компьютере, в реестре лежат только закрытые данные. Закрывает и раскрывает PowerShell
 * (`System.Security.Cryptography.ProtectedData`); он медленный (~полсекунды), поэтому зовётся редко — при старте и при смене
 * секрета, и не в потоке интерфейса.
 */
object DesktopSecretStore : SecretStore {
    /** Пароль общего файла `Pin.zip`. */
    const val SHARED_FILE_PASSWORD = "shared-file-password"

    private val prefs = Preferences.userRoot().node("com/sonnik/pin/secrets")

    override fun get(name: String): String? {
        val sealed = runCatching { prefs.get(name, null) }.getOrNull() ?: return null
        val opened = runCatching { protect(sealed, encrypt = false) }.getOrNull()
        if (opened == null) damaged(name)
        return opened
    }

    override fun put(name: String, value: String?) {
        if (value == null) {
            runCatching { prefs.remove(name); prefs.flush() }
            return
        }
        val sealed = runCatching { protect(value, encrypt = true) }.getOrNull()
            ?: throw IllegalStateException("Windows не закрыла секрет защитой учётной записи")
        runCatching { prefs.put(name, sealed); prefs.flush() }
    }

    /** Закрытое значение больше не раскрыть (другой пользователь, повреждённые данные) — убрать его и ответить «пусто». */
    private fun damaged(name: String) {
        runCatching { prefs.remove(name); prefs.flush() }
    }

    /**
     * DPAPI через PowerShell. Секрет идёт переменной окружения, а не параметром командной строки: командную строку процесса
     * видят другие программы. null — не вышло.
     */
    internal fun protect(text: String, encrypt: Boolean): String? {
        val process = ProcessBuilder(
            Updater.powershell(), "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned", "-Command",
            if (encrypt) ENCRYPT else DECRYPT,
        ).apply {
            environment()["PIN_SECRET"] = text
            redirectErrorStream(true)
        }.start()
        return try {
            val output = process.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            if (!process.waitFor(WAIT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                null
            } else {
                output.trim().takeIf { it.isNotEmpty() && process.exitValue() == 0 }
            }
        } finally {
            process.destroyForcibly()
        }
    }

    private const val WAIT_SECONDS = 30L

    private const val ENCRYPT =
        "Add-Type -AssemblyName System.Security; [Console]::OutputEncoding = [Text.Encoding]::UTF8; " +
            "\$b = [Text.Encoding]::UTF8.GetBytes(\$env:PIN_SECRET); " +
            "[Convert]::ToBase64String([Security.Cryptography.ProtectedData]::Protect(\$b, \$null, 'CurrentUser'))"

    private const val DECRYPT =
        "Add-Type -AssemblyName System.Security; [Console]::OutputEncoding = [Text.Encoding]::UTF8; " +
            "\$b = [Convert]::FromBase64String(\$env:PIN_SECRET); " +
            "[Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect(\$b, \$null, 'CurrentUser'))"
}
