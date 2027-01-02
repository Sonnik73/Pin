package com.sonnik.pin.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle

// Material 3 задаёт круглые торцы кнопок напрямую, независимо от MaterialTheme.shapes.
// Передаём контур самой кнопке, чтобы граница, заливка и отклик на нажатие совпадали.
@Composable
internal fun buttonShape() = LocalStyle.current.actionShape()

// Фильтры и метки меньше кнопок действий, поэтому у них свои радиусы и срезы.
private val hackerChipShape = CutCornerShape(topEnd = 6.dp, bottomStart = 6.dp)

@Composable
internal fun chipShape() = when (LocalStyle.current) {
    PinStyle.ENAMEL, PinStyle.NORTH -> RoundedCornerShape(10.dp)
    PinStyle.NOTEBOOK -> RoundedCornerShape(4.dp)
    PinStyle.HACKER -> hackerChipShape
    PinStyle.SOFT -> CircleShape
    PinStyle.CLASSIC -> RoundedCornerShape(8.dp)
}

@Composable
internal fun segmentShape(index: Int, count: Int): Shape =
    SegmentedButtonDefaults.itemShape(index, count, buttonShape())

// Тень рисует сама кнопка по контуру заливки. Внешняя область нажатия может быть выше.
@Composable
internal fun PinAddButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val style = LocalStyle.current
    val elevation = if (style.raised) {
        ButtonDefaults.buttonElevation(defaultElevation = 4.dp * (style.lift * LocalPlanner.current.depth / 100f))
    } else ButtonDefaults.filledTonalButtonElevation()
    val press = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick, modifier.pressMotion(press), interactionSource = press, shape = style.actionShape(), colors = colors, elevation = elevation,
        contentPadding = contentPadding, content = content,
    )
}

@Composable
internal fun PinButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Button(
        onClick, modifier.pressMotion(press), enabled, shape = buttonShape(), colors = colors,
        contentPadding = contentPadding, content = content,
        interactionSource = press,
    )
}

@Composable
internal fun PinOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick, modifier.pressMotion(press), enabled, shape = buttonShape(),
        contentPadding = contentPadding, content = content,
        interactionSource = press,
    )
}

@Composable
internal fun PinTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    TextButton(
        onClick, modifier.pressMotion(press), enabled, shape = buttonShape(),
        contentPadding = contentPadding, content = content,
        interactionSource = press,
    )
}

@Composable
internal fun PinTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    FilledTonalButton(
        onClick, modifier.pressMotion(press), shape = buttonShape(),
        contentPadding = contentPadding, content = content,
        interactionSource = press,
    )
}

@Composable
internal fun PinFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val press = remember { MutableInteractionSource() }
    FilterChip(
        selected, onClick, label, modifier.pressMotion(press), leadingIcon = leadingIcon,
        shape = chipShape(),
        interactionSource = press,
    )
}

@Composable
internal fun PinAssistChip(onClick: () -> Unit, label: @Composable () -> Unit) {
    val press = remember { MutableInteractionSource() }
    AssistChip(onClick, label, Modifier.pressMotion(press), shape = chipShape(), interactionSource = press)
}

@Composable
internal fun PinInputChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    trailingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val press = remember { MutableInteractionSource() }
    InputChip(
        selected, onClick, label, modifier.pressMotion(press), trailingIcon = trailingIcon, shape = chipShape(),
        interactionSource = press,
    )
}
