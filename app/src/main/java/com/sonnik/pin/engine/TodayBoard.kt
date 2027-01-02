package com.sonnik.pin.engine

/** Содержимое экрана «Сегодня», разложенное по разделам. */
data class TodayBoard(
    /** Перенесённые с прошлых дней — сверху, самые «зависшие» первыми. */
    val rolledOver: List<TaskSnapshot>,
    /** Задачи на сегодня: важные, потом по времени. */
    val today: List<TaskSnapshot>,
    /** Выполненные сегодня. */
    val done: List<TaskSnapshot>,
    /** Ближайшие дни после сегодняшнего. */
    val upcoming: List<TaskSnapshot>,
) {
    val openCount: Int get() = rolledOver.size + today.size

    /** Прогресс дня для шапки: сделано из всего, что на сегодня (с перенесёнными). */
    val progress: DayProgress get() = DayProgress(
        done = done.size,
        total = done.size + openCount,
        rolled = rolledOver.size,
        important = (rolledOver + today).count { it.priority == Priority.HIGH },
    )

    companion object {
        /** Сколько дней вперёд показывать в «Скоро». */
        const val UPCOMING_DAYS = 7

        /**
         * Раскладывает задачи. Ожидается, что перенос уже выполнен; если нет — просроченные открытые
         * задачи всё равно попадут в «Перенесённые».
         *
         * @param doneDayOf логический день выполнения задачи — по нему выполненные попадают в «Сегодня».
         */
        fun build(
            tasks: List<TaskSnapshot>,
            today: Long,
            doneDayOf: (TaskSnapshot) -> Long?,
            upcomingDays: Int = UPCOMING_DAYS,
        ): TodayBoard {
            // Праздники — события дня, а не задачи; их показывают отдельно.
            val rolled = ArrayList<TaskSnapshot>()
            val todays = ArrayList<TaskSnapshot>()
            val done = ArrayList<TaskSnapshot>()
            val upcoming = ArrayList<TaskSnapshot>()
            for (task in tasks) {
                if (task.type == EntryType.HOLIDAY) continue
                when (task.status) {
                    TaskStatus.DONE -> if (doneDayOf(task) == today) done.add(task)
                    TaskStatus.OPEN -> when {
                        task.currentDay > today -> if (task.currentDay <= today + upcomingDays) upcoming.add(task)
                        task.rollovers > 0 || task.currentDay < today -> rolled.add(task)
                        else -> todays.add(task)
                    }
                    else -> Unit
                }
            }
            if (rolled.isNotEmpty() && todays.isNotEmpty()) {
                val rolledIds = rolled.mapTo(HashSet()) { it.id }
                todays.removeAll { it.id in rolledIds }
            }
            rolled.sortWith(compareByDescending<TaskSnapshot> { it.rollovers + (today - it.currentDay) }.then(dayOrder))
            todays.sortWith(dayOrder)
            done.sortWith(dayOrder)
            upcoming.sortWith(compareBy<TaskSnapshot> { it.currentDay }.then(dayOrder))
            return TodayBoard(rolled, todays, done, upcoming)
        }

        /** Порядок внутри дня: важные выше, затем по времени (без времени — в конце), затем по созданию. */
        val dayOrder: Comparator<TaskSnapshot> =
            compareByDescending<TaskSnapshot> { it.priority.level }
                .thenBy { it.timeMinutes ?: Int.MAX_VALUE }
                .thenBy { it.createdAt }
                .thenBy { it.id }
    }
}

/** Выполнение задачи: вовремя — если отмечена не позже дня, на который её ставили изначально. */
object Completion {
    fun isOnTime(task: TaskSnapshot, completedDay: Long): Boolean = completedDay <= task.originalDay
}

/** Прогресс дня: «3 из 7», доля для кольца и подпись. */
data class DayProgress(val done: Int, val total: Int, val rolled: Int = 0, val important: Int = 0) {
    val fraction: Float get() = if (total == 0) 0f else done.toFloat() / total
    val allDone: Boolean get() = total > 0 && done == total

    /** Для «Сегодня» доля уже в кольце. В заголовке оставляем только объём оставшейся работы. */
    val remainingTitle: String get() {
        val n = total - done
        if (n <= 0) return title
        val tasks = RuText.plural(n, "задача", "задачи", "задач")
        return if (n % 10 == 1 && n % 100 != 11) tr("Осталась {0} {1}", n, tasks)
        else tr("Осталось {0} {1}", n, tasks)
    }

    val remainingDetails: List<String> get() = buildList {
        if (rolled > 0) add("$rolled " + RuText.plural(rolled, "перенесена", "перенесены", "перенесено"))
        if (important > 0) add("$important " + RuText.plural(important, "важная", "важные", "важных"))
    }

    /** «Сделано 3 из 7», «Всё сделано!», «Пока ничего не сделано из 5». */
    val title: String get() = when {
        total == 0 -> tr("На сегодня задач нет")
        allDone -> tr("Всё сделано!")
        else -> tr("Сделано {0} из {1}", done, total)
    }

    /** «2 перенесено · 1 важная» — что ещё ждёт. */
    val subtitle: String get() = buildList {
        val left = total - done
        if (left > 0) add(tr("осталось {0}", left))
        if (rolled > 0) add(tr("перенесено {0}", rolled))
        if (important > 0) add(RuText.plural(important, "важная", "важные", "важных").let { "$important $it" })
    }.joinToString(" · ")
}
