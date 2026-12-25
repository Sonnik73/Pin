package com.sonnik.pin.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr
import com.sonnik.pin.widget.CalendarArtwork
import com.sonnik.pin.widget.WidgetColors
import com.sonnik.pin.widget.WidgetLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun CalendarArtworkSettings(onWidgetsChanged: () -> Unit) {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(WidgetLook.calendarArtworkEnabled(context)) }
    SwitchRow(
        title = tr("Рисунок на виджете календаря"),
        subtitle = tr("Снизу справа, в цветах выбранной темы"),
        checked = enabled,
        onCheckedChange = {
            enabled = it
            WidgetLook.setCalendarArtworkEnabled(context, it)
            onWidgetsChanged()
        },
    )
    if (!enabled) return

    var transparency by remember { mutableIntStateOf(WidgetLook.calendarArtworkTransparency(context)) }
    val label = tr("Прозрачность рисунка")
    val style = LocalStyle.current
    val palette = LocalPalette.current
    val colors = remember(context, style, palette, MaterialTheme.colorScheme) { WidgetColors.current(context) }
    var artwork by remember(style, palette, colors) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(style, palette, colors) {
        artwork = withContext(Dispatchers.Default) { CalendarArtwork.bitmap(context, colors)?.asImageBitmap() }
    }
    val shape = RoundedCornerShape(style.cardRadius(16))
    Column(Modifier.padding(horizontal = 20.dp)) {
        Box(
            Modifier.fillMaxWidth().heightIn(min = 88.dp).clip(shape).background(Color(colors.background))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape),
            contentAlignment = Alignment.CenterStart,
        ) {
            artwork?.let {
                Image(it, contentDescription = null, modifier = Modifier.matchParentSize(),
                    alignment = Alignment.BottomEnd, alpha = (100 - transparency) / 100f)
            }
            Column(Modifier.fillMaxWidth(.7f).padding(14.dp)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, color = Color(colors.text))
                Text("$transparency%", style = MaterialTheme.typography.titleMedium, color = Color(colors.accent))
            }
        }
        Slider(
            value = transparency.toFloat(),
            onValueChange = { transparency = it.roundToInt() },
            onValueChangeFinished = {
                WidgetLook.setCalendarArtworkTransparency(context, transparency)
                onWidgetsChanged()
            },
            valueRange = 0f..100f,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}
