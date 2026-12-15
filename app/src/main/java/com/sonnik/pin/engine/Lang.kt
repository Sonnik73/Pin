package com.sonnik.pin.engine

import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Язык интерфейса. Русский — основной: строки в коде написаны по-русски и видны как есть; английский — словарь
 * ([Strings.english]). SYSTEM — как в системе.
 */
enum class Lang {
    SYSTEM, RU, EN;

    /** Название в настройках — на текущем языке интерфейса: геттер, а не поле, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            SYSTEM -> tr("Как в системе")
            RU -> tr("Русский")
            EN -> "English"
        }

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

    /**
     * Строка на заданном языке [lang] — каким бы ни был текущий. Нужно словарям распознавания русского текста (импорт,
     * быстрое добавление): при английском интерфейсе русские слова «завтра» и «марта» должны оставаться русскими.
     */
    fun tr(ru: String, lang: Lang, vararg args: Any?): String {
        val text = if (lang == Lang.EN) english[ru] ?: ru else ru
        return if (args.isEmpty()) text else format(text, *args)
    }

    /**
     * Слоты подстановки в шаблоне: `{0}`, `{1}`… Без ведущих нулей — «{01}» и прежде оставался как написан.
     * Закрывающая скобка экранирована: Android разбирает регулярные выражения своим движком (ICU), а он считает
     * голое «}» ошибкой синтаксиса — с ним приложение падало при запуске на всех телефонах (1.17–1.18).
     * Все выражения приложения на этом движке проверяет `RegexAndroidCompatTest`.
     */
    private val SLOT = Regex("""\{(0|[1-9]\d*)\}""")

    /**
     * Подставить аргументы в шаблон одним проходом: `{0}` — первый аргумент, `{1}` — второй; `null` — пустая строка;
     * слот, у которого аргумента нет (`{5}` при двух), остаётся как написан.
     *
     * Одним проходом — а не заменой по очереди — потому что при последовательной замене текст раннего аргумента, в котором
     * встречается «{1}», подставлялся бы поздним аргументом: имя файла `a{1}.txt` превращалось в чужой текст. Здесь
     * каждый слот ищется в самом шаблоне, а не в уже подставленном.
     */
    fun format(template: String, vararg args: Any?): String = SLOT.replace(template) { m ->
        val i = m.groupValues[1].toInt()
        if (i < args.size) args[i]?.toString() ?: "" else m.value
    }

    /**
     * Язык чисел и дат в текстах — язык интерфейса, а не системы: по-английски английская локаль, по-русски русская
     * (разделитель дроби, имена месяцев), каким бы ни было устройство. Иначе русский интерфейс на нерусской системе
     * форматировал бы даты по-английски.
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
