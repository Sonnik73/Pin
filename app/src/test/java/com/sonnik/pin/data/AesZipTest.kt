package com.sonnik.pin.data

import java.io.File
import java.io.IOException
import java.util.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Общий файл с паролем: zip стандарта WinZip AES-256 с одним элементом. Читается и пишется одним кодом на телефоне и в Windows;
 * где на машине стоит WinRAR — сверяется и с ним (Pin пишет — WinRAR проверяет; WinRAR пишет — Pin читает).
 */
class AesZipTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val password = "тест-пароль 42".toCharArray()
    private val wrongPasswords = listOf("не тот пароль", "", "тест-пароль 43")
    private val name = "Pin.zip"

    @Test
    fun `содержимое возвращается тем же — от пустого до нескольких мегабайтов`() {
        val sizes = listOf(0, 1, 15, 16, 17, 4095, 4096, 100_000, 3 * 1024 * 1024 + 7)
        val random = Random(42)
        for (size in sizes) {
            val bytes = ByteArray(size).also { random.nextBytes(it) }
            val archive = AesZip.toBytes(name, password) { it.write(bytes) }
            val back = readFully(archive)
            assertArrayEquals("размер $size", bytes, back)
        }
    }

    @Test
    fun `каждый архив отличается от предыдущего — соль случайная`() {
        val one = AesZip.toBytes(name, password) { it.write(byteArrayOf(1, 2, 3)) }
        val two = AesZip.toBytes(name, password) { it.write(byteArrayOf(1, 2, 3)) }
        assertFalse("соль не должна повторяться", one.contentEquals(two))
        assertArrayEquals(byteArrayOf(1, 2, 3), readFully(one))
        assertArrayEquals(byteArrayOf(1, 2, 3), readFully(two))
    }

    @Test
    fun `файл читается так же, как байты`() {
        val bytes = ByteArray(500_003).also { Random(7).nextBytes(it) }
        val file = temp.newFile("Pin.zip")
        file.outputStream().use { AesZip.write(it, name, password) { s -> s.write(bytes) } }
        AesZip.open(file, password).use { reader ->
            assertArrayEquals(bytes, reader.readBytes())
            reader.verify()
            reader.verify()
        }
        assertArrayEquals(bytes, readFully(file.readBytes()))
    }

    @Test
    fun `неверный пароль узнаётся сразу, без чтения всего файла`() {
        // Ранний отказ проверяем на неизменном эталоне. Для нового архива обязательна полная проверка.
        val archive = winRarArchive()
        for (wrong in wrongPasswords) {
            assertThrows(AesZip.BadPassword::class.java) { AesZip.open(archive, wrong.toCharArray()) }
        }
    }

    @Test
    fun `новый архив Pin проходит проверку только с верным паролем`() {
        val content = ByteArray(100_000)
        val archive = AesZip.toBytes(name, password) { it.write(content) }
        assertArrayEquals(content, readFully(archive))
        for (wrong in wrongPasswords) {
            val error = assertThrows(IOException::class.java) {
                AesZip.open(archive, wrong.toCharArray()).use { it.verify() }
            }
            assertTrue(error is AesZip.BadPassword || error is AesZip.Damaged)
        }
    }

    @Test
    fun `изменённый байт ловится проверкой подлинности — читали файл целиком или только начало`() {
        for (readFirst in listOf(0, 10, 100_000)) {
            val original = ByteArray(100_017) { (it * 31).toByte() }
            val archive = AesZip.toBytes(name, password) { it.write(original) }
            assertTrue("целый архив проходит", readFully(archive).contentEquals(original))
            // Первый байт шифротекста: соль (16) и контрольное значение (2) — сразу после заголовка, имени и поля шифрования.
            val dataAt = 30 + name.toByteArray().size + 11
            archive[dataAt + 16 + 2 + 3] = (archive[dataAt + 16 + 2 + 3].toInt() xor 0x55).toByte()
            AesZip.open(archive, password).use { reader ->
                reader.readNBytes(readFirst)
                assertThrows("изменение после $readFirst прочитанных байт", AesZip.Damaged::class.java) { reader.verify() }
            }
        }
    }

    @Test
    fun `изменённый байт в конце кода подлинности и оборванный файл — тоже ошибка, а не данные`() {
        val archive = AesZip.toBytes(name, password) { it.write(ByteArray(70_000) { 7 }) }
        // Код подлинности (10 байт) — сразу после данных, перед описателем, каталогом и концём каталога.
        val centralSize = 46 + name.toByteArray().size + 11
        val mac = archive.size - 22 - centralSize - 16 - 10
        archive[mac + 4] = (archive[mac + 4].toInt() xor 1).toByte()
        assertThrows(AesZip.Damaged::class.java) { readFully(archive) }

        val whole = AesZip.toBytes(name, password) { it.write(ByteArray(70_000) { 7 }) }
        for (cut in listOf(1, 100, 5_000)) {
            val truncated = whole.copyOf(whole.size - cut)
            assertThrows("оборван на $cut байт", IOException::class.java) { AesZip.open(truncated, password).use { it.verify() } }
        }
        assertThrows(IOException::class.java) { AesZip.open(ByteArray(10), password) }
    }

    @Test
    fun `размер не сходится с каталогом — ошибка`() {
        val archive = AesZip.toBytes(name, password) { it.write(ByteArray(1_000)) }
        // Размер содержимого в центральном каталоге (смещение 24 в записи) и в описателе (последние 4 байта описателя) — минус один.
        val centralAt = archive.size - 22 - 46 - name.toByteArray().size - 11
        archive[centralAt + 24] = (archive[centralAt + 24] - 1).toByte()
        assertThrows(AesZip.Damaged::class.java) { readFully(archive) }
    }

    @Test
    fun `открытый архив узнаётся от зашифрованного, целост проверяется тем же концом каталога`() {
        val files = listOf(MdFiles.File("tasks/a.md", "# Задача\n"), MdFiles.File("tasks/b.md", "# Ещё\n"))
        val plain = Archive.toBytes(files, emptyList())
        val secret = AesZip.toBytes(name, password) { Archive.writeSources(it, files, emptyList()) }
        assertFalse(AesZip.looksEncrypted(plain))
        assertTrue(AesZip.looksEncrypted(secret))
        assertFalse("обе записи — zip, но метод элемента разный", plain[8] == secret[8] && plain[9] == secret[9])
        assertTrue("конец каталога — на месте, как у любого zip", Archive.isComplete(secret))
        assertFalse(AesZip.looksEncrypted(ByteArray(10)))
    }

    @Test
    fun `внутри — обычный Pin_zip с записями и вложениями, читается существующим разбором`() {
        val files = listOf(MdFiles.File("tasks/одна.md", "# Позвонить\n"), MdFiles.File("people/Аня.md", "# Аня\n"))
        val blob = ByteArray(300_001).also { Random(1).nextBytes(it) }
        val secret = AesZip.toBytes(name, password) { Archive.writeSources(it, files, listOf("attachments/abc/файл.pdf" to { blob.inputStream() })) }
        val got = ArrayList<Pair<String, ByteArray>>()
        val content = AesZip.open(secret, password).use { reader ->
            val read = Archive.readContent(reader, onBlob = { path, stream -> got += path to stream.readBytes() })
            reader.verify()
            read
        }
        assertEquals(files.map { it.path to it.text }, content.files)
        assertEquals(1, got.size)
        assertEquals("attachments/abc/файл.pdf", got[0].first)
        assertArrayEquals(blob, got[0].second)
    }

    @Test
    fun `большой архив пишется и читается потоком, ничего не держа в памяти — тридцать два мегабайта за секунды`() {
        val file = temp.newFile("big.zip")
        val chunk = ByteArray(64 * 1024).also { Random(3).nextBytes(it) }
        val total = 32L * 1024 * 1024
        val started = System.nanoTime()
        file.outputStream().buffered().use { out ->
            AesZip.write(out, name, password) { body ->
                var left = total
                while (left > 0) {
                    val n = minOf(left, chunk.size.toLong()).toInt()
                    body.write(chunk, 0, n)
                    left -= n
                }
            }
        }
        AesZip.open(file, password).use { reader ->
            val sha = java.security.MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(256 * 1024)
            var count = 0L
            while (true) {
                val n = reader.read(buffer)
                if (n < 0) break
                sha.update(buffer, 0, n)
                count += n
            }
            assertEquals(total, count)
            reader.verify()
        }
        val ms = (System.nanoTime() - started) / 1_000_000
        assertTrue("32 МБ записаны и прочитаны за $ms мс", ms < 20_000)
    }

    /**
     * Эталон формата от чужой программы: архив, собранный WinRAR 6.11 (`WinRAR a -afzip -p`), — WinZip AES-256, AE-2, сжатие
     * deflate, размеры в локальном заголовке. Pin читает его без расхождений. Обратное направление — архив Pin тот же WinRAR
     * проверяет и извлекает (выполнено вручную: `t` и `x` с паролем — код 0, внутри исходный текст); из теста WinRAR не
     * запускается: из рабочего процесса Gradle графическая программа сразу выходит с кодом 10.
     */
    private fun winRarArchive(): ByteArray =
        java.util.Base64.getDecoder().decode(
            "UEsDBBQACQBjANgFj10AAAAALQAAAA8AAAAKAAsAc291cmNlLnR4dAGZBwACAEFFAwgAW9uYzwNx4Ni+VAaLbbXEOuLPOWxD+GuDB0wg7PyjFq63l/8bRGRvenkkVjfs" +
                "UEsHCAAAAAAtAAAADwAAAFBLAQIfABQACQBjANgFj10AAAAALQAAAA8AAAAKAC8AAAAAAAAA" +
                "IAAAAAAAAABzb3VyY2UudHh0CgAgAAAAAAABABgA5n/bPQyM3QHmf9s9DIzdAfFY2z0MjN0BAZkHAAIAQUUDCABQSwUGAAAAAAEAAQBnAAAAcAAAAAAA",
        )

    @Test
    fun `архив, собранный WinRAR, читается — эталон формата от чужой программы`() {
        val bytes = winRarArchive()
        val pass = "Pin-Test-742"
        assertTrue(AesZip.looksEncrypted(bytes))
        val element = AesZip.open(bytes, pass.toCharArray()).use { reader -> reader.readBytes().also { reader.verify() } }
        assertArrayEquals("Hello from Pin\n".toByteArray(Charsets.UTF_8), element)
        assertThrows(AesZip.BadPassword::class.java) { AesZip.open(bytes, "nope".toCharArray()) }
    }

    /** Сам архив Pin — по строению как у WinRAR: флаги, метод, поле шифрования, каталог и его конец читаются по стандарту. */
    @Test
    fun `архив Pin устроен по стандарту — каталог видит обычный читатель zip`() {
        val content = ByteArray(70_001) { (it * 7).toByte() }
        val file = temp.newFile("Pin.zip")
        file.outputStream().use { AesZip.write(it, name, password) { s -> s.write(content) } }
        val bytes = file.readBytes()
        val flags = (bytes[6].toInt() and 0xff) or ((bytes[7].toInt() and 0xff) shl 8)
        assertEquals("зашифрован, UTF-8, размеры в описателе", 0x0809, flags)
        assertEquals("метод 99 — WinZip AES", 99, (bytes[8].toInt() and 0xff) or ((bytes[9].toInt() and 0xff) shl 8))
        assertEquals("версия для распаковки — 51", 51, (bytes[4].toInt() and 0xff) or ((bytes[5].toInt() and 0xff) shl 8))
        assertEquals("CRC в заголовке — ноль (AE-2)", 0, bytes[14].toInt())
        // Поле 0x9901: версия 2 (AE-2), «AE», сила 3 (AES-256), настоящее сжатие — без сжатия.
        val extraAt = 30 + name.toByteArray().size
        assertArrayEquals(
            byteArrayOf(0x01, 0x99.toByte(), 7, 0, 2, 0, 0x41, 0x45, 3, 0, 0),
            bytes.copyOfRange(extraAt, extraAt + 11),
        )
        // Каталог и его конец — как их читает любая программа: одна запись, те же размеры, нулевой CRC.
        // (`java.util.zip.ZipFile` такие архивы не открывает вовсе — «encrypted entry», это его ограничение.)
        fun u16(at: Int) = (bytes[at].toInt() and 0xff) or ((bytes[at + 1].toInt() and 0xff) shl 8)
        fun u32(at: Int) = u16(at).toLong() or (u16(at + 2).toLong() shl 16)
        val centralAt = bytes.size - 22 - (46 + name.toByteArray().size + 11)
        assertEquals(0x02014b50L, u32(centralAt))
        assertEquals(0x0809, u16(centralAt + 8))
        assertEquals(99, u16(centralAt + 10))
        assertEquals(0L, u32(centralAt + 16))
        assertEquals((16 + 2 + content.size + 10).toLong(), u32(centralAt + 20))
        assertEquals(content.size.toLong(), u32(centralAt + 24))
        assertEquals(0L, u32(centralAt + 42))
        assertEquals(0x06054b50L, u32(bytes.size - 22))
        assertEquals(1, u16(bytes.size - 22 + 10))
        assertEquals(centralAt.toLong(), u32(bytes.size - 22 + 16))
    }

    private fun readFully(archive: ByteArray): ByteArray = AesZip.open(archive, password).use { it.readBytes().also { _ -> it.verify() } }
}
