package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.Comments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.TaskComment
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Комментарии к задаче (1.20) в Windows-версии: печать листа с выбором «печатать ли комментарии» и чип «💬 N» в карточке.
 * Окна комментария и печати — настоящие окна Windows, их содержимое проверяют снимками (ScreenshotTest).
 */
class CommentsTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun job(vararg comments: TaskComment) = PrintJob(Draft("Счёт", day = today), "Дом", emptyList(), comments.toList())

    @Test
    fun `лист без комментариев печатается сразу, с комментариями — после выбора, и выбор помнят`() {
        val printed = ArrayList<Pair<PrintJob, List<TaskComment>>>()
        val choice = PrintChoice { job, comments -> printed += job to comments }
        val first = TaskComment(t0, "позвонил", null)
        val second = TaskComment(t0 + 1, "логи пришли", "собрать логи")
        // Без комментариев вопроса нет.
        choice.submit(job())
        assertEquals(1, printed.size)
        assertTrue(printed.single().second.isEmpty())
        assertNull(choice.pending)
        // С комментариями печать ждёт; «Отмена» ничего не печатает.
        val withComments = job(first, second)
        choice.submit(withComments)
        assertEquals(withComments, choice.pending)
        choice.cancel()
        assertNull(choice.pending)
        assertEquals(1, printed.size)
        // По умолчанию — без комментариев; выбор остаётся и для следующего листа.
        choice.submit(withComments)
        choice.confirm()
        assertEquals(withComments to emptyList<TaskComment>(), printed.last())
        choice.withComments = true
        choice.submit(withComments)
        choice.confirm()
        assertEquals(listOf(first, second), printed.last().second)
        assertNull(choice.pending)
        assertEquals(3, printed.size)
        // Подтверждение без вопроса ничего не печатает.
        choice.confirm()
        assertEquals(3, printed.size)
    }

    /**
     * Карточка с комментариями и без описания: «💬 2» — единственная метка-«таблетка» (цвет — primary с прозрачностью 0,10
     * поверх фона карточки, как в TaskCardHeightTest); щелчок по ней раскрывает комментарии, повторный — сворачивает.
     */
    @Test
    fun `карточка показывает число комментариев таблеткой, щелчок по ней раскрывает список`() {
        val entry = EntryEntity(
            id = "1", type = EntryType.ONE_TIME.name, title = "Созвон", dueDay = today, originalDay = today, createdAt = t0, updatedAt = t0,
            comments = Comments.format(listOf(TaskComment(t0, "позвонил — обещали к пятнице", null), TaskComment(t0 + 60_000, "логи пришли", "собрать логи"))),
        )
        val data = PinData(listOf(entry), emptyList(), emptyList(), emptyList(), emptyMap())
        var height = 0
        var pill = Color.Unspecified
        Scene(420, 600, 1f) {
            PinTheme {
                pill = lerp(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.primary, 0.10f)
                Column(Modifier.padding(12.dp)) {
                    Box(Modifier.width(396.dp).onSizeChanged { height = it.height }) { TaskCard(entry.toSnapshot()!!, entry, data, today) }
                }
            }
        }.use { scene ->
            val chip = requireNotNull(scene.box(pill)) { "таблетки «💬 2» нет" }
            val closed = height
            scene.click(chip)
            assertTrue("раскрытая карточка выше: $height, была $closed", height > closed + 40)
            // Таблетка ищется в своей строке меток: ниже — раскрытые комментарии, где тот же цвет попадается по сглаживанию.
            val again = requireNotNull(scene.box(pill, yFrom = chip.top - 2, yTo = chip.bottom + 2)) { "таблетка «💬 2» пропала" }
            scene.click(again)
            assertEquals("повторный щелчок сворачивает", closed, height)
        }
    }
}
