package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.PinOutlinedButton
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.tr

/**
 * Кнопка с выбором человека. Над списком — строка поиска (по имени, «кто это», заметке): курсор в ней с открытия, Enter —
 * первый найденный. [none] — вариант «без человека» (название и действие), стоит первым при любом запросе.
 */
@Composable
internal fun PeopleChoice(
    current: String,
    people: List<PersonEntity>,
    none: Pair<String, () -> Unit>? = null,
    onPick: (PersonEntity) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        PinOutlinedButton(onClick = { open = true }) { Text("$current  ▾") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Живёт, пока список открыт: каждый раз начинают с пустого запроса.
            var query by remember { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val found = remember(people, query) { Assignments.find(people, query) }
            val labels = remember(people) { Assignments.pickerLabels(people) }
            // Ширина строки — как у самого широкого пункта меню: список не меняет ширину, пока печатают.
            PersonSearchLine(
                query, { query = it }, focus,
                onEnter = { found.firstOrNull()?.let { onPick(it); open = false } },
                modifier = Modifier.width(280.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            none?.let { (label, pick) -> DropdownMenuItem(text = { Text(label) }, onClick = { pick(); open = false }) }
            if (found.isEmpty()) {
                Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
                    Text(tr("Никого не нашлось"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            found.forEach { p -> DropdownMenuItem(text = { Text(labels[p.id] ?: p.name) }, onClick = { onPick(p); open = false }) }
        }
    }
}

/**
 * Кнопка «Ответственные»: их можно назначить несколько. У отмеченных в меню — галочка, и меню не закрывается, пока
 * отмечают; «Не задано» снимает все отметки, «Готово» применяет и закрывает (шаг в сторону или Esc — не применяет).
 */
@Composable
internal fun PeopleChoiceMulti(current: List<PersonEntity>, people: List<PersonEntity>, onChange: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // Отметки — черновик: применяются кнопкой «Готово», при новом открытии начинаются с текущих.
    var chosen by remember { mutableStateOf(current.map { it.id }) }
    Box {
        PinOutlinedButton(onClick = { chosen = current.map { it.id }; open = true }) {
            Text((if (current.isEmpty()) tr("Не задано") else "👤 " + current.joinToString(", ") { it.name }) + "  ▾")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            // Живёт, пока список открыт: каждый раз начинают с пустого запроса.
            var query by remember { mutableStateOf("") }
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            val found = remember(people, query) { Assignments.find(people, query) }
            val labels = remember(people) { Assignments.pickerLabels(people) }
            // Отметить или снять — и вернуть курсор в строку поиска: пункт меню забирает фокус себе.
            fun toggle(id: String) {
                chosen = if (id in chosen) chosen - id else chosen + id
                focus.requestFocus()
            }
            PersonSearchLine(
                query, { query = it }, focus,
                onEnter = { found.firstOrNull()?.let { toggle(it.id) } },
                modifier = Modifier.width(280.dp).padding(horizontal = 12.dp, vertical = 4.dp),
            )
            DropdownMenuItem(text = { Text(tr("Не задано")) }, onClick = { chosen = emptyList(); focus.requestFocus() })
            if (found.isEmpty()) {
                Box(Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp)) {
                    Text(tr("Никого не нашлось"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // Отмеченные — с галочкой в отдельном столбце: имена стоят в одну линию.
            found.forEach { p ->
                val checked = p.id in chosen
                DropdownMenuItem(text = { Text(labels[p.id] ?: p.name) }, onClick = { toggle(p.id) }, leadingIcon = { if (checked) Text("✓") })
            }
            HorizontalDivider()
            DropdownMenuItem(text = { Text(tr("Готово")) }, onClick = { onChange(chosen); open = false })
        }
    }
}

/**
 * Строка поиска человека. Enter с непустым запросом — [onEnter] (первый найденный), с пустым — ничего; стрелки не уводят
 * курсор из строки: остальное под ней выбирают мышью.
 */
@Composable
private fun PersonSearchLine(query: String, onQuery: (String) -> Unit, focus: FocusRequester, onEnter: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(tr("Имя, кто это, заметка"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        // Очистил — и дальше пиши: у кнопки ✕ фокус забирает себе, возвращаем его строке.
        trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery(""); focus.requestFocus() }) { Text("✕") } },
        singleLine = true,
        textStyle = fieldTextStyle,
        modifier = modifier.focusRequester(focus).onPreviewKeyEvent { e ->
            when {
                e.type != KeyEventType.KeyDown -> false
                e.key == Key.Enter || e.key == Key.NumPadEnter -> {
                    if (query.isNotEmpty()) onEnter()
                    true
                }
                e.key == Key.DirectionUp || e.key == Key.DirectionDown -> true
                else -> false
            }
        },
    )
}

/** Окно «Поручить…»: выбор человека с поиском для строки описания, когда людей много и меню правого щелчка было бы длинным. */
@Composable
internal fun PersonPickerDialog(people: List<PersonEntity>, onClose: () -> Unit, onPick: (String) -> Unit) {
    EditDialog(tr("Кому поручить строку"), 560, topic = HelpTopic.ASSIGN, onClose = onClose) {
        // Живёт, пока окно открыто: каждый раз начинают с пустого запроса.
        var query by remember { mutableStateOf("") }
        val focus = remember { FocusRequester() }
        // Курсор — в строке поиска с открытия: можно сразу набирать.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
        val found = remember(people, query) { Assignments.find(people, query) }
        val labels = remember(people) { Assignments.pickerLabels(people) }
        DialogBody(
            buttons = {
                Spacer(Modifier.weight(1f))
                PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            },
        ) {
            PersonSearchLine(query, { query = it }, focus, onEnter = { found.firstOrNull()?.let { onPick(Assignments.mention(it)); onClose() } }, Modifier.fillMaxWidth())
            if (found.isEmpty()) Hint(tr("Никого не нашлось"))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                found.forEach { p -> PickRow("👤 ${labels[p.id] ?: p.name}") { onPick(Assignments.mention(p)); onClose() } }
            }
        }
    }
}

/** Строка выбора в окне «Поручить…»: нажатие — поручить этому. */
@Composable
private fun PickRow(label: String, onPick: () -> Unit) {
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onPick).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}
