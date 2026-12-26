package com.sonnik.pin.ui

import android.widget.Toast
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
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
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.Markdown.Block
import com.sonnik.pin.engine.Markdown.Inline
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.tr
import java.time.LocalDate
import java.time.ZoneId

/**
 * Адрес ссылки, который можно открыть: `http`, `https`, `mailto`, `tel`; адрес без схемы — сайт, если выглядит доменом.
 * Остальное (`file://` — файл с другого устройства, `javascript:`, имя файла) ссылкой не становится: система такое либо не
 * открывает, либо роняет окно.
 */
internal fun safeLinkUrl(raw: String): String? {
    val url = raw.trim()
    val scheme = url.substringBefore(':', "").lowercase()
    if (scheme == "http" || scheme == "https" || scheme == "mailto" || scheme == "tel") return url
    // «[сайт](example.com)» — без схемы адрес выглядит ссылкой, но молча не открывался. Опознаём по виду домена.
    val site = scheme.isEmpty() && SITE_HOST.matches(url.substringBefore('/').lowercase()) && url.none { it.isWhitespace() }
    return if (site) "https://$url" else null
}

private val SITE_HOST = Regex("""[a-z0-9-]+(\.[a-z0-9-]+)+(:\d+)?""")

/**
 * Сегодняшний логический день экрана: по нему время отметки подпункта узнаёт «сегодня» и «вчера» ([RuText.doneTime]).
 * Приложение задаёт его в корне ([AppRoot]); без него — календарный сегодня по часам устройства (снимки, пробы).
 */
val LocalToday = androidx.compose.runtime.compositionLocalOf { LocalDate.now(ZoneId.systemDefault()).toEpochDay() }

/**
 * Предпросмотр markdown. Чекбоксы нажимаются: [onToggle] получает номер строки исходного текста. Человек «[[Имя]]» — меткой
 * «👤 Аня», нажатие открывает его; нет такого человека — текст как набран. В редакторе ([onAssign]) метка и кнопка «👤» у строки
 * вместо этого спрашивают, кто выполняет строку. Отмеченный подпункт, у которого сохранился момент отметки, показывает его
 * мелко рядом с текстом («14:32», «вчера в 09:05»). [onComment] — «💬» у каждого подпункта: комментарий к пункту (номер строки).
 */
@Composable
fun MarkdownView(
    text: String,
    modifier: Modifier = Modifier,
    onToggle: ((Int) -> Unit)? = null,
    /** Редактор описания: кому поручена строка чекбокса — номер строки исходного текста. */
    onAssign: ((Int) -> Unit)? = null,
    /** Комментарий к подпункту — номер строки исходного текста; null — знака «💬» у строк нет. */
    onComment: ((Int) -> Unit)? = null,
) {
    val blocks = remember(text) { Markdown.parse(text) }
    val linkColor = MaterialTheme.colorScheme.primary
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val people = LocalPeople.current
    val personStyle = TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold))
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    // Когда отмечен подпункт: «сегодня» и «вчера» — по сегодняшнему дню экрана, часы — в поясе устройства.
    val today = LocalToday.current
    val zone = remember { ZoneId.systemDefault() }
    /** Открыть ссылку: нет приложения для схемы или система запретила адрес — сообщением, а не падением всего окна. */
    val openLink: (String) -> Unit = remember(uriHandler, context) {
        { url ->
            if (runCatching { uriHandler.openUri(url) }.isFailure) Toast.makeText(context, tr("Не удалось открыть ссылку"), Toast.LENGTH_SHORT).show()
        }
    }
    /** Метка человека в строке чекбокса [line] (null — строка не чекбокс): в редакторе — кому поручена, иначе — открыть человека. */
    val documents = com.sonnik.pin.ui.LocalDocuments.current
    fun personLink(line: Int?): (String) -> LinkAnnotation? = { name ->
        val doc = documents?.documents?.resolve(name.substringBefore('#'))
        val id = people.idOf(name)
        when {
            // Нет такого человека или это не строка чекбокса — текст как набран.
            doc != null && (id == null || line == null) -> LinkAnnotation.Clickable(doc.key, personStyle) { documents.open(doc) }
            id == null || line == null -> null
            onAssign != null -> LinkAnnotation.Clickable("assign:$line", personStyle) { onAssign(line) }
            else -> LinkAnnotation.Clickable("person:$id", personStyle) { people.open(id) }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (blocks.isEmpty()) {
            Text(tr("Пусто"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        for (block in blocks) {
            when (block) {
                is Block.Heading -> Text(
                    annotated(block.inlines, linkColor, codeBg, personLink(null), openLink),
                    style = when (block.level) {
                        1 -> MaterialTheme.typography.titleLarge
                        2 -> MaterialTheme.typography.titleMedium
                        else -> MaterialTheme.typography.titleSmall
                    },
                    modifier = Modifier.padding(top = 6.dp),
                )
                is Block.Paragraph -> Text(annotated(block.inlines, linkColor, codeBg, personLink(null), openLink), style = MaterialTheme.typography.bodyLarge)
                is Block.Item -> Row(Modifier.padding(start = (block.indent * 16).dp)) {
                    Text(block.marker, modifier = Modifier.width(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(annotated(block.inlines, linkColor, codeBg, personLink(null), openLink), style = MaterialTheme.typography.bodyLarge)
                }
                is Block.Task -> Row(
                    Modifier.padding(start = (block.indent * 16).dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Checkbox(
                            checked = block.checked,
                            onCheckedChange = onToggle?.let { toggle -> { _: Boolean -> toggle(block.line) } },
                        )
                    }
                    Text(
                        annotated(block.inlines, linkColor, codeBg, personLink(block.line), openLink),
                        style = MaterialTheme.typography.bodyLarge,
                        textDecoration = if (block.checked) TextDecoration.LineThrough else null,
                        color = if (block.checked) MaterialTheme.colorScheme.onSurfaceVariant else Color.Unspecified,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    // Когда пункт отмечен: «14:32», «вчера в 09:05» — мелко рядом с зачёркнутым текстом.
                    if (block.checked && block.doneAt != null) {
                        Text(
                            RuText.doneTime(block.doneAt, today, zone),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                    // Комментарий к подпункту: «💬» в конце строки — открывает диалог комментария к этому пункту.
                    if (onComment != null) {
                        Text(
                            "💬",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primaryInk,
                            modifier = Modifier
                                .padding(start = 6.dp)
                                .clip(chipShape())
                                .clickable(onClickLabel = tr("Комментарий к пункту"), onClick = { onComment(block.line) })
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    // Редактору — кому поручена строка: «Кому» у строки, где человека ещё нет; где он есть, метка сама открывает выбор.
                    if (onAssign != null && block.inlines.none { it is Inline.Mention && people.idOf(it.text) != null }) {
                        Text(
                            tr("Кому"),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primaryInk,
                            modifier = Modifier.clickable(onClickLabel = tr("Кто выполняет"), onClick = { onAssign(block.line) }).padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                is Block.Quote -> Row {
                    Box(Modifier.width(3.dp).size(3.dp, 22.dp).background(MaterialTheme.colorScheme.outlineVariant))
                    Text(
                        annotated(block.inlines, linkColor, codeBg, personLink(null), openLink),
                        style = MaterialTheme.typography.bodyLarge,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }
                is Block.Code -> Text(
                    block.text,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.fillMaxWidth().background(codeBg, RoundedCornerShape(8.dp)).padding(10.dp),
                )
                Block.Rule -> HorizontalDivider(Modifier.padding(vertical = 6.dp))
            }
        }
    }
}

/** [person] — метка человека по имени из «[[Имя]]»: null — показать текст как набран. [openLink] — открыть адрес ссылки. */
private fun annotated(inlines: List<Inline>, linkColor: Color, codeBg: Color, person: (String) -> LinkAnnotation?, openLink: (String) -> Unit): AnnotatedString =
    buildAnnotatedString {
        for (i in inlines) {
            when (i) {
                is Inline.Plain -> append(i.text)
                is Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(i.text) }
                is Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(i.text) }
                is Inline.BoldItalic -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) { append(i.text) }
                is Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(i.text) }
                is Inline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) { append(i.text) }
                // Слушатель свой: ссылка без него уходит в системный обработчик, и `file://` там роняет окно.
                is Inline.Link -> safeLinkUrl(i.url)?.let { url ->
                    withLink(LinkAnnotation.Clickable("link:$url", TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))) { openLink(url) }) { append(i.text) }
                } ?: append(i.text)
                is Inline.Mention -> person(i.text)?.let {
                    withLink(it) { append((if (it is LinkAnnotation.Clickable && it.tag.startsWith("person:")) "👤 " else "") + i.label) }
                } ?: append("[[" + i.label + "]]")
            }
        }
    }

/**
 * Кнопка «раскрыть» под задачей: подпункты, ссылки и текст описания прямо в списке,
 * подпункты отмечаются без открытия задачи.
 */
@Composable
fun BodyToggle(body: String, expanded: Boolean, onExpand: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    if (body.isBlank()) return
    // Текст разбирается один раз на текст и язык: подпись строки не зависит от перерисовок списка.
    val label = remember(body, Strings.lang) {
        val (done, total) = Markdown.checklist(body)
        when {
            total > 0 -> "☑ $done/$total"
            Markdown.parse(body).any { b -> b is Block.Item } -> tr("список")
            else -> tr("описание")
        }
    }
    Text(
        label + if (expanded) "  ▲" else "  ▼",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primaryInk,
        modifier = modifier
            .clip(chipShape())
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
            .clickable { onExpand(!expanded) }
            .padding(horizontal = 8.dp, vertical = 1.dp),
    )
}

/** Раскрытое описание под задачей; [onComment] — «💬» у подпунктов (номер строки). */
@Composable
fun ExpandedBody(body: String, onBodyChange: (String) -> Unit, modifier: Modifier = Modifier, onComment: ((Int) -> Unit)? = null) {
    MarkdownView(
        body,
        modifier = modifier,
        onToggle = { line -> onBodyChange(Markdown.toggleTask(body, line)) },
        onComment = onComment,
    )
}
