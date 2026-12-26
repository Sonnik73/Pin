package com.sonnik.pin.desktop

import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.EntryType
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Окно правки простояло открытым через ночь. Запись за ночь перенесена на сегодня, а в окне — поля с открытия. Раньше сохранение
 * несло дату текстом с открытия окна: разовая задача уезжала обратно на вчерашний день («перенесено 1 раз», событие ROLLED за
 * вчера), периодической возвращались галочки прошлого повтора, а сам перенос окно принимало за правку с другого устройства.
 * Теперь нетронутое поле следует записи на сегодня ([settledBase], [draftDay]); правленное — как записал человек.
 */
class EditorOvernightTest {
    private val opened = LocalDate.of(2026, 12, 13).toEpochDay()
    private val morning = opened + 1
    private val t0 = 1_780_000_000_000L

    private fun oneTime() =
        EntryEntity(id = "a", type = EntryType.ONE_TIME.name, title = "Отнести посылку", dueDay = opened, originalDay = opened, createdAt = t0, updatedAt = t0)

    private fun daily() = EntryEntity(
        id = "r", type = EntryType.RECURRING.name, title = "Отчёт", dueDay = opened, originalDay = opened,
        body = "- [x] собрать цифры\n- [ ] отправить", repeatRule = "daily", repeatAnchor = opened, createdAt = t0, updatedAt = t0,
    )

    private fun data(vararg entries: EntryEntity) = PinData(entries.toList(), emptyList(), emptyList(), emptyList(), emptyMap())

    /** Что было в окне вечером 13-го: черновик записи на день открытия. */
    private fun evening(e: EntryEntity) = Edits.draftOf(e, opened)

    /** Запись утром: перенесена ночным переносом (тот же расчёт, что и у телефона). */
    private fun afterNight(e: EntryEntity) = Edits.rolled(e, morning)

    /** База черновика наутро: запись с открытия, приведённая к сегодняшнему дню. */
    private fun morningBase(e: EntryEntity) = settledBase(e, evening(e), opened, morning)

    /** Как было: черновик с датой текстом с открытия окна, сохранённый наутро, возвращает задачу на день открытия — новым планом. */
    @Test
    fun `дата с открытия окна уводила разовую задачу на вчерашний день`() {
        val saved = Edits.update(data(afterNight(oneTime())), "a", evening(oneTime()).copy(moveReason = "Старый черновик"), morning, t0 + 1).byId["a"]!!
        assertEquals("задача вернулась на день открытия окна", opened, saved.dueDay)
        assertEquals("исходный день и счётчик переносов — как у нового плана", 0, saved.rollovers)
    }

    /** Нетронутая дата следует записи на сегодня: задача остаётся перенесённой, поле при этом показывает сегодняшний день. */
    @Test
    fun `нетронутая дата следует записи на сегодня`() {
        val base = morningBase(oneTime())
        assertEquals(morning, base.day)
        assertEquals(
            "поле не трогали — день из записи, а не из текста поля",
            morning,
            draftDay(edited = false, dateText = DateText.format(opened), settled = base, today = morning),
        )
        for (stored in listOf(afterNight(oneTime()), oneTime())) {
            // Второй случай — файл ещё не дошёл от телефона с переносом: окно и без него не тянет задачу назад.
            val saved = Edits.update(data(stored), "a", base, morning, t0 + 1).byId["a"]!!
            assertEquals(morning, saved.dueDay)
            assertEquals(opened, saved.originalDay)
            assertEquals("перенос не посчитан вторым лишним разом", 1, saved.rollovers)
            assertEquals(stored.updatedAt, saved.updatedAt)
            assertEquals(stored.reminders, saved.reminders)
            assertTrue(saved.activeReminders.isEmpty())
        }
    }

    /** Дату меняли — сохраняется то, что записали: это новый план. Опечатка — ошибка, а не тихо день из записи. */
    @Test
    fun `дату меняли — сохраняется как записано`() {
        val base = morningBase(oneTime())
        val chosen = draftDay(edited = true, dateText = DateText.format(morning + 3), settled = base, today = morning)
        assertEquals(morning + 3, chosen)
        assertNull("опечатка в дате — не дата", draftDay(edited = true, dateText = "32.13", settled = base, today = morning))
        val saved = Edits.update(data(afterNight(oneTime())), "a", base.copy(day = chosen!!, moveReason = "Нужны данные"), morning, t0 + 1).byId["a"]!!
        assertEquals(morning + 3, saved.dueDay)
    }

    /** Нетронутое описание периодической задачи следует новому повтору — с чистым списком, а не с галочками вчерашнего. */
    @Test
    fun `нетронутое описание периодической следует новому повтору`() {
        val clean = "- [ ] собрать цифры\n- [ ] отправить"
        // Как было: описание с открытия окна, сохранённое наутро, возвращало галочку прошлого повтора в новый.
        val stale = Edits.update(data(afterNight(daily())), "r", evening(daily()), morning, t0 + 1).byId["r"]!!
        assertTrue("в описании осталась галочка прошлого повтора: ${stale.body}", "[x]" in stale.body)
        val base = morningBase(daily())
        assertEquals(clean, base.body)
        val saved = Edits.update(data(afterNight(daily())), "r", base, morning, t0 + 1).byId["r"]!!
        assertEquals(clean, saved.body)
        assertEquals("повтор не начат заново", afterNight(daily()).dueDay, saved.dueDay)
    }

    /** Время и правило повтора ночной перенос не меняет — они и берутся как раньше; день периодической — её якорь, а не дата в поле. */
    @Test
    fun `время и повтор ночной перенос не меняет`() {
        val weekly = oneTime().copy(type = EntryType.RECURRING.name, timeMinutes = 18 * 60 + 30, repeatRule = "weekly sat", repeatAnchor = opened)
        val base = morningBase(weekly)
        assertEquals(evening(weekly).timeMinutes, base.timeMinutes)
        assertEquals(evening(weekly).repeat, base.repeat)
        assertEquals(opened, base.day)
        assertEquals("в тот же день база та же, что и черновик с открытия", evening(oneTime()), settledBase(oneTime(), evening(oneTime()), opened, opened))
    }

    /** Ночной перенос — не правка с другого устройства: окно не спрашивает наутро, записывать ли поверх. Настоящая правка — спрашивает. */
    @Test
    fun `ночной перенос не считается правкой с другого устройства`() {
        val fromWindow = Edits.rolled(oneTime(), opened)
        assertTrue("до исправления перенос выглядел чужой правкой", changedOutside(fromWindow, afterNight(oneTime())))
        for (stored in listOf(afterNight(oneTime()), oneTime())) {
            assertFalse("окно спросило бы, записывать ли поверх переноса", changedOutside(Edits.rolled(fromWindow, morning), Edits.rolled(stored, morning)))
        }
        assertTrue("правка названия с телефона не замечена", changedOutside(Edits.rolled(fromWindow, morning), Edits.rolled(afterNight(oneTime()).copy(title = "Другое"), morning)))
        val dailyOpened = Edits.rolled(daily(), opened)
        assertFalse("новый повтор с чистым списком выглядел чужой правкой", changedOutside(Edits.rolled(dailyOpened, morning), Edits.rolled(afterNight(daily()), morning)))
    }

    /** Новая задача, открытая на «сегодня», наутро относится к новому «сегодня»; открытая на другой день — остаётся на нём. */
    @Test
    fun `новая задача следует сегодняшнему дню, только если окно открыли на сегодня`() {
        val fresh = Draft(title = "", day = opened)
        assertEquals(morning, settledBase(null, fresh, opened, morning).day)
        assertEquals(opened + 5, settledBase(null, fresh.copy(day = opened + 5), opened, morning).day)
        assertEquals("до полуночи — день открытия", opened, settledBase(null, fresh, opened, opened).day)
    }
}
