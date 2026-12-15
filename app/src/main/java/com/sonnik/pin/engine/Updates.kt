package com.sonnik.pin.engine

/** Выпуск на GitHub: версия, ссылки и что нового. */
data class ReleaseInfo(
    val version: String,
    val pageUrl: String,
    val apkUrl: String?,
    val notes: String,
    /** День публикации (эпохальный, по часовому поясу телефона). */
    val publishedDay: Long? = null,
    /** Размер APK, байт. */
    val apkBytes: Long? = null,
    /** Сумма APK (SHA-256, hex) из выпуска GitHub; null — GitHub её не назвал. */
    val apkSha256: String? = null,
)

/** Проверка обновлений — чистая часть: сравнение версий и когда пора проверять снова. */
object Updates {
    /** Адрес последнего выпуска (публичный репозиторий, без ключей и входа). */
    const val LATEST_URL = "https://api.github.com/repos/Sonnik73/Pin/releases/latest"

    /** Не чаще раза в 6 часов — при каждом входе в приложение не дёргаем GitHub. */
    const val INTERVAL_MS = 6 * 60 * 60 * 1000L

    /**
     * «v0.35» → [0, 35]; «1.2.3-beta» → [1, 2, 3]. Непонятное — пустой список. Компонент, не влезающий в Int
     * («Pin-99999999999.msi» в общей папке), — тоже «непонятное», а не исключение в цикле проверки обновлений.
     */
    fun parts(version: String): List<Int> {
        val digits = version.trim().removePrefix("v").removePrefix("V").substringBefore('-').split('.').map { it.takeWhile(Char::isDigit) }
        val numbers = digits.map { it.toIntOrNull() ?: return emptyList() }
        return numbers.takeIf { it.isNotEmpty() && digits.all { it.isNotEmpty() } }.orEmpty()
    }

    /** Новее ли [candidate], чем [current]. «0.10» новее «0.9»: сравниваем числа, а не строки. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = parts(candidate)
        val b = parts(current)
        if (a.isEmpty() || b.isEmpty()) return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** «4,2 МБ», «850 КБ»; по-английски — «4.2 MB», «850 KB». Разделитель дроби — локаль интерфейса ([Strings.locale]). */
    fun size(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> "%.1f".format(Strings.locale(), bytes / 1024.0 / 1024.0) + " " + tr("МБ")
        else -> "${(bytes + 1023) / 1024} ${tr("КБ")}"
    }

    fun isDue(lastCheck: Long, now: Long): Boolean = now - lastCheck >= INTERVAL_MS || now < lastCheck

    /** Показать ли предложение: новее текущей и не та, что пользователь попросил пропустить. */
    fun shouldOffer(release: ReleaseInfo?, current: String, skipped: String?): Boolean =
        release != null && isNewer(release.version, current) && parts(release.version) != skipped?.let(::parts)

    /** Текст выпуска без первого заголовка «## 0.35» — он и так в заголовке окна. */
    fun cleanNotes(body: String): String =
        body.lines().dropWhile { it.isBlank() || it.trimStart().startsWith("#") }.joinToString("\n").trim()

    /** Имя скачанного файла обновления: «v0.85» → «Pin-0.85.apk». Посторонние символы из тега выкидываются. */
    fun apkName(version: String): String {
        val digits = version.trim().removePrefix("v").removePrefix("V").filter { it.isDigit() || it == '.' }.trim('.')
        return "Pin-${digits.ifEmpty { "update" }}.apk"
    }
}
