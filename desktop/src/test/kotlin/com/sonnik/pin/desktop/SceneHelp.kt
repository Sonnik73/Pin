package com.sonnik.pin.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.skia.EncodedImageFormat

/** Допуск для красного текста кнопки, по которой только что щёлкнули: она держит фокус и рисуется с подсветкой — десятая часть её цвета поверх, текст сдвигается на 2–3 шага. Больше нельзя: основной цвет темы тоже красноватый. */
internal const val FOCUSED_TEXT_TOLERANCE = 10

/**
 * Сцена без экрана для тестов окон: снимок, цвета с допуском, щелчок, отрезки линии и прямоугольник цвета. Как в
 * [SearchFiltersTest]: доступа к элементам у такой сцены нет, поэтому всё считается по снимку.
 */
@OptIn(ExperimentalComposeUiApi::class)
internal class Scene(width: Int, height: Int, val density: Float, content: @Composable () -> Unit) : AutoCloseable {
    val scene = ImageComposeScene((width * density).roundToInt(), (height * density).roundToInt(), Density(density)) { content() }
    lateinit var image: java.awt.image.BufferedImage
        private set
    private var clock = 0L

    init {
        try {
            scene.render() // первый кадр — раскладка
            render()
            render()
        } catch (e: Throwable) {
            scene.close()
            throw e
        }
    }

    fun dp(v: Float): Int = (v * density).roundToInt()

    /**
     * Снимок — 8 бит на канал: цвета сравниваются с допуском в два шага; у нажатой кнопки цвет сдвинут подсветкой фокуса —
     * её текст ищут с допуском побольше ([FOCUSED_TEXT_TOLERANCE]), заливку — по [redFill].
     */
    fun same(argb: Int, color: Color, tolerance: Int = 2): Boolean =
        listOf(0, 8, 16).all { shift -> abs(((argb shr shift) and 255) - ((color.toArgb() shr shift) and 255)) <= tolerance }

    fun has(x: Int, y: Int, color: Color, tolerance: Int = 2): Boolean = same(image.getRGB(x, y), color, tolerance)

    /**
     * Красная заливка — основной цвет темы с любой подсветкой кнопки поверх (наведение, нажатие, фокус подмешивают до трети
     * белого), а также текст ошибки. Фон, обычный текст и недоступные кнопки — не красные.
     */
    fun redFill(x: Int, y: Int): Boolean {
        val p = image.getRGB(x, y)
        val r = (p shr 16) and 255
        val g = (p shr 8) and 255
        return r >= 170 && g <= 150 && (p and 255) <= 150 && r - g >= 70
    }

    /** Следующий кадр — на секунду вперёд: анимации успевают закончиться. */
    fun render() {
        clock += 1_000_000_000L
        redraw()
    }

    /** Перерисовать текущее состояние, не сдвигая часы анимации. */
    fun redraw() {
        val png = scene.render(clock).encodeToData(EncodedImageFormat.PNG) ?: error("снимок не закодировался")
        image = ImageIO.read(ByteArrayInputStream(png.bytes))
    }

    /** Щелчок левой кнопкой и два кадра: перерисовка после щелчка и ещё кадр, чтобы анимации дошли до конца. */
    fun click(x: Int, y: Int) {
        fun pointer(px: Int, py: Int, pressed: Boolean) = listOf(ComposeScenePointer(PointerId(0), Offset(px.toFloat(), py.toFloat()), pressed, PointerType.Mouse))
        scene.sendPointerEvent(PointerEventType.Move, pointer(x, y, pressed = false))
        scene.sendPointerEvent(
            PointerEventType.Press, pointer(x, y, pressed = true),
            buttons = PointerButtons(isPrimaryPressed = true),
        )
        scene.sendPointerEvent(PointerEventType.Release, pointer(x, y, pressed = false))
        // Курсор — в нижний угол сцены, подальше от того, по чему щёлкнули: не держать наведение.
        scene.sendPointerEvent(PointerEventType.Move, pointer(image.width - 1, image.height - 1, pressed = false))
        render()
        render()
    }

    /** Щелчок по центру прямоугольника. */
    fun click(box: IntRect) = click((box.left + box.right) / 2, (box.top + box.bottom) / 2)

    /** Отрезки линии [y] от [from] до [to], где [ink] верно; пропуск до [gap] пикселей включительно отрезок не разрывает. */
    fun spans(y: Int, from: Int = 0, to: Int = image.width, gap: Int = 0, ink: (Int) -> Boolean): List<IntRange> {
        val spans = mutableListOf<IntRange>()
        for (x in from until to) {
            if (!ink(x)) continue
            val last = spans.lastOrNull()
            if (last != null && x - last.last - 1 <= gap) spans[spans.lastIndex] = last.first..x else spans += x..x
        }
        return spans
    }

    /** Прямоугольник, охватывающий пиксели цвета [color] в полосе от [yFrom] до [yTo]; null — таких нет. */
    fun box(color: Color, yFrom: Int = 0, yTo: Int = image.height, tolerance: Int = 2): IntRect? {
        var left = image.width
        var top = image.height
        var right = -1
        var bottom = -1
        for (y in yFrom until yTo) for (x in 0 until image.width) {
            if (!has(x, y, color, tolerance)) continue
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
        return if (right < 0) null else IntRect(left, top, right + 1, bottom + 1)
    }

    override fun close() = scene.close()
}
