package com.sonnik.pin.engine

/** Английские тексты ядра о времени и словах: даты и числа (RuText), быстрое добавление, важные даты, события дня. */
internal object EnText {
    val map: Map<String, String> = mapOf(
        // Язык в настройках (Lang.title).
        "Как в системе" to "System",
        "Русский" to "Russian",

        // Месяцы в родительном падеже, дни недели, относительные дни (RuText.kt).
        "января" to "January",
        "февраля" to "February",
        "марта" to "March",
        "апреля" to "April",
        "мая" to "May",
        "июня" to "June",
        "июля" to "July",
        "августа" to "August",
        "сентября" to "September",
        "октября" to "October",
        "ноября" to "November",
        "декабря" to "December",
        "Понедельник" to "Monday",
        "Вторник" to "Tuesday",
        "Среда" to "Wednesday",
        "Четверг" to "Thursday",
        "Пятница" to "Friday",
        "Суббота" to "Saturday",
        "Воскресенье" to "Sunday",
        // Те же переводы, что в частях телефона и Windows (RepeatDialog, списки): «пн» … «вс».
        "пн" to "Mon",
        "вт" to "Tue",
        "ср" to "Wed",
        "чт" to "Thu",
        "пт" to "Fri",
        "сб" to "Sat",
        "вс" to "Sun",
        "сегодня" to "today",
        "завтра" to "tomorrow",
        "послезавтра" to "day after tomorrow",
        "вчера" to "yesterday",
        "перенесено {0} {1}" to "carried over {0} {1}",

        // Счётчик важной даты и периода (Moments.counter, Moments.describe).
        "Сегодня" to "Today",
        "Завтра" to "Tomorrow",
        "Послезавтра" to "Day after tomorrow",
        "Через {0}" to "In {0}",
        "Прошло {0}" to "Elapsed: {0}",
        "Прошло {0} ({1})" to "Elapsed: {0} ({1})",
        "без даты окончания" to "no end date",
        "идёт: {0}" to "Running: {0}",
        "по настоящее время" to "to the present",
        "с {0} по настоящее время" to "from {0} to the present",
        "продлится {0}" to "will last {0}",
        "день {0}" to "day {0}",
        "день {0} из {1}" to "day {0} of {1}",
        "последний день" to "last day",
        "осталось {0}" to "{0} left",
        "закончился вчера" to "ended yesterday",
        "закончился {0} назад" to "ended {0} ago",

        // Итог по группе, плитки, крупная цифра на карточке (Moments.Summary, Moments.tiles, Moments.big).
        "{0} — всего {1}" to "{0} — {1} in total",
        "в {0} году — {1}" to "{1} in {0}",
        "в {0} году" to "in {0}",
        "{0} в периодах" to "{0} in periods",
        "{0} назад" to "{0} ago",
        "через {0}" to "in {0}",
        "{0} до начала" to "{0} until the start",
        "{0} до события" to "{0} until the event",
        "идёт · с сегодняшнего дня" to "Running · since today",
        "идёт · {0}" to "Running · {0}",
        "день из {0}" to "day of {0}",

        // Напоминание «каждый год / месяц / неделю» (Moments.describeRemind).
        "Пн" to "Mon",
        "Вт" to "Tue",
        "Ср" to "Wed",
        "Чт" to "Thu",
        "Пт" to "Fri",
        "Сб" to "Sat",
        "Вс" to "Sun",
        "понедельникам" to "Mondays",
        "вторникам" to "Tuesdays",
        "средам" to "Wednesdays",
        "четвергам" to "Thursdays",
        "пятницам" to "Fridays",
        "субботам" to "Saturdays",
        "воскресеньям" to "Sundays",
        "Каждый год — {0}" to "Every year — {0}",
        "Каждый месяц — {0}-го числа" to "Every month — on day {0}",
        " (в коротких месяцах — в последний день)" to " (the last day in short months)",
        "Каждую неделю — по {0}" to "Every week — on {0}",
        "важная дата" to "important date",
        "{0} с этого дня" to "{0} since this day",

        // События календаря телефона (PhoneEvents.describe) и лента «Сегодня» (DayEvent).
        "весь день" to "all day",
        "с {0}" to "from {0}",
        "до {0}" to "until {0}",

        // Быстрое добавление (QuickAdd.describe) и вложения (Attachments.safeName).
        "важная" to "important",
        "список «{0}»" to "list “{0}”",
        "файл" to "file",
    )
}
