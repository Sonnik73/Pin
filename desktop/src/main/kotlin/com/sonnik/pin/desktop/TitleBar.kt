package com.sonnik.pin.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowScope
import java.awt.Window
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Системная планка окна — та, где крестик, квадратик и дефис, — того же режима, что и тема Pin: в тёмной теме она тёмная.
 * Ставится в содержимом каждого окна с рамкой и следует смене темы, пока окно открыто. Саму планку проверяет только проба
 * в настоящем окне (без экрана рамки нет); решения — что, когда и сколько раз ставить — проверяет [TitleBarTest].
 */
@Composable
internal fun WindowScope.DarkTitleBar() {
    val bar = remember(window) { TitleBar({ window.frameHandle() }, { window.isShowing }) }
    val dark = Appearance.palette.usesDarkColors(isDark())
    SideEffect { bar.set(dark) }
}

/** Дескриптор окна с рамкой; 0, если рамки нет (окно без украшений) или дескриптор недоступен. */
private fun Window.frameHandle(): Long = runCatching {
    when (this) {
        is ComposeWindow -> if (isUndecorated) 0L else windowHandle
        is ComposeDialog -> if (isUndecorated) 0L else windowHandle
        else -> 0L
    }
}.getOrDefault(0L)

/** Рамка, которую рисует система. [shown] — окно уже на экране: старую рамку придётся перерисовать. */
internal interface WindowFrame {
    fun setDark(handle: Long, dark: Boolean, shown: Boolean)
}

/**
 * Планка одного окна: помнит, что уже стоит, и не дёргает систему заново при каждой сборке содержимого.
 * Дескриптор и видимость спрашивает каждый раз: содержимое собирается, когда окно уже создано, но ещё не показано.
 */
internal class TitleBar(private val handle: () -> Long, private val shown: () -> Boolean, private val frame: WindowFrame = NativeFrame) {
    /** Что уже стоит у этого окна — null, пока ничего. */
    private var applied: Boolean? = null

    fun set(dark: Boolean) {
        val current = handle()
        if (current == 0L || applied == dark) return
        applied = dark
        frame.setDark(current, dark, shown())
    }
}

/**
 * Системная рамка Windows — без библиотек: несколько функций dwmapi и user32 вызваны через механизм самой JDK
 * (`java.lang.foreign`, JDK 21; ключи запуска — `desktop/build.gradle.kts`).
 * Планка становится тёмной по атрибуту DWM, но рамку показанного окна он само не перерисовывает — её обновляет пара
 * сообщений «неактивно → активно» (WM_NCACTIVATE). Атрибут, поставленный до показа окна, светлой вспышки не даёт.
 * Где вызвать нечем — не Windows, не та JDK, запуск без ключа — планка остаётся системной.
 */
internal object NativeFrame : WindowFrame {
    private const val DARK_MODE = 20 // DWMWA_USE_IMMERSIVE_DARK_MODE — Windows 10 2004 и Windows 11
    private const val DARK_MODE_OLD = 19 // то же в Windows 10 1809–1903: там у атрибута другой номер
    private const val WM_NCACTIVATE = 0x0086

    private val calls = runCatching {
        System.loadLibrary("dwmapi")
        System.loadLibrary("user32")
        Calls()
    }.getOrNull()

    /** Подготовились ли вызовы системы: Windows, библиотеки на месте, JDK разрешает вызывать в систему (ключи запуска). */
    internal val available: Boolean get() = calls != null

    override fun setDark(handle: Long, dark: Boolean, shown: Boolean) {
        calls?.setDark(handle, dark, shown)
    }

    private class Calls {
        private val linker = Linker.nativeLinker()
        private val lookup = SymbolLookup.loaderLookup()
        // Память под два числа живёт столько же, сколько программа: они нужны всё время, пока открыты окна.
        private val arena = Arena.ofShared()
        private val flag = arena.allocate(ValueLayout.JAVA_INT, 1)
        private val argument = Array(2) { arena.allocate(ValueLayout.JAVA_LONG, it.toLong()) } // [0] — ноль (ложь), [1] — единица (истина)
        private val setAttribute: MethodHandle = linker.downcallHandle(
            lookup.find("DwmSetWindowAttribute").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
        )
        private val sendMessage: MethodHandle = linker.downcallHandle(
            lookup.find("SendMessageW").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )

        fun setDark(handle: Long, dark: Boolean, shown: Boolean) {
            val window = MemorySegment.ofAddress(handle)
            flag.set(ValueLayout.JAVA_INT, 0, if (dark) 1 else 0)
            val result = setAttribute.invoke(window, DARK_MODE, flag, 4) as Int
            if (result != 0) setAttribute.invoke(window, DARK_MODE_OLD, flag, 4)
            if (shown) {
                sendMessage.invoke(window, WM_NCACTIVATE, argument[0], argument[0])
                sendMessage.invoke(window, WM_NCACTIVATE, argument[1], argument[0])
            }
        }
    }
}
