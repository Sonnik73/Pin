package com.sonnik.pin.desktop

import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr

/** Выбрать файл (окно Windows). */
internal fun pickFile(title: String): java.io.File? {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.LOAD).apply { isVisible = true }
    return dialog.file?.let { java.io.File(dialog.directory, it) }
}

/** Куда сохранить файл (окно Windows); расширение .zip дописывается, если его нет. */
internal fun saveFile(title: String, name: String): java.io.File? {
    val dialog = java.awt.FileDialog(null as java.awt.Frame?, title, java.awt.FileDialog.SAVE).apply {
        file = name
        listOf(java.io.File(System.getProperty("user.home"), "Downloads"), java.io.File(System.getProperty("user.home")))
            .firstOrNull { it.isDirectory }?.let { directory = it.path }
        isVisible = true
    }
    var chosen = dialog.file ?: return null
    if (!chosen.endsWith(".zip", ignoreCase = true)) chosen += ".zip"
    return java.io.File(dialog.directory, chosen)
}

internal fun personLine(p: com.sonnik.pin.engine.SharedPerson): String = listOfNotNull(
    p.month?.let { m -> p.day?.let { d -> "🎂 " + (p.year?.let { RuText.dayMonthYear(d, m, it) } ?: RuText.dayMonth(d, m)) } },
    p.relation.takeIf { it.isNotBlank() }?.let { Relation.title(it) },
    p.note.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** Предпросмотр импорта: кто новый, кому допишется день рождения, кто уже есть; галочками — кого добавить. */
@Composable
internal fun ImportPeopleContent(
    data: PinData,
    parsed: com.sonnik.pin.engine.BirthdayText.Result,
    onImport: (List<com.sonnik.pin.engine.SharedPerson>) -> Unit,
    onClose: () -> Unit,
) {
    val plan = remember(parsed) { com.sonnik.pin.engine.PeopleImport.plan(Edits.peopleBirthdays(data), parsed.people) }
    var chosen by remember(parsed) { mutableStateOf(plan.indices.filter { plan[it].second != com.sonnik.pin.engine.ImportAction.SKIP }.toSet()) }
    DialogBody(
        buttons = {
            PinTextButton(onClick = { chosen = plan.indices.filter { plan[it].second != com.sonnik.pin.engine.ImportAction.SKIP }.toSet() }) { Text(tr("Выбрать всех")) }
            PinTextButton(onClick = { chosen = emptySet() }) { Text(tr("Снять все")) }
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            PinButton(enabled = chosen.isNotEmpty(), onClick = { onImport(chosen.sorted().map { plan[it].first }) }) { Text(tr("Добавить {0}", chosen.size)) }
        },
    ) {
        Hint(tr("В файле: {0}. Свои данные не перезаписываются: у тех, кто уже есть, добавится только день рождения, если его не было.", plan.size))
        if (parsed.skipped.isNotEmpty()) Hint(tr("Строки без даты пропущены: {0}", parsed.skipped.joinToString(", ")))
        plan.forEachIndexed { i, (p, action) ->
            val skip = action == com.sonnik.pin.engine.ImportAction.SKIP
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(
                    checked = i in chosen,
                    enabled = !skip,
                    onCheckedChange = { on -> chosen = if (on) chosen + i else chosen - i },
                )
                Column(Modifier.weight(1f)) {
                    Text(p.name, color = if (skip) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface)
                    val line = personLine(p)
                    if (line.isNotEmpty()) Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    action.title,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (skip) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

/** «Поделиться людьми»: выбрать, кого отправить, и сохранить .zip (его можно переслать в Telegram). */
@Composable
internal fun SharePeopleContent(data: PinData, onSave: (Set<String>) -> Unit, onClose: () -> Unit) {
    val people = data.people.filter { !it.deleted }.sortedBy { it.name }
    var chosen by remember { mutableStateOf(people.map { it.id }.toSet()) }
    var query by remember { mutableStateOf("") }
    DialogBody(
        buttons = {
            PinTextButton(onClick = { chosen = people.map { it.id }.toSet() }) { Text(tr("Всех")) }
            PinTextButton(onClick = { chosen = emptySet() }) { Text(tr("Никого")) }
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            PinButton(enabled = chosen.isNotEmpty(), onClick = { onSave(chosen) }) { Text(tr("Сохранить .zip ({0})", chosen.size)) }
        },
    ) {
        Hint(tr("Уйдут имя, категория, заметка и день рождения. Задачи и подарки не передаются."))
        OutlinedTextField(query, { query = it }, placeholder = { Text(tr("Поиск по имени")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        people.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.forEach { p ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Checkbox(checked = p.id in chosen, onCheckedChange = { on -> chosen = if (on) chosen + p.id else chosen - p.id })
                Text(p.name, modifier = Modifier.weight(1f))
                Edits.birthdayOf(data, p.id)?.let { b -> Text("🎂 " + RuText.dayMonth(b.day, b.month), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}
