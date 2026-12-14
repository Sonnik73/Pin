package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Test

class ShareTextTest {
    @Test
    fun `тема и ссылка`() {
        assertEquals(
            SharedTask("Как выбрать электромотоцикл", "https://habr.com/ru/articles/1/"),
            ShareText.parse("Как выбрать электромотоцикл", "https://habr.com/ru/articles/1/"),
        )
    }

    @Test
    fun `текст со ссылкой без темы`() {
        assertEquals(
            SharedTask("завтра купить фильтр", "смотри тут\nhttps://ozon.ru/t/abc"),
            ShareText.parse(null, "завтра купить фильтр\nсмотри тут https://ozon.ru/t/abc."),
        )
    }

    @Test
    fun `тема повторена первой строкой текста, ссылка с заглавной схемы`() {
        // Тема письма и первая строка текста совпадают — в описании название задачи не повторяется.
        assertEquals(
            SharedTask("Заголовок", "https://ya.ru"),
            ShareText.parse("Заголовок", "Заголовок\nhttps://ya.ru"),
        )
        assertEquals(
            SharedTask("Заголовок", "Первая строка\nhttps://ya.ru"),
            ShareText.parse("Заголовок", "Первая строка https://ya.ru"),
        )
        // «HTTPS://» — тоже ссылка, а не часть заголовка.
        assertEquals(SharedTask("Посмотреть: ya.ru", "HTTPS://ya.ru"), ShareText.parse("", "HTTPS://ya.ru"))
    }

    @Test
    fun `только ссылка и только текст`() {
        assertEquals(SharedTask("Посмотреть: youtube.com", "https://www.youtube.com/watch?v=1"), ShareText.parse("", "https://www.youtube.com/watch?v=1"))
        assertEquals(SharedTask("Позвонить в сервис", ""), ShareText.parse(null, "  Позвонить в сервис  "))
        assertEquals(SharedTask("", ""), ShareText.parse(null, null))
    }
}
