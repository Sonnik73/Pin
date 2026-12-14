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
    )
}
