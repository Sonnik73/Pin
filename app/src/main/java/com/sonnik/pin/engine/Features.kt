package com.sonnik.pin.engine

/**
 * Части приложения, которые можно выключить в Настройках → «Функции».
 * Выключение только прячет интерфейс: данные остаются, включили обратно — всё на месте.
 */
enum class Feature {
    QUICK_ADD,
    VOICE,
    REVIEW,
    UPCOMING,
    PINNED_NOTICE,
    SWIPE_DONE,
    SWIPE_TOMORROW,
    CALENDAR_FIT,
    HABITS,
    LISTS,
    MATRIX,
    FOCUS,
    PEOPLE,
    PLANS,
    MOMENTS,
    STATS,
    DRIVE_NETWORK,
    TODAY,
    CALENDAR,
    SEARCH,
    ARCHIVE,
    COMMENTS,
    ATTACHMENTS,
    TAGS,
    HOLIDAYS,
    PRINT,
    NOTES,
    ;

    /** Название в Настройках — на языке интерфейса; геттер, потому что язык меняется при работающем приложении. */
    val title: String
        get() = when (this) {
            QUICK_ADD -> tr("Быстрое добавление")
            VOICE -> tr("Голосовой ввод")
            REVIEW -> tr("Разбор перенесённых")
            UPCOMING -> tr("Скоро")
            PINNED_NOTICE -> tr("Постоянное уведомление")
            SWIPE_DONE -> tr("Свайп вправо")
            SWIPE_TOMORROW -> tr("Свайп влево")
            CALENDAR_FIT -> tr("Календарь без прокрутки")
            HABITS -> tr("Привычки")
            LISTS -> tr("Списки")
            MATRIX -> tr("Матрица")
            FOCUS -> tr("Фокус-таймер")
            PEOPLE -> tr("Люди и подарки")
            NOTES -> tr("Заметки")
            PLANS -> tr("Планы")
            MOMENTS -> tr("Важные даты")
            STATS -> tr("Итоги")
            TODAY -> tr("Сегодня")
            CALENDAR -> tr("Календарь")
            SEARCH -> tr("Поиск")
            ARCHIVE -> tr("Архив выполненных")
            COMMENTS -> tr("Комментарии")
            ATTACHMENTS -> tr("Вложения")
            TAGS -> tr("Теги")
            HOLIDAYS -> tr("Праздники")
            PRINT -> tr("Печать")
            DRIVE_NETWORK -> tr("Google Диск по сети")
        }

    /** Пояснение под названием. */
    val description: String
        get() = when (this) {
            QUICK_ADD -> tr("Строка «Быстро: …» вверху «Сегодня»")
            VOICE -> tr("Микрофон в строке быстрого добавления")
            REVIEW -> tr("Карточка «Разобрать перенесённые» на «Сегодня»")
            UPCOMING -> tr("Задачи на ближайшие дни внизу «Сегодня»")
            PINNED_NOTICE -> tr("Узкая строка в шторке: сколько дел на сегодня и первые из них — чтобы не забывать. Без звука, обновляется само")
            SWIPE_DONE -> tr("Провести задачу вправо — выполнено (или вернуть); отмечать можно и квадратиком")
            SWIPE_TOMORROW -> tr("Провести задачу влево — перенести на завтра")
            CALENDAR_FIT -> tr("Панель дня встаёт ровно под подсказками календаря, сам календарь не листается вверх-вниз; выключите — как раньше")
            HABITS -> tr("На «Сегодня», в «Итогах» и календаре; напоминания привычек")
            LISTS -> tr("Списки-проекты: выбор в задаче, фильтры, цветные метки")
            MATRIX -> tr("Значок матрицы Эйзенхауэра на «Сегодня»")
            FOCUS -> tr("Помодоро: кнопка в задаче, карточка в «Итогах»")
            PEOPLE -> tr("Вкладка «Люди»")
            NOTES -> tr("Заметки, дневник и граф связей")
            PLANS -> tr("Вкладка «Планы»")
            MOMENTS -> tr("События и периоды со счётчиком «прошло…»: награда, отпуск, переезд. На телефоне — во вкладке «Планы»")
            STATS -> tr("Вкладка со статистикой; если выключить, на её месте будет вкладка «Привычки»")
            TODAY -> tr("Вкладка с задачами на сегодня")
            CALENDAR -> tr("Вкладка с календарём и делами по дням")
            SEARCH -> tr("Поиск по всем записям")
            ARCHIVE -> tr("Ссылка на архив под выполненными задачами")
            COMMENTS -> tr("Заметки к задачам, пунктам и повторам")
            ATTACHMENTS -> tr("Файлы в редакторе и строках задач")
            TAGS -> tr("Теги в редакторе, строках задач и фильтрах")
            HOLIDAYS -> tr("Праздники в календаре и на экране «Сегодня»")
            PRINT -> tr("Печать заметок, а на Windows также задач и поручений")
            DRIVE_NETWORK -> tr("Папка .md-файлов на Диске через вход в аккаунт Google и интернет; выключите — она пропадёт из настроек и не будет синхронизироваться. «Google Диск — файлом» (Pin.zip) работает как прежде")
        }

    companion object {
        fun visible(type: EntryType, disabled: Set<Feature>): Boolean = when (type) {
            EntryType.HABIT -> HABITS !in disabled
            EntryType.HOLIDAY -> HOLIDAYS !in disabled
            EntryType.BIRTHDAY, EntryType.GIFT -> PEOPLE !in disabled
            EntryType.MOMENT -> MOMENTS !in disabled
            EntryType.NOTE -> NOTES !in disabled
            EntryType.PLAN -> PLANS !in disabled
            else -> true
        }

        /** Выключенные хранятся строкой имён через запятую; неизвестные имена пропускаются. */
        fun parseDisabled(value: String?): Set<Feature> =
            value.orEmpty().split(',').mapNotNull { n -> entries.firstOrNull { it.name == n.trim() } }.toSet()

        fun formatDisabled(disabled: Set<Feature>): String = disabled.sortedBy { it.ordinal }.joinToString(",") { it.name }
    }
}
