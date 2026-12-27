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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.*
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

@Composable
internal fun NoteGraph(docs: Documents, focus: String, close: () -> Unit, open: (PinDocument) -> Unit) {
    var kind by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var tag by remember { mutableStateOf("") }
    var archive by remember { mutableStateOf(false) }
    val local = remember(docs, focus) {
        if (focus.isEmpty()) emptySet() else (docs.related(focus, true) + docs.related(focus, false)).map { it.key }.toSet() + focus
    }
    val degrees = remember(docs) {
        buildMap<String, Int> {
            for ((a, b) in docs.edges) {
                put(a, getOrDefault(a, 0) + 1)
                put(b, getOrDefault(b, 0) + 1)
            }
        }
    }
    val nodes = remember(docs, focus, archive, tag, folder, kind) {
        docs.all.filter { doc ->
            (focus.isEmpty() || doc.key in local) && (archive || !doc.archived || doc.key == focus) &&
                (kind.isEmpty() || kind == doc.kind) && (tag.isEmpty() || tag in doc.tags) &&
                (folder.isEmpty() || doc.note?.folder == folder)
        }.sortedWith(compareByDescending<PinDocument> { it.key == focus }
            .thenByDescending { degrees[it.key] ?: 0 }.thenBy { it.key })
    }
    val keys = remember(nodes) { nodes.map { it.key } }
    val topology = remember(keys, docs.edges) { GraphTopology(keys, docs.edges) }
    val camera = remember(topology) { mutableStateOf(GraphCamera()) }
    val types = remember(docs) { docs.all.distinctBy { it.kind } }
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
        } else GraphMap(Modifier.weight(1f).fillMaxWidth(), topology, nodes, types, focus, camera, open)

        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            val less = tr("Уменьшить граф")
            val more = tr("Увеличить граф")
            IconButton({ camera.value = camera.value.move(1f / 1.3f) }, Modifier.semantics { contentDescription = less }) {
                Text("−", style = MaterialTheme.typography.titleLarge)
            }
            PinTextButton({ camera.value = GraphCamera() }) { Text(tr("По центру")) }
            IconButton({ camera.value = camera.value.move(1.3f) }, Modifier.semantics { contentDescription = more }) {
                Text("+", style = MaterialTheme.typography.titleLarge)
            }
        }
    }
}

@Composable
private fun GraphMap(
    modifier: Modifier, topology: GraphTopology, nodes: List<PinDocument>, types: List<PinDocument>,
    focus: String, viewport: MutableState<GraphCamera>, open: (PinDocument) -> Unit,
) {
    val layout = if (nodes.size <= 32) remember(topology) { topology.arrange() }
    else key(topology) {
        produceState<GraphLayout?>(null) {
            value = withContext(Dispatchers.Default) { topology.arrange { ensureActive() } }
        }.value
    }
    if (layout == null) {
        Box(modifier, contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    val scheme = MaterialTheme.colorScheme
    val colors = remember(scheme, types) {
        val palette = with(scheme) { listOf(primary, secondary, tertiary, error, onSurface, outline,
            lerp(primary, onSurface, .42f), lerp(secondary, onSurface, .42f)) }
        types.mapIndexed { i, doc -> doc.kind to palette[i % palette.size] }.toMap()
    }
    val style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurface)
    val measure = rememberTextMeasurer(cacheSize = 128)
    var camera by viewport
    val currentOpen by rememberUpdatedState(open)
    val currentNodes by rememberUpdatedState(nodes)
    Canvas(modifier.clipToBounds().motionShift(nodes.size.toLong())
        .pointerInput(layout) {
            detectTransformGestures { centroid, shift, factor, _ ->
                camera = camera.move(factor, centroid - size.toSize().center, shift)
            }
        }
        .pointerInput(layout) {
            detectTapGestures { tap ->
                val frame = layout.Frame(size.toSize(), density, camera)
                frame.hit(tap)?.let { currentOpen(currentNodes[it]) }
            }
        }) {
        val frame = layout.Frame(size, density, camera)
        val dots = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
        val line = scheme.onSurface.copy(alpha = if (frame.scale < .5f) .19f else .32f)
        for ((a, b) in topology.edges) {
            val from = frame.point(a)
            val to = frame.point(b)
            if (max(from.x, to.x) < 0 || min(from.x, to.x) > size.width ||
                max(from.y, to.y) < 0 || min(from.y, to.y) > size.height) continue
            drawLine(line, from, to, if (frame.scale < .5f) .7.dp.toPx() else 1.dp.toPx(),
                pathEffect = if (nodes[a].archived || nodes[b].archived) dots else null)
        }
        val gap = 2.dp.toPx()
        val labels = GraphLabels(size, gap)
        val candidates = mutableListOf<Int>()
        fun outerRadius(i: Int) = frame.radius(i) + if (nodes[i].key == focus) 6.dp.toPx() else 0f
        for ((i, doc) in nodes.withIndex()) {
            val point = frame.point(i)
            val radius = frame.radius(i)
            val selected = doc.key == focus
            val outer = outerRadius(i)
            if (point.x !in -outer..size.width + outer || point.y !in -outer..size.height + outer) continue
            val color = colors.getValue(doc.kind)
            if (selected) drawCircle(color.copy(alpha = .18f), outer, point)
            if (doc.archived) drawCircle(color.copy(alpha = .75f), radius, point,
                style = Stroke(min(radius, 2.dp.toPx()), pathEffect = dots))
            else drawCircle(color, radius, point)
            labels.reserve(point, outer)
            // Обзор большого графа подписывает в первую очередь крупные узлы.
            if (selected || nodes.size <= 12 || frame.scale >= .55f ||
                (topology.degree[i] >= 3 && candidates.size < 32)) candidates.add(i)
        }
        val maxWidth = min(154.dp.toPx(), size.width - 2 * gap).toInt().coerceAtLeast(1)
        for (i in candidates) {
            val point = frame.point(i)
            if (point.x !in 0f..size.width || point.y !in 0f..size.height) continue
            val text = measure.measure(nodes[i].title, style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                constraints = Constraints(maxWidth = maxWidth))
            val rect = labels.place(point, outerRadius(i), text.size.toSize()) ?: continue
            drawRoundRect(scheme.surface.copy(alpha = .94f), rect.topLeft, rect.size, CornerRadius(4.dp.toPx()))
            drawText(text, topLeft = rect.topLeft + Offset(gap, gap))
        }
    }
}

@Composable
private fun GraphFilter(label: String, on: Boolean, toggle: () -> Unit) {
    DropdownMenuItem({ Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }, toggle,
        modifier = Modifier.semantics { selected = on },
        trailingIcon = { if (on) Icon(PinIcons.Check, null, tint = MaterialTheme.colorScheme.primary) })
}
