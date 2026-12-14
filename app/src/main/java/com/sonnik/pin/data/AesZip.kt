package com.sonnik.pin.data

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/*
 * Общий файл с паролем: zip стандарта WinZip AES-256 с одним элементом — [AesZip] пишет и открывает, [AesZipReader] читает.
 * Файл в этом формате открывается 7-Zip и WinRAR с паролем, без Pin; внутри элемента — обычное содержимое (для Pin это открытый
 * `Pin.zip` с `.md`-файлами), без второго сжатия: оно уже сжато.
 *
 * Ключи — PBKDF2-HMAC-SHA1, 1000 оборотов, как требует стандарт (соль у каждого элемента своя, поэтому на архив из тысяч
 * элементов он не годится — здесь элемент один). Шифрование — AES в режиме счётчика: счётчик 128-битный, little-endian,
 * с единицы; в конце элемента 10 байт кода подлинности HMAC-SHA1 — обрыв и подмена ловятся проверкой.
 *
 * Запись идёт потоком (размеры уходят в описатель после данных), чтение — по центральному каталогу, поэтому нужен файл или байты,
 * а не простой поток. Читают так: `AesZip.open` → прочесть всё → `verify` — и только потом пользоваться прочитанным.
 */

private const val MAC_BYTES = 10
private const val AE_1 = 1 // старый вариант стандарта: в код подлинности входит соль

object AesZip {
    /** AES-256 — единственная сила, которую пишет Pin; чужие архивы читаются и в 128, и в 192 битах. */
    const val STRENGTH_256 = 3
    private const val AE_2 = 2
    private const val VERSION_NEEDED = 51
    private const val METHOD_AES = 99
    private const val METHOD_STORED = 0
    private const val METHOD_DEFLATED = 8
    private const val FLAG_ENCRYPTED = 0x0001
    private const val FLAG_UTF8 = 0x0800
    private const val FLAG_DESCRIPTOR = 0x0008
    private const val EXTRA_AES = 0x9901
    private const val EXTRA_SIZE = 11
    private const val ITERATIONS = 1000

    private const val LOCAL_SIG = 0x04034b50
    private const val DESCRIPTOR_SIG = 0x08074b50
    private const val CENTRAL_SIG = 0x02014b50
    private const val END_SIG = 0x06054b50

    /** Пароль не подошёл: контрольные два байта элемента не совпали с тем, что вышло из пароля. */
    class BadPassword : IOException("password rejected")

    /** Архив устроен не так или испорчен: структура не разбирается либо код подлинности не сошёлся. */
    class Damaged(message: String) : IOException(message)

    /**
     * Собрать архив с одним элементом [name]; содержимое элемента пишет [content] в полученный поток — целиком, до возврата.
     * Символы пароля вне ASCII кодируются в UTF-8 — так же, как в 7-Zip и WinRAR.
     */
    fun write(out: OutputStream, name: String, password: CharArray, content: (OutputStream) -> Unit) {
        val keyLength = keySize(STRENGTH_256)
        val salt = ByteArray(saltSize(keyLength)).also { SecureRandom().nextBytes(it) }
        val keys = Keys.of(password, salt, keyLength)
        val fileName = name.toByteArray(Charsets.UTF_8)
        val extra = ByteBuffer.allocate(EXTRA_SIZE).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(EXTRA_AES.toShort()).putShort(7).putShort(AE_2.toShort()).putShort(0x4541.toShort()) // «AE»
            .put(STRENGTH_256.toByte()).putShort(METHOD_STORED.toShort()).array()
        val flags = (FLAG_ENCRYPTED or FLAG_UTF8 or FLAG_DESCRIPTOR).toShort()
        // Размеры известны только после данных: в заголовке нули, настоящие значения уходят описателем и каталогом.
        out.write(
            ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(LOCAL_SIG).putShort(VERSION_NEEDED.toShort()).putShort(flags)
                .putShort(METHOD_AES.toShort()).putShort(0).putShort(0).putInt(0).putInt(0).putInt(0)
                .putShort(fileName.size.toShort()).putShort(extra.size.toShort()).array(),
        )
        out.write(fileName)
        out.write(extra)
        out.write(salt)
        out.write(keys.verifier)

        val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(keys.macKey, "HmacSHA1")) }
        val counter = Counter(keys.aesKey)
        var size = 0L
        content(object : OutputStream() {
            override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)

            override fun write(b: ByteArray, off: Int, len: Int) {
                if (len == 0) return
                val piece = ByteArray(len)
                counter.crypt(b, off, len, piece, 0)
                out.write(piece)
                mac.update(piece, 0, len)
                size += len
            }
        })
        out.write(mac.doFinal(), 0, MAC_BYTES)
        val total = salt.size + keys.verifier.size + size + MAC_BYTES
        out.write(
            ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(DESCRIPTOR_SIG).putInt(0).putInt(total.toInt()).putInt(size.toInt()).array(),
        )
        val central = ByteBuffer.allocate(46).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(CENTRAL_SIG).putShort(VERSION_NEEDED.toShort()).putShort(VERSION_NEEDED.toShort())
            .putShort(flags).putShort(METHOD_AES.toShort()).putShort(0).putShort(0)
            .putInt(0).putInt(total.toInt()).putInt(size.toInt())
            .putShort(fileName.size.toShort()).putShort(extra.size.toShort()).putShort(0).putShort(0).putShort(0).putInt(0).putInt(0)
            .array()
        out.write(central)
        out.write(fileName)
        out.write(extra)
        out.write(
            ByteBuffer.allocate(22).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(END_SIG).putShort(0).putShort(0).putShort(1).putShort(1)
                .putInt(central.size + fileName.size + extra.size)
                .putInt((30 + fileName.size + extra.size + total + 16).toInt()).putShort(0).array(),
        )
    }

    /** Архив в байтах — для тестов и небольших содержимых. */
    fun toBytes(name: String, password: CharArray, content: (OutputStream) -> Unit): ByteArray =
        ByteArrayOutputStream().also { write(it, name, password, content) }.toByteArray()

    /** Первые байты файла: это zip, чей первый элемент зашифрован по WinZip AES (у открытого архива метод первого элемента — 0 или 8). */
    fun looksEncrypted(head: ByteArray): Boolean =
        head.size >= 10 && head[0] == 0x50.toByte() && head[1] == 0x4b.toByte() && head[2] == 0x03.toByte() && head[3] == 0x04.toByte() && u16(head, 8) == METHOD_AES

    fun open(file: File, password: CharArray): AesZipReader = open(FileSource(file), password)

    fun open(bytes: ByteArray, password: CharArray): AesZipReader = open(BytesSource(bytes), password)

    private fun open(source: Source, password: CharArray): AesZipReader {
        try {
            val length = source.length()
            val tail = ByteArray(minOf(length, 22L + 65_535L).toInt())
            if (tail.size < 22) throw Damaged("shorter than the end of a zip")
            readFully(source, length - tail.size, tail)
            // Запись «конец каталога» — последняя: после неё только комментарий записанной в ней длины.
            var end = -1
            for (i in tail.size - 22 downTo 0) {
                if (u32(tail, i) == END_SIG.toLong() && i + 22 + u16(tail, i + 20) == tail.size) { end = i; break }
            }
            if (end < 0) throw Damaged("no end record")
            if (u16(tail, end + 10) != 1) throw Damaged("expected one entry")
            val centralAt = u32(tail, end + 16)

            val central = ByteArray(46)
            readFully(source, centralAt, central)
            if (u32(central, 0) != CENTRAL_SIG.toLong()) throw Damaged("central record not in place")
            if (u16(central, 10) != METHOD_AES) throw Damaged("entry is not WinZip AES")
            val compressed = u32(central, 20)
            val original = u32(central, 24)
            val localAt = u32(central, 42)
            val extra = ByteArray(u16(central, 30))
            readFully(source, centralAt + 46 + u16(central, 28), extra)
            val info = parseAesExtra(extra) ?: throw Damaged("no WinZip AES field")
            val keyLength = keySize(info.strength)
            val saltLength = saltSize(keyLength)

            val local = ByteArray(30)
            readFully(source, localAt, local)
            if (u32(local, 0) != LOCAL_SIG.toLong()) throw Damaged("local record not in place")
            val dataAt = localAt + 30 + u16(local, 26) + u16(local, 28)
            if (compressed < saltLength + 2L + MAC_BYTES || dataAt + compressed > centralAt) throw Damaged("entry sizes inconsistent")

            val salt = ByteArray(saltLength)
            readFully(source, dataAt, salt)
            val keys = Keys.of(password, salt, keyLength)
            val check = ByteArray(2)
            readFully(source, dataAt + saltLength, check)
            if (keys.verifier[0] != check[0] || keys.verifier[1] != check[1]) throw BadPassword()

            val cipher = CipherText(source, dataAt + saltLength + 2, compressed - saltLength - 2 - MAC_BYTES, info.version == AE_1, keys, saltLength)
            return AesZipReader(cipher, original, if (info.method == METHOD_DEFLATED) Inflater(true) else null)
        } catch (e: Exception) {
            source.close()
            throw e
        }
    }

    /** Соль — половина ключа, как в стандарте: 8, 12 или 16 байт. */
    private fun saltSize(keyLength: Int): Int = keyLength / 2

    private fun keySize(strength: Int): Int = when (strength) {
        1 -> 16
        2 -> 24
        3 -> 32
        else -> throw Damaged("unknown encryption strength $strength")
    }

    /** Поле 0x9901 каталога: версия стандарта, сила шифрования и настоящее сжатие элемента. */
    private fun parseAesExtra(extra: ByteArray): AesInfo? {
        var i = 0
        while (i + 4 <= extra.size) {
            val id = u16(extra, i)
            val size = u16(extra, i + 2)
            val at = i + 4
            if (id == EXTRA_AES && size >= 7 && at + 7 <= extra.size) {
                val version = u16(extra, at)
                if (version != AE_1 && version != AE_2) return null
                return AesInfo(version, extra[at + 4].toInt(), u16(extra, at + 5))
            }
            i = at + size
        }
        return null
    }
}

/**
 * Элемент зашифрованного архива: [read] отдаёт расшифрованное содержимое (разжатое, если элемент был сжат). [verify] сверяет
 * код подлинности и размер — обязателен после чтения, до того как данными пользуются; непрочитанное дочитывает сам.
 */
class AesZipReader internal constructor(private val cipher: CipherText, private val expected: Long, private val inflater: Inflater?) :
    InputStream() {
    private val input: InputStream = if (inflater != null) InflaterInputStream(cipher, inflater, 256 * 1024) else cipher
    private var produced = 0L
    private var verified = false

    /** Проверка не прошла — запоминается, чтобы повторный вызов [verify] ответил тем же, а не «всё в порядке». */
    private var failure: Exception? = null

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int = input.read(b, off, len).also { if (it > 0) produced += it }

    /**
     * Сверяет код подлинности и размер. Читатель содержимого часто останавливается, не дойдя до конца (например, читатель zip
     * не читает каталог за последней записью), поэтому непрочитанное дочитывается здесь — разжатое и шифротекст.
     */
    fun verify() {
        failure?.let { throw it }
        if (verified) return
        verified = true
        try {
            val sink = ByteArray(256 * 1024)
            if (inflater != null) while (read(sink, 0, sink.size) >= 0) Unit
            cipher.finish()
            val total = if (inflater != null) produced else cipher.decrypted
            if (expected >= 0 && total != expected) throw AesZip.Damaged("size differs from the directory: $total of $expected")
        } catch (e: Exception) {
            failure = e
            throw e
        }
    }

    /**
     * Читатель содержимого обычно закрывает поток сам, как только дочитал своё (читатель zip делает это до [verify]), поэтому
     * закрытие не мешает последующей проверке. Кто закрыл, не проверив, — проверку делает закрытие (ошибку уже некому показать,
     * но явный [verify] после этого её повторит), и источник освобождается в любом случае.
     */
    override fun close() {
        if (!verified) runCatching { verify() }
        inflater?.end()
        cipher.close()
    }
}

/** Шифротекст элемента: расшифровывает на лету и считает HMAC; [finish] дочитывает и сверяет код. */
internal class CipherText(
    private val source: Source,
    private val at: Long,
    private val length: Long,
    saltInMac: Boolean,
    keys: Keys,
    saltLength: Int,
) : InputStream() {
    private val mac = Mac.getInstance("HmacSHA1").apply { init(SecretKeySpec(keys.macKey, "HmacSHA1")) }
    private val counter = Counter(keys.aesKey)
    private var left = length

    /** Сколько расшифровано — всё, что прочитано и дочитано. */
    var decrypted = 0L
        private set

    init {
        if (saltInMac) {
            val salt = ByteArray(saltLength)
            readFully(source, at - 2 - salt.size, salt)
            mac.update(salt)
        }
    }

    override fun read(): Int {
        val one = ByteArray(1)
        val n = read(one, 0, 1)
        return if (n <= 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (left <= 0) return -1
        val want = minOf(len.toLong(), left).toInt()
        val n = source.read(at + length - left, b, off, want)
        if (n <= 0) throw EOFException("archive truncated")
        val encrypted = b.copyOfRange(off, off + n)
        counter.crypt(encrypted, 0, n, b, off)
        mac.update(encrypted, 0, n)
        left -= n
        decrypted += n
        return n
    }

    /** Дочитать шифротекст (читатель мог остановиться раньше конца) и сверить код подлинности. */
    fun finish() {
        val sink = ByteArray(256 * 1024)
        while (left > 0) if (read(sink, 0, sink.size) <= 0) throw EOFException("archive truncated")
        val code = ByteArray(MAC_BYTES)
        readFully(source, at + length, code)
        val actual = mac.doFinal()
        for (i in code.indices) {
            if (actual[i] != code[i]) throw AesZip.Damaged("authentication code mismatch: the file is corrupt or altered")
        }
    }

    override fun close() = source.close()
}

/**
 * AES в режиме счётчика по WinZip AES: каждый блок гаммы — AES от счётчика, счётчик 128-битный little-endian, с единицы.
 * Гамма заготавливается пачкой блоков одним вызовом шифра. Один экземпляр — на один элемент, между потоками не передаётся.
 */
private class Counter(key: ByteArray) {
    private val aes = Cipher.getInstance("AES/ECB/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES")) }
    private val pad = ByteArray(16 * BATCH)
    private val buffer: ByteBuffer = ByteBuffer.wrap(pad).order(ByteOrder.LITTLE_ENDIAN)
    private var value = 1L
    private var have = 0
    private var used = 0

    fun crypt(data: ByteArray, off: Int, len: Int, out: ByteArray, outOff: Int) {
        var p = off
        var q = outOff
        var left = len
        while (left > 0) {
            if (used == have) refill()
            val n = minOf(left, have - used)
            for (i in 0 until n) out[q + i] = (data[p + i].toInt() xor pad[used + i].toInt()).toByte()
            p += n
            q += n
            left -= n
            used += n
        }
    }

    private fun refill() {
        buffer.clear()
        repeat(BATCH) { buffer.putLong(value++).putLong(0) }
        aes.doFinal(pad, 0, pad.size, pad, 0)
        used = 0
        have = pad.size
    }

    private companion object {
        const val BATCH = 256
    }
}

/** Ключи элемента — AES, HMAC-SHA1 и два контрольных байта — из пароля и соли (PBKDF2-HMAC-SHA1, 1000 оборотов). */
internal class Keys(val aesKey: ByteArray, val macKey: ByteArray, val verifier: ByteArray) {
    companion object {
        fun of(password: CharArray, salt: ByteArray, keyLength: Int): Keys {
            val size = keyLength
            val spec = PBEKeySpec(password, salt, 1000, (2 * size + 2) * 8)
            try {
                val all = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
                return Keys(all.copyOfRange(0, size), all.copyOfRange(size, 2 * size), all.copyOfRange(2 * size, 2 * size + 2))
            } finally {
                spec.clearPassword()
            }
        }
    }
}

private class AesInfo(val version: Int, val strength: Int, val method: Int)

/** Откуда читается архив: файл или байты. Читатель держит источник открытым до закрытия. */
internal interface Source {
    fun length(): Long
    fun read(at: Long, b: ByteArray, off: Int, len: Int): Int
    fun close()
}

private class FileSource(file: File) : Source {
    private val raf = RandomAccessFile(file, "r")

    override fun length(): Long = raf.length()

    override fun read(at: Long, b: ByteArray, off: Int, len: Int): Int {
        raf.seek(at)
        return raf.read(b, off, len)
    }

    override fun close() = raf.close()
}

private class BytesSource(private val bytes: ByteArray) : Source {
    override fun length(): Long = bytes.size.toLong()

    override fun read(at: Long, b: ByteArray, off: Int, len: Int): Int {
        if (at >= bytes.size) return -1
        val n = minOf(len.toLong(), bytes.size - at).toInt()
        System.arraycopy(bytes, at.toInt(), b, off, n)
        return n
    }

    override fun close() {}
}

private fun readFully(source: Source, at: Long, b: ByteArray) {
    var done = 0
    while (done < b.size) {
        val n = source.read(at + done, b, done, b.size - done)
        if (n <= 0) throw EOFException("archive truncated")
        done += n
    }
}

private fun u16(b: ByteArray, at: Int): Int = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

private fun u32(b: ByteArray, at: Int): Long = (u16(b, at).toLong() and 0xffff) or ((u16(b, at + 2).toLong() and 0xffff) shl 16)
