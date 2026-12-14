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
        write(out, password) { Archive.writeSources(it, files, blobs) }
    }

    /**
     * Записать общий файл с паролем, отдавая открытый `Pin.zip` потоком, — для синхронизации, которая собирает архив
     * во временный файл: байты те же, что при [write] со списком файлов.
     */
    fun write(out: OutputStream, password: CharArray, content: (OutputStream) -> Unit) {
        AesZip.write(out, ENTRY_NAME, password, content)
    }

    /** Файл с начала — общий файл с паролем. */
    fun isEncrypted(file: File): Boolean = file.inputStream().use { input ->
        val head = ByteArray(HEAD_BYTES)
        var n = 0
        while (n < head.size) {
            val read = input.read(head, n, head.size - n)
            if (read < 0) break
            n += read
        }
        isEncrypted(head)
    }

    /**
     * Раскрыть общий файл с паролем [file] в обычный открытый zip [into] — для кода, который работает с открытым архивом
     * во временном файле. Не раскрылся — [Problem], [into] удаляется.
     */
    fun decrypt(file: File, password: CharArray, into: File) {
        try {
            AesZip.open(file, password).use { input ->
                into.outputStream().buffered().use { input.copyTo(it) }
                input.verify()
            }
        } catch (e: Exception) {
            into.delete()
            throw Problem.of(e)
        }
    }

    /** Байты закрытого файла → открытый архив (в памяти — для Windows, которая держит файл байтами); не раскрылся — [Problem]. */
    fun decrypt(bytes: ByteArray, password: CharArray): ByteArray {
        val out = java.io.ByteArrayOutputStream(maxOf(1, bytes.size - 256))
        try {
            AesZip.open(bytes, password).use { input ->
                input.copyTo(out)
                input.verify()
            }
        } catch (e: Exception) {
            throw Problem.of(e)
        }
        return out.toByteArray()
    }

    /** Открытый архив → байты закрытого файла. */
    fun seal(bytes: ByteArray, password: CharArray): ByteArray = AesZip.toBytes(ENTRY_NAME, password) { it.write(bytes) }

    /** Что показать человеку, если общий файл с паролем не раскрылся; [hasPassword] — на этом устройстве пароль задан (значит, он не тот). */
    fun lockedMessage(problem: Problem, hasPassword: Boolean): String = when (problem.reason) {
        Problem.Reason.PASSWORD ->
            if (hasPassword) tr("Неверный пароль к общему файлу — смените его в настройках, в разделе «Защита»")
            else tr("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»")
        Problem.Reason.DAMAGED -> problem.message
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

/**
 * Пароль общего файла на устройстве — то, что спрашивают чтение и запись `Pin.zip` (телефон и Windows по-своему хранят
 * его в [SecretStore]).
 *
 * Убранный пароль устройство помнит, пока общий файл не станет открытым: файл на Диске ещё закрыт старым паролем, и без него
 * его не прочитать — [remove] только перестаёт закрывать файл шифром, а [forget] зовёт синхронизация, когда прочла открытый файл.
 */
interface SharedFileSecret {
    /** Пароль, которым это устройство раскрывает общий файл; null — не задан. */
    fun password(): String?

    /** Закрывать общий файл шифром при сохранении: пароль задан и его не убирают. */
    fun encrypt(): Boolean

    /** Задать или сменить пароль — с этого момента общий файл закрывается шифром. */
    fun set(password: String)

    /** Убрать пароль: общий файл больше не закрывается шифром при сохранении. */
    fun remove()

    /** Общий файл снова открыт — сохранённый пароль больше не нужен. */
    fun forget()
}

/** Пароль общего файла в памяти — для тестов синхронизации. */
class MemorySharedFileSecret : SharedFileSecret {
    private var value: String? = null
    private var sealing = false

    override fun password(): String? = value
    override fun encrypt(): Boolean = sealing
    override fun set(password: String) {
        value = password
        sealing = true
    }

    override fun remove() {
        sealing = false
    }

    override fun forget() {
        if (!sealing) value = null
    }
}

/**
 * Как общий файл открывают и закрывают на устройстве — одни правила для телефона и Windows.
 *
 * - Читать: закрытый паролем файл раскрывается паролем устройства; пароля нет или он не тот — [SecretArchive.Problem] с
 *   объяснением, что делать. Открытый файл при убранном пароле — пароль больше не нужен ([SharedFileSecret.forget]).
 * - Писать: устройство с паролем закрывает файл шифром, без пароля пишет открытым. Сверки «файл тот же» идут по открытому
 *   архиву: закрытые байты каждый раз новые (случайная соль).
 */
object SharedFile {
    /** Почему закрытый файл не раскрыть: на устройстве нет пароля. */
    private fun noPassword() = SecretArchive.Problem(
        SecretArchive.Problem.Reason.PASSWORD,
        tr("Общий файл защищён паролем — введите его в настройках, в разделе «Защита»"),
    )

    /** Байты общего файла → байты открытого `Pin.zip`. */
    fun open(bytes: ByteArray, secret: SharedFileSecret): ByteArray {
        if (!SecretArchive.isEncrypted(bytes)) {
            secret.forget()
            return bytes
        }
        val password = secret.password() ?: throw noPassword()
        return try {
            SecretArchive.decrypt(bytes, password.toCharArray())
        } catch (e: SecretArchive.Problem) {
            throw SecretArchive.Problem(e.reason, SecretArchive.lockedMessage(e, hasPassword = true))
        }
    }

    /** Закрытый общий файл [file] — открытым архивом в [into]; не раскрылся — [SecretArchive.Problem] с объяснением. */
    fun decrypt(file: File, secret: SharedFileSecret, into: File) {
        val password = secret.password()?.toCharArray() ?: throw noPassword()
        try {
            SecretArchive.decrypt(file, password, into)
        } catch (e: SecretArchive.Problem) {
            throw SecretArchive.Problem(e.reason, SecretArchive.lockedMessage(e, hasPassword = true))
        }
    }

    /** Байты открытого `Pin.zip` → байты общего файла — закрытые шифром, если устройство закрывает. */
    fun seal(plain: ByteArray, secret: SharedFileSecret): ByteArray {
        val password = secret.password()
        return if (!secret.encrypt() || password == null) plain else SecretArchive.seal(plain, password.toCharArray())
    }
}
