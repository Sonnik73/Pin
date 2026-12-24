package com.sonnik.pin.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle

// Material 3 задаёт круглые торцы кнопок напрямую, независимо от MaterialTheme.shapes.
// Передаём контур самой кнопке, чтобы граница, заливка и отклик на нажатие совпадали.
@Composable
internal fun buttonShape(default: Shape = ButtonDefaults.shape): Shape =
    if (LocalStyle.current == PinStyle.HACKER) PinStyle.HACKER.actionShape() else default

// У коротких меток внутри текста отступы меньше, чем у полноразмерных кнопок.
private val hackerChipShape = CutCornerShape(topEnd = 6.dp, bottomStart = 6.dp)

@Composable
internal fun chipShape(default: Shape = CircleShape): Shape =
    if (LocalStyle.current == PinStyle.HACKER) hackerChipShape else default

@Composable
internal fun segmentShape(index: Int, count: Int): Shape =
    SegmentedButtonDefaults.itemShape(
        index, count,
        if (LocalStyle.current == PinStyle.HACKER) PinStyle.HACKER.actionShape() else SegmentedButtonDefaults.baseShape,
    )

@Composable
internal fun PinButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = buttonShape(),
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = Button(
    onClick, modifier, enabled, shape = shape, colors = colors,
    contentPadding = contentPadding, content = content,
)

@Composable
internal fun PinOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = OutlinedButton(
    onClick, modifier, enabled, shape = buttonShape(ButtonDefaults.outlinedShape),
    contentPadding = contentPadding, content = content,
)

@Composable
internal fun PinTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit,
) = TextButton(
    onClick, modifier, enabled, shape = buttonShape(ButtonDefaults.textShape),
    contentPadding = contentPadding, content = content,
)

@Composable
internal fun PinTonalButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) = FilledTonalButton(
    onClick, modifier, shape = buttonShape(ButtonDefaults.filledTonalShape),
    contentPadding = contentPadding, content = content,
)

@Composable
internal fun PinFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
) = FilterChip(
    selected, onClick, label, modifier, leadingIcon = leadingIcon,
    shape = chipShape(FilterChipDefaults.shape),
)

@Composable
internal fun PinAssistChip(onClick: () -> Unit, label: @Composable () -> Unit) =
    AssistChip(onClick, label, shape = chipShape(AssistChipDefaults.shape))

@Composable
internal fun PinInputChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    trailingIcon: (@Composable () -> Unit)? = null,
) = InputChip(
    selected, onClick, label, trailingIcon = trailingIcon, shape = chipShape(InputChipDefaults.shape),
)
