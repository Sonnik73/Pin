package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.TaskComment
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Что печатать для задачи — один тест на телефон и Windows (desktop берёт этот файл как есть).
class PrintoutTest {
    /** Понедельник, 7 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 7).toEpochDay()

    @Test
    fun `лист человека — задача с полностью отмеченным списком печатается сама квадратом`() {
        val anna = PersonEntity("p", "Аня", "WIFE", createdAt = 1, updatedAt = 1)
        fun task(id: String, body: String) = EntryEntity(id = id, type = EntryType.ONE_TIME.name, title = id, body = body, dueDay = today, createdAt = 1, updatedAt = 1)
        val sheet = Printout.forPerson(
            anna,
            listOf(
                Assignments.Item(task("Ремонт", "- [x] всё сделано"), owner = true, items = emptyList()),
                Assignments.Item(task("Отчёт", "- [ ] сводка"), owner = true, items = emptyList()),
            ),
            today,
        )
        // «Ремонт»: всё отмечено — сама квадратом, иначе на листе один заголовок без квадрата. «Отчёт» — своими пунктами.
        val squares = sheet.blocks.filterIsInstance<Markdown.Block.Task>()
        assertEquals(listOf("Ремонт", "сводка"), squares.map { (it.inlines.first() as Markdown.Inline.Plain).text })
    }

    @Test
    fun `лист простой задачи`() {
        val sheet = Printout.of(
            TaskDraft(
                title = "  Поменять розетку ", day = today + 4, timeMinutes = 18 * 60 + 30, priority = Priority.HIGH, tags = listOf("дом", "ремонт"),
                body = "- [ ] Выключить автомат\n- [x] Купить розетку\n\n**Осторожно**: 220 В",
            ),
            "Дом", listOf(Attachment("a1", "Щиток.jpg"), Attachment("a2", "Розетка.pdf")), today,
        )
        assertEquals("Поменять розетку", sheet.title)
        assertEquals(listOf("Пятница, 11 декабря 2026", "в 18:30", "важно", "Дом", "#дом #ремонт"), sheet.details)
        // Описание — теми же блоками, что показывает экран: пункты с их отметками, затем абзац с жирным.
        assertEquals(listOf(false, true), sheet.blocks.filterIsInstance<Markdown.Block.Task>().map { it.checked })
        val paragraph = sheet.blocks.last() as Markdown.Block.Paragraph
        assertEquals("Осторожно: 220 В", paragraph.inlines.joinToString("") { it.text })
        assertEquals(Markdown.Inline.Bold("Осторожно"), paragraph.inlines.first { it is Markdown.Inline.Bold })
        assertEquals(listOf("Щиток.jpg", "Розетка.pdf"), sheet.attachments)
        assertEquals("распечатано 7 декабря 2026", sheet.printed)
    }

    @Test
    fun `минимум и периодическая задача`() {
        val bare = Printout.of(TaskDraft(title = "Звонок", day = today - 400), null, emptyList(), today)
        assertEquals(listOf("Воскресенье, 2 ноября 2025"), bare.details)
        assertTrue(bare.blocks.isEmpty())
        assertEquals("Задача без названия", Printout.of(TaskDraft(title = "  ", day = today), null, emptyList(), today).title)

        val daily = Printout.of(TaskDraft(title = "Зарядка", day = today - 10, repeat = RepeatRule.parse("daily")), null, emptyList(), today)
        assertEquals(listOf("Каждый день, с 27 ноября 2026"), daily.details)
    }

    /** Комментарии на листе — только по выбору печатающего; по умолчанию лист без них. */
    @Test
    fun `комментарии на листе — только когда их попросили`() {
        val draft = TaskDraft(title = "Отчёт", day = today, body = "- [ ] сводка")
        assertTrue(Printout.of(draft, null, emptyList(), today).comments.isEmpty())
        val comments = listOf(TaskComment(1_000_000_000_000L, "позвонил", null), TaskComment(1_000_000_001_000L, "готово", "сводка"))
        assertEquals(comments, Printout.of(draft, null, emptyList(), today, withComments = comments).comments)
    }
}
