package com.sonnik.pin.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

/** Решение об уборке мусора в фоне ([IdleTrim]) на монотонных секундах: один вызов [IdleTrim.tick] — одна секунда. */
class MemoryTrimTest {
    private val second = 1_000L

    /**
     * Прожить [script] — по «положение на столько-то секунд». [activity] — секунды, на которых данные загрузились
     * или поменялись. Вернул секунды (от старта), на которых решено убирать мусор.
     */
    private fun trims(vararg script: Pair<Away, Int>, activity: Set<Int> = emptySet()): List<Int> {
        val trim = IdleTrim()
        val found = mutableListOf<Int>()
        var changes = 0L
        var second0 = 0
        for ((away, duration) in script) repeat(duration) {
            second0++
            if (second0 in activity) changes++
            if (trim.tick(second0 * second, away, changes)) found += second0
        }
        return found
    }

    @Test
    fun `в трее или свёрнуто — через двадцать секунд и один раз, пока ничего не менялось`() {
        assertEquals(listOf(21), trims(Away.HIDDEN to 3_600))
    }

    @Test
    fun `загрузка или правка в фоне — ещё одна уборка, но не чаще раза в пять минут`() {
        assertEquals(listOf(21, 321), trims(Away.HIDDEN to 400, activity = setOf(30, 100, 322)))
    }

    @Test
    fun `открытое, но без фокуса, окно не трогают десять минут`() {
        assertEquals(emptyList<Int>(), trims(Away.UNFOCUSED to 600))
        assertEquals(listOf(601), trims(Away.UNFOCUSED to 660))
    }

    @Test
    fun `к окну вернулись — отсчёт фона начинается заново`() {
        // Десять секунд в трее, секунда в окне — и снова в трей: двадцать секунд считают с 12-й, а не с первой.
        assertEquals(listOf(32), trims(Away.HIDDEN to 10, Away.WORKING to 1, Away.HIDDEN to 25))
    }

    @Test
    fun `после работы в окне мусор убирается снова, даже если данные не менялись`() {
        // Данные не менялись, но в окне работали. Второй раз в трее двадцать секунд прошли на 47-й секунде, однако
        // от уборки на 21-й не прошло пяти минут: уборку не пропускают, а делают, как только пауза кончится.
        assertEquals(listOf(21), trims(Away.HIDDEN to 25, Away.WORKING to 1, Away.HIDDEN to 294))
        assertEquals(listOf(21, 321), trims(Away.HIDDEN to 25, Away.WORKING to 1, Away.HIDDEN to 295))
    }

    @Test
    fun `из трея — в открытое окно без фокуса, десять минут считают с начала`() {
        // Прошлой уборки хватило: пока в фоне ничего не поменялось, снова убирать нечего.
        assertEquals(listOf(21), trims(Away.HIDDEN to 25, Away.UNFOCUSED to 700))
        // Файл пришёлся на время в трее — после десяти минут без фокуса, а не сразу.
        assertEquals(listOf(21, 626), trims(Away.HIDDEN to 25, Away.UNFOCUSED to 700, activity = setOf(24)))
    }

    @Test
    fun `пока в окне работают, мусор не убирают`() {
        assertEquals(emptyList<Int>(), trims(Away.WORKING to 3_600, activity = setOf(10, 20, 30)))
    }

    @Test
    fun `окно без фокуса свернули или развернули — считают по новому положению`() {
        // Открытое без фокуса окно свернули: двадцать секунд с момента сворачивания, а не десять минут с начала.
        assertEquals(listOf(26), trims(Away.UNFOCUSED to 5, Away.HIDDEN to 30))
        // Из трея развернули, но фокус не пришёл: десять минут с момента разворачивания.
        assertEquals(listOf(606), trims(Away.HIDDEN to 5, Away.UNFOCUSED to 700))
    }

    @Test
    fun `карточки напоминаний на экране — как окно без фокуса, даже когда само окно в трее`() {
        assertEquals(Away.HIDDEN, awayOf(hidden = true, cards = false, focused = false))
        assertEquals(Away.UNFOCUSED, awayOf(hidden = true, cards = true, focused = false))
        assertEquals(Away.UNFOCUSED, awayOf(hidden = false, cards = false, focused = false))
        assertEquals(Away.WORKING, awayOf(hidden = false, cards = false, focused = true))
        // В окне работают (оно в фокусе), а карточка висит в углу: это работа, а не «десять минут без участия» — иначе
        // посреди набора текста могла пойти уборка мусора.
        assertEquals(Away.WORKING, awayOf(hidden = false, cards = true, focused = true))
    }

    @Test
    fun `с карточками и окном в фокусе мусор не убирают, каким бы долгим ни был сеанс`() {
        assertEquals(emptyList<Int>(), trims(Away.WORKING to 3_600))
        // Карточку закрыли, окно ушло в трей: двадцать секунд — и уборка.
        assertEquals(listOf(3_621), trims(Away.WORKING to 3_600, Away.HIDDEN to 30))
    }
}
