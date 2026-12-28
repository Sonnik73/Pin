package com.sonnik.pin.engine

import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Логический день: сутки начинаются не в полночь, а в [boundaryMinutes] (по умолчанию 04:00, как в Крепости).
 * Задача, отмеченная в 01:30, засчитывается вчерашнему дню; перенос невыполненного происходит в 04:00.
 *
 * День — номер от эпохи (LocalDate.toEpochDay), одинаковый с Крепостью.
 */
class LogicalDay(
    private val clock: Clock,
    val boundaryMinutes: Int = DEFAULT_BOUNDARY_MINUTES,
) {
    init {
        require(boundaryMinutes in 0 until MINUTES_PER_DAY) { "Граница дня должна быть в пределах суток: $boundaryMinutes" }
    }

    val zone: ZoneId get() = clock.zone

    /** Сегодняшний логический день. */
    fun today(): Long = dayOf(clock.millis())

    /** Логический день момента [epochMillis]. */
    fun dayOf(epochMillis: Long): Long = dayOf(epochMillis, zone, boundaryMinutes)

    /**
     * Момент начала логического дня [day] (в epoch millis) — граница по часам. Не «полночь плюс минуты»: осенней ночью
     * перевода часов полночь плюс четыре часа попадает на час раньше — на второй проход трёх часов.
     */
    fun startOf(day: Long): Long =
        boundary(LocalDate.ofEpochDay(day), zone, boundaryMinutes)

    /**
     * Момент начала следующего логического дня — когда произойдёт следующий перенос. Всегда в будущем: будильник на прошедшее
     * время срабатывает тут же, и получался бы круг — транзакция, чтение, запись настроек, виджеты — каждую секунду.
     */
    fun nextBoundary(): Long {
        val at = startOf(today() + 1)
        val now = clock.millis()
        return if (at > now) at else now + 60_000
    }

    companion object {
        const val DEFAULT_BOUNDARY_MINUTES = 4 * 60
        const val MINUTES_PER_DAY = 24 * 60

        // В повторяющийся час atZone выбирает первую границу, в пропущенный — сдвигает её
        // на длину разрыва. Для будильника и для отнесения записи ко дню нужен один момент.
        private fun boundary(date: LocalDate, zone: ZoneId, minutes: Int): Long =
            date.atTime(minutes / 60, minutes % 60).atZone(zone).toInstant().toEpochMilli()

        fun dayOf(epochMillis: Long, zone: ZoneId, boundaryMinutes: Int): Long {
            val date = Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()
            val day = date.toEpochDay()
            return if (epochMillis < boundary(date, zone, boundaryMinutes)) day - 1 else day
        }
    }
}
