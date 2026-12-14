package com.sonnik.pin.desktop

import com.sonnik.pin.data.SecretArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Пароль общего файла: проверка полей окна — общая с телефоном ([SecretArchive.passwordProblem]) — и чтение без хранилища. */
class SharedFilePasswordTest {
    private val mismatch = "Пароли не совпадают"
    private val short = "Пароль короче 8 знаков"

    @Test
    fun `новый пароль — дважды одинаковый и не короче восьми`() {
        assertEquals(short, SecretArchive.passwordProblem(password = "пароль", repeat = "пароль", hasPassword = false))
        assertEquals(mismatch, SecretArchive.passwordProblem(password = "пароль-длинный", repeat = "пароль-длинный2", hasPassword = false))
        assertNull(SecretArchive.passwordProblem(password = "пароль-длинный", repeat = "пароль-длинный", hasPassword = false))
    }

    @Test
    fun `когда пароль задан, пустое поле его убирает, а новый меняет по тем же правилам`() {
        assertNull("пустое поле — убрать пароль", SecretArchive.passwordProblem(password = "", repeat = "", hasPassword = true))
        assertEquals(mismatch, SecretArchive.passwordProblem(password = "другой-пароль", repeat = "", hasPassword = true))
        assertEquals(short, SecretArchive.passwordProblem(password = "коротко", repeat = "коротко", hasPassword = true))
        assertNull(SecretArchive.passwordProblem(password = "другой-пароль", repeat = "другой-пароль", hasPassword = true))
        assertEquals("без пароля пустое поле не сохраняют", short, SecretArchive.passwordProblem(password = "", repeat = "", hasPassword = false))
    }

    @Test
    fun `без хранилища секретов пароля нет — его попросят задать заново, а не падать при чтении`() {
        // На Linux (сервер сборки) защиты учётной записи нет: PowerShell не запускается — честное «пусто».
        if (!System.getProperty("os.name").startsWith("Windows")) assertNull(SharedFilePassword.get())
    }
}
