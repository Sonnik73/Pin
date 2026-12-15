package com.sonnik.pin.engine

/** Английские тексты ядра и данных: правила правок, повторы, напоминания, праздники, поиск, статистика, печать. */
internal object EnEngine {
    val map: Map<String, String> = mapOf(
        "Сохранена копия испорченного файла" to "A copy of the damaged file has been saved",
        "Файл оборван: прочитано не всё" to "The file is cut off: not everything could be read",
        "Не прочиталось с записи «{0}»" to "Could not read from the entry “{0}” onwards",
        "Поделиться" to "Share",
        "Удалить копию" to "Delete the copy",
        "Копия испорченного файла" to "Copy of the damaged file",
        "Конфликтов при последней синхронизации: {0}. Копии — в папке Pin/conflicts на Диске." to "Conflicts in the last sync: {0}. The copies are in the Pin/conflicts folder on Drive.",
        " Файл оборван: прочитано не всё." to " The file is cut off: not everything could be read.",
        " Файл оборван: после записи «{0}» не читается." to " The file is cut off: nothing after the entry “{0}” could be read.",
        " Не прочитано ещё записей: {0}." to " Entries not read: {0}.",

        // Вид праздника и квадранты матрицы (Holidays.kt, Matrix.kt).
        "выходной" to "day off",
        "памятная дата" to "memorable date",
        "военный праздник" to "military holiday",
        "Сделать сейчас" to "Do now",
        "Запланировать" to "Schedule",
        "Сделать быстро" to "Do quickly",
        "Отложить или убрать" to "Postpone or drop",
        "срочно и важно" to "urgent and important",
        "важно, не срочно" to "important, not urgent",
        "срочно, не важно" to "urgent, not important",
        "не срочно и не важно" to "not urgent and not important",

        // Размер файла обновления (Updates.kt).
        "МБ" to "MB",
        "КБ" to "KB",
    )
}
