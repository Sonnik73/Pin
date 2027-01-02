package com.sonnik.pin.engine

import java.time.LocalDate

/** Привычка для расчётов: расписание (null — каждый день) и дни, когда отмечена. */
data class HabitInfo(
    val id: String,
    val rule: RepeatRule? = null,
    /** С какого дня привычка ведётся (дни раньше не считаются пропущенными). */
    val startDay: Long,
    val doneDays: Set<Long>,
    /** Минута местного времени отметки по логическому дню. */
    val markMinutes: Map<Long, Int> = emptyMap(),
    val breaks: List<LongRange> = emptyList(),
    val icon: String = "",
    val color: Int = 0,
)

data class HabitStats(
    /** Текущая серия: подряд выполненные дни по расписанию (сегодня ещё не отмечена — серия не прервана). */
    val current: Int,
    val best: Int,
    /** Выполнено из запланированных за последние 30 дней, 0..1; null — запланированных не было. */
    val rate30: Double?,
    val doneToday: Boolean,
    val scheduledToday: Boolean,
    /** Все фактические отметки, включая дни вне плана. */
    val total: Int,
    val planned: Int,
    val completedPlanned: Int,
) {
    val rate: Double? get() = if (planned == 0) null else completedPlanned.toDouble() / planned
}

/** Клетка тепловой карты. */
data class HeatCell(val day: Long, val scheduled: Boolean, val done: Boolean, val future: Boolean)

/** Разворачиваем сутки от границы дня, чтобы 23:50 и 00:10 давали полночь. */
fun HabitInfo.averageMark(from: Long, today: Long, boundary: Int): Int? {
    var total = 0L
    var count = 0
    for ((day, minute) in markMinutes) {
        if (day < startDay || day !in from..today || day !in doneDays) continue
        total += if (minute < boundary) minute + 1440 else minute
        count++
    }
    return if (count == 0) null else ((total + count / 2) / count % 1440).toInt()
}

object Habits {
    /** Сколько дней текущей паузы осталось, включая сегодняшний день. */
    fun remainingPauseDays(breaks: List<LongRange>, today: Long): Long =
        breaks.firstOrNull { today in it }?.let { it.last - today + 1 } ?: 0L

    // \X проверяет один видимый знак целиком, в том числе флаг, оттенок кожи и связки через ZWJ.
    // Цифра, # или * становятся эмодзи только в составе изображения клавиши.
    private val iconPattern by lazy {
        Regex("""[0-9#*]\uFE0F?\u20E3|(?=[\p{S}‼⁉〰〽\x{1F000}-\x{1FAFF}])\X""")
    }

    fun parseIcon(input: String): String? = input.trim().takeIf {
        it.length in 1..64 && !it.endsWith('\u200D') && iconPattern.matches(it)
    }

    /**
     * Неделя привычки для кольца: сколько отмечено с понедельника по [today] и сколько дней по плану на всю неделю.
     * Дни до начала привычки не считаются.
     */
    fun week(habit: HabitInfo, today: Long): Pair<Int, Int> {
        val monday = today - (java.time.LocalDate.ofEpochDay(today).dayOfWeek.value - 1)
        val days = monday..monday + 6
        val planned = days.count { isScheduled(habit, it) }
        val done = days.count { it <= today && it >= habit.startDay && it in habit.doneDays }
        return done to planned
    }

    fun isScheduled(habit: HabitInfo, day: Long): Boolean {
        if (day < habit.startDay || habit.breaks.any { day in it }) return false
        return when (val rule = habit.rule) {
            null, RepeatRule.Daily -> true
            is RepeatRule.EveryNDays -> (day - habit.startDay) % rule.n == 0L
            is RepeatRule.Weekly -> LocalDate.ofEpochDay(day).dayOfWeek in rule.days
            else -> rule.nextAfter(day - 1, habit.startDay) == day
        }
    }

    fun stats(habit: HabitInfo, today: Long): HabitStats {
        var best = 0
        var run = 0
        var total = 0
        var planned = 0
        var completed = 0
        var planned30 = 0
        var completed30 = 0
        for (day in habit.startDay..today) {
            val scheduled = isScheduled(habit, day)
            val done = day in habit.doneDays
            // Дополнительная отметка идёт в серию и общее число, но не в выполнение плана.
            if (done) {
                total++
                run++
                best = maxOf(best, run)
            } else if (scheduled && day < today) run = 0
            // Пока день не закончился, отсутствие отметки не считается пропуском.
            if (scheduled && (day < today || done)) {
                planned++
                if (done) completed++
                if (day >= today - 29) {
                    planned30++
                    if (done) completed30++
                }
            }
        }
        val rate30 = if (planned30 == 0) null else completed30.toDouble() / planned30
        return HabitStats(run, best, rate30, today >= habit.startDay && today in habit.doneDays,
            isScheduled(habit, today), total, planned, completed)
    }

    /** Тепловая карта: недели (столбцы, с понедельника) за [weeks] недель до текущей включительно. */
    fun heatmap(habit: HabitInfo, today: Long, weeks: Int = 53): List<List<HeatCell>> {
        val monday = LocalDate.ofEpochDay(today).let { it.minusDays((it.dayOfWeek.value - 1).toLong()) }.toEpochDay()
        val first = monday - (weeks - 1) * 7L
        return (0 until weeks).map { w ->
            (0 until 7).map { i ->
                val day = first + w * 7 + i
                HeatCell(day, isScheduled(habit, day), day in habit.startDay..today && day in habit.doneDays, day > today)
            }
        }
    }

    /** Сколько привычек отмечено и сколько запланировано в день — для «Итогов» и Крепости. */
    fun dayCounts(habits: List<HabitInfo>, day: Long): Pair<Int, Int> =
        habits.count { day >= it.startDay && day in it.doneDays } to habits.count { isScheduled(it, day) }
}
