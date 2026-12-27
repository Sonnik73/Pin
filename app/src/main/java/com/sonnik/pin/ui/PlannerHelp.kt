package com.sonnik.pin.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.engine.peopleTxtExample
import com.sonnik.pin.engine.tr

/** Кнопка в строке действий. Окно справки живёт поверх формы и не участвует в навигации Pin. */
@Composable
internal fun HelpButton(topic: HelpTopic, desktop: Boolean = false) {
    var open by rememberSaveable(topic) { mutableStateOf(false) }
    HelpIcon(topic) { open = true }
    if (open) HelpDialog(topic, desktop) { open = false }
}

@Composable
internal fun HelpIcon(topic: HelpTopic, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val label = tr("Справка по разделу «{0}»", topic.title)
    IconButton(onClick = onClick, modifier = modifier) {
        Icon(PinIcons.Help, contentDescription = label, modifier = Modifier.size(22.dp))
    }
}

@Composable
internal fun HelpTitle(text: String, topic: HelpTopic) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        HelpButton(topic)
    }
}

@Composable
internal fun HelpDialog(start: HelpTopic, desktop: Boolean, close: () -> Unit) {
    var current by rememberSaveable(start) { mutableStateOf(start) }
    var index by rememberSaveable(start) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (index) index = false else close() },
        text = {
            key(index, current) {
                if (index) HelpIndex(desktop) { current = it; index = false }
                else HelpArticle(current, desktop)
            }
        },
        dismissButton = {
            PinTextButton(onClick = { index = !index }) {
                Text(if (index) tr("К разделу") else tr("Все разделы"))
            }
        },
        confirmButton = { PinTextButton(onClick = close) { Text(tr("Закрыть")) } },
    )
}

@Composable
internal fun HelpArticle(topic: HelpTopic, desktop: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(tr("Справка"), color = colors.primaryInk, style = MaterialTheme.typography.labelLarge)
            Text(topic.title, Modifier.semantics { heading() }, color = colors.onSurface,
                style = MaterialTheme.typography.titleLarge)
        }
        topic.steps(desktop).forEachIndexed { index, text ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text((index + 1).toString(), color = colors.primaryInk,
                    style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold)
                Text(text, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge)
            }
        }
        when (topic) {
            HelpTopic.PEOPLE -> CopyExample(tr("Скопировать пример TXT"), peopleTxtExample)
            HelpTopic.NOTES -> CopyExample(tr("Скопировать запрос для нейросети"), com.sonnik.pin.data.ChatNotes.prompt)
            else -> Unit
        }
    }
}

@Composable
internal fun CopyExample(label: String, text: String) {
    val clipboard = LocalClipboardManager.current
    var notice by remember(text) { mutableStateOf("") }
    Column {
        PinOutlinedButton({
            notice = try {
                clipboard.setText(AnnotatedString(text))
                tr("Текст скопирован")
            } catch (_: Exception) {
                tr("Не удалось скопировать текст")
            }
        }, Modifier.fillMaxWidth()) { Text(label) }
        if (notice.isNotEmpty()) Text(notice, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HelpIndex(desktop: Boolean, select: (HelpTopic) -> Unit) {
    val topics = HelpTopic.entries.filter { desktop || it != HelpTopic.PRINT }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text(tr("Разделы справки"), Modifier.semantics { heading() }.padding(bottom = 8.dp),
            color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge)
        for (topic in topics) {
            Row(
                Modifier.fillMaxWidth().clickable(role = androidx.compose.ui.semantics.Role.Button) { select(topic) }
                    .heightIn(min = 48.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(topic.title, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge)
                Text("›", Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.primaryInk)
            }
        }
    }
}
