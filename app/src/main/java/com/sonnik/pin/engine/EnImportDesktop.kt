package com.sonnik.pin.engine

/** Английские тексты импорта из Todoist, TickTick и календаря и экспорта календаря — окна программы для Windows. */
internal object EnImportDesktop {
    // Строки, общие с телефоном (карточка «Импорт и экспорт», окно импорта, сообщения), лежат в EnImportPhone — ключи те же.
    val map: Map<String, String> = mapOf(
        // Заголовки системных окон выбора и сохранения файла.
        "Выберите файл для импорта" to "Choose a file to import",
        "Куда сохранить календарь (.ics)" to "Where to save the calendar (.ics)",
        // Файл у предела не влез в память компьютера.
        "Не хватило памяти на такой большой файл." to "Not enough memory for a file this large.",
    )
}
