package com.sonnik.pin.ui

import androidx.compose.material3.Typography
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp

internal val LocalPalette = staticCompositionLocalOf { ThemePalette.PIN }

/** Меняем гарнитуру, сохраняя размеры, начертания и платформенные настройки отрисовки. */
internal fun Typography.forPalette(palette: ThemePalette): Typography =
    if (palette == ThemePalette.TEMINAL) {
        mapStyles { copy(fontFamily = FontFamily.Monospace, letterSpacing = 0.sp) }
    } else this

internal fun Typography.mapStyles(transform: TextStyle.() -> TextStyle): Typography =
    copy(
        displayLarge = displayLarge.transform(),
        displayMedium = displayMedium.transform(),
        displaySmall = displaySmall.transform(),
        headlineLarge = headlineLarge.transform(),
        headlineMedium = headlineMedium.transform(),
        headlineSmall = headlineSmall.transform(),
        titleLarge = titleLarge.transform(),
        titleMedium = titleMedium.transform(),
        titleSmall = titleSmall.transform(),
        bodyLarge = bodyLarge.transform(),
        bodyMedium = bodyMedium.transform(),
        bodySmall = bodySmall.transform(),
        labelLarge = labelLarge.transform(),
        labelMedium = labelMedium.transform(),
        labelSmall = labelSmall.transform(),
    )
