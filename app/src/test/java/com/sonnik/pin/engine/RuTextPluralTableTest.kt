package com.sonnik.pin.engine

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `RuText.plural(n, "день", "дня", "дней")` по-английски берёт форму из таблицы в ядре: вызовы в исходниках не меняются.
 * Таблица проверяется по исходникам: каждая тройка, написанная в вызове `RuText.plural(…)`, должна иметь английские формы.
 */
class RuTextPluralTableTest {
    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `по-английски 1 — единственное число, всё остальное — множественное`() {
        Strings.setLang(Lang.EN)
        assertEquals("day", RuText.plural(1, "день", "дня", "дней"))
        for (n in listOf(0L, 2L, 5L, 11L, 14L, 21L, 22L, 25L, 100L, 101L)) {
            assertEquals("n=$n", "days", RuText.plural(n, "день", "дня", "дней"))
        }
        assertEquals("task", RuText.plural(1, "задача", "задачи", "задач"))
        assertEquals("tasks", RuText.plural(3, "задача", "задачи", "задач"))
        assertEquals("entry", RuText.plural(1, "запись", "записи", "записей"))
        assertEquals("entries", RuText.plural(5, "запись", "записи", "записей"))
        assertEquals("year", RuText.plural(1, "год", "года", "лет"))
        assertEquals("years", RuText.plural(2, "год", "года", "лет"))
        assertEquals("important", RuText.plural(1, "важная", "важные", "важных"))
        assertEquals("important", RuText.plural(3, "важная", "важные", "важных"))
        assertEquals("overdue", RuText.plural(2, "перенесена", "перенесены", "перенесено"))
        // 21 по-английски — множественное (по-русски — «раз»).
        assertEquals("times", RuText.plural(21, "раз", "раза", "раз"))
        assertEquals("times", RuText.plural(22, "раз", "раза", "раз"))
        // Целые фразы ядра — уже с английскими формами.
        assertEquals("17 days", Moments.days(17))
        assertEquals("1 year 1 month 3 days", Moments.span(java.time.LocalDate.of(2026, 11, 10).toEpochDay(), java.time.LocalDate.of(2027, 12, 13).toEpochDay()))
        assertEquals("4 entries", Moments.summary(List(4) { Moments.Item(java.time.LocalDate.of(2026, 1, it + 1).toEpochDay()) }, 0).text)
    }

    @Test
    fun `по-русски склонение прежнее`() {
        assertEquals("день", RuText.plural(1, "день", "дня", "дней"))
        assertEquals("дня", RuText.plural(2, "день", "дня", "дней"))
        assertEquals("дней", RuText.plural(5, "день", "дня", "дней"))
        assertEquals("дней", RuText.plural(11, "день", "дня", "дней"))
        assertEquals("день", RuText.plural(21, "день", "дня", "дней"))
    }

    @Test
    fun `каждая тройка из вызовов RuText plural в исходниках есть в таблице английских форм`() {
        val calls = pluralCalls()
        assertTrue("вызовы в исходниках не найдены: ${calls.size}", calls.size >= 33)
        val missing = calls.filter { (_, _, triple) -> RuText.englishForms(triple[0], triple[1], triple[2]) == null }
        assertTrue(
            "троек нет в таблице RuText.ENGLISH_FORMS:\n" + missing.joinToString("\n") { (file, line, triple) -> "$file:${line + 1}: ${triple.joinToString("|")}" },
            missing.isEmpty(),
        )
    }

    /** Все вызовы `RuText.plural(…)` и `plural(…)` в самом RuText с тремя литеральными формами: файл, строка, тройка. */
    private fun pluralCalls(): List<Triple<String, Int, List<String>>> {
        // С точкой — только RuText; «Xxx.plural(…)» другого объекта не считается.
        val call = Regex("""(?<![\w.])(?:RuText\s*\.\s*)?plural\s*\(""")
        val out = ArrayList<Triple<String, Int, List<String>>>()
        for (dir in listOf("app/src/main/java", "desktop/src/main/kotlin")) {
            File(Source.root, dir).walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { file ->
                val text = file.readText(Charsets.UTF_8)
                for (m in call.findAll(text)) {
                    val args = arguments(text, m.range.last + 1) ?: continue
                    val literals = KotlinLiterals.scan(args)
                    if (literals.size == 3 && literals.none { it.template }) {
                        val line = text.substring(0, m.range.first).count { it == '\n' }
                        out += Triple(file.relativeTo(Source.root).invariantSeparatorsPath, line, literals.map { it.value })
                    }
                }
            }
        }
        return out
    }

    /** Текст внутри скобок от открывающей [open] до парной закрывающей; строки и комментарии пропускаются целиком. */
    private fun arguments(text: String, open: Int): String? {
        var i = open + 1
        var depth = 1
        while (i < text.length) {
            val c = text[i]
            when {
                text.startsWith("\"\"\"", i) -> i = (text.indexOf("\"\"\"", i + 3).takeIf { it >= 0 } ?: return null) + 2
                c == '"' -> {
                    // Открывающая кавычка пропускается вместе со строкой — закрывающая не должна читаться как новая открывающая.
                    i++
                    while (i < text.length && text[i] != '"') i += if (text[i] == '\\') 2 else 1
                    i++
                }
                c == '\'' && i + 2 < text.length && text[i + 2] == '\'' -> i += 3
                c == '/' && text.startsWith("//", i) -> i = text.indexOf('\n', i).takeIf { it >= 0 } ?: return null
                c == '/' && text.startsWith("/*", i) -> i = (text.indexOf("*/", i + 2).takeIf { it >= 0 } ?: return null) + 1
                c == '(' -> { depth++; i++ }
                c == ')' -> {
                    depth--
                    if (depth == 0) return text.substring(open + 1, i)
                    i++
                }
                else -> i++
            }
        }
        return null
    }
}
