package com.sonnik.pin.engine

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommentsTest {
    /** 16 декабря 2026, 06:30 UTC. */
    private val at = LocalDateTime.of(2026, 12, 16, 6, 30).toInstant(ZoneOffset.UTC).toEpochMilli()
    private val stamp = "2026-12-16T06:30:00Z"
    /** 15 декабря 2026. */
    private val day = LocalDate.of(2026, 12, 15).toEpochDay()

    @Test
    fun `комментарий к задаче и к пункту — «момент | пункт | текст» и обратно`() {
        val task = TaskComment(at, "позвонил — обещали к пятнице", null)
        val item = TaskComment(at + 1_000, "логи за ноябрь готовы", "собрать логи")
        val stored = Comments.format(listOf(task, item))!!
        assertEquals("$stamp | | позвонил — обещали к пятнице\n2026-12-16T06:30:01Z | собрать логи | логи за ноябрь готовы", stored)
        assertEquals(listOf(task, item), Comments.parse(stored))
        // Нет комментариев — поля нет.
        assertNull(Comments.format(emptyList()))
        assertEquals(emptyList<TaskComment>(), Comments.parse(null))
        assertEquals(emptyList<TaskComment>(), Comments.parse("\n \n"))
    }

    @Test
    fun `комментарий повтора — «момент | день повтора | пункт | текст» и обратно`() {
        val task = TaskComment(at, "первый прогон", null, day)
        val item = TaskComment(at + 1_000, "логи пришли", "собрать | логи", day)
        val stored = Comments.format(listOf(task, item))!!
        assertEquals("$stamp | 2026-12-15 | | первый прогон\n2026-12-16T06:30:01Z | 2026-12-15 | собрать \\| логи | логи пришли", stored)
        assertEquals(listOf(task, item), Comments.parse(stored))
        // Без момента — первое поле пустое, день на своём месте.
        assertEquals(TaskComment(0L, "готово", null, day), Comments.parse(" | 2026-12-15 | | готово").single())
        // Четыре поля, но второе — не день: это текст с «|», читается как комментарий к пункту.
        assertEquals(TaskComment(at, "текст | ещё", "пункт"), Comments.parse("$stamp | пункт | текст | ещё").single())
        // Записанное программой с «|» в тексте экранировано — с днём повтора не спутается, даже если пункт — дата.
        val date = TaskComment(at, "2026-12-15 | текст", "2026-12-15")
        assertEquals(listOf(date), Comments.parse(Comments.format(listOf(date))))
    }

    @Test
    fun `что написано руками читается — и не теряется`() {
        // «момент | текст» — комментарий к задаче.
        assertEquals(listOf(TaskComment(at, "позвонил", null)), Comments.parse("$stamp | позвонил"))
        // Дата без времени — начало дня (момент теста — 06:30 UTC).
        assertEquals(TaskComment(at - (6 * 60 + 30) * 60_000L, "позвонил", null), Comments.parse("2026-12-16 | позвонил").single())
        // Без момента — текст как есть, показывается без времени; пишется обратно той же строкой.
        val hand = listOf("позвонил, обещали к пятнице", "позвонил | во вторник", "2026-12-16: позвонил")
        assertEquals(
            listOf(
                TaskComment(0L, "позвонил, обещали к пятнице", null),
                TaskComment(0L, "позвонил | во вторник", null),
                TaskComment(0L, "2026-12-16: позвонил", null),
            ),
            Comments.parse(hand.joinToString("\n")),
        )
        assertEquals(hand.joinToString("\n"), Comments.format(Comments.parse(hand.joinToString("\n"))))
        assertTrue(Comments.parse(hand.joinToString("\n")).all { it.undated })
        // Момент есть, текста нет: пустой комментарий, а не «|» в тексте.
        assertEquals(TaskComment(at, "", null), Comments.parse("$stamp | |").single())
        assertEquals(TaskComment(at, "", "сводка"), Comments.parse("$stamp | сводка |").single())
        // Написанное без момента к пункту — с пустым первым полем.
        assertEquals(TaskComment(0L, "готово", "сводка"), Comments.parse(" | сводка | готово").single())
    }

    @Test
    fun `текст с разделителями, кавычками и переносами строк читается точно`() {
        val c = TaskComment(at, "первая | строка, «со [скобками]» и #1\nвторая \\ строка \"в кавычках\"", "итог | за год")
        val stored = Comments.format(listOf(c))!!
        assertEquals("$stamp | итог \\| за год | первая \\| строка, «со [скобками]» и #1\\nвторая \\\\ строка \"в кавычках\"", stored)
        assertEquals(listOf(c), Comments.parse(stored))
        // Пункт из одной «|», текст из одних разделителей.
        val odd = TaskComment(at + 2_000, "| |", "|")
        assertEquals(listOf(odd), Comments.parse(Comments.format(listOf(odd))))
    }

    @Test
    fun `новый комментарий — в конец списка, удаление — какой именно`() {
        assertNull(Comments.with(null, at, "   "))
        val one = Comments.with(null, at, "  позвонил  ")!!
        assertEquals("$stamp | | позвонил", one)
        // Написанное руками остаётся как было, новое — по форме; края пункта обрезаны.
        assertEquals("позвонил | во вторник\n$stamp | собрать логи | логи готовы", Comments.with("позвонил | во вторник", at, "логи готовы", " собрать логи \n"))
        // Момент — с точностью до секунды, как в файле; день повтора — вторым полем.
        assertEquals(at + 1_000, Comments.parse(Comments.with(null, at + 1_500, "x"))!!.single().at)
        assertEquals("$stamp | 2026-12-15 | | первый прогон", Comments.with(null, at, "первый прогон", of = day))
        // Удаление: такого комментария нет — списка нет (null); последний — остаётся пустой список, поля он не пишет.
        val two = Comments.with(one, at + 1_000, "логи готовы")!!
        val second = TaskComment(at + 1_000, "логи готовы", null)
        assertNull(Comments.without(two, second.copy(text = "нет такого")))
        assertEquals(listOf(TaskComment(at, "позвонил", null)), Comments.without(two, second))
        val first = TaskComment(at, "позвонил", null)
        assertEquals(emptyList<TaskComment>(), Comments.without(one, first))
        assertNull(Comments.format(Comments.without(one, first)!!))
        assertNull(Comments.without(null, second))
    }

    @Test
    fun `комментарии — по повторам, без дня привязываются к текущему`() {
        val first = TaskComment(at, "первый прогон", null, day)
        val second = TaskComment(at + 86_400_000, "второй", "сводка", day + 1)
        val bare = TaskComment(0L, "позвонил | во вторник", null)
        assertEquals(emptyMap<Long, List<TaskComment>>(), Comments.byOccurrence(listOf(bare)))
        assertEquals(mapOf(day to listOf(first), (day + 1) to listOf(second)), Comments.byOccurrence(listOf(first, bare, second)))
        // Уже с днём — запись та же.
        val tagged = Comments.format(listOf(first, second))!!
        assertEquals(tagged, Comments.atOccurrence(tagged, day + 5))
        assertNull(Comments.atOccurrence(null, day))
        // Без дня — привязывается, остальное на месте.
        val stored = Comments.format(listOf(first, bare))!!
        assertEquals(listOf(first, bare.copy(of = day + 1)), Comments.parse(Comments.atOccurrence(stored, day + 1)!!))
    }
}
