package com.sonnik.pin.engine

import java.time.LocalDate

/** Событие журнала для статистики (без Android и Room). */
data class StatEvent(
    val entryId: String,
    /** DONE, ROLLED, MISSED, FAILED. */
    val event: String,
    val day: Long,
    val kind: EntryType,
    val priority: Int,
    val rollovers: Int,
    val onTime: Boolean,
    /** День повтора (для периодических) или исходный день задачи. */
    val occurrenceDay: Long? = null,
    /** Для DONE: отмечено пунктов списка в описании из скольких на момент выполнения; null — списка не было или отметка старой версии. */
    val itemsDone: Int? = null,
    val itemsTotal: Int? = null,
    val timestamp: Long = 0,
)

/** Итог одного дня. Тот же набор цифр отдаётся Крепости (`day_stats`). */
data class DayStat(
    val day: Long,
    /** Сколько было на этот день: выполненное + невыполненное (долги) + ещё открытое сегодня. */
    val planned: Int,
    val done: Int,
    val doneOnTime: Int,
    /** Задачи, не выполненные в этот день и переехавшие на следующий. */
    val rolledOver: Int,
    /** Пропущенные повторы (день повтора — этот). */
    val missed: Int,
    /** Выполнено важных. */
    val importantDone: Int,
    /** Пропуски без ночей переноса — у них нет события ROLLED за этот день. */
    val missedSameDay: Int = 0,
) {
    /** Долги дня: что не сделано в свой день. */
    val debts: Int get() = rolledOver + missedSameDay
}

/** Сводка за период. */
data class StatsSummary(
    val days: List<DayStat>,
    val done: Int,
    val planned: Int,
    val onTime: Int,
    val rolledOver: Int,
    val missed: Int,
    val currentStreak: Int,
    val bestStreak: Int,
    val byKind: List<Pair<EntryType, Int>>,
    val byTag: List<Pair<String, Int>>,
    /** Сколько пунктов списка (подпунктов «- [ ]») отмечено в выполненных задачах. */
    val itemsDone: Int = 0,

    /** Сколько раз нажали «Не получилось выполнить». */
    val failed: Int = 0,
) {
    val onTimeShare: Double? get() = if (done == 0) null else onTime.toDouble() / done
    val doneShare: Double? get() = if (planned == 0) null else done.toDouble() / planned
}

/** Группа дней на графике: день, неделя или месяц. */
data class StatBucket(val label: String, val from: Long, val to: Long, val done: Int, val debts: Int, val planned: Int)

internal enum class StatsPeriod {
    WEEK, MONTH, YEAR;

    val title: String get() = when (this) {
        WEEK -> tr("Неделя")
        MONTH -> tr("Месяц")
        YEAR -> tr("Год")
    }

    fun start(today: Long): Long = when (this) {
        WEEK -> today - 6
        MONTH -> today - 29
        YEAR -> LocalDate.ofEpochDay(today).withDayOfMonth(1).minusMonths(11).toEpochDay()
    }
}

object Stats {
    /** Не задачи: праздники — события, привычки считаются отдельно ([Habits]). */
    val NOT_TASKS = setOf(EntryType.HOLIDAY, EntryType.HABIT, EntryType.NOTE)

    /** Отметки фокуса и записи об отмене не являются результатами задач. */
    fun isTaskEvent(e: StatEvent): Boolean = e.kind !in NOT_TASKS && when (e.event) {
        "DONE", "ROLLED", "MISSED", "FAILED" -> true
        else -> false
    }

    fun inPlan(e: StatEvent): Boolean = isTaskEvent(e) && (e.event == "DONE" || isDebt(e))

    /** Сколько строк показывают в «Итогах» на телефоне и на Windows — одни числа, чтобы экраны не расходились. */
    const val STUCK_SHOWN = 5
    const val TAGS_SHOWN = 8
    const val YEARS_SHOWN = 8

    /** В том же порядке и с теми же исключениями, что в «Перенесённых». */
    fun stuck(board: TodayBoard): List<TaskSnapshot> =
        board.rolledOver.asSequence().filter { it.rollovers > 0 }.take(STUCK_SHOWN).toList()

    /**
     * Цифры по дням в отрезке [from]..[to].
     * [openByDay] — открытые сейчас задачи по дням (для сегодняшнего дня: что ещё запланировано, но не сделано).
     */
    fun days(events: List<StatEvent>, from: Long, to: Long, openByDay: Map<Long, Int> = emptyMap()): List<DayStat> {
        val byDay = events.filter { it.day in from..to && isTaskEvent(it) }.groupBy { it.day }
        return (from..to).map { d ->
            val list = byDay[d].orEmpty()
            val done = list.filter { it.event == "DONE" }
            // «Не получилось» — закрытая невыполненной задача: считается пропуском и у разовой, и у повтора.
            val missed = list.filter { it.event == "MISSED" || it.event == "FAILED" }
            val rolled = list.count { it.event == "ROLLED" }
            val missedSameDay = missed.count { it.rollovers == 0 }
            DayStat(
                day = d,
                planned = done.size + rolled + missedSameDay + (openByDay[d] ?: 0),
                done = done.size,
                doneOnTime = done.count { it.onTime },
                rolledOver = rolled,
                missed = missed.size,
                importantDone = done.count { it.priority >= Priority.HIGH.level },
                missedSameDay = missedSameDay,
            )
        }
    }

    /**
     * Серии без долгов по завершённым дням с первого события задачи.
     * Считаем промежутки между днями с долгом, включая дни без записей.
     */
    fun streaks(events: List<StatEvent>, today: Long): Pair<Int, Int> {
        var first = today
        val debts = sortedSetOf<Long>()
        for (event in events) {
            if (event.day >= today || !isTaskEvent(event)) continue
            first = minOf(first, event.day)
            if (isDebt(event)) debts += event.day
        }
        var best = 0L
        var start = first
        for (day in debts) {
            best = maxOf(best, day - start)
            start = day + 1
        }
        val current = today - start
        return current.toInt() to maxOf(best, current).toInt()
    }

    fun summary(
        events: List<StatEvent>,
        from: Long,
        to: Long,
        today: Long,
        tagsOf: (String) -> List<String>,
        openByDay: Map<Long, Int> = emptyMap(),
    ): StatsSummary {
        val days = days(events, from, to, openByDay)
        val inRange = events.filter { it.day in from..to && isTaskEvent(it) }
        val done = inRange.filter { it.event == "DONE" }
        val (current, best) = streaks(events, today)
        return StatsSummary(
            days = days,
            done = done.size,
            planned = days.sumOf { it.planned },
            onTime = done.count { it.onTime },
            rolledOver = days.sumOf { it.rolledOver },
            missed = days.sumOf { it.missed },
            currentStreak = current,
            bestStreak = best,
            // При равных числах порядок устойчив — по имени типа, а не по тому, чьё первое событие раньше попалось.
            byKind = done.groupingBy { it.kind }.eachCount().toList()
                .sortedWith(compareByDescending<Pair<EntryType, Int>> { it.second }.thenBy { it.first }),
            byTag = done.flatMap { e -> tagsOf(e.entryId).distinct().ifEmpty { listOf("") } }
                .groupingBy { it }.eachCount().toList()
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }),
            itemsDone = done.sumOf { it.itemsDone ?: 0 },
            failed = inRange.count { it.event == "FAILED" },
        )
    }

    /** Событие, делающее день днём с долгом: перенос; пропуск или «не получилось» в свой день. */
    private fun isDebt(e: StatEvent): Boolean = when (e.event) {
        "ROLLED" -> true
        "MISSED", "FAILED" -> e.rollovers == 0
        else -> false
    }

    /** Неделя по дням, месяц по дням, год по месяцам. */
    fun buckets(days: List<DayStat>, byMonth: Boolean): List<StatBucket> {
        if (!byMonth) {
            return days.map { d ->
                val date = LocalDate.ofEpochDay(d.day)
                StatBucket(date.dayOfMonth.toString(), d.day, d.day, d.done, d.debts, d.planned)
            }
        }
        return days.groupBy { LocalDate.ofEpochDay(it.day).withDayOfMonth(1) }.toSortedMap().map { (month, list) ->
            StatBucket(monthShort(month.monthValue), list.first().day, list.last().day, list.sumOf { it.done }, list.sumOf { it.debts }, list.sumOf { it.planned })
        }
    }

    /** Месяц кратко — подпись на графике: «янв», по-английски — «Jan». */
    private fun monthShort(month: Int): String = when (month) {
        1 -> tr("янв")
        2 -> tr("фев")
        3 -> tr("мар")
        4 -> tr("апр")
        5 -> tr("май")
        6 -> tr("июн")
        7 -> tr("июл")
        8 -> tr("авг")
        9 -> tr("сен")
        10 -> tr("окт")
        11 -> tr("ноя")
        // Месяц вне 1..12 — ошибка вызывающего, как и у прежнего списка названий.
        12 -> tr("дек")
        else -> throw IndexOutOfBoundsException("month: $month")
    }

    fun kindTitle(kind: EntryType): String = when (kind) {
        EntryType.ONE_TIME -> tr("Разовые")
        EntryType.RECURRING -> tr("Периодические")
        EntryType.BIRTHDAY -> tr("Дни рождения")
        EntryType.HOLIDAY -> tr("Праздники")
        EntryType.PLAN -> tr("Планы")
        EntryType.GIFT -> tr("Подарки")
        EntryType.HABIT -> tr("Привычки")
        EntryType.MOMENT -> tr("Важные даты")
        EntryType.NOTE -> tr("Заметки")
    }
}
