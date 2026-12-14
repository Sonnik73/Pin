package com.sonnik.pin.desktop

import com.sonnik.pin.data.MemorySharedFileSecret
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFile
import com.sonnik.pin.data.SharedFileSecret
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/** Считает чтения общего файла: закрытый файл без пароля не должны перечитывать каждый тик. */
private class CountingGate : FileGate() {
    val reads = AtomicInteger()

    override fun read(file: File): ByteArray {
        reads.incrementAndGet()
        return super.read(file)
    }
}

/**
 * Общий файл с паролем на компьютере: чтение раскрывает файл паролем устройства, запись закрывает им; файл, закрытый
 * паролем, которого на этом компьютере нет, не читают и не трогают — работают с копией и говорят, что сделать.
 */
class SharedFileStoreTest {
    @get:Rule
    val limit: Timeout = Timeout.seconds(120)

    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 12, 15).toEpochDay()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val root = java.nio.file.Files.createTempDirectory("pin-secret").toFile()
    private val share = File(root, "share")
    private val file = File(share, "Pin.zip")
    private val password = "пароль-длинный"

    @After
    fun cleanup() {
        scope.cancel()
        root.deleteRecursively()
    }

    private fun secret(value: String? = password) = MemorySharedFileSecret().apply { value?.let(::set) }

    private fun store(secret: SharedFileSecret, computer: String, gate: FileGate = FileGate()) = PinStore(
        scope, zone, LocalCopy(File(root, computer)), file.path, rememberPath = {}, gate = gate, secret = secret,
        folderTimeoutMs = 10_000, fileTimeoutMs = 10_000,
    )

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(400) {
            if (condition()) return
            delay(25)
        }
        throw AssertionError("не дождались: $what")
    }

    private suspend fun copyRead(s: PinStore) = waitUntil("копия прочитана") { !s.readingCopy }

    private fun task(name: String, at: Long) = { d: PinData -> Edits.create(d, Draft(name, day = today), at).first }

    /** Что в общем файле, если раскрыть его паролем [secret]. */
    private fun onDisk(secret: SharedFileSecret): PinData = PinData.read(SharedFile.open(file.readBytes(), secret), zone)

    /** Записать в общий файл «с другого устройства»: время изменения отодвигается, чтобы хранилище заметило смену. */
    private fun writeSealed(data: PinData, secret: SharedFileSecret) {
        file.writeBytes(SharedFile.seal(Edits.toBytes(data, zone), secret))
        file.setLastModified(file.lastModified() + 3_000)
    }

    @Test
    fun `с паролем открытый файл читается, а пишется закрытым — и читается тем же паролем`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(PinData.EMPTY, zone))
        val owner = secret()
        val s = store(owner, "a")
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        assertFalse("открытый файл остаётся открытым, пока его не переписали", SecretArchive.isEncrypted(file.readBytes()))

        s.commit(task("Купить хлеб", 1L))
        waitUntil("правка записана") { !s.unsaved }
        val sealed = file.readBytes()
        assertTrue("записан закрытым", SecretArchive.isEncrypted(sealed))
        assertFalse("внутри нет читаемых строк", String(sealed, Charsets.ISO_8859_1).contains("Купить хлеб"))
        assertEquals("Купить хлеб", PinData.read(SecretArchive.decrypt(sealed, password.toCharArray()), zone).entries.single().title)

        // Другой запуск на этом же компьютере — с тем же паролем — читает закрытый файл.
        val again = store(secret(), "a")
        again.tick()
        waitUntil("закрытый файл прочитан") { again.loaded?.data?.entries?.size == 1 }
        assertEquals("Купить хлеб", again.loaded?.data?.entries?.single()?.title)
        assertNull(again.problem)
    }

    @Test
    fun `закрытый файл без пароля не читают и не трогают, а с паролем читают и дописывают`() = runBlocking {
        share.mkdirs()
        writeSealed(task("Тайное", 1L)(PinData.EMPTY), secret())
        val before = file.readBytes()
        val stranger = secret(null)
        val gate = CountingGate()
        val b = store(stranger, "b", gate)
        b.tick()
        assertEquals("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»", b.problem)
        assertNull("данных из файла нет", b.loaded?.data)
        // Файл не менялся — его не перечитывают каждый тик (десятки мегабайт).
        assertEquals(1, gate.reads.get())
        b.tick()
        b.tick()
        assertEquals("файл не читают заново", 1, gate.reads.get())
        assertArrayEquals("файл не тронут", before, file.readBytes())

        // Ввели пароль в настройках — файл перечитывают.
        stranger.set(password)
        b.reload()
        b.tick()
        waitUntil("файл прочитан") { b.loaded?.data?.entries?.size == 1 }
        assertEquals(null, b.problem)
        assertTrue("файл остался закрытым", SecretArchive.isEncrypted(file.readBytes()))

        // Правка этого компьютера уезжает в закрытый файл.
        b.commit(task("Ещё дело", 2L))
        waitUntil("правка записана") { !b.unsaved }
        assertTrue("файл остался закрытым", SecretArchive.isEncrypted(file.readBytes()))
        assertEquals(setOf("Тайное", "Ещё дело"), onDisk(stranger).entries.map { it.title }.toSet())
    }

    @Test
    fun `неверный пароль — другое объяснение, и файл тоже не трогают`() = runBlocking {
        share.mkdirs()
        writeSealed(task("Тайное", 1L)(PinData.EMPTY), secret())
        val before = file.readBytes()
        val wrong = secret("совсем другой пароль")
        val s = store(wrong, "w")
        s.tick()
        assertEquals("Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»", s.problem)
        assertNull(s.loaded?.data)
        repeat(5) { s.tick() }
        assertArrayEquals(before, file.readBytes())
    }

    @Test
    fun `правки компьютера без пароля ждут в копии, пока файл не раскрылся`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Общее", 1L)(PinData.EMPTY), zone))
        val mine = secret(null)
        val s = store(mine, "c")
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data?.entries?.size == 1 }

        // Другой компьютер закрыл файл паролем и добавил своё.
        val other = Edits.create(PinData.read(file.readBytes(), zone), Draft("Тайное", day = today), 5L).first
        writeSealed(other, secret())
        val sealed = file.readBytes()
        s.tick()
        waitUntil("плашка о пароле") { s.problem != null }
        assertEquals("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»", s.problem)
        assertTrue("как без связи с файлом — с копией", s.offline)
        assertEquals(setOf("Общее"), s.loaded?.data?.entries?.map { it.title }?.toSet())

        // Правка видна сразу, ждёт в копии, файл не тронут.
        s.commit(task("Позвонить", 6L))
        waitUntil("правка в копии") { LocalCopy(File(root, "c")).load(file.path, zone)?.unsaved == true }
        repeat(5) { s.tick() }
        assertTrue("правка ждёт", s.unsaved)
        assertArrayEquals("файл не тронут", sealed, file.readBytes())

        // Ввели пароль — обе правки в файле, всё ещё закрытом.
        mine.set(password)
        s.reload()
        repeat(3) { s.tick() }
        waitUntil("правки уехали") { !s.unsaved }
        assertEquals(setOf("Общее", "Тайное", "Позвонить"), onDisk(mine).entries.map { it.title }.toSet())
        assertFalse("связь восстановлена", s.offline)
        assertEquals(null, s.problem)
    }

    @Test
    fun `убрали пароль — закрытый файл ещё читается старым паролем, а записав открытый, пароль забывают`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Первое", 1L)(PinData.EMPTY), zone))
        val owner = secret()
        val s = store(owner, "d")
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        s.commit(task("Второе", 2L))
        waitUntil("правка записана") { !s.unsaved }
        assertTrue("с паролем файл закрыт", SecretArchive.isEncrypted(file.readBytes()))

        // Убрали пароль: закрытый файл ещё раскрывается старым паролем (иначе не слить с ним правку), а пишется уже открытым.
        owner.remove()
        assertEquals("пароль ещё помнят — им раскрыть закрытый файл", password, owner.password())
        s.commit(task("Третье", 3L))
        waitUntil("правка записана") { !s.unsaved }
        assertFalse("файл снова открыт", SecretArchive.isEncrypted(file.readBytes()))
        assertNull("файл записан открытым — пароль забыт", owner.password())
        assertEquals(setOf("Первое", "Второе", "Третье"), PinData.read(file.readBytes(), zone).entries.map { it.title }.toSet())
    }

    @Test
    fun `оборванный закрытый файл заменяется данными компьютера — тоже закрытым`() = runBlocking {
        share.mkdirs()
        writeSealed(task("Важное", 1L)(PinData.EMPTY), secret())
        val owner = secret()
        val s = store(owner, "e")
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data?.entries?.size == 1 }
        copyRead(s)
        // Запись оборвалась: в файле половина.
        val good = file.readBytes()
        file.writeBytes(good.copyOf(good.size / 2))
        file.setLastModified(file.lastModified() + 3_000)
        repeat(30) { s.tick() }
        waitUntil("файл починен") { !s.unsaved && runCatching { onDisk(owner).entries.size == 1 }.getOrDefault(false) }
        assertTrue("починенный файл закрыт тем же паролем", SecretArchive.isEncrypted(file.readBytes()))
        assertEquals("Важное", onDisk(owner).entries.single().title)
    }
}
