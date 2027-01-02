package com.sonnik.pin.desktop

import androidx.compose.ui.window.TrayState
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout

/**
 * Общая папка, которая не отвечает: обращения стоят, сколько их ни жди, пока тест не отпустит ([release]) — как выключенный
 * компьютер с папкой или Диск, держащий файл. Держать можно все обращения рода или только к одному файлу.
 */
private class StuckGate : FileGate() {
    enum class Call { STAMP, READ, UPDATE }

    private class Held(val call: Call, val file: File?, val latch: CountDownLatch)

    private val held = ArrayList<Held>()

    /** Сколько обращений стоит прямо сейчас. */
    val waiting = AtomicInteger()
    val updates = AtomicInteger()
    val completedUpdates = AtomicInteger()

    /** Время изменения, которое gate сообщает вместо настоящего: файл «менялся в ту же секунду» (флешка: шаг времени — две секунды). Размер — настоящий. */
    var fixedModified: Long? = null

    /** Отпечаток целиком, который gate сообщает вместо настоящего: та же секунда и тот же размер. */
    var fixed: FileStamp? = null

    /** Держать обращения [call] (только к файлу [file], если назван), пока их не отпустят. */
    fun hold(call: Call, file: File? = null) = synchronized(held) { held += Held(call, file, CountDownLatch(1)) }

    fun release(call: Call) = synchronized(held) { held.filter { it.call == call }.also { held.removeAll(it.toSet()) } }.forEach { it.latch.countDown() }

    private fun pass(call: Call, file: File) = synchronized(held) { held.firstOrNull { it.call == call && (it.file == null || it.file == file) } }?.latch?.let {
        waiting.incrementAndGet()
        try {
            it.await()
        } finally {
            waiting.decrementAndGet()
        }
    }

    override fun stamp(file: File): FileStamp {
        pass(Call.STAMP, file)
        val real = super.stamp(file)
        return fixed ?: fixedModified?.let { real.copy(modified = it) } ?: real
    }

    override fun read(file: File): ByteArray {
        pass(Call.READ, file)
        return super.read(file)
    }

    override fun <T> update(file: File, transform: (ByteArray) -> Pair<T, ByteArray>): T {
        updates.incrementAndGet()
        pass(Call.UPDATE, file)
        return super.update(file, transform).also { completedUpdates.incrementAndGet() }
    }
}

/** Копия, чьё чтение длится, сколько скажет тест: задержанные копии читаются только после [release]. */
private class SlowCopy(dir: File) : LocalCopy(dir) {
    private val held = HashMap<String, CountDownLatch>()

    /** Сколько раз начинали читать. */
    val entered = AtomicInteger()

    fun hold(path: String) = synchronized(held) { held[path] = CountDownLatch(1) }

    fun release(path: String? = null) = synchronized(held) { held.filterKeys { path == null || it == path }.values.forEach { it.countDown() } }

    override fun load(path: String, zone: ZoneId): Copy? {
        entered.incrementAndGet()
        synchronized(held) { held[path] }?.await()
        return super.load(path, zone)
    }
}

/** Работа с общим файлом: чтение, запись, работа без связи и возвращение файла. */
class PinStoreTest {
    /** Висящая папка в тесте не должна держать прогон минутами: не закончился за это время — падение, а не ожидание. */
    @get:Rule
    val limit: Timeout = Timeout.seconds(120)

    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 11, 8).toEpochDay()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val root = java.nio.file.Files.createTempDirectory("pin-store").toFile()
    private val share = File(root, "share")
    private val file = File(share, "Pin.zip")
    private val local = LocalCopy(File(root, "local"))

    @After
    fun cleanup() {
        scope.cancel()
        root.deleteRecursively()
    }

    /** Хранилище с ожиданиями по умолчанию: щедрыми — сервер сборки медленный и холодный, первый шаг на нём может занять секунды; зависящая папка — только в тестах, которые задают короткое ожидание сами. */
    private fun store(
        path: String? = file.path,
        gate: FileGate = FileGate(),
        copy: LocalCopy = local,
        notify: (String, String) -> Unit = { _, _ -> },
        folderTimeoutMs: Long = 10_000,
        fileTimeoutMs: Long = 10_000,
        now: () -> Long = System::currentTimeMillis,
        pack: (PinData, ZoneId) -> ByteArray = { d, z -> Edits.toBytes(d, z) },
    ) = PinStore(
        scope, zone, copy, path, rememberPath = {}, gate = gate, notify = notify,
        folderTimeoutMs = folderTimeoutMs, fileTimeoutMs = fileTimeoutMs, now = now, pack = pack,
    )

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(400) {
            if (condition()) return
            delay(25)
        }
        throw AssertionError("не дождались: $what")
    }

    /** Копия на компьютере читается в фоне: дожидаемся её, прежде чем судить о состоянии. */
    private suspend fun copyRead(s: PinStore) = waitUntil("копия прочитана") { !s.readingCopy }

    /** После восстановления папки повторяем попытки тем же способом, что и приложение. */
    private suspend fun waitForSharedWrite(s: PinStore) {
        val watcher = scope.launch { s.watch() }
        try {
            waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        } finally {
            watcher.cancel()
        }
    }

    private fun onDisk(f: File = file): PinData = PinData.read(f.readBytes(), zone)

    private fun titles(d: PinData?) = d?.entries?.map { it.title }

    /** Архив копии, как он лежит на диске. */
    private fun copyBytes(): ByteArray = File(root, "local").listFiles { f -> f.name.endsWith(".zip") }!!.single().readBytes()

    private fun task(name: String, day: Long = today) = Edits.create(PinData.EMPTY, Draft(name, day = day), 1L).first

    /** Записать в общий файл «с другого устройства». Время изменения отодвигается: у файловой системы оно меняется шагом в несколько миллисекунд, и две записи подряд получили бы одно и то же. */
    private fun writeFile(bytes: ByteArray, f: File = file) {
        f.writeBytes(bytes)
        f.setLastModified(f.lastModified() + 3_000)
    }

    /** Где начинается последний элемент архива — заголовок «PK\u0003\u0004». */
    private fun lastEntryAt(bytes: ByteArray): Int = (bytes.size - 4 downTo 1).first {
        bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() && bytes[it + 2] == 0x03.toByte() && bytes[it + 3] == 0x04.toByte()
    }

    private fun start() {
        share.mkdirs()
        writeFile(Edits.toBytes(PinData.EMPTY, zone))
    }

    @Test
    fun failedCopyAtSwitchCanBeRetriedWithoutTouchingNewProfile() = runBlocking {
        start()
        val second = File(share, "Второй.zip")
        writeFile(Edits.toBytes(task("Вторая"), zone), second)
        val blocked = AtomicBoolean(false)
        val failed = CountDownLatch(1)
        val copy = LocalCopy(File(root, "local")) { p ->
            if (p == file.path && blocked.get()) {
                failed.countDown()
                throw java.io.IOException("copy busy")
            }
            p
        }
        val gate = StuckGate()
        val s = store(copy = copy, gate = gate)
        s.tick()
        waitUntil("начальная копия") { s.loaded != null && !s.readingCopy && !s.busy }
        gate.hold(StuckGate.Call.UPDATE, file)
        try {
            blocked.set(true)
            s.flushEditor = { assertTrue(s.commit { task("Последняя правка") }) }
            s.choose(second.path)
            s.tick()
            assertTrue(failed.await(5, TimeUnit.SECONDS))
            waitUntil("новый профиль") { titles(s.loaded?.data) == listOf("Вторая") && !s.busy && !s.readingCopy }
            assertFalse("правка прежнего профиля не должна считаться сохранённой", s.drain(2000))
            assertTrue(s.previousCopyPending)
            assertTrue(s.copyProblem.orEmpty().contains("copy busy"))
            assertFalse(s.unsaved)
            blocked.set(false)
            s.retryCopy()
            waitUntil("повторная запись первого профиля") {
                local.load(file.path, zone)?.let { it.unsaved && titles(it.data) == listOf("Последняя правка") } == true && s.copyProblem == null
            }
            assertTrue(s.drain(2000))
            assertFalse(s.previousCopyPending)
            assertEquals(listOf("Вторая"), titles(onDisk(second)))
        } finally {
            gate.release(StuckGate.Call.UPDATE)
        }
    }

    @Test
    fun immediateReturnWhilePreviousCopyIsBlocked() = runBlocking {
        start()
        val second = File(share, "Второй.zip")
        writeFile(Edits.toBytes(task("Вторая"), zone), second)
        val blockOnce = AtomicBoolean(false)
        val saving = CountDownLatch(1)
        val release = CountDownLatch(1)
        val copy = LocalCopy(File(root, "local")) { p ->
            if (p == file.path && blockOnce.compareAndSet(true, false)) {
                saving.countDown()
                check(release.await(10, TimeUnit.SECONDS))
            }
            p
        }
        val gate = StuckGate()
        val s = store(copy = copy, gate = gate)
        s.tick()
        waitUntil("начальная копия") { s.loaded != null && !s.readingCopy && !s.busy }
        gate.hold(StuckGate.Call.UPDATE, file)
        try {
            blockOnce.set(true)
            s.flushEditor = { assertTrue(s.commit { task("В пути") }) }
            s.choose(second.path)
            assertTrue(saving.await(5, TimeUnit.SECONDS))
            s.choose(file.path)
            assertEquals(listOf("В пути"), titles(s.loaded?.data))
            assertTrue(s.unsaved)
        } finally {
            release.countDown()
            gate.release(StuckGate.Call.UPDATE)
        }
        waitUntil("первая правка дошла в первый файл") { !s.unsaved && titles(onDisk()) == listOf("В пути") }
        assertEquals(listOf("Вторая"), titles(onDisk(second)))
    }

    @Test
    fun lastNoteEditBeforeExitAndProfileSwitch() = runBlocking {
        start()
        val s = store()
        s.tick()
        waitUntil("открыт первый файл") { s.loaded?.data != null && !s.readingCopy }
        val first = com.sonnik.pin.data.NoteDraft("Первая", "До правки")
        fun save(before: com.sonnik.pin.data.NoteDraft?, after: com.sonnik.pin.data.NoteDraft) {
            assertTrue(s.commit { Edits.saveNote(it, com.sonnik.pin.data.NoteEdit("n", before, after), System.currentTimeMillis()) })
        }
        save(null, first)
        val last = first.copy(body = "Последние символы")
        // Редактор ещё ждёт задержку автосохранения, пользователь сразу выходит.
        s.flushEditor = { save(first, last) }
        assertTrue(s.drain(5000))
        assertEquals(last.body, onDisk().byId.getValue("n").body)

        val second = File(share, "Второй.zip")
        writeFile(Edits.toBytes(PinData.EMPTY, zone), second)
        val changed = last.copy(body = "Перед сменой файла")
        s.flushEditor = { save(last, changed) }
        s.choose(second.path)
        s.tick()
        waitUntil("открыт второй файл") { s.loaded?.data != null && !s.readingCopy }
        assertNull(s.flushEditor)
        assertFalse("заметка осталась в первом файле", s.loaded!!.data!!.byId.containsKey("n"))
        waitUntil("сохранена копия первого файла") {
            onDisk().byId["n"]?.body == changed.body || local.load(file.path, zone)?.data?.byId?.get("n")?.body == changed.body
        }
    }

    @Test
    fun existingPersonCanBeEditedWithoutTaskWithSameId() = runBlocking {
        start()
        val (original, id) = Edits.savePerson(PinData.EMPTY, null, "Аня", "FRIEND", "Заметка", null, emptyList(), today, 1000)
        writeFile(Edits.toBytes(original, zone))
        val s = store()
        s.tick()
        waitUntil("данные прочитаны") { s.loaded?.data?.people?.size == 1 }
        val draft = com.sonnik.pin.data.ContactDraft("+7 123", "https://example.org", "Иван")
        assertTrue(s.commitPerson(id) {
            Edits.savePerson(it, id, "Анна", "FRIEND", "Заметка", null, emptyList(), today, 2000, draft).first
        })
        waitUntil("пара сохранена") { !s.unsaved && onDisk().people.size == 2 }
        val people = onDisk().people
        val anna = people.single { it.id == id }
        val ivan = people.single { it.id != id }
        assertEquals("Анна", anna.name)
        assertEquals("+7 123", anna.phone)
        assertEquals("https://example.org", anna.socialLinks)
        assertEquals(ivan.id, anna.spouseId)
        assertEquals(id, ivan.spouseId)
        assertTrue(s.commitPerson(id) { Edits.deletePerson(it, id, 3000) })
        waitUntil("связь снята") { !s.unsaved && onDisk().people.single { it.id == ivan.id }.spouseId == null }
        assertFalse(s.commitPerson(id) { error("удалённая карточка") })
    }

    @Test
    fun cloudReplacementAfterFlushKeepsBothEdits() = runBlocking {
        start()
        val initial = task("Start")
        val e = initial.entries.single()
        writeFile(Edits.toBytes(initial, zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        s.commit { Edits.reschedule(it, e.id, today + 2, 3000L, reason = "Жду ответ") }
        waitUntil("срок записан") { !s.unsaved && onDisk().entries.single().dueDay == today + 2 }
        val phone = com.sonnik.pin.data.TaskMerge.edited(e, e.copy(title = "Phone", updatedAt = 2000L), "a-test")
        writeFile(Edits.toBytes(PinData(listOf(phone), emptyList(), emptyList(), emptyList(), emptyMap()), zone))
        s.tick()
        waitUntil("правки объединены") { !s.unsaved && s.loaded?.data?.entries?.single()?.title == "Phone" }
        assertEquals(today + 2, onDisk().entries.single().dueDay)
        assertEquals("Phone", onDisk().entries.single().title)
    }

    @Test
    fun `правка ложится в файл`() = runBlocking {
        start()
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        s.commit { Edits.create(it, Draft("Купить хлеб", day = today), 1L).first }
        waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        assertEquals("Купить хлеб", onDisk().entries.single().title)
    }

    @Test
    fun `без связи с файлом работа продолжается, правки уезжают, когда файл вернулся`() = runBlocking {
        start()
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }

        // «Выключили компьютер с общей папкой».
        val backup = File(root, "share-off")
        assertTrue("папка «выключена»", share.renameTo(backup))
        s.tick()
        assertTrue("нет связи — тихая отметка", s.offline)
        assertTrue("задачи на экране остались", s.loaded?.data != null)
        s.commit { Edits.create(it, Draft("Позвонить", day = today), 2L).first }
        // Правка видна сразу, а копия на компьютере пишется следом — ждём её.
        waitUntil("копия на компьютере") { local.load(file.path, zone)?.let { it.unsaved && it.data.entries.size == 1 } == true }
        assertTrue("правка ждёт записи", s.unsaved)
        assertEquals(null, s.problem)

        // Программу закрыли и открыли снова, файла всё ещё нет: копия на компьютере (читается в фоне — дожидаемся).
        val restarted = store()
        copyRead(restarted)
        assertEquals("после перезапуска задачи на месте", 1, restarted.loaded?.data?.entries?.size)
        assertTrue("после перезапуска правка ждёт записи", restarted.unsaved)

        // Пока нас не было, другой компьютер добавил свою задачу; папка вернулась.
        val other = Edits.create(PinData.read(File(backup, "Pin.zip").readBytes(), zone), Draft("С другого компьютера", day = today), 3L).first
        File(backup, "Pin.zip").writeBytes(Edits.toBytes(other, zone))
        assertTrue("папка вернулась", backup.renameTo(share))
        restarted.tick()
        waitUntil("правки уехали") { !restarted.unsaved }
        assertEquals(setOf("Позвонить", "С другого компьютера"), onDisk().entries.map { it.title }.toSet())
        assertFalse("связь восстановлена", restarted.offline)
    }

    @Test
    fun `испорченный файл заменяется данными компьютера`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data?.entries?.size == 1 }
        val good = file.readBytes()
        file.writeBytes(good.copyOf(good.size / 2))
        repeat(25) { s.tick() }
        waitUntil("файл починен") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        assertEquals("Важное", onDisk().entries.single().title)
    }

    @Test
    fun `правка видна сразу, пока общая папка не отвечает, и ложится в копию раньше общей попытки`() = runBlocking {
        start()
        val gate = StuckGate()
        val s = store(gate = gate, folderTimeoutMs = 500, fileTimeoutMs = 500)
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }

        // «Выключили компьютер с общей папкой»: каждое обращение стоит, сколько ни жди.
        gate.hold(StuckGate.Call.STAMP)
        gate.hold(StuckGate.Call.UPDATE)
        val at = System.currentTimeMillis()
        assertTrue(s.commit { Edits.create(it, Draft("Купить хлеб", day = today), 1L).first })
        assertTrue("правка не ждёт общую папку: ${System.currentTimeMillis() - at} мс", System.currentTimeMillis() - at < 500)
        assertEquals("на экране — в ту же секунду", listOf("Купить хлеб"), titles(s.loaded?.data))
        assertTrue(s.unsaved)
        // Копия пишется своей очередью, не за общей попыткой.
        waitUntil("копия на компьютере записана") { local.load(file.path, zone)?.let { it.unsaved && it.data.entries.size == 1 } == true }

        // Папка не ответила и за таймаут — правки ждут в памяти и в копии, это не беда.
        s.tick()
        assertTrue("нет связи — тихая отметка", s.offline)
        assertNull("беды нет", s.problem)
        assertNull("с копией всё хорошо", s.copyProblem)
        assertEquals(listOf("Купить хлеб"), titles(s.loaded?.data))

        // Папка включилась.
        StuckGate.Call.entries.forEach(gate::release)
        waitForSharedWrite(s)
        assertEquals("Купить хлеб", onDisk().entries.single().title)
        assertFalse("связь восстановлена", s.offline)
    }

    @Test
    fun `чтение, начатое до правки, её не затирает — в файл уходит слитое`() = runBlocking {
        start()
        val gate = StuckGate()
        val s = store(gate = gate, folderTimeoutMs = 500, fileTimeoutMs = 500)
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }

        // Телефон записал свою задачу; чтение файла повисло.
        writeFile(Edits.toBytes(task("С телефона"), zone))
        gate.hold(StuckGate.Call.READ)
        gate.hold(StuckGate.Call.UPDATE)
        val reading = async { s.tick() }
        waitUntil("чтение началось") { gate.waiting.get() > 0 }
        assertTrue(s.commit { Edits.create(it, Draft("Моя правка", day = today), 3L).first })
        gate.release(StuckGate.Call.READ)
        reading.await()
        assertEquals("прочитанное не подменило данные после правки", listOf("Моя правка"), titles(s.loaded?.data))
        assertTrue(s.unsaved)
        assertTrue("запись повисла — нет связи", s.offline)

        // Папка включилась: в файле — и правка, и телефонная задача.
        gate.release(StuckGate.Call.UPDATE)
        s.tick()
        waitUntil("записано") { !s.unsaved && runCatching { onDisk().entries.size == 2 }.getOrDefault(false) }
        assertEquals(setOf("Моя правка", "С телефона"), onDisk().entries.map { it.title }.toSet())
        assertEquals(setOf("Моя правка", "С телефона"), titles(s.loaded?.data)?.toSet())
    }

    @Test
    fun `две правки подряд — обе в файле, вторая не теряется за первой записью`() = runBlocking {
        start()
        val gate = StuckGate()
        val s = store(gate = gate)
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        gate.hold(StuckGate.Call.UPDATE)
        s.commit { Edits.create(it, Draft("Первая", day = today), 1L).first }
        waitUntil("первая запись началась") { gate.waiting.get() > 0 }
        s.commit { Edits.create(it, Draft("Вторая", day = today), 2L).first }
        assertEquals(setOf("Первая", "Вторая"), titles(s.loaded?.data)?.toSet())
        gate.release(StuckGate.Call.UPDATE)
        s.tick()
        waitUntil("обе записаны") { !s.unsaved && runCatching { onDisk().entries.size == 2 }.getOrDefault(false) }
        assertEquals(setOf("Первая", "Вторая"), onDisk().entries.map { it.title }.toSet())
        assertEquals(setOf("Первая", "Вторая"), titles(s.loaded?.data)?.toSet())
    }

    @Test
    fun `смена файла во время чтения прежнего — данные прежнего не попадают под новый путь`() = runBlocking {
        val a = File(root, "a").apply { mkdirs() }.resolve("Pin.zip")
        val b = File(root, "b").apply { mkdirs() }.resolve("Pin.zip")
        a.writeBytes(Edits.toBytes(task("Из файла A"), zone))
        b.writeBytes(Edits.toBytes(task("Из файла B"), zone))
        val gate = StuckGate()
        // Чтение файла A повисло — только его: файл B читается как обычно. Задержку ставят до создания хранилища: копия
        // читается в фоне, и исполнитель обращается к файлу сам, не дожидаясь тика, — иначе на медленной машине чтение
        // успевает пройти раньше задержки.
        gate.hold(StuckGate.Call.READ, a)
        val s = store(a.path, gate)
        val reading = async { s.tick() }
        waitUntil("чтение файла A началось") { gate.waiting.get() > 0 }

        // Не дожидаясь, открыли файл B.
        s.choose(b.path)
        waitUntil("файл B прочитан") { titles(s.loaded?.data) == listOf("Из файла B") }

        // Чтение A вернулось уже другим файлом: его результат — в никуда.
        gate.release(StuckGate.Call.READ)
        reading.await()
        delay(300)
        assertEquals(listOf("Из файла B"), titles(s.loaded?.data))
        assertEquals("копия B — с данными B", listOf("Из файла B"), titles(local.load(b.path, zone)?.data))
        assertEquals("файл B не тронут", listOf("Из файла B"), titles(PinData.read(b.readBytes(), zone)))
    }

    @Test
    fun localCopyKeepsEditRequestedWhilePreviousWriteStops() = runBlocking {
        start()
        val gate = StuckGate()
        val failOnce = AtomicBoolean(false)
        val saving = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val copy = LocalCopy(File(root, "local")) { path ->
            if (failOnce.compareAndSet(true, false)) {
                saving.countDown()
                check(finish.await(10, TimeUnit.SECONDS))
                throw java.io.IOException("Разовый сбой записи копии")
            }
            path
        }
        val s = store(gate = gate, copy = copy)
        s.tick()
        waitUntil("начальная копия записана") { s.loaded != null && !s.readingCopy && !s.busy }
        gate.hold(StuckGate.Call.UPDATE)
        try {
            failOnce.set(true)
            assertTrue(s.commit { Edits.create(it, Draft("Один", day = today), 1L).first })
            assertTrue(saving.await(10, TimeUnit.SECONDS))
            assertTrue(s.commit { Edits.create(it, Draft("Два", day = today), 2L).first })
            finish.countDown()
            // Не вызываем tick или повторную запись. Общий файл пока недоступен.
            waitUntil("обе правки в локальной копии") {
                local.load(file.path, zone)?.let { it.unsaved && titles(it.data)?.toSet() == setOf("Один", "Два") } == true
            }
            assertTrue(onDisk().entries.isEmpty())
        } finally {
            finish.countDown()
            gate.release(StuckGate.Call.UPDATE)
        }
        waitUntil("обе правки в общем файле") { !s.unsaved && onDisk().entries.size == 2 }
    }

    @Test
    fun `запись в прежний файл, вернувшаяся после смены, не трогает новый — правка остаётся за прежним`() = runBlocking {
        val a = File(root, "a").apply { mkdirs() }.resolve("Pin.zip")
        val b = File(root, "b").apply { mkdirs() }.resolve("Pin.zip")
        a.writeBytes(Edits.toBytes(task("Из файла A"), zone))
        b.writeBytes(Edits.toBytes(task("Из файла B"), zone))
        val gate = StuckGate()
        val s = store(a.path, gate)
        s.tick()
        waitUntil("файл A прочитан") { titles(s.loaded?.data) == listOf("Из файла A") }

        gate.hold(StuckGate.Call.UPDATE, a)
        s.commit { Edits.create(it, Draft("Правка A", day = today), 3L).first }
        waitUntil("запись в A началась") { gate.waiting.get() > 0 }
        waitUntil("правка A — в копии A") { local.load(a.path, zone)?.let { it.unsaved && "Правка A" in it.data.entries.map { e -> e.title } } == true }

        // Не дожидаясь записи, открыли файл B; запись A закончилась уже без нас.
        s.choose(b.path)
        waitUntil("файл B прочитан") { titles(s.loaded?.data) == listOf("Из файла B") }
        gate.release(StuckGate.Call.UPDATE)
        waitUntil("запись в A доиграла") { runCatching { "Правка A" in onDisk(a).entries.map { it.title } }.getOrDefault(false) }
        delay(200)
        assertEquals("на экране — только B", listOf("Из файла B"), titles(s.loaded?.data))
        assertFalse("правка A не числится за файлом B", s.unsaved)
        assertEquals("под файлом B — копия B", listOf("Из файла B"), titles(local.load(b.path, zone)?.data))
        assertEquals("файл B не тронут", listOf("Из файла B"), titles(PinData.read(b.readBytes(), zone)))
    }

    @Test
    fun `пустой файл — данные остаются на экране, сообщение, и файл восстанавливается из копии`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val told = ArrayList<Pair<String, String>>()
        val s = store(notify = { title, text -> told += title to text })
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        waitUntil("копия записана") { titles(local.load(file.path, zone)?.data) == listOf("Важное") }

        // Файл на флешке или в папке Диска стал нулевым (прерванное копирование, конфликт синхронизации).
        writeFile(ByteArray(0))
        s.tick()
        assertEquals("данные копии — на экране, а не пустота", listOf("Важное"), titles(s.loaded?.data))
        assertEquals("копия не затёрта пустым файлом", listOf("Важное"), titles(local.load(file.path, zone)?.data))
        assertFalse(s.unsaved)

        // Полминуты не читается — говорят об этом; минуту подряд — чинят.
        repeat(9) { s.tick() }
        assertTrue(s.problem.orEmpty(), s.problem.orEmpty().contains("Не удаётся прочитать файл"))
        repeat(11) { s.tick() }
        waitUntil("файл восстановлен") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        assertEquals("Важное", onDisk().entries.single().title)
        assertEquals("беда прошла — сообщения нет", null, s.problem)
        assertEquals(listOf("Важное"), titles(s.loaded?.data))
        assertEquals("о починке рассказано уведомлением", 1, told.size)
        assertEquals("Pin — файл восстановлен", told.single().first)
        assertTrue(told.single().second, told.single().second.contains("восстановил его из копии на этом компьютере"))
    }

    @Test
    fun `пустой файл без копии — пустый Pin, и он читается`() = runBlocking {
        share.mkdirs()
        file.writeBytes(ByteArray(0))
        val s = store()
        s.tick()
        assertEquals(0, s.loaded?.data?.entries?.size)
        assertNull(s.problem)
        assertTrue(s.commit { Edits.create(it, Draft("Первая задача", day = today), 1L).first })
        waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
    }

    @Test
    fun `счётчик неудач ведёт только подряд идущие одного рода`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        val good = file.readBytes()
        writeFile(good.copyOf(good.size / 2))
        repeat(15) { s.tick() }
        assertEquals("полминуты испорченный — ещё не чинят", good.size / 2L, file.length())

        // Род неудачи сменился: папку «выключили» на тик.
        val backup = File(root, "share-off")
        assertTrue(share.renameTo(backup))
        s.tick()
        assertTrue(s.offline)
        assertTrue(backup.renameTo(share))

        // Всего неудач уже 21, но подряд испорченного — только 5.
        repeat(5) { s.tick() }
        assertEquals("накопительный счётчик не чинит файл: подряд одного рода — меньше минуты", good.size / 2L, file.length())
        repeat(15) { s.tick() }
        waitUntil("файл починен") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        assertEquals("Важное", onDisk().entries.single().title)
        assertFalse(s.offline)
    }

    @Test
    fun packingErrorKeepsPreviousArchiveAndPendingEdit() = runBlocking {
        start()
        val before = file.readBytes()
        val s = store(pack = { _, _ -> throw java.io.IOException("packing failed") })
        s.tick()
        waitUntil("начальная копия") { s.loaded != null && !s.readingCopy && !s.busy }
        assertTrue(s.commit { task("Моя правка") })
        waitUntil("сообщение о копии") { s.copyProblem != null }
        assertTrue(s.copyProblem.orEmpty().contains("packing failed"))
        assertTrue(s.unsaved)
        assertEquals(listOf("Моя правка"), titles(s.loaded?.data))
        assertTrue(before.contentEquals(file.readBytes()))
    }

    @Test
    fun repairPreservesPeopleAndListsWithoutTasks() = runBlocking {
        start()
        val s = store()
        s.tick()
        waitUntil("начальная копия") { s.loaded != null && !s.readingCopy && !s.busy }
        val theirs = PinData(emptyList(), listOf(PersonEntity("p", "Анна", "OTHER", createdAt = 1000, updatedAt = 1000)),
            listOf(ListEntity("l", "Дом", "GREEN", createdAt = 1000, updatedAt = 1000)), emptyList(), emptyMap())
        val bytes = Edits.toBytes(theirs, zone)
        writeFile(bytes.copyOf(bytes.size - 22))
        repeat(21) { s.tick() }
        waitUntil("восстановленный архив") { !s.unsaved && runCatching { onDisk() }.isSuccess }
        assertEquals(listOf("Анна"), onDisk().people.map { it.name })
        assertEquals(listOf("Дом"), onDisk().lists.map { it.name })
    }

    @Test
    fun `починка спасает из испорченного файла то, чего нет в копии`() = runBlocking {
        // На компьютере — «Первая» и «Вторая»; телефон добавил «Новая» (она в архиве первая — по дням), и запись оборвалась на последнем файле.
        val mine = Edits.create(task("Первая"), Draft("Вторая", day = today + 1), 2L).first
        share.mkdirs()
        file.writeBytes(Edits.toBytes(mine, zone))
        val told = ArrayList<Pair<String, String>>()
        val s = store(notify = { title, text -> told += title to text })
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data?.entries?.size == 2 }
        waitUntil("копия записана") { local.load(file.path, zone)?.data?.entries?.size == 2 }

        val theirs = Edits.toBytes(Edits.create(mine, Draft("Новая с телефона", day = today - 1), 3L).first, zone)
        writeFile(theirs.copyOf(lastEntryAt(theirs)))
        repeat(21) { s.tick() }
        waitUntil("файл починен") { !s.unsaved && runCatching { onDisk().entries.size == 3 }.getOrDefault(false) }
        assertEquals(setOf("Первая", "Вторая", "Новая с телефона"), onDisk().entries.map { it.title }.toSet())
        assertEquals(setOf("Первая", "Вторая", "Новая с телефона"), titles(s.loaded?.data)?.toSet())
        assertEquals(1, told.size)
        assertEquals("Pin — файл восстановлен", told.single().first)
        assertTrue(told.single().second, told.single().second.contains("добавил 1 запись, которую удалось прочитать из самого файла"))
    }

    @Test
    fun `выход дожидается конца записи`() = runBlocking {
        start()
        val gate = StuckGate()
        val s = store(gate = gate)
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        gate.hold(StuckGate.Call.UPDATE)
        s.commit { Edits.create(it, Draft("Успеть", day = today), 1L).first }
        waitUntil("запись началась") { gate.waiting.get() > 0 }

        // «Выход» во время записи: хранилищу дают закончить, а не обрывают файл на середине.
        val draining = async { s.drain(5_000) }
        delay(300)
        assertFalse("запись ещё идёт — выход ждёт", draining.isCompleted)
        gate.release(StuckGate.Call.UPDATE)
        assertTrue("всё записано и в файл", draining.await())
        assertFalse(s.unsaved)
        assertEquals(listOf("Успеть"), titles(onDisk()))
    }

    @Test
    fun `выход без связи с файлом не висит — правка остаётся в копии`() = runBlocking {
        start()
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        val backup = File(root, "share-off")
        assertTrue(share.renameTo(backup))
        s.tick()
        assertTrue(s.offline)
        assertTrue(s.commit { Edits.create(it, Draft("Позвонить", day = today), 1L).first })
        val at = System.currentTimeMillis()
        assertFalse("в файл не записано", s.drain(2_000))
        assertTrue("ждёт не дольше положенного: ${System.currentTimeMillis() - at} мс", System.currentTimeMillis() - at < 2_000 + 1_000)
        val copy = local.load(file.path, zone)!!
        assertTrue("но в копии — с пометкой «ждёт записи»", copy.unsaved)
        assertEquals(listOf("Позвонить"), titles(copy.data))
        assertTrue("после выхода хранилище снова принимает правки", s.commit { Edits.create(it, Draft("Ещё", day = today), 2L).first })
        assertEquals(setOf("Позвонить", "Ещё"), titles(s.loaded?.data)?.toSet())
    }

    @Test
    fun `неудача копии — своя плашка, общая попытка идёт своим чередом`() = runBlocking {
        start()
        val blocked = File(root, "не папка").apply { writeText("по этому пути лежит файл, а не папка") }
        val s = store(copy = LocalCopy(blocked))
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        waitUntil("плашка о копии") { s.copyProblem != null }
        assertTrue(s.copyProblem.orEmpty(), s.copyProblem.orEmpty().contains("Не удалось записать копию"))
        assertNull("с общим файлом всё хорошо", s.problem)
        assertFalse("и правка в него уезжает", s.unsaved)

        // Копия есть, но не читается — об этом тоже говорят, а не молчат. Общий файл на это время «не читается»: иначе копия
        // тут же перезапишется данными из него, и плашка уйдёт, не успев появиться.
        val ok = store()
        ok.tick()
        waitUntil("копия записана") { local.load(file.path, zone)?.data != null }
        File(root, "local").listFiles { f -> f.name.endsWith(".zip") }!!.single().writeBytes(byteArrayOf(1, 2, 3))
        val gate = StuckGate()
        gate.hold(StuckGate.Call.READ)
        val restarted = store(gate = gate)
        try {
            copyRead(restarted)
            assertTrue(restarted.copyProblem.orEmpty(), restarted.copyProblem.orEmpty().contains("не читается"))
            assertNull("показывать нечего, пока общий файл не прочитан", restarted.loaded)
        } finally {
            gate.release(StuckGate.Call.READ)
        }
        restarted.tick()
        waitUntil("общий файл прочитан") { restarted.loaded?.data != null }
        waitUntil("копия перезаписана читаемой") { local.load(file.path, zone) != null }
        waitUntil("плашка ушла") { restarted.copyProblem == null }
    }

    @Test
    fun `то же содержимое файла — те же данные, копия не переписывается`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        waitUntil("копия записана") { titles(local.load(file.path, zone)?.data) == listOf("Важное") }
        val copy = File(root, "local").listFiles { f -> f.name.endsWith(".zip") }!!.single()
        val written = copy.lastModified()
        val first = s.loaded

        // Диск тронул файл, сосед записал то же: содержимое то же, время изменения новое.
        val same = file.readBytes()
        writeFile(same)
        s.tick()
        assertSame("данные не пересобираются", first, s.loaded)
        assertEquals("копия не переписана", written, copy.lastModified())
        assertFalse(s.unsaved)
    }

    @Test
    fun `правка, которая ничего не меняет, не пишет файл и не зажигает «не сохранено»`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        waitUntil("копия записана") { titles(local.load(file.path, zone)?.data) == listOf("Важное") }
        val written = file.lastModified()
        val shown = s.loaded
        assertFalse("те же данные", s.commit { it })
        assertFalse("записи нет — правила молча возвращают то же", s.commit { Edits.reschedule(it, "нет-такой", today + 1, 1L, reason = "Жду ответ") })
        assertFalse(s.unsaved)
        assertSame(shown, s.loaded)
        delay(300)
        assertEquals("файл не переписан", written, file.lastModified())
    }

    @Test
    fun `правка записи, которой больше нет, не применяется`() = runBlocking {
        share.mkdirs()
        val (d, id) = Edits.create(PinData.EMPTY, Draft("Важное", day = today), 1L)
        file.writeBytes(Edits.toBytes(d, zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        var asked = 0
        assertFalse("записи нет — правку и не начинают", s.commitEdit("нет-такой") { asked++; it })
        assertEquals(0, asked)
        assertTrue(s.commitEdit(id) { Edits.reschedule(it, id, today + 1, 2L, reason = "Жду ответ") })
        waitUntil("правка записана") { !s.unsaved }
        // Ошибка правила (лимит вложений) — кратким сообщением о правке, а не падением программы и не бедой с файлом.
        assertFalse(s.commitEdit(id) { throw IllegalArgumentException("вложения уже занимают 50,0 МБ, а всего в Pin.zip помещается 50 МБ") })
        assertEquals("вложения уже занимают 50,0 МБ, а всего в Pin.zip помещается 50 МБ", s.editNotice)
        assertNull("ошибка правила — не беда с файлом: «Повторить» (перечитать файл) тут ни при чём", s.problem)
        assertFalse(s.unsaved)
        assertTrue(s.commitEdit(id) { Edits.delete(it, id, 3L) })
        waitUntil("удаление записано") { !s.unsaved }
        assertFalse("удалённую на этом компьютере запись больше не правят", s.commitEdit(id) { asked++; Edits.reschedule(it, id, today + 2, 4L, reason = "Жду ответ") })
        assertEquals(0, asked)
    }

    @Test
    fun `«Сохранить» в окне привычки или плана не закрывает окно молча, когда записи уже нет`() = runBlocking {
        share.mkdirs()
        val (d, id) = Edits.create(PinData.EMPTY, Draft("Важное", day = today), 1L)
        file.writeBytes(Edits.toBytes(d, zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        assertTrue(s.commitEdit(id) { Edits.delete(it, id, 2L) })
        waitUntil("удаление записано") { !s.unsaved }
        assertTrue("запись удалена в другом месте", s.gone(id))
        assertTrue("записи нет в файле — она тоже «исчезнувшая»", s.gone("нет-такой"))
        assertFalse("новая запись не бывает «исчезнувшей»", s.gone(null))
        // Без значка в трее сообщение падало бы в динамик — как в WindowShowTest, подставляем пустой значок.
        val tray = Notifier.tray
        Notifier.tray = TrayState()
        try {
            var applied = 0
            assertFalse(s.commitEditOrNotice(id) { applied++; it })
            assertEquals(0, applied)
        } finally {
            Notifier.tray = tray
        }
        // Новая запись (id нет) правится как обычно, и окно закрывается.
        assertTrue(s.commitEditOrNotice(null) { Edits.create(it, Draft("Новое", day = today), 3L).first })
        waitUntil("правка записана") { !s.unsaved }
    }

    // ---------- Одна упаковка архива и одна запись копии на правку ----------

    /** Архив в файле и в копии — байт-в-байт тот, что даёт правило («прочитать → слить → упаковать»), а упаковка и запись копии — по одной. */
    @Test
    fun `одна правка — одна упаковка архива, копия после записи в файл не переписывается`() = runBlocking {
        start()
        var packs = 0
        val s = store(pack = { d, z -> packs++; Edits.toBytes(d, z) })
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        waitUntil("копия записана") { !s.busy }
        // Эталон — как писал прежний путь: данные до правки, сама правка, слияние и упаковка. У новой задачи случайный id,
        // поэтому правку берут ту, что применил store, а не создают такую же заново.
        val read = s.loaded!!.data!!
        var written = local.zipWrites
        packs = 0

        assertTrue(s.commit { Edits.create(it, Draft("Купить хлеб", day = today), 1L).first })
        val edited = s.loaded!!.data!!
        waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        waitUntil("копия дописана") { !s.busy }
        assertEquals("упаковка одна: правку упаковывает полоса копии, общий файл берёт готовые байты", 1, packs)
        assertEquals("архив копии написан один раз: после записи в файл меняется только пометка «ждёт записи»", 1, local.zipWrites - written)
        val expected = Edits.toBytes(Edits.merge(edited, read), zone)
        assertTrue("в файле — тот же архив, что писал прежний путь", expected.contentEquals(file.readBytes()))
        assertTrue("и в копии — он же", expected.contentEquals(copyBytes()))
        assertFalse("копия больше не ждёт записи", local.load(file.path, zone)!!.unsaved)

        // Правка с вложением: архив копии — с вложением, и он тот же, что в файле.
        val id = onDisk().entries.single().id
        written = local.zipWrites
        packs = 0
        assertTrue(s.commit { Edits.addAttachment(it, id, "Счёт.pdf", byteArrayOf(1, 2, 3), 2L) })
        waitUntil("вложение записано") { !s.unsaved && runCatching { onDisk().blobs.isNotEmpty() }.getOrDefault(false) }
        waitUntil("копия дописана") { !s.busy }
        assertEquals("упаковка одна", 1, packs)
        assertEquals("архив копии написан один раз", 1, local.zipWrites - written)
        assertTrue("в файле и в копии — один архив, с вложением", file.readBytes().contentEquals(copyBytes()))
    }

    /** Пока общая запись висит, копия уже записана (правка видна сразу), и упаковка одна: когда папка ответит, общий файл возьмёт те же байты. */
    @Test
    fun `общий файл берёт упаковку копии, а правка ложится в копию раньше общей попытки`() = runBlocking {
        start()
        val gate = StuckGate()
        var packs = 0
        val s = store(gate = gate, folderTimeoutMs = 500, fileTimeoutMs = 500, pack = { d, z -> packs++; Edits.toBytes(d, z) })
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        waitUntil("копия записана") { !s.busy }
        gate.hold(StuckGate.Call.STAMP)
        gate.hold(StuckGate.Call.UPDATE)
        packs = 0
        assertTrue(s.commit { Edits.create(it, Draft("Купить хлеб", day = today), 1L).first })
        waitUntil("копия на компьютере записана") { local.load(file.path, zone)?.let { it.unsaved && it.data.entries.size == 1 } == true }
        // Общая попытка висела и кончилась отказом — упаковала только копия.
        s.tick()
        assertTrue("запись висела — нет связи", s.offline)
        assertEquals("пока запись висит — упаковка одна", 1, packs)

        StuckGate.Call.entries.forEach(gate::release)
        waitForSharedWrite(s)
        assertEquals("общий файл взял готовые байты — второй упаковки не было", 1, packs)
        assertTrue("архив в файле — тот, что лежит в копии", file.readBytes().contentEquals(copyBytes()))
    }

    @Test fun expiredWritesDoNotAccumulateBehindBlockedFolder() = runBlocking {
        start()
        val gate = StuckGate()
        val s = store(gate = gate, fileTimeoutMs = 500)
        s.tick()
        waitUntil("копия готова") { s.loaded?.data != null && !s.busy }
        gate.hold(StuckGate.Call.UPDATE)
        try {
            assertTrue(s.commit { Edits.create(it, Draft("Первая", day = today), 1L).first })
            waitUntil("запись началась") { gate.waiting.get() == 1 }
            s.tick()
            assertTrue(s.offline)
            repeat(3) { s.tick() }
            assertTrue(s.unsaved)
            assertEquals("пока папка недоступна, начата только первая запись", 1, gate.updates.get())
        } finally {
            gate.release(StuckGate.Call.UPDATE)
        }
        // release только снимает блокировку. Не тратим таймаут следующей попытки на завершение первой.
        waitUntil("начатая запись завершилась") { gate.completedUpdates.get() > 0 }
        s.tick()
        assertFalse(s.unsaved)
        assertEquals("Первая", onDisk().entries.single().title)
        assertEquals("начатая запись и одна актуальная попытка", 2, gate.updates.get())
    }

    // ---------- Внешнее изменение с той же секундой ----------

    /** Размер входит в отпечаток файла: другая запись в ту же секунду (время изменения для хранилища застыло) замечается сразу. */
    @Test
    fun `внешнее изменение с той же секундой, но другим размером замечается сразу`() = runBlocking {
        share.mkdirs()
        val first = Edits.toBytes(task("Важное"), zone)
        file.writeBytes(first)
        val gate = StuckGate()
        val s = store(gate = gate)
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        // Флешка: время изменения идёт шагом в две секунды — для хранилища оно не меняется, размер меняется.
        gate.fixedModified = gate.stamp(file).modified
        val other = Edits.toBytes(Edits.create(task("Важное"), Draft("Ещё дело", day = today), 1L).first, zone)
        file.writeBytes(other)
        assertTrue(other.size != first.size)
        s.tick()
        waitUntil("изменение замечено") { titles(s.loaded?.data)?.size == 2 }
    }

    /** Та же секунда и тот же размер, другое содержимое: выдаёт только сверка — не чаще раза в [CONTENT_CHECK_MS]; то же содержимое она не пересобирает. */
    @Test
    fun `внешнее изменение с той же секундой и размером замечается сверкой содержимого`() = runBlocking {
        share.mkdirs()
        val first = Edits.toBytes(task("Важное"), zone)
        // Другой компьютер записал другую версию той же записи в ту же секунду и тем же размером. Архив сжат, и его размер
        // зависит от содержимого: версию подбирают с архивом ровно того же размера.
        val same = (2L..5_000L).asSequence().map { t ->
            val d = task("Важное")
            Edits.toBytes(PinData(d.entries.map { it.copy(updatedAt = t, createdAt = t) }, d.people, d.lists, d.journal, d.blobs), zone)
        }.first { it.size == first.size }
        assertFalse(same.contentEquals(first))
        file.writeBytes(first)
        val gate = StuckGate()
        val clock = AtomicLong(1_000_000L)
        val s = store(gate = gate, now = clock::get)
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        waitUntil("копия записана") { !s.busy }
        // Ни время, ни размер перемену не выдают.
        gate.fixed = gate.stamp(file)
        val shown = s.loaded
        val written = local.zipWrites
        file.writeBytes(same)
        repeat(4) { s.tick() }
        assertSame("до сверки — прежние данные (сверка не раньше срока)", shown, s.loaded)
        assertEquals("копия не переписана", written, local.zipWrites)

        clock.set(clock.get() + CONTENT_CHECK_MS + 1)
        s.tick()
        assertEquals("сверка прочла файл — изменение замечено", PinData.read(same, zone).entries, s.loaded!!.data!!.entries)
        waitUntil("копия переписана новыми данными") { !s.busy }
        assertEquals(written + 1, local.zipWrites)

        val after = s.loaded
        val writtenAgain = local.zipWrites
        clock.set(clock.get() + CONTENT_CHECK_MS + 1)
        s.tick()
        assertSame("то же содержимое — те же данные", after, s.loaded)
        assertEquals("копия не переписана", writtenAgain, local.zipWrites)
    }

    /** Сверка, на которую папка не ответила, — не неудача чтения: связь не рвут и о беде с файлом не говорят. */
    @Test
    fun `сверка содержимого, на которую не ответили, не считается неудачей`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(task("Важное"), zone))
        val gate = StuckGate()
        val clock = AtomicLong(1_000_000L)
        val s = store(gate = gate, folderTimeoutMs = 500, fileTimeoutMs = 500, now = clock::get)
        s.tick()
        waitUntil("файл прочитан") { titles(s.loaded?.data) == listOf("Важное") }
        gate.hold(StuckGate.Call.READ)
        try {
            clock.set(clock.get() + CONTENT_CHECK_MS + 1)
            s.tick()
            assertFalse("сверка не ответила — это не «нет связи»", s.offline)
            assertNull("и не беда с файлом", s.problem)
            assertEquals(listOf("Важное"), titles(s.loaded?.data))
        } finally {
            gate.release(StuckGate.Call.READ)
        }
    }

    // ---------- Копия читается в фоне ----------

    /** Копия читается не в потоке интерфейса: пока читается — данных нет, и об этом говорят; прочиталась — данные пришли. */
    @Test
    fun `копия читается в фоне — данные приходят, когда прочитались`() = runBlocking {
        // Копия есть, общего файла нет: компьютер с папкой выключен.
        val slow = SlowCopy(File(root, "local"))
        slow.save(file.path, task("Важное"), unsaved = false, zone = zone)
        slow.hold(file.path)
        val s = store(copy = slow)
        try {
            waitUntil("чтение копии началось") { slow.entered.get() > 0 }
            assertNull("пока копия читается, данных нет: окно показывают сразу", s.loaded)
            assertTrue("и говорят, что читают копию", s.readingCopy)
            assertFalse("правку применять не к чему", s.commit { Edits.create(it, Draft("Успеть", day = today), 1L).first })
            assertEquals("Правка не сохранена: копия на этом компьютере ещё читается", s.editNotice)
            assertNull("это не беда с файлом", s.problem)
            // Файла нет, но о беде молчат, пока копия читается: нечего показать, только если копии не окажется.
            repeat(3) { s.tick() }
            assertNull(s.problem)
        } finally {
            slow.release()
        }
        // copyShown публикует данные до сброса readingCopy. Ждём окончания чтения.
        copyRead(s)
        assertEquals(listOf("Важное"), titles(s.loaded?.data))
        s.tick()
        assertTrue("файла нет — тихо работают с копией", s.offline)
        assertNull(s.problem)
    }

    /** Общий файл прочитался раньше копии: копия не подменяет его данные, а её несохранённые правки уезжают в файл. */
    @Test
    fun `копия, прочитанная позже общего файла, не подменяет его данные, а её правки уезжают в файл`() = runBlocking {
        share.mkdirs()
        // Та же запись в файле и в копии (id один и тот же), в копии — ещё и несохранённая правка.
        val base = task("Из файла")
        file.writeBytes(Edits.toBytes(base, zone))
        val slow = SlowCopy(File(root, "local"))
        slow.save(file.path, Edits.create(base, Draft("Из копии", day = today), 5L).first, unsaved = true, zone = zone)
        slow.hold(file.path)
        val s = store(copy = slow)
        try {
            waitUntil("чтение копии началось") { slow.entered.get() > 0 }
            s.tick()
            waitUntil("файл прочитан") { s.loaded?.data != null }
            assertEquals(listOf("Из файла"), titles(s.loaded?.data))
        } finally {
            slow.release()
        }
        waitUntil("правка из копии уехала в файл") { !s.unsaved && runCatching { onDisk().entries.size == 2 }.getOrDefault(false) }
        assertEquals(setOf("Из файла", "Из копии"), onDisk().entries.map { it.title }.toSet())
        waitUntil("копия дописана") { !s.busy }
        assertFalse("копия больше не ждёт записи", local.load(file.path, zone)!!.unsaved)
    }

    /** Смена файла, пока читается копия прежнего: данные прежней копии не попадают под новый путь. */
    @Test
    fun `смена файла во время чтения копии прежнего — копия прежнего не попадает под новый путь`() = runBlocking {
        val a = File(root, "a").apply { mkdirs() }.resolve("Pin.zip")
        val b = File(root, "b").apply { mkdirs() }.resolve("Pin.zip")
        val slow = SlowCopy(File(root, "local"))
        slow.save(a.path, task("Из копии A"), unsaved = false, zone = zone)
        slow.save(b.path, task("Из копии B"), unsaved = false, zone = zone)
        slow.hold(a.path)
        val s = store(a.path, copy = slow)
        try {
            waitUntil("чтение копии A началось") { slow.entered.get() > 0 }
            s.choose(b.path)
            waitUntil("копия B прочитана") { titles(s.loaded?.data) == listOf("Из копии B") }
        } finally {
            slow.release()
        }
        delay(300)
        assertEquals("на экране — только B", listOf("Из копии B"), titles(s.loaded?.data))
    }

    // ---------- Правка без данных ----------

    /** Данных нет (файл и копия ещё читаются): правка не пропадает молча, а «Записи больше нет» об этом не говорят. */
    @Test
    fun `правка без данных не пропадает молча`() = runBlocking {
        // Ни копии, ни файла.
        val s = store()
        copyRead(s)
        var applied = 0
        assertFalse(s.commit { Edits.create(it, Draft("Успеть", day = today), 1L).first })
        assertEquals("Правка не сохранена: файл ещё читается", s.editNotice)
        assertNull("это не беда с файлом — у плашки о файле есть «Повторить»", s.problem)
        // Без значка в трее сообщение падало бы в динамик — подставляем пустой значок.
        val tray = Notifier.tray
        Notifier.tray = TrayState()
        try {
            assertFalse(s.commitEditOrNotice("нет-такой") { applied++; it })
            assertEquals(0, applied)
            assertTrue("запись не «исчезнула» — данных просто ещё нет", s.editNotice.orEmpty().startsWith("Правка не сохранена"))
        } finally {
            Notifier.tray = tray
        }
        // Файл появился: правка применяется, сообщение ушло при следующем действии.
        start()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        assertTrue(s.commit { Edits.create(it, Draft("Успеть", day = today), 1L).first })
        assertNull("сообщение о прежней неудаче ушло", s.editNotice)
        waitUntil("правка записана") { !s.unsaved }
    }

    /** Что говорят, когда правку применять не к чему: копия читается, файла не прочитать, связи нет. */
    @Test
    fun `причина «правка не сохранена» называет настоящую беду`() {
        assertEquals("копия на этом компьютере ещё читается", notSavedReason(copyReading = true, offline = true, fileProblem = true))
        assertEquals("файл не читается", notSavedReason(copyReading = false, offline = true, fileProblem = true))
        assertEquals("нет связи с файлом", notSavedReason(copyReading = false, offline = true, fileProblem = false))
        assertEquals("файл ещё читается", notSavedReason(copyReading = false, offline = false, fileProblem = false))
    }

    /** Минуты фокус-таймера и «через 10 мин» приходят и раньше данных: правка ждёт и применяется, как только данные появятся. */
    @Test
    fun `правка, пришедшая раньше данных, ждёт и записывается, когда данные появятся`() = runBlocking {
        start()
        val slow = SlowCopy(File(root, "local"))
        slow.save(file.path, PinData.EMPTY, unsaved = false, zone = zone)
        slow.hold(file.path)
        val gate = StuckGate()
        // Файл не читается и не пишется, пока тест не отпустит: правки применяются к данным копии и ждут записи — запись
        // в общий файл идёт в фоне и без задержки успевала закончиться раньше проверки «ещё не записаны».
        gate.hold(StuckGate.Call.READ)
        gate.hold(StuckGate.Call.UPDATE)
        val s = store(gate = gate, copy = slow)
        try {
            waitUntil("чтение копии началось") { slow.entered.get() > 0 }
            assertTrue("данных нет — правка ждёт", s.commitWhenRead { Edits.logFocus(it, null, 25, 1_000L, today) })
            assertTrue(s.commitWhenRead { Edits.create(it, Draft("Успеть", day = today), 1L).first })
            assertNull("ждущая правка — не неудача: сообщений нет", s.editNotice)
            assertFalse("и «не сохранено» не горит: правка ещё не применена", s.unsaved)
        } finally {
            slow.release()
        }
        waitUntil("очередь применена к данным копии") { s.loaded?.data?.journal?.size == 1 }
        assertTrue("правки применены к копии и ждут записи", s.unsaved)
        // Файл отпустили: правки записываются. Очередь не применяется второй раз.
        gate.release(StuckGate.Call.READ)
        gate.release(StuckGate.Call.UPDATE)
        waitUntil("правки записаны") { !s.unsaved && runCatching { onDisk().entries.size == 1 && onDisk().journal.size == 1 }.getOrDefault(false) }
        waitUntil("копия дописана") { !s.busy }
        assertEquals(1, local.load(file.path, zone)!!.data.journal.size)
    }

    /** Очередь правок, пришедших раньше данных, сбрасывается при смене файла: правка прежнего файла не попадает в новый. */
    @Test
    fun `очередь правок сбрасывается при смене файла`() = runBlocking {
        val s = store()
        copyRead(s)
        assertTrue(s.commitWhenRead { Edits.create(it, Draft("Успеть", day = today), 1L).first })
        val b = File(root, "b").apply { mkdirs() }.resolve("Pin.zip")
        b.writeBytes(Edits.toBytes(task("Из файла B"), zone))
        s.choose(b.path)
        waitUntil("файл B прочитан") { titles(s.loaded?.data) == listOf("Из файла B") }
        waitUntil("запись закончена") { !s.busy }
        delay(200)
        assertEquals("правка прежнего файла не попала в новый", listOf("Из файла B"), titles(PinData.read(b.readBytes(), zone)))
        assertFalse(s.unsaved)
    }

    @Test
    fun `копия переезжает из папки программы в свою — установщик обновления папку программы вычищает`() {
        val program = File(root, "Pin").apply { mkdirs() }
        val own = File(root, "Pin-data")
        // Как лежало в папке программы: копия файла, её описание, вложения, обрывок записи и замок единственной копии.
        val zip = File(program, "copy-8a03d9558642.zip").apply { writeText("zip") }
        File(program, "copy-8a03d9558642.properties").apply { writeText("unsaved=true") }
        val blob = File(program, "copy-8a03d9558642-attachments/a1").apply {
            parentFile.mkdir()
            writeText("file")
        }
        File(program, "copy-8a03d9558642.zip.tmp").apply { writeText("half") }
        File(program, "instance.lock").apply { writeText("") }
        File(program, "local.zip").apply { writeText("0.67") }

        LocalCopy.moveCopies(program, own)
        assertEquals(
            "всё, что относится к копиям, переехало",
            setOf("copy-8a03d9558642-attachments", "copy-8a03d9558642.properties", "copy-8a03d9558642.zip", "copy-8a03d9558642.zip.tmp", "local.zip"),
            own.listFiles()!!.map { it.name }.toSet(),
        )
        assertEquals("вложения — вместе с копией", "file", File(own, "copy-8a03d9558642-attachments/a1").readText())
        assertFalse("в папке программы копии не осталось", zip.exists() || blob.parentFile.exists())
        assertEquals("в папке программы остался только замок", setOf("instance.lock"), program.listFiles()!!.map { it.name }.toSet())

        // Второй раз — ничего не делает: в новой папке копия уже есть, в старой лежит старее — её не берём.
        File(own, "copy-8a03d9558642.zip").writeText("newer")
        zip.writeText("older")
        LocalCopy.moveCopies(program, own)
        assertEquals("newer", File(own, "copy-8a03d9558642.zip").readText())
        assertTrue("старее осталась, где лежала", zip.exists())

        assertEquals("8a03d9558642", LocalCopy.copyKey("copy-8a03d9558642-attachments"))
        assertEquals("8a03d9558642", LocalCopy.copyKey("copy-8a03d9558642.zip.tmp"))
        assertEquals("local", LocalCopy.copyKey("local.properties"))
        assertNull("чужой файл — не копия", LocalCopy.copyKey("instance.lock"))
    }
}
