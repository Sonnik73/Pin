package com.sonnik.pin.data

import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Matrix
import com.sonnik.pin.engine.MatrixItem
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr

/**
 * Какие задачи показывают строками «Сегодня», кроме задач человека: тега («#работа»), списка («Дом»), квадранта матрицы
 * («Сделать сейчас») или дня календаря. Правило общее для телефона и Windows (этот файл, как Assignments.kt, собирается
 * в оба модуля): что попадает в список — здесь, как его показать — решает платформа.
 *
 * Тег и список раскладываются по разделам «Сегодня» ([sections]): открытым задачам в них нужен порядок дней. Квадрант и
 * день — списки без разделов ([rows]): их порядок задают матрица и календарь.
 *
 * [settled] — запись, поставленная на сегодня ([EntryEntity.settledToday]): Windows читает файл, который переносит
 * телефон, и её записи отстают; на телефоне записи уже перенесены, и его не передают.
 */
data class EntryList(val kind: Kind, val id: String) {
    enum class Kind { TAG, LIST, DAY, QUADRANT }

    /** Строка списка без разделов: [projected] — будущий повтор периодической задачи в дне календаря, его отметить нельзя. */
    class Row(val line: Assignments.Line, val projected: Boolean = false)

    /** День списка ([Kind.DAY]): у остальных видов его не спрашивают. */
    val day: Long get() = id.toLong()

    /**
     * Заголовок списка: у тега — с решёткой, у списка — имя ([listName]), у дня — «Среда, 11 декабря», у квадранта —
     * название поля матрицы. Имени списка нет, только если список удалили, пока его смотрели, — тогда так и написано.
     */
    fun title(listName: String?): String = when (kind) {
        Kind.TAG -> "#$id"
        Kind.LIST -> listName ?: tr("удалённый список")
        Kind.DAY -> RuText.headline(day)
        Kind.QUADRANT -> quadrant().title
    }

    /** Открытые задачи этого тега (списка) по разделам «Сегодня»: и день без даты — своим разделом, как у человека. */
    fun sections(entries: Collection<EntryEntity>, today: Long): Assignments.Sections = when (kind) {
        Kind.TAG -> Assignments.picked(entries, today) { id in it.tagList }
        Kind.LIST -> Assignments.picked(entries, today) { it.listId == id }
        // День и квадрант — списки без разделов, их строки даёт [rows].
        Kind.DAY, Kind.QUADRANT -> Assignments.Sections(emptyList(), emptyList(), emptyList(), emptyList())
    }

    /**
     * Строки списка без разделов: квадрант матрицы и день календаря — в том порядке, как их показывает матрица и календарь.
     * День — при каждой строке: список не разделён по дням. Тег и список раскладывает [sections]. [plansOn] — считать ли
     * планы в квадранте (выключатель «Планы» на телефоне).
     */
    fun rows(entries: Collection<EntryEntity>, today: Long, plansOn: Boolean = true, settled: (EntryEntity) -> EntryEntity = { it }): List<Row> = when (kind) {
        Kind.QUADRANT -> matrixRows(entries, today, plansOn, settled)
        Kind.DAY -> dayRows(entries, settled)
        Kind.TAG, Kind.LIST -> emptyList()
    }

    /** Квадрант матрицы: задачи и планы поля в порядке матрицы — сначала не выполненные, затем по дню, переносам и времени. */
    private fun matrixRows(entries: Collection<EntryEntity>, today: Long, plansOn: Boolean, settled: (EntryEntity) -> EntryEntity): List<Row> {
        val live = entries.associate { it.id to settled(it) }
        val items = matrixItems(live.values, today).filter { plansOn || it.type != EntryType.PLAN }
        val stored = entries.associateBy { it.id }
        return Matrix.build(items, today).getValue(quadrant()).mapNotNull { item ->
            stored[item.id]?.let { Row(Assignments.Line(it, Assignments.snapshotOf(live.getValue(it.id)), emptyList())) }
        }
    }

    /** День календаря: задачи, стоящие на этом дне, затем будущие повторы периодических задач на него — оба, как в панели дня, по важности и времени. */
    private fun dayRows(entries: Collection<EntryEntity>, settled: (EntryEntity) -> EntryEntity): List<Row> {
        val open = ArrayList<Row>()
        val projected = ArrayList<Row>()
        for (placed in openByDay(entries, day, day) { Assignments.isOpenTask(settled(it)) }[day].orEmpty()) {
            val snapshot = Assignments.snapshotOf(settled(placed.entry))
            if (placed.projected) {
                // Повтор ещё не начался: у него нет ни переносов, ни своего описания — строка только показывает его в этот день.
                val occurrence = snapshot.copy(originalDay = day, currentDay = day, rollovers = 0)
                projected += Row(Assignments.Line(placed.entry, occurrence, emptyList()), projected = true)
            } else {
                open += Row(Assignments.Line(placed.entry, snapshot, emptyList()))
            }
        }
        val order = compareByDescending<Row> { it.line.entry.priority }.thenBy { it.line.entry.timeMinutes ?: Int.MAX_VALUE }.thenBy { it.line.entry.id }
        return open.sortedWith(order) + projected.sortedWith(order)
    }

    private fun quadrant(): Quadrant = Quadrant.entries.first { it.name == id }

    companion object {
        /** «tag:<метка>», «list:<id>», «day:<день>» или «quadrant:<поле>» — так список хранят в сохраняемом состоянии экрана. */
        fun encode(list: EntryList): String = "${list.kind.name.lowercase()}:${list.id}"

        /** Номер дня или название поля матрицы в [code]; не день и не поле — null, такой слой не открывают. */
        fun decode(code: String): EntryList? {
            val kind = Kind.entries.firstOrNull { it.name.lowercase() == code.substringBefore(':') } ?: return null
            val id = code.substringAfter(':')
            return when {
                id.isEmpty() -> null
                kind == Kind.DAY && id.toLongOrNull() == null -> null
                kind == Kind.QUADRANT && Quadrant.entries.none { it.name == id } -> null
                else -> EntryList(kind, id)
            }
        }
    }
}

/**
 * Записи для матрицы — то, что раскладывается по квадрантам: открытые задачи с днём и планы. Выполненная сегодня остаётся
 * на месте до конца дня, чтобы случайную отметку легко было снять. [entries] — записи, уже поставленные на сегодня
 * (Windows досчитывает перенос, телефон читает перенесённые).
 */
fun matrixItems(entries: Collection<EntryEntity>, today: Long): List<MatrixItem> = entries
    .filter { !it.deleted && !it.disabled && (it.entryStatus == TaskStatus.OPEN || (it.entryStatus == TaskStatus.DONE && it.completedDay == today)) }
    .filter {
        when (it.entryType) {
            EntryType.ONE_TIME, EntryType.RECURRING -> it.dueDay != null
            EntryType.PLAN -> true
            else -> false
        }
    }
    .map { MatrixItem(it.id, it.entryType, it.dueDay, it.entryPriority, it.rollovers, it.timeMinutes, done = it.entryStatus == TaskStatus.DONE) }

/** Открытая запись в дне календаря: [projected] — придёт в этот день будущим повтором периодической задачи, отметить её нельзя. */
class Placed(val entry: EntryEntity, val projected: Boolean)

/**
 * Что стоит в каждом дне календаря от [from] до [to]: открытая запись — на своём дне, а периодическая — ещё и будущими
 * повторами (начиная со следующего за текущим). Одно правило для панели дня и для списка задач дня ([EntryList.rows]):
 * счётчик «Задачи · N» сходится со списком. [pick] отбирает записи — панель берёт все с днём, список задач только задачи.
 */
fun openByDay(entries: Iterable<EntryEntity>, from: Long, to: Long, pick: (EntryEntity) -> Boolean = { true }): Map<Long, List<Placed>> {
    val result = HashMap<Long, MutableList<Placed>>()
    fun add(day: Long, placed: Placed) {
        if (day in from..to) result.getOrPut(day) { ArrayList() } += placed
    }
    for (entry in entries) {
        if (entry.disabled || entry.deleted || entry.entryStatus != TaskStatus.OPEN) continue
        val due = entry.dueDay ?: continue
        if (!pick(entry)) continue
        add(due, Placed(entry, projected = false))
        val schedule = entry.schedule ?: continue
        val start = maxOf(entry.originalDay ?: due, due)
        for (d in RepeatRule.occurrences(schedule.rule, schedule.anchor, maxOf(start + 1, from), to)) add(d, Placed(entry, projected = true))
    }
    return result
}
