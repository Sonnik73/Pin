package com.sonnik.pin.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LayerStackTest {
    @Test
    fun `открытый глубже слой не кладётся вторым`() {
        val base = listOf("tag:работа", "list:дом")
        assertEquals(base + "tag:дом", layerStack(base, "tag:дом"))
        // Тег → список → снова тот же тег: возвращаемся к нему, список сверху снимается.
        assertEquals(listOf("tag:работа"), layerStack(base, "tag:работа"))
        // Уже верхний — та же стопка: состояние и прокрутка не трогаются.
        assertSame(base, layerStack(base, "list:дом"))
    }
}
