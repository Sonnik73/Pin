package com.sonnik.pin.desktop

import java.time.LocalDate

/** «4.11.2026» ↔ день. */
internal object DateText {
    fun format(day: Long): String = LocalDate.ofEpochDay(day).let { "${it.dayOfMonth}.%02d.${it.year}".format(it.monthValue) }

    fun parse(text: String, today: Long): Long? {
        val m = Regex("""^\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{2,4}))?\s*$""").matchEntire(text) ?: return null
        val (d, mo, y) = m.destructured
        val year = when {
            y.isEmpty() -> LocalDate.ofEpochDay(today).year
            y.length == 2 -> 2000 + y.toInt()
            else -> y.toInt()
        }
        return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()).toEpochDay() }.getOrNull()
    }

    fun parseTime(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2})(?:[:.](\d{2}))?\s*$""").matchEntire(text) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }
}
