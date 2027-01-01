package com.sonnik.pin.data

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Zip-архив папки «Pin»: резервная копия, которая работает без Google. */
object Archive {
    const val ROOT = "Pin"
    private const val FIXED_TIME = 1_577_836_800_000L // 2020-01-01

    fun toBytes(files: List<MdFiles.File>): ByteArray =
        java.io.ByteArrayOutputStream().also { write(it, files) }.toByteArray()

    fun toBytes(files: List<MdFiles.File>, blobs: List<Pair<String, ByteArray>>): ByteArray =
        java.io.ByteArrayOutputStream().also { write(it, files, blobs) }.toByteArray()

    /** [blobs] — вложения: путь вида «attachments/<id>/<имя>» и содержимое. */
    fun write(out: OutputStream, files: List<MdFiles.File>, blobs: List<Pair<String, ByteArray>> = emptyList()) =
        writeSources(out, files, blobs.map { (path, bytes) -> path to { bytes.inputStream() } })

    /**
     * То же, но вложения читаются по одному прямо из файлов — в памяти не держится больше одного буфера.
     * [blobs] — путь в архиве и способ открыть содержимое.
     */
    fun writeSources(out: OutputStream, files: List<MdFiles.File>, blobs: List<Pair<String, () -> InputStream>>) {
        ZipOutputStream(out).use { zip ->
            for (f in files) {
                // Постоянное время файлов: одинаковые данные дают байт-в-байт одинаковый архив (не перезаписываем зря).
                zip.putNextEntry(ZipEntry("$ROOT/${f.path}").apply { time = FIXED_TIME })
                zip.write(f.text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            for ((path, open) in blobs.sortedBy { it.first }) {
                zip.putNextEntry(ZipEntry("$ROOT/$path").apply { time = FIXED_TIME })
                open().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    /**
     * Целый ли архив: у zip в конце есть запись «конец каталога». Оборванная запись её теряет, а чтение по порядку
     * такого архива может молча вернуть только часть файлов — поэтому проверяем явно.
     */
    fun isComplete(tail: ByteArray): Boolean {
        if (tail.size < 22) return false
        for (i in tail.size - 22 downTo maxOf(0, tail.size - 22 - 65_535)) {
            if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() && tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()) return true
        }
        return false
    }

    fun isComplete(file: java.io.File): Boolean {
        val n = minOf(file.length(), 22L + 65_535L).toInt()
        val tail = ByteArray(n)
        java.io.RandomAccessFile(file, "r").use { raf ->
            raf.seek(file.length() - n)
            raf.readFully(tail)
        }
        return isComplete(tail)
    }

    /**
     * Содержимое архива: .md-файлы и вложения. [skipped] — что не прочитано (больше предела): не теряется молча,
     * попадает в отчёт импорта.
     *
     * [brokenAt] — заполнен только в режиме спасения ([readContent] с `salvage = true`): имя записи, на которой чтение
     * остановилось; пустая строка — архив оборван между записями или внутри заголовка следующей, имени нет;
     * null — файл прочитан целиком. [missing] — сколько записей не прочиталось, если это известно по оглавлению архива.
     */
    data class Content(
        val files: List<Pair<String, String>>,
        val blobs: List<Pair<String, ByteArray>>,
        val skipped: List<String> = emptyList(),
        val brokenAt: String? = null,
        val missing: Int? = null,
    )

    /**
     * Предел одного .md-файла в архиве. Описание задачи — килобайты, а месячный файл журнала на большой базе — мегабайты:
     * при прежних 2 МБ журнал самого месяца молча не доезжал.
     */
    const val MAX_FILE_BYTES: Int = 32 * 1024 * 1024

    /**
     * .md и вложения (attachments/…, до [maxBlobBytes] каждое) за один проход.
     * С [onBlob] вложения не собираются в память, а отдаются потоком по одному (путь и содержимое).
     *
     * Обычный режим читает архив целиком: испорченная запись (обрыв, битая CRC) — ошибка целиком. В режиме спасения
     * ([salvage]) такая запись останавливает чтение, а возвращается всё, что прочиталось до неё: целостность каждой записи
     * проверяет сам `ZipInputStream` (CRC в описателе записи). Вложение больше предела и там не рушит архив — пропускается.
     */
    fun readContent(
        input: InputStream,
        maxFileBytes: Int = MAX_FILE_BYTES,
        maxBlobBytes: Int = com.sonnik.pin.engine.Attachments.MAX_BYTES,
        onBlob: ((String, InputStream) -> Unit)? = null,
        salvage: Boolean = false,
    ): Content {
        val md = ArrayList<Pair<String, String>>()
        val blobs = ArrayList<Pair<String, ByteArray>>()
        val skipped = ArrayList<String>()
        // Тысячи небольших .md читаются одним буфером. Строка создаётся сразу
        // из его содержимого, без промежуточной копии всего файла в ByteArray.
        val chunk = ByteArray(8192)
        var text = ByteArrayOutputStream()
        var brokenAt: String? = null
        try {
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = try {
                        zip.nextEntry ?: break
                    } catch (e: Exception) {
                        // Обрыв внутри заголовка следующей записи: имени у неё нет.
                        if (!salvage) throw e
                        brokenAt = ""
                        break
                    }
                    val name = entry.name.replace('\\', '/')
                    if (entry.isDirectory || name.contains("../")) continue
                    // «Pin/attachments/<id>/<имя>» или «attachments/<id>/<имя>» — вложение.
                    val at = name.indexOf("attachments/")
                    val attachment = if (at == 0 || (at > 0 && name[at - 1] == '/')) {
                        com.sonnik.pin.engine.Attachments.fromPath(name.substring(at))
                    } else {
                        null
                    }
                    try {
                        when {
                            attachment != null && onBlob != null -> try {
                                onBlob(attachment.path, LimitedStream(zip, maxBlobBytes.toLong()))
                            } catch (e: TooBig) {
                                // Слишком большое вложение не рушит весь архив: пропускается и попадает в отчёт. В режиме спасения
                                // остаток записи читается здесь же: если она оборвана, остановимся на ней, а не на следующей.
                                skipped += name
                                if (salvage) zip.closeEntry()
                            } catch (e: java.io.IOException) {
                                // Не записавшееся вложение (ошибка чтения) — тоже в отчёт; при спасении это признак обрыва.
                                if (salvage) throw e
                                skipped += name
                            }
                            attachment != null -> {
                                val bytes = zip.readNBytesCompat(maxBlobBytes + 1, chunk)
                                // Больше предела — не обрезается, а пропускается и попадает в отчёт.
                                if (bytes.size <= maxBlobBytes) blobs += attachment.path to bytes else skipped += name
                            }
                            name.endsWith(".md", ignoreCase = true) -> {
                                text.reset()
                                zip.readInto(text, chunk, maxFileBytes)
                                // Проверяем лишний байт отдельно, не удваивая буфер на границе лимита.
                                if (text.size() == maxFileBytes && zip.read() >= 0) skipped += name
                                else md += name to text.toString(Charsets.UTF_8.name())
                                // Разовый большой журнал не удерживает память до конца распаковки.
                                if (text.size() > 256 * 1024) text = ByteArrayOutputStream()
                            }
                        }
                    } catch (e: Exception) {
                        if (!salvage) throw e
                        brokenAt = name
                        break
                    }
                }
            }
        } catch (e: Exception) {
            if (!salvage) throw e
            if (brokenAt == null) brokenAt = ""
        }
        return Content(stripCommonRoot(md), blobs, skipped, brokenAt)
    }

    /** Вложение больше предела — единственная ошибка чтения, которая не значит, что архив испорчен. */
    private class TooBig : java.io.IOException("вложение больше предела")

    /**
     * Поток не длиннее [limit] байт и не закрывающий архив под собой. За пределом — ошибка, а не конец файла:
     * обрезанное вложение иначе сохранялось и дальше считалось «уже есть».
     */
    private class LimitedStream(private val src: InputStream, private var left: Long) : InputStream() {
        private fun beyond(): Int {
            if (src.read() >= 0) throw TooBig()
            return -1
        }

        override fun read(): Int = if (left <= 0) beyond() else src.read().also { if (it >= 0) left-- }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return beyond()
            val n = src.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }
        override fun close() {}
    }

    private fun InputStream.readInto(buffer: ByteArrayOutputStream, chunk: ByteArray, limit: Int) {
        while (buffer.size() < limit) {
            val n = read(chunk, 0, minOf(chunk.size, limit - buffer.size()))
            if (n <= 0) break
            buffer.write(chunk, 0, n)
        }
    }

    internal fun InputStream.readNBytesCompat(limit: Int, chunk: ByteArray = ByteArray(8192)): ByteArray {
        val buffer = ByteArrayOutputStream()
        readInto(buffer, chunk, limit)
        return buffer.toByteArray()
    }

    fun stripCommonRoot(files: List<Pair<String, String>>): List<Pair<String, String>> {
        val known = setOf("tasks", "people", "birthdays", "holidays", "plans", "gifts", "lists", "habits", "moments", "notes", "journal", "attachments", ".pin")
        val firsts = files.map { it.first.substringBefore('/', "") }.toSet()
        val root = firsts.singleOrNull()?.takeIf { it.isNotEmpty() && it !in known } ?: return files
        return files.map { (path, text) -> path.removePrefix("$root/") to text }
    }
}
