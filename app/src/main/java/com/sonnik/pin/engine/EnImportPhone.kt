package com.sonnik.pin.engine

/** Английские тексты импорта из Todoist, TickTick и календаря и экспорта календаря — экраны телефона. */
internal object EnImportPhone {
    val map: Map<String, String> = mapOf(
        // Раздел настроек.
        "Импорт и экспорт" to "Import and export",
        "Импорт из Todoist, TickTick или календаря…" to "Import from Todoist, TickTick or a calendar…",
        "выгрузка .csv из Todoist или TickTick, календарь .ics" to "a .csv export from Todoist or TickTick, an .ics calendar",
        "Экспорт в календарь (.ics)…" to "Export to a calendar (.ics)…",
        "задачи с днём, важные даты и дни рождения — для любого календаря" to "tasks with a date, important dates and birthdays — for any calendar app",

        // Окно импорта.
        "Импорт" to "Import",
        "Читается файл…" to "Reading the file…",
        "Импорт из Todoist" to "Import from Todoist",
        "Импорт из TickTick" to "Import from TickTick",
        "Импорт из календаря" to "Import from a calendar",
        "Будет добавлено: {0}" to "Will be added: {0}",
        "С выключенным переносом закрытых задач переносить нечего." to "With the transfer of closed tasks off, there is nothing to transfer.",
        "Добавлять нечего: всё из этого файла уже есть." to "Nothing to add: everything in this file is already here.",
        "Переносить выполненные и отменённые" to "Transfer completed and abandoned tasks",
        "закроются так же, как были закрыты там" to "they close the same way they were closed there",
        "Импортировать" to "Import",
        "Отмена" to "Cancel",
        "Импортировано. {0}" to "Imported. {0}",
        "Импорт не удался. Ничего не изменилось — попробуйте ещё раз." to "Import failed. Nothing was changed — try again.",

        // Сообщения об ошибках.
        "Pin не понял формат файла. Нужна выгрузка Todoist (.csv), TickTick (.csv) или календарь (.ics)." to
            "Pin could not recognize the file format. It needs a Todoist (.csv) or TickTick (.csv) export, or a calendar (.ics).",
        "Не удалось прочитать файл: {0}" to "Could not read the file: {0}",
        "нет доступа к файлу" to "no access to the file",
        "файл не найден" to "file not found",
        "файл не читается" to "the file cannot be read",
        "не удалось открыть файл" to "could not open the file",
        "Экспорт не удался: {0}" to "Export failed: {0}",
        "не удалось записать файл" to "could not write the file",
        "Календарь сохранён: событий: {0}" to "Calendar saved: events: {0}",
        "Файл слишком большой для этого телефона." to "The file is too large for this phone.",
    )
}
