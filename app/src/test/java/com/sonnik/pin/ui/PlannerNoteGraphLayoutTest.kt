package com.sonnik.pin.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import org.junit.Assert.*
import org.junit.Test

class PlannerNoteGraphLayoutTest {
    @Test fun overviewFits308NodesAndSeparatesNeighbours() {
        val ids = List(308) { "n$it" }
        val links = buildSet {
            for (i in 4..135) {
                add(ids[i] to ids[i % 4])
                add(ids[i] to ids[i + 132])
            }
        }
        val graph = GraphTopology(ids, links)
        val layout = graph.arrange()
        assertArrayEquals(layout.points, graph.arrange().points)
        for (size in listOf(Size(320f, 340f), Size(360f, 625f), Size(1140f, 540f))) {
            val view = layout.Frame(size, 1f, GraphCamera())
            val screen = Rect(Offset.Zero, size)
            for (i in ids.indices) {
                val p = view.point(i)
                val r = view.radius(i)
                assertTrue("Узел $i вне холста", screen.contains(p - Offset(r, r)) && screen.contains(p + Offset(r, r)))
                assertEquals(i, view.hit(p))
                for (j in 0 until i) {
                    assertTrue("Совпали $i и $j", (p - view.point(j)).getDistance() > r + view.radius(j))
                }
            }
        }
        fun distance(a: Int, b: Int) = (layout.points[a] - layout.points[b]).getDistance()
        val pairs = (4..135).map { distance(it, it + 132) }.average()
        val others = (4..135).map { distance(it, it + 133) }.average()
        assertTrue("Связанные записи разошлись: $pairs, остальные: $others", pairs < others * .5)
        val ownGroup = (4..135).map { distance(it, it % 4) }.average()
        val nextGroup = (4..135).map { distance(it, (it + 1) % 4) }.average()
        assertTrue("Группы перемешались", ownGroup < nextGroup * .6)
    }

    @Test fun filteredAndReciprocalLinksCountOnce() {
        val graph = GraphTopology(listOf("a", "b", "c"), setOf("a" to "b", "b" to "a", "a" to "a", "c" to "hidden"))
        assertEquals(setOf(0 to 1), graph.edges)
        assertArrayEquals(intArrayOf(1, 1, 0), graph.degree)
        val size = Size(400f, 600f)
        val center = Offset(200f, 300f)
        val single = GraphTopology(listOf("a"), emptySet()).arrange().Frame(size, 2f, GraphCamera())
        assertEquals(center, single.point(0))
        assertEquals(0, single.hit(center))
        assertNull(single.hit(Offset.Zero))
        assertNull(GraphTopology(emptyList(), emptySet()).arrange().Frame(size, 2f, GraphCamera()).hit(center))
    }

    @Test fun zoomKeepsAnchorAndPanningMovesOnlyTheMap() {
        val graph = GraphTopology(listOf("a", "b", "c"), setOf("a" to "b")).arrange()
        val camera = GraphCamera(pan = Offset(35f, 18f))
        val size = Size(900f, 1200f)
        val original = graph.Frame(size, 2f, camera)
        val shift = Offset(68f, -21f)
        val anchor = original.point(0) - Offset(450f, 600f)
        val moved = graph.Frame(size, 2f, camera.move(1.7f, anchor, shift))
        val target = original.point(0) + shift
        assertTrue((moved.point(0) - target).getDistance() < .001f)
        assertEquals(0, moved.hit(target))
        val spacing = original.point(1) - original.point(0)
        assertTrue(((moved.point(1) - moved.point(0)) - spacing * 1.7f).getDistance() < .001f)
    }

    @Test fun crowdedLabelsNeverCoverNodesOrOtherLabels() {
        val size = Size(320f, 220f)
        val labels = GraphLabels(size, 2f)
        val points = List(12) { Offset(40f + it % 4 * 80f, 30f + it / 4 * 80f) }
        points.forEach { labels.reserve(it, 10f) }
        val placed = points.mapNotNull { labels.place(it, 10f, Size(126f, 20f)) }
        assertTrue(placed.isNotEmpty())
        for ((i, rect) in placed.withIndex()) {
            assertTrue(rect.left >= 0 && rect.top >= 0 && rect.right <= size.width && rect.bottom <= size.height)
            assertFalse(placed.take(i).any { it.overlaps(rect) })
            assertFalse(points.any { rect.overlaps(Rect(it, 10f)) })
        }
        assertNull(labels.place(points.first(), 10f, Size(500f, 500f)))
    }
}
