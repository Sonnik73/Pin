package com.sonnik.pin.data

import com.sonnik.pin.engine.MdDoc
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Выгрузка в .md на большом профиле: результат побайтно тот же, что до ускорения (1.17), а сами замеры — только с
 * PIN_LOAD=1 (как [LoadTest]): печатают время выгрузки профиля «пять лет» и профиля в четыре раза больше.
 */
class ExportSpeedTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 11, 12).toEpochDay()
    private val now = LocalDate.of(2026, 11, 12).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()

    /** «Пять лет активной работы» — сколько записей, людей, событий журнала. */
    private fun years(seed: Int, tag: String): LoadData.Generated {
        val g = LoadData.generate(today, now, seed)
        fun id(x: String): String = "$tag$x"
        return LoadData.Generated(
            // Id с приставкой пакета: несколько пакетов в одном профиле не сталкиваются, ссылки (список, человек) — те же.
            entries = g.entries.map { it.copy(id = id(it.id), listId = it.listId?.let { s -> id(s) }, personId = it.personId?.let { s -> id(s) }) },
            people = g.people.map { it.copy(id = id(it.id)) },
            lists = g.lists.map { it.copy(id = id(it.id)) },
            journal = g.journal.map { it.copy(entryId = id(it.entryId)) },
        )
    }

    private fun export(g: LoadData.Generated, includeDeleted: Boolean = true): List<MdFiles.File> =
        MdFiles.export(g.entries, g.people, g.journal, zone, includeDeleted, g.lists)

    private fun md5(bytes: ByteArray) = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }

    /** Отпечаток содержимого: путь и текст каждого файла по порядку — без сжатия, оно зависит от сборки JDK. */
    private fun contentMd5(files: List<MdFiles.File>): String {
        val d = MessageDigest.getInstance("MD5")
        for (f in files) {
            d.update(f.path.toByteArray(Charsets.UTF_8)); d.update(0)
            d.update(f.text.toByteArray(Charsets.UTF_8)); d.update(0)
        }
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    @Test
    fun `выгрузка профиля «пять лет» побайтно та же, что до ускорения`() {
        val g = years(73, "")
        assertEquals(17_840, g.entries.size)
        val files = export(g)
        val zip = Archive.toBytes(files)
        val content = Archive.readContent(ByteArrayInputStream(zip))
        // Архив читается обратно теми же файлами в том же порядке.
        assertEquals(files.map { it.path }, content.files.map { it.first })
        assertEquals(files.map { it.text }, content.files.map { it.second })
        // Содержимое — по пути и тексту каждого файла. Архив — целиком: байты зависят ещё и от упаковщика JDK
        // (замер на Temurin 21.0.13); если изменилось только второе число — сменился zlib в JDK, обнови константу.
        assertEquals("ac728c32b7b1d69ffd142ef94bb09674", contentMd5(files))
        assertEquals("5039195c034dab94098a4b270edf895e", md5(zip))
    }

    @Test
    fun `скорость выгрузки — пять лет и профиль в четыре раза больше`() {
        assumeTrue("замеры — только с PIN_LOAD=1", System.getenv("PIN_LOAD") == "1")
        for ((name, parts) in listOf<Pair<String, List<Pair<Int, String>>>>("пять лет" to listOf(73 to ""), "20 лет (×4)" to listOf(73 to "a", 74 to "b", 75 to "c", 76 to "d"))) {
            val batches = parts.map { (seed, tag) -> years(seed, tag) }
            val g = LoadData.Generated(
                batches.flatMap { it.entries }, batches.flatMap { it.people }, batches.flatMap { it.lists }, batches.flatMap { it.journal },
            )
            var files: List<MdFiles.File> = emptyList()
            val first = time { files = export(g) }
            val warm = (1..5).map { time { export(g) } }.sorted()
            val zip = time { Archive.toBytes(files) }
            val entryChars = files.sumOf { if (it.key.startsWith("e:")) it.text.length else 0 }
            val journalChars = files.sumOf { if (it.key.startsWith("j:")) it.text.length else 0 }
            println("[export] $name: записей ${g.entries.size}, журнала ${g.journal.size}, файлов ${files.size}, текст записей ${entryChars / 1024} КБ, журнала ${journalChars / 1024} КБ")
            println("[export] $name: первая выгрузка $first мс; повторные (медиана) ${warm[2]} мс, лучшая ${warm.first()} мс; упаковка zip $zip мс")
            assertTrue(files.isNotEmpty())
        }
    }

    private fun time(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }
}
