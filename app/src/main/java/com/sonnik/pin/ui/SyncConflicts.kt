package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.SyncConflict
import com.sonnik.pin.data.RecordMerge
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.TaskMerge
import com.sonnik.pin.data.TaskMerge.Field
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.data.PersonGender
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.tr
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** На обеих платформах решение относится только к видимому полю. Закрытие окна ничего не меняет. */
@Composable
fun SyncConflicts(
    conflicts: List<SyncConflict>,
    people: List<PersonEntity>,
    lists: List<ListEntity>,
    onResolve: (SyncConflict, Int) -> Unit,
) {
    if (conflicts.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    PinOutlinedButton(onClick = { page = 0; open = true }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(if (conflicts.any { it is RecordMerge.Conflict }) tr("Сравнить версии ({0})", conflicts.size) else tr("Сравнить версии задач ({0})", conflicts.size))
    }
    if (!open) return
    val current = page.coerceAtMost(conflicts.lastIndex)
    val conflict = conflicts[current]
    var choice by remember(conflict) { mutableIntStateOf(-1) }
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(tr("Какую версию оставить?")) },
        text = {
            key(conflict) {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (conflicts.size > 1) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            PinTextButton(onClick = { page = current - 1 }, enabled = current > 0) { Text(tr("Назад")) }
                            PinTextButton(onClick = { page = current + 1 }, enabled = current < conflicts.lastIndex) { Text(tr("Дальше")) }
                        }
                    }
                    val variants = when (conflict) {
                        is TaskMerge.Conflict -> {
                            Text(conflict.options.first().entry.title, style = MaterialTheme.typography.titleMedium)
                            Text(conflict.field.label(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primaryInk)
                            Text(tr("Оба устройства изменили это поле. Остальные изменения сохранятся при любом выборе."))
                            conflict.options.map { option ->
                                val source = when {
                                    option.writer.startsWith("w-") -> "Windows"
                                    option.writer.startsWith("a-") -> "Android"
                                    else -> "Pin"
                                }
                                val stamp = timeFormat.format(Instant.ofEpochMilli(option.at).atZone(ZoneId.systemDefault()))
                                "$source · $stamp" to conflict.field.display(option.entry, people, lists)
                            }
                        }
                        is RecordMerge.Conflict -> {
                            Text(if (conflict.person) tr("Карточка человека") else tr("Список"), style = MaterialTheme.typography.titleMedium)
                            Text(tr("Правки сделаны одновременно. Выберите, какую версию сохранить."))
                            conflict.options.map { option ->
                                val details = if (conflict.person) {
                                    listOfNotNull(Relation.title(option.relation), tr("Пол") + " · " + PersonGender.title(option.gender),
                                        option.phone, option.socialLinks, option.note).joinToString("\n")
                                } else listOf(ListColor.parse(option.color).title, tr("Порядок {0}", option.order)).joinToString(" · ")
                                option.name to details
                            }
                        }
                    }
                    Column(Modifier.selectableGroup()) {
                        variants.forEachIndexed { index, (label, value) ->
                            Row(Modifier.fillMaxWidth().selectable(choice == index, role = Role.RadioButton, onClick = { choice = index }).padding(vertical = 12.dp)) {
                                RadioButton(selected = choice == index, onClick = null, modifier = Modifier.padding(end = 12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(value.ifBlank { tr("Пусто") })
                                    if (index == 0) Text(tr("Текущая версия"), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            PinButton(enabled = choice >= 0, onClick = { onResolve(conflict, choice); choice = -1 }) { Text(tr("Сохранить")) }
        },
        dismissButton = { PinTextButton(onClick = { open = false }) { Text(tr("Позже")) } },
    )
}

private val timeFormat = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

private fun Field.label() = when (this) {
    Field.TITLE -> tr("Название")
    Field.BODY -> tr("Описание")
    Field.SCHEDULE -> tr("Срок, повтор и выполнение")
    Field.TIME -> tr("Время")
    Field.REMINDERS -> tr("Напоминания")
    Field.PRIORITY -> tr("Приоритет")
    Field.TAGS -> tr("Теги")
    Field.LIST -> tr("Список")
    Field.ASSIGNEES -> tr("Ответственные")
    Field.COMMENTS -> tr("Комментарии")
    Field.ATTACHMENTS -> tr("Вложения")
    Field.NOTE_ARCHIVE -> tr("Архив")
    Field.NOTE_PIN -> tr("Закреплено")
    Field.NOTE_FOLDER -> tr("Папка")
    Field.NOTE_TRASH -> tr("Корзина")
    Field.NOTE_TEMPLATE -> tr("Шаблон")
}

private fun Field.display(e: EntryEntity, people: List<PersonEntity>, lists: List<ListEntity>): String = when (this) {
    Field.TITLE -> e.title
    Field.BODY -> e.body
    Field.SCHEDULE -> buildList {
        add(e.dueDay?.let { RuText.dateWithYear(it) } ?: tr("Без даты"))
        e.rule?.let { add(RepeatRule.describe(it)) }
        e.originalDay?.takeIf { it != e.dueDay }?.let { add(tr("Исходный срок — {0}", RuText.dateWithYear(it))) }
        e.repeatAnchor?.let { add(tr("Начало серии — {0}", RuText.dateWithYear(it))) }
        add(when (e.entryStatus) {
            TaskStatus.DONE -> tr("Выполнено")
            TaskStatus.OPEN -> tr("В работе")
            TaskStatus.MISSED -> tr("Пропущено")
            TaskStatus.FAILED -> tr("Не выполнено")
        })
        e.completedAt?.let { add(timeFormat.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))) }
        e.completedBody?.let { add(it) }
    }.joinToString("\n")
    Field.TIME -> e.timeMinutes?.let(RuText::time).orEmpty()
    Field.REMINDERS -> e.activeReminders.joinToString(transform = Reminders::describeAdvance).ifBlank { tr("Без напоминания") }
    Field.PRIORITY -> when (Priority.ofLevel(e.priority)) {
        Priority.HIGH -> tr("Важный")
        Priority.NORMAL -> tr("Обычный")
        Priority.LOW -> tr("Низкий")
    }
    Field.TAGS -> e.tagList.joinToString { "#$it" }
    Field.LIST -> e.listId?.let { id -> lists.find { it.id == id }?.name ?: id }.orEmpty()
    Field.ASSIGNEES -> e.personIdList.joinToString { id -> people.find { it.id == id }?.name ?: id }
    Field.COMMENTS -> e.commentList.joinToString("\n") { listOfNotNull(it.item, it.text).joinToString(" — ") }
    Field.NOTE_FOLDER -> com.sonnik.pin.data.NoteDraft.of(e).let { it.icon + " " + it.folder.ifBlank { tr("Входящие") } }
    Field.NOTE_ARCHIVE, Field.NOTE_PIN, Field.NOTE_TEMPLATE, Field.NOTE_TRASH -> {
        val n = com.sonnik.pin.data.NoteDraft.of(e)
        val yes = when (this) {
            Field.NOTE_ARCHIVE -> n.archived
            Field.NOTE_PIN -> n.pinned
            Field.NOTE_TEMPLATE -> n.template
            else -> n.trashed
        }
        if (yes) tr("Да") else tr("Нет")
    }
    Field.ATTACHMENTS -> Attachments.parse(e.attachments).joinToString("\n") { it.name }
}
