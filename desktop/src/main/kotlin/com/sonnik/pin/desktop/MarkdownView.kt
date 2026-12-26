package com.sonnik.pin.desktop

import com.sonnik.pin.ui.primaryInk
import com.sonnik.pin.ui.chipShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Описание в markdown ----------

/**
 * Описание в markdown. [onToggleTask] — отметить пункт «- [ ]» нажатием (номер строки). Человек «[[Имя]]» — меткой «👤 Аня»,
 * щелчок открывает его карточку; такого человека нет — текст как набран. [assignMenu] (редактор) — правый щелчок по строке
 * чекбокса спрашивает, кому она поручена: номер строки → пункты меню. Отмеченный подпункт, у которого сохранился момент
 * отметки, показывает его мелко рядом с текстом («14:32», «вчера в 09:05»); [today] — сегодняшний день, по нему узнаются
 * «сегодня» и «вчера» (по умолчанию — календарный сегодня). [onComment] — «💬» в конце строки каждого пункта «- [ ]»:
 * комментарий к пункту (номер строки исходного текста); null — знака нет.
 */
@Composable
internal fun MarkdownText(
    text: String,
    onToggleTask: ((Int) -> Unit)? = null,
    assignMenu: ((Int) -> List<Pair<String, () -> Unit>>)? = null,
    people: List<PersonEntity> = LocalActions.current.people(),
    /** Щелчок по метке человека; null — метка без действия. */
    onOpenPerson: ((String) -> Unit)? = LocalActions.current.openPerson,
    today: Long = LocalDate.now(systemZone()).toEpochDay(),
    onComment: ((Int) -> Unit)? = null,
) {
    val blocks = remember(text) { Markdown.parse(text) }
    val link = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primaryInk, textDecoration = TextDecoration.Underline))
    val personStyle = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primaryInk, fontWeight = FontWeight.SemiBold))
    // Щелчок по ссылке открывает её в фоне, а неудачу объясняет сообщением. Раньше ссылка уходила системному обработчику
    // как есть: `file://`, `javascript:` и прочие схемы — тоже, а путь с обратной косой чертой («C:\Docs\a.pdf») ронял
    // обработчик — щелчок просто ничего не делал.
    val scope = rememberCoroutineScope()
    val open: (String) -> Unit = { url ->
        scope.launch {
            val problem = withContext(Dispatchers.IO) { openLink(url) }
            if (problem != null) Notifier.show(tr("Ссылка не открылась"), problem)
        }
    }
    /** Метка человека в строке чекбокса [line]; null — показать текст как набран. */
    val documents = com.sonnik.pin.ui.LocalDocuments.current
    fun personLink(line: Int?): (String) -> LinkAnnotation? = { name ->
        val doc = documents?.documents?.resolve(name.substringBefore('#'))
        val id = Assignments.personIdFor(name, people)
        if (doc != null && (id == null || line == null)) LinkAnnotation.Clickable(doc.key, link) { documents.open(doc) }
        else if (id == null || line == null || onOpenPerson == null) null else LinkAnnotation.Clickable("person:$id", personStyle) { onOpenPerson(id) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (b in blocks) {
            when (b) {
                is Markdown.Block.Heading -> Text(inlines(b.inlines, link, personLink(null), open), style = if (b.level <= 2) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall)
                is Markdown.Block.Paragraph -> Text(inlines(b.inlines, link, personLink(null), open), style = MaterialTheme.typography.bodyMedium)
                is Markdown.Block.Item -> Row(Modifier.padding(start = (b.indent * 16).dp)) {
                    Text(b.marker + " ", style = MaterialTheme.typography.bodyMedium)
                    Text(inlines(b.inlines, link, personLink(null), open), style = MaterialTheme.typography.bodyMedium)
                }
                is Markdown.Block.Task -> {
                    val line = inlines(b.inlines, link, personLink(b.line), open)
                    val row: @Composable () -> Unit = {
                        Row(
                            Modifier.padding(start = (b.indent * 16).dp)
                                .then(if (onToggleTask != null) Modifier.clip(RoundedCornerShape(6.dp)).clickable { onToggleTask(b.line) } else Modifier),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(if (b.checked) "☑ " else "☐ ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primaryInk)
                            Text(
                                line,
                                style = MaterialTheme.typography.bodyMedium,
                                textDecoration = if (b.checked) TextDecoration.LineThrough else null,
                                color = if (b.checked) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            )
                            // Когда пункт отмечен: «14:32», «вчера в 09:05» — мелко рядом с зачёркнутым текстом.
                            if (b.checked && b.doneAt != null) {
                                Text(
                                    RuText.doneTime(b.doneAt, today, systemZone()),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 8.dp),
                                )
                            }
                            // Комментарий к пункту: «💬» в конце строки — открывает окно комментария к этому пункту.
                            if (onComment != null) {
                                Text(
                                    "💬",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primaryInk,
                                    modifier = Modifier.padding(start = 8.dp)
                                        .clip(chipShape())
                                        .clickable(onClickLabel = tr("Комментарий к пункту")) { onComment(b.line) }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    // Правый щелчок по строке чекбокса — кому она поручена (редактор).
                    if (assignMenu == null) row() else androidx.compose.foundation.ContextMenuArea(
                        items = { assignMenu(b.line).map { (label, act) -> androidx.compose.foundation.ContextMenuItem(label, act) } },
                    ) { row() }
                }
                is Markdown.Block.Quote -> Text(
                    inlines(b.inlines, link, personLink(null), open),
                    style = MaterialTheme.typography.bodyMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp),
                )
                is Markdown.Block.Code -> Text(
                    b.text,
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant).padding(8.dp),
                )
                Markdown.Block.Rule -> HorizontalDivider()
            }
        }
    }
}

/** [person] — метка человека по имени из «[[Имя]]»: null — показать текст как набран. [open] — щелчок по ссылке (адрес). */
internal fun inlines(
    list: List<Markdown.Inline>,
    link: TextLinkStyles,
    person: (String) -> LinkAnnotation? = { null },
    open: (String) -> Unit = {},
): AnnotatedString =
    buildAnnotatedString {
        for (i in list) {
            when (i) {
                is Markdown.Inline.Plain -> append(i.text)
                is Markdown.Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(i.text) }
                is Markdown.Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(i.text) }
                is Markdown.Inline.BoldItalic -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) { append(i.text) }
                is Markdown.Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(i.text) }
                is Markdown.Inline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(i.text) }
                // Ссылка — своя кнопка со своим обработчиком ([openLink]), а не системная: схему проверяем сами.
                is Markdown.Inline.Link -> withLink(LinkAnnotation.Clickable("link:${i.url}", link) { open(i.url) }) { append(i.text) }
                is Markdown.Inline.Mention -> person(i.text)?.let {
                    withLink(it) { append((if (it is LinkAnnotation.Clickable && it.tag.startsWith("person:")) "👤 " else "") + i.label) }
                } ?: append("[[" + i.label + "]]")
            }
        }
    }

/** Чем открывать ссылку из описания. */
internal enum class LinkKind { WEB, MAIL, CALL, LOCAL, OTHER }

private val DRIVE_PATH = Regex("""^[a-zA-Z]:[\\/].*""", RegexOption.DOT_MATCHES_ALL)

/** Локальный путь без схемы — диск («C:\Docs\a.pdf») или сетевой («\\server\share»). */
internal fun isLocalPath(url: String): Boolean = DRIVE_PATH.matches(url) || url.startsWith("\\\\") || url.startsWith("//")

/**
 * Какая это ссылка. Система получает только `http(s):`, `mailto:` и `tel:`; локальный файл — диск без схемы, UNC-путь или
 * `file:///` — открывается как файл ([LinkKind.LOCAL]). `file://сервер/…` (сетевой хост — Windows пошла бы туда со своими
 * удостоверениями), `javascript:` и прочее не открывается ([LinkKind.OTHER]).
 */
internal fun linkKind(url: String): LinkKind {
    val text = url.trim()
    // Буква диска («C:») — не схема: путь диска проверяют первым.
    val scheme = if (DRIVE_PATH.matches(text)) "" else text.substringBefore(':', "").lowercase()
    return when {
        scheme == "http" || scheme == "https" -> LinkKind.WEB
        scheme == "mailto" -> LinkKind.MAIL
        scheme == "tel" -> LinkKind.CALL
        scheme.isEmpty() && isLocalPath(text) -> LinkKind.LOCAL
        scheme == "file" && text.startsWith("file:///", ignoreCase = true) -> LinkKind.LOCAL
        else -> LinkKind.OTHER
    }
}

/** Файл локальной ссылки ([LinkKind.LOCAL]); null — путь не разобрать (например, обратная косая черта в `file:`-адресе). */
internal fun localLinkFile(url: String): File? = try {
    val text = url.trim()
    if (text.startsWith("file:", ignoreCase = true)) File(URI(text)) else File(text)
} catch (e: Exception) {
    null
}

/**
 * Открыть ссылку описания программами Windows; null — открыто, иначе текст для пользователя (в том числе когда файла нет
 * на этом компьютере — раньше такой щелчок молча ничего не делал). Запускает программу и ждёт её — не в главном потоке интерфейса.
 */
internal fun openLink(url: String): String? {
    val text = url.trim()
    // Что попросить у системы; ответ без системы (не та схема, файла нет) — сразу текстом.
    val ask: (Desktop) -> Unit = when (linkKind(text)) {
        LinkKind.WEB -> { d -> d.browse(URI(text)) }
        LinkKind.MAIL -> { d -> d.mail(URI(text)) }
        LinkKind.CALL -> { d -> d.browse(URI(text)) }
        LinkKind.LOCAL -> {
            val file = localLinkFile(text) ?: return tr("Ссылка на файл написана непонятно: {0}", text)
            if (!file.isFile) return tr("Файла нет на этом компьютере: {0}", file.path)
            // Именованное значение: блок-лямбда сразу после `return tr(…)` разбирается как её замыкающий аргумент.
            val openFile: (Desktop) -> Unit = { d -> d.open(file) }
            openFile
        }
        LinkKind.OTHER ->
            return if (text.startsWith("file:", ignoreCase = true)) {
                tr("Сетевые ссылки «file://» Pin не открывает — откройте папку в проводнике.")
            } else {
                tr("Такую ссылку Pin не открывает: подходят сайты, почта, телефон и файлы на этом компьютере.")
            }
    }
    val desktop = try {
        Desktop.getDesktop()
    } catch (e: Exception) {
        return tr("Windows не даёт открывать ссылки из программы.")
    }
    return try {
        ask(desktop)
        null
    } catch (e: Exception) {
        when {
            linkKind(text) == LinkKind.CALL -> tr("Набрать номер с компьютера не вышло — Windows не знает, какой программой звонить: {0}", text.removePrefix("tel:"))
            linkKind(text) == LinkKind.LOCAL -> tr("Windows не удалось открыть файл: {0}", localLinkFile(text)?.path ?: text)
            else -> tr("Не удалось открыть ссылку — Windows не нашла подходящей программы. Скопируйте адрес в браузер: {0}", text)
        }
    }
}
