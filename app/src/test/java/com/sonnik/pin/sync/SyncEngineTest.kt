package com.sonnik.pin.sync

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Relation
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Диск в памяти: как настоящий, хранит MD5 и время изменения; умеет удалять — как чистится папка конфликтов. */
class FakeDrive(private val clock: () -> Long) : DriveStore, ConflictCleaner {
    val files = LinkedHashMap<String, Pair<RemoteFile, String>>()
    private var next = 0

    override suspend fun listAll() = files.values.map { it.first }
    override suspend fun download(file: RemoteFile) = files.getValue(file.id).second
    override suspend fun create(folder: String, name: String, key: String?, text: String, conflict: Boolean): RemoteFile {
        val f = RemoteFile("f${next++}", name, folder, key, md5Hex(text), clock(), conflict)
        files[f.id] = f to text
        return f
    }
    override suspend fun update(file: RemoteFile, folder: String, name: String, text: String): RemoteFile {
        val f = file.copy(name = name, folder = folder, md5 = md5Hex(text), modified = clock())
        files[f.id] = f to text
        return f
    }
    override suspend fun delete(file: RemoteFile) {
        files.remove(file.id)
    }

    /** Переименовать (перенести) файл на Диске руками, содержимое не трогая. */
    fun rename(key: String, name: String, folder: String? = null) {
        val (f, text) = files.values.single { it.first.key == key }
        files[f.id] = f.copy(name = name, folder = folder ?: f.folder) to text
    }

    /** Файл на Диске по ключу записи. */
    fun remote(key: String): RemoteFile = files.values.single { it.first.key == key }.first

    /** Старая копия конфликта в `Pin/conflicts`. */
    suspend fun conflict(name: String): RemoteFile = create("conflicts", name, null, "проигравшая версия", conflict = true)
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncEngineTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private var now = LocalDateTime.of(2026, 11, 2, 12, 0)
    private fun millis() = now.atZone(zone).toInstant().toEpochMilli()
    private val dbs = ArrayList<PinDatabase>()

    private fun device(): PinRepository {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        dbs += db
        return PinRepository(db) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
    }

    @After
    fun close() = dbs.forEach { it.close() }

    private fun tick(minutes: Long = 5) {
        now = now.plusMinutes(minutes)
    }

    @Test
    fun `два телефона через Диск`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Купить хлеб", day = today))
        a.savePerson(null, "Аня", Relation.WIFE.name, "", RecordEdits.Birthday(3, 8, null), listOf(7, 1))
        a.setDone(id, true)

        val first = SyncEngine(a, drive, zone).sync()
        assertEquals(4, first.created) // задача, день рождения, человек, журнал
        tick()
        val second = SyncEngine(b, drive, zone).sync()
        assertEquals(4, second.downloaded)
        val diff = b.exportFiles(includeDeleted = true).filter { f ->
            drive.files.values.firstOrNull { it.first.key == f.key }?.second != f.text
        }.joinToString(" || ") { f -> f.path + " LOCAL=" + f.text.replace("\n", "⏎") + " REMOTE=" + drive.files.values.firstOrNull { it.first.key == f.key }?.second?.replace("\n", "⏎") }
        assertEquals("лишняя отправка: $diff", 0, second.created + second.uploaded)
        assertEquals("Купить хлеб", b.get(id)!!.title)
        assertEquals(1, b.exportFiles().count { it.path.startsWith("journal/") })

        // Правка на B доходит до A.
        tick()
        b.update(id, TaskDraft("Купить хлеб и молоко", day = today))
        SyncEngine(b, drive, zone).sync()
        tick()
        val third = SyncEngine(a, drive, zone).sync()
        assertTrue(third.downloaded >= 1)
        assertEquals("Купить хлеб и молоко", a.get(id)!!.title)
        assertEquals("конфликты на A", 0, third.conflicts)

        // Повторная синхронизация ничего не гоняет.
        tick()
        val idle = SyncEngine(a, drive, zone).sync()
        assertEquals(SyncReport(0, 0, 0, 0), idle)

        // Удаление передаётся пометкой.
        tick()
        a.delete(id)
        SyncEngine(a, drive, zone).sync()
        tick()
        SyncEngine(b, drive, zone).sync()
        assertTrue(b.get(id)!!.deleted)
    }

    @Test
    fun independentEditsNeedNoDriveConflictCopy() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val b = device()
        val day = a.logicalDay().today()
        val id = a.create(TaskDraft("Task", day = day))
        SyncEngine(a, drive, zone).sync()
        tick()
        SyncEngine(b, drive, zone).sync()
        tick()
        a.update(id, TaskDraft("New", day = day))
        tick()
        b.reschedule(id, day + 1, reason = "Жду ответ")
        tick()
        SyncEngine(b, drive, zone).sync()
        tick()
        assertEquals(0, SyncEngine(a, drive, zone).sync().conflicts)
        assertEquals("New", a.get(id)!!.title)
        assertEquals(day + 1, a.get(id)!!.dueDay)
        assertTrue(drive.files.values.none { it.first.conflict })
    }

    @Test
    fun `конфликт — доступны оба варианта, дополнительная копия на Диске`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", day = today))
        SyncEngine(a, drive, zone).sync()
        tick()
        SyncEngine(b, drive, zone).sync()

        tick()
        a.update(id, TaskDraft("Отчёт (версия A)", day = today))
        tick()
        b.update(id, TaskDraft("Отчёт (версия B)", day = today))
        tick()
        SyncEngine(b, drive, zone).sync()
        tick()
        val report = SyncEngine(a, drive, zone).sync()
        assertEquals(1, report.conflicts)
        assertEquals("Отчёт (версия B)", a.get(id)!!.title)
        assertEquals(2, com.sonnik.pin.data.TaskMerge.conflicts(a.get(id)!!).single().options.size)
        val copy = drive.files.values.single { it.first.conflict }
        assertEquals("conflicts", copy.first.folder)
        assertTrue(copy.second.contains("Отчёт (версия A)"))
        // Копия конфликта не читается обратно.
        tick()
        SyncEngine(b, drive, zone).sync()
        assertEquals("Отчёт (версия B)", b.get(id)!!.title)
    }

    @Test fun ambiguousPersonRenameOnDriveKeepsLiteralReferences() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val id = a.create(TaskDraft("Отчёт", body = "Спросить [[Аня]]", day = a.logicalDay().today()))
        val person = a.savePerson(null, "Аня", Relation.FRIEND.name, "", null, emptyList())
        a.savePerson(null, "Аня", Relation.OTHER.name, "", null, emptyList())
        SyncEngine(a, drive, zone).sync()
        drive.rename("p:$person", "Анна Петрова.md")
        tick()
        SyncEngine(a, drive, zone).sync()
        assertEquals("name: Анна Петрова", nameLine(a.exportFiles().single { it.key == "p:$person" }.text))
        assertEquals("Спросить [[Аня]]", a.get(id)!!.body)
    }

    private fun nameLine(text: String) = text.lineSequence().first { it.startsWith("name: ") }

    @Test
    fun `переименование на Диске принимается — файл не переименовывается обратно`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", body = "Спросить [[Аня]] и [[Люди/Аня#Заметки]]", day = today))
        val personId = a.savePerson(null, "Аня", Relation.WIFE.name, "", RecordEdits.Birthday(3, 8, null), listOf(7, 1))
        SyncEngine(a, drive, zone).sync()
        assertEquals("tasks/${MdDoc.formatDay(today)} Отчёт.md", a.exportFiles().single { it.key == "e:$id" }.path)

        // Пользователь переименовал файлы на Диске, содержимое не трогал.
        drive.rename("e:$id", "2026-11-05 Отчёт за год.md")
        drive.rename("p:$personId", "Аня Петрова.md")
        tick()
        val report = SyncEngine(a, drive, zone).sync()
        assertEquals(2, report.renamed)
        assertEquals("Отчёт за год", a.get(id)!!.title)
        // Дата в имени файла — только обозначение файла, день задачи не меняется.
        assertEquals(today, a.get(id)!!.dueDay)
        assertEquals("name: Аня Петрова", nameLine(a.exportFiles().single { it.key == "p:$personId" }.text))
        // Упоминания и заголовок дня рождения — под новым именем, как при переименовании в приложении.
        assertEquals("Спросить [[Аня Петрова]] и [[Люди/Аня Петрова#Заметки]]", a.get(id)!!.body)
        assertEquals("Поздравить: Аня Петрова", a.allEntries().single { it.entryType == EntryType.BIRTHDAY }.title)
        // Файлы на Диске остались под именами, которые дал пользователь.
        assertEquals("2026-11-05 Отчёт за год.md", drive.remote("e:$id").name)
        assertEquals("Аня Петрова.md", drive.remote("p:$personId").name)

        // Повторная синхронизация ничего не гоняет; второе устройство получает новые имена и тоже не гоняет.
        tick()
        assertEquals(SyncReport(0, 0, 0, 0), SyncEngine(a, drive, zone).sync())
        val b = device()
        SyncEngine(b, drive, zone).sync()
        assertEquals("Отчёт за год", b.get(id)!!.title)
        tick()
        assertEquals(SyncReport(0, 0, 0, 0), SyncEngine(b, drive, zone).sync())
    }

    @Test
    fun `имя, какое Pin сам не пишет, возвращается, а файл в своей папке пользователя остаётся там`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        val personId = a.savePerson(null, "Аня", Relation.WIFE.name, "", null, listOf(7, 1))
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Отчёт", day = today))
        SyncEngine(a, drive, zone).sync()
        // Знак, который правило имён заменяет, — опечатка или имя по правилу старой версии.
        drive.rename("p:$personId", "Аня?.md")
        // Запись с датой в имени: имя без даты Pin не пишет. Сам файл перенесли в папку пользователя.
        drive.rename("e:$id", "Отчёт.md", folder = "archive")
        tick()
        val report = SyncEngine(a, drive, zone).sync()
        assertEquals(0, report.renamed)
        assertEquals("оба файла переписаны под правило имён", 2, report.uploaded)
        assertEquals("Аня.md", drive.remote("p:$personId").name)
        assertEquals("name: Аня", nameLine(a.exportFiles().single { it.key == "p:$personId" }.text))
        assertEquals("archive", drive.remote("e:$id").folder)
        assertEquals("${MdDoc.formatDay(today)} Отчёт.md", drive.remote("e:$id").name)

        // Следующая правка записи уезжает в ту же папку, имя — по правилу.
        tick()
        a.update(id, TaskDraft("Отчёт за год", day = today))
        assertEquals(0, SyncEngine(a, drive, zone).sync().renamed)
        assertEquals("archive", drive.remote("e:$id").folder)
        assertEquals("${MdDoc.formatDay(today)} Отчёт за год.md", drive.remote("e:$id").name)

        // Файл не «.md» — тоже не имя по правилу.
        tick()
        drive.rename("p:$personId", "Аня.txt")
        assertEquals(0, SyncEngine(a, drive, zone).sync().renamed)
        assertEquals("Аня.md", drive.remote("p:$personId").name)
        assertEquals("name: Аня", nameLine(a.exportFiles().single { it.key == "p:$personId" }.text))
    }

    @Test
    fun `старые копии конфликтов удаляются, свежие остаются`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        a.create(TaskDraft("Отчёт", day = a.logicalDay().today()))
        SyncEngine(a, drive, zone).sync()
        val old = drive.conflict("Отчёт (конфликт 2026-09-01 10-00).md")
        tick(TimeUnit.DAYS.toMinutes(20))
        val fresh = drive.conflict("Отчёт (конфликт 2026-09-21 10-00).md")
        tick(TimeUnit.DAYS.toMinutes(11))
        assertEquals(0, SyncEngine(a, drive, zone).sync().conflicts)
        assertTrue("копия 31-дневной давности удалена", old.id !in drive.files)
        assertTrue("копия 11-дневной давности осталась", fresh.id in drive.files)
    }

    @Test
    fun `копии конфликтов удаляются пакетом — не больше N за синхронизацию, старые раньше`() = runBlocking {
        val drive = FakeDrive(::millis)
        val a = device()
        a.create(TaskDraft("Отчёт", day = a.logicalDay().today()))
        SyncEngine(a, drive, zone).sync()
        val copies = (1..CONFLICT_DELETE_BATCH + 7).map { i -> tick(); drive.conflict("Копия $i.md") }
        tick(TimeUnit.DAYS.toMinutes(31))
        SyncEngine(a, drive, zone).sync()
        val left = copies.filter { it.id in drive.files }
        assertEquals(7, left.size)
        assertEquals("остались самые новые", copies.takeLast(7), left)
        // Остальные — в следующей синхронизации.
        tick()
        SyncEngine(a, drive, zone).sync()
        assertTrue(copies.none { it.id in drive.files })
    }

    @Test
    fun `отчёт последней синхронизации — для настроек`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val report = SyncReport(3, 1, 0, 2, 1)
        SyncWorker.saveReport(context, report)
        assertEquals(report, SyncWorker.lastReport(context).value)
    }
}
