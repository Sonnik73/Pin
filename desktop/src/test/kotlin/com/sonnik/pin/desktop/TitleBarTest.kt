package com.sonnik.pin.desktop

import org.junit.Assert.assertEquals
import org.junit.Test

/** Системная планка окна: что, когда и сколько раз она просит у рамки — вместо настоящей рамки запись в подставке. */
class TitleBarTest {
    private data class Call(val handle: Long, val dark: Boolean, val shown: Boolean)

    /** Рамка-подставка: запоминает каждый запрос. */
    private class Recording : WindowFrame {
        val calls = mutableListOf<Call>()

        override fun setDark(handle: Long, dark: Boolean, shown: Boolean) {
            calls += Call(handle, dark, shown)
        }
    }

    @Test
    fun `тёмная тема ставит тёмную планку, светлая — обычную`() {
        val frame = Recording()
        val bar = TitleBar({ 7L }, { true }, frame)
        bar.set(true)
        bar.set(false)
        assertEquals(listOf(Call(7, true, true), Call(7, false, true)), frame.calls)
    }

    @Test
    fun `одна и та же тема при пересборке окна рамку не трогает`() {
        val frame = Recording()
        val bar = TitleBar({ 7L }, { true }, frame)
        bar.set(true)
        bar.set(true)
        bar.set(true)
        assertEquals(listOf(Call(7, true, true)), frame.calls)
    }

    @Test
    fun `окно, которое ещё не показали, рамку не перерисовывает — планка тёмная с первого кадра`() {
        val frame = Recording()
        TitleBar({ 7L }, { false }, frame).set(true)
        assertEquals(listOf(Call(7, true, false)), frame.calls)
    }

    @Test
    fun `окно без рамки систему не трогает, а с появлением дескриптора планка ставится`() {
        var handle = 0L
        val frame = Recording()
        val bar = TitleBar({ handle }, { true }, frame)
        bar.set(true)
        assertEquals("без дескриптора — ни одного вызова", emptyList<Call>(), frame.calls)
        handle = 7L
        bar.set(true)
        assertEquals(listOf(Call(7, true, true)), frame.calls)
    }
}
