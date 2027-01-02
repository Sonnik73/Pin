package com.sonnik.pin.ui

import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.tr
import kotlin.math.roundToInt

@Composable
internal fun AppearanceEntry(mode: ThemeMode, onOpen: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val style = LocalStyle.current
    val shape = RoundedCornerShape(style.cardRadius(16))
    Row(
        Modifier.fillMaxWidth().softDepth(shape).clip(shape).background(colors.surfaceContainerLow)
            .clickable(role = Role.Button, onClick = onOpen).padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        ThemeSample(style, colors)
        Column(Modifier.weight(1f)) {
            Text(tr("Оформление"), style = MaterialTheme.typography.titleMedium)
            Text(listOf(style.title, LocalPalette.current.title, mode.title).joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
    }
}

/** Вкладки запоминают позицию прокрутки независимо друг от друга. Режим и масштаб общие. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceFields(
    mode: ThemeMode, pureBlack: Boolean, scale: Int,
    palettes: List<ThemePalette>, baseColors: @Composable (ThemePalette) -> ColorScheme,
    onStyle: (PinStyle) -> Unit, onPalette: (ThemePalette) -> Unit,
    onMode: (ThemeMode) -> Unit, onBlack: (Boolean) -> Unit, onScale: (Int) -> Unit,
    extra: @Composable () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val showColors = selectedTab == 1
    val themeScroll = rememberScrollState()
    val colorScroll = rememberScrollState()
    val style = LocalStyle.current
    val palette = LocalPalette.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = selectedTab, containerColor = colors.background) {
            for ((index, title) in listOf(tr("Темы"), tr("Цветовые схемы")).withIndex()) {
                androidx.compose.material3.Tab(
                    selected = selectedTab == index, onClick = { selectedTab = index },
                    selectedContentColor = colors.primary, unselectedContentColor = colors.onSurfaceVariant,
                    text = { Text(title, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center) },
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(if (showColors) colorScroll else themeScroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showColors) {
                BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
                    val cell = 108.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val columns = (maxWidth / cell).toInt().coerceIn(2, 6)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (row in palettes.chunked(columns)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                for (p in row) {
                                    PaletteSwatch(p, baseColors(p).forStyle(style, p), p == palette,
                                        { onPalette(p) }, Modifier.weight(1f))
                                }
                                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            } else {
                StyleChoices(style, baseColors(palette), onStyle)
            }
            HorizontalDivider()
            WallpaperFields()
            HorizontalDivider()
            Text(tr("Режим отображения"), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (m in ThemeMode.entries) {
                    PinFilterChip(selected = m == mode, onClick = { onMode(m) }, label = { Text(m.title) })
                }
            }
            if (mode != ThemeMode.LIGHT) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(pureBlack, role = Role.Switch, onValueChange = onBlack),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Чёрный фон в тёмной теме"), Modifier.weight(1f))
                    Switch(checked = pureBlack, onCheckedChange = null)
                }
            }
            Text(tr("Масштаб интерфейса"), style = MaterialTheme.typography.titleSmall)
            ScaleChoices(scale, onScale)
            extra()
        }
    }
}

/** Выключатель общий, а интенсивность своя у каждой иллюстрации. Пишем на диск в конце жеста. */
@Composable
internal fun WallpaperFields() {
    val planner = LocalPlanner.current
    val enabled = planner.wallpaperEnabled
    val style = LocalStyle.current
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(enabled, role = Role.Switch, onValueChange = { planner.wallpaperEnabled = it }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(tr("Фоновый рисунок"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Switch(checked = enabled, onCheckedChange = null)
        }
        if (enabled) {
            val saved = planner.wallpaperLevel(style)
            var level by remember(style, saved) { mutableIntStateOf(saved) }
            val label = tr("Интенсивность фона")
            val shape = RoundedCornerShape(style.cardRadius(12))
            @Composable fun preview(modifier: Modifier) {
                Box(
                    modifier.padding(vertical = 8.dp).aspectRatio(if (style == PinStyle.HACKER) 2.6f else 4f)
                        .clip(shape).background(colors.background).border(1.dp, colors.outlineVariant, shape)
                        .wallpaper(previewLevel = level),
                )
            }
            @Composable fun intensity(modifier: Modifier) {
                Column(modifier) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        Text("$level%", style = MaterialTheme.typography.labelLarge, color = colors.primaryInk)
                    }
                    Slider(
                        value = level.toFloat(),
                        onValueChange = { level = it.roundToInt() },
                        onValueChangeFinished = { planner.setWallpaperLevel(style, level) },
                        valueRange = 0f..100f,
                        modifier = Modifier.semantics { contentDescription = label },
                    )
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth >= 560.dp) {
                    Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                        preview(Modifier.weight(1f))
                        intensity(Modifier.weight(1f))
                    }
                } else Column {
                    preview(Modifier.fillMaxWidth())
                    intensity(Modifier.fillMaxWidth())
                }
            }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(planner.parallaxEnabled, role = Role.Switch, onValueChange = { planner.parallaxEnabled = it })
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(tr("Параллакс фона"), style = MaterialTheme.typography.titleSmall)
                    val hint = if (planner.motionMode != MotionMode.FULL) tr("Работает в режиме полных анимаций")
                        else parallaxHint()
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                Switch(checked = planner.parallaxEnabled, onCheckedChange = null)
            }
        }
    }
}

@Composable
private fun StyleChoices(style: PinStyle, base: ColorScheme, onChange: (PinStyle) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(style.cardRadius(14))
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (choice in PinStyle.entries) {
            val selected = choice == style
            Row(
                Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerLow)
                    .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape)
                    .selectable(selected, role = Role.RadioButton, onClick = { onChange(choice) })
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ThemeSample(choice, base.forStyle(choice, LocalPalette.current))
                Text(choice.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                RadioButton(selected = selected, onClick = null)
            }
        }
    }
}

/** Миниатюра повторяет сводку «Сегодня» в выбранной цветовой схеме. */
@Composable
private fun ThemeSample(style: PinStyle, colors: ColorScheme) {
    val shape = RoundedCornerShape(style.cardRadius(9))
    val fill = lerp(colors.background, colors.primary, .09f)
    CompositionLocalProvider(LocalStyle provides style) {
        Box(Modifier.size(66.dp, 42.dp).clip(shape).background(fill), contentAlignment = Alignment.Center) {
            if (style.illustrated) {
                MaterialTheme(colorScheme = colors) {
                    if (style == PinStyle.HACKER) {
                        val (primary, second) = hackerAccents()
                        Panther(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0A1420)), primary, second, done = false)
                    } else ProgressArt(enabled = true) { Spacer(Modifier.fillMaxHeight()) }
                }
            } else {
                val card = if (style.raised) RoundedCornerShape(10.dp) else RoundedCornerShape(4.dp)
                Row(Modifier.size(52.dp, 26.dp).softDepth(card).background(colors.surfaceContainerLow, card)
                    .border(1.dp, colors.outlineVariant, card),
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).border(1.dp, colors.primary, CircleShape))
                    Box(Modifier.size(22.dp, 3.dp).background(colors.onSurfaceVariant, CircleShape))
                }
            }
        }
    }
}

/** Образец палитры в текущем режиме: фон, карточка с основным акцентом и вторым акцентом. */
@Composable
private fun PaletteSwatch(
    palette: ThemePalette,
    scheme: ColorScheme,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .clip(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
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
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LanguageChoices(language: Lang, onChange: (Lang) -> Unit) {
    Text(tr("Язык"), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (lang in Lang.entries) {
            PinFilterChip(selected = lang == language, onClick = { onChange(lang) }, label = { Text(lang.title) })
        }
    }
}

/** Обычная строка озвучивается и переключается целиком. У выбора времени и выключателя разные действия. */
@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onOpen: (() -> Unit)? = null,
    subtitleStyle: TextStyle = MaterialTheme.typography.bodySmall,
) {
    val action = if (onOpen == null) Modifier.toggleable(checked, enabled, Role.Switch, onChange) else Modifier
    Row(Modifier.fillMaxWidth().then(action).then(modifier).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).then(if (onOpen != null) Modifier.clickable(enabled, onClick = onOpen) else Modifier)
            .padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(subtitle, style = subtitleStyle, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = if (onOpen != null) onChange else null,
            modifier = if (onOpen != null) Modifier.semantics { contentDescription = title } else Modifier,
        )
    }
}
