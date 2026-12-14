package com.sonnik.pin.desktop

import com.sonnik.pin.data.TaskEdits
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * «Через 10 мин» в окне напоминаний: карточка уходит и возвращается через десять минут, а задаче запоминается время,
 * до которого о ней не напоминают, — иначе следующий проход напоминаний приносил бы ту же карточку раньше срока.
 */
class AlertsSnoozeTest {
    @Test
    fun `«Через 10 мин» передаёт задаче время, до которого о ней не напоминают`() {
        val now = LocalDate.of(2026, 11, 5).atTime(17, 55).atZone(java.time.ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()
        val day = LocalDate.of(2026, 11, 5).toEpochDay()
        val (data, id) = Edits.create(PinData.EMPTY, Draft("Позвонить", day = day), now)
        val alert = Alert("Pin — пора", "Позвонить", id, Alert.Kind.TASK, Alert.Stamp(now, day, null))
        var asked: Pair<String, Long>? = null
        Alerts.onSnooze = { taskId, until -> asked = taskId to until }
        try {
            Alerts.items += alert
            Alerts.snooze(alert, now)
            assertEquals(id to (now + Alerts.SNOOZE_MINUTES * 60_000L), asked)
            assertFalse("карточка ушла с экрана", alert in Alerts.items)
            assertEquals("возвращается через десять минут", listOf(alert), Alerts.dueSnoozed(now + Alerts.SNOOZE_MINUTES * 60_000L))
        } finally {
            Alerts.onSnooze = null
            Alerts.items.remove(alert)
            Alerts.dueSnoozed(Long.MAX_VALUE)
        }
        // Право окна Pin: у задачи меняется только время напоминания — отметка правки не двигается.
        val old = data.byId.getValue(id)
        val until = asked!!.second
        val snoozed = Edits.snooze(data, id, until).byId.getValue(id)
        assertEquals(until, snoozed.snoozeUntil)
        assertEquals(old.updatedAt, snoozed.updatedAt)
        assertEquals(old, snoozed.copy(snoozeUntil = old.snoozeUntil))
        // Записи нет — данные те же.
        assertSame(data, Edits.snooze(data, "нет-такой", until))
    }
}
