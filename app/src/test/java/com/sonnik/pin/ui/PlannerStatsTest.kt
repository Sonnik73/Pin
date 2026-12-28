package com.sonnik.pin.ui

import com.sonnik.pin.engine.StatsPeriod
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class PlannerStatsTest {
    @Test fun labelsFitAndKeepBothEnds() {
        for (width in listOf(160f, 224f, 300f, 860f)) {
            for (count in listOf(7, 12, 30)) {
                for (scale in listOf(.9f, 1f, 1.1f, 1.5f)) {
                    val widths = List(count) { ((if (count == 12) 25 else 14) * scale).toInt() }
                    val labels = chartLabels(width, widths, 3f)
                    assertTrue(0 in labels && count - 1 in labels)
                    var left = 0f
                    for ((i, x) in labels.toSortedMap()) {
                        assertTrue(x >= left)
                        assertTrue(x + widths[i] <= width)
                        left = x + widths[i] + 3f
                    }
                }
            }
        }
        assertTrue(chartLabels(0f, listOf(9), 3f).isEmpty())
        assertTrue(chartLabels(100f, emptyList(), 3f).isEmpty())
    }

    @Test fun periodsIncludeTodayAndCrossTheYear() {
        val today = LocalDate.of(2028, 2, 29).toEpochDay()
        assertEquals(7L, today - StatsPeriod.WEEK.start(today) + 1)
        assertEquals(30L, today - StatsPeriod.MONTH.start(today) + 1)
        assertEquals(LocalDate.of(2027, 3, 1).toEpochDay(), StatsPeriod.YEAR.start(today))
    }
}
