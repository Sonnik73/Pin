package com.sonnik.pin.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.imageResource
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.R
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private val phoneFont by lazy {
    FontFamily(
        Font(R.font.manrope_regular, FontWeight.Normal),
        Font(R.font.manrope_semibold, FontWeight.SemiBold),
        Font(R.font.manrope_extrabold, FontWeight.ExtraBold),
    )
}

/** Настройки оформления — на устройстве (SharedPreferences), как в SonnikToPower; в синхронизацию не попадают. */
class ThemeSettings(context: Context) {
    private val prefs = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    internal val planner = PlannerOptions({ prefs.getString("planner.$it", "").orEmpty() }, { k,v -> prefs.edit().putString("planner.$k",v).apply() })
    private val _mode = MutableStateFlow(ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_MODE, null) } ?: ThemeMode.SYSTEM)
    val mode: StateFlow<ThemeMode> = _mode.asStateFlow()

    private val _palette = MutableStateFlow(ThemePalette.parse(prefs.getString(KEY_PALETTE, null)))
    val palette: StateFlow<ThemePalette> = _palette.asStateFlow()

    private val _uiScale = MutableStateFlow(validUiScale(prefs.getInt(KEY_UI_SCALE, DEFAULT_UI_SCALE)))
    val uiScale: StateFlow<Int> = _uiScale.asStateFlow()

    fun setUiScale(percent: Int) {
        val scale = validUiScale(percent)
        prefs.edit().putInt(KEY_UI_SCALE, scale).apply()
        _uiScale.value = scale
    }

    private val _style = MutableStateFlow(PinStyle.restore(prefs.getString(KEY_STYLE, null), prefs.getBoolean("soft_depth", true)))
    val style: StateFlow<PinStyle> = _style.asStateFlow()

    private val _pureBlack = MutableStateFlow(prefs.getBoolean(KEY_PURE_BLACK, false))
    val pureBlack: StateFlow<Boolean> = _pureBlack.asStateFlow()

    /**
     * Язык интерфейса. Не выбирали: там, где Pin только что поставили, — как в системе; после обновления с версии, где выбора
     * не было, — русский (интерфейс был русский, и он не должен смениться сам).
     */
    private val _language = MutableStateFlow(prefs.getString(KEY_LANGUAGE, null)?.let(Lang::parse) ?: defaultLanguage(context).also { first ->
        prefs.edit().putString(KEY_LANGUAGE, first.name).apply()
    })
    val language: StateFlow<Lang> = _language.asStateFlow()

    fun setMode(value: ThemeMode) {
        prefs.edit().putString(KEY_MODE, value.name).apply()
        _mode.value = value
    }

    fun setPalette(value: ThemePalette) {
        prefs.edit().putString(KEY_PALETTE, value.name).apply()
        _palette.value = value
    }

    fun setStyle(value: PinStyle) {
        prefs.edit().putString(KEY_STYLE, value.name).apply()
        _style.value = value
    }

    fun setPureBlack(value: Boolean) {
        prefs.edit().putBoolean(KEY_PURE_BLACK, value).apply()
        _pureBlack.value = value
    }

    /** Сменить язык: сохраняется и сразу применяется ко всем текстам ([Strings.setLang]). */
    fun setLanguage(value: Lang) {
        prefs.edit().putString(KEY_LANGUAGE, value.name).apply()
        // PinApp обновляет каналы уведомлений в фоне сразу после публикации языка.
        Strings.setLang(value)
        _language.value = value
    }

    /** Установить сохранённый язык при старте процесса (уведомления, виджеты и синхронизация пишут тексты тем же языком). */
    fun applyLanguage() = Strings.setLang(_language.value)

    private fun defaultLanguage(context: Context): Lang {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        return if (info == null || info.firstInstallTime == info.lastUpdateTime) Lang.SYSTEM else Lang.RU
    }

    private companion object {
        const val KEY_LANGUAGE = "language"
        const val KEY_MODE = "theme_mode"
        const val KEY_PALETTE = "theme_palette"
        const val KEY_UI_SCALE = "ui_scale"
        const val KEY_STYLE = "pin_style"
        const val KEY_PURE_BLACK = "pure_black"
    }
}

/** Схема цветов палитры [palette] в светлом или тёмном варианте. */
@Composable
@ReadOnlyComposable
fun colorSchemeFor(palette: ThemePalette, dark: Boolean, pureBlack: Boolean = false): ColorScheme =
    androidColorScheme(LocalContext.current, palette, dark, pureBlack)

/** Приложение и виджеты берут одну палитру, включая системные цвета Android 12+. */
internal fun androidColorScheme(context: Context, palette: ThemePalette, dark: Boolean, pureBlack: Boolean): ColorScheme {
    if (palette == ThemePalette.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val scheme = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return if (dark && pureBlack) scheme.copy(
            background = Color.Black,
            surface = Color.Black,
            surfaceContainerLowest = Color.Black,
            surfaceContainerLow = Color(0xFF0B0B0C),
            surfaceContainer = Color(0xFF111214),
            surfaceContainerHigh = Color(0xFF1B1C1F),
            surfaceContainerHighest = Color(0xFF151618),
        ) else scheme
    }
    return staticColorScheme(palette, dark, pureBlack)
}

/** Цвета обоев есть только с Android 12. */
val ThemePalette.Companion.available: List<ThemePalette>
    get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ThemePalette.entries else ThemePalette.entries - ThemePalette.DYNAMIC

/** Тёмная ли тема для выбранного режима. */
@Composable
@ReadOnlyComposable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

internal val PinStyle.wallpaperResource: Int
    get() = when (this) {
        PinStyle.ENAMEL -> R.drawable.panorama_enamel
        PinStyle.NORTH -> R.drawable.panorama_north
        PinStyle.NOTEBOOK -> R.drawable.panorama_notebook
        PinStyle.SOFT -> R.drawable.panorama_soft
        PinStyle.CLASSIC -> R.drawable.panorama_classic
        PinStyle.HACKER -> R.drawable.hacker_city
    }

/** Тема Pin по настройкам оформления (вне приложения — например, в превью — родная палитра). */
@Composable
fun PinTheme(content: @Composable () -> Unit) {
    val settings = (LocalContext.current.applicationContext as? PinApp)?.themeSettings
    if (settings == null) {
        UiLanguage {
            MaterialTheme(colorScheme = colorSchemeFor(ThemePalette.PIN, isSystemInDarkTheme()), content = content)
        }
        return
    }
    val mode by settings.mode.collectAsStateWithLifecycle()
    val palette by settings.palette.collectAsStateWithLifecycle()
    val scale by settings.uiScale.collectAsStateWithLifecycle()
    val style by settings.style.collectAsStateWithLifecycle()
    val pureBlack by settings.pureBlack.collectAsStateWithLifecycle()
    val language by settings.language.collectAsStateWithLifecycle()
    // Смена языка пересобирает весь интерфейс: строки переведены в момент показа, и иначе экраны остались бы на старом языке.
    key(language) {
        UiLanguage {
            val colors = colorSchemeFor(palette, isDarkTheme(mode), pureBlack)
            val resources = LocalContext.current.resources
            CompositionLocalProvider(
                LocalPalette provides palette,
                LocalWallpaper provides if (settings.planner.wallpaperEnabled) remember(resources, style) {
                    lazy { ImageBitmap.imageResource(resources, style.wallpaperResource) }
                } else null,
                LocalStyle provides style,
                LocalPlanner provides settings.planner,
                LocalDensity provides LocalDensity.current.scaledForPin(scale),
            ) {
                val base = MaterialTheme.typography
                MaterialTheme(
                    colorScheme = remember(colors, style, palette) { colors.forStyle(style, palette) },
                    typography = remember(base, palette, style) { base.forStyle(style, palette, phoneFont) },
                    shapes = style.shapes(),
                ) { TaskPulseHost(content) }
            }
        }
    }
}

/**
 * Язык системных компонентов Material — `DatePicker` и `TimePicker`. Месяцы, дни недели и «AM/PM» они берут из
 * [LocalConfiguration], служебные подписи («Select date») — из ресурсов [LocalContext], а не из [Strings]: в английском
 * интерфейсе на русском телефоне календарь остался бы русским. Даёт локаль [Strings.locale] — по-русски системную, так
 * что по-русски ничего не меняется.
 *
 * Окно Compose-диалога — отдельное представление, и оно заново предоставляет обе локали из контекста окна: подмена из
 * корня ([PinTheme]) туда не доходит. Поэтому содержимое диалога с пикером оборачивают в [UiLanguage] ещё раз.
 *
 * Контекст — обёртка над прежним ([ContextWrapper]) с ресурсами нужной локали, а не тот, что вернул
 * `createConfigurationContext`: так `LocalContext.current` по-прежнему разворачивается в окно приложения через
 * `baseContext` (вход в Google Диск ищет его так), и запуск экранов настроек идёт от окна, без флага новой задачи.
 */
@Composable
fun UiLanguage(content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Конфигурацию берём живую — её обновляет система (поворот, шрифт); меняется в ней только локаль.
    val configuration = LocalConfiguration.current
    val settings = (context.applicationContext as? PinApp)?.themeSettings
    // Вне приложения (превью) языка в настройках нет — как в системе.
    val chosen by (settings?.language ?: remember { MutableStateFlow(Lang.SYSTEM) }).collectAsStateWithLifecycle()
    val locale = Strings.locale()
    val localized = remember(context, configuration, chosen, locale) {
        val withLocale = Configuration(configuration).apply { setLocale(locale) }
        val resources = context.createConfigurationContext(Configuration(withLocale)).resources
        withLocale to object : ContextWrapper(context) {
            override fun getResources(): Resources = resources
        }
    }
    CompositionLocalProvider(
        LocalConfiguration provides localized.first,
        LocalContext provides localized.second,
        content = content,
    )
}

/** Фон рисуется под Scaffold. Карточки, редакторы и диалоги сохраняют свою заливку. */
@Composable
internal fun tabCanvasColor() = if (hasWallpaper()) Color.Transparent else MaterialTheme.colorScheme.background
