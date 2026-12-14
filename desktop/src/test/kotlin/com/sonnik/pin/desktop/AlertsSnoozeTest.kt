package com.sonnik.pin.desktop

import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskEdits
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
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

    /** «Готово» / «Отметить»: карточку закрывают, только когда правка применилась. Применить не к чему (данных ещё нет) — остаётся: закрытая молча, она уносила бы действие. */
    @Test
    fun `«Готово» закрывает карточку, только когда правка применилась`() {
        val alert = Alert("Pin — пора", "Позвонить", "a", Alert.Kind.TASK)
        try {
            Alerts.items += alert
            var applied = false
            Alerts.onDone = { applied }
            Alerts.done(alert)
            assertTrue("правку применить не к чему — карточка на экране", alert in Alerts.items)
            applied = true
            Alerts.done(alert)
            assertFalse("применилась — карточка закрыта", alert in Alerts.items)
            // Окна Pin нет (снимки) — карточку закрывают, как раньше.
            Alerts.onDone = null
            Alerts.items += alert
            Alerts.done(alert)
            assertFalse("без окна Pin карточку просто закрывают", alert in Alerts.items)
        } finally {
            Alerts.onDone = null
            Alerts.items.remove(alert)
        }
    }

    /** Сообщение без задачи (сводка, повод, важная дата) уходит, когда из данных выходит уже другое, или в другой день. */
    @Test
    fun `сообщения уходят по данным и в другой день`() {
        val now = LocalDate.of(2026, 11, 5).atTime(9, 0).atZone(java.time.ZoneId.of("Europe/Moscow")).toInstant().toEpochMilli()
        val day = LocalDate.of(2026, 11, 5).toEpochDay()
        val (withTask, id) = Edits.create(PinData.EMPTY, Draft("Позвонить", day = day), now)
        val (withPerson, pid) = Edits.savePerson(withTask, null, "Аня", "жена", "", RecordEdits.Birthday(11, 6, 1990), listOf(1), day, now + 1)
        val remind = com.sonnik.pin.engine.Moments.Remind(com.sonnik.pin.engine.Moments.Every.WEEK, LocalDate.ofEpochDay(day).dayOfWeek.value)
        val (data, momentId) = Edits.saveMoment(withPerson, null, "Переехали", "", day - 30, null, emptyList(), now + 2, remind = remind)
        val summary = DesktopReminders.info(data, day, Alert.Source.SUMMARY).single()
        val occasion = DesktopReminders.info(data, day, Alert.Source.OCCASION).single()
        val moment = DesktopReminders.info(data, day, Alert.Source.MOMENT).single()
        assertEquals("Pin — скоро", occasion.title)
        assertTrue(occasion.text, occasion.text.startsWith("Завтра — день рождения: Аня") && occasion.text.endsWith("подарок ещё не куплен"))
        assertEquals("📍 Переехали", moment.title)
        assertTrue(moment.text, moment.text.startsWith("Прошло 30 дней"))
        try {
            Alerts.items += listOf(summary, occasion, moment)
            assertTrue("данные те же — все три в силе", Alerts.stale(data, day).isEmpty())
            // Задачу выполнили — сводка другая; подарок купили — повод другой; дату переименовали — сообщение другое.
            assertEquals(listOf(summary), Alerts.stale(Edits.setDone(data, id, true, day, now + 3), day))
            val birthday = data.byId.values.single { it.entryType == com.sonnik.pin.engine.EntryType.BIRTHDAY && it.personId == pid }
            val (withGift, giftId) = Edits.saveGift(data, null, RecordEdits.GiftDraft("Шарф", pid, birthday.id, "", "", com.sonnik.pin.engine.GiftStatus.IDEA), now + 3)
            assertEquals("подарок только придуман — повод тот же", emptyList<Alert>(), Alerts.stale(withGift, day))
            assertEquals(listOf(occasion), Alerts.stale(Edits.setGiftStatus(withGift, giftId, com.sonnik.pin.engine.GiftStatus.BOUGHT, now + 4), day))
            val renamed = Edits.saveMoment(data, momentId, "Переехали в новую квартиру", "", day - 30, null, emptyList(), now + 3, remind = remind).first
            assertEquals(listOf(moment), Alerts.stale(renamed, day))
            // Наступил другой день — уходят все, даже если данные не менялись ни на байт.
            assertEquals(setOf(summary, occasion, moment), Alerts.stale(data, day + 1).toSet())
            assertTrue(Alerts.stale(data, day).isEmpty())
            assertEquals(3, Alerts.dropOtherDay(day + 1))
            assertTrue(Alerts.items.isEmpty())
        } finally {
            Alerts.items.clear()
        }
    }
}
