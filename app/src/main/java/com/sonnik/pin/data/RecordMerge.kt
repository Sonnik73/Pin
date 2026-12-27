package com.sonnik.pin.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Общие правила для записей без версий отдельных полей. Супружеская связь имеет свои часы. */
object RecordMerge {
    private const val KEY = "pin_record_versions_v1"

    @Serializable
    data class Version(
        val name: String,
        val relation: String? = null,
        val note: String = "",
        val phone: String? = null,
        val socialLinks: String? = null,
        val color: String? = null,
        val order: Int = 0,
        val gender: String? = null,
    )

    data class Conflict(val id: String, val person: Boolean, val at: Long, val options: List<Version>) : SyncConflict

    private fun PersonEntity.fields() = Version(name, relation, note, phone, socialLinks, gender = gender)
    private fun ListEntity.fields() = Version(name, color = color, order = sortOrder)

    private fun alternatives(extra: String?, person: Boolean): List<Version> {
        if (extra?.contains(KEY) != true) return emptyList()
        val raw = MdFiles.decodeExtra(extra)[KEY] ?: return emptyList()
        return runCatching { Json.decodeFromString<List<Version>>(raw) }.getOrNull().orEmpty().filter {
            it.name.isNotBlank() && if (person) it.relation != null && it.color == null else it.color != null && it.relation == null
        }
    }

    private fun withOptions(extra: String?, alternatives: List<Version>): String? {
        val fields = MdFiles.decodeExtra(extra) - KEY
        return MdFiles.encodeExtra(if (alternatives.isEmpty()) fields else fields + (KEY to Json.encodeToString(alternatives)))
    }

    // Время совпало вплоть до миллисекунды либо обе копии ещё старого формата.
    // Детерминированный порядок нужен и для повторного импорта той же пары в обратном порядке.
    private fun tie(a: Version, b: Version, first: String?, second: String?): List<Version> {
        val person = a.relation != null
        return (listOf(a, b) + alternatives(first, person) + alternatives(second, person))
            .distinct().sortedBy { Json.encodeToString(it) }
    }

    fun person(a: PersonEntity?, b: PersonEntity): PersonEntity {
        if (a == null || a == b) return b
        val primary = when {
            a.updatedAt != b.updatedAt -> if (a.updatedAt > b.updatedAt) a else b
            a.deleted || b.deleted -> if (a.deleted) a else b
            a.fields() == b.fields() && a.extra == b.extra -> a
            else -> {
                val options = tie(a.fields(), b.fields(), a.extra, b.extra)
                val v = options.first()
                val base = if (a.fields() == v) a else b
                base.copy(name = v.name, relation = requireNotNull(v.relation), phone = v.phone,
                    socialLinks = v.socialLinks, gender = v.gender, note = v.note, extra = withOptions(base.extra, options.drop(1)))
            }
        }
        return Spouses.merge(Spouses.merge(primary, a), b)
    }

    fun list(a: ListEntity?, b: ListEntity): ListEntity {
        if (a == null || a == b) return b
        if (a.updatedAt != b.updatedAt) return if (a.updatedAt > b.updatedAt) a else b
        if (a.deleted || b.deleted) return if (a.deleted) a else b
        if (a.fields() == b.fields() && a.extra == b.extra) return a
        val options = tie(a.fields(), b.fields(), a.extra, b.extra)
        val v = options.first()
        val base = if (a.fields() == v) a else b
        return base.copy(name = v.name, color = requireNotNull(v.color), sortOrder = v.order,
            extra = withOptions(base.extra, options.drop(1)))
    }

    private fun conflict(p: PersonEntity): Conflict? {
        if (p.deleted) return null
        val old = alternatives(p.extra, true)
        if (old.isEmpty()) return null
        val options = (listOf(p.fields()) + old).distinct()
        return if (options.size > 1) Conflict(p.id, true, p.updatedAt, options) else null
    }

    private fun conflict(l: ListEntity): Conflict? {
        if (l.deleted) return null
        val old = alternatives(l.extra, false)
        if (old.isEmpty()) return null
        val options = (listOf(l.fields()) + old).distinct()
        return if (options.size > 1) Conflict(l.id, false, l.updatedAt, options) else null
    }

    fun conflicts(people: List<PersonEntity>, lists: List<ListEntity>): List<Conflict> =
        people.mapNotNull { conflict(it) } + lists.mapNotNull { conflict(it) }

    fun resolve(
        shown: Conflict, index: Int, now: Long, person: PersonEntity?, list: ListEntity?,
    ): Change? {
        val choice = shown.options.getOrNull(index) ?: return null
        if (shown.at == Long.MAX_VALUE) return null
        val at = maxOf(now, shown.at + 1)
        if (shown.person) {
            if (person == null || conflict(person) != shown) return null
            return Change().put(person.copy(name = choice.name, relation = choice.relation ?: return null,
                note = choice.note, phone = choice.phone, socialLinks = choice.socialLinks, gender = choice.gender,
                updatedAt = at, extra = withOptions(person.extra, emptyList())))
        }
        if (list == null || conflict(list) != shown) return null
        return Change().put(list.copy(name = choice.name, color = choice.color ?: return null, sortOrder = choice.order,
            updatedAt = at, extra = withOptions(list.extra, emptyList())))
    }
}

/** Убираем только ссылки на явно удалённые записи. Частичный архив может не содержать живых адресатов. */
class DeletedTargets(people: Collection<PersonEntity>, lists: Collection<ListEntity>) {
    private val deadPeople = people.filter { it.deleted }.mapTo(HashSet()) { it.id }
    private val deadLists = lists.filter { it.deleted }.mapTo(HashSet()) { it.id }
    fun detach(e: EntryEntity): EntryEntity {
        if (e.deleted) return e
        val current = if (e.listId != null && e.listId in deadLists) e.copy(listId = null) else e
        if (deadPeople.isEmpty() || current.personIdList.none { it in deadPeople }) return current
        return current.withResponsible(current.personIdList - deadPeople)
    }

    fun clean(entries: List<EntryEntity>): List<EntryEntity> =
        if (deadPeople.isEmpty() && deadLists.isEmpty()) entries else entries.map(::detach)
}
