package com.sonnik.pin.desktop

import com.sonnik.pin.data.ReviewAction
import androidx.compose.runtime.staticCompositionLocalOf
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.SearchState

/** Что открыть в окне правки: [id] = null — новая задача на [day]. */
data class EditTarget(val id: String?, val day: Long)

/** Действия с задачами из любых экранов; по умолчанию ничего не делают (снимки экранов). */
data class Actions(
    val duplicate: ((com.sonnik.pin.data.TaskDraft) -> Unit)? = null,
    val toggle: (EntryEntity, Boolean) -> Unit = { _, _ -> },
    val open: (EntryEntity) -> Unit = {},
    val add: (Long) -> Unit = {},
    val quickAdd: (QuickDraft) -> Unit = {},
    /** Перенести на день (на завтра, на дату). */
    val reschedule: (EntryEntity, Long, Int?, String) -> Unit = { _, _, _, _ -> },
    val toPlans: (EntryEntity) -> Unit = {},
    val skip: (EntryEntity) -> Unit = {},
    /** «Не получилось выполнить»: разовая закрывается «Не выполнено», у периодической закрывается только сегодняшний повтор. */
    val fail: (EntryEntity) -> Unit = {},
    val delete: (EntryEntity) -> Unit = {},
    /** Отметить пункт «- [ ]» в описании прямо в строке задачи. */
    val setBody: (EntryEntity, String) -> Unit = { _, _ -> },
    val toggleHabit: (String, Long) -> Unit = { _, _ -> },
    /** Открыть разбор перенесённых. */
    val review: () -> Unit = {},
    val reviewTask: (EntryEntity, ReviewAction) -> Unit = { _, _ -> },
    /** Перейти в поиск с нужным состоянием (архив — «Выполнено»). */
    val search: (SearchState) -> Unit = {},
    /** Запустить фокус-таймер по задаче. */
    val focus: (EntryEntity) -> Unit = {},
    /** Распечатать задачу на принтере. */
    val print: (EntryEntity) -> Unit = {},
    /** Люди (живые) — чтобы разметка описания узнала «[[Имя]]»; читаются на момент показа. */
    val people: () -> List<PersonEntity> = { emptyList() },
    /** Открыть человека — «Люди», его карточка. */
    val openPerson: (String) -> Unit = {},
    /** Открыть задачи тега («#работа»), списка («Дом»), квадранта матрицы или дня календаря строками «Сегодня» — окном списка. */
    val openEntryList: (EntryList) -> Unit = {},
    /** Сделать задачу (план) важной или обычной — звёздочка в матрице и в списке её квадранта. */
    val setImportant: (EntryEntity, Boolean) -> Unit = { _, _ -> },
    /** Распечатать открытые задачи человека — лист, который вручают на бумаге. */
    val printPerson: (String) -> Unit = {},
    /**
     * Добавить комментарий: текст; текст подпункта (null — к задаче целиком); день повтора периодической задачи
     * (null — её текущий повтор).
     */
    val addComment: (EntryEntity, String, String?, Long?) -> Unit = { _, _, _, _ -> },
    /** Удалить комментарий задачи — какой именно, знает экран (у каждого повтора свои). */
    val deleteComment: (EntryEntity, com.sonnik.pin.engine.TaskComment) -> Unit = { _, _ -> },
)

val LocalActions = staticCompositionLocalOf { Actions() }
