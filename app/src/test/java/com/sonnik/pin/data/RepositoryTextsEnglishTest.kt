package com.sonnik.pin.data

import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Английский интерфейс: отчёт импорта из .md-файлов. После каждого теста язык возвращается прежний. Только телефон. */
class RepositoryTextsEnglishTest {
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    @Test
    fun `отчёт импорта — по-английски`() {
        assertEquals("New entries: 3, updated: 1, unchanged: 2", PinRepository.ImportReport(3, 1, 2, 0, emptyList()).describe())
        val full = PinRepository.ImportReport(3, 1, 2, 4, listOf("a.md", "b.md", "c.md", "d.md", "e.md")).describe()
        assertEquals("New entries: 3, updated: 1, unchanged: 2, journal events: 4. Files skipped: 5 (a.md, b.md, c.md)", full)
        com.sonnik.pin.engine.assertEnglish(full)
    }

    @Test
    fun `отчёт импорта — по-русски прежний`() {
        Strings.setLang(Lang.RU)
        assertEquals("Новых записей: 3, обновлено: 1, без изменений: 2", PinRepository.ImportReport(3, 1, 2, 0, emptyList()).describe())
        assertEquals(
            "Новых записей: 3, обновлено: 1, без изменений: 2, событий журнала: 4. Пропущено файлов: 5 (a.md, b.md, c.md)",
            PinRepository.ImportReport(3, 1, 2, 4, listOf("a.md", "b.md", "c.md", "d.md", "e.md")).describe(),
        )
    }
}
