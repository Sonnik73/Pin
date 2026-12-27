package com.sonnik.pin.data

import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr

/** Ключи совпадают с полями Markdown. Значение не выводим из имени, категории или супруга. */
enum class PersonGender(val key: String) {
    MALE("male"), FEMALE("female");

    val title get() = when (this) {
        MALE -> tr("Мужской")
        FEMALE -> tr("Женский")
    }

    companion object {
        fun title(key: String?): String = entries.find { it.key == key }?.title ?: key ?: tr("Не указан")
    }
}

/** Выбранная карточка хранится по id. При ручном вводе id сбрасывается до следующего выбора. */
data class ContactDraft(
    val phone: String = "",
    val socialLinks: String = "",
    val spouseName: String = "",
    val spouseId: String? = null,
    /** Пользователь явно подтвердил разрыв именно этой пары. */
    val confirmedPreviousId: String? = null,
    val gender: String? = null,
) {
    val cleanPhone get() = phone.trim().ifBlank { null }
    val cleanSocialLinks get() = cleanLinks(socialLinks)
    val cleanName get() = RuText.nfc(spouseName).trim()

    data class Choice(val person: PersonEntity? = null, val previous: PersonEntity? = null, val problem: String? = null)

    fun match(people: List<PersonEntity>, selfId: String?, selfName: String): Choice {
        val typed = cleanName
        val target = when {
            spouseId != null -> people.firstOrNull { !it.deleted && it.id == spouseId }
                ?: return Choice(problem = tr("Карточка супруга удалена. Выберите другого человека или очистите поле."))
            typed.isEmpty() -> return Choice()
            else -> {
                Markdown.nameProblem(typed)?.let { return Choice(problem = it) }
                val matches = people.filter { !it.deleted && it.id != selfId && Markdown.sameName(it.name, typed) }
                if (matches.size > 1) return Choice(problem = tr("Есть несколько человек с таким именем. Выберите из списка."))
                if (Markdown.sameName(typed, selfName) || people.any { it.id == selfId && Markdown.sameName(it.name, typed) }) {
                    return Choice(problem = tr("Нельзя выбрать себя. Для тёзки выберите другую карточку из списка."))
                }
                matches.singleOrNull() ?: return Choice()
            }
        }
        if (target.id == selfId) return Choice(problem = tr("Нельзя выбрать себя. Для тёзки выберите другую карточку из списка."))
        val previous = target.spouseId?.takeIf { it != selfId }?.let { id -> people.find { !it.deleted && it.id == id } }
        return Choice(target, previous, if (previous != null && previous.id != confirmedPreviousId) tr("Подтвердите смену пары") else null)
    }

    companion object {
        fun cleanLinks(value: String): String? =
            value.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.distinct().joinToString("\n").ifBlank { null }

        fun of(person: PersonEntity?, people: List<PersonEntity>): ContactDraft {
            val spouse = person?.spouseId?.let { id -> people.find { !it.deleted && it.id == id } }
            return ContactDraft(person?.phone.orEmpty(), person?.socialLinks.orEmpty(), spouse?.name.orEmpty(), spouse?.id, gender = person?.gender)
        }
    }
}

/** Правки обеих сторон пары входят в один Change вместе с сохранением основной карточки. */
object Spouses {
    fun save(c: Change, book: RecordEdits.PeopleBook, id: String, draft: ContactDraft, now: Long, newId: () -> String) {
        val person = c.people.getValue(id)
        val choice = draft.match(book.live, id, person.name)
        require(choice.problem == null) { choice.problem.orEmpty() }
        val partner = choice.person ?: draft.cleanName.takeIf { it.isNotEmpty() }?.let {
            PersonEntity(newId(), it, Relation.OTHER.name, createdAt = now, updatedAt = now)
        }
        // Если менялась только пара, не перебиваем правку телефона или заметки с другого устройства.
        val before = book.person(id)
        val fields = person.copy(phone = draft.cleanPhone, socialLinks = draft.cleanSocialLinks, gender = draft.gender)
        val updated = if (before != null && fields.copy(updatedAt = before.updatedAt) == before) before else fields
        if (person.spouseId == partner?.id && (partner == null || partner.spouseId == id)) {
            c.put(updated)
            return
        }
        val former = person.spouseId?.let(book::person)?.takeIf { it.spouseId == id }
        val at = nextTime(now, person, partner, former, choice.previous)
        former?.let { c.put(it.copy(spouseId = null, spouseUpdatedAt = at)) }
        choice.previous?.let { c.put(it.copy(spouseId = null, spouseUpdatedAt = at)) }
        c.put(updated.copy(spouseId = partner?.id, spouseUpdatedAt = at))
        partner?.let { c.put(it.copy(spouseId = id, spouseUpdatedAt = at)) }
    }

    fun unlink(c: Change, person: PersonEntity, people: List<PersonEntity>, now: Long) {
        val partner = people.find { it.id == person.spouseId && it.spouseId == person.id }
        if (person.spouseId == null) return
        val at = nextTime(now, person, partner)
        c.put(c.people.getValue(person.id).copy(spouseId = null, spouseUpdatedAt = at))
        partner?.let { c.put(it.copy(spouseId = null, spouseUpdatedAt = at)) }
    }

    private fun nextTime(now: Long, vararg people: PersonEntity?): Long {
        val last = people.mapNotNull { it?.spouseUpdatedAt }.maxOrNull() ?: return now
        return maxOf(now, if (last == Long.MAX_VALUE) last else last + 1)
    }

    /** При правке пары время заметки и контактов второго человека не меняется. */
    fun merge(preferred: PersonEntity, other: PersonEntity): PersonEntity {
        val a = preferred.spouseUpdatedAt
        val b = other.spouseUpdatedAt ?: return preferred
        if (a != null && (a > b || a == b && preferred.spouseId.orEmpty() <= other.spouseId.orEmpty())) return preferred
        return preferred.copy(spouseId = other.spouseId, spouseUpdatedAt = b)
    }

    /** На разных устройствах могли выбрать разных супругов. Оставляем только взаимные ссылки живых людей.
     * Снять устаревшую связь можно и при получении только одной из двух карточек. */
    fun reconcile(people: List<PersonEntity>): List<PersonEntity> {
        if (people.none { it.spouseId != null }) return people
        val byId = people.associateBy { it.id }
        val pairs = mutableMapOf<String, String>()
        val links = people.filter { !it.deleted && it.spouseId != null && it.spouseId != it.id }
            .sortedWith(compareByDescending<PersonEntity> { it.spouseUpdatedAt }.thenBy { it.id })
        for (person in links) {
            val partner = byId[person.spouseId] ?: continue
            if (partner.deleted || person.id in pairs || partner.id in pairs) continue
            if (partner.spouseId != person.id && partner.spouseUpdatedAt != null &&
                partner.spouseUpdatedAt >= (person.spouseUpdatedAt ?: 0L)) continue
            pairs[person.id] = partner.id
            pairs[partner.id] = person.id
        }
        return people.map { person ->
            val spouse = pairs[person.id]
            if (spouse == person.spouseId) person else {
                val other = byId[spouse ?: person.spouseId]
                val at = listOfNotNull(person.spouseUpdatedAt, other?.spouseUpdatedAt).maxOrNull()
                person.copy(spouseId = spouse, spouseUpdatedAt = at)
            }
        }
    }
}

fun PersonEntity.contactSearchFields(people: Map<String, PersonEntity>): List<String?> =
    listOf(name, Relation.title(relation), note, phone, phone?.filter(Char::isDigit), socialLinks, people[spouseId]?.name)
