package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Общий файл `Pin.zip` с паролем — чтение, запись и понятные сообщения, одни для телефона и Windows. Формат — [AesZip]:
 * zip стандарта WinZip AES-256 с одним элементом, внутри — обычный открытый `Pin.zip`.
 *
 * Прочитанное можно использовать только после полной проверки подлинности: она входит в [read] — данные возвращаются,
 * если сошёлся код подлинности всего файла. Не вышло — [Problem] с причиной: пароль или повреждённый файл.
 */
object SecretArchive {
    /** Сколько байтов с начала файла нужно, чтобы узнать зашифрованный общий файл. */
    const val HEAD_BYTES = 10
    const val MIN_PASSWORD = 8

    /** Имя единственного элемента в зашифрованном архиве — то, что увидит человек, открыв файл 7-Zip или WinRAR. */
    const val ENTRY_NAME = "Pin.zip"

    /** Общий файл зашифрован — по первым [HEAD_BYTES] байтам. */
    fun isEncrypted(head: ByteArray): Boolean = AesZip.looksEncrypted(head)

    /** Почему пароль не подходит; null — подходит. */
    fun passwordProblem(password: String): String? =
        if (password.length < MIN_PASSWORD) tr("Пароль короче {0} знаков", MIN_PASSWORD) else null

    /**
     * Почему пару «пароль — ещё раз» из окна настройки не сохранить; null — можно: задан верно и дважды одинаково,
     * либо поле пустое, когда пароль уже был, — тогда пароль убирают.
     */
    fun passwordProblem(password: String, repeat: String, hasPassword: Boolean): String? = when {
        hasPassword && password.isEmpty() -> null
        password != repeat -> tr("Пароли не совпадают")
        else -> passwordProblem(password)
    }

    fun write(out: OutputStream, password: CharArray, files: List<MdFiles.File>, blobs: List<Pair<String, () -> InputStream>>) {
        AesZip.write(out, ENTRY_NAME, password) { Archive.writeSources(it, files, blobs) }
    }

    fun read(
        file: File,
        password: CharArray,
        maxFileBytes: Int = Archive.MAX_FILE_BYTES,
        maxBlobBytes: Int = Attachments.MAX_BYTES,
        onBlob: ((String, InputStream) -> Unit)? = null,
    ): Archive.Content = open({ AesZip.open(file, password) }, maxFileBytes, maxBlobBytes, onBlob)

    fun read(
        bytes: ByteArray,
        password: CharArray,
        maxFileBytes: Int = Archive.MAX_FILE_BYTES,
        maxBlobBytes: Int = Attachments.MAX_BYTES,
        onBlob: ((String, InputStream) -> Unit)? = null,
    ): Archive.Content = open({ AesZip.open(bytes, password) }, maxFileBytes, maxBlobBytes, onBlob)

    private fun open(reader: () -> AesZipReader, maxFileBytes: Int, maxBlobBytes: Int, onBlob: ((String, InputStream) -> Unit)?): Archive.Content {
        val source = try {
            reader()
        } catch (e: Exception) {
            throw Problem.of(e)
        }
        return source.use {
            val content = try {
                Archive.readContent(it, maxFileBytes, maxBlobBytes, onBlob)
            } catch (e: Exception) {
                throw Problem.of(e)
            }
            try {
                it.verify()
            } catch (e: Exception) {
                throw Problem.of(e)
            }
            content
        }
    }

    /** Общий файл с паролем не читается: [reason] говорит, в чём дело, [message] — что показать человеку. */
    class Problem(val reason: Reason, override val message: String) : IOException(message) {
        enum class Reason {
            /** Пароль не тот — нужно спросить его у человека. */
            PASSWORD,

            /** Файл испорчен или записан не полностью — читать нечего, придётся чинить своими данными. */
            DAMAGED,
        }

        companion object {
            fun of(e: Throwable): Problem = when (e) {
                is Problem -> e
                is AesZip.BadPassword -> Problem(Reason.PASSWORD, tr("Неверный пароль к общему файлу"))
                else -> Problem(
                    Reason.DAMAGED,
                    tr("Общий файл защищён паролем, но не читается: испорчен или записан не полностью"),
                ).apply { initCause(e) }
            }
        }
    }
}

/**
 * Хранилище секретов устройства — пароль общего файла и всё, что нельзя писать открытым текстом. Телефон держит значения под
 * ключом хранилища ключей Android, Windows — под защитой учётной записи (DPAPI); в тестах — в памяти.
 */
interface SecretStore {
    /** Сохранённое значение; null — не сохранено или ключ, которым оно закрыто, больше недоступен. */
    fun get(name: String): String?

    /** Сохранить; null — убрать. */
    fun put(name: String, value: String?)
}

/** Секреты в памяти — для тестов. */
class MemorySecretStore : SecretStore {
    private val values = HashMap<String, String>()

    override fun get(name: String): String? = values[name]

    override fun put(name: String, value: String?) {
        if (value == null) values.remove(name) else values[name] = value
    }
}
