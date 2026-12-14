package com.sonnik.pin.ui

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.MdFiles
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Экспорт и импорт zip (резервная копия): архив собирается во временном файле и пишется в документ целиком; неудача
 * не оставляет недописанную копию; оборванный архив импортируется до обрыва — записи и вложения, которые прочитались
 * целиком, а в итоге говорится, что файл оборван; без единой целой записи — ошибка. Файл людей больше предела не читается в память.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveFilesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val dir get() = File(context.cacheDir, "archive-test").apply { mkdirs() }
    private val files = listOf(MdFiles.File("tasks/a.md", "# A"), MdFiles.File("journal/2026-11.md", "- событие"))

    @Before
    fun clean() {
        dir.deleteRecursively()
    }

    @Test
    fun `экспорт собирает архив во временном файле и переписывает документ целиком`() {
        // Прежняя копия длиннее новой: режим без обрезания оставил бы её хвост в новом файле.
        val target = File(dir, "Pin.zip").apply { writeBytes(ByteArray(4_096) { 0x7f }) }
        val blob = File(dir, "b.bin").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        exportArchive(context, Uri.fromFile(target), files, listOf("attachments/x1/файл.bin" to blob))

        val content = Archive.readContent(target.inputStream())
        assertEquals(files.map { it.path to it.text }, content.files)
        assertEquals("attachments/x1/файл.bin", content.blobs.single().first)
        assertArrayEquals(byteArrayOf(1, 2, 3), content.blobs.single().second)
        assertTrue("временного файла не осталось", context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("export") })
    }

    @Test
    fun `экспорт, которому не хватило вложения, не трогает документ`() {
        val target = File(dir, "Pin.zip").apply { writeText("прежняя копия") }
        val missing = File(dir, "нет-файла.bin")

        assertThrows(FileNotFoundException::class.java) {
            exportArchive(context, Uri.fromFile(target), files, listOf("attachments/x1/a.bin" to missing))
        }
        assertEquals("прежняя копия", target.readText())
    }

    @Test
    fun `недописанный документ удаляется`() {
        val half = File(dir, "Pin.zip").apply { writeText("половина ар") }
        deleteDocument(context, Uri.fromFile(half))
        assertFalse("обрубок не примут за резервную копию", half.exists())
    }

    @Test
    fun `неудачная запись в документ — ошибка наружу, окно скажет «Экспорт не удался»`() {
        val nowhere = Uri.parse("content://no.such.provider.document/x")
        // У Robolectric такого провайдера нет — он бросает AssertionError прямо из resolver: важно, что не проглотился.
        assertThrows(Throwable::class.java) { exportArchive(context, nowhere, files, emptyList()) }
    }

    /** Где в архиве начинаются данные записи [name]: сразу за её локальным заголовком. */
    private fun dataOffset(zip: ByteArray, name: String): Int {
        val n = name.toByteArray(Charsets.UTF_8)
        val at = (0..zip.size - n.size - 30).first { i ->
            zip[i] == 0x50.toByte() && zip[i + 1] == 0x4b.toByte() && zip[i + 2] == 0x03.toByte() && zip[i + 3] == 0x04.toByte() &&
                n.indices.all { zip[i + 30 + it] == n[it] }
        }
        return at + 30 + n.size + (zip[at + 28].toInt() and 0xFF) + ((zip[at + 29].toInt() and 0xFF) shl 8)
    }

    @Test
    fun `оборванный архив без спасения не читается, со спасением — до обрыва`() {
        // Вложение не сжимается: обрыв попадает внутрь его данных.
        val blob = "attachments/x1/файл.bin" to ByteArray(50_000).also { java.util.Random(3).nextBytes(it) }
        val full = File(dir, "full.zip").apply { writeBytes(Archive.toBytes(files, listOf(blob))) }
        val bytes = full.readBytes()
        val cut = File(dir, "cut.zip").apply { writeBytes(bytes.copyOf(dataOffset(bytes, "Pin/${blob.first}") + 1_000)) }

        // Обычно читается до обрыва и обрывается ошибкой: целиком архив не принят.
        assertThrows(IOException::class.java) { Archive.readContent(cut.inputStream()) }
        // Со спасением возвращается всё, что прочиталось целиком, и отмечается, где остановилось.
        val salvaged = Archive.readContent(cut.inputStream(), salvage = true)
        assertEquals(files.map { it.path to it.text }, salvaged.files)
        assertEquals("вложение оборвано — его нет", 0, salvaged.blobs.size)
        assertEquals("Pin/${blob.first}", salvaged.brokenAt)
        assertEquals(emptyList<String>(), salvaged.skipped)
        // Целый архив в режиме спасения читается как обычно, обрыва нет.
        val whole = Archive.readContent(full.inputStream(), salvage = true)
        assertEquals(1, whole.blobs.size)
        assertNull(whole.brokenAt)
    }

    @Test
    fun `оборванный архив импортируется до обрыва — записи и целые вложения, оборванное не остаётся`() {
        val blob = "attachments/x1/файл.bin" to ByteArray(50_000).also { java.util.Random(3).nextBytes(it) }
        val full = File(dir, "full.zip").apply { writeBytes(Archive.toBytes(files, listOf(blob))) }
        val bytes = full.readBytes()
        val cut = File(dir, "cut.zip").apply { writeBytes(bytes.copyOf(dataOffset(bytes, "Pin/${blob.first}") + 1_000)) }

        // Вложение начало читаться и оборвалось на середине: записавшему его не досталось ни байта (ошибка наружу — как у хранилища).
        var started = 0
        var written = -1
        val content = readArchive(context, Uri.fromFile(cut)) { path, stream ->
            started++
            val out = ByteArrayOutputStream()
            stream.copyTo(out)
            written = out.size()
        }
        assertEquals(1, started)
        assertEquals(-1, written)
        assertEquals(files.map { it.path to it.text }, content.files)
        assertEquals("Pin/${blob.first}", content.brokenAt)
        // Оглавление оборвано — сколько записей не дошло, не известно.
        assertNull(content.missing)

        // Обрыв в самом конце (в оглавлении): записи прочитаны все, но файл оборван — об этом сказано.
        val tail = File(dir, "tail.zip").apply { writeBytes(bytes.copyOf(bytes.size - 30)) }
        val wholeData = readArchive(context, Uri.fromFile(tail))
        assertEquals(files.map { it.path to it.text }, wholeData.files)
        assertEquals("", wholeData.brokenAt)

        // Целый архив — без пометки об обрыве.
        assertNull(readArchive(context, Uri.fromFile(full)).brokenAt)

        // Ни одной целой записи — по-прежнему ошибка, данные из такого файла не читаются.
        val head = File(dir, "head.zip").apply { writeBytes(bytes.copyOf(40)) }
        var blobs = 0
        val e = assertThrows(IllegalStateException::class.java) { readArchive(context, Uri.fromFile(head)) { _, _ -> blobs++ } }
        assertTrue(e.message ?: "", (e.message ?: "").contains("оборван"))
        assertEquals(0, blobs)
    }

    @Test
    fun `итог импорта оборванного архива говорит, где остановилось чтение`() {
        assertEquals("", brokenNote(null, null))
        assertEquals(" Файл оборван: прочитано не всё.", brokenNote("", null))
        assertEquals(" Файл оборван: после записи «Pin/tasks/a.md» не читается.", brokenNote("Pin/tasks/a.md", null))
        assertEquals(" Файл оборван: после записи «Pin/tasks/a.md» не читается. Не прочитано ещё записей: 3.", brokenNote("Pin/tasks/a.md", 3))
        assertEquals(" Файл оборван: прочитано не всё.", brokenNote("", 0))
        assertEquals("", brokenNote(null, 3))
    }

    @Test
    fun `файл людей больше предела не читается в память`() {
        val big = File(dir, "big.vcf").apply { writeBytes(ByteArray(2_000) { 65 }) }

        val read = readPeopleFile(context.contentResolver, Uri.fromFile(big), 2026, limit = 1_024)
        assertTrue("$read", read is PeopleFileRead.Problem)
        assertTrue((read as PeopleFileRead.Problem).reason.contains("64 МБ"))
    }

    @Test
    fun `файл людей читается, недоступный — причина словами`() {
        val list = File(dir, "people.txt").apply { writeText("Аня 10.11.1997\n") }
        val ok = readPeopleFile(context.contentResolver, Uri.fromFile(list), 2026)
        assertTrue("$ok", ok is PeopleFileRead.Ok)
        assertEquals("Аня", (ok as PeopleFileRead.Ok).parsed.people.single().name)

        val gone = readPeopleFile(context.contentResolver, Uri.fromFile(File(dir, "нет.txt")), 2026)
        assertTrue("$gone", gone is PeopleFileRead.Problem)
        assertTrue((gone as PeopleFileRead.Problem).reason, setOf("файл не найден", "файл не читается", "не удалось открыть файл").contains(gone.reason))
    }
}
