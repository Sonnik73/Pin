package com.sonnik.pin.ui

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.MdFiles
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/**
 * Экспорт и импорт zip (резервная копия): архив собирается во временном файле и пишется в документ целиком; неудача
 * не оставляет недописанную копию; оборванный архив не читается вовсе — ни записи, ни вложения. Файл людей больше
 * предела не читается в память.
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

    @Test
    fun `оборванный архив не читается вовсе — ни записи, ни вложения`() {
        val full = File(dir, "full.zip").apply { writeBytes(Archive.toBytes(files)) }
        val cut = File(dir, "cut.zip").apply { writeBytes(full.readBytes().copyOf((full.length() - 30).toInt())) }

        var blobs = 0
        val e = assertThrows(IllegalStateException::class.java) { readArchive(context, Uri.fromFile(cut)) { _, _ -> blobs++ } }
        assertTrue(e.message ?: "", (e.message ?: "").contains("оборван"))
        assertEquals("вложения оборванного архива не записываются", 0, blobs)

        val content = readArchive(context, Uri.fromFile(full))
        assertEquals(files.map { it.path to it.text }, content.files)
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
