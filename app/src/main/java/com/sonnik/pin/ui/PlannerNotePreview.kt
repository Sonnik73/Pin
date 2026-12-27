package com.sonnik.pin.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
private val tableRule = Regex("""^[| :\-]+$""")

@Composable
internal fun NotePreview(body: String, path: Set<String>, embeds: Int = 24, anchor: ((Int, Int) -> Unit)? = null, toggle: ((Int) -> Unit)? = null) {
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
    for ((line, row) in visible.lines().withIndex()) {
        val raw = row.trimStart()
        if (fence.isNotEmpty()) {
            if (raw.startsWith(fence)) fence = ""
            else Text(row, Modifier.fillMaxWidth().background(mono), fontFamily = FontFamily.Monospace)
            continue
        }
        if (raw.startsWith("```") || raw.startsWith("~~~")) { fence = raw.take(3); continue }
        if (raw.isBlank()) continue
        if (raw == "---") { HorizontalDivider(); continue }
        if (raw.startsWith('|') && raw.endsWith('|') && "[[" !in raw) {
            if (!tableRule.matches(raw)) Row(Modifier.fillMaxWidth()) {
                for (cell in raw.drop(1).dropLast(1).split('|')) {
                    Text(cell.trim(), Modifier.weight(1f).border(1.dp, MaterialTheme.colorScheme.outlineVariant).padding(6.dp))
                }
            }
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
        val position = if (heading != null && anchor != null) Modifier.onGloballyPositioned {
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
            Text(formatted, style = when (heading?.trim()?.length) {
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
