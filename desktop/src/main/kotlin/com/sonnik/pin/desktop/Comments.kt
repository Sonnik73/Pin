package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Checkbox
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskComment
import com.sonnik.pin.engine.tr

// ---------- Комментарии к задаче ----------

/**
 * Открытый вопрос о комментарии: [item] — текст подпункта описания (null — к задаче целиком); [of] — день повтора
 * периодической задачи, к которому комментарий (null — к текущему повтору).
 */
internal class CommentAsk(val item: String?, val of: Long? = null)

/**
 * Окно комментария — к текущему повтору ([CommentAsk.of] = null: к задаче целиком или к подпункту) или к прошедшему — с его
 * датой. Заголовок короткий: текст длинного подпункта в заголовке окна не читался, теперь он — строкой над полем.
 */
@Composable
internal fun CommentDialog(ask: CommentAsk, today: Long, onSend: (String, String?, Long?) -> Unit, onClose: () -> Unit) {
    val title = when {
        ask.of != null -> tr("Комментарий к повтору за {0}", RuText.date(ask.of, today))
        ask.item == null -> tr("Комментарий к задаче")
        else -> tr("Комментарий к пункту")
    }
    // С подпунктом над полем его строка — окно чуть выше.
    EditDialog(title, if (ask.item == null) 320 else 390, topic = HelpTopic.COMMENTS, onClose = onClose) {
        CommentDialogContent(ask.item, onSend = { onSend(it, ask.item, ask.of) }, onClose = onClose)
    }
}

/**
 * Содержимое окна комментария: к какому пункту он (не больше трёх строк — длинный пункт не выталкивает поле) и поле на
 * несколько строк; «Добавить» не нажимается, пока текст пуст.
 */
@Composable
internal fun CommentDialogContent(item: String?, onSend: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf("") }
    DialogBody(
        buttons = {
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            PinButton(onClick = { onSend(text) }, enabled = text.isNotBlank()) { Text(tr("Добавить")) }
        },
    ) {
        if (item != null) {
            Text(
                item,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        OutlinedTextField(
            text, { text = it },
            placeholder = { Text(tr("Напишите комментарий")) },
            minLines = 4,
            maxLines = 8,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Комментарии повтора — списком: когда добавлен, к какому пункту и что записано; [onAdd] — комментарий к задаче целиком,
 * «💬» у пунктов описания — комментарий к пункту ([TaskCard], предпросмотр описания в окне правки). У периодической задачи
 * здесь комментарии одного повтора — текущего либо закрытого отметкой ([list], по умолчанию — текущего), прошедшие —
 * в «Истории повторов». Комментарий сохраняется сразу, а не с полями окна, как вложение. Удаление — в два шага ([onRemove]).
 * Без [onAdd] и [onRemove] (строка «только посмотреть») список только читается. [header] — подпись «Комментарии»; в окне
 * правки её заменяет подпись раздела.
 */
@Composable
internal fun CommentsBlock(
    entry: EntryEntity,
    today: Long,
    onAdd: (() -> Unit)?,
    onRemove: ((TaskComment) -> Unit)?,
    modifier: Modifier = Modifier,
    header: Boolean = true,
    list: List<TaskComment> = entry.shownComments(),
) {
    // Комментарии правят, только когда экран даёт оба действия; иначе список только читают.
    if (onAdd != null && onRemove != null) {
        CommentList(entry, today, list, header, onAdd, onRemove, modifier)
    } else {
        CommentList(entry, today, list, header, null, null, modifier)
    }
}

/** Список комментариев [list]; [add] и [remove] — null: только чтение. */
@Composable
private fun CommentList(
    entry: EntryEntity,
    today: Long,
    list: List<TaskComment>,
    header: Boolean,
    add: (() -> Unit)?,
    remove: ((TaskComment) -> Unit)?,
    modifier: Modifier,
) {
    val zone = remember { systemZone() }
    // Какой комментарий собираются убрать: «убрать» → «Удалить комментарий?» → «Да, удалить».
    var removing by remember(entry.id) { mutableStateOf<TaskComment?>(null) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (header && list.isNotEmpty()) Label(tr("Комментарии"))
        list.forEach { c ->
            // Как цитата в описании: тонкая линия слева на всю высоту комментария. Высота ряда — по содержимому
            // (IntrinsicSize.Min): «на всю высоту» в прокрутке иначе схлопывается в ноль.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
                Column(Modifier.weight(1f).padding(start = 10.dp, top = 2.dp, end = 2.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            RuText.commentedAt(c.at, today, zone) + (c.item?.let { " · " + tr("к пункту «{0}»", it) } ?: ""),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (remove != null) {
                            if (removing == c) {
                                Text(tr("Удалить комментарий?"), style = MaterialTheme.typography.bodySmall)
                                PinTextButton(onClick = { removing = null; remove(c) }) { Text(tr("Да, удалить"), color = MaterialTheme.colorScheme.error) }
                                PinTextButton(onClick = { removing = null }) { Text(tr("Нет")) }
                            } else {
                                PinTextButton(onClick = { removing = c }) { Text(tr("убрать")) }
                            }
                        }
                    }
                    Text(c.text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 6.dp))
                }
            }
        }
        if (add != null) PinTextButton(onClick = add) { Text(tr("💬 Добавить комментарий")) }
    }
}

// ---------- Печать листа с комментариями ----------

/** Лист задачи, который просят напечатать: черновик, список и вложения записи и её комментарии — на лист они идут только по выбору. */
internal class PrintJob(val draft: Draft, val listName: String?, val attachments: List<Attachment>, val comments: List<TaskComment>)

/**
 * Печать с выбором «печатать ли комментарии». Лист без комментариев уходит на принтер сразу; с комментариями печать ждёт
 * решения ([pending]), а выбранный ответ помнят до конца работы программы — у следующего листа с комментариями он уже
 * стоит. Лист берут на объект и отмечают пункты ручкой, поэтому записи по ходу дела попадают на бумагу не всегда,
 * а когда их выбрали.
 */
internal class PrintChoice(private val print: (PrintJob, List<TaskComment>) -> Unit) {
    /** Лист, о котором спрашивают; null — вопроса нет. */
    var pending by mutableStateOf<PrintJob?>(null)
        private set

    /** Печатали ли комментарии в прошлый раз: с этого начинается новый вопрос. */
    var withComments by mutableStateOf(false)

    fun submit(job: PrintJob) {
        if (job.comments.isEmpty()) print(job, emptyList()) else pending = job
    }

    fun confirm() {
        val job = pending ?: return
        print(job, if (withComments) job.comments else emptyList())
        pending = null
    }

    fun cancel() {
        pending = null
    }
}

/** Окно «Печать листа задачи»: печатают ли комментарии. */
@Composable
internal fun PrintChoiceDialog(job: PrintJob, withComments: Boolean, onComments: (Boolean) -> Unit, onPrint: () -> Unit, onClose: () -> Unit) {
    EditDialog(tr("Печать листа задачи"), 320, topic = HelpTopic.PRINT, onClose = onClose) {
        DialogBody(
            buttons = {
                Spacer(Modifier.weight(1f))
                PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
                PinButton(onClick = onPrint) { Text(tr("Печать…")) }
            },
        ) {
            PrintChoiceFields(job, withComments, onComments)
        }
    }
}

/** Содержимое окна печати: название задачи и отметка «С комментариями» с их числом. */
@Composable
internal fun PrintChoiceFields(job: PrintJob, withComments: Boolean, onComments: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(job.draft.title.trim().ifEmpty { tr("Задача без названия") }, style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = withComments, onCheckedChange = onComments)
            Text(tr("С комментариями ({0})", job.comments.size), style = MaterialTheme.typography.bodyMedium)
        }
        Hint(tr("Лист берут с собой и отмечают пункты ручкой. Записи по ходу дела попадут на бумагу, только если отметить их здесь."))
    }
}
