package com.sonnik.pin.widget

import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.PinApp
import com.sonnik.pin.R
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.ThemeMode
import com.sonnik.pin.ui.ThemePalette
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CalendarArtworkTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()

    @Test
    fun artworkFadesTowardsDatesAndFollowsTheme() {
        val settings = app.themeSettings
        val style = settings.style.value
        val palette = settings.palette.value
        val mode = settings.mode.value
        fun image() = checkNotNull(CalendarArtwork.bitmap(app, WidgetColors.current(app)))
        try {
            for (choice in PinStyle.entries) {
                settings.setStyle(choice)
                settings.setPalette(ThemePalette.PIN)
                settings.setMode(ThemeMode.LIGHT)
                val day = image()
                assertSame(day, image())
                assertEquals(0, Color.alpha(day.getPixel(day.width / 4, day.height * 3 / 4)))
                assertTrue(Color.alpha(day.getPixel(day.width * 4 / 5, 0)) < 5)
                assertTrue(Color.alpha(day.getPixel(day.width * 5 / 6, day.height * 3 / 4)) > 240)
                assertEquals(0, Color.alpha(day.getPixel(day.width - 1, day.height - 1)))
                settings.setMode(ThemeMode.DARK)
                val night = image()
                assertFalse(choice.name, day.sameAs(night))
                settings.setPalette(ThemePalette.CRYSTAL)
                assertFalse(choice.name, night.sameAs(image()))
            }
        } finally {
            settings.setStyle(style)
            settings.setPalette(palette)
            settings.setMode(mode)
        }
    }

    @Test
    fun reapplyingCalendarClearsDisabledArtworkAndPreservesBothLevels() {
        val month = LocalDate.of(2026, 12, 1)
        val today = month.toEpochDay()
        fun calendar() = CalendarWidget.buildViews(app, 1, month, today, emptyMap())
        val parent = FrameLayout(app)
        WidgetLook.setOpacity(app, 20)
        val view = calendar().apply(app, parent)
        val artwork = view.findViewById<ImageView>(R.id.cal_artwork)
        assertEquals(ImageView.ScaleType.FIT_END, artwork.scaleType)
        assertEquals(View.VISIBLE, artwork.visibility)
        assertEquals(45 * 255 / 100, artwork.imageAlpha)
        assertFalse(artwork.isClickable)
        // На широком экране верхняя половина отведена под управление и первые недели.
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1020, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 1020, 400)
        assertEquals(200, artwork.top)
        assertEquals(400, artwork.bottom)

        WidgetLook.setCalendarArtworkTransparency(app, 80)
        WidgetLook.setCalendarArtworkEnabled(app, false)
        calendar().reapply(app, view)
        assertEquals(View.GONE, artwork.visibility)
        assertNull(artwork.drawable)
        WidgetLook.setCalendarArtworkEnabled(app, true)
        calendar().reapply(app, view)
        assertEquals(80, WidgetLook.calendarArtworkTransparency(app))
        assertEquals(View.VISIBLE, artwork.visibility)
        assertEquals(51, artwork.imageAlpha)
        WidgetLook.setCalendarArtworkTransparency(app, -1)
        calendar().reapply(app, view)
        assertEquals(255, artwork.imageAlpha)
        WidgetLook.setCalendarArtworkTransparency(app, 101)
        calendar().reapply(app, view)
        assertEquals(View.GONE, artwork.visibility)
        assertNull(artwork.drawable)
        assertEquals(51, view.findViewById<ImageView>(R.id.cal_bg).imageAlpha)
        val tasks = TodayWidget.buildViews(app, today, 0, emptyList(), 0, null).apply(app, parent)
        assertEquals(51, tasks.findViewById<ImageView>(R.id.widget_bg).imageAlpha)
    }
}
