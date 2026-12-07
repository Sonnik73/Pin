package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText

/**
 * Что печатать для задачи — одно описание листа для телефона и Windows: этот файл, как TaskEdits.kt, собирается в оба модуля.
 * Лист берут с собой на объект: отмечают пункты ручкой и переносят отметки в программу. Поэтому дата — с годом и днём
 * недели, пункты «- [ ]» — те же, что в описании, а как лист выглядит, решает платформа.
 */
object Printout {
    class Sheet(
        val title: String,
        /** Сведения под заголовком: дата или повтор, время, «важно», список, теги. */
        val details: List<String>,
        /** Описание — теми же блоками, что показывает экран. */
        val blocks: List<Markdown.Block>,
        /** Имена вложенных файлов — сами файлы на бумагу не едут. */
        val attachments: List<String>,
        /** «распечатано 7 декабря 2026». */
        val printed: String,
    )

    fun of(draft: TaskDraft, listName: String?, attachments: List<Attachment>, today: Long): Sheet {
        val date = if (draft.repeat == null) {
            RuText.headline(draft.day, year = true)
        } else {
            RepeatRule.describe(draft.repeat).replaceFirstChar { it.uppercaseChar() } + ", с " + RuText.dateWithYear(draft.day)
        }
        val details = buildList {
            add(date)
            draft.timeMinutes?.let { add("в " + RuText.time(it)) }
            if (draft.priority == Priority.HIGH) add("важно")
            listName?.let(::add)
            if (draft.tags.isNotEmpty()) add(draft.tags.joinToString(" ") { "#$it" })
        }
        return Sheet(
            title = draft.title.trim().ifEmpty { "Задача без названия" },
            details = details,
            blocks = Markdown.parse(draft.body.trim()),
            attachments = attachments.map { it.name },
            printed = "распечатано " + RuText.dateWithYear(today),
        )
    }
}
