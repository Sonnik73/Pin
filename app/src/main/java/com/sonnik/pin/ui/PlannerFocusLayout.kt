package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Одно расположение таймера для обеих платформ. Кольцо не отнимает высоту у кнопок. */
@Composable
internal fun PlannerFocusLayout(
    modifier: Modifier,
    title: @Composable () -> Unit,
    clock: @Composable (compact: Boolean) -> Unit,
    controls: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val compact = maxHeight < 530.dp
        if (compact && maxWidth >= 490.dp) {
            Row(
                Modifier.widthIn(max = 780.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                clock(true)
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    title()
                    controls()
                }
            }
        } else {
            Column(
                Modifier.widthIn(max = 460.dp).verticalScroll(rememberScrollState()).padding(if (compact) 12.dp else 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 16.dp),
            ) {
                title()
                clock(compact)
                controls()
            }
        }
    }
}
