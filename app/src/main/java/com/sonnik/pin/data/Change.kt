package com.sonnik.pin.data

// Что меняет одна операция — общий контракт правил (TaskEdits, RecordEdits) для телефона и Windows: файл собирается в оба модуля.
/**
 * Что меняет одна операция. Правило только вычисляет это, а применяет платформа: телефон — в транзакции Room,
 * Windows — в памяти. Порядок применения: записи, люди и списки, затем снятые события журнала, затем новые.
 */
class Change {
    /** Вставить или заменить: id → запись (задача, день рождения, подарок, план…). */
    val entries = LinkedHashMap<String, EntryEntity>()

    /** Вставить или заменить: id → человек. */
    val people = LinkedHashMap<String, PersonEntity>()

    /** Вставить или заменить: id → список (проект). */
    val lists = LinkedHashMap<String, ListEntity>()

    /** Снятые события журнала — уходят; их «надгробия» уже лежат в [added]. */
    val removed = ArrayList<JournalEntity>()

    /** Новые события журнала. */
    val added = ArrayList<JournalEntity>()

    val isEmpty: Boolean get() = entries.isEmpty() && people.isEmpty() && lists.isEmpty() && removed.isEmpty() && added.isEmpty()
}

internal fun Change.put(e: EntryEntity): Change {
    entries[e.id] = e
    return this
}

internal fun Change.put(p: PersonEntity): Change {
    people[p.id] = p
    return this
}

internal fun Change.put(l: ListEntity): Change {
    lists[l.id] = l
    return this
}

internal fun Change.add(e: JournalEntity): Change {
    added += e
    return this
}

/** Влить другое изменение: цепочка правил копится в один набор. */
internal fun Change.absorb(o: Change): Change {
    entries.putAll(o.entries)
    people.putAll(o.people)
    lists.putAll(o.lists)
    removed.addAll(o.removed)
    added.addAll(o.added)
    return this
}

/**
 * Снять событие журнала так, чтобы снятие доехало до других устройств (см. [JournalEvent.removed]):
 * оно уходит, вместо него — «надгробие».
 */
internal fun Change.removeEvent(e: JournalEntity): Change {
    removed += e
    return add(e.copy(id = 0, event = JournalEvent.removed(e.event), onTime = false))
}
