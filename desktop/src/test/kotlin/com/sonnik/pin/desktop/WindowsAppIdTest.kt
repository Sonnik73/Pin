package com.sonnik.pin.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

class WindowsAppIdTest {
    @Test
    fun `идентификатор закреплённого Pin не зависит от версии`() {
        assertEquals("Sonnik.Pin", WINDOWS_APP_ID)
    }

    @Test
    fun `процесс представляется оболочке на Windows и пропускает вызов на других платформах`() {
        assertEquals(System.getProperty("os.name").startsWith("Windows"), setWindowsAppId())
    }
}
