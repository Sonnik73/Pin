package com.sonnik.pin.engine

import java.time.LocalDate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** Лента «Сегодня»: строка события разбирается на «когда», «что» и тип — как раньше разбирала её сама лента. */
class DayEventTest {
    @After
    fun russian() = Strings.setLang(Lang.RU)

    @Test
    fun `важная дата с «📍» — когда и что разделены`() {
        val moved = Moments.Entry("a", "Переехали", LocalDate.of(2025, 11, 10).toEpochDay(), remind = Moments.Remind(Moments.Every.YEAR))
        val today = LocalDate.of(2026, 11, 10).toEpochDay()
        val raw = Moments.upcomingText(today, moved, today)
        assertEquals("📍 Сегодня — Переехали: 1 год", raw)
        assertEquals(DayEvent("Сегодня", "Переехали: 1 год", DayEvent.Kind.MOMENT), DayEvent.parse(raw))
        assertEquals(DayEvent("Завтра", "Бросил курить: 3 месяца", DayEvent.Kind.MOMENT), DayEvent.parse("📍 Завтра — Бросил курить: 3 месяца"))
        // Строка собирается обратно из «когда» и «что».
        assertEquals(raw, DayEvent.parse(raw).text)
        assertEquals("📍 Через 5 дней — Свадьба: 6 лет", DayEvent("Через 5 дней", "Свадьба: 6 лет", DayEvent.Kind.MOMENT).text)
    }

    @Test
    fun `праздник с «🎉» — без «когда», оно сегодняшнее`() {
        assertEquals(DayEvent("Сегодня", "Новый год", DayEvent.Kind.HOLIDAY), DayEvent.parse("🎉 Новый год"))
        assertEquals("🎉 Новый год", DayEvent.parse("🎉 Новый год").text)
    }

    @Test
    fun `повод без эмодзи — день рождения или подарок, как различала их лента`() {
        val birthday = DayEvent("Завтра", "день рождения: Аня, 34 года", DayEvent.Kind.BIRTHDAY)
        assertEquals(birthday, DayEvent.parse("Завтра — день рождения: Аня, 34 года"))
        assertEquals(DayEvent.Kind.BIRTHDAY, DayEvent.parse("Завтра — день рождения: Аня, 30 лет — купить подарок").kind)
        assertEquals(DayEvent.Kind.GIFT, DayEvent.parse("Через 3 дня — Новый год — купить подарок").kind)
        assertEquals("Через 3 дня", DayEvent.parse("Через 3 дня — Новый год — купить подарок").whenText)
        assertEquals("Новый год — купить подарок", DayEvent.parse("Через 3 дня — Новый год — купить подарок").what)
        assertEquals("Завтра — день рождения: Аня, 34 года", birthday.text)
    }

    @Test
    fun `значки — по типу`() {
        assertEquals("📍", DayEvent.Kind.MOMENT.emoji)
        assertEquals("🎉", DayEvent.Kind.HOLIDAY.emoji)
        assertEquals("🎂", DayEvent.Kind.BIRTHDAY.emoji)
        assertEquals("🎁", DayEvent.Kind.GIFT.emoji)
    }

    @Test
    fun `по-английски тип узнаёт по слову birthday`() {
        Strings.setLang(Lang.EN)
        assertEquals(DayEvent.Kind.BIRTHDAY, DayEvent.parse("Tomorrow — birthday: Anya, 30 — buy a gift").kind)
        assertEquals(DayEvent.Kind.GIFT, DayEvent.parse("Tomorrow — New Year — buy a gift").kind)
        assertEquals("Tomorrow", DayEvent.parse("Tomorrow — birthday: Anya, 30").whenText)
        assertEquals("Today", DayEvent.parse("🎉 New Year").whenText)
    }
}
