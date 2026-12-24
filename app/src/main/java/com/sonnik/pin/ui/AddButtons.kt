package com.sonnik.pin.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import com.sonnik.pin.engine.PinStyle

/** На вкладках «Хакера» повторяем кнопку «Сегодня» на том же месте в Scaffold. */
@Composable
internal fun AddEntryButton(label: String, floating: Boolean = true, onClick: () -> Unit) {
    if (LocalStyle.current == PinStyle.HACKER) {
        PinButton(onClick) { AddLabel(label) }
    } else if (floating) {
        ExtendedFloatingActionButton(onClick = onClick, icon = { Icon(Icons.Filled.Add, null) }, text = { Text(label) })
    } else {
        PinTonalButton(onClick) { AddLabel(label) }
    }
}

@Composable
internal fun AddLabel(label: String) {
    Icon(Icons.Filled.Add, contentDescription = null)
    Text(" " + label)
}

@Composable
internal fun AddIconButton(description: String, onClick: () -> Unit) {
    FloatingActionButton(
        onClick = onClick,
        shape = buttonShape(FloatingActionButtonDefaults.shape),
        containerColor = if (LocalStyle.current == PinStyle.HACKER) MaterialTheme.colorScheme.primary
            else FloatingActionButtonDefaults.containerColor,
    ) { Icon(Icons.Filled.Add, description) }
}
