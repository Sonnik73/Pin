package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.TaskStatus

/**
 * Задачи человека — общая часть для телефона и Windows (этот файл, как Printout.kt, собирается в оба модуля): какие задачи
 * его и какие пункты чужих задач он выполняет. Ответственные за задачу — поля «человек» записи ([EntryEntity.personIdList],
 * с 1.08 их может быть несколько); пункт «- [ ] … [[Аня]]» поручен упоминанием имени в строке. Здесь записи только читают —
 * правило одно, а как их показать и распечатать, решает платформа.
 */
object Assignments {
    /**
     * Одна строка в списке человека. [owner] — он отвечает за задачу целиком ([items] пуст: показывают саму задачу);
     * иначе [items] — его пункты чужой задачи.
     */
    class Item(val entry: EntryEntity, val owner: Boolean, val items: List<Markdown.Block.Task>)

    /**
     * id живого человека с именем из «[[Имя]]». null — такого нет или их несколько: тогда упоминание никого не обозначает,
     * чтобы один пункт не достался двум людям с одним именем.
     */
    fun personIdFor(name: String, people: List<PersonEntity>): String? =
        people.filter { !it.deleted && Markdown.sameName(it.name, name) }.singleOrNull()?.id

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
        val items = ArrayList<Item>()
        for (e in entries) {
            if (!isOpenTask(e)) continue
            val owner = person.id in e.personIdList
            val mine = itemOwners(e, people).filter { it.second == person.id }.map { it.first }
            if (owner || mine.isNotEmpty()) items += Item(e, owner, if (owner) emptyList() else mine)
        }
        return items.sortedWith(
            compareBy({ it.entry.dueDay ?: Long.MAX_VALUE }, { it.entry.timeMinutes ?: Int.MAX_VALUE }, { -it.entry.priority }),
        )
    }

    /** Сколько открытых задач у каждого человека (id → число) — для строки списка «Люди»; запись читается один раз, задача с несколькими ответственными считается каждому. */
    fun counts(people: List<PersonEntity>, entries: Iterable<EntryEntity>): Map<String, Int> {
        val counts = HashMap<String, Int>()
        for (e in entries) {
            if (!isOpenTask(e)) continue
            val whose = itemOwners(e, people).map { it.second }.toMutableSet()
            whose += e.personIdList
            for (id in whose) counts[id] = (counts[id] ?: 0) + 1
        }
        return counts
    }

    /** Текст пункта для списка человека: своё имя не повторяется, а с кем он делает пункт — в скобках («Прибраться (ещё Мама)»). */
    fun lineText(inlines: List<Markdown.Inline>, person: PersonEntity): String {
        val with = inlines.filterIsInstance<Markdown.Inline.Mention>().map { it.text.trim() }.filterNot { Markdown.sameName(it, person.name) }.distinct()
        val text = inlines.filterNot { it is Markdown.Inline.Mention }.joinToString("") { it.text }.trim()
        return text + (if (with.isEmpty()) "" else " (ещё ${with.joinToString(", ")})")
    }

    private fun isOpenTask(e: EntryEntity): Boolean =
        !e.deleted && !e.disabled && e.entryStatus == TaskStatus.OPEN && (e.entryType == EntryType.ONE_TIME || e.entryType == EntryType.RECURRING)

    /** Пункты задачи с тем, кто их выполняет: строка чекбокса → id человека. Имён в строке может быть несколько — строка достаётся каждому. */
    private fun itemOwners(e: EntryEntity, people: List<PersonEntity>): List<Pair<Markdown.Block.Task, String>> =
        Markdown.parse(e.body).filterIsInstance<Markdown.Block.Task>().flatMap { task ->
            task.inlines.filterIsInstance<Markdown.Inline.Mention>().mapNotNull { personIdFor(it.text, people) }.distinct().map { task to it }
        }
}
