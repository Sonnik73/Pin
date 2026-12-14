package com.sonnik.pin.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.TaskStatus
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileSyncEngineTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private var now = LocalDateTime.of(2026, 11, 2, 12, 0)
    private val dbs = ArrayList<PinDatabase>()
    /** Временные папки проверок — убираются за собой, чтобы не копились в системе. */
    private val dirs = ArrayList<java.io.File>()

    private fun device(withFiles: Boolean = false): PinRepository {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        dbs += db
        val dir = if (withFiles) java.nio.file.Files.createTempDirectory("pin-att").toFile().also { dirs += it } else null
        return PinRepository(db, attachmentsDir = dir) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
    }

    @After
    fun close() {
        dbs.forEach { it.close() }
        dirs.forEach { it.deleteRecursively() }
    }

    /** Файл на «Диске» — просто байты. */
    private var file: ByteArray? = null
    private var writes = 0

    /** Оборванный архив перечитывается без паузы — проверкам ждать нечего. */
    private suspend fun sync(repo: PinRepository) = FileSyncEngine.sync(repo, { file }, { file = it; writes++ }, repairDelayMs = 0)

    @Test
    fun `два телефона через один файл`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Купить хлеб", day = today))
        a.setDone(id, true)

        val first = sync(a)
        assertNull(first.imported)
        assertTrue(first.written)

        now = now.plusMinutes(5)
        val second = sync(b)
        assertEquals(1, second.imported!!.added)
        assertFalse("ничего не изменилось — файл не перезаписывается", second.written)
        assertEquals("Купить хлеб", b.get(id)!!.title)

        // Правка на B → файл → A.
        now = now.plusMinutes(5)
        b.update(id, TaskDraft("Купить хлеб и молоко", day = today))
        assertTrue(sync(b).written)
        now = now.plusMinutes(5)
        sync(a)
        assertEquals("Купить хлеб и молоко", a.get(id)!!.title)

        // Повтор без изменений ничего не пишет.
        val before = writes
        sync(a)
        sync(b)
        assertEquals(before, writes)
    }

    @Test
    fun `без изменений — файл не разбирается, а любая правка снова сверяется`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Купить хлеб", day = today))
        sync(a)
        now = now.plusMinutes(1)
        sync(b)
        // Ни файл, ни база не менялись — синхронизация ничего не читает и не пишет.
        val idle = sync(b)
        assertNull(idle.imported)
        assertFalse(idle.written)
        // Правка на телефоне — файл переписан, хотя он сам не менялся.
        now = now.plusMinutes(1)
        b.setDone(id, true)
        assertTrue(sync(b).written)
        // Снятая отметка (удаление из журнала) — тоже правка.
        now = now.plusMinutes(1)
        b.setDone(id, false)
        assertTrue(sync(b).written)
        // Файл изменил другой телефон — читаем.
        now = now.plusMinutes(1)
        sync(a)
        assertEquals(TaskStatus.OPEN, a.get(id)!!.entryStatus)
        now = now.plusMinutes(1)
        a.update(id, TaskDraft("Купить хлеб и сыр", day = today))
        sync(a)
        now = now.plusMinutes(1)
        assertEquals(1, sync(b).imported!!.updated)
        assertEquals("Купить хлеб и сыр", b.get(id)!!.title)
    }

    @Test
    fun `размер и время документа не менялись — файл не читается вовсе`() = runBlocking {
        val a = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Купить хлеб", day = today))
        var file: ByteArray? = null
        var size = 0L
        var modified = 1L
        var reads = 0
        val tmp = java.nio.file.Files.createTempDirectory("pin-stat").toFile().also { dirs += it }
        suspend fun run() = FileSyncEngine.syncFiles(
            a, tmp,
            readInto = { f -> reads++; file?.let { f.writeBytes(it); true } ?: false },
            write = { f -> file = f.readBytes(); size = f.length(); modified += 1 },
            readBack = null,
            stat = { file?.let { FileSyncStat(size, modified) } },
        )
        assertTrue(run().written)
        // Файл не менялся (размер и время те же) и база тоже — документ не читается и не хэшируется.
        val before = reads
        val idle = run()
        assertFalse(idle.written)
        assertEquals(before, reads)
        // Правка в базе: файл по-прежнему не читается (сверка по размеру и времени), только записываются правки.
        now = now.plusMinutes(1)
        a.setDone(id, true)
        val edit = run()
        assertTrue(edit.written)
        assertEquals(before, reads)
        // Провайдер сменил время (файл трогали извне) — снова читаем целиком.
        modified += 100
        now = now.plusMinutes(1)
        run()
        assertEquals(before + 1, reads)
    }

    @Test
    fun `пустой или чужой файл не ломает данные`() = runBlocking {
        val a = device()
        a.create(TaskDraft("Задача", day = a.logicalDay().today()))
        file = ByteArray(0)
        assertTrue(sync(a).written)
        file = "не zip".toByteArray()
        val r = runCatching { sync(a) }
        assertTrue(r.isSuccess)
        assertEquals(1, a.exportFiles().count { it.path.startsWith("tasks/") })
    }

    @Test
    fun `оборванный файл чинится данными телефона`() = runBlocking {
        val a = device()
        a.create(TaskDraft("Задача", day = a.logicalDay().today()))
        sync(a)
        val good = file!!
        // Запись оборвалась на середине: половина архива.
        file = good.copyOf(good.size / 2)
        val report = sync(a)
        assertTrue(report.written)
        assertTrue(report.repaired)
        assertTrue(file!!.contentEquals(good))
    }

    @Test
    fun `файл, который другой ещё пишет, не чинится, а перечитывается`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        a.create(TaskDraft("Своя", day = today))
        val id = b.create(TaskDraft("Чужая", day = today))
        sync(b)
        val whole = file!!
        var reads = 0
        val tmp = java.nio.file.Files.createTempDirectory("pin-growing").toFile().also { dirs += it }
        val report = FileSyncEngine.syncFiles(
            a, tmp,
            // Первый раз читается половина — другой телефон пишет прямо сейчас, — а через паузу файл уже целый.
            readInto = { f -> reads++; f.writeBytes(if (reads == 1) whole.copyOf(whole.size / 2) else whole); true },
            write = { f -> file = f.readBytes() },
            readBack = { FileSyncEngine.md5(file!!) },
            repairDelayMs = 10,
        )
        assertEquals(2, reads)
        assertFalse("файл был целый — только его ещё писали", report.repaired)
        assertEquals("Чужая", a.get(id)!!.title)
        assertTrue(report.written)
        assertTrue(Archive.isComplete(file!!))
        now = now.plusMinutes(1)
        sync(b)
        assertTrue(b.exportFiles().any { it.text.contains("Своя") })
    }

    @Test
    fun `в файл успел записать другой — он перечитывается и сливается`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        a.create(TaskDraft("От А", day = today))
        val idB = b.create(TaskDraft("От Б", day = today))
        var remote: ByteArray? = null
        val tmp = java.nio.file.Files.createTempDirectory("pin-race").toFile().also { dirs += it }
        var writesA = 0
        val report = FileSyncEngine.syncFiles(
            a, tmp,
            readInto = { f -> remote?.let { f.writeBytes(it); true } ?: false },
            // А записывает — и следом в тот же файл пишет Б (своё, об А не знающее): сверка после записи не сходится.
            write = { f -> writesA++; remote = if (writesA == 1) Archive.toBytes(b.exportFiles(includeDeleted = true)) else f.readBytes() },
            readBack = { remote?.let { FileSyncEngine.md5(it) } },
            repairDelayMs = 0,
        )
        assertTrue(report.written)
        assertEquals(2, writesA)
        assertEquals("От Б", a.get(idB)!!.title)
        // В файле — объединение: обе задачи.
        val content = Archive.readContent(java.io.ByteArrayInputStream(remote!!))
        assertTrue(content.files.any { it.second.contains("От А") })
        assertTrue(content.files.any { it.second.contains("От Б") })
    }

    @Test
    fun `файл, оборванный между записями, не принимается за целый`() = runBlocking {
        val a = device()
        val today = a.logicalDay().today()
        a.create(TaskDraft("Первая", day = today))
        a.create(TaskDraft("Вторая", day = today))
        sync(a)
        val good = file!!
        // Обрыв ровно на границе записей: по порядку читается «целый» архив без хвоста.
        file = good.copyOf(lastLocalHeader(good))
        val report = sync(a)
        assertTrue(report.written)
        assertTrue(file!!.contentEquals(good))
        assertEquals(2, a.exportFiles().count { it.path.startsWith("tasks/") })
    }

    private fun lastLocalHeader(b: ByteArray): Int =
        (b.size - 4 downTo 1).first { b[it] == 0x50.toByte() && b[it + 1] == 0x4b.toByte() && b[it + 2] == 0x03.toByte() && b[it + 3] == 0x04.toByte() }

    @Test
    fun `вложения идут потоком, снятые — убираются на другом телефоне`() = runBlocking {
        val a = device(withFiles = true)
        val b = device(withFiles = true)
        val id = a.create(TaskDraft("Счёт", day = a.logicalDay().today()))
        val att = a.addAttachment(id, "Счёт.pdf", ByteArray(300_000) { (it % 251).toByte() })
        sync(a)
        sync(b)
        assertEquals(300_000L, b.attachmentFile(att)!!.length())
        now = now.plusMinutes(1)
        a.removeAttachment(id, att.id)
        sync(a)
        sync(b)
        assertFalse(b.attachmentFile(att)!!.exists())
    }

    @Test
    fun `вложений больше 50 МБ не прикрепить`() = runBlocking {
        val a = device(withFiles = true)
        val id = a.create(TaskDraft("Много файлов", day = a.logicalDay().today()))
        repeat(5) { a.addAttachment(id, "файл$it.bin", ByteArray(10 * 1024 * 1024)) }
        val r = runCatching { a.addAttachment(id, "ещё.bin", ByteArray(1024 * 1024)) }
        assertTrue(r.exceptionOrNull()?.message.orEmpty().contains("50 МБ"))
    }
}
