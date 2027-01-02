package com.sonnik.pin.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sonnik.pin.ui.LocalWallpaper
import org.jetbrains.skia.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import com.sonnik.pin.ui.DEFAULT_UI_SCALE
import com.sonnik.pin.ui.validUiScale
import com.sonnik.pin.ui.scaledForPin
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.LocalStyle
import com.sonnik.pin.ui.forStyle
import com.sonnik.pin.ui.shapes
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.LogicalDay
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.ui.ThemeMode
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme
import java.time.Clock
import java.util.prefs.Preferences

/** Настройки программы на этом компьютере (реестр Windows или папка data портативной версии): путь к Pin.zip. */
object DesktopPrefs {
    private val prefs = pinPreferences()

    internal val syncWriter: String by lazy {
        // Настройки Portable копируются вместе с папкой. Два независимо запущенных
        // экземпляра не должны нумеровать правки от имени одного автора.
        if (Portable.enabled) return@lazy "w-" + java.util.UUID.randomUUID()
        prefs.get("syncWriter", null) ?: ("w-" + java.util.UUID.randomUUID()).also {
            prefs.put("syncWriter", it)
            runCatching { prefs.flush() }
        }
    }

    var path: String?
        get() {
            val value = prefs.get("zip", null) ?: return null
            val home = Portable.home ?: return value
            return home.openPath(value)
        }
        set(value) {
            if (value == null) prefs.remove("zip") else prefs.put("zip", Portable.home?.storePath(value) ?: value)
            prefs.flush()
        }

    /** Когда начинается новый день (как в настройках телефона): до этого времени — ещё вчера. */
    var boundaryMinutes by mutableStateOf(prefs.getInt("boundary", LogicalDay.DEFAULT_BOUNDARY_MINUTES))
        private set

    fun setBoundary(minutes: Int) {
        boundaryMinutes = minutes
        prefs.putInt("boundary", minutes)
        runCatching { prefs.flush() }
    }

    /** Логический день по текущей границе. */
    fun logicalDay(): LogicalDay = LogicalDay(Clock.systemDefaultZone(), boundaryMinutes)

    /** Главное окно: где, каким размером и «на весь экран» его оставили в прошлый раз; null — ещё не запоминали. */
    internal var window: WindowPlace?
        get() = WindowPlace.parse(prefs.get("window", null))
        set(value) {
            if (value == null) prefs.remove("window") else prefs.put("window", value.format())
            prefs.flush()
        }
}

/** Оформление на этом компьютере — как «Оформление» в настройках телефона. */
object Appearance {
    private val prefs = pinPreferences()

    internal val planner = com.sonnik.pin.ui.PlannerOptions(
        { prefs.get("planner.$it", "") },
        { k, v ->
            if (v.length <= Preferences.MAX_VALUE_LENGTH) {
                prefs.put("planner.$k", v)
                if (Portable.enabled) prefs.flush()
            }
        },
    )
    var mode by mutableStateOf(ThemeMode.entries.firstOrNull { it.name == prefs.get("theme_mode", null) } ?: ThemeMode.SYSTEM)
        private set
    var palette by mutableStateOf(ThemePalette.parse(prefs.get("theme_palette", null)).let { if (it == ThemePalette.DYNAMIC) ThemePalette.PIN else it })
        private set
    var uiScale by mutableStateOf(validUiScale(prefs.getInt("ui_scale", DEFAULT_UI_SCALE)))
        private set

    fun changeUiScale(percent: Int) {
        uiScale = validUiScale(percent)
        prefs.putInt("ui_scale", uiScale)
        if (Portable.enabled) prefs.flush()
    }

    var style by mutableStateOf(PinStyle.restore(prefs.get("pin_style", null), prefs.getBoolean("soft_depth", true)))
        private set
    var pureBlack by mutableStateOf(prefs.getBoolean("pure_black", false))
        private set

    /**
     * Язык интерфейса. Не выбирали: где Pin только что поставили (в настройках ничего нет), — как в системе; после обновления
     * с версии, где выбора не было, — русский: интерфейс был русский и не должен смениться сам.
     */
    private var chosenLanguage: Lang by mutableStateOf(prefs.get("language", null)?.let(Lang::parse) ?: defaultLanguage())

    /** Выбранный язык; меняется только через [setLanguage] — вместе с сохранением и применением. */
    val language: Lang get() = chosenLanguage

    fun update(mode: ThemeMode = this.mode, palette: ThemePalette = this.palette, pureBlack: Boolean = this.pureBlack, style: PinStyle = this.style) {
        this.style = style
        prefs.put("pin_style", style.name)
        this.mode = mode
        this.palette = palette
        this.pureBlack = pureBlack
        prefs.put("theme_mode", mode.name)
        prefs.put("theme_palette", palette.name)
        prefs.putBoolean("pure_black", pureBlack)
        prefs.flush()
    }

    /** Сменить язык: сохраняется и сразу применяется ко всем текстам ([Strings.setLang]). */
    fun setLanguage(value: Lang) {
        chosenLanguage = value
        runCatching { prefs.put("language", value.name); prefs.flush() }
        Strings.setLang(value)
    }

    /** Установить сохранённый язык при старте программы: все тексты — уже на нём. */
    fun applyLanguage() = Strings.setLang(language)

    private fun defaultLanguage(): Lang = if (runCatching { prefs.keys().isEmpty() }.getOrDefault(false)) Lang.SYSTEM else Lang.RU
}

/** Выключенные функции на этом компьютере — как Настройки → «Функции» на телефоне. */
object DesktopFeatures {
    private val prefs = pinPreferences()

    var disabled by mutableStateOf(Feature.parseDisabled(prefs.get("disabled_features", null)))
        private set

    fun set(feature: Feature, on: Boolean) {
        disabled = if (on) disabled - feature else disabled + feature
        prefs.put("disabled_features", Feature.formatDisabled(disabled))
        prefs.flush()
    }
}

/** Включена ли часть программы. */
fun Feature.on(): Boolean = this !in DesktopFeatures.disabled

@Composable
internal fun isDark(): Boolean = when (Appearance.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

private val desktopFont by lazy {
    FontFamily(
        Font("font/manrope_regular.ttf", FontWeight.Normal),
        Font("font/manrope_semibold.ttf", FontWeight.SemiBold),
        Font("font/manrope_extrabold.ttf", FontWeight.ExtraBold),
    )
}

@Composable
internal fun PinTheme(
    dark: Boolean = isDark(),
    palette: ThemePalette = Appearance.palette,
    style: PinStyle = Appearance.style,
    transparent: Boolean = false,
    active: Boolean = true,
    content: @Composable () -> Unit,
) {
    // Смена языка пересобирает всё содержимое окна: строки переведены в момент показа, и иначе окно осталось бы на старом языке.
    key(Appearance.language) {
        val colors = remember(palette, dark, Appearance.pureBlack, style) {
            staticColorScheme(palette, dark, Appearance.pureBlack).forStyle(style, palette)
        }
        CompositionLocalProvider(
            com.sonnik.pin.ui.LocalPalette provides palette,
            LocalStyle provides style,
            com.sonnik.pin.ui.LocalWindowActive provides active,
            LocalWallpaper provides if (Appearance.planner.wallpaperEnabled) remember(style) { lazy { loadWallpaper(style) } } else null,
            com.sonnik.pin.ui.LocalPlanner provides Appearance.planner,
            LocalDensity provides LocalDensity.current.scaledForPin(Appearance.uiScale),
        ) {
            MaterialTheme(
                colorScheme = colors,
                typography = remember(palette, style) { desktopTypography.forStyle(style, palette, desktopFont) },
                shapes = style.shapes(),
            ) {
                com.sonnik.pin.ui.TaskPulseHost {
                    if (transparent) content()
                    else Surface(Modifier.fillMaxSize(), color = colors.background, content = content)
                }
            }
        }
    }
}

// Дневная и ночная панорамы лежат в одном файле, смена палитры не требует декодирования.
private fun loadWallpaper(style: PinStyle): androidx.compose.ui.graphics.ImageBitmap {
    val file = if (style == PinStyle.HACKER) "hacker_city.png" else "panorama_${style.name.lowercase()}.webp"
    val bytes = checkNotNull(Appearance::class.java.getResourceAsStream("/$file")) { file }.use { it.readBytes() }
    return Image.makeFromEncoded(bytes).toComposeImageBitmap()
}
