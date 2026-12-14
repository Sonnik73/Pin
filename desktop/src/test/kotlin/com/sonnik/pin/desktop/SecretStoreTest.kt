package com.sonnik.pin.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Секреты этого компьютера: защита учётной записи Windows работает с любыми символами, а повреждённое значение — «пусто». */
class SecretStoreTest {
    private val onWindows = System.getProperty("os.name").startsWith("Windows") && System.getenv("SystemRoot") != null

    @Test
    fun `секрет закрывается защитой учётной записи и раскрывается тем же пользователем`() {
        assumeTrue("нужны Windows и PowerShell", onWindows)
        val name = "test-${System.nanoTime()}"
        try {
            val secret = "пароль Пина №42 — с кавычкой \" и переносом\nвторая строка"
            assertNull(DesktopSecretStore.get(name))
            DesktopSecretStore.put(name, secret)
            assertEquals(secret, DesktopSecretStore.get(name))
            DesktopSecretStore.put(name, "другой")
            assertEquals("другой", DesktopSecretStore.get(name))
            DesktopSecretStore.put(name, null)
            assertNull(DesktopSecretStore.get(name))
        } finally {
            DesktopSecretStore.put(name, null)
        }
    }

    @Test
    fun `защита не открывает то, что не закрывала`() {
        assumeTrue("нужны Windows и PowerShell", onWindows)
        assertNull(DesktopSecretStore.protect("это не закрытое значение", encrypt = false))
        val closed = DesktopSecretStore.protect("секрет", encrypt = true)
        if (closed != null) assertEquals("секрет", DesktopSecretStore.protect(closed, encrypt = false))
    }
}
