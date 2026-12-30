package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.PopupProperties
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.engine.Occasions
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.PersonGender
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.tr
import java.net.URI

private val contactSaver = listSaver<ContactDraft, String>(
    save = { listOf(it.phone, it.socialLinks, it.spouseName, it.spouseId.orEmpty(), it.confirmedPreviousId.orEmpty(), it.gender.orEmpty()) },
    restore = { ContactDraft(it[0], it[1], it[2], it[3].ifEmpty { null }, it[4].ifEmpty { null }, it.getOrNull(5)?.ifEmpty { null }) },
)

@Composable
internal fun PersonPhoneLine(phone: String?) {
    val number = phone?.trim() ?: return
    if (number.isEmpty()) return
    Text(number, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
internal fun rememberContacts(person: PersonEntity?, people: List<PersonEntity>): MutableState<ContactDraft> =
    rememberSaveable(person?.id, stateSaver = contactSaver) { mutableStateOf(ContactDraft.of(person, people)) }

/** Открываем из карточки только обычные веб-адреса, в том числе из чужого архива. */
internal fun socialUrl(text: String): String? {
    val url = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() || uri.userInfo != null) return null
    return url
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContactFields(
    people: List<PersonEntity>, selfId: String?, draft: ContactDraft, choice: ContactDraft.Choice,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    dial: ((String) -> Unit)? = null,
    onChange: (ContactDraft) -> Unit,
) {
    var menu by remember(selfId) { mutableStateOf(false) }
    var searching by rememberSaveable(selfId) { mutableStateOf(false) }
    val candidates = remember(people, selfId) {
        people.filter { !it.deleted && it.id != selfId }.sortedBy { Search.normalize(it.name) }
    }
    val shown = remember(candidates, menu, draft.spouseName) {
        if (menu) candidates.filter { Search.matchesAll(draft.spouseName, listOf(it.name)) } else emptyList()
    }
    fun select(person: PersonEntity?) {
        onChange(draft.copy(spouseName = person?.name.orEmpty(), spouseId = person?.id, confirmedPreviousId = null))
        menu = false
        searching = false
    }

    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            draft.spouseName, { text ->
                onChange(draft.copy(spouseName = text, spouseId = null, confirmedPreviousId = null))
                menu = text.isNotBlank()
            },
            label = { Text(tr("Супруг или супруга")) },
            placeholder = { Text(tr("Введите имя или нажмите на лупу"), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            isError = choice.problem != null && choice.previous == null,
            singleLine = true,
            textStyle = textStyle,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            trailingIcon = {
                Row {
                    if (draft.spouseName.isNotEmpty()) IconButton(onClick = { select(null) }) {
                        Icon(Icons.Default.Clear, tr("Убрать супруга"))
                    }
                    IconButton(enabled = candidates.isNotEmpty(), onClick = { menu = false; searching = true }) {
                        Icon(Icons.Default.Search, tr("Найти супруга"))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownMenu(
            expanded = menu && shown.isNotEmpty(), onDismissRequest = { menu = false },
            properties = PopupProperties(focusable = false),
            modifier = Modifier.heightIn(max = 260.dp).widthIn(min = 240.dp, max = 340.dp),
        ) {
            shown.forEach { p ->
                DropdownMenuItem(text = { SpouseRow(p) }, onClick = { select(p) })
            }
        }
    }
    if (searching) {
        Dialog(onDismissRequest = { searching = false }) {
            SpouseSearch(candidates, textStyle, onClose = { searching = false }, onPick = ::select)
        }
    }
    when {
        choice.previous != null -> Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                checked = draft.confirmedPreviousId == choice.previous.id,
                onCheckedChange = { onChange(draft.copy(confirmedPreviousId = if (it) choice.previous.id else null)) },
            )
            Text(tr("Разъединить пару «{0}» и «{1}» при сохранении", choice.person?.name, choice.previous.name), style = MaterialTheme.typography.bodySmall)
        }
        choice.problem != null -> Text(choice.problem, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        draft.cleanName.isNotEmpty() -> Text(
            if (choice.person == null) tr("Pin создаст карточку «{0}» и свяжет обе карточки", draft.cleanName)
            else tr("Связь будет указана в обеих карточках"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Text(tr("Пол"), style = MaterialTheme.typography.labelLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (gender in listOf(null) + PersonGender.entries) {
                val key = gender?.key
                PinFilterChip(draft.gender == key, { onChange(draft.copy(gender = key)) },
                    { Text(PersonGender.title(key)) })
            }
        }
    }

    ContactActions(draft, dial, textStyle, onChange)
}

@Composable
internal fun PersonOverview(
    person: PersonEntity, contacts: ContactDraft, birthday: RecordEdits.Birthday?, reminder: String, today: Long,
    dial: ((String) -> Unit)? = null,
) {
    Column {
        Text(person.name, style = MaterialTheme.typography.headlineSmall)
        if (person.relation.isNotBlank()) Text(Relation.title(person.relation), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    ContactActions(contacts, dial)
    contacts.gender?.takeIf { it.isNotBlank() }?.let { PersonDetail(tr("Пол"), PersonGender.title(it)) }
    PersonDetail(tr("Супруг или супруга"), contacts.cleanName)
    if (birthday != null) {
        val date = RuText.formatDayMonth(birthday.day, birthday.month, birthday.year)
        val next = Occasions.nextBirthdayText(birthday.month, birthday.day, birthday.year, today)
        PersonDetail(tr("День рождения"), "$date\n$next")
        PersonDetail(tr("Напомнить за, дней"), reminder)
    }
}

@Composable
internal fun PersonDetail(label: String, value: String) {
    if (value.isBlank()) return
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value.trim())
    }
}

@Composable
private fun ContactActions(
    draft: ContactDraft, dial: ((String) -> Unit)?,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge, onChange: ((ContactDraft) -> Unit)? = null,
) {
    val clipboard = LocalClipboardManager.current
    val browser = LocalUriHandler.current
    var notice by remember(draft) { mutableStateOf<String?>(null) }
    val phoneAction: @Composable (String) -> Unit = { number ->
        PinTextButton(onClick = {
            notice = if (dial != null) {
                runCatching { dial(number) }.exceptionOrNull()?.let { tr("Не удалось открыть набор номера") }
            } else {
                runCatching { clipboard.setText(AnnotatedString(number)) }.fold({ tr("Текст скопирован") }, { tr("Не удалось скопировать текст") })
            }
        }) { Text(if (dial != null) tr("Набрать") else tr("Копировать")) }
    }
    if (onChange == null) {
        draft.cleanPhone?.let { number ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(number, Modifier.weight(1f), style = textStyle)
                phoneAction(number)
            }
        }
    } else {
        OutlinedTextField(
            draft.phone, { onChange(draft.copy(phone = it)) },
            label = { Text(tr("Номер телефона")) }, singleLine = true, textStyle = textStyle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            trailingIcon = draft.cleanPhone?.let { number -> {
                phoneAction(number)
            } },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            draft.socialLinks, { onChange(draft.copy(socialLinks = it)) },
            label = { Text(tr("Ссылки на соцсети")) },
            supportingText = { Text(tr("Каждая ссылка с новой строки")) },
            textStyle = textStyle, maxLines = 5, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    draft.cleanSocialLinks?.lines()?.forEach { line ->
        val url = socialUrl(line)
        if (url != null) {
            PinTextButton(onClick = {
                notice = runCatching { browser.openUri(url) }.exceptionOrNull()?.let { tr("Не удалось открыть ссылку") }
            }) { Text("↗ $line") }
        } else if (onChange == null) Text(line)
    }
    notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}

/** Номер ищем по цифрам независимо от оформления, имя — по всем словам в любом порядке. */
internal fun findSpouses(candidates: List<PersonEntity>, query: String): List<PersonEntity> {
    val q = Search.normalize(query)
    if (q.isEmpty()) return candidates
    val digits = q.filter(Char::isDigit)
    val phone = digits.isNotEmpty() && q.all { it.isDigit() || it in "+-() " }
    return candidates.filter { p ->
        Search.matchesAll(q, listOf(p.name)) || (phone && digits in p.phone.orEmpty().filter(Char::isDigit))
    }.sortedBy { !Search.normalize(it.name).startsWith(q) }
}

/** Поисковый запрос не меняет карточку и не создаёт нового человека при сохранении. */
@Composable
internal fun SpouseSearch(
    candidates: List<PersonEntity>, textStyle: TextStyle, onClose: () -> Unit, onPick: (PersonEntity) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember(candidates, query) { findSpouses(candidates, query) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    Surface(
        Modifier.widthIn(max = 480.dp).fillMaxWidth().heightIn(max = 460.dp),
        shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column(Modifier.padding(vertical = 12.dp)) {
            Row(Modifier.padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Найти супруга"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, tr("Закрыть")) }
            }
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true, textStyle = textStyle,
                label = { Text(tr("Имя или телефон")) },
                leadingIcon = { Icon(Icons.Default.Search, null) },
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = ""; focus.requestFocus() }) {
                        Icon(Icons.Default.Clear, tr("Очистить"))
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    if (query.isNotBlank() && found.size == 1) onPick(found.single()) else focusManager.clearFocus()
                }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).focusRequester(focus),
            )
            // Новый запрос показывает результаты с начала. Строка ввода остаётся на месте и при пустом списке.
            key(query) {
                LazyColumn(Modifier.weight(1f)) {
                    if (found.isEmpty()) item {
                        Text(tr("Никого не нашлось"), Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(found, key = { it.id }) { person ->
                        SpouseRow(
                            person,
                            Modifier.fillMaxWidth().clickable { onPick(person) }.padding(horizontal = 20.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpouseRow(person: PersonEntity, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(person.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(
            listOfNotNull(Relation.title(person.relation), person.phone, person.note.lineSequence().first().takeIf { it.isNotBlank() })
                .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Выход из редактирования не должен молча стирать черновик. */
@Composable
internal fun DiscardPersonChanges(onDiscard: () -> Unit, onContinue: () -> Unit) {
    AlertDialog(
        onDismissRequest = onContinue,
        title = { Text(tr("Отменить изменения в карточке?")) },
        confirmButton = { PinTextButton(onClick = onDiscard) { Text(tr("Не сохранять")) } },
        dismissButton = { PinTextButton(onClick = onContinue) { Text(tr("Продолжить редактирование")) } },
    )
}
