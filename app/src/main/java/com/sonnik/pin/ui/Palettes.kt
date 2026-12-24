package com.sonnik.pin.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.sonnik.pin.engine.tr

// Палитры без Android: этот файл собирается и в программу для Windows (модуль desktop).

/** Цвета булавки: красная головка на бумаге. */
object PinColors {
    val Red = Color(0xFFC8423A)
    val RedLight = Color(0xFFFF8A7F)
    val Amber = Color(0xFFB7791F)
    val AmberLight = Color(0xFFF0B45A)
    val Paper = Color(0xFFFBF8F1)
    val Ink = Color(0xFF1F2328)
    val Night = Color(0xFF16181C)

    /** Успех — выполненная задача: зелёный в любой палитре (оттенки «Стали»), красный оставлен важному. */
    val Done = Color(0xFF2E7D5B)
    val DoneDark = Color(0xFF1E4D37)
    val DoneMark = Color(0xFF8FD6AE)
}

/** Заливка и галочка отметки «выполнено»: [dark] — тёмная ли тема. */
fun doneColors(dark: Boolean): Pair<Color, Color> =
    if (dark) PinColors.DoneDark to PinColors.DoneMark else PinColors.Done to Color.White

/** Светлая, тёмная или как в системе. Название — на языке интерфейса, поэтому оно геттер, а не поле перечисления. */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    val title: String get() = when (this) {
        SYSTEM -> tr("Как в системе")
        LIGHT -> tr("Светлая")
        DARK -> tr("Тёмная")
    }
}

/**
 * Палитры — как в SonnikToPower: основной акцент, второй акцент (у Pin — переносы и графики) и лёгкий оттенок фона;
 * [tintStrength] — насколько сильно оттенок окрашивает фон и карточки. [PIN] — родная палитра Pin (красная булавка
 * на бумаге), [DYNAMIC] — цвета обоев (Android 12+). Имена enum хранятся в настройках — не переименовывать.
 * Название палитры показывают и телефон, и Windows — на языке интерфейса ([title]).
 */
enum class ThemePalette(
    val lightPrimary: Color,
    val darkPrimary: Color,
    val lightTertiary: Color,
    val darkTertiary: Color,
    val tint: Color,
    val tintStrength: Float = 1f,
    /** Сколько тёмной основы подмешивать в контейнер акцента тёмной темы: меньше — ярче контейнер (кнопки, чипы). */
    val containerMix: Float = 0.68f,
) {
    PIN(PinColors.Red, PinColors.RedLight, PinColors.Amber, PinColors.AmberLight, Color(0xFFB59A5A)),
    STEEL(Color(0xFF2F5C8F), Color(0xFFA9C7F0), Color(0xFF2E7D5B), Color(0xFF8FD6AE), Color(0xFF2F5C8F)),
    FOREST(Color(0xFF2E6B3F), Color(0xFF94D3A2), Color(0xFF7A5A14), Color(0xFFE0C27A), Color(0xFF3F6B4A)),
    SUNSET(Color(0xFFB4501C), Color(0xFFFFB68F), Color(0xFF00796B), Color(0xFF7FD3C6), Color(0xFFB4501C)),
    AMETHYST(Color(0xFF6A4BA8), Color(0xFFCDB8FF), Color(0xFF2E7D7A), Color(0xFF86D5CF), Color(0xFF6A4BA8)),
    GRAPHITE(Color(0xFF3C4043), Color(0xFFD0D3D6), Color(0xFF5B6B78), Color(0xFFB4C2CC), Color(0xFF6B6F73)),

    /** «Кузница»: тёмный металл и раскалённое железо. */
    FORGE(Color(0xFFB8441A), Color(0xFFFF8A50), Color(0xFF8D6E2A), Color(0xFFE3B95C), Color(0xFF7A4A30), tintStrength = 2.5f),

    /** «Гарнизон»: олива, бронза и пергамент — в тон «Крепости». */
    GARRISON(Color(0xFF56682F), Color(0xFFBFD08A), Color(0xFF8C5A2B), Color(0xFFE2A66B), Color(0xFFA68A4E), tintStrength = 3f),

    /** «Киберпанк»: неоновый жёлтый и циан на ночной фиолетовой подложке; контейнеры акцента — ярче обычного. */
    CYBER(Color(0xFF8F6B00), Color(0xFFFCEE0A), Color(0xFF00696E), Color(0xFF00E0F0), Color(0xFF5A4395), tintStrength = 3f, containerMix = 0.35f),

    /** Нейтральная «Сталь» с синим акцентом и неоновым цианом «Киберпанка» в тёмном режиме. */
    CRYSTAL(Color(0xFF0062D6), CYBER.darkTertiary, STEEL.lightTertiary, STEEL.darkTertiary, STEEL.tint),

    /** «Кибербез»: красный акцент на холодной основе, синий — второй акцент. */
    CYBERSEC(Color(0xFFBD1D39), Color(0xFFFF657A), Color(0xFF1558C6), Color(0xFF5BA9FF), Color(0xFF285EB6)),

    /** Teminal сохраняет цвета консоли и при светлой системной теме. */
    TEMINAL(Color(0xFF8AFF25), Color(0xFF8AFF25), Color(0xFF44F88C), Color(0xFF44F88C), Color(0xFF397E34)),

    PHANTOM(Color(0xFF006954), Color(0xFF37FFCB), Color(0xFF6A40C4), Color(0xFFB49AFF), Color(0xFF14685D)),
    OVERDRIVE(Color(0xFFB5210D), Color(0xFFFF624F), Color(0xFF804127), Color(0xFFF1D8BC), Color(0xFF8A3026)),

    /** «Обои»: цвета обоев телефона, задаёт система (Android 12+). */
    DYNAMIC(Color(0xFF2F5C8F), Color(0xFFA9C7F0), Color(0xFF2E7D5B), Color(0xFF8FD6AE), Color(0xFF2F5C8F));

    /** У Teminal всегда чёрный фон. Выбранный пользователем режим остаётся для остальных палитр. */
    fun usesDarkColors(dark: Boolean): Boolean = this == TEMINAL || dark

    /** Название палитры на языке интерфейса; перевод — в словаре ([tr]). */
    val title: String get() = when (this) {
        PIN -> tr("Булавка")
        STEEL -> tr("Сталь")
        FOREST -> tr("Лес")
        SUNSET -> tr("Закат")
        AMETHYST -> tr("Аметист")
        GRAPHITE -> tr("Графит")
        FORGE -> tr("Кузница")
        GARRISON -> tr("Гарнизон")
        CYBER -> tr("Киберпанк")
        CRYSTAL -> tr("Кристалл")
        CYBERSEC -> tr("Кибербез")
        TEMINAL -> "Teminal"
        PHANTOM -> tr("Фантом")
        OVERDRIVE -> tr("Форсаж")
        DYNAMIC -> tr("Обои")
    }

    companion object {
        fun parse(name: String?): ThemePalette = entries.firstOrNull { it.name == name } ?: PIN
    }
}

private val Light = lightColorScheme(
    primary = PinColors.Red,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD5),
    onPrimaryContainer = Color(0xFF410002),
    secondary = Color(0xFF5E6470),
    secondaryContainer = Color(0xFFE6E2D6),
    onSecondaryContainer = PinColors.Ink,
    tertiary = PinColors.Amber,
    tertiaryContainer = Color(0xFFFBE9C8),
    onTertiaryContainer = Color(0xFF4A3000),
    background = PinColors.Paper,
    onBackground = PinColors.Ink,
    surface = PinColors.Paper,
    onSurface = PinColors.Ink,
    surfaceVariant = Color(0xFFEDE8DC),
    onSurfaceVariant = Color(0xFF5B5F66),
    surfaceContainer = Color(0xFFF3EEE3),
    surfaceContainerLow = Color(0xFFF7F3EA),
    surfaceContainerHigh = Color(0xFFEDE8DC),
    outlineVariant = Color(0xFFD8D2C4),
)

private val Dark = darkColorScheme(
    primary = PinColors.RedLight,
    onPrimary = Color(0xFF690005),
    primaryContainer = Color(0xFF8C1D18),
    onPrimaryContainer = Color(0xFFFFDAD5),
    secondary = Color(0xFFC3C7D0),
    secondaryContainer = Color(0xFF33363C),
    tertiary = PinColors.AmberLight,
    tertiaryContainer = Color(0xFF4A3410),
    onTertiaryContainer = Color(0xFFF7DDB0),
    background = PinColors.Night,
    onBackground = Color(0xFFE6E2DA),
    surface = PinColors.Night,
    onSurface = Color(0xFFE6E2DA),
    surfaceVariant = Color(0xFF2A2D33),
    onSurfaceVariant = Color(0xFFB9BCC4),
    surfaceContainer = Color(0xFF1F2227),
    surfaceContainerLow = Color(0xFF1B1D22),
    surfaceContainerHigh = Color(0xFF282B31),
    outlineVariant = Color(0xFF3A3D44),
)

/*
 * Остальные палитры — от нейтральной основы SonnikToPower заменой акцентов и лёгким оттенком фона.
 */
private val BaseLight = lightColorScheme(
    primary = Color(0xFF2F5C8F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE7F5),
    onPrimaryContainer = Color(0xFF0F2A47),
    secondary = Color(0xFF56606D),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6EBF1),
    onSecondaryContainer = Color(0xFF1B2430),
    tertiary = Color(0xFF2E7D5B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6EFE2),
    onTertiaryContainer = Color(0xFF0C3A26),
    error = Color(0xFFB3261E),
    errorContainer = Color(0xFFFBE4E2),
    onErrorContainer = Color(0xFF5C1A16),
    background = Color(0xFFF3F5F8),
    onBackground = Color(0xFF1A1C1F),
    surface = Color(0xFFF3F5F8),
    onSurface = Color(0xFF1A1C1F),
    surfaceVariant = Color(0xFFE6E9EE),
    onSurfaceVariant = Color(0xFF5F6672),
    outline = Color(0xFF8A919C),
    outlineVariant = Color(0xFFDDE1E6),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color.White,
)

private val BaseDark = darkColorScheme(
    primary = Color(0xFFA9C7F0),
    onPrimary = Color(0xFF0F2A47),
    primaryContainer = Color(0xFF2A4566),
    onPrimaryContainer = Color(0xFFDCE7F5),
    secondary = Color(0xFFBCC5D1),
    onSecondary = Color(0xFF26303B),
    secondaryContainer = Color(0xFF2C333C),
    onSecondaryContainer = Color(0xFFDCE3EC),
    tertiary = Color(0xFF8FD6AE),
    onTertiary = Color(0xFF0C3A26),
    tertiaryContainer = Color(0xFF1E4D37),
    onTertiaryContainer = Color(0xFFD6EFE2),
    error = Color(0xFFF2B8B5),
    errorContainer = Color(0xFF4A1C19),
    onErrorContainer = Color(0xFFFBE4E2),
    background = Color(0xFF111317),
    onBackground = Color(0xFFE3E5E9),
    surface = Color(0xFF111317),
    onSurface = Color(0xFFE3E5E9),
    surfaceVariant = Color(0xFF2A2F36),
    onSurfaceVariant = Color(0xFFA9B0BA),
    outline = Color(0xFF6E7681),
    outlineVariant = Color(0xFF30353D),
    surfaceContainerLowest = Color(0xFF0C0E11),
    surfaceContainerLow = Color(0xFF16191D),
    surfaceContainer = Color(0xFF181B20),
    surfaceContainerHigh = Color(0xFF23272E),
    surfaceContainerHighest = Color(0xFF1C2026),
)

private val DarkBase = Color(0xFF111317)

private fun lightScheme(p: ThemePalette): ColorScheme = BaseLight.copy(
    primary = p.lightPrimary,
    primaryContainer = lerp(p.lightPrimary, Color.White, 0.86f),
    onPrimaryContainer = lerp(p.lightPrimary, Color.Black, 0.55f),
    secondary = lerp(BaseLight.secondary, p.tint, 0.2f * p.tintStrength),
    secondaryContainer = lerp(BaseLight.secondaryContainer, p.tint, 0.1f * p.tintStrength),
    tertiary = p.lightTertiary,
    tertiaryContainer = lerp(p.lightTertiary, Color.White, 0.85f),
    onTertiaryContainer = lerp(p.lightTertiary, Color.Black, 0.6f),
    background = lerp(Color(0xFFF4F5F7), p.tint, 0.05f * p.tintStrength),
    surface = lerp(Color(0xFFF4F5F7), p.tint, 0.05f * p.tintStrength),
    surfaceVariant = lerp(Color(0xFFE6E8EC), p.tint, 0.08f * p.tintStrength),
    // На насыщенном фоне «Кузницы» и «Гарнизона» светло-серые подписи теряют контраст.
    onSurfaceVariant = if (p.tintStrength > 1f) Color(0xFF515761) else BaseLight.onSurfaceVariant,
    outlineVariant = lerp(Color(0xFFDDE0E4), p.tint, 0.06f * p.tintStrength),
)

private fun darkScheme(p: ThemePalette): ColorScheme = BaseDark.copy(
    primary = p.darkPrimary,
    onPrimary = lerp(p.darkPrimary, Color.Black, 0.75f),
    primaryContainer = lerp(p.darkPrimary, DarkBase, p.containerMix),
    onPrimaryContainer = lerp(p.darkPrimary, Color.White, 0.7f),
    secondary = lerp(BaseDark.secondary, p.tint, 0.2f * p.tintStrength),
    secondaryContainer = lerp(BaseDark.secondaryContainer, p.tint, 0.1f * p.tintStrength),
    tertiary = p.darkTertiary,
    onTertiary = lerp(p.darkTertiary, Color.Black, 0.75f),
    tertiaryContainer = lerp(p.darkTertiary, DarkBase, 0.7f),
    onTertiaryContainer = lerp(p.darkTertiary, Color.White, 0.7f),
    background = lerp(DarkBase, p.tint, 0.04f * p.tintStrength),
    surface = lerp(DarkBase, p.tint, 0.04f * p.tintStrength),
    surfaceVariant = lerp(BaseDark.surfaceVariant, p.tint, 0.08f * p.tintStrength),
    outlineVariant = lerp(BaseDark.outlineVariant, p.tint, 0.06f * p.tintStrength),
    surfaceContainerLowest = lerp(BaseDark.surfaceContainerLowest, p.tint, 0.03f * p.tintStrength),
    surfaceContainerLow = lerp(BaseDark.surfaceContainerLow, p.tint, 0.05f * p.tintStrength),
    surfaceContainer = lerp(BaseDark.surfaceContainer, p.tint, 0.05f * p.tintStrength),
    surfaceContainerHigh = lerp(BaseDark.surfaceContainerHigh, p.tint, 0.05f * p.tintStrength),
    surfaceContainerHighest = lerp(BaseDark.surfaceContainerHighest, p.tint, 0.05f * p.tintStrength),
)

private fun cyberSecScheme(dark: Boolean): ColorScheme {
    val p = ThemePalette.CYBERSEC
    return if (dark) darkScheme(p).copy(
        background = Color(0xFF090F1E), surface = Color(0xFF090F1E),
        surfaceContainerLowest = Color(0xFF070C18), surfaceContainerLow = Color(0xFF0F192B),
        surfaceContainer = Color(0xFF121E33), surfaceContainerHigh = Color(0xFF17253C),
        surfaceContainerHighest = Color(0xFF1D2D48), surfaceVariant = Color(0xFF1F304D),
        onSurfaceVariant = Color(0xFFAABBD6), outlineVariant = Color(0xFF304361),
        secondary = p.darkTertiary, onSecondary = Color(0xFF001B3D),
        secondaryContainer = Color(0xFF163662), onSecondaryContainer = Color(0xFFDAEAFF),
        surfaceTint = p.darkPrimary,
    ) else lightScheme(p).copy(
        secondary = p.lightTertiary, secondaryContainer = Color(0xFFDCEAFF),
        onSecondaryContainer = Color(0xFF0B336C), surfaceTint = p.lightPrimary,
    )
}

private fun contrastScheme(p: ThemePalette, dark: Boolean): ColorScheme {
    val phantom = p == ThemePalette.PHANTOM
    fun pair(cool: Long, warm: Long) = Color(if (phantom) cool else warm)
    val base = if (dark) darkScheme(p) else lightScheme(p)
    val canvas = if (dark) pair(0xFF080A0E, 0xFF0C0B0E) else pair(0xFFF2F6F7, 0xFFF6F4F2)
    val ink = if (dark) pair(0xFFF4F8FC, 0xFFFFFCFC) else pair(0xFF10212C, 0xFF221720)
    val panel = if (dark) pair(0xFF13181E, 0xFF19181C) else Color.White
    return base.copy(
        background = canvas, surface = canvas, surfaceTint = base.primary,
        onSurface = ink, onBackground = ink,
        onSurfaceVariant = if (dark) pair(0xFFA9B5C3, 0xFFBBB6C0) else pair(0xFF4D5E66, 0xFF624B49),
        onPrimary = if (dark) pair(0xFF031410, 0xFF1B0907) else Color.White,
        outlineVariant = if (dark) pair(0xFF253039, 0xFF343136) else pair(0xFFCEDBDA, 0xFFE4D8D6),
        surfaceContainerLowest = canvas, surfaceContainerLow = panel, surfaceContainer = panel,
        surfaceContainerHigh = lerp(panel, ink, .04f), surfaceContainerHighest = lerp(panel, ink, .08f),
        secondary = base.tertiary, onSecondary = base.onTertiary,
        secondaryContainer = base.tertiaryContainer, onSecondaryContainer = base.onTertiaryContainer,
    )
}

private fun teminalScheme(): ColorScheme {
    val p = ThemePalette.TEMINAL
    return darkScheme(p).copy(
        background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black,
        onBackground = Color(0xFFB9FF99), onSurface = Color(0xFFB9FF99),
        surfaceContainerLow = Color(0xFF051007), surfaceContainer = Color(0xFF08150B),
        surfaceContainerHigh = Color(0xFF0F2113), surfaceContainerHighest = Color(0xFF162C19),
        surfaceVariant = Color(0xFF152A18), onSurfaceVariant = Color(0xFF8BC78B),
        secondary = Color(0xFF95DB81), onSecondary = Color(0xFF07250B),
        secondaryContainer = Color(0xFF1C3B16), onSecondaryContainer = Color(0xFFBEFF9B),
        outline = Color(0xFF619C5A), outlineVariant = Color(0xFF285431), surfaceTint = p.darkPrimary,
    )
}

/** Чёрный фон для AMOLED: экран не светится, карточки чуть светлее. */
private fun ColorScheme.pureBlack(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0B0B0C),
    surfaceContainer = Color(0xFF111214),
    surfaceContainerHigh = Color(0xFF1B1C1F),
    surfaceContainerHighest = Color(0xFF151618),
)

/** Схема палитры без цветов обоев: у «Обоев» (и вне Android) — основа «Стали». */
fun staticColorScheme(palette: ThemePalette, dark: Boolean, pureBlack: Boolean = false): ColorScheme {
    val scheme = when (palette) {
        ThemePalette.PIN -> if (dark) Dark else Light
        ThemePalette.STEEL, ThemePalette.DYNAMIC -> if (dark) BaseDark else BaseLight
        ThemePalette.CRYSTAL -> if (dark) {
            BaseDark.copy(primary = palette.darkPrimary, primaryContainer = Color(0xFF004D68))
        } else {
            BaseLight.copy(primary = palette.lightPrimary, primaryContainer = Color(0xFFCCE9FF))
        }
        ThemePalette.CYBERSEC -> cyberSecScheme(dark)
        ThemePalette.TEMINAL -> teminalScheme()
        ThemePalette.PHANTOM, ThemePalette.OVERDRIVE -> contrastScheme(palette, dark)
        else -> if (dark) darkScheme(palette) else lightScheme(palette)
    }
    return if (palette.usesDarkColors(dark) && pureBlack) scheme.pureBlack() else scheme
}
