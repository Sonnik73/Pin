package com.sonnik.pin.data

import com.sonnik.pin.engine.tr
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Zip-архив папки «Pin»: резервная копия, которая работает без Google. */
object Archive {
    const val ROOT = "Pin"
    private const val FIXED_TIME = 1_577_836_800_000L // 2020-01-01

    // Поток создаётся для одной упаковки. Заголовки JDK пишет побайтно, содержимое
    // блоками. На больших профилях не удваиваем и не копируем накопленный ZIP при
    // каждом росте буфера. В один массив собираем только готовый файл.
    private class ZipBytes(fileCount: Int) : OutputStream() {
        private val chunks = ArrayList<ByteArray>()
        private var current = ByteArray(fileCount.coerceIn(1, 512) * 512)
        private var used = 0
        private var previous = 0

        private fun next() {
            if (previous > Int.MAX_VALUE - current.size) throw java.io.IOException(tr("Файл слишком большой"))
            chunks.add(current)
            previous += current.size
            current = ByteArray((current.size * 2).coerceIn(8192, 1024 * 1024))
            used = 0
        }

        override fun write(b: Int) {
            if (used == current.size) next()
            current[used++] = b.toByte()
        }

        override fun write(bytes: ByteArray, off: Int, len: Int) {
            if (off < 0 || len < 0 || off > bytes.size - len) throw IndexOutOfBoundsException()
            var pos = off
            while (pos < off + len) {
                if (used == current.size) next()
                val count = minOf(current.size - used, off + len - pos)
                bytes.copyInto(current, used, pos, pos + count)
                used += count
                pos += count
            }
        }

        fun toByteArray(): ByteArray {
            if (previous > Int.MAX_VALUE - used) throw java.io.IOException(tr("Файл слишком большой"))
            val result = ByteArray(previous + used)
            var offset = 0
            for (chunk in chunks) {
                chunk.copyInto(result, offset)
                offset += chunk.size
            }
            current.copyInto(result, offset, 0, used)
            return result
        }
    }

    fun toBytes(files: List<MdFiles.File>): ByteArray = toBytes(files, emptyList())

    fun toBytes(files: List<MdFiles.File>, blobs: List<Pair<String, ByteArray>>): ByteArray =
        ZipBytes(files.size).also { write(it, files, blobs) }.toByteArray()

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
                val bytes = f.text.toByteArray(Charsets.UTF_8)
                if (bytes.size > MAX_FILE_BYTES) throw java.io.IOException(tr("Файл «{0}» больше 32 МБ. Разделите его перед сохранением.", f.path))
                zip.write(bytes)
                zip.closeEntry()
            }
            for ((path, open) in blobs.sortedBy { it.first }) {
                zip.putNextEntry(ZipEntry("$ROOT/$path").apply { time = FIXED_TIME })
                open().use { input ->
                    try {
                        LimitedStream(input, com.sonnik.pin.engine.Attachments.MAX_BYTES.toLong()).copyTo(zip)
                    } catch (e: TooBig) {
                        throw java.io.IOException(tr("файл больше 10 МБ"), e)
                    }
                }
                zip.closeEntry()
            }
        }
    }

    /** Оглавление сохранилось, но прочитаны не все данные. Такой файл нельзя чинить поверх оригинала. */
    class PartialRead(message: String) : java.io.IOException(message)

    private fun incomplete() = PartialRead(tr("Прочитана только часть архива. Проверьте исходный файл или выберите другую копию."))

    fun isComplete(tail: ByteArray): Boolean = entryCount(tail) != null
    fun isComplete(file: java.io.File): Boolean = entryCount(file) != null

    /**
     * ZipInputStream возвращает конец потока и при повреждённой подписи следующего элемента.
     * Сверяем число заголовков с оглавлением, включая каталоги и файлы сторонних программ.
     * Для ZIP64 берём счётчик из расширенной записи перед указателем на неё.
     */
    fun entryCount(bytes: ByteArray): Long? = entryCount(bytes, 0L)

    private fun entryCount(tail: ByteArray, offset: Long): Long? {
        val buf = ByteBuffer.wrap(tail).order(ByteOrder.LITTLE_ENDIAN)
        fun unsignedShort(i: Int) = buf.getShort(i).toInt() and 0xffff
        for (i in tail.size - 22 downTo maxOf(0, tail.size - 22 - 65535)) {
            if (buf.getInt(i) != 0x06054b50 || i + 22 + unsignedShort(i + 20) != tail.size) continue
            val count = unsignedShort(i + 10)
            if (count != 65535 || i < 20 || buf.getInt(i - 20) != 0x07064b50) return count.toLong()
            val pos = buf.getLong(i - 12) - offset
            if (pos !in 0L..(i - 76).toLong() || buf.getInt(pos.toInt()) != 0x06064b50) throw incomplete()
            return buf.getLong(pos.toInt() + 32)
        }
        return null
    }

    /** Конец архива, комментарий до 65535 байт и обычные записи ZIP64 (56 и 20 байт). */
    fun entryCount(file: java.io.File): Long? = java.io.RandomAccessFile(file, "r").use { raf ->
        val length = raf.length()
        val tail = ByteArray(minOf(length, 65535L + 22 + 76).toInt())
        val offset = length - tail.size
        raf.seek(offset)
        raf.readFully(tail)
        entryCount(tail, offset)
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
    ) {
        /** При ручном импорте пропуски показываем в отчёте. При синхронизации они запрещают замену файла. */
        fun requireAllFiles(): Content {
            if (skipped.isNotEmpty()) throw PartialRead(tr("Не удалось прочитать файл «{0}». Проверьте его размер и свободное место.", skipped.first()))
            return this
        }
    }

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
        expectedEntries: Long? = null,
    ): Content {
        val md = ArrayList<Pair<String, String>>()
        val blobs = ArrayList<Pair<String, ByteArray>>()
        val skipped = ArrayList<String>()
        // Тысячи небольших .md читаются одним буфером. Строка создаётся сразу
        // из его содержимого, без промежуточной копии всего файла в ByteArray.
        val chunk = ByteArray(8192)
        var text = ByteArrayOutputStream()
        var brokenAt: String? = null
        var count = 0L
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
                    count++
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
            // За повреждённым элементом могут лежать целые записи. По оглавлению файл
            // закончен, поэтому замена его префиксом после ошибки CRC недопустима.
            if (expectedEntries != null && (e is java.io.IOException || e is IllegalArgumentException)) {
                throw incomplete().apply { initCause(e) }
            }
            if (!salvage) throw e
            if (brokenAt == null) brokenAt = ""
        }
        if (expectedEntries != null && count != expectedEntries) throw incomplete()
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
