package com.sonnik.pin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

// Вновь видимая строка уже имеет окончательное состояние. Анимация нужна только
// при переходе из открытой в выполненную, а не для каждой строки при прокрутке.
@Composable
private fun completionPhase(done: Boolean, duration: Int, delay: Int = 0): State<Float>? {
    if (!LocalPlanner.current.motion) return null
    var settled by remember { mutableStateOf(done) }
    if (settled == done) return null
    if (!done) {
        SideEffect { settled = false }
        return null
    }
    val phase = remember { Animatable(0f) }
    LaunchedEffect(phase) {
        phase.animateTo(1f, tween(duration, delayMillis = delay))
        settled = true
    }
    return phase.asState()
}

// Одна и та же галочка на телефоне и компьютере. Область и роль нажатия задаёт сама строка.
@Composable
internal fun CompletionTick(done: Boolean, ink: Color, modifier: Modifier = Modifier.size(16.dp)) {
    val phase = completionPhase(done, 170)
    if (!done) return
    Canvas(modifier) {
        val t = phase?.value ?: 1f
        val start = Offset(.12f * size.width, .52f * size.height)
        val bend = Offset(.39f * size.width, .78f * size.height)
        val end = Offset(.89f * size.width, .22f * size.height)
        val width = size.width * .14f
        drawLine(ink, start, lerp(start, bend, (t / .34f).coerceAtMost(1f)), width, StrokeCap.Round)
        if (t > .34f) drawLine(ink, bend, lerp(bend, end, (t - .34f) / .66f), width, StrokeCap.Round)
    }
}

@Composable
internal fun TaskTitle(
    text: String,
    done: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    color: Color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
) {
    val phase = completionPhase(done, 230, delay = 60)
    // Для уже выполненной задачи достаточно штатного зачёркивания. Пока линия растёт,
    // измеряем именно видимые строки текста, включая многоточие, а не ширину карточки.
    val lines = if (phase != null) remember { mutableStateOf<TextLayoutResult?>(null) } else null
    val title = if (phase == null) modifier else modifier.drawWithContent {
        drawContent()
        val layout = lines?.value ?: return@drawWithContent
        val fraction = phase.value * layout.lineCount
        for (i in 0 until layout.lineCount) {
            val part = (fraction - i).coerceIn(0f, 1f)
            if (part == 0f) break
            val left = layout.getLineLeft(i)
            val y = (layout.getLineTop(i) + layout.getLineBottom(i)) / 2f
            drawLine(color, Offset(left, y), Offset(left + (layout.getLineRight(i) - left) * part, y), 1.2.dp.toPx())
        }
    }
    Text(text, title, style = style, fontWeight = fontWeight, maxLines = maxLines, overflow = overflow, color = color,
        onTextLayout = if (lines == null) null else { layout -> lines.value = layout },
        textDecoration = if (done && phase == null) TextDecoration.LineThrough else null)
}

// На «Сегодня» заголовки разделов занимают новое место сразу, в том числе при появлении
// «Выполнено». После показа галочки сдвигаем строки вместе с заголовками, без наложения.
internal fun LazyItemScope.taskRowMotion(enabled: Boolean, onToday: Boolean): Modifier = when {
    !enabled -> Modifier
    onToday -> Modifier.animateItem(placementSpec = null, fadeOutSpec = null)
    else -> Modifier.animateItem()
}

/** Сколько список ещё показывает прежние данные после отметки: строку с поставленной галочкой видно, прежде чем она уедет. */
internal const val ROW_HOLD_MS = 450L

/**
 * Сколько строка остаётся «уходящей», если база так и не ответила изменением данных (правило отказало — например, ядро не
 * принимает второе «Выполнено» подряд): дольше удержания списка, чтобы медленный ответ успел прийти, но не навсегда.
 */
internal const val REJECT_RESET_MS = 3_000L

/** Таймер нужен только после нажатия. При прокрутке новые строки не запускают корутину.
 * Смена снимка записи, как и раньше, сразу снимает временную отметку. */
@Composable
internal fun rememberCompleting(id: String, snapshot: Any?, resetMs: Long = REJECT_RESET_MS): MutableState<Boolean> {
    val completing = remember(id, snapshot) { mutableStateOf(false) }
    if (completing.value) LaunchedEffect(completing) {
        kotlinx.coroutines.delay(resetMs)
        completing.value = false
    }
    return completing
}

/**
 * Задержка показа после отметки. Отметка уходит в базу сразу — если писать её по таймеру внутри строки, строка могла уйти
 * из композиции (прокрутка, другая вкладка) раньше конца задержки, и отметка терялась. А список ещё [ROW_HOLD_MS] показывает
 * данные, какие были на нажатие ([settled]): строка с галочкой остаётся на месте, и лишь потом уезжает в «Выполнено».
 * Строка просит задержку через [LocalRowHold], когда её галочку ставят; одна задержка на список.
 */
internal class ListHold {
    /** Что список показывал на нажатие; null — задержки нет, показываются свежие данные. */
    private var frozen by mutableStateOf<Any?>(null)
    private var current: Any? = null

    /** Что показать списку: замороженное на время задержки или свежее [live]. */
    @Composable
    @Suppress("UNCHECKED_CAST")
    fun <T> settled(live: T): T {
        val shown = frozen ?: live
        current = shown
        LaunchedEffect(frozen) {
            if (frozen != null) {
                kotlinx.coroutines.delay(ROW_HOLD_MS)
                frozen = null
            }
        }
        return shown as T
    }

    /** Строку отметили: с этого момента на [ROW_HOLD_MS] список показывает то, что показывал. */
    fun hold() {
        if (frozen == null) frozen = current
    }
}

/** Просьба строки: «меня отметили — подержи прежние данные» ([ListHold]); null — список без задержки. */
internal val LocalRowHold = androidx.compose.runtime.compositionLocalOf<(() -> Unit)?> { null }

@Composable
internal fun <T> HeldRows(live: T, day: Long, content: @Composable (T) -> Unit) {
    val hold = remember(day) { ListHold() }
    val request = remember(hold) { { hold.hold() } }
    val shown = hold.settled(live)
    CompositionLocalProvider(LocalRowHold provides request) { content(shown) }
}
