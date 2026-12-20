package com.sonnik.pin.engine

import java.net.URLEncoder

internal const val PIN_REPOSITORY = "https://github.com/Sonnik73/Pin"
internal const val TELEGRAM_CHANNEL = "https://t.me/PinPlannerApp"
internal const val TELEGRAM_GROUP = "https://t.me/PinPlannerChat"
internal const val SUPPORT_EMAIL = "pin.support.app@gmail.com"

internal enum class FeedbackKind {
    BUG, IDEA, MESSAGE;

    val title: String get() = when (this) {
        BUG -> tr("Сообщить об ошибке")
        IDEA -> tr("Предложить улучшение")
        MESSAGE -> tr("Написать разработчику")
    }

    val prompt: String get() = when (this) {
        BUG -> tr("Что произошло?")
        IDEA -> tr("Что хотелось бы улучшить?")
        MESSAGE -> tr("Текст письма")
    }
}

// Только сведения, показанные в форме. Нет доступа к записям, путям файлов и данным аккаунта.
internal data class FeedbackInfo(
    val version: String, val platform: String, val palette: String,
    val dark: Boolean, val soft: Boolean, val scale: Int,
) {
    fun preview(): String = listOf(
        "Pin $version", platform,
        tr("Цветовая тема") + " — " + palette + ", " + if (dark) tr("Тёмная") else tr("Светлая"),
        tr("Стиль") + " — " + if (soft) tr("Мягкий объём") else tr("Классический"),
        tr("Масштаб интерфейса") + " — $scale%",
    ).joinToString("\n")
}

internal data class FeedbackDraft(
    val kind: FeedbackKind, val text: String, val steps: String = "", val details: String? = null,
) {
    val body: String get() = buildList {
        add(text.trim())
        if (kind == FeedbackKind.BUG && steps.isNotBlank()) add(tr("Как повторить ошибку?") + "\n" + steps.trim())
        if (details != null) add(details)
    }.joinToString("\n\n")

    // Длинные ссылки почтовые клиенты Windows могут обрезать. В таком случае
    // предлагаем скопировать весь текст и открыть адрес без тела сообщения.
    fun link(github: Boolean, includeBody: Boolean = true): String? {
        if (text.isBlank() || (github && kind == FeedbackKind.MESSAGE)) return null
        val base = if (github) "$PIN_REPOSITORY/issues/new?title=" else "mailto:$SUPPORT_EMAIL?subject="
        val title = encode("Pin — " + kind.title)
        if (!includeBody) return base + title
        val content = if (github) body else body.replace("\r\n", "\n").replace("\n", "\r\n")
        return (base + title + "&body=" + encode(content)).takeIf { it.length <= 1900 }
    }

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
