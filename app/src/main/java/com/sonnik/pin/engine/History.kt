package com.sonnik.pin.engine

/** Один прошедший повтор периодической задачи — строка «Истории повторов». */
data class Occurrence(
    /** День повтора. */
    val day: Long,
    /** День выполнения; null — повтор пропущен или не получилось. */
    val completedDay: Long?,
    val onTime: Boolean,
    /** Сколько ночей повтор переносили, пока не выполнили. */
    val rollovers: Int,
    /** Отмечено пунктов списка из скольких на момент выполнения; null — списка не было или отметка старой версии. */
    val itemsDone: Int?,
    val itemsTotal: Int?,
    /** «Не получилось выполнить»: нажали кнопку, повтор закрыт, но это не пропуск. */
    val failed: Boolean = false,
) {
    val done: Boolean get() = completedDay != null
}

/** Прошедшие повторы одной задачи, новые сверху. */
class OccurrenceHistory(val occurrences: List<Occurrence>) {
    val done: Int get() = occurrences.count { it.done }
    val failed: Int get() = occurrences.count { it.failed }
    val missed: Int get() = occurrences.count { !it.done && !it.failed }

    /** Пункты списка во всех выполненных повторах: сколько отмечено и сколько их было. */
    val itemsDone: Int get() = occurrences.sumOf { it.itemsDone ?: 0 }
    val itemsTotal: Int get() = occurrences.sumOf { it.itemsTotal ?: 0 }
}

/**
 * «История повторов» периодической задачи — из журнала: каждое выполнение, каждый пропуск и каждое «не получилось»
 * записаны с днём повтора, поэтому история есть и за время до появления экрана.
 */
object History {
    private const val DONE = "DONE"
    private const val MISSED = "MISSED"
    private const val FAILED = "FAILED"

    /**
     * События журнала одной записи → повторы: `DONE` — выполненный (день повтора — `occurrenceDay`; у событий
     * старых версий его нет, тогда день выполнения), `MISSED` — пропущенный, `FAILED` — не получилось (с 1.02).
     * Переносы и прочие события не считаются. Оказались и выполнение, и пропуск одного дня — считается выполненным.
     */
    fun build(events: List<StatEvent>): OccurrenceHistory {
        val occurrences = events.filter { it.event == DONE || it.event == MISSED || it.event == FAILED }
            .map { e ->
                val completed = e.event == DONE
                Occurrence(
                    day = if (completed) e.occurrenceDay ?: e.day else e.day,
                    completedDay = if (completed) e.day else null,
                    onTime = e.onTime,
                    rollovers = e.rollovers,
                    itemsDone = if (completed) e.itemsDone else null,
                    itemsTotal = if (completed) e.itemsTotal else null,
                    failed = e.event == FAILED,
                )
            }
            .sortedWith(compareByDescending<Occurrence> { it.day }.thenByDescending { it.completedDay ?: it.day })
        val byDay = occurrences.groupBy { it.day }
        return OccurrenceHistory(byDay.values.map { group -> group.firstOrNull { it.done } ?: group.first() })
    }

    /** Итог над списком: «выполнено 12 раз · пропущено 2 · не получилось 1 · пунктов 48 из 55». */
    fun summary(h: OccurrenceHistory): String = buildList {
        add(tr("выполнено {0} {1}", h.done, RuText.plural(h.done, "раз", "раза", "раз")))
        if (h.missed > 0) add(tr("пропущено {0}", h.missed))
        if (h.failed > 0) add(tr("не получилось {0}", h.failed))
        if (h.itemsTotal > 0) add(tr("пунктов {0} из {1}", h.itemsDone, h.itemsTotal))
    }.joinToString(" · ")

    /** Строка повтора: «28 ноября · выполнено · 3 из 5 пунктов · перенесено 2 раза · с опозданием», «29 ноября · пропущено», «30 ноября · не получилось». */
    fun describe(o: Occurrence, today: Long): String = buildList {
        add(RuText.date(o.day, today))
        if (!o.done) {
            add(if (o.failed) tr("не получилось") else tr("пропущено"))
        } else {
            add(tr("выполнено"))
            if (o.itemsTotal != null && o.itemsTotal > 0) add(tr("{0} из {1} {2}", o.itemsDone ?: 0, o.itemsTotal, RuText.plural(o.itemsTotal, "пункта", "пунктов", "пунктов")))
            if (o.rollovers > 0) add(RuText.rollovers(o.rollovers))
            if (!o.onTime) add(tr("с опозданием"))
        }
    }.joinToString(" · ")
}
