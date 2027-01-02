package com.sonnik.pin.engine

/** Подсказки тегов при вводе «дом, раб…»: дополняется последний, ещё не дописанный тег. */
object Tags {
    /** Теги для хранения: без «#», в нижнем регистре, без повторов, через запятую. */
    fun normalize(tags: List<String>): String =
        tags.map { it.trim().removePrefix("#").trim().lowercase() }.filter { it.isNotEmpty() }.distinct().joinToString(",")

    /** Метки из строки поля — как их разбирал редактор: через запятую, пробел или точку с запятой, «#» необязателен. */
    fun parse(text: String): List<String> = text.split(',', ' ', ';').map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }

    fun ranked(tags: Iterable<String>): List<String> = tags.map { it.trim().removePrefix("#").lowercase() }
        .filter { it.isNotBlank() }.groupingBy { it }.eachCount().entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }

    fun selected(value: String) = parse(value).map { it.lowercase() }.distinct()

    fun toggle(value: String, tag: String): String {
        val tags = selected(value)
        val name = tag.trim().removePrefix("#").lowercase()
        return (if (name in tags) tags - name else tags + name).joinToString(", ")
    }

    private val hashAtEnd = Regex("""(?:^|\s)#([\p{L}\d_-]*)$""")
    private val hashWord = Regex("""[\p{L}\d_-]+""")

    /** Подсказываем только последнее #слово. Уже записанные теги не дублируем. */
    fun hasQuickPrefix(text: String) = '#' in text && hashAtEnd.containsMatchIn(text)

    fun quickSuggestions(ranked: List<String>, text: String): List<String> {
        val prefix = hashAtEnd.find(text)?.groupValues?.get(1)?.lowercase() ?: return emptyList()
        val used = text.substringBeforeLast('#').split(Regex("""\s+"""))
            .filter { it.startsWith('#') }.map { it.drop(1).lowercase() }.toSet()
        return ranked.asSequence().filter { it !in used && it.startsWith(prefix) && hashWord.matches(it) }.take(6).toList()
    }

    fun completeQuick(text: String, tag: String) = text.substringBeforeLast('#') + "#$tag "

    private fun tokens(input: String) = input.split(',', ' ', ';').map { it.trim().removePrefix("#").lowercase() }

    /** Подходящие теги для последнего слова: сначала начинающиеся с него, потом содержащие; уже введённые — нет. */
    fun suggest(all: Collection<String>, input: String, limit: Int = 6): List<String> {
        val parts = tokens(input)
        val current = parts.last()
        val entered = parts.dropLast(1).toSet()
        val candidates = all.map { it.lowercase() }.distinct().filter { it !in entered && it != current }
        if (current.isEmpty()) return emptyList()
        val starts = candidates.filter { it.startsWith(current) }.sorted()
        val contains = candidates.filter { !it.startsWith(current) && it.contains(current) }.sorted()
        return (starts + contains).take(limit)
    }

    /** Подставить [tag] вместо недописанного последнего слова и оставить место для следующего: «дом, работа, ». */
    fun apply(input: String, tag: String): String {
        val head = input.take(input.indexOfLast { it == ',' || it == ' ' || it == ';' } + 1).trimEnd(',', ' ', ';')
        return (if (head.isEmpty()) "" else "$head, ") + tag + ", "
    }
}
