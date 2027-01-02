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

    /** Счётчики принимают и отдельные события, и группы одинаковых событий из Room.
     * Правило долга и план дня одинаковы для экрана статистики и Крепости. */
    internal class DayCounts {
        private var done = 0
        private var onTime = 0
        private var important = 0
        private var rolled = 0
        private var missed = 0
        private var missedSameDay = 0

        fun add(event: String, count: Int, onTimeCount: Int, importantCount: Int, withoutRollovers: Int) {
            when (event) {
                "DONE" -> {
                    done += count
                    onTime += onTimeCount
                    important += importantCount
                }
                "ROLLED" -> rolled += count
                "MISSED", "FAILED" -> {
                    missed += count
                    missedSameDay += withoutRollovers
                }
            }
        }

        val hasDebt: Boolean get() = rolled > 0 || missedSameDay > 0

        fun add(e: StatEvent) = add(
            e.event, 1, if (e.onTime) 1 else 0, if (e.priority >= Priority.HIGH.level) 1 else 0,
            if (e.rollovers == 0) 1 else 0,
        )

        fun result(day: Long, open: Int) = DayStat(
            day, done + rolled + missedSameDay + open, done, onTime, rolled, missed, important, missedSameDay,
        )
    }

    /** [openByDay] — открытые задачи, которые ещё входят в план дня. */
    fun days(events: List<StatEvent>, from: Long, to: Long, openByDay: Map<Long, Int> = emptyMap()): List<DayStat> {
        val totals = (from..to).map { DayCounts() }
        for (e in events) {
            if (e.day !in from..to || e.kind in NOT_TASKS) continue
            totals[(e.day - from).toInt()].add(e)
        }
        return totals.mapIndexed { i, total -> total.result(from + i, openByDay[from + i] ?: 0) }
    }

    /**
     * Серии без долгов по завершённым дням с первого события задачи.
     * Считаем промежутки между днями с долгом, включая дни без записей.
     */
    fun streaks(events: List<StatEvent>, today: Long): Pair<Int, Int> {
        var first = today
        val debts = HashSet<Long>()
        for (event in events) {
            if (event.day >= today || !isTaskEvent(event)) continue
            first = minOf(first, event.day)
            if (isDebt(event)) debts += event.day
        }
        return streaksFromDays(first, today, debts.toLongArray().apply { sort() })
    }

    private fun streaksFromDays(first: Long, today: Long, debts: LongArray): Pair<Int, Int> {
        var best = 0L
        var start = first
        for (day in debts) {
            best = maxOf(best, day - start)
            start = day + 1
        }
        val current = today - start
        return current.toInt() to maxOf(best, current).toInt()
    }

    /**
     * Кэш одного открытого экрана. Room и PinData публикуют новый список при изменении
     * журнала. При смене периода используем тот же индекс, после правки сравниваем дни
     * по всем полям событий. Удалённые дни в новый индекс не переходят.
     */
    internal class History {
        private class Day(val rows: List<StatEvent>) {
            val counts = DayCounts()
            val details = ArrayList<StatEvent>()

            init {
                for (event in rows) {
                    counts.add(event)
                    if (event.event == "DONE" || event.event == "FAILED") details.add(event)
                }
            }
        }

        private var source: List<StatEvent>? = null
        private var index = emptyMap<Long, Day>()
        private var streakDay: Long? = null
        private var series = 0 to 0

        fun summary(
            events: List<StatEvent>, from: Long, to: Long, today: Long, tagsOf: (String) -> List<String>,
            openByDay: Map<Long, Int> = emptyMap(),
        ): StatsSummary {
            if (events !== source) {
                val rows = events.asSequence().filter(::isTaskEvent).groupBy { it.day }
                index = rows.mapValues { (day, group) -> index[day]?.takeIf { it.rows == group } ?: Day(group) }
                source = events
                streakDay = null
            }
            if (streakDay != today) {
                // Дни уже сгруппированы. При смене даты и правках не обходим весь журнал повторно.
                var first = today
                val debts = ArrayList<Long>()
                for ((date, day) in index) {
                    if (date >= today) continue
                    first = minOf(first, date)
                    if (day.counts.hasDebt) debts.add(date)
                }
                series = streaksFromDays(first, today, debts.toLongArray().apply { sort() })
                streakDay = today
            }
            val empty = DayCounts()
            val details = ArrayList<StatEvent>()
            val days = (from..to).map { day ->
                val item = index[day]
                if (item != null && item.details.isNotEmpty()) details.addAll(item.details)
                (item?.counts ?: empty).result(day, openByDay[day] ?: 0)
            }
            // Теги и открытые задачи меняются даже без записи в журнал.
            return totals(details, from, to, days, series, tagsOf)
        }
    }

    fun summary(
        events: List<StatEvent>,
        from: Long,
        to: Long,
        today: Long,
        tagsOf: (String) -> List<String>,
        openByDay: Map<Long, Int> = emptyMap(),
    ): StatsSummary {
        return totals(events, from, to, days(events, from, to, openByDay), streaks(events, today), tagsOf)
    }

    private fun totals(
        events: List<StatEvent>, from: Long, to: Long, days: List<DayStat>,
        streaks: Pair<Int, Int>, tagsOf: (String) -> List<String>,
    ): StatsSummary {
        val byKind = mutableMapOf<EntryType, Int>()
        val byTag = mutableMapOf<String, Int>()
        fun countTag(tag: String) { byTag[tag] = (byTag[tag] ?: 0) + 1 }
        var failed = 0
        var itemsDone = 0
        for (e in events) {
            if (e.day !in from..to || e.kind in NOT_TASKS) continue
            if (e.event == "FAILED") failed++
            if (e.event != "DONE") continue
            byKind[e.kind] = (byKind[e.kind] ?: 0) + 1
            itemsDone += e.itemsDone ?: 0
            val tags = tagsOf(e.entryId)
            when (tags.size) {
                0 -> countTag("")
                1 -> countTag(tags[0])
                2 -> {
                    countTag(tags[0])
                    if (tags[1] != tags[0]) countTag(tags[1])
                }
                else -> tags.toSet().forEach(::countTag)
            }
        }
        val (current, best) = streaks
        return StatsSummary(
            days = days,
            done = days.sumOf { it.done },
            planned = days.sumOf { it.planned },
            onTime = days.sumOf { it.doneOnTime },
            rolledOver = days.sumOf { it.rolledOver },
            missed = days.sumOf { it.missed },
            currentStreak = current,
            bestStreak = best,
            // При равных числах порядок устойчив — по имени типа, а не по тому, чьё первое событие раньше попалось.
            byKind = byKind.toList()
                .sortedWith(compareByDescending<Pair<EntryType, Int>> { it.second }.thenBy { it.first }),
            byTag = byTag.toList()
                .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first }),
            itemsDone = itemsDone,
            failed = failed,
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
