package com.sonnik.pin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.tr

private const val COLUMNS = 3

/** Оформление, как в SonnikToPower: светлая/тёмная тема, палитра с образцами и чёрный фон. */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
fun AppearanceSection() {
    val settings = (LocalContext.current.applicationContext as? PinApp)?.themeSettings ?: return
    val mode by settings.mode.collectAsStateWithLifecycle()
    val palette by settings.palette.collectAsStateWithLifecycle()
    val pureBlack by settings.pureBlack.collectAsStateWithLifecycle()
    val language by settings.language.collectAsStateWithLifecycle()
    val dark = isDarkTheme(mode)

    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(tr("Язык"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // FlowRow: при крупном шрифте название языка уходит на следующую строку целиком, а не по слогам.
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Lang.entries.forEach { lang ->
                FilterChip(selected = lang == language, onClick = { settings.setLanguage(lang) }, label = { Text(lang.title, maxLines = 1, softWrap = false) })
            }
        }
        Text(tr("Тема"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // FlowRow: при крупном шрифте «Тёмная» уходит на следующую строку целиком, а не по слогам.
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { m ->
                FilterChip(selected = m == mode, onClick = { settings.setMode(m) }, label = { Text(m.title, maxLines = 1, softWrap = false) })
            }
        }
        Text(tr("Стиль"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        StyleChoices(LocalSoftDepth.current, settings::setSoftDepth)
        Text(tr("Масштаб интерфейса"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val scale by settings.uiScale.collectAsStateWithLifecycle()
        ScaleChoices(scale, settings::setUiScale)
        val disabled = LocalDisabledFeatures.current
        PlannerControls(Tab.entries.filter { it.visible(disabled) }.associate { it.name to it.label(disabled) }, true)
        Text(tr("Цветовая тема"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ThemePalette.available.chunked(COLUMNS).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { p ->
                    PaletteSwatch(
                        palette = p,
                        dark = dark,
                        pureBlack = pureBlack,
                        selected = p == palette,
                        onClick = { settings.setPalette(p) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(COLUMNS - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (mode != ThemeMode.LIGHT) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Чёрный фон"))
                    Text(
                        tr("В тёмной теме — для AMOLED-экранов, бережёт батарею"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = pureBlack, onCheckedChange = { settings.setPureBlack(it) })
            }
        }
    }
}

/** Образец палитры в текущем режиме: фон, карточка с основным акцентом и вторым акцентом. */
@Composable
private fun PaletteSwatch(
    palette: ThemePalette,
    dark: Boolean,
    pureBlack: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = colorSchemeFor(palette, dark, pureBlack)
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(scheme.background)
                .padding(6.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(scheme.surfaceContainer)
                    .padding(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.width(36.dp).height(6.dp).clip(CircleShape).background(scheme.primary))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(scheme.tertiary))
                    Box(Modifier.width(22.dp).height(8.dp).clip(CircleShape).background(scheme.primaryContainer))
                }
            }
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(scheme.primary)
                        .padding(2.dp),
                )
            }
        }
        Text(
            palette.title,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}
