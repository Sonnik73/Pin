package com.sonnik.pin.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import com.sonnik.pin.ui.mapStyles

/**
 * Типографика Windows-версии: буквы стоят на целых пикселях, поэтому при наборе текст не «плывёт».
 *
 * Compose Desktop по умолчанию ставит буквы на дробные координаты пикселей (субпикельное позиционирование), а стили
 * Material3 добавляют межбуквенный интервал — в основном тексте 0,5 sp, то есть тоже дробную долю пикселя. На каждое
 * нажатие строка переразмечается: буквы справа от курсора сдвигаются на долю пикселя и сглаживаются заново. Здесь
 * позиционирование выключено, а интервалы стилей равны нулю: слово рисуется попиксельно одинаково, где бы ни стояло.
 * Сглаживание и хинтинг остались платформенными — серое без ClearType, резкость неподвижного текста та же.
 *
 * Стиль работает, пока текст идёт через тему. «Голый» `TextStyle(…)`, переданный полю или `Text` как `textStyle`/`style`,
 * его заменяет — править нужно копией стиля темы. Проверяет `TextStabilityTest`.
 */
@OptIn(ExperimentalTextApi::class)
internal val desktopTypography: Typography by lazy {
    val onWholePixels = PlatformTextStyle(
        spanStyle = null,
        paragraphStyle = PlatformParagraphStyle(
            fontRasterizationSettings = FontRasterizationSettings(
                smoothing = FontSmoothing.AntiAlias,
                hinting = FontHinting.Slight,
                subpixelPositioning = false,
                autoHintingForced = false,
            ),
        ),
    )
    Typography().mapStyles { copy(letterSpacing = 0.sp, platformStyle = onWholePixels) }
}

/**
 * Стиль текста полей в одну строку (`textStyle = fieldTextStyle`): высота поля не зависит от того, пустое оно или нет.
 *
 * Compose Desktop для пустого текста выдумывает метрики строки — обход старой ошибки Skia, `emptyLineMetrics` в
 * `ParagraphBuilder.skiko.kt`, — и низ пустой строки выходит на пиксель ниже, чем у строки с текстом. Поле в одну строку
 * берёт оттуда минимальную высоту, поэтому пока оно пустое, оно на пиксель выше (на масштабе от 150 % — на два): первый
 * введённый или последний удалённый символ сдвигал всё, что ниже поля в форме. Здесь строка обрезана до шрифта, и пустая
 * с непустой одной высоты. Заполненное поле рисуется как раньше, только курсор чуть короче. Многострочным полям стиль
 * не нужен: их высоту задаёт число строк.
 */
internal val fieldTextStyle: TextStyle
    @Composable
    @ReadOnlyComposable get() = MaterialTheme.typography.bodyLarge.copy(
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
