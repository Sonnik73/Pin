package com.sonnik.pin.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Файл «Поделиться людьми»: .zip с .vcf внутри — такой Telegram и другие мессенджеры пересылают как обычный файл
 * (голый .vcf они превращают в карточку контакта, и дни рождения теряются).
 * Читаем терпимо: .zip с .vcf или .txt внутри, просто .vcf или .txt (UTF-8 или «ANSI» Блокнота).
 */
object PeopleFile {
    /** Предел одного файла в архиве: телефонная книга с фотографиями — мегабайты, при 2 МБ она молча превращалась в «нет людей». */
    private const val MAX_ENTRY_BYTES = 32 * 1024 * 1024

    /** Всего из одного файла: случайный архив в гигабайты не должен съедать память. */
    private const val MAX_TOTAL_BYTES = 64L * 1024 * 1024

    /**
     * Имя файла для отправки: один человек — по имени, несколько — общее («Pin — люди.zip», по-английски —
     * «Pin — people.zip»): имя собирается при отправке и никуда не сохраняется. Имя человека проходит через [MdDoc.fileName]:
     * «#», «^», «[», «]» в имени файла ломают ссылки Obsidian, устройство Windows («AUX») файл не создаёт.
     */
    fun fileName(people: List<SharedPerson>): String =
        (if (people.size == 1) MdDoc.fileName(people.single().name) else tr("Pin — люди")) + ".zip"

    fun zip(people: List<SharedPerson>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry(fileName(people).removeSuffix(".zip") + ".vcf"))
            zip.write(VCard.write(people).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    fun isZip(bytes: ByteArray): Boolean = bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    /** Тексты из файла: содержимое .vcf/.txt внутри .zip или сам файл. */
    fun texts(bytes: ByteArray): List<String> {
        if (!isZip(bytes)) return listOf(decode(bytes))
        val result = ArrayList<String>()
        var total = 0L
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (total <= MAX_TOTAL_BYTES) {
                    val e = zip.nextEntry ?: break
                    val name = e.name.lowercase()
                    if (e.isDirectory || name.contains("__macosx")) continue
                    if (!(name.endsWith(".vcf") || name.endsWith(".vcard") || name.endsWith(".txt"))) continue
                    // Запись больше предела — архив дальше не читаем: переход к следующей записи разжал бы и выбросил
                    // остаток этой («zip-бомба» — гигабайты нулей в 100 КБ), только на процессор.
                    val data = readLimited(zip) ?: break
                    total += data.size
                    result += decode(data)
                }
            }
        }
        return result
    }

    /** Люди из файла и номера строк .txt без даты (их пропускаем и называем после импорта). */
    fun parse(bytes: ByteArray, currentYear: Int): BirthdayText.Result {
        val people = ArrayList<SharedPerson>()
        val skipped = ArrayList<Int>()
        for (text in texts(bytes)) {
            val vcard = VCard.parse(text)
            if (vcard.isNotEmpty()) {
                people += vcard
            } else {
                val parsed = BirthdayText.parse(text, currentYear)
                people += parsed.people
                skipped += parsed.skipped
            }
        }
        return BirthdayText.Result(people, skipped)
    }

    /**
     * UTF-16 по BOM (файл «UTF-16» из Блокнота), иначе UTF-8, а если он не читается — cp1251 (Блокнот Windows «ANSI»).
     * «Не читается» — значит в файле неверные байты: одиночный «�» в правильном UTF-8 — знак, а не повод перекодировать
     * весь файл (раньше один такой знак превращал «Аню» в «РђРЅСЋ»).
     */
    fun decode(bytes: ByteArray): String {
        if (bytes.size >= 2) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0xFF && b1 == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE).removePrefix("\uFEFF")
            if (b0 == 0xFE && b1 == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE).removePrefix("\uFEFF")
        }
        val strict = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        val utf8 = runCatching { strict.decode(java.nio.ByteBuffer.wrap(bytes)).toString() }.getOrNull()
        return (utf8 ?: bytes.toString(Charset.forName("windows-1251"))).removePrefix("\uFEFF")
    }

    private fun readLimited(zip: ZipInputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = zip.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_ENTRY_BYTES) return null
        }
        return out.toByteArray()
    }
}
