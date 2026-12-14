package com.sonnik.pin.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Секреты телефона — под ключом хранилища ключей Android. В тестовой среде его нет: тогда хранилище ничего не теряет молча —
 * чтение честно отвечает «пусто», а запись объясняет, почему не вышло. Само шифрование ключом системы проверяется только на телефоне.
 */
@RunWith(RobolectricTestRunner::class)
class KeystoreSecretStoreTest {
    @Test
    fun `без хранилища ключей секрет не пишется открыто и не притворяется сохранённым`() {
        val store = KeystoreSecretStore(org.robolectric.RuntimeEnvironment.getApplication())
        val name = "test-${System.nanoTime()}"
        assertNull(store.get(name))
        store.put(name, null)
        assertNull(store.get(name))
        try {
            store.put(name, "пароль")
            // Хранилище есть (настоящее устройство или его подстановка): тогда секрет читается тем же ключом.
            assertEquals("пароль", store.get(name))
        } catch (e: IllegalStateException) {
            assertNull("не сохранилось открытым текстом", store.get(name))
        } finally {
            store.put(name, null)
        }
    }
}
