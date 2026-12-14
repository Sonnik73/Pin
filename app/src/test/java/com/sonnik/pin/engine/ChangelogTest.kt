package com.sonnik.pin.engine

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangelogTest {
    @Test
    fun `разбор разделов и пунктов`() {
        val text = "# Изменения\n\n## 0.2\n\n- Первое\n- Второе,\n  продолжение\n\n## 0.1\n\n- Начало\n"
        assertEquals(
            listOf(ChangelogEntry("0.2", listOf("Первое", "Второе, продолжение")), ChangelogEntry("0.1", listOf("Начало"))),
            Changelog.parse(text),
        )
    }

    @Test
    fun `вложенные пункты остаются под своим пунктом`() {
        val text = "## v1.10\n\n- Быстрее на большой базе:\n  - поиск отвечает на каждую букву;\n  - синхронизация мгновенная.\n- Другое\n* Третье\n"
        assertEquals(
            listOf(ChangelogEntry("1.10", listOf("Быстрее на большой базе:\n    - поиск отвечает на каждую букву;\n    - синхронизация мгновенная.", "Другое", "Третье"))),
            Changelog.parse(text),
        )
        // В настоящем журнале у раздела 0.85 подпункты «быстрее на большой базе» — два пункта, а не шесть.
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "gradle.properties").exists() && File(it, "changelog").exists() }
        val old = Changelog.parse(File(root, "changelog/changelog_ru.md").readText()).first { it.version == "0.85" }
        val parent = old.items.first { it.startsWith("Быстрее на большой базе") }
        assertEquals(4, parent.lines().count { it.trimStart().startsWith("- ") })
        assertTrue(old.items.none { it.startsWith("поиск отвечает на каждую букву") })
    }

    @Test
    fun `длинный пункт собирается по строкам, а не пересборкой строки`() {
        // 50 000 строк продолжения: дописывать к готовой строке — каждый раз переписывать её целиком, время росло квадратично.
        val lines = (1..50_000).map { "строка $it" }
        val item = Changelog.parse("## 1.0\n- Начало\n" + lines.joinToString("\n") + "\n  - вложенный\n").single().items.single()
        assertEquals("Начало " + lines.joinToString(" ") + "\n    - вложенный", item)
    }

    @Test
    fun `настоящий журнал начинается с текущей версии`() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "gradle.properties").exists() && File(it, "changelog").exists() }
        val version = File(root, "gradle.properties").readLines().first { it.startsWith("appVersion=") }.substringAfter('=')
        for (name in listOf("changelog_ru.md", "changelog_en.md")) {
            val entries = Changelog.parse(File(root, "changelog/$name").readText())
            assertEquals("$name: первая версия", version, entries.first().version)
            assertTrue(entries.all { it.items.isNotEmpty() })
        }
    }
}
