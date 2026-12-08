package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.RuText

/**
 * Люди для экранов задач: по имени из «[[Имя]]» найти человека и открыть его. Даёт AppRoot, а читают разметка описания
 * и карточка задачи — людям не нужно ехать через параметры каждого экрана.
 */
class PeopleLookup(private val people: List<PersonEntity>, val open: (String) -> Unit) {
    /** id живого человека с таким именем; null — такого нет или их несколько. */
    fun idOf(name: String): String? = Assignments.personIdFor(name, people)

    /** Имя человека по id — только живого; null — ответственного нет или человек удалён. */
    fun nameOf(id: String?): String? = people.firstOrNull { it.id == id && !it.deleted }?.name

    /** Кому поручена строка чекбокса [line] описания [body]; null — никому. */
    fun assignedOn(body: String, line: Int): String? =
        Markdown.parse(body).filterIsInstance<Markdown.Block.Task>().firstOrNull { it.line == line }
            ?.inlines?.filterIsInstance<Markdown.Inline.Mention>()?.firstNotNullOfOrNull { idOf(it.text) }
}

val LocalPeople = compositionLocalOf { PeopleLookup(emptyList()) {} }

/** Люди, кого можно назвать в строке описания: у тёзки имени не хватает — «[[Имя]]» не скажет, кто из двоих. */
internal fun List<PersonEntity>.mentionable(): List<PersonEntity> =
    filter { !it.deleted && Assignments.personIdFor(it.name, this) == it.id }

/** «сегодня», «завтра, 9 декабря», «пт, 5 декабря»; у периодической впереди правило повтора. */
private fun taskWhen(e: EntryEntity, today: Long): String =
    listOfNotNull(e.rule?.let { "↻ " + RepeatRule.describe(it) }, e.dueDay?.let { RuText.relativeDayWithDate(it, today) }).joinToString(" · ")

/**
 * Задачи человека в его карточке: его задачи и его пункты чужих задач, по датам. Нажатие открывает задачу.
 * Считается один раз на смену записей: [ui] приходит новым значением после каждой правки.
 */
@Composable
internal fun AssignmentsBlock(ui: PinUi, personId: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val person = ui.people.firstOrNull { it.id == personId } ?: return
    val items = remember(ui, personId) { Assignments.of(person, ui.people, ui.entries.values) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Задачи", style = MaterialTheme.typography.titleMedium)
        if (items.isEmpty()) {
            Text(
                "Задач нет. Ответственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в её описании.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        items.forEach { item ->
            val e = item.entry
            Column(Modifier.fillMaxWidth().clickable { onOpen(e.id) }.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.title.ifBlank { "Задача без названия" }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(taskWhen(e, ui.today), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                // В чужой задаче его дело — только эти пункты; отметка при них, как в описании.
                item.items.forEach { line ->
                    Text(
                        (if (line.checked) "☑ " else "☐ ") + Assignments.lineText(line.inlines, person),
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (line.checked) TextDecoration.LineThrough else null,
                        color = if (line.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }
}

/**
 * Выбор человека: кто выполняет строку описания или кто ответственный за задачу. Сверху строка поиска — по имени, «кто это» и
 * заметке; «без человека» стоит первым при любом запросе.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PersonPickerDialog(
    people: List<PersonEntity>,
    title: String,
    selected: String?,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
    /** Название варианта «без человека»; null — обязательно выбрать кого-то. */
    none: String? = "Никто",
) {
    val listed = people.mentionable()
    AlertDialog(
        onDismissRequest = onDismiss,
        // Окно, получив фокус, отдаёт его первому доступному элементу из левого верхнего угла. Пусть это будет заголовок,
        // а не строка поиска: при малом числе людей клавиатура не открывается сама.
        title = { Text(title, Modifier.focusable()) },
        text = {
            // Живёт, пока окно открыто: каждый раз начинают с пустого запроса.
            var query by remember { mutableStateOf("") }
            val found = Assignments.find(listed, query)
            // Людей много — клавиатура открывается сама: листать такое число дольше, чем набрать две буквы.
            val focus = remember { FocusRequester() }
            if (listed.size > Assignments.MANY_PEOPLE) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Имя, кто это, заметка", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Очистить") }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                // Людей может быть много — список прокручивается.
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        none?.let { label -> FilterChip(selected = selected == null, onClick = { onPick(null) }, label = { Text(label) }) }
                        found.forEach { p -> FilterChip(selected = selected == p.id, onClick = { onPick(p.id) }, label = { Text(p.name) }) }
                    }
                    if (found.isEmpty()) {
                        Text("Никого не нашлось", modifier = Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
