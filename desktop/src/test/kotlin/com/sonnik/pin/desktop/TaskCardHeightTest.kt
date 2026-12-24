package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.showPriority
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.EntryType
import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Карточка задачи показывает все свои метки — список, время, теги, ответственных и «описание», — сколько бы строк те
 * ни заняли. Высота карточки прикидывалась как «минимальная высота» ряда, и при прикидке каждая метка считалась не шире
 * одного слова: с несколькими ответственными строка меток переносилась, карточка оставалась высотой в одну строку, и
 * кнопка «описание» со второй строки обрезалась (ошибка в 1.11).
 *
 * Рисуется без экрана, через тему приложения ([PinTheme]); доступа к элементам у такой сцены нет, поэтому считается
 * по снимку: метка — «таблетка» цвета primary поверх фона карточки.
 */
class TaskCardHeightTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L
    private val people = listOf("Аня", "Борис", "Вика", "Гриша", "Даша", "Егор", "Женя", "Зоя", "Ира", "Коля", "Люба", "Миша").mapIndexed { i, n ->
        PersonEntity("p$i", n, "FRIEND", createdAt = t0, updatedAt = t0)
    }
    private val lists = listOf(ListEntity("work", "Работа", "BLUE", 0, t0, t0))

    /** Карточка с угла в 12 пикселях от края сцены: [image] — весь снимок, [pill] — цвет метки, [stripe] — цвет полосы списка. */
    private class Card(val height: Int, val image: java.awt.image.BufferedImage?, val pill: Color, val stripe: Color)

    /** Карточка задачи с описанием в одну строку и таким числом ответственных; [list] — с полосой списка. */
    private fun card(responsible: Int, width: Int, density: Float = 1f, list: Boolean = false, dark: Boolean = false, shot: Boolean = false): Card {
        val entry = EntryEntity(
            id = "1", type = EntryType.ONE_TIME.name, title = "Позвонить", body = "Описание задачи", dueDay = today, originalDay = today,
            personId = people.firstOrNull()?.id, personIds = people.take(responsible).joinToString(",") { it.id },
            listId = if (list) "work" else null, createdAt = t0, updatedAt = t0,
        )
        val data = PinData(listOf(entry), people, if (list) lists else emptyList(), emptyList(), emptyMap())
        var height = 0
        var pill = Color.Unspecified
        var stripe = Color.Unspecified
        val scale = ((width + 40) * density).roundToInt() to (400 * density).roundToInt()
        val scene = ImageComposeScene(scale.first, scale.second, Density(density)) {
            PinTheme(dark) {
                // Метка — primary с прозрачностью 0,10 поверх фона карточки.
                pill = lerp(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.colorScheme.primary, 0.10f)
                stripe = listColor("BLUE")
                Column(Modifier.padding(12.dp)) {
                    Box(Modifier.width(width.dp).onSizeChanged { height = it.height }) { TaskCard(entry.toSnapshot()!!, entry, data, today) }
                }
            }
        }
        try {
            scene.render() // первый кадр — раскладка
            val png = scene.render(1_000_000_000L).encodeToData(EncodedImageFormat.PNG) ?: error("снимок не закодировался")
            // Снимок читается обратно из PNG: так пиксели получаются одинаково на любой графической подсистеме.
            val image = if (shot) ImageIO.read(ByteArrayInputStream(png.bytes)) else null
            return Card(height, image, pill, stripe)
        } finally {
            scene.close()
        }
    }

    /** Снимок в PNG — 8 бит на канал: цвета сравниваются с допуском в два шага. */
    private fun same(argb: Int, color: Color) = listOf(0, 8, 16).all { shift -> abs(((argb shr shift) and 255) - ((color.toArgb() shr shift) and 255)) <= 2 }

    /** Сколько меток видно на карточке: по строкам меток; в каждой — отрезки цвета метки на второй строке сверху, шире 16 пикселей. */
    private fun visiblePills(c: Card, width: Int, density: Float): Int {
        val image = requireNotNull(c.image)
        val origin = (12 * density).roundToInt()
        val w = (width * density).roundToInt()
        val edge = density.roundToInt().coerceAtLeast(1)
        val rows = Array(c.height) { y -> BooleanArray(w) { x -> same(image.getRGB(origin + x, origin + y), c.pill) } }
        var pills = 0
        var y = 0
        while (y < c.height) {
            if (rows[y].none { it }) { y++; continue }
            val top = y
            while (y < c.height && rows[y].any { it }) y++
            // Строка меток выше 12 dp; более тонкое — кромки и сглаженные края.
            if (y - top >= (12 * density).roundToInt()) {
                var run = 0
                for (x in 0 until w) {
                    if (rows[(top + edge).coerceAtMost(y - 1)][x]) run++ else { if (run >= (16 * density).roundToInt()) pills++; run = 0 }
                }
                if (run >= (16 * density).roundToInt()) pills++
            }
        }
        return pills
    }

    @Test
    fun `все метки карточки видны, сколько бы строк они ни заняли`() {
        for (density in listOf(1f, 1.5f, 2f)) {
            val scale = "масштаб ${(density * 100).toInt()}%"
            val one = card(1, 420, density).height
            assertEquals("$scale: одна метка помещается — карточка той же высоты", card(0, 420, density).height, one)
            for ((responsible, list) in listOf(5 to false, 12 to false, 12 to true)) {
                val what = "$scale: ответственных $responsible${if (list) ", со списком" else ""} в строку 420 dp"
                val c = card(responsible, 420, density, list = list, shot = true)
                assertTrue("$what: карточка осталась высотой в одну строку меток", c.height > one)
                // Список в строке сведений — цветной текст, не таблетка; таблетки — ответственные и «описание».
                assertEquals("$what: видно меток", responsible + 1, visiblePills(c, 420, density))
            }
        }
    }

    /** Полоса списка — вдоль левого края на всю высоту карточки, и когда метки заняли несколько строк. */
    @Test
    fun `полоса списка — во всю высоту карточки`() {
        for (dark in listOf(false, true)) for (responsible in listOf(0, 12)) {
            val what = "тема ${if (dark) "тёмная" else "светлая"}, ответственных $responsible"
            val c = card(responsible, 420, list = true, dark = dark, shot = true)
            val pixels = requireNotNull(c.image)
            val top = 12
            val bottom = 12 + c.height
            // Полоса — 4 пикселя от края карточки (карточка начинается на 12-й); точки — подальше от скруглённых углов.
            for (y in listOf(top + 14, (top + bottom) / 2, bottom - 14)) {
                assertTrue("$what: полоса списка на высоте $y не цвета списка", same(pixels.getRGB(13, y), c.stripe) && same(pixels.getRGB(14, y), c.stripe))
                assertTrue("$what: правее полосы на высоте $y — фон карточки, а не полоса", !same(pixels.getRGB(20, y), c.stripe))
            }
        }
    }

    @Test
    fun `важность выделяет открытые задачи, включая перенесённые и без даты`() {
        val task = EntryEntity(
            id = "1", type = EntryType.ONE_TIME.name, title = "Звонок", priority = Priority.HIGH.level,
            dueDay = today, originalDay = today - 2, rollovers = 2, createdAt = t0, updatedAt = t0,
        ).toSnapshot()!!
        assertTrue(task.showPriority(canToggle = true, undated = false))
        assertTrue(task.showPriority(canToggle = false, undated = true))
        for (status in TaskStatus.entries - TaskStatus.OPEN) {
            assertTrue(!task.copy(status = status).showPriority(true, false))
        }
        for (priority in listOf(Priority.NORMAL, Priority.LOW)) {
            assertTrue(!task.copy(priority = priority).showPriority(true, false))
        }
        for (kind in EntryType.entries) {
            assertEquals(kind == EntryType.ONE_TIME || kind == EntryType.RECURRING,
                task.copy(type = kind).showPriority(true, false))
        }
        assertTrue(!task.copy(type = EntryType.RECURRING).showPriority(canToggle = false, undated = false))
    }

    @Test
    fun `рамка важной задачи пульсирует только в активном окне и останавливается после выполнения`() {
        val entry = EntryEntity(
            id = "1", type = EntryType.ONE_TIME.name, title = "Смета", priority = Priority.HIGH.level,
            dueDay = today, originalDay = today, createdAt = t0, updatedAt = t0,
        )
        val data = PinData(listOf(entry), emptyList(), emptyList(), emptyList(), emptyMap())
        val task = mutableStateOf(entry.toSnapshot()!!)
        val active = mutableStateOf(true)
        val window = object : WindowInfo { override val isWindowFocused get() = active.value }
        val scene = ImageComposeScene(460, 160, Density(1f)) {
            CompositionLocalProvider(LocalWindowInfo provides window) {
                PinTheme(dark = true, palette = ThemePalette.CRYSTAL, style = PinStyle.CLASSIC) {
                    Column(Modifier.padding(12.dp)) {
                        Box(Modifier.width(420.dp)) { TaskCard(task.value, entry, data, today) }
                    }
                }
            }
        }
        var time = 0L
        fun edge(ms: Long = 16): Int {
            time += ms * 1_000_000L
            // Сначала доставляем новое время анимации, затем читаем кадр после перерисовки.
            scene.render(time).close()
            return scene.render(time).use { image ->
                image.encodeToData(EncodedImageFormat.PNG)!!.use { png ->
                    ImageIO.read(ByteArrayInputStream(png.bytes)).getRGB(431, 36) and 255
                }
            }
        }
        try {
            repeat(5) { edge() }
            val dim = edge()
            val bright = edge(2400)
            assertTrue("Синий канал рамки: $dim → $bright", bright > dim + 55)
            assertTrue(abs(edge(2400) - dim) < 10)
            active.value = false
            repeat(4) { edge() }
            val fixed = edge()
            assertTrue(fixed in (dim + 1) until bright)
            assertEquals(fixed, edge(2400))
            active.value = true
            repeat(5) { edge() }
            assertTrue(edge(2400) > fixed)
            task.value = task.value.copy(status = TaskStatus.DONE)
            repeat(6) { edge() }
            val closed = edge()
            assertTrue(closed < dim)
            assertEquals(closed, edge(2400))
            assertTrue(!scene.hasInvalidations())
        } finally {
            scene.close()
        }
    }
}
