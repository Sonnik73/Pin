package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

internal const val DEFAULT_UI_SCALE = 100
private val scales = 90..110 step 5

internal fun validUiScale(percent: Int) = if (percent in scales) percent else DEFAULT_UI_SCALE

// Сохраняем системное увеличение шрифта и исходную плотность при стандартном масштабе.
internal fun Density.scaledForPin(percent: Int): Density =
    if (percent == DEFAULT_UI_SCALE) this else Density(density * percent / 100f, fontScale)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScaleChoices(selected: Int, onChange: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (percent in scales) {
            FilterChip(
                selected = percent == selected,
                onClick = { onChange(percent) },
                label = { Text("$percent%", maxLines = 1, softWrap = false) },
            )
        }
    }
}
