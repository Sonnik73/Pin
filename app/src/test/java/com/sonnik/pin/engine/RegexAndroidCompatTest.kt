package com.sonnik.pin.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Все регулярные выражения телефона — по правилам движка Android. Юнит-тесты и Robolectric разбирают выражения
 * движком самой Java, а Android — своим (ICU), и его синтаксис строже:
 * - `}` и `{` вне квантификатора — ошибка («Syntax error in regexp pattern»), Java читает их как обычные символы.
 *   Так 1.17 и 1.18 не открывались ни на одном телефоне: слот шаблона `\{(0|[1-9]\d*)}` в [Strings.SLOT] не разбирался
 *   при старте, а в тестах всё было зелёным.
 * - взгляд назад должен быть ограниченной длины («Look-behind pattern matches must be bounded»): `(?<=a*)` Android
 *   не принимает, Java — да.
 * - `[` внутри класса без экранирования Android читает как начало вложенного класса.
 *
 * Здесь каждое выражение, записанное в исходниках приложения литералом (`Regex("""…""")`, `Regex("…")`, `"…".toRegex()`),
 * проверяется этим разбором. Полного движка ICU для Java нет (в icu4j из Maven Central его нет), поэтому проверяются
 * известные отличия; настоящий APK на настоящей системе запускает отдельная проверка сборки (эмулятор).
 * Шаблоны в выражениях (`Regex("^(?:$it)$")`) заменяются буквой: проверяется статическая часть.
 */
class RegexAndroidCompatTest {
    @Test
    fun `каждое выражение приложения разбирается по правилам Android`() {
        val found = literals()
        val files = found.map { it.file }.distinct().size
        assertTrue("нашлось всего ${found.size} выражений в $files файлах — поиск сломался", found.size >= 60 && files >= 20)
        // Та самая ошибка 1.17–1.18 — в проверке: слот шаблона из Lang.kt среди найденных.
        assertTrue("слота шаблона нет среди найденных выражений", found.any { it.file.endsWith("engine/Lang.kt") && it.pattern.startsWith("""\{(""") })
        val bad = found.mapNotNull { lit -> androidProblems(lit.pattern).takeIf { it.isNotEmpty() }?.let { "${lit.file}:${lit.line} /${lit.pattern}/ — ${it.joinToString("; ")}" } }
        assertTrue("Android не разберёт ${bad.size} выражений из ${found.size}:\n" + bad.joinToString("\n"), bad.isEmpty())
    }

    @Test
    fun `проверка замечает то, чего Android не принимает`() {
        // Ошибка 1.17–1.18: незакрытая скобка слота.
        assertTrue(androidProblems("""\{(0|[1-9]\d*)}""").single().contains("}"))
        assertTrue(androidProblems("""\{(0|[1-9]\d*)\}""").isEmpty())
        // Квантификаторы — на месте; скобки внутри класса — обычные символы; экранированные — где угодно.
        assertTrue(androidProblems("""^(\d{1,2}):(\d{2})$""").isEmpty())
        assertTrue(androidProblems("""\d{2,}|\d{1,4}""").isEmpty())
        assertTrue(androidProblems("""[{]\}""").isEmpty())
        assertTrue(androidProblems("""(?<![\p{L}\d])@([\p{L}\d_-]+)""").isEmpty())
        assertTrue(androidProblems("""^[a-zA-Z]:[\\/].*|^\\\\.*""").isEmpty())
        assertTrue(androidProblems("""^\s*(`{3,}|~{3,})""").isEmpty())
        assertTrue(androidProblems("""(?<![\d])(\d{4})-(\d{1,2})-(\d{1,2})(?![\d])""").isEmpty())
        assertTrue(androidProblems("""(?<=\s)!{1,3}(?=\s)""").isEmpty())
        assertTrue(androidProblems("""(?<=ab|cd)""").isEmpty())
        assertTrue(androidProblems("""x{b""").isNotEmpty())
        assertTrue(androidProblems("""[a[b]]""").isNotEmpty())
        assertTrue(androidProblems("""[[:alpha:]]""").isEmpty())
        assertTrue(androidProblems("""(?<=a*)""").isNotEmpty())
        assertTrue(androidProblems("""(?<=(ab)+)""").isNotEmpty())
        assertTrue(androidProblems("""(?<=\d{2,})""").isNotEmpty())
        assertTrue(androidProblems("""\Q{[(\E""").isEmpty())
    }

    /** Чем выражение не по правилам Android (пусто — всё в порядке). */
    internal fun androidProblems(pattern: String): List<String> {
        val problems = ArrayList<String>()
        val openClasses = ArrayList<Int>()
        val openGroups = ArrayList<Int>() // индекс «(» открытой группы
        var inQuote = false // \Q…\E
        var i = 0
        while (i < pattern.length) {
            val c = pattern[i]
            if (inQuote) {
                if (pattern.startsWith("""\E""", i)) {
                    inQuote = false
                    i += 2
                } else i++
                continue
            }
            if (c == '\\') {
                if (pattern.startsWith("""\Q""", i)) {
                    inQuote = true
                    i += 2
                    continue
                }
                // Свойство Unicode «\p{L}» — скобки принадлежат ему.
                if ((pattern.getOrNull(i + 1) == 'p' || pattern.getOrNull(i + 1) == 'P') && pattern.getOrNull(i + 2) == '{') {
                    i = (pattern.indexOf('}', i + 3).takeIf { it >= 0 } ?: pattern.length) + 1
                    continue
                }
                i += 2
                continue
            }
            if (openClasses.isNotEmpty()) {
                when {
                    c == ']' -> openClasses.removeAt(openClasses.lastIndex)
                    // POSIX-класс «[:alpha:]» — как в ICU; просто «[» внутри класса Android считает вложенным классом.
                    c == '[' && !pattern.startsWith("[:", i) && !pattern.startsWith("[=", i) && !pattern.startsWith("[.", i) ->
                        problems += "«[» внутри класса без экранирования (позиция $i)"
                }
                i++
                continue
            }
            when (c) {
                '[' -> {
                    openClasses += i
                    if (pattern.getOrNull(i + 1) == '^') i++
                    if (pattern.getOrNull(i + 1) == ']') i++ // «]» сразу после «[» — обычный символ
                }
                '(' -> {
                    val lookBehind = LOOK_BEHIND.matchAt(pattern, i)?.let { it.value.length } ?: 1
                    if (lookBehind > 1) {
                        val end = groupEnd(pattern, i)
                        if (end > 0 && UNBOUNDED.containsMatchIn(pattern.substring(i + lookBehind, end))) problems += "взгляд назад неограниченной длины (позиция $i)"
                    }
                    openGroups += i
                    i += lookBehind - 1
                }
                ')' -> if (openGroups.isNotEmpty()) openGroups.removeAt(openGroups.lastIndex)
                '{' -> {
                    val length = QUANTIFIER.matchAt(pattern, i)?.value?.length
                    if (length == null) problems += "«{» вне квантификатора (позиция $i)" else i += length - 1
                }
                '}' -> problems += "«}» вне квантификатора (позиция $i)"
            }
            i++
        }
        if (openClasses.isNotEmpty()) problems += "незакрытый класс «[» (позиция ${openClasses.last()})"
        if (openGroups.isNotEmpty()) problems += "незакрытая группа «(» (позиция ${openGroups.last()})"
        return problems
    }

    private val QUANTIFIER = Regex("""\{\d+(,\d*)?\}""")
    private val LOOK_BEHIND = Regex("""\(\?<[=!]""")
    /** Звёздочка, плюс или «{n,}» вне класса символов и взгляда назад. */
    private val UNBOUNDED = Regex("""(?:^|[^\\])(?:[*+][*+?]?|\{\d+,\})""")

    /** Индекс «)», закрывающей группу, что открыта в [start]; −1 — не закрыта. */
    private fun groupEnd(pattern: String, start: Int): Int {
        var depth = 0
        var i = start
        var inClass = false
        while (i < pattern.length) {
            when (pattern[i]) {
                '\\' -> i++
                '[' -> inClass = true
                ']' -> inClass = false
                '(' -> if (!inClass) depth++
                ')' -> if (!inClass) {
                    depth--
                    if (depth == 0) return i
                }
            }
            i++
        }
        return -1
    }

    private class Literal(val file: String, val line: Int, val pattern: String)

    /** Строковый литерал в исходнике: начало, конец (не включая), содержимое, сырой ли. */
    private class Str(val start: Int, val end: Int, val text: String, val raw: Boolean)

    /** Все выражения-литералы под `app/src/main/java`. */
    private fun literals(): List<Literal> {
        val out = ArrayList<Literal>()
        File(Source.root, "app/src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            val name = file.relativeTo(Source.root).path.replace('\\', '/')
            strings(text).forEach { s ->
                val before = text.substring(maxOf(0, s.start - 40), s.start)
                val after = text.substring(s.end, minOf(text.length, s.end + 40))
                val isRegex = Regex("""(?<![\w])Regex\s*\(\s*$""").containsMatchIn(before) || Regex("""^\s*\.\s*toRegex\s*\(""").containsMatchIn(after)
                if (isRegex) out += Literal(name, line(text, s.start), template(unescape(s)))
            }
        }
        return out
    }

    /** Шаблон (`$имя`, `${выражение}`) — буквой: проверяется статическая часть выражения. */
    private fun template(pattern: String): String = pattern.replace(Regex("""\$\{[^}]*}|\$[A-Za-z_][A-Za-z0-9_]*"""), "x")

    /** Обычная строка Kotlin — как она есть: `\\`, `\"`, `\n`, `\t`, `\r`, `\$`, `\uXXXX`. */
    private fun unescape(s: Str): String {
        if (s.raw) return s.text
        val out = StringBuilder()
        var i = 0
        while (i < s.text.length) {
            val c = s.text[i]
            if (c != '\\' || i + 1 >= s.text.length) {
                out.append(c)
                i++
                continue
            }
            when (val n = s.text[i + 1]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'r' -> out.append('\r')
                'b' -> out.append('\b')
                'u' -> {
                    val hex = s.text.substring(i + 2, minOf(i + 6, s.text.length))
                    out.append(hex.toIntOrNull(16)?.let { it.toChar() } ?: n)
                    i += hex.length
                }
                else -> out.append(n)
            }
            i += 2
        }
        return out.toString()
    }

    /** Строки кода — без комментариев: `//`, `/* */`, символы `'…'` пропускаются, как их видит компилятор. */
    private fun strings(text: String): List<Str> {
        val out = ArrayList<Str>()
        var i = 0
        while (i < text.length) {
            when {
                text.startsWith("//", i) -> i = text.indexOf('\n', i + 2).let { if (it < 0) text.length else it }
                text.startsWith("/*", i) -> i = text.indexOf("*/", i + 2).let { if (it < 0) text.length else it + 2 }
                text.startsWith("\"\"\"", i) -> {
                    val end = text.indexOf("\"\"\"", i + 3).let { if (it < 0) text.length else it }
                    out += Str(i, minOf(text.length, end + 3), text.substring(i + 3, end), true)
                    i = minOf(text.length, end + 3)
                }
                text[i] == '"' -> {
                    var j = i + 1
                    while (j < text.length && text[j] != '"' && text[j] != '\n') {
                        if (text[j] == '\\') j++
                        j++
                    }
                    if (j < text.length && text[j] == '"') {
                        out += Str(i, j + 1, text.substring(i + 1, j), false)
                        i = j + 1
                    } else i = j
                }
                text[i] == '\'' -> {
                    var j = i + 1
                    while (j < text.length && text[j] != '\'' && text[j] != '\n') {
                        if (text[j] == '\\') j++
                        j++
                    }
                    i = minOf(text.length, j + 1)
                }
                else -> i++
            }
        }
        return out
    }

    private fun line(text: String, at: Int): Int = text.substring(0, at).count { it == '\n' } + 1
}
