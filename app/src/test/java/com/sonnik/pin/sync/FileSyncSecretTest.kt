package com.sonnik.pin.sync

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.MemorySharedFileSecret
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFile
import com.sonnik.pin.data.SharedFileSecret
import com.sonnik.pin.data.TaskDraft
import java.time.Clock
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Общий файл с паролем на телефоне: телефон с паролем читает закрытый файл и пишет закрытым, сверки идут по открытому
 * архиву; файл, закрытый паролем, которого здесь нет, не читают и не трогают — синхронизация останавливается и говорит,
 * что сделать; оборванный закрытый файл чинится данными телефона.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FileSyncSecretTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private var now = LocalDateTime.of(2026, 12, 15, 12, 0)
    private val dbs = ArrayList<PinDatabase>()
    private val dirs = ArrayList<java.io.File>()
    private val password = "пароль-длинный"

    private fun device(): PinRepository {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        dbs += db
        return PinRepository(db) { Clock.fixed(now.atZone(zone).toInstant(), zone) }
    }

    @After
    fun close() {
        dbs.forEach { it.close() }
        dirs.forEach { it.deleteRecursively() }
    }

    /** Файл на «Диске» — просто байты. */
    private var file: ByteArray? = null
    private var writes = 0
    private val broken: java.io.File = java.nio.file.Files.createTempDirectory("pin-broken").toFile().also { dirs += it }

    private fun secret(value: String? = password) = MemorySharedFileSecret().apply { value?.let(::set) }

    private suspend fun sync(repo: PinRepository, secret: SharedFileSecret? = null) =
        FileSyncEngine.sync(repo, { file }, { file = it; writes++ }, repairDelayMs = 0, brokenDir = broken, secret = secret)

    /** Записи в общем файле, если раскрыть его паролем [secret]. */
    /** Заголовки задач в общем файле, если раскрыть его паролем [secret]. */
    private fun titles(secret: SharedFileSecret): Set<String> = taskTitles(SharedFile.open(file!!, secret))

    /** Заголовки задач в открытом архиве: файлы в папке задач, название — поле `title` шапки. */
    private fun taskTitles(plain: ByteArray): Set<String> = Archive.readContent(plain.inputStream()).files
        .filter { (path, _) -> path.startsWith("tasks/") }
        .mapNotNull { (_, text) -> text.lineSequence().firstOrNull { it.startsWith("title:") }?.removePrefix("title:")?.trim() }
        .toSet()

    /** Как делает окно пароля: пароль сменился — файл перечитывают и записывают заново. */
    private suspend fun passwordChanged(repo: PinRepository) = repo.updateSettingsQuietly { it.copy(fileSyncHash = null, fileSyncStat = null) }

    @Test
    fun `телефон с паролем пишет закрытым, другой с тем же паролем читает, а без изменений файл не перезаписывается`() = runBlocking {
        val a = device()
        val b = device()
        val today = a.logicalDay().today()
        val id = a.create(TaskDraft("Купить хлеб", day = today))
        val sa = secret()
        val sb = secret()
        assertTrue(sync(a, sa).written)
        assertTrue("записан закрытым", SecretArchive.isEncrypted(file!!))
        assertFalse("внутри нет читаемых строк", String(file!!, Charsets.ISO_8859_1).contains("Купить хлеб"))

        now = now.plusMinutes(5)
        val second = sync(b, sb)
        assertEquals(1, second.imported!!.added)
        assertFalse("ничего не изменилось — файл не перезаписывается", second.written)
        assertEquals("Купить хлеб", b.get(id)!!.title)

        // Повтор без изменений ничего не пишет: закрытые байты каждый раз новые, сверяют открытый архив.
        val before = writes
        now = now.plusMinutes(5)
        sync(a, sa)
        sync(b, sb)
        assertEquals("без изменений — ни одной записи", before, writes)

        // Правка на B → закрытый файл → A.
        now = now.plusMinutes(5)
        b.update(id, TaskDraft("Купить хлеб и молоко", day = today))
        assertTrue(sync(b, sb).written)
        now = now.plusMinutes(5)
        sync(a, sa)
        assertEquals("Купить хлеб и молоко", a.get(id)!!.title)
        assertTrue("файл остался закрытым", SecretArchive.isEncrypted(file!!))
    }

    @Test
    fun `закрытый файл без пароля не читают и не трогают, а с паролем правки едут`() = runBlocking {
        // Другой телефон закрыл файл паролем.
        val other = device()
        val today = other.logicalDay().today()
        val id = other.create(TaskDraft("Тайное", day = today))
        sync(other, secret())
        val sealed = file!!

        // Этот телефон без пароля: своя правка есть, файла не раскрыть.
        val mine = device()
        mine.create(TaskDraft("Позвонить", day = today))
        val s = secret(null)
        val problem = assertThrows(SecretArchive.Problem::class.java) { runBlocking { sync(mine, s) } }
        assertEquals("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»", problem.message)
        assertArrayEquals("файл не тронут", sealed, file)
        assertEquals("правка никуда не делась", 1, mine.allEntries().size)

        // Задали пароль — обе правки в закрытом файле.
        s.set(password)
        val report = sync(mine, s)
        assertEquals(1, report.imported!!.added)
        assertTrue(report.written)
        assertTrue("файл остался закрытым", SecretArchive.isEncrypted(file!!))
        assertEquals(setOf("Тайное", "Позвонить"), titles(s))
        assertEquals("Тайное", mine.get(id)!!.title)
    }

    @Test
    fun `неверный пароль — другое объяснение, и файл тоже не трогают`() = runBlocking {
        val other = device()
        other.create(TaskDraft("Тайное", day = other.logicalDay().today()))
        sync(other, secret())
        val sealed = file!!
        val mine = device()
        mine.create(TaskDraft("Позвонить", day = other.logicalDay().today()))
        val wrong = secret("совсем другой пароль")
        val problem = assertThrows(SecretArchive.Problem::class.java) { runBlocking { sync(mine, wrong) } }
        assertEquals("Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»", problem.message)
        assertArrayEquals(sealed, file)
    }

    @Test
    fun `заданный пароль закрывает и открытый файл, а убранный открывает закрытый — и тогда пароль забывают`() = runBlocking {
        val a = device()
        val today = a.logicalDay().today()
        a.create(TaskDraft("Первое", day = today))
        val s = secret(null)
        assertTrue(sync(a, s).written)
        assertFalse("без пароля файл открыт", SecretArchive.isEncrypted(file!!))

        // Задали пароль: файл закрывается сразу, хотя данные те же.
        s.set(password)
        passwordChanged(a)
        assertTrue(sync(a, s).written)
        assertTrue("закрыт", SecretArchive.isEncrypted(file!!))
        assertEquals(setOf("Первое"), titles(s))

        // Убрали пароль: закрытый файл ещё читается старым паролем, а пишется открытым; записав открытый — пароль забывают.
        s.remove()
        assertEquals("пароль ещё помнят", password, s.password())
        a.create(TaskDraft("Второе", day = today))
        passwordChanged(a)
        assertTrue(sync(a, s).written)
        assertFalse("файл снова открыт", SecretArchive.isEncrypted(file!!))
        assertNull("пароль забыт", s.password())
        assertEquals(setOf("Первое", "Второе"), taskTitles(file!!))
    }

    @Test
    fun `оборванный закрытый файл чинится данными телефона — тоже закрытым`() = runBlocking {
        val a = device()
        a.create(TaskDraft("Важное", day = a.logicalDay().today()))
        val s = secret()
        sync(a, s)
        sync(a, s)
        // Запись оборвалась: в файле половина.
        val good = file!!
        file = good.copyOf(good.size / 2)
        passwordChanged(a)
        val report = sync(a, s)
        assertTrue("файл починен", report.repaired)
        assertTrue("починенный файл закрыт тем же паролем", SecretArchive.isEncrypted(file!!))
        assertEquals(setOf("Важное"), titles(s))
    }
}
