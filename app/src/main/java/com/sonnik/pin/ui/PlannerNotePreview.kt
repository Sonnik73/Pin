package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.*

private val headingPrefix = Regex("^#{1,6}\\s+")
private val bulletPrefix = Regex("""^(?:[-+*]|\d{1,3}[.)])\s+""")
private val tableRule = Regex(":?-+:?")
private const val MAX_TABLE_COLUMNS = 40

private fun tableCells(row: String): List<String>? {
    val text = row.trim()
    // Ссылки с псевдонимами [[адрес|имя]] обрабатывает обычный просмотр с переходами.
    if (text.length < 2 || !text.startsWith('|') || !text.endsWith('|') || "[[" in text) return null
    // У строки из тысяч разделителей оставляем исходный текст, не создавая тысячи Text.
    val cells = text.substring(1, text.lastIndex).split('|', limit = MAX_TABLE_COLUMNS + 1)
    return cells.takeIf { it.size <= MAX_TABLE_COLUMNS }?.map { it.trim() }
}

@Composable
private fun NoteTable(rows: List<List<String>>, line: Int, find: NoteFind?) {
    val header = rows.getOrNull(1)?.all(tableRule::matches) == true
    val columns = rows.maxOf { it.size }
    val colors = MaterialTheme.colorScheme
    val grid = colors.outlineVariant
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = maxOf(maxWidth, 94.dp * columns)
        // Общая прокрутка и одна сетка на всю таблицу. Высоту строки задаёт самая высокая ячейка.
        Column(Modifier.horizontalScroll(rememberScrollState()).width(width).border(1.dp, grid).drawWithContent {
            drawContent()
            val thickness = 1.dp.roundToPx().toFloat()
            for (i in 1 until columns) {
                val x = (size.width * i / columns).toInt().toFloat()
                drawRect(grid, Offset(x, 0f), Size(thickness, size.height))
            }
        }) {
            for ((index, cells) in rows.withIndex()) {
                if (header && index == 1) continue
                if (index > 0) HorizontalDivider(color = grid)
                val title = header && index == 0
                Row(Modifier.fillMaxWidth().then(if (title) Modifier.background(colors.surfaceContainerHighest) else Modifier)) {
                    for ((column, cell) in cells.withIndex()) {
                        NoteFindText(AnnotatedString(cell), find, line + index, Modifier.weight(1f).padding(horizontal = 6.dp, vertical = 8.dp),
                            column = column, style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (title) FontWeight.SemiBold else null)
                    }
                    if (cells.size < columns) Spacer(Modifier.weight((columns - cells.size).toFloat()))
                }
            }
        }
    }
}

@Composable
internal fun NotePreview(body: String, path: Set<String>, embeds: Int = 24, focusLine: Int? = null,
    find: NoteFind? = null, anchor: ((Int, Int) -> Unit)? = null, toggle: ((Int) -> Unit)? = null) {
    val access = LocalDocuments.current ?: return
    val nav = LocalNotes.current
    val uri = LocalUriHandler.current
    val ink = MaterialTheme.colorScheme.primary
    val mono = MaterialTheme.colorScheme.surfaceContainerHighest
    val linkStyle = TextLinkStyles(SpanStyle(color = ink, textDecoration = TextDecoration.Underline))
    val visible = remember(body) { DocumentRef.previewBody(body) }
    val checks = remember(visible) { Markdown.parse(visible).filterIsInstance<Markdown.Block.Task>().associateBy { it.line } }
    var fence = ""
    var left = embeds
    val lines = remember(visible) { visible.lines() }
    var tableEnd = 0
    for ((line, row) in lines.withIndex()) {
        if (line < tableEnd) continue
        val raw = row.trimStart()
        if (fence.isNotEmpty()) {
            if (raw.startsWith(fence)) fence = ""
            else NoteFindText(AnnotatedString(row), find, line, Modifier.fillMaxWidth().background(mono), fontFamily = FontFamily.Monospace)
            continue
        }
        if (raw.startsWith("```") || raw.startsWith("~~~")) { fence = raw.take(3); continue }
        if (raw.isBlank()) continue
        if (raw == "---") { HorizontalDivider(); continue }
        val first = tableCells(raw)
        if (first != null) {
            val rows = remember(lines, line) {
                buildList {
                    add(first)
                    for (i in line + 1 until lines.size) add(tableCells(lines[i]) ?: break)
                }
            }
            tableEnd = line + rows.size
            NoteTable(rows, line, find)
            continue
        }
        val check = checks[line]
        val heading = headingPrefix.find(raw)?.value
        val bullet = bulletPrefix.find(raw)?.value
        val content = when {
            check != null -> Markdown.withoutDoneMark(raw.substringAfter(']')).trim()
            heading != null -> raw.drop(heading.length)
            bullet != null -> "• " + raw.drop(bullet.length)
            raw.startsWith("> ") -> "│ " + raw.drop(2)
            else -> raw
        }
        val refs = DocumentRef.parse(content)
        val formatted = buildAnnotatedString {
            fun render(text: String) {
                for (span in Markdown.inline(text)) when (span) {
                    is Markdown.Inline.Bold -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(span.text) }
                    is Markdown.Inline.Italic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(span.text) }
                    is Markdown.Inline.BoldItalic -> withStyle(SpanStyle(fontStyle = FontStyle.Italic, fontWeight = FontWeight.Bold)) { append(span.text) }
                    is Markdown.Inline.Strike -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(span.text) }
                    is Markdown.Inline.Code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = mono)) { append(span.text) }
                    is Markdown.Inline.Link -> withLink(LinkAnnotation.Clickable(span.url, linkStyle) {
                        Markdown.safeUrl(span.url)?.let { url -> runCatching { uri.openUri(url) } }
                    }) { append(span.text) }
                    else -> append(span.text)
                }
            }
            var cursor = 0
            for (ref in refs) {
                render(content.substring(cursor, ref.range.first))
                val doc = access.documents.resolve(ref.target, access.documents.byKey[path.last()])
                withLink(LinkAnnotation.Clickable(ref.target, linkStyle) {
                    when {
                        doc?.note != null -> nav?.show(doc.id, heading = ref.heading)
                        doc != null -> access.open(doc)
                        ref.target.isNotBlank() && '/' !in ref.target -> nav?.show(draft = NoteDraft(ref.target))
                    }
                }) {
                    append(ref.displayLabel(doc))
                    if (doc == null) append(" ?")
                    if (doc?.archived == true) append(" · " + tr("Архив"))
                }
                cursor = ref.range.last + 1
            }
            render(content.substring(cursor))
        }
        val position = if ((heading != null || line == focusLine) && anchor != null) Modifier.onGloballyPositioned {
            anchor(line, it.positionInParent().y.toInt())
        } else Modifier
        val item = if (check != null && toggle != null) {
            position.fillMaxWidth().toggleable(check.checked, role = Role.Checkbox) { toggle(line) }
        } else position
        Row(item.padding(top = if (heading == null) 0.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (check != null) {
                Box(Modifier.size(if (toggle == null) 28.dp else 48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(check.checked, onCheckedChange = null, enabled = toggle != null)
                }
            }
            NoteFindText(formatted, find, line, style = when (heading?.trim()?.length) {
                1 -> MaterialTheme.typography.headlineSmall
                2 -> MaterialTheme.typography.titleLarge
                null -> MaterialTheme.typography.bodyLarge
                else -> MaterialTheme.typography.titleMedium
            }, color = when {
                raw.startsWith("> ") -> ink
                check?.checked == true -> MaterialTheme.colorScheme.onSurfaceVariant
                else -> MaterialTheme.colorScheme.onSurface
            }, textDecoration = if (check?.checked == true) TextDecoration.LineThrough else null)
        }
        for (ref in refs.filter { it.embed }) {
            val doc = access.documents.resolve(ref.target, access.documents.byKey[path.last()]) ?: continue
            if (doc.key in path || path.size >= 4 || left <= 0) continue
            // Ограничиваем и ширину разветвления, чтобы повторные вставки не разрастались в геометрической прогрессии.
            val share = minOf(left, if (path.size == 1) 8 else 2)
            left -= share
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    NotePreview(DocumentRef.section(doc.body, ref.heading), path + doc.key, share - 1)
                }
            }
        }
    }
}
