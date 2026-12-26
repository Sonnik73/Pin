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
import androidx.compose.ui.window.Dialog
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
        Dialog(onDismissRequest = prompt::cancel) {
            MoveReasonPanel(request, prompt::confirm, prompt::cancel)
        }
    }
    return prompt
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoveReasonPanel(request: MovePrompt.Request, onConfirm: (String) -> Unit, onCancel: () -> Unit) {
    var reason by remember(request) { mutableStateOf("") }
    Surface(
        modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        BoxWithConstraints {
            val compact = maxHeight < 360.dp
            val tight = maxHeight < 240.dp
            Column(
                Modifier.padding(if (compact) 12.dp else 22.dp),
                verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 12.dp),
            ) {
                if (!tight) Text(tr("Почему переносим?"),
                    style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.headlineSmall)
                MoveReasonFields(request, reason, { reason = it }, Modifier.weight(1f, fill = false), compact, tight)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    PinTextButton(onClick = onCancel) { Text(tr("Отмена")) }
                    PinButton(onClick = { onConfirm(reason) }, enabled = reason.isNotBlank()) { Text(tr("Перенести")) }
                }
            }
        }
    }
}

@Composable
private fun MoveReasonFields(
    request: MovePrompt.Request, reason: String, onChange: (String) -> Unit, modifier: Modifier,
    compact: Boolean, tight: Boolean,
) {
    val focus = remember { FocusRequester() }
    val entry = request.entry
    fun label(day: Long, time: Int?) = RuText.dateWithYear(day) + (time?.let { " " + RuText.time(it) } ?: "")
    @Composable fun details() {
        Text(entry.title, maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleMedium)
        Text(label(requireNotNull(entry.dueDay), entry.timeMinutes) + " → " + label(request.day, request.minute),
            style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 8.dp)) {
        if (!tight) details()
        OutlinedTextField(
            value = reason, onValueChange = onChange, modifier = Modifier.fillMaxWidth().focusRequester(focus),
            label = { Text(tr("Причина переноса")) }, maxLines = if (compact) 2 else 3,
        )
        if (tight) details()
        Text(tr("Сохранится в комментариях к задаче"), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LaunchedEffect(request) { focus.requestFocus() }
}
