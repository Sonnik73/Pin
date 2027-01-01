package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchTest {
    @Test
    fun mixedResultsKeepRelevanceDatesAndStableTies() {
        val one = SearchItem("first", EntryType.ONE_TIME, "Смета", body = "цех", dueDay = 7)
        val entries = listOf(
            one.copy(id = "body", title = "Здание", extra = "смета", dueDay = 1),
            one, one.copy(id = "second"),
            one.copy(id = "title", title = "Смета цеха", status = TaskStatus.DONE),
            one.copy(id = "earlier", dueDay = 2),
            one.copy(id = "missing", body = ""),
        )
        val filter = SearchFilter(query = " Сме  цех ")
        assertEquals(listOf("title", "earlier", "first", "second", "body"),
            Search.filter(entries, filter, 9).map { it.id })
        assertEquals("body", Search.filter(entries, SearchFilter(query = "здание"), 9).single().id)
        for (base in listOf(SearchFilter(), SearchFilter(state = SearchState.OPEN), SearchFilter(fromDay = 3))) {
            val ordered = Search.filter(entries, base, 9)
            for (query in listOf("сме", "Сме цех", "здание", "", "цех", "сме сме цех")) {
                assertEquals(Search.filter(entries, base.copy(query = query), 9), Search.within(ordered, query))
            }
        }
    }

    @Test
    fun `поиск по нескольким полям — каждое слово где-то есть`() {
        val fields = listOf("Кристина", "жена", "любит пионы", "Наушники")
        assertTrue(Search.matchesAll("крис", fields))
        assertTrue(Search.matchesAll("жена  наушн", fields))
        assertTrue(Search.matchesAll("", fields))
        assertFalse(Search.matchesAll("крис друг", fields))
        assertTrue(Search.matchesAll("Семён", listOf("семен")))
    }

    private val today = 100L
    private val items = listOf(
        SearchItem("1", EntryType.ONE_TIME, "Купить хлеб", "бородинский", listOf("дом"), dueDay = 101),
        SearchItem("2", EntryType.ONE_TIME, "Отчёт по серверам", "собрать логи", listOf("работа"), Priority.HIGH, dueDay = 100),
        SearchItem("3", EntryType.PLAN, "Съездить в Казань", tags = listOf("путешествия")),
        SearchItem("4", EntryType.GIFT, "Наушники", extra = "Аня день рождения"),
        SearchItem("5", EntryType.ONE_TIME, "Старый отчёт", status = TaskStatus.DONE, dueDay = 90),
        SearchItem("6", EntryType.ONE_TIME, "Хвост", dueDay = 99),
        SearchItem("7", EntryType.HOLIDAY, "Новый год", dueDay = 50),
    )

    private fun ids(f: SearchFilter, rollovers: Map<String, Int> = emptyMap()) =
        Search.filter(items, f, today) { rollovers[it] ?: 0 }.map { it.id }

    @Test
    fun `все задачи включают оба типа без ограничения дат и не включают другие записи`() {
        val sample = EntryType.entries.map { SearchItem(it.name, it, "Проверка", dueDay = today + 365) } + listOf(
            SearchItem("без даты", EntryType.ONE_TIME, "Покупки"),
            SearchItem("закрыта", EntryType.ONE_TIME, "Отмена", status = TaskStatus.FAILED, dueDay = today - 10),
            SearchItem("готово", EntryType.ONE_TIME, "Сделано", status = TaskStatus.DONE, dueDay = today - 1),
        )
        fun selected(choice: TaskTypeFilter) = Search.filter(sample, SearchFilter(types = choice.types), today).map { it.id }.sorted()
        val single = listOf("ONE_TIME", "без даты", "закрыта", "готово")
        assertEquals(single.sorted(), selected(TaskTypeFilter.ONE_TIME))
        assertEquals(listOf("RECURRING"), selected(TaskTypeFilter.RECURRING))
        assertEquals((single + "RECURRING").sorted(), selected(TaskTypeFilter.ALL))
    }

    @Test
    fun `быстрый выбор меняет только тип и снимается повторным нажатием`() {
        val sample = items + SearchItem("r", EntryType.RECURRING, "Ежемесячный отчёт", tags = listOf("работа"), dueDay = today + 1)
        val base = SearchFilter(query = "отчет", tag = "работа", state = SearchState.OPEN, fromDay = today, toDay = today + 1)
        var filter = base.copy(types = setOf(EntryType.PLAN, EntryType.ONE_TIME))
        fun click(choice: TaskTypeFilter): List<String> {
            filter = filter.copy(types = choice.toggle(filter.types))
            return Search.filter(sample, filter, today).map { it.id }
        }
        assertEquals(listOf("2", "r"), click(TaskTypeFilter.ALL))
        assertEquals(listOf("2"), click(TaskTypeFilter.ONE_TIME))
        assertEquals(listOf("r"), click(TaskTypeFilter.RECURRING))
        assertEquals(listOf("2", "r"), click(TaskTypeFilter.RECURRING))
        assertEquals(base, filter)
    }

    @Test
    fun `поиск по словам, ё и регистру`() {
        assertEquals(listOf("2", "5"), ids(SearchFilter(query = "ОТЧЕТ")))
        assertEquals(listOf("2"), ids(SearchFilter(query = "отчёт логи")))
        assertEquals(listOf("1"), ids(SearchFilter(query = "бородин")))
        assertEquals(listOf("4"), ids(SearchFilter(query = "аня")))
        assertEquals(listOf("3"), ids(SearchFilter(query = "путешеств")))
        assertTrue(ids(SearchFilter(query = "нет такого")).isEmpty())
    }

    @Test
    fun `в названии выше, чем в описании`() {
        val list = listOf(
            SearchItem("a", EntryType.ONE_TIME, "Позвонить", "про хлеб", dueDay = 100),
            SearchItem("b", EntryType.ONE_TIME, "Хлеб", dueDay = 105),
        )
        assertEquals(listOf("b", "a"), Search.filter(list, SearchFilter(query = "хлеб"), today).map { it.id })
    }

    @Test
    fun `фильтры`() {
        assertEquals(listOf("3"), ids(SearchFilter(types = setOf(EntryType.PLAN))))
        assertEquals(listOf("2"), ids(SearchFilter(tag = "Работа")))
        assertEquals(listOf("2"), ids(SearchFilter(importantOnly = true)))
        assertEquals(listOf("5"), ids(SearchFilter(state = SearchState.DONE)))
        assertEquals(listOf("4", "3"), ids(SearchFilter(state = SearchState.NO_DATE)))
        assertEquals(listOf("6"), ids(SearchFilter(state = SearchState.OVERDUE)))
        assertEquals(listOf("2", "6"), ids(SearchFilter(state = SearchState.OVERDUE), mapOf("2" to 1)).sorted())
        assertTrue(SearchFilter().isEmpty)
    }

    @Test
    fun `несколько тегов — запись с любым из них`() {
        // Один тег через [SearchFilter.tags] — то же, что через [SearchFilter.tag].
        assertEquals(ids(SearchFilter(tag = "работа")), ids(SearchFilter(tags = setOf("работа"))))
        assertEquals(listOf("1", "2"), ids(SearchFilter(tags = setOf("Работа", "ДОМ"))).sorted())
        assertTrue(ids(SearchFilter(tags = setOf("нет такого", "и такого"))).isEmpty())
        // С типом — пересечение: план с «путешествиями» не подходит.
        assertEquals(listOf("1"), ids(SearchFilter(types = setOf(EntryType.ONE_TIME), tags = setOf("дом", "путешествия"))))
        assertFalse(SearchFilter(tags = setOf("работа")).isEmpty)
    }

    @Test
    fun `несколько состояний — запись в любом из них`() {
        assertEquals(ids(SearchFilter(state = SearchState.DONE)), ids(SearchFilter(states = setOf(SearchState.DONE))))
        assertEquals(listOf("5", "6"), ids(SearchFilter(states = setOf(SearchState.DONE, SearchState.OVERDUE))).sorted())
        // Ни одно состояние не выбрано и «Все» — одно и то же.
        assertEquals(ids(SearchFilter()), ids(SearchFilter(states = setOf(SearchState.ALL))))
        assertTrue(SearchFilter(states = setOf(SearchState.ALL)).isEmpty)
        assertFalse(SearchFilter(states = setOf(SearchState.DONE)).isEmpty)
        // С тегом — пересечение: из записей без дня остаётся только план с тегом.
        assertEquals(listOf("3"), ids(SearchFilter(tags = setOf("дом", "путешествия"), states = setOf(SearchState.NO_DATE))))
        assertTrue(ids(SearchFilter(tags = setOf("дом", "путешествия"), states = setOf(SearchState.DONE, SearchState.OVERDUE))).isEmpty())
    }

    @Test
    fun `фильтр «Не выполнено» — закрытые кнопкой «Не получилось»`() {
        val list = listOf(
            SearchItem("1", EntryType.ONE_TIME, "Закрытая", status = TaskStatus.FAILED, dueDay = 98),
            SearchItem("2", EntryType.ONE_TIME, "Открытая", dueDay = 99),
            SearchItem("3", EntryType.ONE_TIME, "Выполненная", status = TaskStatus.DONE, dueDay = 98),
        )
        fun ids(state: SearchState) = Search.filter(list, SearchFilter(state = state), today).map { it.id }
        // Закрытая не числится ни открытой, ни просроченной, ни выполненной.
        assertEquals(listOf("1"), ids(SearchState.FAILED))
        assertEquals(listOf("2"), ids(SearchState.OPEN))
        assertEquals(listOf("2"), ids(SearchState.OVERDUE))
        assertEquals(listOf("3"), ids(SearchState.DONE))
        // А в «Все» она есть — иначе к ней не подобраться, чтобы вернуть в работу.
        assertEquals(listOf("1", "2", "3"), ids(SearchState.ALL).sorted())
        // Закрытые — вместе: и выполненные, и «Не получилось».
        assertEquals(listOf("1", "3"), Search.filter(list, SearchFilter(states = setOf(SearchState.DONE, SearchState.FAILED)), today).map { it.id }.sorted())
    }

    @Test
    fun `архив — сверху выполненное последним`() {
        val done = { id: String, day: Long?, at: Long ->
            SearchItem(id, EntryType.ONE_TIME, "Дело $id", status = TaskStatus.DONE, dueDay = 100, doneDay = day, updatedAt = at)
        }
        // Без дня выполнения (старые записи) — по дню задачи: здесь он самый ранний.
        val unknown = done("unknown", null, 0).copy(dueDay = 5)
        val items = listOf(done("old", 10, 1), done("new", 30, 5), done("mid-early", 20, 2), done("mid-late", 20, 9), unknown)
        val archive = Search.filter(items, SearchFilter(state = SearchState.DONE), today = 40)
        assertEquals(listOf("new", "mid-late", "mid-early", "old", "unknown"), archive.map { it.id })
        // Открытые по-прежнему — ближние сверху и раньше выполненных.
        val open = SearchItem("o2", EntryType.ONE_TIME, "Открыто 2", dueDay = 50)
        val open1 = SearchItem("o1", EntryType.ONE_TIME, "Открыто 1", dueDay = 45)
        assertEquals(listOf("o1", "o2", "new"), Search.filter(listOf(done("new", 30, 5), open, open1), SearchFilter(), today = 40).map { it.id })
    }

    @Test
    fun `фильтр по дате — день или период, у выполненной день выполнения, у остальных день задачи`() {
        val list = listOf(
            SearchItem("done", EntryType.ONE_TIME, "Сделано", status = TaskStatus.DONE, dueDay = 50, doneDay = 60),
            // День выполнения неизвестен (старая запись) — по дню задачи, как в порядке архива.
            SearchItem("old", EntryType.ONE_TIME, "Сделано давно", status = TaskStatus.DONE, dueDay = 20),
            SearchItem("open", EntryType.ONE_TIME, "Открыто", dueDay = 60),
            SearchItem("failed", EntryType.ONE_TIME, "Не вышло", status = TaskStatus.FAILED, dueDay = 60),
            SearchItem("later", EntryType.ONE_TIME, "Потом", dueDay = 90),
            SearchItem("plan", EntryType.PLAN, "Без даты"),
            // Дата до 1970 года (день рождения): нижняя граница «без начала» — правда без начала, а не с 1970-го.
            SearchItem("birthday", EntryType.BIRTHDAY, "День рождения", dueDay = -1800),
        )
        fun ids(from: Long?, to: Long?) = Search.filter(list, SearchFilter(fromDay = from, toDay = to), today).map { it.id }.sorted()
        // Один день — границы совпадают.
        assertEquals(listOf("done", "failed", "open"), ids(60, 60))
        // Период включителен с обеих сторон.
        assertEquals(listOf("done", "failed", "open"), ids(59, 61))
        assertEquals(listOf("done", "failed", "old", "open"), ids(20, 60))
        // Открытая граница — от дня и до дня.
        assertEquals(listOf("birthday", "old"), ids(null, 30))
        assertEquals(listOf("later"), ids(61, null))
        assertEquals(listOf("later"), ids(90, null))
        // Запись без даты под фильтр не попадает; без фильтра — все.
        assertEquals(listOf("birthday", "done", "failed", "later", "old", "open"), ids(null, 100))
        assertEquals(7, ids(null, null).size)
        // Начало позже конца — как написано: такого дня нет ни у одной записи.
        assertTrue(ids(65, 55).isEmpty())
        // С состоянием — пересечение.
        assertEquals(listOf("done"), Search.filter(list, SearchFilter(state = SearchState.DONE, fromDay = 55, toDay = 65), today).map { it.id })
        assertFalse(SearchFilter(fromDay = 60).isEmpty)
        assertFalse(SearchFilter(toDay = 60).isEmpty)
    }
}
