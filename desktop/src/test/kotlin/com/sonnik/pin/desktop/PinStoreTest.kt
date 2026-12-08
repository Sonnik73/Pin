package com.sonnik.pin.desktop

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Работа с общим файлом: чтение, запись, работа без связи и возвращение файла. */
class PinStoreTest {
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

    private fun store() = PinStore(scope, zone, local, file.path) {}

    private suspend fun waitUntil(what: String, condition: () -> Boolean) {
        repeat(200) {
            if (condition()) return
            delay(25)
        }
        throw AssertionError("не дождались: $what")
    }

    private fun onDisk(): PinData = PinData.read(file.readBytes(), zone)

    @Test
    fun `правка ложится в файл`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(PinData.EMPTY, zone))
        val s = store()
        s.tick()
        waitUntil("файл прочитан") { s.loaded?.data != null }
        s.commit { Edits.create(it, Draft("Купить хлеб", day = today), 1L).first }
        waitUntil("правка записана") { !s.unsaved && runCatching { onDisk().entries.size == 1 }.getOrDefault(false) }
        assertEquals("Купить хлеб", onDisk().entries.single().title)
    }

    @Test
    fun `без связи с файлом работа продолжается, правки уезжают, когда файл вернулся`() = runBlocking {
        share.mkdirs()
        file.writeBytes(Edits.toBytes(PinData.EMPTY, zone))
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
        file.writeBytes(Edits.toBytes(Edits.create(PinData.EMPTY, Draft("Важное", day = today), 1L).first, zone))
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
