package com.sonnik.pin.data

import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr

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
        /** Комментарии к задаче — только когда их попросили печатать ([withComments]); в порядке добавления. */
        val comments: List<TaskComment> = emptyList(),
        /** «распечатано 7 декабря 2026». */
        val printed: String,
    )

    /**
     * Лист задачи. Комментарии на лист не идут по умолчанию: лист берут на объект и отмечают пункты ручкой, а записанное
     * по ходу дела — «позвонил, обещали к пятнице» — на бумагу попадает, только когда это выбрано ([withComments]).
     */
    fun of(draft: TaskDraft, listName: String?, attachments: List<Attachment>, today: Long, withComments: List<TaskComment> = emptyList()): Sheet {
        val date = if (draft.repeat == null) {
            RuText.headline(draft.day, year = true)
        } else {
            tr("{0}, с {1}", RepeatRule.describe(draft.repeat).replaceFirstChar { it.uppercaseChar() }, RuText.dateWithYear(draft.day))
        }
        val details = buildList {
            add(date)
            draft.timeMinutes?.let { add(tr("в {0}", RuText.time(it))) }
            if (draft.priority == Priority.HIGH) add(tr("важно"))
            listName?.let(::add)
            if (draft.tags.isNotEmpty()) add(draft.tags.joinToString(" ") { "#$it" })
        }
        return Sheet(
            title = draft.title.trim().ifEmpty { tr("Задача без названия") },
            details = details,
            blocks = Markdown.parse(draft.body.trim()),
            attachments = attachments.map { it.name },
            comments = withComments,
            printed = tr("распечатано {0}", RuText.dateWithYear(today)),
        )
    }

    /**
     * Лист с открытыми задачами человека ([Assignments.of]) — по датам, просроченные вверху, без дня — в конце. Задачу,
     * за которую он отвечает, печатают с её неотмеченными пунктами, а без списка — одним квадратом; чужую задачу — только
     * с его пунктами. Отмеченное не печатается: ручкой на бумаге отмечают то, что ещё не сделано.
     */
    fun forPerson(person: PersonEntity, items: List<Assignments.Item>, today: Long): Sheet {
        val blocks = ArrayList<Markdown.Block>()
        var lines = 0
        var day: Long? = null
        for (item in items) {
            val e = item.entry
            // Задачи без дня идут последними (так их сортирует [Assignments.of]) — своим разделом, как в списке на экране.
            val due = e.dueDay ?: Long.MAX_VALUE
            if (due != day) {
                blocks += Markdown.Block.Heading(2, listOf(Markdown.Inline.Plain(if (due == Long.MAX_VALUE) tr("Без даты") else RuText.headline(due, year = true))))
                day = due
            }
            val title = e.title.trim().ifEmpty { tr("Задача без названия") }
            val checklist = Markdown.parse(e.body).filterIsInstance<Markdown.Block.Task>()
            val details = buildList {
                e.rule?.let { add(RepeatRule.describe(it)) }
                e.timeMinutes?.let { add(tr("в {0}", RuText.time(it))) }
                if (e.entryPriority == Priority.HIGH) add(tr("важно"))
                if (e.rollovers > 0) add(RuText.rollovers(e.rollovers))
                if (!item.owner) add(tr("часть пунктов"))
            }
            /** Строка листа о задаче: название и сведения к нему. */
            fun line(inline: Markdown.Inline): List<Markdown.Inline> =
                listOf(inline) + (if (details.isEmpty()) emptyList() else listOf(Markdown.Inline.Plain(" · " + details.joinToString(" · "))))
            val mine = (if (item.owner) checklist else item.items).filterNot { it.checked }.map { it.copy(inlines = withoutSelf(it.inlines, person)) }
            when {
                // Задача без списка — сама квадратом под ручку. С полностью отмеченным списком — тоже: иначе на листе
                // оставался один заголовок, и отметить её выполнение ручкой было нечем.
                item.owner && (checklist.isEmpty() || mine.isEmpty()) -> {
                    blocks += Markdown.Block.Task(0, false, line(Markdown.Inline.Plain(title)), -1)
                    lines++
                }
                mine.isEmpty() -> blocks += Markdown.Block.Paragraph(line(Markdown.Inline.Bold(title)))
                else -> {
                    blocks += Markdown.Block.Paragraph(line(Markdown.Inline.Bold(title)))
                    blocks += mine
                    lines += mine.size
                }
            }
        }
        // Число и форма слова — рядом, без своего шаблона: «3 задачи, 12 пунктов» и «3 tasks, 12 items» устроены одинаково.
        val tasks = "${items.size} " + RuText.plural(items.size, "задача", "задачи", "задач")
        val points = "$lines " + RuText.plural(lines, "пункт", "пункта", "пунктов")
        return Sheet(
            title = tr("Задачи: {0}", person.name.trim()),
            details = if (items.isEmpty()) listOf(tr("открытых задач нет")) else listOf("$tasks, $points"),
            blocks = blocks,
            attachments = emptyList(),
            printed = tr("распечатано {0}", RuText.dateWithYear(today)),
        )
    }

    /** Пункты без имени самого человека: в его листе оно лишнее. */
    private fun withoutSelf(inlines: List<Markdown.Inline>, person: PersonEntity): List<Markdown.Inline> {
        val out = inlines.filterNot { it is Markdown.Inline.Mention && (it.text == "people/${person.id}" || Markdown.sameName(it.text, person.name)) }.toMutableList()
        val last = out.lastOrNull()
        if (last is Markdown.Inline.Plain) out[out.lastIndex] = last.copy(text = last.text.trimEnd())
        return out
    }
}
