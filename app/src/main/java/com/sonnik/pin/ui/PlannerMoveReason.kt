package com.sonnik.pin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.TaskEdits
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr

/** Сама правка, переход на другую дату и продвижение разбора ждут одного подтверждения. */
internal class MovePrompt {
    class Request(val entry: EntryEntity, val day: Long, val minute: Int?, val submit: (String) -> Unit)

    var pending by mutableStateOf<Request?>(null)
        private set

    fun ask(entry: EntryEntity, day: Long, minute: Int?, submit: (String) -> Unit) {
        if (pending != null) return
        if (TaskEdits.needsMoveReason(entry, day, minute)) pending = Request(entry, day, minute, submit)
        else submit("")
    }

    fun cancel() { pending = null }

    fun confirm(reason: String) {
        val request = pending ?: return
        if (reason.isBlank()) return
        pending = null
        request.submit(reason.trim())
    }
}

/** Можно разместить вопрос на уровне окна, чтобы он пережил закрытие меню строки. */
internal val LocalMovePrompt = staticCompositionLocalOf<MovePrompt?> { null }

@Composable
internal fun rememberMovePrompt(key: Any? = Unit): MovePrompt {
    LocalMovePrompt.current?.let { return it }
    val prompt = remember(key) { MovePrompt() }
    prompt.pending?.let { request ->
        var reason by remember(request) { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = prompt::cancel,
            title = { Text(tr("Почему переносим?")) },
            text = { MoveReasonFields(request, reason) { reason = it } },
            confirmButton = {
                PinButton(onClick = { prompt.confirm(reason) }, enabled = reason.isNotBlank()) { Text(tr("Перенести")) }
            },
            dismissButton = { PinTextButton(onClick = prompt::cancel) { Text(tr("Отмена")) } },
        )
    }
    return prompt
}

@Composable
internal fun MoveReasonFields(request: MovePrompt.Request, reason: String, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    val entry = request.entry
    fun label(day: Long, time: Int?) = RuText.dateWithYear(day) + (time?.let { " " + RuText.time(it) } ?: "")
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(label(requireNotNull(entry.dueDay), entry.timeMinutes) + " → " + label(request.day, request.minute),
            style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = reason, onValueChange = onChange, modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(tr("Причина переноса")) },
            supportingText = { Text(tr("Сохранится в комментариях к задаче")) },
            minLines = 1, maxLines = 3,
        )
    }
    LaunchedEffect(request) { focus.requestFocus() }
}
