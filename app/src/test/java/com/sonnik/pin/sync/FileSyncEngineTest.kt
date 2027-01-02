package com.sonnik.pin.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.data.oversizedAttachmentZip
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.reminderKey
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileSyncEngineTest {
    @Test
    fun `старое напоминание не отмечает, не откладывает и не переносит следующий повтор`() = runBlocking {
        val a = device()
        val day = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", day = day, timeMinutes = 570, repeat = com.sonnik.pin.engine.RepeatRule.Daily))
        val original = a.get(id)!!.toSnapshot()!!.reminderKey
        a.setDone(id, true, expected = original)
        val next = a.get(id)!!
        assertEquals(day + 1, next.dueDay)
        now = now.plusMinutes(5)
        a.setDone(id, true, expected = original)
        a.snooze(id, a.now() + 900_000L, expected = original)
        a.reschedule(id, day + 3, expected = original, reason = "Жду ответ")
        assertEquals(next, a.get(id))
    }

    @Test
    fun `при сохранении текста из открытого редактора отметка относится только к исходному повтору`() = runBlocking {
        val a = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", day = today, repeat = com.sonnik.pin.engine.RepeatRule.Daily))
        val opened = a.get(id)!!
        val draft = TaskDraft.of(opened, today).copy(opened = opened, title = "Новый заголовок")
        a.setDone(id, true)
        now = now.plusMinutes(5)
        a.saveAndToggle(id, draft, true)
        val current = a.get(id)!!
        assertEquals(today + 1, current.dueDay)
        assertEquals("Новый заголовок", current.title)
        assertEquals(1, a.doneBetween(today, today).first().size)
    }

    @Test
    fun `провайдер сообщил о файле, но чтение недоступно — запись запрещена`() = runBlocking {
        val a = device()
        val temp = java.nio.file.Files.createTempDirectory("pin-unavailable").toFile().also { dirs += it }
        var attempts = 0
        val error = runCatching {
            FileSyncEngine.syncFiles(a, temp, readInto = { false }, write = { attempts++ },
                stat = { FileSyncStat(100, 1) })
        }
        assertTrue(error.isFailure)
        assertEquals(0, attempts)
    }

    @Test
    fun `другой телефон записал данные во время подготовки архива`() = runBlocking {
        val a = device()
        val b = device()
        val day = a.logicalDay().today()
        a.create(TaskDraft("Локальная", day = day))
        b.create(TaskDraft("Общая", day = day))
        val changed = Archive.toBytes(b.exportFiles(true))
        val temp = java.nio.file.Files.createTempDirectory("pin-shared").toFile().also { dirs += it }
        var remote = Archive.toBytes(emptyList())
        var writes = 0
        val result = FileSyncEngine.syncFiles(a, temp,
            readInto = { target -> target.writeBytes(remote); remote = changed; true },
            write = { target -> remote = target.readBytes(); writes++ },
            readBack = { FileSyncEngine.md5(remote) },
            stat = { FileSyncStat(100, 1) })
        assertTrue(result.written)
        assertEquals(1, writes)
        val files = Archive.readContent(remote.inputStream()).files
        assertTrue(files.any { it.second.contains("Локальная") })
        assertTrue(files.any { it.second.contains("Общая") })
    }


    @Test
    fun `два устройства закрыли один повтор — отмена тоже доходит до обоих`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", day = today, repeat = com.sonnik.pin.engine.RepeatRule.Daily))
        sync(a)
        sync(b)
        for (repo in listOf(a, b)) {
            now = now.plusSeconds(5)
            repo.setDone(id, true)
        }
        sync(a)
        sync(b)
        sync(a)
        val third = device()
        sync(third)
        for (repo in listOf(a, b, third)) {
            assertEquals(1, repo.dayStats(today, today).single().done)
            assertEquals(1, repo.doneBetween(today, today).first().size)
        }
        now = now.plusSeconds(5)
        a.setDone(id, false)
        sync(a)
        sync(b)
        sync(third)
        assertEquals(0, b.doneBetween(today, today).first().size)
        assertEquals(0, third.doneBetween(today, today).first().size)
    }

    @Test
    fun `открытый редактор сохраняет независимую правку и оба варианта спорного поля`() = runBlocking {
        val a = device()
        val b = device()
        val id = a.create(TaskDraft("Тема", "До", day = a.logicalDay().today()))
        sync(a)
        sync(b)
        val opened = a.get(id)!!
        val draft = TaskDraft.of(opened, 0).copy(opened = opened)
        now = now.plusSeconds(5)
        b.update(id, draft.copy(body = "Новый текст"))
        sync(b)
        sync(a)
        now = now.plusSeconds(5)
        a.update(id, draft.copy(title = "Моя тема"))
        sync(a)
        sync(b)
        assertEquals("Новый текст", b.get(id)!!.body)
        assertTrue(TaskMerge.conflicts(b.get(id)!!).isEmpty())
        now = now.plusSeconds(5)
        a.update(id, draft.copy(body = "Мой текст"))
        sync(a)
        sync(b)
        val conflict = TaskMerge.conflicts(b.get(id)!!).single()
        assertEquals(setOf("Мой текст", "Новый текст"), conflict.options.map { it.entry.body }.toSet())
    }

    @Test fun spouseAndContactDetailsSurviveSyncRenameAndDeletion() = runBlocking {
        val first = device()
        val second = device()
        val a = first.savePerson(null, "Иван", "FRIEND", "", null, emptyList())
        val b = first.savePerson(null, "Анна", "FAMILY", "", null, emptyList())
        sync(first)
        sync(second)
        now = now.plusSeconds(5)
        val links = "https://example.org/a\nhttps://t.me/ivan"
        first.savePerson(a, "Иван", "FRIEND", "", null, emptyList(), ContactDraft("+7 123", links, spouseId = b))
        now = now.plusSeconds(5)
        second.savePerson(b, "Анна П.", "FAMILY", "Заметка", null, emptyList(), ContactDraft("01234"))
        sync(first)
        sync(second)
        sync(first)
        val fresh = device()
        sync(fresh)
        for (repo in listOf(first, second, fresh)) {
            val people = repo.people.first()
            val ivan = people.single { it.id == a }
            val anna = people.single { it.id == b }
            assertEquals("+7 123", ivan.phone)
            assertEquals(links, ivan.socialLinks)
            assertEquals("Анна П.", ContactDraft.of(ivan, people).spouseName)
            assertEquals(a, anna.spouseId)
            assertEquals("01234", anna.phone)
            assertEquals("Заметка", anna.note)
        }
        now = now.plusSeconds(5)
        first.deletePerson(a)
        sync(first)
        sync(second)
        assertNull(second.people.first().single().spouseId)
        assertEquals("01234", second.people.first().single().phone)
        assertFalse(sync(second).written)
    }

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

    /** Копии испорченного файла — своя временная папка на проверку (убирается за собой). */
    private val broken: java.io.File = java.nio.file.Files.createTempDirectory("pin-broken").toFile().also { dirs += it }

    /** Оборванный архив перечитывается без паузы — проверкам ждать нечего. */
    private suspend fun sync(repo: PinRepository) =
        FileSyncEngine.sync(repo, { file }, { file = it; writes++ }, repairDelayMs = 0, brokenDir = broken)

    @Test
    fun missingLocalHeaderLeavesSharedFileIntact() = runBlocking {
        val a = device()
        val source = Archive.toBytes(listOf(MdFiles.File("notes/a.md", "# A"), MdFiles.File("notes/b.md", "# B")))
        val name = "Pin/notes/b.md"
        source[cut(source, name, 0).size - name.length - 30] = 0
        file = source.copyOf()
        val result = runCatching { sync(a) }
        assertEquals(0, writes)
        assertArrayEquals(source, file)
        assertTrue(result.isFailure)
        assertTrue(a.exportFiles().isEmpty())
    }

    @Test
    fun skippedAttachmentLeavesSharedFileIntact() = runBlocking {
        val a = device(withFiles = true)
        val source = oversizedAttachmentZip()
        file = source.copyOf()
        val result = runCatching { sync(a) }
        assertEquals(0, writes)
        assertArrayEquals(source, file)
        assertTrue(result.isFailure)
    }

    @Test
    fun failedRescueCopyPreventsOverwrite() = runBlocking {
        val a = device()
        val invalidDir = java.io.File(broken, "file").apply { writeText("x") }
        val source = byteArrayOf(1, 2, 3)
        file = source.copyOf()
        val result = runCatching {
            FileSyncEngine.sync(a, { file }, { file = it; writes++ }, repairDelayMs = 0, brokenDir = invalidDir)
        }
        assertEquals(0, writes)
        assertArrayEquals(source, file)
        assertTrue(result.isFailure)
    }

    @Test
    fun offlineFieldEditsAndResolutionRoundTrip() = runBlocking {
        val phone = device()
        val pc = device()
        val day = phone.logicalDay().today()
        val id = phone.create(TaskDraft("Отчёт", day = day))
        sync(phone)
        sync(pc)
        now = now.plusSeconds(5)
        phone.update(id, TaskDraft("Новый отчёт", day = day))
        now = now.plusSeconds(5)
        pc.reschedule(id, day + 1, reason = "Жду ответ")
        sync(phone)
        sync(pc)
        sync(phone)
        for (repo in listOf(phone, pc)) {
            val task = repo.get(id)!!
            assertEquals("Новый отчёт", task.title)
            assertTrue(task.shownComments().single().text.endsWith("Жду ответ"))
            assertEquals(day + 1, task.dueDay)
            assertTrue(TaskMerge.conflicts(task).isEmpty())
        }

        now = now.plusSeconds(1)
        phone.update(id, TaskDraft("Телефон", day = day + 1, tags = listOf("important")))
        pc.update(id, TaskDraft("ПК", day = day + 1, body = "Описание"))
        sync(pc)
        sync(phone)
        val stale = file!!
        val fresh = device()
        sync(fresh)
        val conflict = TaskMerge.conflicts(fresh.get(id)!!).single()
        assertEquals(setOf("Телефон", "ПК"), conflict.options.map { it.entry.title }.toSet())
        now = now.plusSeconds(5)
        assertTrue(fresh.resolveConflict(conflict, conflict.options.indexOfFirst { it.entry.title == "Телефон" }))
        assertFalse(fresh.resolveConflict(conflict, 0))
        sync(fresh)
        sync(phone)
        sync(pc)
        file = stale
        assertTrue(sync(pc).written)
        for (repo in listOf(phone, pc, fresh)) {
            assertFalse(sync(repo).written)
            val task = repo.get(id)!!
            assertEquals("Телефон", task.title)
            assertEquals("Описание", task.body)
            assertEquals("important", task.tags)
            assertTrue(TaskMerge.conflicts(task).isEmpty())
        }
    }

    /** Архив [zip], оборванный в [into] байтах от начала данных записи [entry]: сама запись испорчена, всё за ней не читается. */
    private fun cut(zip: ByteArray, entry: String, into: Int = 10): ByteArray {
        val n = entry.toByteArray(Charsets.UTF_8)
        val at = (0..zip.size - n.size - 30).first { i ->
            zip[i] == 0x50.toByte() && zip[i + 1] == 0x4b.toByte() && zip[i + 2] == 0x03.toByte() && zip[i + 3] == 0x04.toByte() &&
                n.indices.all { zip[i + 30 + it] == n[it] }
        }
        return zip.copyOf(at + 30 + n.size + into)
    }

    private fun taskEntry(day: Long, title: String) = "Pin/tasks/${java.time.LocalDate.ofEpochDay(day)} $title.md"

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
    fun `совпадение размера и времени не отменяет проверку содержимого`() = runBlocking {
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
        // Файл не менялся (размер и время те же) и база тоже — сравниваем отпечаток без распаковки.
        val before = reads
        val idle = run()
        assertFalse(idle.written)
        assertEquals(before + 1, reads)
        // Чтение и дополнительная сверка перед записью при правке базы.
        now = now.plusMinutes(1)
        a.setDone(id, true)
        val edit = run()
        assertTrue(edit.written)
        assertEquals(before + 3, reads)
        // Провайдер сменил время (файл трогали извне) — снова читаем целиком.
        modified += 100
        now = now.plusMinutes(1)
        run()
        assertEquals(before + 4, reads)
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
    fun `оборванный файл чинится данными телефона, целая часть из него сливается, копия — в папке`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        a.create(TaskDraft("Своя", day = today))
        sync(a)
        val first = b.create(TaskDraft("Чужая 1", day = today))
        val second = b.create(TaskDraft("Чужая 2", day = today))
        b.create(TaskDraft("Чужая 3", day = today))
        sync(b)
        val good = file!!
        // Запись «Чужая 2» оборвалась на середине: «Своя» и «Чужая 1» целые, «Чужая 3» — за обрывом.
        val entry = taskEntry(today, "Чужая 2")
        val cut = cut(good, entry)
        file = cut
        val report = sync(a)
        assertTrue(report.written)
        assertTrue(report.repaired)
        assertEquals(entry, report.brokenAt)
        assertNotNull(report.brokenCopy)
        // Что было в файле от другого телефона и читается целиком, слилось с базой — прежде это пропадало без следа.
        assertEquals("Чужая 1", a.get(first)!!.title)
        assertNull(a.get(second))
        // Копия испорченного файла — ровно оборванные байты; сам файл перезаписан уже целым.
        assertArrayEquals(cut, java.io.File(report.brokenCopy!!).readBytes())
        assertTrue(Archive.isComplete(file!!))
        val titles = Archive.readContent(java.io.ByteArrayInputStream(file!!)).files.map { it.second }.filter { it.contains("title:") }
        assertEquals(setOf("Своя", "Чужая 1"), titles.map { it.lineSequence().first { l -> l.startsWith("title:") }.removePrefix("title: ") }.toSet())
    }

    @Test
    fun `копий испорченного файла хранится не больше двух — старые удаляются`() = runBlocking {
        val a = device()
        val today = a.logicalDay().today()
        repeat(5) { a.create(TaskDraft("Задача $it", day = today)) }
        sync(a)
        val good = file!!
        // Четыре починки подряд, обрыв каждый раз в другом месте.
        val cuts = (1..4).map { cut(good, taskEntry(today, "Задача $it")) }
        val copies = cuts.mapIndexed { i, bytes ->
            now = now.plusMinutes(i + 1L)
            file = bytes
            val report = sync(a)
            assertTrue(report.repaired)
            java.io.File(report.brokenCopy!!)
        }
        val kept = broken.listFiles()!!.sortedBy { it.name }
        assertEquals(2, kept.size)
        // Остались две новые, каждая — ровно тот испорченный файл.
        assertEquals(copies.takeLast(2), kept)
        assertTrue(kept.zip(cuts.takeLast(2)).all { (f, bytes) -> f.readBytes().contentEquals(bytes) })
        assertTrue(file!!.contentEquals(good))
    }

    @Test
    fun `обрыв посреди вложения — записи читаются, недописанное вложение не остаётся`() = runBlocking {
        val a = device(withFiles = true)
        val b = device(withFiles = true)
        val id = a.create(TaskDraft("Счёт", day = a.logicalDay().today()))
        val att = a.addAttachment(id, "Счёт.pdf", ByteArray(300_000) { (it % 251).toByte() })
        sync(a)
        file = cut(file!!, "Pin/${att.path}", into = 1_000)
        val report = sync(b)
        assertTrue(report.repaired)
        assertEquals("Pin/${att.path}", report.brokenAt)
        // Записи до вложения прочитаны; оборванное вложение — ни целиком, ни половиной.
        assertEquals("Счёт", b.get(id)!!.title)
        assertFalse(b.attachmentFile(att)!!.exists())
        assertFalse(java.io.File(b.attachmentFile(att)!!.parentFile, b.attachmentFile(att)!!.name + ".part").exists())
        // У первого телефона вложение целое — следующим обменом оно возвращается в файл и доезжает второму.
        assertTrue(sync(a).written)
        assertEquals(1, Archive.readContent(java.io.ByteArrayInputStream(file!!)).blobs.size)
        now = now.plusMinutes(1)
        sync(b)
        assertEquals(300_000L, b.attachmentFile(att)!!.length())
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
        val cut = good.copyOf(lastLocalHeader(good))
        file = cut
        val report = sync(a)
        assertTrue(report.written)
        // Файла хвост не хватает — он починен; чтение остановилось между записями, какой не прочиталось, не известно.
        assertTrue(report.repaired)
        assertEquals("", report.brokenAt)
        assertArrayEquals(cut, java.io.File(report.brokenCopy!!).readBytes())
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
    fun `копия до записи сохраняется локально, меняется целиком и не переживает отключение`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = FileSyncSettings(context)
        val checked = java.io.File(context.cacheDir, "checked.zip")
        val next = java.io.File(context.cacheDir, "next.zip").apply { writeText("new") }
        settings.update { FileSyncState(uri = "content://pin/shared") }
        val initial = settings.state.value
        try {
            for (bytes in listOf("version-one".toByteArray(), "version-two".toByteArray())) {
                val hash = checked.outputStream().use { FileSyncEngine.readRevision(bytes.inputStream(), it) }
                assertEquals(FileSyncEngine.md5(bytes), hash)
                settings.beforeReplace(initial, checked, next)
                assertEquals(context.noBackupFilesDir, settings.previous.parentFile)
                assertTrue(FileSyncSettings(context).state.value.hasPrevious)
                assertArrayEquals(bytes, settings.previous.readBytes())
            }
            // Перезапуск обязательной проверки после смены пароля отменяет старую запись.
            settings.update { it.copy(refreshId = "new") }
            assertFalse(settings.previous.exists())
            checked.writeText("open")
            assertTrue(runCatching { settings.beforeReplace(initial, checked, next) }.exceptionOrNull() is kotlinx.coroutines.CancellationException)
            val fresh = settings.state.value
            next.outputStream().use { out ->
                com.sonnik.pin.data.SecretArchive.write(out, "pin-test".toCharArray()) { it.write(byteArrayOf(1)) }
            }
            settings.beforeReplace(fresh, checked, next)
            assertFalse(settings.previous.exists())
            next.copyTo(checked, overwrite = true)
            settings.beforeReplace(fresh, checked, next)
            assertArrayEquals(next.readBytes(), settings.previous.readBytes())
            settings.update { FileSyncState() }
            assertFalse(settings.previous.exists())
            assertFalse(FileSyncSettings(context).state.value.hasPrevious)
        } finally {
            settings.update { FileSyncState() }
            checked.delete()
            next.delete()
        }
    }

    @Test
    fun `копия испорченного файла хранится вне резервной копии и удаляется вместе со строкой в настройках`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val app = context.applicationContext as com.sonnik.pin.PinApp
        val dir = FileSyncWorker.brokenDir(context).apply { mkdirs() }
        val copy = java.io.File(dir, "Pin-broken 2026-11-02 13-00-00.zip").apply { writeBytes(byteArrayOf(1, 2)) }
        // Папка без резервного копирования: копии величиной с Pin.zip не выходят в облачную копию Android (квота 25 МБ).
        assertEquals(context.noBackupFilesDir, dir.parentFile)
        app.fileSync.update { it.copy(brokenCopy = copy.path, brokenAt = "Pin/tasks/x.md") }
        // Путь копии и точка обрыва переживут перезапуск — они в настройках.
        assertEquals(copy.path, FileSyncSettings(context).state.value.brokenCopy)
        assertEquals("Pin/tasks/x.md", FileSyncSettings(context).state.value.brokenAt)
        FileSyncWorker.deleteBrokenCopy(context)
        assertFalse(copy.exists())
        assertNull(app.fileSync.state.value.brokenCopy)
        assertNull(app.fileSync.state.value.brokenAt)
        app.fileSync.update { FileSyncState() }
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
