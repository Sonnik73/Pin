package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.engine.tr

@Composable
internal fun InterfaceSection(settings: ThemeSettings, onOpen: () -> Unit) {
    val mode by settings.mode.collectAsStateWithLifecycle()
    val language by settings.language.collectAsStateWithLifecycle()
    Section(tr("Интерфейс"))
    Column(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
        AppearanceEntry(mode, onOpen)
        LanguageChoices(language, settings::setLanguage)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppearanceScreen(settings: ThemeSettings, onBack: () -> Unit) {
    val mode by settings.mode.collectAsStateWithLifecycle()
    val pureBlack by settings.pureBlack.collectAsStateWithLifecycle()
    val scale by settings.uiScale.collectAsStateWithLifecycle()
    val dark = isDarkTheme(mode)
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                actions = { HelpButton(HelpTopic.APPEARANCE) },
                title = { Text(tr("Оформление")) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) }
                },
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            AppearanceFields(
                mode, pureBlack, scale,
                palettes = ThemePalette.available, baseColors = { colorSchemeFor(it, dark, pureBlack) },
                onStyle = settings::setStyle, onPalette = settings::setPalette,
                onMode = settings::setMode, onBlack = settings::setPureBlack, onScale = settings::setUiScale,
            ) {
                val disabled = LocalDisabledFeatures.current
                PlannerControls(Tab.entries.filter { it.visible(disabled) }.associate { it.name to it.label(disabled) }, true)
            }
        }
    }
}
