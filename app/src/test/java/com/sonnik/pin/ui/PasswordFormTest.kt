package com.sonnik.pin.ui

import com.sonnik.pin.data.MemorySharedFileSecret
import com.sonnik.pin.data.SharedFileSecret
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Окно пароля на общий файл — логика без экрана (поля ввода в диалоге тестовая среда не успокаивает): короткий и
 * несовпадающий пароль не сохраняется, верный уходит на устройство, пустое поле убирает заданный пароль (устройство
 * помнит его, пока общий файл не станет открытым), а когда устройство не принимает секрет, пароль открытым текстом
 * не хранят.
 */
class PasswordFormTest {
    private val mismatch = "Пароли не совпадают"
    private val short = "Пароль короче 8 знаков"
    private var saved = 0
    private val failures = mutableListOf<String>()

    private fun form(hasPassword: Boolean, target: SharedFileSecret? = MemorySharedFileSecret()) =
        PasswordForm(hasPassword, target, onSaved = { saved++ }, onFailure = { failures += it })

    @Test
    fun `новый пароль — дважды одинаковый и не короче восьми`() {
        val form = form(hasPassword = false)
        assertEquals(short, form.problem)
        form.password = "пароль-длинный"
        assertEquals(mismatch, form.problem)
        form.repeat = "пароль-длинный2"
        assertEquals(mismatch, form.problem)
        form.repeat = "пароль-длинный"
        assertNull(form.problem)
    }

    @Test
    fun `верный пароль уходит на устройство, и окно закрывается`() {
        val secret = MemorySharedFileSecret()
        val form = form(hasPassword = false, secret)
        form.password = "пароль-длинный"
        form.repeat = "пароль-длинный"
        form.save()
        assertEquals("пароль-длинный", secret.password())
        assertTrue("с этого момента общий файл закрывается шифром", secret.encrypt())
        assertEquals(1, saved)
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `неверный пароль не сохраняет и окно не закрывает`() {
        val secret = MemorySharedFileSecret()
        val form = form(hasPassword = false, secret)
        form.password = "пароль"
        form.repeat = "пароль"
        form.save()
        assertNull(secret.password())
        assertFalse(secret.encrypt())
        assertEquals(0, saved)
    }

    @Test
    fun `когда пароль задан, пустое поле его убирает — но устройство помнит его, пока файл закрыт`() {
        val secret = MemorySharedFileSecret().apply { set("прежний-пароль") }
        val form = form(hasPassword = true, secret)
        assertNull("пустое поле — убрать пароль", form.problem)
        form.password = "другой-пароль"
        assertEquals(mismatch, form.problem)
        form.repeat = "другой-пароль"
        assertNull(form.problem)
        form.save()
        assertEquals("другой-пароль", secret.password())
        assertTrue(secret.encrypt())
        form.password = ""
        form.repeat = ""
        form.save()
        assertFalse("пароль убран: общий файл больше не закрывается шифром", secret.encrypt())
        assertEquals("а сам пароль устройство помнит — им ещё раскрыть файл на Диске", "другой-пароль", secret.password())
        secret.forget()
        assertNull("общий файл стал открытым — пароль забыт", secret.password())
        assertEquals(2, saved)
        assertEquals("без пароля пустое поле не сохраняют", short, form(hasPassword = false).apply { password = ""; repeat = "" }.problem)
    }

    @Test
    fun `устройство не принимает секрет — сообщение, пароль открытым текстом не хранят`() {
        val refusing = object : SharedFileSecret {
            override fun password(): String? = null
            override fun encrypt(): Boolean = false
            override fun set(password: String) = throw IllegalStateException("хранилище ключей недоступно")
            override fun remove() = throw IllegalStateException("хранилище ключей недоступно")
            override fun forget() = Unit
        }
        val form = form(hasPassword = false, refusing)
        form.password = "пароль-длинный"
        form.repeat = "пароль-длинный"
        form.save()
        assertEquals(listOf("Не удалось сохранить пароль"), failures)
        assertEquals("окно остаётся открытым", 0, saved)
    }
}
