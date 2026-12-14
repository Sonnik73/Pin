package com.sonnik.pin.engine

/** Английские тексты импорта из других планировщиков (Todoist, TickTick, календарь) и экспорта в календарь. */
internal object EnImport {
    val map: Map<String, String> = mapOf(
        // Итог импорта и отчёт о прочитанном.
        "Задач: {0}" to "Tasks: {0}",
        "Важных дат: {0}" to "Important dates: {0}",
        "Списков: {0}" to "Lists: {0}",
        "Пропущено: {0}" to "Skipped: {0}",
        "Перенесено не всё: {0}" to "Not everything was transferred: {0}",
        "Уже было: {0}" to "Already there: {0}",
        "Закрытые не перенесены: {0}" to "Closed tasks not transferred: {0}",
        "без названия: {0}" to "without a title: {0}",
        "непонятная дата: {0}" to "unclear date: {0}",
        "не поддерживается: {0}" to "unsupported: {0}",
        "за пределом лимита: {0}" to "beyond the limit: {0}",
        "другое: {0}" to "other: {0}",
        "дата не понятна — задача без даты: {0}" to "date not understood, task without a date: {0}",
        "не перенесено (повтор, исключения дат): {0}" to "not transferred (repeat, date exceptions): {0}",
        "слишком длинное поле обрезано: {0}" to "too long a field was cut: {0}",
        // Что не так с файлом целиком.
        "Файл больше {0} МБ — прочитано начало" to "The file is larger than {0} MB, only the beginning was read",
        "В файле больше {0} строк — прочитано начало" to "The file has more than {0} lines, only the beginning was read",
        "В файле не закрыта кавычка — последняя строка не прочитана" to "An unclosed quote in the file, the last line was not read",
        "Это не файл Todoist: нет столбцов TYPE и CONTENT" to "This is not a Todoist file: no TYPE and CONTENT columns",
        "Это не файл TickTick: нет строки с названиями столбцов" to "This is not a TickTick file: no row with column names",
        "Это не календарный файл: нет строки BEGIN:VCALENDAR" to "This is not a calendar file: no BEGIN:VCALENDAR line",
        // Строки, которыми неперенесённое сохраняется в описании задачи.
        "Дата: {0}" to "Date: {0}",
        "Повтор: {0}" to "Repeat: {0}",
        "Дедлайн: {0}" to "Deadline: {0}",
        "По оценке: {0} мин" to "Estimated: {0} min",
        "Место: {0}" to "Location: {0}",
        "По: {0}" to "Until: {0}",
        "Время: {0}" to "Time: {0}",
    )
}
