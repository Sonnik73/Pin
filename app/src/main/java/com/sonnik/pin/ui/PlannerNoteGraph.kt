package com.sonnik.pin.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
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
    fun point(key: String, center: Offset) = positions.getValue(key) * (scale * zoom) + center + pan
    fun size(key: String) = (9f + sqrt((degrees[key] ?: 0).toFloat()).coerceAtMost(12f) * 2f) * scale
    Column(Modifier.fillMaxSize()) {
        NoteStrip {
            PinTextButton(close) { Text("‹ " + tr("Назад")) }
            Text(tr("Граф") + " · " + nodes.size)
            PinTextButton({ zoom = (zoom / 1.3f).coerceAtLeast(.1f) }) { Text("−") }
            PinTextButton({ zoom = (zoom * 1.3f).coerceAtMost(6f) }) { Text("+") }
            PinTextButton({ zoom = 1f; pan = Offset.Zero }) { Text(tr("По центру")) }
        }
        NoteStrip {
            PinFilterChip(archive, { archive = !archive }, { Text(tr("Архив")) })
            for (type in types) PinFilterChip(kind == type.kind, { kind = if (kind == type.kind) "" else type.kind }, { Text(type.typeName) })
        }
        NoteStrip {
            for (name in docs.all.mapNotNull { it.note?.folder?.ifBlank { null } }.distinct()) {
                PinFilterChip(name == folder, { folder = if (folder == name) "" else name }, { Text("▸ " + name) })
            }
            if (docs.tags) for (name in docs.all.flatMap { it.tags }.distinct()) PinFilterChip(tag == name,
                { tag = if (tag == name) "" else name }, { Text("#" + name) })
        }
        Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().motionShift(nodes.size.toLong())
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
                if (doc.archived) drawCircle(color.copy(alpha = .65f), radius, position, style = Stroke(2.dp.toPx(), pathEffect = dotted))
                else drawCircle(color, radius, position)
                if (zoom >= .65f) {
                    val text = measure.measure(doc.title.take(18), style)
                    drawText(text, topLeft = position + Offset(-text.size.width / 2f, radius + 3.dp.toPx()))
                }
            }
        }
    }
}
