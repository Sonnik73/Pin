package com.sonnik.pin.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import java.time.LocalDate

/** Заголовок в одну строку. На узком экране сначала сокращаем день недели, сохраняя число и месяц. */
@Composable
internal fun TodayDate(day: Long, style: TextStyle) {
    val lang = Strings.lang
    val full = RuText.headline(day, lang = lang)
    BoxWithConstraints {
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth
        val (text, size) = remember(measurer, style, width, full, lang) {
            val date = LocalDate.ofEpochDay(day)
            val weekday = RuText.weekdayShort(date.dayOfWeek, lang).replaceFirstChar { it.uppercase() }
            val month = RuText.dayMonth(date.dayOfMonth, date.monthValue, lang)
            val short = RuText.monthName(date.monthValue, lang).take(3)
            val compact = if (lang == Lang.EN) "$short ${date.dayOfMonth}" else "${date.dayOfMonth} $short"
            for (candidate in listOf(full, "$weekday, $month", month, compact)) {
                for (scale in listOf(1f, 0.9f, 0.8f)) {
                    val font = style.fontSize * scale
                    val needed = measurer.measure(candidate, style.copy(fontSize = font), softWrap = false).size.width
                    if (needed <= width) return@remember candidate to font
                }
            }
            compact to (style.fontSize * .8f)
        }
        Text(text, style = style, fontSize = size, maxLines = 1,
            modifier = if (text == full) Modifier else Modifier.semantics { contentDescription = full })
    }
}
