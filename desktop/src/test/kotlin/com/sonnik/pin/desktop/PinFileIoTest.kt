package com.sonnik.pin.desktop

import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PinFileIoTest {
    @Test
    fun intactCopyWinsOverStaleSidecarAndReadsLegacyFiles() {
        val dir = java.nio.file.Files.createTempDirectory("pin-legacy").toFile()
        try {
            val copy = LocalCopy(dir)
            val (task, id) = Edits.create(PinData.EMPTY, Draft("Акт", day = today), 1L)
            val valid = byteArrayOf(1, 2, 3)
            val data = Edits.addAttachment(task, id, "Акт.pdf", valid, 2L)
            val key = data.blobs.keys.single()
            val path = "Pin.zip"
            copy.save(path, data, true, zone, encoded = Edits.toBytes(data, zone))
            val zip = dir.listFiles()!!.single { it.extension == "zip" }
            val old = File(dir, zip.nameWithoutExtension + "-attachments/" + key.removePrefix("attachments/"))
            old.parentFile.mkdirs()
            old.writeBytes(byteArrayOf(3, 2, 1))
            assertArrayEquals(valid, copy.load(path, zone)!!.data.blobs[key])
            // Старый формат хранит единственный экземпляр вложения отдельно.
            old.writeBytes(valid)
            zip.writeBytes(Edits.toBytes(PinData(data.entries, data.people, data.lists, data.journal, emptyMap()), zone))
            assertArrayEquals(valid, copy.load(path, zone)!!.data.blobs[key])
            copy.save(path, data, true, zone)
            assertArrayEquals(valid, PinData.read(zip.readBytes(), zone).blobs[key])
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `при обрыве записи восстанавливаются прежние байты и сообщается об ошибке`() {
        val old = byteArrayOf(1, 2, 3)
        val next = byteArrayOf(4, 5)
        var file = old
        org.junit.Assert.assertThrows(java.io.IOException::class.java) {
            PinFileIo.replaceChecked(old, next) { bytes ->
                file = bytes
                if (bytes === next) throw java.io.IOException("write interrupted")
            }
        }
        org.junit.Assert.assertArrayEquals(old, file)
    }

    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 11, 7).toEpochDay()

    @Test
    fun `два компьютера пишут в один файл одновременно — ни одна правка не теряется`() {
        val file = java.nio.file.Files.createTempFile("pin", ".zip").toFile()
        file.writeBytes(Edits.toBytes(PinData.EMPTY, zone))
        val workers = (1..2).map { pc ->
            thread {
                repeat(15) { i ->
                    val id = "pc$pc-$i"
                    while (true) {
                        try {
                            PinFileIo.update(file) { bytes ->
                                val onDisk = PinData.read(bytes, zone)
                                val e = EntryEntity(id = id, type = EntryType.ONE_TIME.name, title = id, dueDay = today, originalDay = today, createdAt = 1L, updatedAt = 1L)
                                val merged = Edits.merge(PinData(onDisk.entries + e, onDisk.people, onDisk.lists, onDisk.journal, onDisk.blobs), onDisk)
                                Unit to Edits.toBytes(merged, zone)
                            }
                            break
                        } catch (_: FileBusyException) {
                            Thread.sleep(5)
                        }
                    }
                }
            }
        }
        workers.forEach { it.join() }
        val result = PinData.read(PinFileIo.readLocked(file), zone)
        assertEquals(30, result.entries.size)
    }

    @Test
    fun `копия на компьютере — своя у каждого файла, с несохранёнными правками и вложениями`() {
        val dir = java.nio.file.Files.createTempDirectory("pin-local").toFile()
        val copy = LocalCopy(dir)
        val (data, id) = Edits.create(PinData.EMPTY, Draft("Позвонить", day = today), 1L)
        val withFile = Edits.addAttachment(data, id, "Счёт.pdf", byteArrayOf(1, 2, 3), 2L)
        copy.save("\\\\ПК1\\Pin\\Pin.zip", withFile, unsaved = true, zone = zone)
        copy.save("D:\\другой.zip", PinData.EMPTY, unsaved = false, zone = zone)
        val back = copy.load("\\\\ПК1\\Pin\\Pin.zip", zone)!!
        assertEquals("Позвонить", back.data.byId.getValue(id).title)
        assertEquals(true, back.unsaved)
        val a = com.sonnik.pin.engine.Attachments.parse(back.data.byId.getValue(id).attachments).single()
        assertEquals(3, back.data.blob(a)!!.size)
        assertEquals(0, copy.load("D:\\другой.zip", zone)!!.data.entries.size)
        assertEquals(null, copy.load("E:\\никогда.zip", zone))
        // Убрали вложение — его файл из копии тоже уходит.
        copy.save("\\\\ПК1\\Pin\\Pin.zip", Edits.removeAttachment(back.data, id, a.id, 3L), unsaved = false, zone = zone)
        assertEquals(null, copy.load("\\\\ПК1\\Pin\\Pin.zip", zone)!!.data.blob(a))
        dir.deleteRecursively()
    }
}
