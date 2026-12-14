package com.sonnik.pin.engine

/** Английские тексты программы для Windows: главное окно, сегодняшний день, редактор, списки записей. */
internal object EnDesktop1 {
    val map: Map<String, String> = mapOf(
        "Закрыть Pin?" to "Close Pin?",
        "При выходе пропадёт:" to "You will lose on exit:",
        "Остаться" to "Stay",
        "Выйти" to "Quit",
        "несохранённые правки — копию на этом компьютере записать не удалось" to "unsaved changes — the copy on this computer could not be written",
        "набранное в окне правки" to "text typed in the edit window",
        "набранное в окнах правки ({0})" to "text typed in edit windows ({0})",
        "набранная строка быстрого добавления" to "text typed in the quick-add line",
        "работающий фокус-таймер — сигнал об окончании отрезка не прозвучит" to "a running focus timer — the end-of-session chime will not sound",
        "Читаю копию на этом компьютере…" to "Reading the copy on this computer…",
        "Правка не сохранена: {0}" to "Change not saved: {0}",
        "копия на этом компьютере ещё читается" to "the copy on this computer is still being read",
        "файл не читается" to "the file cannot be read",
        "нет связи с файлом" to "no connection to the file",
        "файл ещё читается" to "the file is still being read",
        "Выключено в Диспетчере задач → Автозагрузка. Включите переключатель — Pin пропишет запуск заново и снимет пометку. Или включите Pin в самом Диспетчере задач (Ctrl+Shift+Esc → Автозагрузка)." to
            "Turned off in Task Manager → Startup apps. Turn the switch on — Pin will register the launch again and clear the mark. Or enable Pin in Task Manager itself (Ctrl+Shift+Esc → Startup apps).",
    )
}
