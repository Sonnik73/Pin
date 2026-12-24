package com.sonnik.pin.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.PinStyle

/** Вкладки отвечают за расположение кнопки, тема — за её форму, цвет и высоту тени. */
@Composable
internal fun AddEntryButton(
    label: String,
    modifier: Modifier = Modifier,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val style = LocalStyle.current
    PinAddButton(
        onClick = onClick,
        modifier = if (iconOnly) modifier.size(56.dp) else modifier,
        colors = if (style == PinStyle.CLASSIC) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
        contentPadding = if (iconOnly) PaddingValues(0.dp) else ButtonDefaults.ContentPadding,
    ) {
        Icon(Icons.Filled.Add, contentDescription = if (iconOnly) label else null)
        if (!iconOnly) {
            Spacer(Modifier.width(4.dp))
            Text(label)
        }
    }
}
