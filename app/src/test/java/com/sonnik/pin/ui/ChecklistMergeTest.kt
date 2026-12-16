package com.sonnik.pin.ui

import com.sonnik.pin.engine.Markdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** Чистые правила модели окна: слияние галочек, текст ошибки загрузки, паузы до границы дня, годы календаря. */
class ChecklistMergeTest {
    private val base = "- [ ] Молоко\nТекст\n  - [x] Хлеб"

    @Test
    fun `переключённая галочка — номер строки и новое состояние`() {
        assertEquals(mapOf(0 to true), checkboxChanges(base, Markdown.toggleTask(base, 0)))
        assertEquals(mapOf(2 to false), checkboxChanges(base, Markdown.toggleTask(base, 2)))
        assertEquals(mapOf(0 to true, 2 to false), checkboxChanges(base, Markdown.toggleTask(Markdown.toggleTask(base, 0), 2)))
    }

    @Test
    fun `не только галочка — правку пишут целиком`() {
        assertNull(checkboxChanges(base, base.replace("Текст", "Другой")))
        assertNull(checkboxChanges(base, base + "\n- [ ] Ещё"))
        // Строка перестала быть чекбоксом или сменила маркер.
        assertNull(checkboxChanges(base, "- [ ] Молоко\nТекст\n  - Хлеб"))
        assertNull(checkboxChanges(base, "- [ ] Молоко\nТекст\n  - * [x] Хлеб"))
        // То же тело — менять нечего.
        assertEquals(emptyMap<Int, Boolean>(), checkboxChanges(base, base))
    }

    @Test
    fun `галочки применяются к свежему телу, прочее в нём не трогается`() {
        // Первый тап уже дошёл до базы (Молоко отмечено) — второй считается от старого снимка (Хлеб снят).
        val first = Markdown.toggleTask(base, 0)
        val second = applyCheckboxChanges(first, checkboxChanges(base, Markdown.toggleTask(base, 2))!!)
        assertEquals("- [x] Молоко\nТекст\n  - [ ] Хлеб", second)

        // Пока тапали, строку отредактировали в другом месте: она больше не чекбокс — её не трогаем.
        val edited = "- [x] Молоко\nТекст\n  - Хлеб"
        assertEquals(edited, applyCheckboxChanges(edited, mapOf(2 to false)))

        // Ставим галочку там, где её нет, — по строке, а не по старому тексту.
        val reworded = "- [ ] Молоко\nТекст\n  - [x] Батон"
        assertEquals("- [x] Молоко\nТекст\n  - [x] Батон", applyCheckboxChanges(reworded, mapOf(0 to true)))
    }

    @Test
    fun `момент отметки уходит с галочкой и не мешает узнать ту же строку`() {
        val marked = "- [x] Молоко ✅ 2026-12-16T06:30:00Z\nТекст\n  - [x] Хлеб"
        // Сняли галочку у строки с моментом: строка та же, менялось только состояние галочки.
        assertEquals(mapOf(0 to false), checkboxChanges(marked, Markdown.toggleTask(marked, 0)))
        // Текст строки изменился — правку пишут целиком; момент тут ни при чём.
        assertNull(checkboxChanges(marked, "- [x] Батон ✅ 2026-12-16T06:30:00Z\nТекст\n  - [x] Хлеб"))
        assertNull(checkboxChanges(marked, "- [x] Батон\nТекст\n  - [x] Хлеб"))
        // Снятие применяется к свежему телу: момент уходит вместе с галочкой.
        assertEquals("- [ ] Молоко\nТекст\n  - [x] Хлеб", applyCheckboxChanges(marked, mapOf(0 to false)))
        // В базе строка уже без галочки — её не трогают.
        assertEquals("- [ ] Молоко\nТекст\n  - [x] Хлеб", applyCheckboxChanges("- [ ] Молоко\nТекст\n  - [x] Хлеб", mapOf(0 to false)))
    }

    @Test
    fun `причина неудачи загрузки — словами`() {
        assertEquals("файл не скачался целиком", downloadProblem(null))
        assertEquals("нет связи с интернетом", downloadProblem(java.net.UnknownHostException("Unable to resolve host api.github.com")))
        assertEquals("GitHub не отвечает", downloadProblem(java.net.SocketTimeoutException("timeout")))
        assertEquals("связь прервалась", downloadProblem(java.io.IOException("Unexpected end of stream")))
        assertEquals("файл обновления не найден на GitHub", downloadProblem(java.io.FileNotFoundException("x")))
        // Ядро объяснило само — показываем его слова.
        assertEquals("в выпуске нет APK", downloadProblem(IllegalStateException("в выпуске нет APK")))
        assertEquals("не получилось сохранить файл", downloadProblem(RuntimeException()))
    }

    @Test
    fun `пересчёт на границе дня — только от будущего времени`() {
        val now = 1_000_000L
        // Граница впереди — до неё и секунда запаса.
        assertEquals(3_601_000L, boundaryDelayMs(now + 3_600_000L, now))
        // Граница уже прошла (перевод часов): не меньше минуты, а не две секунды по кругу.
        assertEquals(61_000L, boundaryDelayMs(now, now))
        assertEquals(61_000L, boundaryDelayMs(now - 5_000L, now))
        assertTrue(boundaryDelayMs(now - 1L, now) > 60_000L)
    }

    @Test
    fun `календарь выбора даты вмещает год задачи`() {
        val y2026 = LocalDate.of(2026, 12, 14).toEpochDay()
        assertEquals(1900..2100, pickerYearRange(y2026))
        // «через 999 месяцев» — 2110 год; с синхронизации может прийти и более ранняя дата.
        assertEquals(1900..2110, pickerYearRange(LocalDate.of(2110, 1, 1).toEpochDay()))
        assertEquals(1850..2100, pickerYearRange(LocalDate.of(1850, 1, 1).toEpochDay()))
    }

    @Test
    fun `поиск и архив держат состояние под разными ключами`() {
        assertEquals("search", searchKey(com.sonnik.pin.engine.SearchState.ALL))
        assertEquals("archive", searchKey(com.sonnik.pin.engine.SearchState.DONE))
    }
}
