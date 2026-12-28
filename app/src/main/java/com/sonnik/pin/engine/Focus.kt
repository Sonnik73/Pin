package com.sonnik.pin.engine

/** Минуты фокуса из журнала за один день или отрезок дней включительно. */
fun focusMinutes(events: List<StatEvent>, from: Long, to: Long = from): Int =
    events.sumOf { if (it.event == "FOCUS" && it.day in from..to) it.rollovers else 0 }

/** Фаза фокус-таймера. */
enum class FocusPhase {
    WORK, BREAK, LONG_BREAK;

    /** Название на экране — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            WORK -> tr("Фокус")
            BREAK -> tr("Перерыв")
            LONG_BREAK -> tr("Длинный перерыв")
        }
}

/** Состояние таймера: сохраняется целиком, поэтому переживает закрытие приложения и перезагрузку. */
data class FocusState(
    val phase: FocusPhase,
    val startedAt: Long,
    val endsAt: Long,
    /** Сколько рабочих отрезков завершено в этой серии. */
    val round: Int = 0,
    val taskId: String? = null,
) {
    val minutes: Int get() = ((endsAt - startedAt) / 60_000L).toInt()
    fun remainingMs(now: Long): Long = (endsAt - now).coerceAtLeast(0)
}

/** Настройки помодоро: 25 минут работы, 5 перерыв, каждый 4-й — 15. */
data class FocusConfig(val work: Int = 25, val shortBreak: Int = 5, val longBreak: Int = 15, val longEvery: Int = 4)

/** Итог завершения фазы: что дальше и сколько минут фокуса записать. */
data class FocusStep(val next: FocusState?, val workedMinutes: Int)

object Focus {
    private const val MIN = 60_000L

    /** Окончание перерыва убирает таймер, но сохраняет номер отрезка до следующего дня. */
    fun nextRound(active: FocusState?, saved: Int, started: Long, now: Long): Int {
        val zone = java.time.ZoneId.systemDefault()
        fun day(at: Long) = java.time.Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
        return if (day(active?.startedAt ?: started) == day(now)) active?.round ?: saved else 0
    }

    fun start(now: Long, taskId: String?, round: Int = 0, config: FocusConfig = FocusConfig()) =
        FocusState(FocusPhase.WORK, now, now + config.work * MIN, round, taskId)

    /**
     * Фаза закончилась в [now] (или её завершили раньше). После работы — перерыв (каждый [FocusConfig.longEvery]-й —
     * длинный), минуты записываются; после перерыва — стоп, новый отрезок пользователь запускает сам.
     * Досрочно остановленная работа засчитывается целыми минутами, если прошла хотя бы минута.
     */
    fun finish(state: FocusState, now: Long, config: FocusConfig = FocusConfig()): FocusStep = when (state.phase) {
        FocusPhase.WORK -> {
            val worked = ((minOf(now, state.endsAt) - state.startedAt).coerceAtLeast(0) / MIN).toInt()
            val round = state.round + 1
            val long = round % config.longEvery == 0
            val breakMinutes = if (long) config.longBreak else config.shortBreak
            val ended = now >= state.endsAt
            FocusStep(
                next = if (ended) {
                    FocusState(if (long) FocusPhase.LONG_BREAK else FocusPhase.BREAK, state.endsAt, state.endsAt + breakMinutes * MIN, round, state.taskId)
                } else {
                    null
                },
                workedMinutes = worked,
            )
        }
        else -> FocusStep(next = null, workedMinutes = 0)
    }

    /** «24:59». */
    fun format(ms: Long): String {
        val total = (ms + 999) / 1000
        return String.format(java.util.Locale.ROOT, "%02d:%02d", total / 60, total % 60)
    }
}
