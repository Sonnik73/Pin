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
            PLANS -> tr("Планы")
            MOMENTS -> tr("Важные даты")
            STATS -> tr("Итоги")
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
            PLANS -> tr("Вкладка «Планы»")
            MOMENTS -> tr("События и периоды со счётчиком «прошло…»: награда, отпуск, переезд. На телефоне — во вкладке «Планы»")
            STATS -> tr("Вкладка со статистикой; если выключить, на её месте будет вкладка «Привычки»")
            DRIVE_NETWORK -> tr("Папка .md-файлов на Диске через вход в аккаунт Google и интернет; выключите — она пропадёт из настроек и не будет синхронизироваться. «Google Диск — файлом» (Pin.zip) работает как прежде")
        }

    companion object {
        /** Выключенные хранятся строкой имён через запятую; неизвестные имена пропускаются. */
        fun parseDisabled(value: String?): Set<Feature> =
            value.orEmpty().split(',').mapNotNull { n -> entries.firstOrNull { it.name == n.trim() } }.toSet()

        fun formatDisabled(disabled: Set<Feature>): String = disabled.sortedBy { it.ordinal }.joinToString(",") { it.name }
    }
}
