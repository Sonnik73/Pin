package com.sonnik.pin.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color.TRANSPARENT
import android.graphics.Color.WHITE
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidColorFilter
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.PanoramaTint
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.cityFilter
import com.sonnik.pin.ui.wallpaperResource
import kotlin.math.roundToInt

/** Одна небольшая картинка на все размеры RemoteViews и образец в настройках.
 * Прозрачность меняет сам ImageView, поэтому при движении ползунка не нужно декодировать панораму. */
internal object CalendarArtwork {
    private const val WIDTH = 480
    private const val HEIGHT = 180
    private data class Key(val style: PinStyle, val palette: ThemePalette, val colors: WidgetColors)
    private var cached: Pair<Key, Bitmap>? = null

    @Synchronized
    fun bitmap(context: Context, colors: WidgetColors): Bitmap? {
        val settings = (context.applicationContext as? PinApp)?.themeSettings
        val key = Key(settings?.style?.value ?: PinStyle.ENAMEL, settings?.palette?.value ?: ThemePalette.PIN, colors)
        cached?.let { if (it.first == key) return it.second }
        val options = BitmapFactory.Options().apply { inSampleSize = 2; inScaled = false }
        val source = BitmapFactory.decodeResource(context.resources, key.style.wallpaperResource, options) ?: return null
        val bitmap = try {
            render(source, key)
        } finally {
            source.recycle()
        }
        cached = key to bitmap
        return bitmap
    }

    private fun render(source: Bitmap, key: Key): Bitmap {
        val (style, palette, colors) = key
        val background = Color(colors.background)
        val primary = Color(colors.accent)
        val second = Color(colors.second)
        val filter = if (style == PinStyle.HACKER) cityFilter(palette, background, primary, second, colors.dark)
            else PanoramaTint(palette, background, primary, second, colors.dark).filter
        val picture = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { colorFilter = filter?.asAndroidColorFilter() }
        val w = WIDTH.toFloat()
        val h = HEIGHT.toFloat()
        canvas.drawBitmap(source, crop(source, style, colors.dark), Rect(0, 0, WIDTH, HEIGHT), paint)

        // Слева остаётся место под подписи событий, вверху — под числа календаря.
        val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        mask.shader = LinearGradient(w * .32f, 0f, w * .81f, 0f, TRANSPARENT, WHITE, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, mask)
        mask.shader = LinearGradient(0f, 0f, 0f, h * .62f, TRANSPARENT, WHITE, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, mask)
        // Плавно сводим угол к фону внутри скругления 20 dp даже при минимальной ширине 180 dp.
        val inset = w * 6f / 180f
        mask.shader = LinearGradient(w - inset, h - inset, w - 2 * inset, h - 2 * inset, TRANSPARENT, WHITE, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, mask)
        return picture.copy(Bitmap.Config.ARGB_8888, false)
    }

    private fun crop(source: Bitmap, style: PinStyle, dark: Boolean): Rect {
        // У города один кадр. У остальных тем две половины с разделительным швом.
        val city = style == PinStyle.HACKER
        val slice = if (city) source.height else (source.height / 2 - 1).coerceAtLeast(1)
        val width = (slice * WIDTH / HEIGHT).coerceIn(1, source.width)
        val height = (source.width * HEIGHT / WIDTH).coerceIn(1, slice)
        val top = (if (!city && dark) source.height - slice else 0) + (slice - height) / 2
        // Совмещаем кота с промежутком между субботой и воскресеньем.
        val focus = if (style == PinStyle.ENAMEL) .68f else .63f
        val left = if (city) (source.width - width) / 2
            else (source.width * focus - width * .83f).roundToInt().coerceIn(0, source.width - width)
        return Rect(left, top, left + width, top + height)
    }
}
