package com.sonnik.pin.data

/**
 * Какие задачи показывают строками «Сегодня», кроме задач человека: тега («#работа») или списка («Дом»). Правило общее
 * для телефона и Windows (этот файл, как Assignments.kt, собирается в оба модуля): открытые задачи, подошедшие под
 * условие, по разделам «Сегодня» ([Assignments.picked]); как их показать — решает платформа.
 */
data class EntryList(val kind: Kind, val id: String) {
    enum class Kind { TAG, LIST }

    /**
     * Заголовок списка: у тега — с решёткой, у списка — имя ([listName]). Имени нет, только если список удалили, пока
     * его смотрели, — тогда так и написано.
     */
    fun title(listName: String?): String = when (kind) {
        Kind.TAG -> "#$id"
        Kind.LIST -> listName ?: "удалённый список"
    }

    /** Открытые задачи этого тега (списка) по разделам «Сегодня»: и день без даты — своим разделом, как у человека. */
    fun sections(entries: Collection<EntryEntity>, today: Long): Assignments.Sections = when (kind) {
        Kind.TAG -> Assignments.picked(entries, today) { id in it.tagList }
        Kind.LIST -> Assignments.picked(entries, today) { it.listId == id }
    }

    companion object {
        /** «tag:<метка>» или «list:<id>» — так список хранят в сохраняемом состоянии экрана. */
        fun encode(list: EntryList): String = "${list.kind.name.lowercase()}:${list.id}"

        fun decode(code: String): EntryList? {
            val kind = Kind.entries.firstOrNull { it.name.lowercase() == code.substringBefore(':') } ?: return null
            val id = code.substringAfter(':')
            return if (id.isEmpty()) null else EntryList(kind, id)
        }
    }
}
