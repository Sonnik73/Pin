package com.sonnik.pin.desktop

import com.sonnik.pin.engine.RuText
import java.time.LocalDate
import java.util.Locale

/** «4.11.2026» ↔ день. */
internal object DateText {
    fun format(day: Long): String = LocalDate.ofEpochDay(day).let { String.format(Locale.ROOT, "%d.%02d.%d", it.dayOfMonth, it.monthValue, it.year) }

    /**
     * Год — две цифры («4.11.26») или четыре; три цифры и год вне диапазона — не дата, поле покажет ошибку.
     * Иначе опечатка «4.11.026» датировала бы задачу 26 годом, и ночной перенос телефона досчитывал бы сотни тысяч ночей.
     */
    fun parse(text: String, today: Long): Long? {
        val m = Regex("""^\s*(\d{1,2})[./-](\d{1,2})(?:[./-](\d{2}|\d{4}))?\s*$""").matchEntire(text) ?: return null
        val (d, mo, y) = m.destructured
        val year = when {
            y.isEmpty() -> LocalDate.ofEpochDay(today).year
            y.length == 2 -> 2000 + y.toInt()
            else -> y.toInt()
        }
        if (!RuText.yearAllowed(year)) return null
        return runCatching { LocalDate.of(year, mo.toInt(), d.toInt()).toEpochDay() }.getOrNull()
    }

    fun parseTime(text: String): Int? {
        val m = Regex("""^\s*(\d{1,2})(?:[:.](\d{2}))?\s*$""").matchEntire(text) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].ifEmpty { "0" }.toInt()
        return if (h in 0..23 && min in 0..59) h * 60 + min else null
    }
}
