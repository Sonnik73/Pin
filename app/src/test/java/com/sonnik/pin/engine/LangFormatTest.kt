package com.sonnik.pin.engine

import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** [Strings]: подстановки одним проходом, локаль языка интерфейса, названия языков, строка на заданном языке. */
class LangFormatTest {
    @After
    fun russian() {
        Strings.setLang(Lang.RU)
    }

    @Test
    fun `текст аргумента не подставляется повторно — имя файла a{1} txt не подменяется`() {
        // При замене по очереди «{1}» внутри первого аргумента подставился бы второй аргумент.
        assertEquals("a{1}.txt и b.txt", Strings.format("{0} и {1}", "a{1}.txt", "b.txt"))
        assertEquals("{1}", Strings.format("{0}", "{1}"))
        assertEquals("x 1", Strings.format("{0} {1}", "x", 1))
        assertEquals("a 1 b  c 1", Strings.format("a {0} b {1} c {0}", 1, null))
        // Слот без аргумента остаётся как написан; null — пустая строка; «{01}» — не слот.
        assertEquals("x {2} y", Strings.format("x {2} y", 1, 2))
        assertEquals("", Strings.format("{0}", null))
        assertEquals("{01}", Strings.format("{01}", "a", "b"))
        assertEquals("без подстановок", Strings.format("без подстановок"))
    }

    @Test
    fun `в tr те же правила`() {
        Strings.setLang(Lang.EN)
        // «Ошибка: {0}» → «Error: {0}»: «{1}» внутри аргумента — текст, а не слот.
        assertEquals("Error: a{1}.txt", tr("Ошибка: {0}", "a{1}.txt"))
        assertEquals("Error: a{1}.txt и b.txt", tr("Ошибка: {0}", "a{1}.txt и b.txt"))
        assertEquals("Error: ", tr("Ошибка: {0}", null))
    }

    @Test
    fun `локаль — языка интерфейса, каким бы ни было устройство`() {
        val was = Locale.getDefault()
        try {
            // Русский интерфейс на английской системе: прежде даты и дроби форматировались по-английски.
            Locale.setDefault(Locale.ENGLISH)
            assertEquals(Locale.forLanguageTag("ru"), Strings.locale())
            assertEquals("1,5", Attachments.megabytes(1_572_865L))
            assertEquals("1 ноября", java.time.format.DateTimeFormatter.ofPattern("d MMMM", Strings.locale()).format(java.time.LocalDate.of(2026, 11, 1)))
            // Английский интерфейс на русской системе — точка и английские имена.
            Strings.setLang(Lang.EN)
            assertEquals(Locale.ENGLISH, Strings.locale())
            Locale.setDefault(Locale.forLanguageTag("ru"))
            assertEquals("1.5", Attachments.megabytes(1_572_865L))
            assertEquals("November 1", java.time.format.DateTimeFormatter.ofPattern("MMMM d", Strings.locale()).format(java.time.LocalDate.of(2026, 11, 1)))
        } finally {
            Locale.setDefault(was)
        }
    }

    @Test
    fun `названия языков — на языке интерфейса`() {
        assertEquals(listOf("Как в системе", "Русский", "English"), Lang.entries.map { it.title })
        Strings.setLang(Lang.EN)
        assertEquals(listOf("System", "Russian", "English"), Lang.entries.map { it.title })
    }

    @Test
    fun `строка на заданном языке не зависит от текущего`() {
        Strings.setLang(Lang.EN)
        assertEquals("Save", tr("Сохранить"))
        assertEquals("Сохранить", Strings.tr("Сохранить", Lang.RU))
        assertEquals("Save", Strings.tr("Сохранить", Lang.EN))
        assertEquals("Error: x", Strings.tr("Ошибка: {0}", Lang.EN, "x"))
        assertEquals("Ошибка: x", Strings.tr("Ошибка: {0}", Lang.RU, "x"))
        assertEquals("Wrong password for the shared file", Strings.tr("Неверный пароль к общему файлу", Lang.EN))
    }
}
