package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr
import java.time.ZoneId

/**
 * Комментарии из этого экрана: [add] — добавить (текст; текст подпункта или null; день повтора периодической задачи или null —
 * текущий повтор), [delete] — удалить комментарий.
 */
class CommentActions(val add: (EntryEntity, String, String?, Long?) -> Unit, val delete: (EntryEntity, TaskComment) -> Unit)

/** Комментарии с этого экрана; null — их только смотрят (снимки, пробы). Задаёт корень приложения. */
val LocalComments = compositionLocalOf<CommentActions?> { null }

/**
 * Открытый диалог комментария — один на экран: к задаче ([item] = null) или к подпункту (текст пункта); [of] — день повтора
 * периодической задачи, к которому комментарий (null — к текущему повтору).
 */
internal class CommentAsk {
    var open by mutableStateOf(false)
    var item by mutableStateOf<String?>(null)
    var of by mutableStateOf<Long?>(null)

    fun request(item: String?, of: Long? = null) {
        this.item = item
        this.of = of
        open = true
    }

    /** Сам диалог, пока просят; [onSend] — добавить комментарий: текст, пункт, который просили, и день повтора. */
    @Composable
    fun Dialog(today: Long, onSend: (String, String?, Long?) -> Unit) {
        if (!open) return
        val target = item
        val day = of
        CommentDialog(target, day, today, onSend = { text -> open = false; onSend(text, target, day) }, onDismiss = { open = false })
    }
}

@Composable
internal fun rememberCommentAsk(): CommentAsk = remember { CommentAsk() }

/**
 * Окно комментария. Заголовок короткий («Комментарий к пункту»), а текст пункта — строкой над полем, не больше трёх
 * строк: заголовок с длинным пунктом целиком («Комментарий к пункту «…»») занимал всё окно, и при наборе не было видно
 * ни поля, ни кнопок.
 */
@Composable
private fun CommentDialog(item: String?, of: Long?, today: Long, onSend: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val title = when {
        of != null -> tr("Комментарий к повтору за {0}", RuText.date(of, today))
        item == null -> tr("Комментарий к задаче")
        else -> tr("Комментарий к пункту")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { HelpTitle(title, HelpTopic.COMMENTS) },
        // Окно учитывает клавиатуру: сжимается над ней, а поле прокручивается к курсору.
        properties = KeyboardAwareDialog,
        modifier = Modifier.keyboardAware(),
        text = { CommentDialogContent(item, text, { text = it }) },
        confirmButton = { PinTextButton(onClick = { onSend(text) }, enabled = text.isNotBlank()) { Text(tr("Добавить")) } },
        dismissButton = { PinTextButton(onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

/** Содержимое окна комментария: к какому пункту он (не больше трёх строк — длинный пункт не выталкивает поле) и само поле. */
@Composable
internal fun CommentDialogContent(item: String?, text: String, onText: (String) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState())) {
        if (item != null) {
            Text(
                item,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        OutlinedTextField(
            value = text,
            onValueChange = onText,
            placeholder = { Text(tr("Напишите комментарий")) },
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        )
    }
}

/**
 * Комментарии повтора — списком (когда добавлен, к какому пункту, текст), с удалением и кнопкой «Добавить». Одно и то же
 * под раскрытой строкой задачи и в редакторе: у периодической задачи здесь комментарии одного повтора — текущего либо
 * закрытого отметкой ([occurrence]), прошедшие — в «Истории повторов». Правки — через [LocalComments]: без [onAdd]
 * (строка «только посмотреть») список только читается. [onAdd] — открыть диалог комментария к задаче целиком.
 */
@Composable
internal fun CommentsBlock(
    entry: EntryEntity,
    today: Long,
    onAdd: (() -> Unit)?,
    modifier: Modifier = Modifier,
    /** День повтора, чьи комментарии показывают; по умолчанию — текущий ([EntryEntity.shownComments]). */
    occurrence: Long? = entry.commentOccurrence,
    /** Заголовок «Комментарии» над списком — под строкой задачи; в редакторе его заменяет подпись раздела. */
    header: Boolean = true,
) {
    val actions = LocalComments.current.takeIf { onAdd != null }
    val list = entry.commentsFor(occurrence)
    // Какой комментарий собираются убрать: удаление без отмены — нужно подтверждение.
    var removing by remember(entry.id) { mutableStateOf<TaskComment?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (list.isNotEmpty()) {
            if (header) Text(tr("Комментарии"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            list.forEach { c ->
                // Как цитата в описании: тонкая линия слева на всю высоту комментария, внутри — когда и к чему, затем текст.
                // Высота ряда — по содержимому (IntrinsicSize.Min): иначе «на всю высоту» в прокрутке схлопывается в ноль.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                    Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                    Column(Modifier.weight(1f).padding(start = 10.dp, top = 2.dp, end = 2.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                RuText.commentedAt(c.at, today, zone) + (c.item?.let { " · " + tr("к пункту «{0}»", it) } ?: ""),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (actions != null) {
                                // «×» — своя кнопка вне текста комментария: случайно не задеть.
                                IconButton(onClick = { removing = c }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.Close, contentDescription = tr("Удалить комментарий"), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        Text(c.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (onAdd != null) {
            PinTextButton(onClick = onAdd) { Text(tr("💬 Добавить комментарий")) }
        }
    }

    removing?.let { gone ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text(tr("Удалить комментарий?")) },
            text = { Text(tr("Комментарий удаляется. Отмены нет.")) },
            confirmButton = {
                PinTextButton(onClick = { removing = null; actions?.delete(entry, gone) }) { Text(tr("Да, удалить")) }
            },
            dismissButton = { PinTextButton(onClick = { removing = null }) { Text(tr("Отмена")) } },
        )
    }
}

/**
 * Комментарии в редакторе — раздел с подписью, под описанием: у периодической задачи это комментарии текущего повтора.
 * Комментарий сохраняется сразу, а не с полями черновика (как вложение), поэтому у новой задачи — только подсказка:
 * комментарии появятся после сохранения. Диалог — [ask], общий с «Историей повторов» (заметка к прошедшему повтору).
 */
@Composable
internal fun CommentsSection(entry: EntryEntity?, today: Long, ask: CommentAsk, modifier: Modifier = Modifier) {
    val actions = LocalComments.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(tr("Комментарии"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (entry == null) {
            Text(
                tr("Комментарий можно добавить после сохранения задачи."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            CommentsBlock(entry, today, onAdd = actions?.let { { ask.request(null) } }, modifier = Modifier.fillMaxWidth(), header = false)
        }
    }
}
