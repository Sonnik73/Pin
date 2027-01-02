package com.sonnik.pin.engine

/** Вложение к задаче: файл хранится отдельно, в записи — только id и имя. */
data class Attachment(val id: String, val name: String) {
    /** Путь в архиве и папке синхронизации: `attachments/<id>/<имя>`. */
    val path: String get() = "attachments/$id/$name"
    val mime: String get() = Attachments.mimeOf(name)
    val isImage: Boolean get() = mime.startsWith("image/")
}

object Attachments {
    /** Не больше 10 МБ на файл — чтобы синхронизация через Pin.zip не тяжелела. */
    const val MAX_BYTES = 10 * 1024 * 1024
    /** Все вложения вместе: Pin.zip переписывается целиком при каждой синхронизации, большой архив — долго и тяжело. */
    const val MAX_TOTAL_BYTES = 50L * 1024 * 1024

    /** Сколько мегабайт — для сообщений: разделитель дроби — языка интерфейса ([Strings.locale]: по-русски «1,5», по-английски «1.5»). */
    fun megabytes(bytes: Long): String = String.format(Strings.locale(), "%.1f", bytes / 1024.0 / 1024.0)

    /** Символы, запрещённые в именах файлов Windows и Android. */
    private val ILLEGAL = Regex("""[\u0000-\u001f<>:"|?*]""")

    /** Устройство Windows (CON, PRN, AUX, NUL, COM1–COM9, LPT1–LPT9): таким именем файл там не создать — даже с расширением. */
    private val DEVICE = Regex("""CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]""", RegexOption.IGNORE_CASE)

    /**
     * Имя, совпадающее с устройством Windows, — с добавленным «_» (у файла с расширением — у основания до первой точки:
     * `NUL.txt` → `NUL_.txt`, `NUL.tar.gz` → `NUL_.tar.gz`, `con` → `con_`). Одно правило для вложений и для файлов записей и людей.
     */
    fun notDevice(base: String): String {
        val dot = base.indexOf('.')
        val stem = if (dot < 0) base else base.substring(0, dot)
        if (!DEVICE.matches(stem)) return base
        return stem + "_" + if (dot < 0) "" else base.substring(dot)
    }

    /** Строка для базы и для поля `attachments` в .md: «id/имя» через перевод строки. */
    fun format(list: List<Attachment>): String? = list.takeIf { it.isNotEmpty() }?.joinToString("\n") { "${it.id}/${it.name}" }

    fun parse(text: String?): List<Attachment> = if (text.isNullOrEmpty()) emptyList() else text.lines().mapNotNull(::parseOne)

    fun parseOne(raw: String): Attachment? {
        val s = raw.trim().trim('"')
        val slash = s.indexOf('/')
        if (slash <= 0 || slash == s.length - 1) return null
        val id = s.substring(0, slash)
        if (!id.all { it.isLetterOrDigit() || it == '-' }) return null
        return Attachment(id, safeName(s.substring(slash + 1)))
    }

    /** Путь в архиве → вложение («attachments/<id>/<имя>»); всё прочее — null. */
    fun fromPath(path: String): Attachment? {
        val p = path.replace('\\', '/').removePrefix("Pin/")
        if (!p.startsWith("attachments/")) return null
        return parseOne(p.removePrefix("attachments/"))
    }

    /**
     * Имя файла без путей и опасных символов, не длиннее 80 знаков (расширение сохраняется). Имя устройства Windows
     * и имя из одних точек и пробелов (Windows такое не создаёт) заменяются безопасным.
     */
    fun safeName(name: String): String {
        val cleaned = name.substringAfterLast('/').substringAfterLast('\\').replace(ILLEGAL, "_")
        val base = if (cleaned.all { it == '.' || it.isWhitespace() }) tr("файл") else notDevice(cleaned.trim().trimStart('.'))
        if (base.length <= 80) return base
        val ext = base.substringAfterLast('.', "").take(10)
        return RuText.cut(base, 80 - ext.length - 1).trimEnd() + if (ext.isEmpty()) "" else ".$ext"
    }

    fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "heic" -> "image/heic"
        "pdf" -> "application/pdf"
        "txt", "md" -> "text/plain"
        "doc" -> "application/msword"
        "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        "xls" -> "application/vnd.ms-excel"
        "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "zip" -> "application/zip"
        else -> "application/octet-stream"
    }

    /** Значок по типу файла. */
    fun icon(name: String): String = when {
        mimeOf(name).startsWith("image/") -> "🖼"
        mimeOf(name) == "application/pdf" -> "📄"
        mimeOf(name).startsWith("audio/") -> "🎵"
        mimeOf(name).startsWith("video/") -> "🎬"
        else -> "📎"
    }
}
