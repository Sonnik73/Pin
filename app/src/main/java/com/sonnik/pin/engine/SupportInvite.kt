package com.sonnik.pin.engine

/** Локально храним число уже пройденных дней и ближайшую дату следующей проверки. */
internal object SupportInvite {
    const val KEY = "supportInvite"
    const val CLOSED = "closed"
    private const val INTRO_DAYS = 3

    data class Visit(val saved: String, val show: Boolean = false)

    /** День календарный, независимо от настроенной границы рабочего дня. Пропущенные дни не считаются. */
    fun visit(saved: String, today: Long): Visit {
        if (saved == CLOSED) return Visit(CLOSED)
        val days = if (saved.isEmpty()) 0 else {
            val next = saved.substringAfter(':', "").toLongOrNull() ?: return Visit(CLOSED)
            if (today < next) return Visit(saved)
            saved.substringBefore(':').toIntOrNull()?.takeIf { it in 1..INTRO_DAYS } ?: return Visit(CLOSED)
        }
        // Повтор возможен только по явной просьбе «Позже», в том числе после перезапуска.
        return if (days == INTRO_DAYS) Visit(CLOSED, show = true) else Visit("${days + 1}:${today + 1}")
    }

    fun later(today: Long) = "$INTRO_DAYS:${today + 1}"
}
