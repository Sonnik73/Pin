package com.sonnik.pin.desktop

import androidx.compose.ui.window.TrayState
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
    enum class Call { MODIFIED, READ, UPDATE }

    private class Held(val call: Call, val file: File?, val latch: CountDownLatch)

    private val held = ArrayList<Held>()

    /** Сколько обращений стоит прямо сейчас. */
    val waiting = AtomicInteger()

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

    override fun modified(file: File): Long {
        pass(Call.MODIFIED, file)
        return super.modified(file)
    }

    override fun read(file: File): ByteArray {
        pass(Call.READ, file)
        return super.read(file)
    }

    override fun <T> update(file: File, transform: (ByteArray) -> Pair<T, ByteArray>): T {
        pass(Call.UPDATE, file)
        return super.update(file, transform)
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

    /** Хранилище с короткими ожиданиями: зависшая папка в тесте не должна держать его минутами. */
    private fun store(
        path: String? = file.path,
        gate: FileGate = FileGate(),
        copy: LocalCopy = local,
        notify: (String, String) -> Unit = { _, _ -> },
        folderTimeoutMs: Long = 2_000,
        fileTimeoutMs: Long = 10_000,
    ) = PinStore(
        scope, zone, copy, path, rememberPath = {}, gate = gate, notify = notify,
        folderTimeoutMs = folderTimeoutMs, fileTimeoutMs = fileTimeoutMs,
    )

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(400) {
            if (condition()) return
            delay(25)
        }
        throw AssertionError("не дождались: $what")
    }

    private fun onDisk(f: File = file): PinData = PinData.read(f.readBytes(), zone)

    private fun titles(d: PinData?) = d?.entries?.map { it.title }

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

        // Программу закрыли и открыли снова, файла всё ещё нет: копия на компьютере.
        val restarted = store()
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
        gate.hold(StuckGate.Call.MODIFIED)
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
        s.tick()
        waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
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
        val s = store(a.path, gate)
        // Чтение файла A повисло — только его: файл B читается как обычно.
        gate.hold(StuckGate.Call.READ, a)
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

        // Копия есть, но не читается — об этом тоже говорят, а не молчат.
        val ok = store()
        ok.tick()
        waitUntil("копия записана") { local.load(file.path, zone)?.data != null }
        File(root, "local").listFiles { f -> f.name.endsWith(".zip") }!!.single().writeBytes(byteArrayOf(1, 2, 3))
        val restarted = store()
        assertTrue(restarted.copyProblem.orEmpty(), restarted.copyProblem.orEmpty().contains("не читается"))
        assertNull("показывать нечего, пока общий файл не прочитан", restarted.loaded)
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
        assertFalse("записи нет — правила молча возвращают то же", s.commit { Edits.reschedule(it, "нет-такой", today + 1, 1L) })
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
        assertTrue(s.commitEdit(id) { Edits.reschedule(it, id, today + 1, 2L) })
        waitUntil("правка записана") { !s.unsaved }
        // Ошибка правила (лимит вложений) — сообщением, а не падением программы.
        assertFalse(s.commitEdit(id) { throw IllegalArgumentException("вложения уже занимают 50,0 МБ, а всего в Pin.zip помещается 50 МБ") })
        assertEquals("вложения уже занимают 50,0 МБ, а всего в Pin.zip помещается 50 МБ", s.problem)
        assertFalse(s.unsaved)
        assertTrue(s.commitEdit(id) { Edits.delete(it, id, 3L) })
        waitUntil("удаление записано") { !s.unsaved }
        assertFalse("удалённую на этом компьютере запись больше не правят", s.commitEdit(id) { asked++; Edits.reschedule(it, id, today + 2, 4L) })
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
