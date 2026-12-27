package com.sonnik.pin.engine

/** Запись для поиска — без Room. [extra] — дополнительный текст для поиска (имя человека, повод). */
data class SearchItem(
    val id: String,
    val type: EntryType,
    val title: String,
    val body: String = "",
    val tags: List<String> = emptyList(),
    val priority: Priority = Priority.NORMAL,
    val status: TaskStatus = TaskStatus.OPEN,
    val dueDay: Long? = null,
    val extra: String = "",
    /** Когда выполнено (логический день), для порядка в архиве; null — не выполнено или неизвестно. */
    val doneDay: Long? = null,
    /** Время последней правки — чтобы в один день выше было сделанное позже. */
    val updatedAt: Long = 0,
) {
    // Нормализованный текст считается один раз на запись, а не на каждую нажатую букву.
    internal val normTitle: String by lazy(LazyThreadSafetyMode.PUBLICATION) { Search.normalize(title) }
    internal val normRest: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        Search.normalize(body + " " + tags.joinToString(" ") + " " + extra)
    }
    internal val normTags: List<String> by lazy(LazyThreadSafetyMode.PUBLICATION) { tags.map(Search::normalize) }

    /**
     * День, по которому запись попадает под фильтр по дате ([SearchFilter.fromDay], [SearchFilter.toDay]): у выполненной — день
     * выполнения (неизвестен — день задачи, как в порядке архива), у остальных — день задачи. null — даты нет, под фильтр не попадает.
     */
    val filterDay: Long? get() = if (status == TaskStatus.DONE) doneDay ?: dueDay else dueDay
}

/** Состояние для фильтра «Все записи». */
enum class SearchState {
    ALL,
    OPEN,
    OVERDUE,
    NO_DATE,
    DONE,
    /** Закрытые кнопкой «Не получилось выполнить» — только здесь и в «Все». */
    FAILED;

    /** Название фильтра — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            ALL -> tr("Все")
            OPEN -> tr("Открытые")
            OVERDUE -> tr("Просрочено")
            NO_DATE -> tr("Без даты")
            DONE -> tr("Выполнено")
            FAILED -> tr("Не выполнено")
        }
}

/** Быстрый выбор типа в поиске. Пустой набор типов оставляет все записи, включая планы и заметки. */
enum class TaskTypeFilter(val types: Set<EntryType>) {
    ALL(setOf(EntryType.ONE_TIME, EntryType.RECURRING)),
    ONE_TIME(setOf(EntryType.ONE_TIME)),
    RECURRING(setOf(EntryType.RECURRING));

    val title: String
        get() = when (this) {
            ALL -> tr("Все задачи")
            ONE_TIME -> tr("Разовые")
            RECURRING -> tr("Периодические")
        }

    /** Повторное нажатие снимает только фильтр типа. */
    fun toggle(current: Set<EntryType>): Set<EntryType> = if (current == types) emptySet() else types
}

data class SearchFilter(
    val query: String = "",
    val types: Set<EntryType> = emptySet(),
    val tag: String? = null,
    val importantOnly: Boolean = false,
    val state: SearchState = SearchState.ALL,
    /** Несколько тегов — запись с любым из них. Выбран один — достаточно [tag]. */
    val tags: Set<String> = emptySet(),
    /** Несколько состояний — запись в любом из них. Выбрано одно — достаточно [state]; «Все» ничего не отбирает. */
    val states: Set<SearchState> = emptySet(),
    /** Фильтр по дате — день или период, включительно: [fromDay] и [toDay] — логические дни, пустая граница открыта.
     *  Запись сравнивается по [SearchItem.filterDay]. */
    val fromDay: Long? = null,
    val toDay: Long? = null,
) {
    /** Выбранные теги — несколько или один; пусто — тег не выбран. */
    val selectedTags: Set<String> get() = if (tags.isEmpty()) setOfNotNull(tag) else tags

    /** Выбранные состояния — несколько или одно, без «Все»; пусто — все записи. */
    val selectedStates: Set<SearchState> get() = (if (states.isEmpty()) setOf(state) else states).filter { it != SearchState.ALL }.toSet()

    /** Период фильтра по дате или null — дату не выбирали. Начало позже конца — как написано: такого дня нет ни у одной записи. */
    val dayRange: LongRange? get() = if (fromDay == null && toDay == null) null else (fromDay ?: Long.MIN_VALUE)..(toDay ?: Long.MAX_VALUE)

    val isEmpty: Boolean get() =
        query.isBlank() && types.isEmpty() && selectedTags.isEmpty() && !importantOnly && selectedStates.isEmpty() && fromDay == null && toDay == null
}

object Search {
    val otherFilterTypes = listOf(EntryType.PLAN, EntryType.NOTE, EntryType.MOMENT, EntryType.BIRTHDAY, EntryType.GIFT, EntryType.HOLIDAY)

    /** Подходит ли запрос к тексту: каждое слово запроса — начало или часть какого-то поля (без регистра, ё = е). */
    fun matchesAll(query: String, fields: List<String?>): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val haystack = normalize(fields.filterNotNull().joinToString(" "))
        return words.all { it in haystack }
    }

    /** Без регистра, «ё» = «е», без лишних пробелов. Один проход по строке, без регулярных выражений. */
    fun normalize(s: String): String {
        val out = StringBuilder(s.length)
        var space = false
        for (ch in s) {
            if (ch.isWhitespace()) {
                space = out.isNotEmpty()
                continue
            }
            if (space) {
                out.append(' ')
                space = false
            }
            out.append(if (ch == 'ё' || ch == 'Ё') 'е' else ch.lowercaseChar())
        }
        return out.toString()
    }

    /**
     * Отбор и порядок. Слова запроса должны найтись все (в названии, описании, тегах или [SearchItem.extra]);
     * выше — совпадения в названии, затем открытые с ближней датой, затем выполненные — сначала новые.
     * Несколько тегов или несколько состояний — запись с любым из выбранных ([SearchFilter.tags], [SearchFilter.states]).
     * Фильтр по дате ([SearchFilter.dayRange]) — запись, чей день ([SearchItem.filterDay]) лежит в периоде.
     * Просрочено — открытая задача, которая уже переезжала (её исходный день прошёл) или стоит раньше сегодня.
     */
    fun filter(items: List<SearchItem>, f: SearchFilter, today: Long, rolloversOf: (String) -> Int = { 0 }): List<SearchItem> {
        val words = normalize(f.query).split(' ').filter { it.isNotEmpty() }
        val tags = f.selectedTags.mapTo(HashSet(), ::normalize)
        val states = f.selectedStates
        val days = f.dayRange
        return items.asSequence()
            .filter { f.types.isEmpty() || it.type in f.types }
            .filter { tags.isEmpty() || it.normTags.any(tags::contains) }
            .filter { !f.importantOnly || it.priority == Priority.HIGH }
            .filter { item -> states.isEmpty() || states.any { inState(item, it, today, rolloversOf) } }
            .filter { days == null || it.filterDay?.let { day -> day in days } == true }
            .map { item ->
                if (words.isEmpty()) return@map Triple(item, 0, 0)
                val title = item.normTitle
                val inTitle = words.count { it in title }
                val inRest = if (inTitle == words.size) 0 else words.count { it !in title && it in item.normRest }
                Triple(item, inTitle, inTitle + inRest)
            }
            .filter { (_, _, found) -> found == words.size }
            .sortedWith(
                compareByDescending<Triple<SearchItem, Int, Int>> { it.second }
                    .thenBy { if (it.first.status == TaskStatus.OPEN) 0 else 1 }
                    // Открытые — ближние даты выше; выполненные (архив) — сверху сделанные последними.
                    .thenBy { if (it.first.status == TaskStatus.OPEN) it.first.dueDay ?: Long.MAX_VALUE else -(it.first.doneDay ?: it.first.dueDay ?: Long.MIN_VALUE + 1) }
                    .thenBy { if (it.first.status == TaskStatus.OPEN) 0L else -it.first.updatedAt }
                    .thenBy { it.first.normTitle },
            )
            .map { it.first }
            .toList()
    }

    /** Подходит ли запись под состояние фильтра: открытая, выполненная, закрытая как «Не получилось», без дня или просроченная. */
    private fun inState(item: SearchItem, state: SearchState, today: Long, rolloversOf: (String) -> Int): Boolean = when (state) {
        SearchState.ALL -> true
        SearchState.OPEN -> item.status == TaskStatus.OPEN && item.type != EntryType.MOMENT && item.type != EntryType.NOTE
        SearchState.DONE -> item.status == TaskStatus.DONE && item.type != EntryType.MOMENT
        SearchState.FAILED -> item.status == TaskStatus.FAILED
        SearchState.NO_DATE -> item.dueDay == null
        SearchState.OVERDUE -> item.status == TaskStatus.OPEN && item.dueDay != null &&
            item.type != EntryType.HOLIDAY && item.type != EntryType.MOMENT && (item.dueDay < today || rolloversOf(item.id) > 0)
    }

    fun typeTitle(type: EntryType): String = when (type) {
        EntryType.ONE_TIME -> tr("Задачи")
        EntryType.RECURRING -> tr("Повторы")
        EntryType.BIRTHDAY -> tr("Дни рождения")
        EntryType.HOLIDAY -> tr("Праздники")
        EntryType.PLAN -> tr("Планы")
        EntryType.GIFT -> tr("Подарки")
        EntryType.HABIT -> tr("Привычки")
        EntryType.MOMENT -> tr("Важные даты")
        EntryType.NOTE -> tr("Заметки")
    }
}
