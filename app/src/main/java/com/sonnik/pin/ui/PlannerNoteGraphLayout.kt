package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import kotlin.math.*

private const val REPEL_RANGE = 180f
private const val SEED_RADIUS = 65f

/** Индексы соответствуют видимым документам. Встречные ссылки образуют одну пружину. */
internal class GraphTopology(keys: List<String>, links: Set<Pair<String, String>>) {
    val degree = IntArray(keys.size)
    val edges = buildSet {
        val index = keys.withIndex().associate { it.value to it.index }
        for ((from, to) in links) {
            val a = index[from] ?: continue
            val b = index[to] ?: continue
            if (a != b && add(min(a, b) to max(a, b))) {
                degree[a]++
                degree[b]++
            }
        }
    }

    // Соседние ветви начинаются поблизости. Иначе центры несвязанных групп тянут
    // листья с противоположных концов карты и застревают вместе в середине.
    private fun seed(points: Array<Offset>): Array<Offset> {
        val neighbours = Array(points.size) { mutableListOf<Int>() }
        for ((a, b) in edges) {
            neighbours[a].add(b)
            neighbours[b].add(a)
        }
        val visited = BooleanArray(points.size)
        val order = mutableListOf<Int>()
        val stack = ArrayDeque<Int>()
        for (root in points.indices) {
            if (visited[root] || degree[root] == 0) continue
            stack.addLast(root)
            while (stack.isNotEmpty()) {
                val i = stack.removeLast()
                if (visited[i]) continue
                visited[i] = true
                order.add(i)
                for (j in neighbours[i]) if (!visited[j]) stack.addLast(j)
            }
        }
        // Делим начальное облако пополам поочерёдно по X и Y. Одиночные записи остаются снаружи.
        fun split(start: Int, end: Int, byX: Boolean) {
            if (end - start < 2) return
            points.sortWith(compareBy { if (byX) it.x else it.y }, start, end)
            val middle = (start + end) / 2
            split(start, middle, !byX)
            split(middle, end, !byX)
        }
        split(0, order.size, true)
        for (i in points.indices) if (!visited[i]) order.add(i)
        return points.copyOf().apply { for (i in order.indices) this[order[i]] = points[i] }
    }

    /** Короткая симуляция при изменении графа. Сдвиги карты и масштаб не запускают её заново. */
    fun arrange(checkActive: () -> Unit = {}): GraphLayout {
        val n = degree.size
        val initial = Array(n) { i ->
            val angle = i * 2.39996323
            Offset(cos(angle).toFloat(), sin(angle).toFloat()) * (SEED_RADIUS * sqrt(i.toFloat()))
        }
        val points = if (n > 12 && edges.isNotEmpty()) seed(initial) else initial
        val forces = Array(n) { Offset.Zero }
        val cells = Neighbours(n)
        val rounds = if (n > 2000) 48 else 96
        if (n > 1 && edges.isNotEmpty()) repeat(rounds) { step ->
            checkActive()
            // Более слабое притяжение к центру удерживает отдельные записи рядом с группами.
            for (i in points.indices) forces[i] = points[i] * (if (degree[i] == 0) -.008f else -.003f)
            for ((a, b) in edges) {
                val delta = points[b] - points[a]
                val distance = delta.getDistance().coerceAtLeast(1f)
                val spring = delta * (.24f * (1f - 106f / distance))
                forces[a] += spring / degree[a].toFloat()
                forces[b] -= spring / degree[b].toFloat()
            }
            cells.pairs(points) { a, b, delta, distance ->
                val force = 1f - distance / REPEL_RANGE
                val hub = max(degree[a], degree[b]) >= 6
                val push = delta * (force * force * (if (hub) 140f else 48f) / distance)
                forces[a] -= push
                forces[b] += push
            }
            val cooling = 1f - .92f * step / rounds
            for (i in points.indices) {
                val force = forces[i]
                points[i] += force * (cooling * min(1f, 90f / force.getDistance().coerceAtLeast(1f)))
            }
        }
        // Даже у очень плотной группы радиус каждой точки ограничен расстоянием до соседа.
        val spacing = FloatArray(n) { REPEL_RANGE }
        cells.pairs(points) { a, b, _, distance ->
            spacing[a] = min(spacing[a], distance)
            spacing[b] = min(spacing[b], distance)
        }
        return GraphLayout(points, degree, spacing)
    }

    /** Проверяем отталкивание только внутри своей и восьми соседних ячеек. */
    private class Neighbours(n: Int) {
        // Массивы переиспользуются между шагами. Крайние ячейки принимают и вылетевшие за сетку точки.
        private val middle = ceil(SEED_RADIUS * sqrt(n.toFloat()) / REPEL_RANGE).toInt() + 3
        private val width = 2 * middle + 1
        private val heads = IntArray(width * width)
        private val next = IntArray(n)
        private fun cell(v: Float) = (floor(v / REPEL_RANGE).toInt() + middle).coerceIn(1, width - 2)

        inline fun pairs(points: Array<Offset>, visit: (Int, Int, Offset, Float) -> Unit) {
            heads.fill(-1)
            for ((i, p) in points.withIndex()) {
                val x = cell(p.x)
                val y = cell(p.y)
                for (u in x - 1..x + 1) for (v in y - 1..y + 1) {
                    var j = heads[u + v * width]
                    while (j >= 0) {
                        val delta = points[j] - p
                        val d2 = delta.getDistanceSquared()
                        if (d2 < REPEL_RANGE * REPEL_RANGE) {
                            if (d2 < .0001f) visit(i, j, Offset(1f, 0f), 1f)
                            else visit(i, j, delta, sqrt(d2))
                        }
                        j = next[j]
                    }
                }
                val bucket = x + y * width
                next[i] = heads[bucket]
                heads[bucket] = i
            }
        }
    }
}

internal class GraphLayout(val points: Array<Offset>, degree: IntArray, private val spacing: FloatArray) {
    private val radius = FloatArray(points.size) { 9f + 2f * sqrt(degree[it].toFloat()).coerceAtMost(6f) }
    private val bounds = if (points.isEmpty()) Rect.Zero else Rect(
        points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y }
    )

    /** Одна проекция для рисования и нажатий. В обзоре помещается весь граф. */
    inner class Frame(size: Size, val density: Float, camera: GraphCamera) {
        private val center = size.center + camera.pan
        private val margin = if (points.size <= 12) 48f else 20f
        private fun fit(view: Float, span: Float) =
            ((view / density - 2 * margin).coerceAtLeast(view / density * .5f) / span.coerceAtLeast(1f))
        private val fitX = fit(size.width, bounds.width)
        private val fitY = fit(size.height, bounds.height)
        private val base = minOf(fitX, fitY, 1f)
        private val stretch = if (points.size > 12) 1.65f else 1f
        private val sx = min(fitX, base * stretch) * camera.zoom * density
        private val sy = min(fitY, base * stretch) * camera.zoom * density
        val scale = base * camera.zoom

        fun point(i: Int): Offset {
            val p = points[i] - bounds.center
            return center + Offset(p.x * sx, p.y * sy)
        }

        fun radius(i: Int) = min(radius[i] * min(1f, scale * 1.8f), spacing[i] * scale * .39f) * density

        fun hit(tap: Offset): Int? {
            val nearest = points.indices.minByOrNull { (point(it) - tap).getDistanceSquared() } ?: return null
            return nearest.takeIf { (point(it) - tap).getDistance() <= 24f * density }
        }
    }
}

internal data class GraphCamera(val zoom: Float = 1f, val pan: Offset = Offset.Zero) {
    /** Якорь отсчитывается от центра холста. При щипке сохраняем точку под пальцами. */
    fun move(factor: Float, anchor: Offset = Offset.Zero, shift: Offset = Offset.Zero): GraphCamera {
        val next = (zoom * factor).coerceIn(.5f, 64f)
        return GraphCamera(next, anchor + (pan - anchor) * (next / zoom) + shift)
    }
}

/** Проверяем фактическую ширину текста, включая масштаб шрифта. Узлы резервируются до подписей. */
internal class GraphLabels(private val size: Size, private val gap: Float) {
    private val occupied = mutableListOf<Rect>()

    fun reserve(point: Offset, radius: Float) {
        occupied.add(Rect(point, radius))
    }

    fun place(point: Offset, radius: Float, label: Size): Rect? {
        val x = (point.x - label.width / 2).coerceIn(gap, max(gap, size.width - label.width - gap))
        val y = point.y - label.height / 2
        val d = radius + 2 * gap
        val below = point.y + d
        val above = point.y - d - label.height
        val right = point.x + d
        val left = point.x - d - label.width
        for (start in listOf(Offset(x, below), Offset(x, above), Offset(right, y), Offset(left, y),
            Offset(right, below), Offset(left, below), Offset(right, above), Offset(left, above))) {
            val rect = Rect(start, label).inflate(gap)
            if (rect.left < 0 || rect.top < 0 || rect.right > size.width || rect.bottom > size.height) continue
            if (occupied.none { it.overlaps(rect) }) {
                occupied.add(rect)
                return rect
            }
        }
        return null
    }
}
