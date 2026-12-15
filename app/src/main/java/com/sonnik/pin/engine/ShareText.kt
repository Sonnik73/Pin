package com.sonnik.pin.engine

/** Текст, присланный через «Поделиться»: что поставить в строку быстрого добавления и что — в описание. */
data class SharedTask(val line: String, val body: String)

object ShareText {
    // Схема — без учёта регистра: «HTTPS://» письма тоже ссылка.
    private val URL = Regex("""https?://[^\s<>"]+""", RegexOption.IGNORE_CASE)

    /**
     * Заголовок — тема письма/страницы, иначе первая строка текста без ссылок (до 120 знаков);
     * ссылки и остальной текст — в описание. Одна ссылка без текста — «Посмотреть: сайт».
     */
    fun parse(subject: String?, text: String?): SharedTask {
        val raw = text?.trim().orEmpty()
        val urls = URL.findAll(raw).map { it.value.trimEnd('.', ',', ')', '»') }.distinct().toList()
        val withoutUrls = URL.replace(raw, "").lines().map { it.trim() }.filter { it.isNotEmpty() }
        val title = subject?.trim()?.takeIf { it.isNotEmpty() }
            ?: withoutUrls.firstOrNull()
            ?: urls.firstOrNull()?.let { tr("Посмотреть: {0}", host(it)) }
            ?: ""
        // Тема письма часто повторена первой строкой текста — в описании она не нужна.
        val lines = when {
            subject.isNullOrBlank() || withoutUrls.firstOrNull()?.equals(title, ignoreCase = true) == true -> withoutUrls.drop(1)
            else -> withoutUrls
        }
        val body = (lines + urls).joinToString("\n")
        return SharedTask(RuText.cut(title, 120).trim(), body)
    }

    fun host(url: String): String = url.substringAfter("://").substringBefore('/').removePrefix("www.")
}
