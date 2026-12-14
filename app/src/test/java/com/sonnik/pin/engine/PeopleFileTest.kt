package com.sonnik.pin.engine

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PeopleFileTest {
    private val anna = SharedPerson("Аня", "WIFE", "любит тюльпаны", 11, 29, 1975, listOf(7, 1))

    @Test
    fun `люди уходят в zip и читаются обратно`() {
        val bytes = PeopleFile.zip(listOf(anna, SharedPerson("Миша", month = 3, day = 8)))
        assertTrue(PeopleFile.isZip(bytes))
        val got = PeopleFile.parse(bytes, 2026).people
        assertEquals(listOf("Аня", "Миша"), got.map { it.name })
        assertEquals(1975, got.first().year)
        assertEquals("Pin — люди.zip", PeopleFile.fileName(listOf(anna, anna)))
        assertEquals("Аня.zip", PeopleFile.fileName(listOf(anna)))
        // Имя человека — через то же правило, что файлы людей в папке: без «#», «^», «[», «]» и имён устройств Windows.
        assertEquals("Анна 1.zip", PeopleFile.fileName(listOf(SharedPerson("Анна #1", "FRIEND"))))
        assertEquals("Олег сын.zip", PeopleFile.fileName(listOf(SharedPerson("Олег [сын]", "FRIEND"))))
        assertEquals("Иван 2.zip", PeopleFile.fileName(listOf(SharedPerson("Иван^2", "FRIEND"))))
        assertEquals("aux_.zip", PeopleFile.fileName(listOf(SharedPerson("aux", "FRIEND"))))
    }

    @Test
    fun `zip с txt в cp1251 и простой vcf тоже читаются`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("дни рождения.txt"))
            z.write("Аня 29.11.1975\nбез даты\n".toByteArray(charset("windows-1251")))
            z.closeEntry()
            z.putNextEntry(ZipEntry("картинка.jpg"))
            z.write(byteArrayOf(1, 2, 3))
            z.closeEntry()
        }
        val parsed = PeopleFile.parse(out.toByteArray(), 2026)
        assertEquals(listOf("Аня"), parsed.people.map { it.name })
        assertEquals(listOf(2), parsed.skipped)
        val plain = PeopleFile.parse(VCard.write(listOf(anna)).toByteArray(), 2026)
        assertEquals("Аня", plain.people.single().name)
    }

    @Test
    fun `UTF-16 из Блокнота читается по BOM`() {
        val text = "Аня 29.11.1975\n"
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE)
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + text.toByteArray(Charsets.UTF_16BE)
        assertEquals(text, PeopleFile.decode(le))
        assertEquals(text, PeopleFile.decode(be))
        assertEquals(text, PeopleFile.decode(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + text.toByteArray(Charsets.UTF_8)))
        assertEquals(text, PeopleFile.decode(text.toByteArray(charset("windows-1251"))))
    }

    @Test
    fun `верный UTF-8 со знаком «�» не перекодируется в cp1251`() {
        // Раньше один такой знак (он легален в UTF-8) перекидывал весь файл в cp1251: «Аня» превращалась в «РђРЅСЏ».
        val text = "Аня 29.11.1975 �\n"
        assertEquals(text, PeopleFile.decode(text.toByteArray(Charsets.UTF_8)))
    }

    @Test
    fun `zip-бомба не разжимается целиком`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("книга.vcf"))
            val block = ByteArray(1024 * 1024)
            repeat(40) { z.write(block) } // 40 МБ нулей — больше предела одной записи
            z.closeEntry()
            z.putNextEntry(ZipEntry("ещё.txt"))
            z.write("Аня 29.11.1975\n".toByteArray())
            z.closeEntry()
        }
        val bytes = out.toByteArray()
        assertTrue("архив маленький: ${bytes.size}", bytes.size < 1024 * 1024)
        // Запись больше предела — архив дальше не читают: не разжимают остаток «бомбы» ради перехода к следующей записи.
        assertEquals(emptyList<String>(), PeopleFile.texts(bytes))
    }
}
