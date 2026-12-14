package com.sonnik.pin.desktop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Автозапуск: Диспетчер задач выключает программу пометкой в StartupApproved, не трогая строку в Run. Разбор ответа `reg`,
 * смысл пометки и три состояния — чистые функции; сам реестр в тестах не трогают.
 */
class AutostartTest {
    /** Двенадцать нулевых байтов, как пишет Windows, с первым байтом [first]. */
    private fun bytes(first: Int) = ByteArray(12).also { it[0] = first.toByte() }

    @Test
    fun `ответ reg на двоичное значение разбирается в байты, ошибки и мусор — пусто`() {
        val disabled = "\nHKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\StartupApproved\\Run\n    Pin    REG_BINARY    030000000000000000000000\n\n"
        assertArrayEquals(bytes(3), parseRegBinary(disabled))
        assertArrayEquals("заглавные шестнадцатичные цифры", bytes(2), parseRegBinary("    Pin    REG_BINARY    020000000000000000000000"))
        assertArrayEquals(bytes(6), parseRegBinary("    Pin    REG_BINARY    060000000000000000000000"))
        // Значения нет — reg пишет об ошибке словами (по-русски в cp866 читается кракозябрами, по-английски — текстом).
        assertNull(parseRegBinary("ERROR: The system was unable to find the specified registry key or value."))
        assertNull(parseRegBinary(""))
        assertNull("не двоичное значение", parseRegBinary("    Pin    REG_SZ    C:\\Pin\\Pin.exe --tray"))
        assertNull("после REG_BINARY не числа", parseRegBinary("    Pin    REG_BINARY    включено"))
        // Не только первый байт: остальные байты (время пометки) тоже в ответе.
        assertArrayEquals(byteArrayOf(3, 0, 0, 0) + ByteArray(8) { -1 }, parseRegBinary("    Pin    REG_BINARY    03000000FFFFFFFFFFFFFFFF"))
    }

    @Test
    fun `пометка Диспетчера задач — 02 и 06 включено, 03 выключено, нет значения — включено`() {
        assertTrue(startupApproved(bytes(2)))
        assertTrue(startupApproved(bytes(6)))
        assertFalse("выключено в Диспетчере задач", startupApproved(bytes(3)))
        assertTrue("Windows ничего не отмечала — строка из Run запускается", startupApproved(null))
        assertTrue("незнакомый байт не считается запретом", startupApproved(bytes(7)))
        assertTrue("пустое значение", startupApproved(ByteArray(0)))
    }

    @Test
    fun `три состояния — по строке в Run и пометке`() {
        assertEquals(Autostart.State.ON, autostartState(Autostart.Registry(run = true, approved = null)))
        assertEquals(Autostart.State.ON, autostartState(Autostart.Registry(run = true, approved = bytes(2))))
        assertEquals(Autostart.State.ON, autostartState(Autostart.Registry(run = true, approved = bytes(6))))
        assertEquals(Autostart.State.OFF_IN_TASK_MANAGER, autostartState(Autostart.Registry(run = true, approved = bytes(3))))
        assertEquals("строки в Run нет — не задано", Autostart.State.NOT_SET, autostartState(Autostart.Registry(run = false, approved = null)))
        assertEquals("что бы ни писал Диспетчер", Autostart.State.NOT_SET, autostartState(Autostart.Registry(run = false, approved = bytes(3))))
    }

    @Test
    fun `reg запускают по полному пути`() {
        assertEquals("C:\\Windows\\System32\\reg.exe", regExe("C:\\Windows"))
        assertEquals("C:\\Windows\\System32\\reg.exe", regExe("C:\\Windows\\"))
        assertEquals("C:\\Windows\\System32\\reg.exe", regExe("C:\\Windows/"))
        assertEquals("переменной нет — как раньше, по имени", "reg", regExe(null))
        assertEquals("reg", regExe(""))
        assertEquals("reg", regExe("   "))
    }
}
