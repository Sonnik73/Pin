package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard

/**
 * Задачи человека — общая часть для телефона и Windows (этот файл, как Printout.kt, собирается в оба модуля): какие задачи
 * его и какие пункты чужих задач он выполняет. Ответственные за задачу — поля «человек» записи ([EntryEntity.personIdList],
 * с 1.08 их может быть несколько); пункт «- [ ] … [[Аня]]» поручен упоминанием имени в строке. Здесь записи только читают —
 * правило одно, а как их показать и распечатать, решает платформа.
 */
object Assignments {
    /**
     * Одна строка в списке человека. [owner] — он отвечает за задачу целиком ([items] пуст: показывают саму задачу);
     * иначе [items] — его пункты чужой задачи. [settled] — запись, досчитанная до сегодняшнего дня ([settledToday]): с неё
     * берут снимок и пункты, пока файл переносит другой устройство; [entry] — запись как её откроют.
     */
    class Item(val entry: EntryEntity, val owner: Boolean, val items: List<Markdown.Block.Task>, val settled: EntryEntity = entry)

    /**
     * Задачи человека по разделам «Сегодня». В каждом — тот же порядок, что и на «Сегодня»; пустой раздел не показывают.
     * Вместе — ровно то, что насчитал [of], поэтому счётчик «Задачи · N» сходится со списком.
     */
    class Sections(
        /** Перенесённые с прошлых дней — самые «зависшие» вверху. */
        val rolledOver: List<Line>,
        val today: List<Line>,
        /** Всё, что после сегодняшнего дня: окно «Сегодня» в неделю здесь не нужно, список смотрят целиком. */
        val upcoming: List<Line>,
        /** Без дня: на «Сегодня» их нет вовсе, здесь — единственное место, где их видно. */
        val undated: List<Line>,
    ) {
        /** Все строки по порядку разделов — считается один раз, вместе с разделами. */
        val all: List<Line> = rolledOver + today + upcoming + undated
        val size: Int get() = all.size
    }

    /** Строка списка: [entry] — запись, которую откроют; [task] — каким её покажет строка задачи; [items] — как у [Item]. */
    class Line(val entry: EntryEntity, val task: TaskSnapshot, val items: List<Markdown.Block.Task>)

    /**
     * Открытые задачи [person] по разделам — то же множество, что [of], разложенное правилом «Сегодня» ([TodayBoard.build]).
     * Запись, отставшая от ночного переноса (Windows читает файл, который переносит телефон), встаёт так же, как на «Сегодня»:
     * невыполненная с прошлых дней — перенесённой на сегодня, застрявшая «выполненной» периодическая — открытой на ближайший
     * повтор. Телефону с уже перенесёнными записями это ничего не меняет.
     */
    fun sections(person: PersonEntity, people: List<PersonEntity>, entries: Iterable<EntryEntity>, today: Long): Sections =
        index(people, entries, today).sections(person)

    /** Открытая задача и те, кто её выполняет: [entry] — ожившая на сегодня, [settled] — досчитанная до него ([settledToday]); [responsibles] отвечают за неё целиком, [owners] — её пункты (пункт → id человека). */
    private class Open(val entry: EntryEntity, val settled: EntryEntity, val responsibles: Set<String>, val owners: List<Pair<Markdown.Block.Task, String>>)

    /**
     * Задачи всех людей, посчитанные одним проходом по записям, — для экрана, где нужны задачи не одного человека:
     * список «Люди» со счётчиком в каждой строке, карточка и открытый рядом список. Записи читаются и разбираются
     * один раз на смену данных, [counts] и [sections] дальше только раскладывают готовое. Строит [index]; сам проход
     * отложен до первого обращения — индекс держат наготове всё окно, а нужен он, лишь пока открыты «Люди», карточка или список.
     */
    class Index internal constructor(people: List<PersonEntity>, entries: Collection<EntryEntity>, private val today: Long) {
        /** Записи по id и открытые задачи — ожившие на [today], как их читают [counts] и [sections], — с исполнителями. */
        private val ready: Pair<Map<String, EntryEntity>, List<Open>> by lazy {
            val names = Names(people)
            val stored = entries.associateBy { it.id }
            stored to stored.values.map { it.revived(today) }.filter { isOpenTask(it) }.map { e ->
                val settled = e.settledToday(today)
                Open(e, settled, e.personIdList.toSet(), itemOwners(settled, names))
            }
        }

        /** Сколько открытых задач у каждого человека (id → число) — то же, что [counts]. */
        fun counts(): Map<String, Int> {
            val counts = HashMap<String, Int>()
            for (o in ready.second) {
                val whose = HashSet<String>()
                for ((_, id) in o.owners) whose += id
                whose += o.responsibles
                for (id in whose) counts[id] = (counts[id] ?: 0) + 1
            }
            return counts
        }

        /** Открытые задачи [person] по разделам — то же, что [sections]. */
        fun sections(person: PersonEntity): Sections {
            val (stored, open) = ready
            val items = of(person, open)
            // Запись в строке — та, что в файле (её и откроют); снимок и пункты — у записи, досчитанной до сегодня (settledToday).
            val dated = items.mapNotNull { item -> Line(stored.getValue(item.entry.id), item.settled.toSnapshot() ?: return@mapNotNull null, item.items) }
            val undated = items.filter { it.settled.dueDay == null }.map { Line(stored.getValue(it.entry.id), undated(it.entry), it.items) }
            return layOut(dated, undated, today)
        }
    }

    fun index(people: List<PersonEntity>, entries: Iterable<EntryEntity>, today: Long): Index = Index(people, entries.toList(), today)

    /**
     * Снимок записи для строки задачи вне разделов «Сегодня» (поиск, «Все записи»): с днём — снимок записи, без дня —
     * строка без дня ([undated]), как в списках. Запись должна быть задачей ([isOpenTask] или выполненной): для планов
     * и праздников строка задачи её не показывает.
     */
    fun snapshotOf(e: EntryEntity): TaskSnapshot = e.toSnapshot() ?: undated(e)

    /**
     * Открытые задачи, подошедшие под [pick], по разделам «Сегодня» — правило то же, что в списке человека ([Index.sections]):
     * так показывают задачи тега и списка ([EntryList]). Открытость — у ожившей на [today] записи ([revived]:
     * застрявшая «выполненной» периодическая считается открытой, как на «Сегодня»), снимок — у досчитанной ([settledToday]);
     * строка списка несёт запись как её откроют.
     */
    fun picked(entries: Iterable<EntryEntity>, today: Long, pick: (EntryEntity) -> Boolean): Sections {
        val dated = ArrayList<Line>()
        val undated = ArrayList<Line>()
        for (e in entries) {
            // Отбор — по ожившей записи и до полного досчёта: переносы и чистый чек-лист не меняют, подошла ли задача
            // (тег и список в них не участвуют), а стоят работы — их делает только подошедшим.
            val live = e.revived(today)
            if (!isOpenTask(live) || !pick(live)) continue
            val settled = live.settledToday(today)
            val snapshot = settled.toSnapshot()
            if (snapshot == null) undated += Line(e, undated(settled), emptyList()) else dated += Line(e, snapshot, emptyList())
        }
        return layOut(dated, undated, today)
    }

    /** Разложить датированные строки по разделам «Сегодня» (порядок внутри разделов задаёт [TodayBoard.build]); задачи без даты — своим разделом в конце. */
    private fun layOut(dated: List<Line>, undated: List<Line>, today: Long): Sections {
        val board = TodayBoard.build(dated.map { it.task }, today, doneDayOf = { null }, upcomingDays = Int.MAX_VALUE)
        val lineOf = dated.associateBy { it.task.id }
        return Sections(
            rolledOver = board.rolledOver.mapNotNull { lineOf[it.id] },
            today = board.today.mapNotNull { lineOf[it.id] },
            upcoming = board.upcoming.mapNotNull { lineOf[it.id] },
            undated = undated,
        )
    }

    /**
     * Имена живых людей без регистра и «ё» → id. Такое имя носит один человек — упоминание обозначает его;
     * никого или несколько (см. [personIdFor]) — в таблице его нет.
     */
    private class Names(people: List<PersonEntity>) {
        private val ids: Map<String, String> =
            people.filter { !it.deleted }.groupBy { Search.normalize(it.name) }.filterValues { it.size == 1 }.mapValues { it.value.single().id }

        private val live = people.filterNot { it.deleted }.mapTo(hashSetOf()) { it.id }
        fun idOf(name: String): String? = if (name.startsWith("people/"))
            name.removePrefix("people/").substringBefore('#').takeIf { it in live }
        else ids[Search.normalize(name)]
    }

    /** Сортировка списка человека: день без даты — в конце, в один день раньше идёт задача с более ранним временем. */
    private fun sorted(items: List<Item>): List<Item> =
        items.sortedWith(
            compareBy({ it.entry.dueDay ?: Long.MAX_VALUE }, { it.entry.timeMinutes ?: Int.MAX_VALUE }, { -it.entry.priority }),
        )

    /**
     * Снимок задачи без дня: строке задачи нужен снимок, а дня у записи нет. Нулевой день наружу не выходит — день строки
     * пишут только в «Скоро», куда такая задача не попадает. Закрыть её из списка нельзя: у правил нет дня, к которому
     * отнести выполнение ([TaskEdits.setDone] и [TaskEdits.fail] такой записи говорят «нечего делать»), поэтому строка этого
     * раздела только открывает задачу и уносит её «на завтра».
     */
    private fun undated(e: EntryEntity): TaskSnapshot = TaskSnapshot(
        id = e.id,
        type = e.entryType,
        status = e.entryStatus,
        originalDay = 0,
        currentDay = 0,
        timeMinutes = e.timeMinutes,
        priority = e.entryPriority,
        rollovers = 0,
        createdAt = e.createdAt,
        title = e.title,
        reminders = e.activeReminders,
        snoozeUntil = e.snoozeUntil,
    )

    /** Короткая ссылка с таким именем стала бы неоднозначной или ссылкой на раздел. */
    fun needsAddress(id: String, name: String, people: List<PersonEntity>): Boolean =
        name.any { it in "#^/" } || people.any { !it.deleted && it.id != id && Markdown.sameName(it.name, name) }

    /** Для тёзок добавляем данные карточки. Номер различает даже две одинаковые подписи. */
    fun pickerLabels(people: List<PersonEntity>): Map<String, String> = buildMap {
        for (group in people.filterNot { it.deleted }.groupBy { Search.normalize(it.name) }.values) {
            if (group.size < 2) continue
            group.forEachIndexed { index, p ->
                val detail = p.phone?.takeIf { it.isNotBlank() } ?: Relation.title(p.relation)
                put(p.id, "${p.name} · $detail · №${index + 1}")
            }
        }
    }

    /** Поле выбора знает id даже для тёзок и имён со знаками разметки. */
    fun mention(person: PersonEntity): String = "people/${person.id}|${person.name}"

    /**
     * id живого человека с именем из «[[Имя]]». null — такого нет или их несколько: тогда упоминание никого не обозначает,
     * чтобы один пункт не достался двум людям с одним именем.
     */
    fun personIdFor(name: String, people: List<PersonEntity>): String? =
        if (name.startsWith("people/")) name.removePrefix("people/").substringBefore('#').takeIf { id ->
            people.any { it.id == id && !it.deleted }
        } else people.singleOrNull { !it.deleted && Markdown.sameName(it.name, name) }?.id

    /** Людей больше — выбирать приходится поиском: телефон открывает выбор с клавиатурой, Windows даёт «Поручить…» в правом щелчке. */
    const val MANY_PEOPLE = 8

    /** Имена ответственных в порядке выбора — только живых: удалённого в метках нет. */
    fun namesOf(ids: List<String>, people: List<PersonEntity>): List<String> =
        ids.mapNotNull { id -> people.firstOrNull { it.id == id && !it.deleted }?.name }

    /**
     * Кто подходит под запрос в выборе человека: по имени, по «кто это» и по заметке — без регистра, «ё» = «е», несколько слов
     * должны найтись все. Первые — те, чьё имя начинается с запроса, за ними те, у кого запрос внутри имени, затем остальные;
     * внутри группы порядок прежний. Пустой запрос — все [people] как есть.
     */
    fun find(people: List<PersonEntity>, query: String): List<PersonEntity> {
        val q = Search.normalize(query)
        if (q.isEmpty()) return people
        return people
            .map { p ->
                val name = Search.normalize(p.name)
                p to when {
                    name.startsWith(q) -> 0
                    q in name -> 1
                    else -> 2
                }
            }
            .filter { (p, _) -> Search.matchesAll(q, listOf(p.name, Relation.title(p.relation), p.note)) }
            .sortedBy { it.second }
            .map { it.first }
    }

    /** Открытые задачи [person] по датам — просроченные вверху; в один день раньше идёт задача с более ранним временем. */
    fun of(person: PersonEntity, people: List<PersonEntity>, entries: Iterable<EntryEntity>): List<Item> {
        val names = Names(people)
        return of(person, entries.filter { isOpenTask(it) }.map { Open(it, it, it.personIdList.toSet(), itemOwners(it, names)) })
    }

    private fun of(person: PersonEntity, open: List<Open>): List<Item> {
        val items = ArrayList<Item>()
        for (o in open) {
            val owner = person.id in o.responsibles
            val mine = o.owners.filter { it.second == person.id }.map { it.first }
            if (owner || mine.isNotEmpty()) items += Item(o.entry, owner, if (owner) emptyList() else mine, o.settled)
        }
        return sorted(items)
    }

    /**
     * Сколько открытых задач у каждого человека (id → число) — для строки списка «Люди»; запись читается один раз, задача
     * с несколькими ответственными считается каждому. Открытость — как в [sections]: запись, отставшую от ночного переноса,
     * считает так же, и число сходится со списком и карточкой.
     */
    fun counts(people: List<PersonEntity>, entries: Iterable<EntryEntity>, today: Long): Map<String, Int> =
        index(people, entries, today).counts()

    data class Resident(val person: PersonEntity, val open: Int, val done: Int)

    /** Снимок по текущим ответственным. Повторы считаем по журналу, пункты чужих задач — по галочкам. */
    fun courtyard(people: List<PersonEntity>, entries: List<EntryEntity>, completions: Map<String, Int>, today: Long): List<Resident> {
        val living = people.filterNot { it.deleted }
        val names = Names(living)
        val open = mutableMapOf<String, Int>()
        val done = mutableMapOf<String, Int>()
        for (e in entries) {
            if (e.entryType != EntryType.ONE_TIME && e.entryType != EntryType.RECURRING) continue
            val active = isOpenTask(e) && (e.dueDay ?: today) <= today
            val owners = e.personIdList.toSet()
            for (id in owners) {
                if (active) open[id] = open.getOrDefault(id, 0) + 1
                val count = completions[e.id] ?: if (e.entryStatus == TaskStatus.DONE) 1 else 0
                done[id] = done.getOrDefault(id, 0) + count
            }
            for ((item, id) in itemOwners(e, names)) {
                if (id in owners) continue
                if (item.checked) done[id] = done.getOrDefault(id, 0) + 1
                else if (active) open[id] = open.getOrDefault(id, 0) + 1
            }
        }
        return living.map { Resident(it, open[it.id] ?: 0, done[it.id] ?: 0) }
    }

    /** Открытая разовая или периодическая задача — не удалённая и не выключенная; планы, праздники и привычки — не задачи. */
    fun isOpenTask(e: EntryEntity): Boolean =
        !e.deleted && !e.disabled && e.entryStatus == TaskStatus.OPEN && (e.entryType == EntryType.ONE_TIME || e.entryType == EntryType.RECURRING)

    /** Пункты задачи с тем, кто их выполняет: строка чекбокса → id человека. Имён в строке может быть несколько — строка достаётся каждому. */
    private fun itemOwners(e: EntryEntity, names: Names): List<Pair<Markdown.Block.Task, String>> =
        Markdown.parse(e.body).filterIsInstance<Markdown.Block.Task>().flatMap { task ->
            task.inlines.filterIsInstance<Markdown.Inline.Mention>().mapNotNull { names.idOf(it.text) }.distinct().map { task to it }
        }
}
