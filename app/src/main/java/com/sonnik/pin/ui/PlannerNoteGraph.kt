package com.sonnik.pin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.tr
import kotlin.math.*

@Composable
internal fun NoteGraph(docs: Documents, focus: String, close: () -> Unit, open: (PinDocument) -> Unit) {
    var kind by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var archive by remember { mutableStateOf(false) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    val local = remember(docs, focus) { (docs.related(focus, true) + docs.related(focus, false)).map { it.key }.toSet() + focus }
    val degrees = remember(docs) { docs.edges.flatMap { listOf(it.first, it.second) }.groupingBy { it }.eachCount() }
    val nodes = remember(docs, focus, archive, tag, folder, kind) {
        docs.all.filter { doc ->
            (focus.isEmpty() || doc.key in local) && (archive || !doc.archived || doc.key == focus) &&
                (kind.isEmpty() || kind == doc.kind) && (tag.isEmpty() || tag in doc.tags) &&
                (folder.isEmpty() || doc.note?.folder == folder)
        }.sortedWith(compareByDescending<PinDocument> { it.key == focus }
            .thenByDescending { degrees[it.key] ?: 0 }.thenBy { it.key })
    }
    LaunchedEffect(kind, tag, folder, archive) { pan = Offset.Zero }
    val positions = remember(nodes) {
        nodes.mapIndexed { i, doc ->
            val theta = i * 2.39996323
            val radius = 86f * sqrt(i.toFloat())
            doc.key to Offset(cos(theta).toFloat() * radius, sin(theta).toFloat() * radius)
        }.toMap()
    }
    val types = remember(docs) { docs.all.distinctBy { it.kind } }
    val colors = with(MaterialTheme.colorScheme) { listOf(primary, secondary, tertiary, error, onSurface, outline, primaryContainer, secondaryContainer) }
    val ink = MaterialTheme.colorScheme.onSurface
    val style = MaterialTheme.typography.labelSmall.copy(color = ink)
    val measure = rememberTextMeasurer()
    val scale = androidx.compose.ui.platform.LocalDensity.current.density
    // В исходном масштабе оставляем место для подписей небольшого графа, даже в альбомном окне.
    val extent = remember(positions) {
        Offset(positions.values.maxOfOrNull { abs(it.x) } ?: 0f, positions.values.maxOfOrNull { abs(it.y) } ?: 0f)
    }
    fun point(key: String, center: Offset): Offset {
        val p = positions.getValue(key)
        val x = ((center.x / scale - 48) / maxOf(1f, extent.x)).coerceIn(.60f, 1f)
        val y = ((center.y / scale - 38) / maxOf(1f, extent.y)).coerceIn(.60f, 1f)
        return Offset(p.x * x, p.y * y) * (scale * zoom) + center + pan
    }
    fun size(key: String) = (9f + sqrt((degrees[key] ?: 0).toFloat()).coerceAtMost(12f) * 2f) * scale
    var filters by remember { mutableStateOf(false) }
    if (filters) {
        val folders = remember(docs) { docs.all.mapNotNull { it.note?.folder?.ifBlank { null } }.distinct().sorted() }
        val tags = remember(docs) { if (docs.tags) docs.all.flatMap { it.tags }.distinct().sorted() else emptyList() }
        AlertDialog(onDismissRequest = { filters = false }, title = { Text(tr("Фильтры графа")) },
            text = {
                LazyColumn {
                    item { GraphFilter(tr("Архив"), archive) { archive = !archive } }
                    items(types) { type ->
                        GraphFilter(type.typeName, kind == type.kind) { kind = if (kind == type.kind) "" else type.kind }
                    }
                    if (folders.isNotEmpty()) item { HorizontalDivider() }
                    items(folders) { name -> GraphFilter(name, folder == name) { folder = if (folder == name) "" else name } }
                    if (tags.isNotEmpty()) item { HorizontalDivider() }
                    items(tags) { name -> GraphFilter("#" + name, tag == name) { tag = if (tag == name) "" else name } }
                }
            },
            confirmButton = { PinButton({ filters = false }) { Text(tr("Готово")) } },
            dismissButton = { PinTextButton({ archive = false; kind = ""; tag = ""; folder = "" }) { Text(tr("Сбросить")) } })
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            NoteAction(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад"), close)
            Text(tr("Граф") + " · " + nodes.size, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val count = listOf(archive, kind.isNotEmpty(), folder.isNotEmpty(), tag.isNotEmpty()).count { it }
            PinOutlinedButton({ filters = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text(tr("Фильтры графа") + if (count > 0) " · " + count else "")
            }
        }
        HorizontalDivider()
        if (nodes.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(tr("Ничего не найдено"), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().motionShift(nodes.size.toLong())
            .pointerInput(nodes) { detectTransformGestures { _, move, factor, _ ->
                zoom = (zoom * factor).coerceIn(.1f, 6f)
                pan += move
            } }
            .pointerInput(nodes) {
                detectTapGestures { click ->
                    val center = Offset(size.width / 2f, size.height / 2f)
                    nodes.minByOrNull { (point(it.key, center) - click).getDistance() }?.let {
                        if ((point(it.key, center) - click).getDistance() < maxOf(24f * scale, size(it.key))) open(it)
                    }
                }
            }) {
            val dotted = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
            for ((a, b) in docs.edges) if (a in positions && b in positions) {
                val archived = docs.byKey[a]?.archived == true || docs.byKey[b]?.archived == true
                drawLine(ink.copy(alpha = .32f), point(a, center), point(b, center), 1.dp.toPx(), pathEffect = if (archived) dotted else null)
            }
            for (doc in nodes) {
                val position = point(doc.key, center)
                if (position.x !in -120f..size.width + 120f || position.y !in -80f..size.height + 80f) continue
                val radius = size(doc.key)
                val color = colors[types.indexOfFirst { it.kind == doc.kind } % colors.size]
                if (doc.key == focus) drawCircle(color.copy(alpha = .18f), radius + 7.dp.toPx(), position)
                if (doc.archived) drawCircle(color.copy(alpha = .65f), radius, position, style = Stroke(2.dp.toPx(), pathEffect = dotted))
                else drawCircle(color, radius, position)
                if (zoom >= .65f && position.x in 0f..size.width && position.y in 0f..size.height) {
                    val text = measure.measure(doc.title.take(18), style)
                    val x = (position.x - text.size.width / 2f).coerceIn(0f, maxOf(0f, size.width - text.size.width))
                    val below = position.y + radius + 3.dp.toPx()
                    val y = if (below + text.size.height <= size.height) below else position.y - radius - text.size.height - 3.dp.toPx()
                    drawText(text, topLeft = Offset(x, y.coerceAtLeast(0f)))
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            val less = tr("Уменьшить граф")
            val more = tr("Увеличить граф")
            IconButton({ zoom = (zoom / 1.3f).coerceAtLeast(.1f) }, Modifier.semantics { contentDescription = less }) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            PinTextButton({ zoom = 1f; pan = Offset.Zero }) { Text(tr("По центру")) }
            IconButton({ zoom = (zoom * 1.3f).coerceAtMost(6f) }, Modifier.semantics { contentDescription = more }) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun GraphFilter(label: String, on: Boolean, toggle: () -> Unit) {
    DropdownMenuItem({ Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }, toggle,
        modifier = Modifier.semantics { selected = on },
        trailingIcon = { if (on) Icon(PinIcons.Check, null, tint = MaterialTheme.colorScheme.primary) })
}
