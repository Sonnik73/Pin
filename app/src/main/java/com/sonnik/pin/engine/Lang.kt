package com.sonnik.pin.engine

import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Язык интерфейса. Русский — основной: строки в коде написаны по-русски и видны как есть; английский — словарь
 * ([Strings.english]). SYSTEM — как в системе.
 */
enum class Lang(val title: String) {
    SYSTEM("Как в системе"), RU("Русский"), EN("English");

    /** Конкретный язык для этого выбора: при SYSTEM — по языку системы ([systemLanguage], `Locale.getDefault().language`). */
    fun resolve(systemLanguage: String = Locale.getDefault().language): Lang = when (this) {
        SYSTEM -> if (systemLanguage.equals("ru", ignoreCase = true)) RU else EN
        RU -> RU
        EN -> EN
    }

    companion object {
        /** Язык по сохранённому имени ([name]); незнакомое или null — как в системе. */
        fun parse(name: String?): Lang = entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

/**
 * Тексты интерфейса на двух языках. По-русски строка в коде — она сама ([tr] возвращает её без изменений), по-английски —
 * из словаря; чего в словаре нет, остаётся по-русски (а [missing] показывает тест).
 *
 * `tr` — обычная функция: её зовут и из интерфейса, и из уведомлений, виджетов, правил правок. Смена языка — [setLang] —
 * известит слушателей ([listen]): окно перерисовывает содержимое целиком.
 */
object Strings {
    /** Язык, которым пишутся строки сейчас: RU или EN, уже выбранный (не SYSTEM). По умолчанию русский — в том числе в тестах. */
    @Volatile var lang: Lang = Lang.RU
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** Сменить язык; SYSTEM превращается в язык системы. Слушателей извещает только при смене. */
    fun setLang(value: Lang) {
        val next = value.resolve()
        if (next == lang) return
        lang = next
        listeners.toList().forEach { it() }
    }

    /** Подписаться на смену языка; возвращает отписку. */
    fun listen(listener: () -> Unit): () -> Unit {
        listeners += listener
        return { listeners -= listener }
    }

    /** Чего не нашлось в словаре — по-английски показано по-русски. Проверяет `LocalizationTest`; в программе не читается. */
    internal val missing: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

    /** Строка на текущем языке: по-русски — сама строка, по-английски — перевод (если есть). */
    fun tr(ru: String): String {
        if (lang != Lang.EN) return ru
        val en = english[ru]
        if (en == null && ru.isNotEmpty() && missing.size < 20_000) missing += ru
        return en ?: ru
    }

    /** Шаблон с подстановками «{0}», «{1}» на текущем языке: `tr("Задач: {0}", n)`. */
    fun tr(ru: String, vararg args: Any?): String = format(tr(ru), *args)

    /** Подставить аргументы в шаблон: `{0}` — первый, `{1}` — второй; null — пустая строка. */
    fun format(template: String, vararg args: Any?): String {
        var out = template
        args.forEachIndexed { i, arg -> out = out.replace("{$i}", arg?.toString() ?: "") }
        return out
    }

    /**
     * Язык чисел и дат в текстах — язык интерфейса, а не системы: по-английски английская локаль, по-русски русская
     * (разделитель дроби, имена месяцев). Русский интерфейс на системе с другим языком остаётся русским и в числах.
     */
    fun locale(): Locale = if (lang == Lang.EN) Locale.ENGLISH else Locale.forLanguageTag("ru")

    /** Словарь «русская строка → английская» — все части сразу ([enParts]). */
    val english: Map<String, String> by lazy {
        HashMap<String, String>().also { map -> enParts.forEach { map.putAll(it()) } }
    }
}

/** Текст на текущем языке: по-русски — сама строка, по-английски — перевод. `tr("Сохранить")`. */
fun tr(ru: String): String = Strings.tr(ru)

/** Шаблон на текущем языке с подстановками `{0}`, `{1}`: `tr("Задач: {0}", n)`. */
fun tr(ru: String, vararg args: Any?): String = Strings.tr(ru, *args)
