package com.sonnik.pin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Relation
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.tr
import java.net.URI

private val contactSaver = listSaver<ContactDraft, String>(
    save = { listOf(it.phone, it.socialLinks, it.spouseName, it.spouseId.orEmpty(), it.confirmedPreviousId.orEmpty()) },
    restore = { ContactDraft(it[0], it[1], it[2], it[3].ifEmpty { null }, it[4].ifEmpty { null }) },
)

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

@Composable
internal fun ContactFields(
    people: List<PersonEntity>, selfId: String?, draft: ContactDraft, choice: ContactDraft.Choice,
    textStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    dial: ((String) -> Unit)? = null,
    onChange: (ContactDraft) -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val browser = LocalUriHandler.current
    var notice by remember(draft) { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val candidates = remember(people, selfId) {
        people.filter { !it.deleted && it.id != selfId }.sortedBy { Search.normalize(it.name) }
    }
    val shown = remember(candidates, all, draft.spouseName) {
        if (all) candidates else candidates.filter { Search.matchesAll(draft.spouseName, listOf(it.name)) }
    }
    fun select(person: PersonEntity?) {
        onChange(draft.copy(spouseName = person?.name.orEmpty(), spouseId = person?.id, confirmedPreviousId = null))
        menu = false
    }

    Box(Modifier.fillMaxWidth()) {
        OutlinedTextField(
            draft.spouseName, { text ->
                onChange(draft.copy(spouseName = text, spouseId = null, confirmedPreviousId = null))
                all = false
                menu = text.isNotBlank()
            },
            label = { Text(tr("Супруг или супруга")) },
            placeholder = { Text(tr("Введите имя или выберите из списка")) },
            isError = choice.problem != null && choice.previous == null,
            singleLine = true,
            textStyle = textStyle,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            trailingIcon = {
                Row {
                    if (draft.spouseName.isNotEmpty()) IconButton(onClick = { select(null) }) {
                        Icon(Icons.Default.Clear, tr("Убрать супруга"))
                    }
                    IconButton(enabled = candidates.isNotEmpty(), onClick = { all = true; menu = true }) {
                        Icon(Icons.Default.ArrowDropDown, tr("Выбрать супруга из списка"))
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
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(p.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                listOfNotNull(Relation.title(p.relation), p.phone, p.note.lineSequence().first().takeIf { it.isNotBlank() })
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    },
                    onClick = { select(p) },
                )
            }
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

    OutlinedTextField(
        draft.phone, { onChange(draft.copy(phone = it)) },
        label = { Text(tr("Номер телефона")) }, singleLine = true, textStyle = textStyle,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        trailingIcon = draft.cleanPhone?.let { number -> {
            TextButton(onClick = {
                notice = if (dial != null) {
                    runCatching { dial(number) }.exceptionOrNull()?.let { tr("Не удалось открыть набор номера") }
                } else {
                    runCatching { clipboard.setText(AnnotatedString(number)) }.fold({ tr("Текст скопирован") }, { tr("Не удалось скопировать текст") })
                }
            }) { Text(if (dial != null) tr("Набрать") else tr("Копировать")) }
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
    draft.cleanSocialLinks?.lines()?.forEach { line ->
        socialUrl(line)?.let { url ->
            TextButton(onClick = {
                notice = runCatching { browser.openUri(url) }.exceptionOrNull()?.let { tr("Не удалось открыть ссылку") }
            }) { Text("↗ $line", maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
