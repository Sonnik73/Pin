package com.sonnik.pin.data

import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Общий файл с паролем на уровне Pin: записали с паролем — прочитали с проверкой подлинности; что не так — понятной причиной. */
class SecretArchiveTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val password = "пароль для общего файла".toCharArray()
    private val files = listOf(MdFiles.File("tasks/одна.md", "# Позвонить\n"), MdFiles.File("journal/2026-12.md", "# Журнал\n"))

    @Test
    fun `пароль короче восьми знаков не подходит — с понятным текстом на обоих языках`() {
        val was = Strings.lang
        try {
            assertNull(SecretArchive.passwordProblem("12345678"))
            assertNull(SecretArchive.passwordProblem(" очень длинный пароль "))
            assertNotNull(SecretArchive.passwordProblem(""))
            assertNotNull(SecretArchive.passwordProblem("1234567"))
            Strings.setLang(Lang.RU)
            assertEquals("Пароль короче 8 знаков", SecretArchive.passwordProblem("мало"))
            Strings.setLang(Lang.EN)
            assertEquals("The password is shorter than 8 characters", SecretArchive.passwordProblem("short"))
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `записали с паролем — прочитали с ним же, записи и вложения те же, файл зашифрован`() {
        val blob = ByteArray(200_003).also { Random(5).nextBytes(it) }
        val bytes = java.io.ByteArrayOutputStream().also {
            SecretArchive.write(it, password, files, listOf("attachments/abc/файл.pdf" to { blob.inputStream() }))
        }.toByteArray()
        assertTrue(SecretArchive.isEncrypted(bytes.copyOf(10)))
        assertTrue(Archive.isComplete(bytes))

        val got = ArrayList<Pair<String, ByteArray>>()
        val fromBytes = SecretArchive.read(bytes, password, onBlob = { path, stream -> got += path to stream.readBytes() })
        assertEquals(files.map { it.path to it.text }, fromBytes.files)
        assertEquals(listOf("attachments/abc/файл.pdf"), got.map { it.first })
        assertArrayEquals(blob, got[0].second)

        val file = temp.newFile("Pin.zip").apply { writeBytes(bytes) }
        assertEquals(fromBytes.files, SecretArchive.read(file, password).files)
        // Внутри нет ни одной читаемой строки — содержимое действительно зашифровано.
        assertFalse(String(bytes, Charsets.ISO_8859_1).contains("Позвонить"))
    }

    @Test
    fun `не тот пароль — причина «пароль», испорченный файл — причина «испорчен»`() {
        val bytes = java.io.ByteArrayOutputStream().also { SecretArchive.write(it, password, files, emptyList()) }.toByteArray()
        val wrong = assertThrows(SecretArchive.Problem::class.java) { SecretArchive.read(bytes, "другой пароль".toCharArray()) }
        assertEquals(SecretArchive.Problem.Reason.PASSWORD, wrong.reason)

        val damaged = bytes.copyOf()
        val macAt = damaged.size - 22 - (46 + SecretArchive.ENTRY_NAME.length + 11) - 16 - 10
        damaged[macAt] = (damaged[macAt].toInt() xor 0x5a).toByte()
        val problem = assertThrows(SecretArchive.Problem::class.java) { SecretArchive.read(damaged, password) }
        assertEquals(SecretArchive.Problem.Reason.DAMAGED, problem.reason)

        val short = assertThrows(SecretArchive.Problem::class.java) { SecretArchive.read(bytes.copyOf(40), password) }
        assertEquals(SecretArchive.Problem.Reason.DAMAGED, short.reason)
    }

    @Test
    fun `открытый общий файл не принимают за зашифрованный и наоборот`() {
        val plain = Archive.toBytes(files, emptyList())
        assertFalse(SecretArchive.isEncrypted(plain))
        assertTrue(SecretArchive.isEncrypted(java.io.ByteArrayOutputStream().also { SecretArchive.write(it, password, files, emptyList()) }.toByteArray()))
        assertFalse(SecretArchive.isEncrypted(ByteArray(4)))
    }

    @Test
    fun `сообщение о проблеме переводится и повторная ошибка не теряет причину`() {
        val was = Strings.lang
        try {
            Strings.setLang(Lang.EN)
            assertEquals("Wrong password for the shared file", SecretArchive.Problem.of(AesZip.BadPassword()).message)
            val first = SecretArchive.Problem(SecretArchive.Problem.Reason.PASSWORD, "уже есть")
            assertEquals(first, SecretArchive.Problem.of(first))
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `потоковая запись закрывает архив, а раскрыть закрытый файл — снова открытый zip`() {
        val plain = java.io.ByteArrayOutputStream().also { Archive.writeSources(it, files, emptyList()) }.toByteArray()
        val sealed = temp.newFile("Pin-secret.zip")
        sealed.outputStream().buffered().use { out -> SecretArchive.write(out, password) { it.write(plain) } }
        assertTrue(SecretArchive.isEncrypted(sealed))
        assertFalse("открытый файл не считают закрытым", SecretArchive.isEncrypted(temp.newFile("Pin.zip").apply { writeBytes(plain) }))

        val opened = temp.newFile("Pin-plain.zip")
        SecretArchive.decrypt(sealed, password, opened)
        assertArrayEquals(plain, opened.readBytes())

        // Не тот пароль — причина «пароль», и файла-результата не остаётся: следующая попытка не найдёт половину.
        val wrong = assertThrows(SecretArchive.Problem::class.java) { SecretArchive.decrypt(sealed, "другой пароль".toCharArray(), opened) }
        assertEquals(SecretArchive.Problem.Reason.PASSWORD, wrong.reason)
        assertFalse(opened.exists())
    }

    @Test
    fun `сообщение о запертом файле объясняет, что делать, — на обоих языках`() {
        val wrong = SecretArchive.Problem(SecretArchive.Problem.Reason.PASSWORD, "Неверный пароль к общему файлу")
        val was = Strings.lang
        try {
            Strings.setLang(Lang.RU)
            assertEquals("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»", SecretArchive.lockedMessage(wrong, hasPassword = false))
            assertEquals("Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»", SecretArchive.lockedMessage(wrong, hasPassword = true))
            assertEquals("уже есть", SecretArchive.lockedMessage(SecretArchive.Problem(SecretArchive.Problem.Reason.DAMAGED, "уже есть"), hasPassword = false))
            Strings.setLang(Lang.EN)
            assertEquals("The shared file is password-protected — enter its password in Settings, section Security", SecretArchive.lockedMessage(wrong, hasPassword = false))
            assertEquals("Wrong password for the shared file — change it in Settings, section Security", SecretArchive.lockedMessage(wrong, hasPassword = true))
        } finally {
            Strings.setLang(was)
        }
    }

    @Test
    fun `общий файл открывают и закрывают по паролю устройства — одни правила для телефона и Windows`() {
        val plain = Archive.toBytes(files, emptyList())
        val secret = MemorySharedFileSecret()
        val was = Strings.lang
        try {
            Strings.setLang(Lang.RU)
            // Без пароля открытый файл остаётся открытым.
            assertArrayEquals(plain, SharedFile.open(plain, secret))
            assertArrayEquals(plain, SharedFile.seal(plain, secret))
            // Задали пароль: пишется закрытым, читается тем же паролем.
            secret.set("пароль-длинный")
            val sealed = SharedFile.seal(plain, secret)
            assertTrue(SecretArchive.isEncrypted(sealed))
            assertArrayEquals(plain, SharedFile.open(sealed, secret))
            // Закрытый файл, а на устройстве пароля нет, — причина «пароль» и объяснение, что делать.
            val stranger = MemorySharedFileSecret()
            val locked = assertThrows(SecretArchive.Problem::class.java) { SharedFile.open(sealed, stranger) }
            assertEquals(SecretArchive.Problem.Reason.PASSWORD, locked.reason)
            assertEquals("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»", locked.message)
            // Пароль не тот — другое объяснение.
            stranger.set("совсем другой пароль")
            assertEquals(
                "Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»",
                assertThrows(SecretArchive.Problem::class.java) { SharedFile.open(sealed, stranger) }.message,
            )
            // Убрали пароль: снова пишется открытым, а закрытый файл ещё раскрывается — старым паролем.
            secret.remove()
            assertArrayEquals("убрали пароль — пишут открытым", plain, SharedFile.seal(plain, secret))
            assertArrayEquals("закрытый файл ещё раскрывается", plain, SharedFile.open(sealed, secret))
            // Прочитали открытый файл — пароль больше не нужен; закрытый файл теперь — «введите пароль».
            assertArrayEquals(plain, SharedFile.open(plain, secret))
            assertNull("пароль забыт", secret.password())
            assertEquals(SecretArchive.Problem.Reason.PASSWORD, assertThrows(SecretArchive.Problem::class.java) { SharedFile.open(sealed, secret) }.reason)
        } finally {
            Strings.setLang(was)
        }
    }
}

/** Секреты в памяти — то, на чём проверяют логику синхронизации без хранилища ключей. */
class MemorySecretStoreTest {
    @Test
    fun `сохраняет, заменяет и убирает`() {
        val store = MemorySecretStore()
        assertNull(store.get("пароль"))
        store.put("пароль", "первый")
        assertEquals("первый", store.get("пароль"))
        store.put("пароль", "второй")
        assertEquals("второй", store.get("пароль"))
        store.put("пароль", null)
        assertNull(store.get("пароль"))
    }
}

/** Пароль общего файла на устройстве: заданный закрывает файл, убранный помнят, пока файл не стал открытым. */
class MemorySharedFileSecretTest {
    @Test
    fun `задать, убрать и забыть`() {
        val secret = MemorySharedFileSecret()
        assertNull(secret.password())
        assertFalse(secret.encrypt())
        secret.set("пароль-один")
        assertEquals("пароль-один", secret.password())
        assertTrue(secret.encrypt())
        secret.forget()
        assertEquals("пока файл закрывается шифром, пароль помнят", "пароль-один", secret.password())
        secret.remove()
        assertFalse(secret.encrypt())
        assertEquals("убранный пароль помнят — им ещё раскрыть файл на Диске", "пароль-один", secret.password())
        secret.forget()
        assertNull("файл стал открытым — пароль забыт", secret.password())
    }
}
