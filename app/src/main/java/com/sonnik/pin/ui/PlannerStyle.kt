package com.sonnik.pin.ui

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.engine.PinStyle

/** Для родной палитры Pin у Севера и Блокнота свои акценты. Цвета остальных палитр задаёт пользователь. */
internal fun ColorScheme.forStyle(style: PinStyle, palette: ThemePalette): ColorScheme {
    if (!style.illustrated) return withDepth(style == PinStyle.SOFT)
    if (style == PinStyle.HACKER) return this
    val dark = background.luminance() < .5f
    val black = background == Color.Black
    val pin = palette == ThemePalette.PIN
    fun pair(light: Long, night: Long) = Color(if (dark) night else light)
    val accent = when {
        !pin -> primary
        style == PinStyle.NORTH -> pair(0xFF006D63, 0xFF71E2CB)
        style == PinStyle.NOTEBOOK -> pair(0xFF204EAB, 0xFFA6CAFE)
        else -> primary
    }
    val canvas = when {
        black -> Color.Black
        style == PinStyle.NORTH -> pair(0xFFEDF5F5, 0xFF0D1922)
        style == PinStyle.NOTEBOOK -> pair(0xFFFBF8EE, 0xFF171F2B)
        pin -> pair(0xFFF7F6F3, 0xFF161618)
        else -> background
    }
    val card = when {
        black -> surfaceContainer
        style == PinStyle.NORTH -> pair(0xFFFCFEFE, 0xFF182A36)
        style == PinStyle.NOTEBOOK -> pair(0xFFFFFDF6, 0xFF1F2938)
        !dark -> lerp(surfaceContainerLow, Color.White, .90f)
        else -> lerp(surfaceContainer, Color.White, .025f)
    }
    val changed = accent != primary
    val accentInk = if (changed) pair(0xFFFFFFFF, 0xFF0D2331) else onPrimary
    val tinted = lerp(card, accent, if (dark) .16f else .105f)
    return copy(
        background = canvas, surface = canvas, surfaceTint = accent,
        surfaceContainerLow = card,
        surfaceContainer = lerp(card, canvas, if (dark) .20f else .45f),
        surfaceContainerHigh = if (black) surfaceContainerHigh else lerp(card, onSurface, if (dark) .035f else .03f),
        outlineVariant = lerp(card, onSurface, if (dark) .14f else .16f),
        primary = accent, onPrimary = accentInk,
        primaryContainer = if (changed) tinted else primaryContainer,
        onPrimaryContainer = if (changed) onSurface else onPrimaryContainer,
        tertiaryContainer = lerp(card, tertiaryContainer, .26f),
        tertiary = if (pin && !dark) Color(0xFF96520A) else tertiary,
    )
}

/** Цвет подписи проверяем на холсте и карточке. Декоративные акценты и заливки не меняем. */
internal fun ColorScheme.readableInk(accent: Color, background: Color = surfaceContainerHigh): Color {
    val canvas = surface.luminance()
    val card = background.luminance()
    fun visible(color: Color): Boolean {
        val ink = color.luminance()
        fun enough(bg: Float) = (maxOf(bg, ink) + .05f) >= 4.5f * (minOf(bg, ink) + .05f)
        return enough(canvas) && enough(card)
    }
    if (visible(accent)) return accent
    var low = 0f
    var high = 1f
    repeat(8) {
        val middle = (low + high) / 2
        if (visible(lerp(accent, onSurface, middle))) high = middle else low = middle
    }
    return lerp(accent, onSurface, high)
}

internal val ColorScheme.primaryInk: Color get() = readableInk(primary)
internal val ColorScheme.tertiaryInk: Color get() = readableInk(tertiary)

internal fun Typography.forStyle(style: PinStyle, palette: ThemePalette, sans: FontFamily): Typography {
    if (palette == ThemePalette.TEMINAL || !style.illustrated) return forPalette(palette)
    val base = mapStyles { copy(fontFamily = sans, letterSpacing = 0.sp) }
    fun TextStyle.heading() = copy(
        fontFamily = if (style == PinStyle.NOTEBOOK) FontFamily.Serif else sans,
        fontWeight = if (style == PinStyle.NOTEBOOK) FontWeight.Bold else FontWeight.ExtraBold,
        letterSpacing = (-0.45).sp,
    )
    return base.copy(
        headlineLarge = base.headlineLarge.heading(), headlineMedium = base.headlineMedium.heading(),
        headlineSmall = base.headlineSmall.heading(), titleLarge = base.titleLarge.heading(),
        titleMedium = base.titleMedium.heading(), labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val notebookShapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(5.dp), large = RoundedCornerShape(8.dp), extraLarge = RoundedCornerShape(12.dp),
)

private val hackerShapes = Shapes(
    extraSmall = RoundedCornerShape(3.dp), small = RoundedCornerShape(5.dp),
    medium = RoundedCornerShape(7.dp), large = RoundedCornerShape(9.dp), extraLarge = RoundedCornerShape(14.dp),
)

@Composable
internal fun PinStyle.shapes() = when (this) {
    PinStyle.NOTEBOOK -> notebookShapes
    PinStyle.HACKER -> hackerShapes
    else -> MaterialTheme.shapes
}

internal fun PinStyle.cardRadius(default: Int) = when (this) {
    PinStyle.NOTEBOOK -> 4.dp
    PinStyle.HACKER -> 7.dp
    else -> default.dp
}

private val hackerActionShape = CutCornerShape(topEnd = 11.dp, bottomStart = 11.dp)

internal fun PinStyle.actionShape() = when (this) {
    PinStyle.NOTEBOOK -> RoundedCornerShape(6.dp)
    PinStyle.NORTH -> RoundedCornerShape(14.dp)
    PinStyle.HACKER -> hackerActionShape
    else -> CircleShape
}

internal fun ColorScheme.navBackground(style: PinStyle) = when (style) {
    PinStyle.HACKER -> lerp(surfaceContainerLow, primary, .025f)
    PinStyle.NORTH -> lerp(background, primary, .055f)
    PinStyle.NOTEBOOK -> lerp(background, onSurface, .038f)
    else -> surfaceContainerLow
}

internal fun ColorScheme.navIndicator(style: PinStyle) = when (style) {
    PinStyle.ENAMEL -> lerp(surfaceContainer, primary, .14f)
    PinStyle.NORTH -> primary
    PinStyle.NOTEBOOK, PinStyle.HACKER -> Color.Transparent
    else -> primaryContainer
}

internal fun ColorScheme.navInk(style: PinStyle) = when (style) {
    PinStyle.ENAMEL, PinStyle.HACKER -> primary
    PinStyle.NORTH -> onPrimary
    PinStyle.NOTEBOOK -> onSurface
    else -> onPrimaryContainer
}

/** Мазок маркера не изменяет геометрию элемента или его область нажатия. */
@Composable
internal fun Modifier.marker(active: Boolean, icon: Boolean = false): Modifier {
    if (!active) return this
    if (LocalStyle.current == PinStyle.HACKER && icon) {
        val accent = MaterialTheme.colorScheme.primary
        return drawBehind {
            val y = -6.dp.toPx()
            drawLine(accent, Offset(-6.dp.toPx(), y), Offset(size.width + 6.dp.toPx(), y), 2.dp.toPx())
        }
    }
    if (LocalStyle.current != PinStyle.NOTEBOOK) return this
    val color = if (MaterialTheme.colorScheme.background.luminance() < .5f) Color(0xFF705532) else Color(0xFFF9DC85)
    return drawBehind {
        val w = if (icon) size.width + 14.dp.toPx() else size.width
        val h = if (icon) size.height + 8.dp.toPx() else size.height
        val mark = Path().apply {
            moveTo(0f, .20f*h)
            lineTo(w, .08f*h)
            lineTo(.95f*w, .48f*h)
            lineTo(w, .82f*h)
            lineTo(.02f*w, .93f*h)
            lineTo(.05f*w, .62f*h)
            close()
        }
        mark.translate(androidx.compose.ui.geometry.Offset((size.width - w) / 2, (size.height - h) / 2))
        drawPath(mark, color)
    }
}

@Composable
internal fun ListChip(
    selected: Boolean, onClick: () -> Unit, label: @Composable () -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val style = LocalStyle.current
    if (!style.illustrated) {
        PinFilterChip(selected, onClick, label, leadingIcon = leadingIcon)
        return
    }
    val c = MaterialTheme.colorScheme
    val paper = style == PinStyle.NOTEBOOK
    FilterChip(
        selected, onClick, label, leadingIcon = leadingIcon,
        modifier = Modifier.marker(selected),
        shape = chipShape(),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = if (paper) Color.Transparent else c.surfaceContainer,
            selectedContainerColor = when (style) {
                PinStyle.NOTEBOOK -> Color.Transparent
                PinStyle.NORTH, PinStyle.HACKER -> c.primary
                else -> c.onSurface
            },
            selectedLabelColor = when (style) {
                PinStyle.NOTEBOOK -> c.onSurface
                PinStyle.NORTH, PinStyle.HACKER -> c.onPrimary
                else -> c.surfaceContainer
            },
        ),
        border = if (selected) null else androidx.compose.foundation.BorderStroke(1.dp, c.outlineVariant),
    )
}
