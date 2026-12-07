package com.sonnik.pin.desktop

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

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
    fun TextStyle.settled(): TextStyle = copy(letterSpacing = 0.sp, platformStyle = onWholePixels)
    val base = Typography()
    base.copy(
        displayLarge = base.displayLarge.settled(),
        displayMedium = base.displayMedium.settled(),
        displaySmall = base.displaySmall.settled(),
        headlineLarge = base.headlineLarge.settled(),
        headlineMedium = base.headlineMedium.settled(),
        headlineSmall = base.headlineSmall.settled(),
        titleLarge = base.titleLarge.settled(),
        titleMedium = base.titleMedium.settled(),
        titleSmall = base.titleSmall.settled(),
        bodyLarge = base.bodyLarge.settled(),
        bodyMedium = base.bodyMedium.settled(),
        bodySmall = base.bodySmall.settled(),
        labelLarge = base.labelLarge.settled(),
        labelMedium = base.labelMedium.settled(),
        labelSmall = base.labelSmall.settled(),
    )
}
