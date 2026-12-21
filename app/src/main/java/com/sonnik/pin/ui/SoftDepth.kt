package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr

/** Стиль хранится на устройстве независимо от палитры и светлого/тёмного режима. */
internal val LocalSoftDepth = staticCompositionLocalOf { false }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyleChoices(soft: Boolean, onChange: (Boolean) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = soft, onClick = { onChange(true) }, label = { Text(tr("Мягкий объём")) })
        FilterChip(selected = !soft, onClick = { onChange(false) }, label = { Text(tr("Классический")) })
    }
}

/** Приподнимаем только поверхности. Сохраняем фон AMOLED и все акценты исходной схемы. */
internal fun ColorScheme.withDepth(soft: Boolean): ColorScheme {
    if (!soft) return this
    val dark = background.luminance() < 0.5f
    return copy(
        surfaceContainerLow = lerp(surfaceContainerLow, Color.White, if (dark) 0.035f else 0.84f),
        surfaceContainer = lerp(surfaceContainer, Color.White, if (dark) 0.04f else 0.16f),
        surfaceContainerHigh = lerp(surfaceContainerHigh, Color.White, if (dark) 0.035f else 0.38f),
    )
}

/** Свет сверху и тень снизу. Эффект не меняет размеры и область нажатия. */
@Composable
internal fun Modifier.softDepth(shape: Shape, elevation: Dp = 4.dp, first: Boolean = true, last: Boolean = true): Modifier {
    if (!LocalSoftDepth.current) return this
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val strength = LocalPlanner.current.depth / 100f
    return shadow(elevation * strength, shape, clip = false).drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val light = if (!first) Color.Transparent else Color.White.copy(alpha = strength * (if (dark) 0.09f else 0.26f))
        val shade = if (!last) Color.Transparent else Color.Black.copy(alpha = if (dark) 0.10f else 0.016f)
        // Ширина блика не растёт вместе с многострочной карточкой.
        val edge = ((if (dark) 6.dp else 2.dp).toPx() / size.height).coerceAtMost(0.28f)
        val sheen = Brush.verticalGradient(0f to light, edge to Color.Transparent, 1f - edge to Color.Transparent, 1f to shade)
        val rim = Brush.verticalGradient(
            0f to (if (first) Color.White.copy(alpha = if (dark) 0.22f else 0.86f) else Color.Transparent),
            0.20f to Color.Transparent,
            0.80f to Color.Transparent,
            1f to shade,
        )
        val stroke = Stroke(1.dp.toPx())
        onDrawWithContent {
            drawContent()
            drawOutline(outline, sheen)
            drawOutline(outline, rim, style = stroke)
        }
    }
}

@Composable
internal fun Modifier.softCard(radius: Dp): Modifier = softDepth(RoundedCornerShape(radius))

/** Поле ввода темнее карточек. Рамку фокуса и цвета ошибок задаёт Material. */
@Composable
internal fun quickFieldColors() = if (!LocalSoftDepth.current) OutlinedTextFieldDefaults.colors() else {
    val scheme = MaterialTheme.colorScheme
    val fill = lerp(scheme.background, Color.Black, if (scheme.background.luminance() < 0.5f) 0.24f else 0.04f)
    OutlinedTextFieldDefaults.colors(
        focusedContainerColor = fill,
        unfocusedContainerColor = fill,
        unfocusedBorderColor = scheme.outlineVariant,
    )
}
