package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr
import com.sonnik.pin.ui.AppearanceFields
import com.sonnik.pin.ui.PlannerControls
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme

@Composable
internal fun AppearancePane(onBack: () -> Unit) {
    val help = LocalMainHelp.current
    androidx.compose.runtime.DisposableEffect(help) {
        help?.appearance = true
        onDispose { help?.appearance = false }
    }
    val back = remember { FocusRequester() }
    val dark = isDark()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 820.dp).fillMaxSize().padding(horizontal = 8.dp).onPreviewKeyEvent {
                if (it.key == Key.Escape && it.type == KeyEventType.KeyDown) {
                    onBack()
                    true
                } else false
            },
        ) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.focusRequester(back)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад"))
                }
                Text(tr("Оформление"), style = MaterialTheme.typography.headlineMedium)
            }
            AppearanceFields(
                Appearance.mode, Appearance.pureBlack, Appearance.uiScale,
                palettes = ThemePalette.entries - ThemePalette.DYNAMIC,
                baseColors = { staticColorScheme(it, dark, Appearance.pureBlack) },
                onStyle = { Appearance.update(style = it) }, onPalette = { Appearance.update(palette = it) },
                onMode = { Appearance.update(mode = it) }, onBlack = { Appearance.update(pureBlack = it) },
                onScale = Appearance::changeUiScale,
            ) {
                PlannerControls(Tab.entries.filter { it != Tab.SETTINGS }.associate { it.name to it.title }, false)
                Hint(tr("Оформление хранится на этом компьютере и в телефон не передаётся."))
            }
        }
    }
    LaunchedEffect(back) { back.requestFocus() }
}
