package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sonnik.pin.engine.*

@Composable
internal fun FeedbackSection(info: FeedbackInfo, modifier: Modifier = Modifier, open: (String) -> Boolean) {
    var selected by rememberSaveable { mutableStateOf<FeedbackKind?>(null) }
    var notice by remember { mutableStateOf("") }
    val clipboard = LocalClipboardManager.current
    val planner = LocalPlanner.current
    fun openWebsite(url: String) {
        notice = if (planner.openSupportLink(url, open)) "" else tr("Не удалось открыть браузер") + "\n" + url
    }

    fun copy(value: String): String = try {
        clipboard.setText(AnnotatedString(value))
        tr("Текст скопирован")
    } catch (_: Exception) {
        tr("Не удалось скопировать текст")
    }

    Surface(modifier.fillMaxWidth().softCard(14.dp), shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            FeedbackKind.entries.forEach { kind ->
                FeedbackRow(kind.title) { notice = ""; selected = kind }
            }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp))
            FeedbackRow(tr("Новости Pin в Telegram")) { openWebsite(TELEGRAM_CHANNEL) }
            FeedbackRow(tr("Чат поддержки Pin в Telegram")) { openWebsite(TELEGRAM_GROUP) }
            HorizontalDivider(Modifier.padding(horizontal = 12.dp))
            FeedbackRow(tr("Поддержать проект на GitHub")) { openWebsite(PIN_REPOSITORY) }
            FeedbackRow(tr("Копировать информацию о приложении")) { notice = copy(info.preview()) }
            if (notice.isNotEmpty()) Text(notice, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    selected?.let { kind ->
        Dialog(onDismissRequest = { selected = null }) {
            FeedbackForm(kind, info.preview(), open, ::copy) { selected = null }
        }
    }
}

@Composable
private fun FeedbackRow(title: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun FeedbackForm(
    kind: FeedbackKind, preview: String, open: (String) -> Boolean,
    copy: (String) -> String, close: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    var steps by rememberSaveable { mutableStateOf("") }
    var include by rememberSaveable { mutableStateOf(false) }
    val draft = FeedbackDraft(kind, text, steps, preview.takeIf { include })
    var notice by remember(draft) { mutableStateOf("") }
    val allowGithub = kind != FeedbackKind.MESSAGE
    val long = remember(draft) {
        text.isNotBlank() && (draft.link(false) == null || (allowGithub && draft.link(true) == null))
    }

    fun launch(github: Boolean) {
        val link = draft.link(github, includeBody = !long) ?: return
        notice = when {
            open(link) -> ""
            github -> tr("Не удалось открыть браузер")
            else -> tr("Не удалось открыть почту. Скопируйте текст и вставьте его в письмо вручную.")
        }
    }

    Surface(Modifier.widthIn(max = 520.dp).fillMaxWidth().softCard(24.dp), shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(kind.title, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 6,
                label = { Text(kind.prompt) }, colors = quickFieldColors())
            if (kind == FeedbackKind.BUG) {
                OutlinedTextField(steps, { steps = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 4,
                    label = { Text(tr("Как повторить ошибку?")) }, colors = quickFieldColors())
            }
            Row(Modifier.fillMaxWidth().toggleable(include, role = Role.Checkbox, onValueChange = { include = it }),
                verticalAlignment = Alignment.CenterVertically) {
                Checkbox(include, onCheckedChange = null)
                Text(tr("Добавить техническую информацию"), Modifier.padding(10.dp))
            }
            Text(preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (allowGithub) Text(tr("При открытии GitHub текст попадёт в адрес страницы. После публикации его увидят все. Не включайте личные данные."),
                style = MaterialTheme.typography.bodySmall)
            if (long) Text(tr("Длинное сообщение. Скопируйте текст и вставьте его в открывшийся черновик."))
            PinTextButton({ notice = copy(draft.body) }, enabled = text.isNotBlank()) { Text(tr("Скопировать текст")) }
            if (notice.isNotEmpty()) Text(notice)
            PinButton({ launch(false) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank()) {
                Text(tr("Открыть письмо"))
            }
            Text(SUPPORT_EMAIL, style = MaterialTheme.typography.bodySmall)
            if (allowGithub) {
                PinOutlinedButton({ launch(true) }, Modifier.fillMaxWidth(), enabled = text.isNotBlank()) {
                    Text(tr("Открыть GitHub Issues"))
                }
            }
            PinTextButton(close, Modifier.align(Alignment.End)) { Text(tr("Закрыть")) }
        }
    }
}
