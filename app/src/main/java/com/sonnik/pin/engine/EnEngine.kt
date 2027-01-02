package com.sonnik.pin.engine

/** Английские тексты ядра и данных: правила правок, повторы, напоминания, праздники, поиск, статистика, печать. */
internal object EnEngine {
    val map: Map<String, String> = mapOf(
        "Файл слишком большой" to "File is too large",
        "Файл «{0}» больше 32 МБ. Разделите его перед сохранением." to "“{0}” exceeds 32 MB. Split it before saving.",
        "Прочитана только часть архива. Проверьте исходный файл или выберите другую копию." to "Only part of the archive could be read. Check the original file or select another copy.",
        "Не удалось прочитать файл «{0}». Проверьте его размер и свободное место." to "Could not read “{0}”. Check its size and available storage.",
        "Вкладка с задачами на сегодня" to "Today’s task list tab",
        "Вкладка с календарём и делами по дням" to "Calendar and daily agenda tab",
        "Поиск по всем записям" to "Search across all entries",
        "Ссылка на архив под выполненными задачами" to "Archive shortcut below completed tasks",
        "Заметки к задачам, пунктам и повторам" to "Notes on tasks, checklist items and occurrences",
        "Файлы в редакторе и строках задач" to "Files in the editor and task rows",
        "Печать заметок, а на Windows также задач и поручений" to "Print notes, plus tasks and assignments on Windows",
        "Теги" to "Tags",
        "Теги в редакторе, строках задач и фильтрах" to "Tags in the editor, task rows and filters",
        "Праздники в календаре и на экране «Сегодня»" to "Holidays in the calendar and on Today",
        "Печать" to "Print",
        "Среднее время отметки: {0}" to "Average check-in time: {0}",
        "Масштаб печати, %" to "Print scale, %",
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
        "{0} КБ" to "{0} KB",

        // Выключатели в Настройках → «Функции»: название и пояснение (Features.kt).
        "Быстрое добавление" to "Quick add",
        "Строка «Быстро: …» вверху «Сегодня»" to "The “Quick: …” line at the top of Today",
        "Голосовой ввод" to "Voice input",
        "Микрофон в строке быстрого добавления" to "Microphone in the quick add line",
        "Карточка «Разобрать перенесённые» на «Сегодня»" to "The “Review overdue” card on Today",
        "Задачи на ближайшие дни внизу «Сегодня»" to "Tasks for the coming days at the bottom of Today",
        "Постоянное уведомление" to "Ongoing notification",
        "Узкая строка в шторке: сколько дел на сегодня и первые из них — чтобы не забывать. Без звука, обновляется само" to
            "A narrow line in the notification shade: how many things are due today and the first of them — so you don't forget. Silent, updates on its own",
        "Свайп вправо" to "Swipe right",
        "Провести задачу вправо — выполнено (или вернуть); отмечать можно и квадратиком" to
            "Swipe a task right to mark it done (or undo); the checkbox works too",
        "Свайп влево" to "Swipe left",
        "Провести задачу влево — перенести на завтра" to "Swipe a task left to move it to tomorrow",
        "Календарь без прокрутки" to "Calendar without scrolling",
        "Панель дня встаёт ровно под подсказками календаря, сам календарь не листается вверх-вниз; выключите — как раньше" to
            "The day panel sits right under the calendar hints, and the calendar itself doesn't scroll up and down; turn it off to get the old behavior",
        "На «Сегодня», в «Итогах» и календаре; напоминания привычек" to "On Today, in Statistics and in the calendar; habit reminders",
        "Списки-проекты: выбор в задаче, фильтры, цветные метки" to "Project lists: picking one in a task, filters, color labels",
        "Значок матрицы Эйзенхауэра на «Сегодня»" to "The Eisenhower matrix icon on Today",
        "Фокус-таймер" to "Focus timer",
        "Помодоро: кнопка в задаче, карточка в «Итогах»" to "Pomodoro: a button in the task, a card in Statistics",
        "Люди и подарки" to "People and gifts",
        "Вкладка «Люди»" to "The People tab",
        "Вкладка «Планы»" to "The Plans tab",
        "События и периоды со счётчиком «прошло…»: награда, отпуск, переезд. На телефоне — во вкладке «Планы»" to
            "Events and periods with an elapsed counter: an award, a vacation, a move. On the phone — in the Plans tab",
        "Вкладка со статистикой; если выключить, на её месте будет вкладка «Привычки»" to
            "The statistics tab; if turned off, the Habits tab takes its place",
        "Google Диск по сети" to "Google Drive over the network",
        "Папка .md-файлов на Диске через вход в аккаунт Google и интернет; выключите — она пропадёт из настроек и не будет синхронизироваться. «Google Диск — файлом» (Pin.zip) работает как прежде" to
            "A folder of .md files on Drive via signing in to a Google account and the internet; turn it off — it disappears from Settings and stops syncing. “Google Drive — as a file” (Pin.zip) works as before",

        // Фазы фокус-таймера (Focus.kt).
        "Перерыв" to "Break",
        "Длинный перерыв" to "Long break",

        // Цвета списков (Lists.kt).
        "красный" to "red",
        "оранжевый" to "orange",
        "янтарный" to "amber",
        "зелёный" to "green",
        "бирюзовый" to "teal",
        "синий" to "blue",
        "фиолетовый" to "violet",
        "серый" to "gray",

        // Поиск: состояния фильтра и типы записей (Search.kt); «по типам» в «Итогах» (Stats.kt).
        "Открытые" to "Open",
        "Просрочено" to "Overdue",
        "Не выполнено" to "Not done",
        "Повторы" to "Recurring",
        "Все задачи" to "All tasks",
        "Дни рождения" to "Birthdays",
        "Разовые" to "One-time",
        "Периодические" to "Recurring",

        // Месяц кратко на графике «Итогов» (Stats.kt) и месяц в именительном падеже — горизонт плана (Occasions.kt, PlanScope).
        "янв" to "Jan",
        "фев" to "Feb",
        "мар" to "Mar",
        "апр" to "Apr",
        "май" to "May",
        "июн" to "Jun",
        "июл" to "Jul",
        "авг" to "Aug",
        "сен" to "Sep",
        "окт" to "Oct",
        "ноя" to "Nov",
        "дек" to "Dec",
        "январь" to "January",
        "февраль" to "February",
        "март" to "March",
        "апрель" to "April",
        "июнь" to "June",
        "июль" to "July",
        "август" to "August",
        "сентябрь" to "September",
        "октябрь" to "October",
        "ноябрь" to "November",
        "декабрь" to "December",
        "когда-нибудь" to "someday",
        "{0} год" to "{0}",

        // Кто человек, статус подарка, что сделает импорт (Occasions.kt, VCard.kt). Русские названия — данные: по ним
        // Relation.known узнаёт категорию, записанную словом; на экране то же слово идёт через tr, поэтому ключ тот же.
        "жена" to "wife",
        "муж" to "husband",
        "родственник" to "relative",
        "друг" to "friend",
        "коллега" to "colleague",
        "знакомый" to "acquaintance",
        "идея" to "idea",
        "куплен" to "bought",
        "подарен" to "given",
        "новый" to "new",
        "добавится день рождения" to "birthday will be added",
        "уже есть" to "already exists",

        // Поводы: ближайший день рождения, строка ленты «Сегодня» (Occasions.event).
        "сегодня!" to "today!",
        "через {0} {1}" to "in {0} {1}",
        " · исполнится\u00A0{0}" to " · turning\u00A0{0}",
        "Через {0} {1}" to "In {0} {1}",
        "день рождения: {0}" to "birthday: {0}",
        "день рождения: {0}, {1} {2}" to "birthday: {0}, {1} {2}",
        " — купить подарок" to " — buy a gift",

        // Описание повтора (RepeatRule.describe).
        "каждые {0} {1}" to "every {0} {1}",
        "по будням" to "on weekdays",
        "по выходным" to "on weekends",
        "по {0}" to "on {0}",
        "в последний день месяца" to "on the last day of the month",
        "каждое {0}-е число" to "every month on day {0}",
        "ежегодно {0}" to "every year on {0}",

        // Напоминания: «напомнить за…», текст уведомления, утренняя сводка, постоянное уведомление (Reminders.kt).
        "в срок" to "on time",
        "за {0}" to "{0} before",
        "час" to "an hour",
        "{0} ч {1} мин" to "{0} h {1} min",
        "день" to "a day",
        "{0} дн" to "{0} d",
        "{0} ч" to "{0} h",
        "{0} мин" to "{0} min",
        "Пора: на {0}" to "Time: at {0}",
        "В {0} — через {1}" to "At {0} — in {1}",
        "Сегодня задач нет" to "No tasks for today",
        "Сегодня {0} {1}" to "Today {0} {1}",
        "перенесено: {0}" to "carried over: {0}",
        "…и ещё {0}" to "…and {0} more",
        "✓ Всё на сегодня сделано" to "✓ Everything for today is done",
        "Выполнено: {0}" to "Done: {0}",
        "Нажмите, чтобы открыть Pin" to "Tap to open Pin",
        "{0} на сегодня" to "{0} for today",

        // Прогресс дня (TodayBoard.kt) и «История повторов» (History.kt).
        "Всё сделано!" to "All done!",
        "выполнено {0} {1}" to "done {0} {1}",
        "пропущено {0}" to "missed {0}",
        "не получилось {0}" to "failed {0}",
        "пунктов {0} из {1}" to "items {0} of {1}",
        "не получилось" to "failed",
        "пропущено" to "missed",
        "{0} из {1} {2}" to "{0} of {1} {2}",

        // Когда задача выполнена и когда отмечен подпункт (RuText.done, RuText.doneTime).
        "выполнено {0} в {1}" to "done {0} at {1}",

        // «Поделиться»: заголовок из ссылки, имя файла людей (ShareText.kt, PeopleFile.kt); имя в упоминаниях (Markdown.kt).
        "Посмотреть: {0}" to "View: {0}",
        "Pin — люди" to "Pin — people",
        "Напишите имя" to "Enter a name",
        "Имя не может содержать знаки [ ] |" to "The name can't contain the characters [ ] |",

        // Лист печати (data/Printout.kt), список задач (data/EntryLists.kt), календарь телефона (data/PhoneCalendar.kt).
        "{0}, с {1}" to "{0}, from {1}",
        "Задача без названия" to "Untitled task",
        "распечатано {0}" to "printed {0}",
        "часть пунктов" to "some of the items",
        "открытых задач нет" to "no open tasks",
        "удалённый список" to "deleted list",
        "(без названия)" to "(no title)",

        // Лимиты вложений — их текст показывает экран (RecordEdits.kt, Repository.kt), и отчёт импорта (Repository.kt).
        "файл больше 10 МБ" to "file is larger than 10 MB",
        "вложения уже занимают {0} МБ, а всего в Pin.zip помещается 50 МБ" to "attachments already take up {0} MB, and Pin.zip holds 50 MB in total",
        "запись не найдена" to "entry not found",
        "Новых записей: {0}, обновлено: {1}, без изменений: {2}" to "New entries: {0}, updated: {1}, unchanged: {2}",
        ", событий журнала: {0}" to ", journal events: {0}",
        ". Пропущено файлов: {0} ({1})" to ". Files skipped: {0} ({1})",

        // Окно обновлений (data/UpdateChecker.kt). Тексты загрузки окно узнаёт по типу UpdateChecker.Explained.
        "Нет связи — проверьте интернет и попробуйте ещё раз" to "No connection — check your internet connection and try again",
        "GitHub ответил неожиданно — попробуйте позже" to "GitHub gave an unexpected answer — try again later",
        "Не получилось проверить обновления" to "Couldn't check for updates",
        "у выпуска нет файла для телефона" to "the release has no file for the phone",
        "файл обновления не найден на GitHub" to "update file not found on GitHub",
        "GitHub ответил кодом {0}" to "GitHub responded with code {0}",
        "выпуски не найдены — репозиторий закрыт или выпусков нет" to "no releases found — the repository is private or has no releases",
        "GitHub временно ограничил запросы, попробуйте позже" to "GitHub is temporarily limiting requests, try again later",
        "ответ GitHub {0}" to "GitHub response {0}",
    )
}
