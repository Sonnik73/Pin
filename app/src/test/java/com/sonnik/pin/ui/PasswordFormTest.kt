package com.sonnik.pin.ui

import com.sonnik.pin.data.MemorySecretStore
import com.sonnik.pin.data.SecretStore
import com.sonnik.pin.sync.SharedFilePassword
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Окно пароля на общий файл — логика без экрана (поля ввода в диалоге тестовая среда не успокаивает): короткий и
 * несовпадающий пароль не сохраняется, верный уходит в хранилище устройства, пустое поле убирает заданный пароль,
 * а без хранилища ключей пароль открытым текстом не хранят.
 */
class PasswordFormTest {
    private val mismatch = "Пароли не совпадают"
    private val short = "Пароль короче 8 знаков"
    private var saved = 0
    private val failures = mutableListOf<String>()

    private fun form(hasPassword: Boolean, store: SecretStore? = MemorySecretStore()) =
        PasswordForm(hasPassword, store, onSaved = { saved++ }, onFailure = { failures += it })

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
    fun `верный пароль уходит в хранилище устройства, и окно закрывается`() {
        val store = MemorySecretStore()
        val form = form(hasPassword = false, store)
        form.password = "пароль-длинный"
        form.repeat = "пароль-длинный"
        form.save()
        assertEquals("пароль-длинный", store.get(SharedFilePassword.NAME))
        assertEquals(1, saved)
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `неверный пароль не сохраняет и окно не закрывает`() {
        val store = MemorySecretStore()
        val form = form(hasPassword = false, store)
        form.password = "пароль"
        form.repeat = "пароль"
        form.save()
        assertNull(store.get(SharedFilePassword.NAME))
        assertEquals(0, saved)
    }

    @Test
    fun `когда пароль задан, пустое поле его убирает, а новый меняет по тем же правилам`() {
        val store = MemorySecretStore().apply { put(SharedFilePassword.NAME, "прежний-пароль") }
        val form = form(hasPassword = true, store)
        assertNull("пустое поле — убрать пароль", form.problem)
        form.password = "другой-пароль"
        assertEquals(mismatch, form.problem)
        form.repeat = "другой-пароль"
        assertNull(form.problem)
        form.save()
        assertEquals("другой-пароль", store.get(SharedFilePassword.NAME))
        form.password = ""
        form.repeat = ""
        form.save()
        assertNull("пароль убран", store.get(SharedFilePassword.NAME))
        assertEquals(2, saved)
        assertEquals("без пароля пустое поле не сохраняют", short, form(hasPassword = false).apply { password = ""; repeat = "" }.problem)
    }

    @Test
    fun `хранилище ключей недоступно — сообщение, пароль открытым текстом не хранят`() {
        val refusing = object : SecretStore {
            override fun get(name: String): String? = null
            override fun put(name: String, value: String?) = throw IllegalStateException("хранилище ключей недоступно")
        }
        val form = form(hasPassword = false, refusing)
        form.password = "пароль-длинный"
        form.repeat = "пароль-длинный"
        form.save()
        assertEquals(listOf("Не удалось сохранить пароль"), failures)
        assertEquals("окно остаётся открытым", 0, saved)
    }
}
