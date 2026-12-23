package com.sonnik.pin.desktop

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout

/**
 * Панель задач связывает запущенное окно с тем же ярлыком даже после замены Pin.exe.
 * Если Shell API недоступен, Windows сама выберет идентификатор, как в прежних версиях.
 */
internal fun setWindowsAppId(): Boolean {
    if (!System.getProperty("os.name").startsWith("Windows")) return false
    return runCatching {
        System.loadLibrary("shell32")
        val setId = Linker.nativeLinker().downcallHandle(
            SymbolLookup.loaderLookup().find("SetCurrentProcessExplicitAppUserModelID").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )
        Arena.ofConfined().use { arena ->
            val id = arena.allocateArray(ValueLayout.JAVA_CHAR, *(WINDOWS_APP_ID + '\u0000').toCharArray())
            (setId.invoke(id) as Int) == 0
        }
    }.getOrDefault(false)
}
