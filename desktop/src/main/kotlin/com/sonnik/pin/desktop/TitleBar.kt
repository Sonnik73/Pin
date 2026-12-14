package com.sonnik.pin.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.awt.ComposeDialog
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.window.WindowScope
import java.awt.Window
import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodType
import jdk.incubator.foreign.CLinker
import jdk.incubator.foreign.FunctionDescriptor
import jdk.incubator.foreign.MemoryAccess
import jdk.incubator.foreign.MemoryAddress
import jdk.incubator.foreign.MemorySegment
import jdk.incubator.foreign.ResourceScope
import jdk.incubator.foreign.SymbolLookup

/**
 * Системная планка окна — та, где крестик, квадратик и дефис, — того же режима, что и тема Pin: в тёмной теме она тёмная.
 * Ставится в содержимом каждого окна с рамкой и следует смене темы, пока окно открыто. Саму планку проверяет только проба
 * в настоящем окне (без экрана рамки нет); решения — что, когда и сколько раз ставить — проверяет [TitleBarTest].
 */
@Composable
internal fun WindowScope.DarkTitleBar() {
    val bar = remember(window) { TitleBar({ window.frameHandle() }, { window.isShowing }) }
    val dark = isDark()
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
 * (модуль jdk.incubator.foreign, JDK 17; ключи запуска и модуль в образе установщика — `desktop/build.gradle.kts`).
 * Планка становится тёмной по атрибуту DWM, но рамку показанного окна он само не перерисовывает — её обновляет пара
 * сообщений «неактивно → активно» (WM_NCACTIVATE). Атрибут, поставленный до показа окна, светлой вспышки не даёт.
 * Где вызвать нечем — не Windows, образ без модуля, запуск без ключа — планка остаётся системной.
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

    override fun setDark(handle: Long, dark: Boolean, shown: Boolean) {
        calls?.setDark(handle, dark, shown)
    }

    private class Calls {
        private val linker = CLinker.getInstance()
        private val lookup = SymbolLookup.loaderLookup()
        private val scope = ResourceScope.newImplicitScope()
        private val flag = MemorySegment.allocateNative(4, scope)
        private val argument = Array(2) { MemoryAddress.ofLong(it.toLong()) } // [0] — ноль (ложь), [1] — единица (истина)
        private val setAttribute: MethodHandle = linker.downcallHandle(
            lookup.lookup("DwmSetWindowAttribute").orElseThrow(),
            MethodType.methodType(
                Int::class.javaPrimitiveType, MemoryAddress::class.java, Int::class.javaPrimitiveType, MemoryAddress::class.java, Int::class.javaPrimitiveType,
            ),
            FunctionDescriptor.of(CLinker.C_INT, CLinker.C_POINTER, CLinker.C_INT, CLinker.C_POINTER, CLinker.C_INT),
        )
        private val sendMessage: MethodHandle = linker.downcallHandle(
            lookup.lookup("SendMessageW").orElseThrow(),
            MethodType.methodType(MemoryAddress::class.java, MemoryAddress::class.java, Int::class.javaPrimitiveType, MemoryAddress::class.java, MemoryAddress::class.java),
            FunctionDescriptor.of(CLinker.C_POINTER, CLinker.C_POINTER, CLinker.C_INT, CLinker.C_POINTER, CLinker.C_POINTER),
        )

        fun setDark(handle: Long, dark: Boolean, shown: Boolean) {
            val window = MemoryAddress.ofLong(handle)
            MemoryAccess.setIntAtOffset(flag, 0, if (dark) 1 else 0)
            val result = setAttribute.invoke(window, DARK_MODE, flag.address(), 4) as Int
            if (result != 0) setAttribute.invoke(window, DARK_MODE_OLD, flag.address(), 4)
            if (shown) {
                sendMessage.invoke(window, WM_NCACTIVATE, argument[0], argument[0])
                sendMessage.invoke(window, WM_NCACTIVATE, argument[1], argument[0])
            }
        }
    }
}
