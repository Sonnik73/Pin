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
    // У задач и прочих результатов разные строки. При прокрутке Compose повторно
    // использует уже созданную строку того же типа.
    internal val taskRow: Boolean
        get() = (type == EntryType.ONE_TIME || type == EntryType.RECURRING) && status != TaskStatus.FAILED

    // Нормализованный текст считается один раз на запись, а не на каждую нажатую букву.
    internal val normTitle: String by lazy(LazyThreadSafetyMode.PUBLICATION) { Search.normalize(title) }
    internal val normRest: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        if (tags.isEmpty() && extra.isEmpty()) Search.normalize(body)
        else Search.normalize(body + " " + tags.joinToString(" ") + " " + extra)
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

    internal fun words(query: String): List<String> = normalize(query).split(' ').filter { it.isNotEmpty() }

    /** Подходит ли запрос к тексту: каждое слово запроса — начало или часть какого-то поля (без регистра, ё = е). */
    fun matchesAll(query: String, fields: List<String?>): Boolean {
        val words = words(query)
        if (words.isEmpty()) return true
        val haystack = normalize(fields.filterNotNull().joinToString(" "))
        return words.all { it in haystack }
    }

    /** Без регистра, «ё» = «е», без лишних пробелов. Один проход по строке, без регулярных выражений. */
    fun normalize(s: String): String {
        if (s.isEmpty()) return s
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

    // В большом архиве сравниваем даты напрямую, без упаковки Long в объект на каждом сравнении.
    private val byDateAndTitle = Comparator<SearchItem> { a, b ->
        val open = a.status == TaskStatus.OPEN
        if (open != (b.status == TaskStatus.OPEN)) return@Comparator if (open) -1 else 1
        val date = if (open) {
            (a.dueDay ?: Long.MAX_VALUE).compareTo(b.dueDay ?: Long.MAX_VALUE)
        } else {
            (b.doneDay ?: b.dueDay ?: Long.MIN_VALUE).compareTo(a.doneDay ?: a.dueDay ?: Long.MIN_VALUE)
        }
        if (date != 0) return@Comparator date
        if (!open && a.updatedAt != b.updatedAt) return@Comparator b.updatedAt.compareTo(a.updatedAt)
        a.normTitle.compareTo(b.normTitle)
    }

    /**
     * Отбор и порядок. Слова запроса должны найтись все (в названии, описании, тегах или [SearchItem.extra]);
     * выше — совпадения в названии, затем открытые с ближней датой, затем выполненные — сначала новые.
     * Несколько тегов или несколько состояний — запись с любым из выбранных ([SearchFilter.tags], [SearchFilter.states]).
     * Фильтр по дате ([SearchFilter.dayRange]) — запись, чей день ([SearchItem.filterDay]) лежит в периоде.
     * Просрочено — открытая задача, которая уже переезжала (её исходный день прошёл) или стоит раньше сегодня.
     */
    fun filter(items: List<SearchItem>, f: SearchFilter, today: Long, rolloversOf: (String) -> Int = { 0 }): List<SearchItem> {
        val tags = f.selectedTags.mapTo(HashSet(), ::normalize)
        val states = f.selectedStates
        val days = f.dayRange
        return ranked(items, f.query, ordered = false) { item ->
            (f.types.isEmpty() || item.type in f.types) &&
                (tags.isEmpty() || item.normTags.any(tags::contains)) &&
                (!f.importantOnly || item.priority == Priority.HIGH) &&
                (states.isEmpty() || states.any { inState(item, it, today, rolloversOf) }) &&
                (days == null || item.filterDay?.let { it in days } == true)
        }
    }

    /** При наборе меняется только текст запроса. Внутри каждой группы оставляем
     * порядок, полученный в [filter] при выборе списка, дат и состояний. */
    internal fun within(ordered: List<SearchItem>, query: String): List<SearchItem> =
        if (query.isBlank()) ordered else ranked(ordered, query, ordered = true) { true }

    private inline fun ranked(
        items: List<SearchItem>, query: String, ordered: Boolean, include: (SearchItem) -> Boolean,
    ): List<SearchItem> {
        val words = words(query)
        // Чаще всего есть всего одна группа. Пропускаем запись при первом ненайденном
        // слове, сохраняем только совпадения и сортируем внутри группы по прежним правилам.
        val groups = sortedMapOf<Int, MutableList<SearchItem>>(reverseOrder())
        records@ for (item in items) {
            if (!include(item)) continue
            var score = 0
            for (word in words) {
                if (word in item.normTitle) score++
                else if (word !in item.normRest) continue@records
            }
            groups.getOrPut(score) { ArrayList() }.add(item)
        }
        if (!ordered) for (group in groups.values) group.sortWith(byDateAndTitle)
        return if (groups.size == 1) groups.values.first() else groups.values.flatten()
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
