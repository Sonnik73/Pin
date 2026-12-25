package com.sonnik.pin.engine

/** Английские тексты телефона: люди, привычки, важные даты, фокус, уведомления, виджеты, синхронизация и остальное. */
internal object EnPhone2 {
    val map: Map<String, String> = mapOf(
        "Файл создан. Pin будет сохранять в него изменения." to "File created. Pin will save changes to it.",
        "Одновременная запись" to "Simultaneous edits",
        "Перед правкой на другом устройстве дождитесь синхронизации. Облачный сервис может заменить файл во время записи." to "Wait for sync to finish before editing on another device. The cloud service may replace the file while Pin is writing to it.",
        "Сохранить предыдущую версию Pin.zip" to "Save the previous version of Pin.zip",
        "На телефоне хранится одна копия перед заменой. При отключении файла она удаляется." to "Pin keeps one previous copy on this phone. Disconnecting the file deletes this copy.",
        "Удалить предыдущую версию" to "Delete the previous version",
        "Копия сохранена" to "Copy saved",
        "Не удалось сохранить копию" to "Could not save the copy",
        "Сам файл сохранится" to "The file will be kept",
        "Выберите папку в системном окне сохранения." to "Choose a folder in the system file picker.",
        "Создать Pin.zip" to "Create Pin.zip",
        "Общий файл Pin.zip" to "Shared Pin.zip file",
        "Карточки и порядок разделов" to "Cards and section order",
        "Компактные карточки" to "Compact cards",
        "Анимации Pin" to "Pin animations",
        "Выключены" to "Off",
        "Минимальные" to "Minimal",
        "Полные" to "Full",
        "Без эффектов Pin" to "No Pin effects",
        "Только отклик на действия" to "Only feedback on actions",
        "Отклик, пульсация, живой фон и персонажи" to "Feedback, pulses, animated backgrounds and characters",
        "Перетаскивание задач" to "Drag to reorder tasks",
        "Прятать кнопку при прокрутке" to "Hide the add button while scrolling",
        "Фоновый рисунок" to "Background image",
        "Интенсивность фона" to "Background intensity",
        "Глубина теней" to "Shadow depth",
        "Порядок на сегодня" to "Today section order",
        "Порядок вкладок" to "Tab order",
        "Сбросить порядок" to "Reset order",
        "События" to "Events",
        "Ближайшее напоминание" to "Next reminder",
        "Значок и цвет" to "Icon and color",
        "Авто" to "Auto",
        "Пауза" to "Pause",
        "Возврат {0}" to "Resumes {0}",
        "Без паузы" to "No pause",
        "На вечер" to "Evening",
        "На выходные" to "Next Saturday",
        "Дублировать" to "Duplicate",
        "Перенесено" to "Rescheduled",
        "С понедельника: {0} · за те же дни прошлой недели: {1}" to "Since Monday: {0} · Same days last week: {1}",
        "Больше всего выполнено: {0} · {1}" to "Most completed: {0} · {1}",
        "Привычки · последние 7 дней" to "Habits · Last 7 days",
        "Не указано" to "Unspecified",
        "Не хватило времени" to "Ran out of time",
        "Самочувствие" to "Health",
        "Смена планов" to "Change of plans",
        "Жду ответа" to "Waiting for a reply",
        "Другое" to "Other",
        "Причины невыполнения" to "Reasons for unfinished tasks",
        "Причины сохраняются на этом устройстве" to "Reasons are saved on this device",
        "Нажмите на столбец, чтобы увидеть задачи" to "Select a bar to see tasks",
        "Нет записей" to "No records",
        "Язык" to "Language",

        // Частые слова, которых нет в других частях словаря.
        "Календарь" to "Calendar",
        "Даты" to "Dates",
        "Ещё" to "More",
        "Добавить" to "Add",
        "Убрать" to "Remove",
        "Заметка" to "Note",
        "Никто" to "Nobody",
        "Отменить" to "Undo",
        "Вернуть" to "Reopen",
        "Статус" to "Status",
        "файл" to "file",

        // Оформление: режимы и палитры (Palettes.kt — общие с Windows), раздел оформления (AppearanceSection.kt).
        "Как в системе" to "System",
        "Светлая" to "Light",
        "Тёмная" to "Dark",
        "Булавка" to "Pin",
        "Сталь" to "Steel",
        "Лес" to "Forest",
        "Закат" to "Sunset",
        "Аметист" to "Amethyst",
        "Графит" to "Graphite",
        "Кузница" to "Forge",
        "Гарнизон" to "Garnizon",
        "Киберпанк" to "Cyberpunk",
        "Кристалл" to "Crystal",
        "Кибербез" to "CyberSec",
        "Фантом" to "Phantom",
        "Форсаж" to "Overdrive",
        "Обои" to "Wallpaper",
        "Стиль" to "Style",
        "Интерфейс" to "Interface",
        "Темы" to "Themes",
        "Цветовые схемы" to "Color schemes",
        "Цветовая схема" to "Color scheme",
        "Режим отображения" to "Display mode",
        "Масштаб интерфейса" to "Interface scale",
        "Эмаль" to "Enamel",
        "Север" to "North",
        "Блокнот" to "Notebook",
        "Хакер" to "Hacker",
        "из {0}" to "of {0}",
        "Мягкий объём" to "Soft depth",
        "Классический" to "Classic",
        "Цветовая тема" to "Color theme",
        "Чёрный фон" to "Black background",
        "В тёмной теме — для AMOLED-экранов, бережёт батарею" to "In the dark theme — for AMOLED screens, saves battery",

        // Функции (FeaturesUi.kt).
        "Выключенное просто прячется: задачи, привычки, люди и планы остаются в памяти и в файлах. Включите — всё вернётся." to
            "A feature that is off is only hidden: tasks, habits, people and plans stay in the memory and in the files. Turn it back on and everything returns.",

        // Поля ввода (Inputs.kt): подпись формата остаётся числовой, переводится только надпись.
        "ДД.ММ.ГГГГ" to "DD.MM.YYYY",
        "ДД.ММ" to "DD.MM",
        "Теги через запятую" to "Tags, comma-separated",
        "дом, работа" to "home, work",

        // Сегодняшний день: шапка прогресса, свайпы, плашки отмены (TodayParts.kt, UndoBars.kt).
        "Свободный вечер — заслужили 📌" to "A free evening — you've earned it 📌",
        "↺ Вернуть" to "↺ Reopen",
        "✓ Готово" to "✓ Done",
        "Завтра →" to "Tomorrow →",
        "Выполнено: {0}" to "Done: {0}",
        "Не выполнено: {0}" to "Not done: {0}",

        // История повторов (HistoryBlock.kt — общий с Windows).
        "История повторов · {0}" to "Occurrence history · {0}",
        "Ещё {0}" to "More ({0})",
        "Свернуть" to "Collapse",

        // Карточки важных дат (MomentCards.kt — общий с Windows).
        "С напоминанием" to "Has a reminder",
        "сейчас" to "now",

        // Журнал изменений (ChangelogScreen.kt).
        "История версий недоступна: журнал выпусков не прочитался." to "Version history is unavailable: the release log could not be read.",
        "Версия {0}" to "Version {0}",
        "  · установлена" to "  · installed",
        "Что нового в версии {0}" to "What's new in version {0}",
        "Вся история" to "Full history",

        // Матрица (MatrixScreen.kt).
        "Матрица" to "Matrix",
        "Срочно — на сегодня, завтра и перенесённое. Важно — ★ (высокий приоритет)." to "Urgent — due today, tomorrow or overdue. Important — ★ (high priority).",
        "Ещё {0} →" to "{0} more →",
        "Открыть списком" to "Open as list",
        "Сделать не важной" to "Mark as not important",
        "Сделать важной" to "Mark as important",

        // Вложения (AttachmentsUi.kt).
        "Убрать «{0}»" to "Remove “{0}”",
        "Фото, PDF, документы до 10 МБ. Уезжают на другой телефон вместе с задачей (через Pin.zip)." to
            "Photos, PDFs, documents up to 10 MB. They travel to the other phone together with the task (inside Pin.zip).",
        "Убрать вложение?" to "Remove the attachment?",
        "Файл «{0}» удалится с этого телефона. Отменить будет нельзя." to "The file “{0}” will be deleted from this phone. This cannot be undone.",

        // Фокус-таймер: экран (FocusScreen.kt).
        "Без задачи" to "No task",
        "Остановить (минуты засчитаются)" to "Stop (minutes will be counted)",
        "25 минут работы, 5 минут перерыв, каждый четвёртый перерыв — 15 минут. Отсчёт виден в уведомлении, даже если закрыть Pin." to
            "25 minutes of work, a 5-minute break, every fourth break is 15 minutes. The countdown is visible in the notification, even if Pin is closed.",

        // Фокус-таймер: уведомления и каналы (focus/FocusController.kt).
        "Фокус · {0} мин" to "Focus · {0} min",
        "Перерыв · {0} мин" to "Break · {0} min",
        "Длинный перерыв · {0} мин" to "Long break · {0} min",
        "Помодоро" to "Pomodoro",
        "Стоп" to "Stop",
        "Перерыв окончен" to "Break over",
        "Ещё один отрезок фокуса?" to "Another focus session?",
        "Ещё 25 минут" to "25 more minutes",
        "Фокус-таймер" to "Focus timer",
        "Обратный отсчёт помодоро." to "Pomodoro countdown.",
        "Конец фокуса и перерыва" to "End of focus and break",
        "Сигнал, когда отрезок закончился." to "Signal when a session is over.",
        "Отрезок фокуса закончен" to "Focus session over",
        "Время перерыва" to "Time for a break",

        // Уведомления: каналы, напоминания, сводка (notify/Notifier.kt).
        "Что запланировано на день." to "What is planned for the day.",
        "Задачи со временем." to "Tasks with a time.",
        "Постоянное уведомление" to "Ongoing notification",
        "Сколько дел на сегодня — коротко, всё время в шторке." to "How many things are on for today — briefly, always in the shade.",
        "Напоминание" to "Reminder",
        "В {0} — через {1} мин" to "At {0} — in {1} min",
        "+15 мин" to "+15 min",
        "+1 ч" to "+1 h",
        "Привычка на сегодня — не прервите серию" to "Today's habit — don't break the streak",
        "Отмечено" to "Done",
        "Разобрать перенесённые" to "Review overdue",

        // Виджеты (widget/CalendarWidget.kt, widget/TodayWidget.kt).
        "На сегодня всё 📌" to "All done for today 📌",
        "и ещё {0}" to "and {0} more",

        // Быстрое добавление (QuickAdd.kt).
        "Добавьте, что сделать" to "Add what to do",
        "+ время" to "+ time",
        "+ важно" to "+ important",
        "Сказать голосом" to "Voice input",
        "📌 Задача из «Поделиться»" to "📌 Task from “Share”",
        "📌 Новая задача" to "📌 New task",
        "Добавлено в Pin" to "Added to Pin",
        "В описание: {0}" to "In the description: {0}",
        // Примеры синтаксиса: те же переводы, что в Windows (Today.kt), — разбор понимает эти английские формы.
        "Быстро: «завтра в 18 позвонить»" to "Quick: “tomorrow at 6 pm call”",
        "Осталась {0} {1}" to "{0} {1} left",
        "Осталось {0} {1}" to "{0} {1} left",
        "Завтра в 18 позвонить маме" to "Call Mom tomorrow at 6 pm",
        "завтра в 9 тренировка" to "tomorrow at 9 workout",
        "в пятницу отчёт #работа" to "on friday report #work",
        "! срочно позвонить" to "! call urgently",

        // Быстрая правка (QuickEdit.kt).
        "🕑 Без времени" to "🕑 No time",
        "❗ Важная" to "❗ Important",
        "Важная" to "Important",
        "Развернуть ↗" to "Expand ↗",

        // Разбор перенесённых (ReviewScreen.kt).
        "Разбор перенесённых" to "Review overdue",
        "{0} из {1}" to "{0} of {1}",
        "Разобрано: {0}" to "Reviewed: {0}",
        "Перенесённых задач нет." to "No overdue tasks.",
        "Готово! Хвосты разобраны." to "Done! All loose ends reviewed.",
        "К задачам" to "To tasks",
        "В планы" to "To plans",
        "Перенести" to "Move",
        "Подпункты: {0} из {1}" to "Checklist items: {0} of {1}",
        "Сделаю сегодня" to "I'll do it today",
        "На дату…" to "On a date…",
        "Уже сделано" to "Already done",
        "Не сейчас →" to "Not now →",

        // Люди: вкладка, карточка, подарки (PeopleScreen.kt).
        "сегодня!" to "today!",
        "завтра" to "tomorrow",
        "через {0} {1}" to "in {0} {1}",
        "исполнится {0}" to "turning {0}",
        "Не похоже на дату" to "Doesn't look like a date",
        "Год рождения в будущем" to "The birth year is in the future",
        "Год — от {0} до {1}" to "The year is from {0} to {1}",
        "Люди и подарки" to "People and gifts",
        "Поделиться людьми…" to "Share people…",
        "Добавить из файла (.zip, .vcf, .txt)…" to "Add from a file (.zip, .vcf, .txt)…",
        "Добавьте жену, друзей и родных — Pin напомнит о днях рождения и подскажет купить подарок заранее." to
            "Add your wife, friends and family — Pin will remind you of birthdays and suggest buying a gift in advance.",
        "Имя, кто это, заметка, подарок" to "Name, relation, note, gift",
        "🎁 идей: {0}, куплено: {1}" to "🎁 ideas: {0}, bought: {1}",
        "+ Своя…" to "+ Custom…",
        "Своя категория" to "Custom category",
        "крёстный, тренер, сосед" to "godfather, coach, neighbor",
        " · год можно не указывать" to " · the year is optional",
        "ДД.ММ.ГГГГ — год, чтобы видеть возраст" to "DD.MM.YYYY — the year is for seeing the age",
        "Через запятую; в сам день появится задача «Поздравить»" to "Separated by commas; on the day itself a “Congratulate” task appears",
        "Идей пока нет." to "No ideas yet.",
        "Удалить «{0}»?" to "Delete “{0}”?",
        "Вместе с днём рождения и подарками. Задачи останутся — только без этого человека." to
            "Together with the birthday and gifts. The tasks will remain — just without this person.",
        "Уже есть человек с таким именем" to "A person with this name already exists",
        "«{0}» теперь у двоих. Упоминание «[[{1}]]» в описаниях задач перестанет обозначать человека — поручения по имени не найдут ни одного из них." to
            "“{0}” now belongs to two people. The mention “[[{1}]]” in task descriptions will no longer identify a person — assignments by name will not find either of them.",
        "Всё равно сохранить" to "Save anyway",
        "Удалить подарок «{0}»?" to "Delete the gift “{0}”?",

        // Поделиться людьми и импорт людей (PeopleShare.kt).
        "Снять все" to "Deselect all",
        "Выбрать всех" to "Select all",
        "без дня рождения" to "no birthday",
        "Отметьте, кого отправить. Уйдут имя, кто это, заметка и день рождения — подарки остаются у вас. Уйдёт файл .zip — его можно переслать в Telegram; на другом телефоне откройте его в Pin." to
            "Check whom to send. The name, relation, note and birthday will go — gifts stay with you. A .zip file will be sent — you can forward it via Telegram; on the other phone, open it in Pin.",
        "Люди из файла" to "People from the file",
        "Отметьте, кого добавить. Тех, кто уже есть, Pin не трогает — только допишет день рождения, если его не было. Напоминания — за 7 дней и за день." to
            "Check whom to add. Pin leaves those who are already there untouched — it only adds the birthday if it was missing. Reminders — 7 days before and 1 day before.",

        // Задачи человека (PersonTasksScreen.kt).
        "ЗАДАЧИ" to "TASKS",
        "Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в её описании." to
            "No tasks.\nThe assignee is chosen in the task, and a checklist item is assigned with the “👤 assign” button in its description.",

        // Привычки (HabitsUi.kt).
        "Привычка" to "Habit",
        "Новая привычка" to "New habit",
        "неделя {0}/{1}" to "week {0}/{1}",
        "сегодня не по плану" to "not scheduled today",
        "{0}% за 30 дней" to "{0}% over 30 days",
        "Зарядка, 2 литра воды, читать 20 минут" to "Exercise, 2 liters of water, read for 20 minutes",
        "По каким дням" to "On which days",
        "Расписание привычки — «{0}», его задали вне телефона. Здесь можно выбрать только «каждый день» или дни недели; пока дни не выбраны, остаётся прежнее расписание." to
            "The habit's schedule is “{0}”; it was set outside the phone. Only “Every day” or days of the week can be chosen here; until days are chosen, the previous schedule stays.",
        "🔔 в {0}" to "🔔 at {0}",
        "🔔 Выбрать время" to "🔔 Pick a time",
        "Без напоминания" to "No reminder",
        "Придёт в выбранные дни, если привычка ещё не отмечена. В уведомлении — кнопка «Отмечено»." to
            "Arrives on the chosen days if the habit is not checked off yet. The notification has a “Done” button.",
        "Лучшая" to "Best",
        "30 дней" to "30 days",
        "Когда напомнить" to "When to remind",
        "Удалить привычку?" to "Delete the habit?",
        "Отметки останутся в журнале, но привычка пропадёт из списков." to "The check-offs will remain in the log, but the habit will disappear from the lists.",
        "Ежедневные действия с сериями: зарядка, вода, чтение. Отмечаются кружком здесь и на «Сегодня»; можно поставить напоминание." to
            "Daily actions with streaks: exercise, water, reading. Checked off with a circle here and in Today; you can set a reminder.",

        // Важные даты (MomentsScreen.kt).
        "Отмечайте здесь важное: «пришла награда», «начался отпуск на 17 дней», «переехали». Потом легко найти, когда это было, а под каждой датой видно, сколько прошло времени." to
            "Note down what matters here: “got an award”, “a 17-day vacation started”, “we moved”. Later it is easy to find when it happened, and under each date you can see how much time has passed.",
        "Найти: отпуск, награда…" to "Find: vacation, award…",
        "Ничего не нашлось." to "Nothing found.",
        "Новая важная дата" to "New important date",
        "Важная дата" to "Important date",
        "Что произошло" to "What happened",
        // «С» уже занят (From) — тот же предлог периода; перед ним и перед «(сегодня)» пробел ставит код.
        "(сегодня)" to "(today)",
        "Период — несколько дней" to "Period — several days",
        "По настоящее время" to "Still going",
        "Когда закончится — снимите галочку и укажите дату окончания." to "When it ends, clear the checkbox and set the end date.",
        "Сколько дней" to "How many days",
        "Например, 17 — или выберите дату окончания ниже" to "For example, 17 — or pick the end date below",
        "По {0}" to "Until {0}",
        "По какое число…" to "Until what date…",
        "Группа — например, «Отпуска»" to "Group — for example, “Vacations”",
        "По какое число" to "Until what date",
        "Напоминать каждый…" to "Remind every…",
        "неделю" to "week",
        "месяц" to "month",
        "год" to "year",
        "{0}, утром — вместе со сводкой" to "{0}, in the morning — together with the digest",

        // Модель окна: обновления, импорт людей, вложения, экспорт и импорт (PinViewModel.kt).
        "файл не скачался целиком" to "the file did not download completely",
        "нет связи с интернетом" to "no internet connection",
        "GitHub не отвечает" to "GitHub is not responding",
        "связь прервалась" to "the connection was interrupted",
        "не получилось сохранить файл" to "the file could not be saved",
        "файл не найден" to "file not found",
        "не удалось открыть файл" to "the file could not be opened",
        "файл больше 64 МБ — это не список людей" to "the file is larger than 64 MB — this is not a list of people",
        "Не удалось открыть файл" to "Could not open the file",
        "архив оборван — файл передан не целиком, данные из него не читаются" to
            "the archive is cut off — the file was not transferred completely, its data cannot be read",
        "Обновление не скачалось ({0}). Проверьте интернет и запустите загрузку заново — «Проверить сейчас» в настройках." to
            "The update did not download ({0}). Check the internet and start the download again — “Check now” in the settings.",
        "Не удалось прочитать файл: {0}." to "Could not read the file: {0}.",
        "В файле не нашлось людей. Подойдёт .zip или .vcf из «Поделиться людьми», .vcf из «Контактов» или .txt, где на каждой строке имя и дата: «Аня 10.11.1997»." to
            "No people were found in the file. Use a .zip or .vcf from “Share people”, a .vcf from Contacts, or a .txt with a name and a date on each line: “Ann 10.11.1997”.",
        " Строки без даты пропущены: {0}{1}" to " Lines without a date skipped: {0}{1}",
        "Никого нового — все уже есть." to "Nothing new — everyone is already there.",
        "Добавлено: {0}." to "Added: {0}.",
        "Дни рождения из Pin" to "Birthdays from Pin",
        "Не удалось приложить файл: {0}" to "Could not attach the file: {0}",
        "Файла «{0}» пока нет на этом телефоне — он придёт со следующей синхронизацией." to
            "The file “{0}” is not on this phone yet — it will arrive with the next sync.",
        "Нет приложения, чтобы открыть «{0}»." to "There is no app to open “{0}”.",
        "Сохранено файлов: {0}." to "Files saved: {0}.",
        "Экспорт не удался: {0}" to "Export failed: {0}",
        "не удалось записать файл" to "the file could not be written",
        "в архиве нет .md-файлов" to "there are no .md files in the archive",
        " Пропущено файлов: {0}." to " Files skipped: {0}.",
        "Импорт не удался: {0}" to "Import failed: {0}",
        "не удалось прочитать файл" to "the file could not be read",
        "Google Диск подключён. Первая синхронизация уже идёт — папка «Pin» появится на Диске." to
            "Google Drive is connected. The first sync is already running — the “Pin” folder will appear on Drive.",
        "Синхронизация запущена." to "Sync has started.",

        // Синхронизация с Google Диском и общим файлом (sync/).
        "Google не ответил — проверьте связь и попробуйте ещё раз" to "Google did not respond — check your connection and try again",
        "Google не нашёл OAuth-клиент Android для Pin. Проверьте в Google Cloud: тип клиента Android, пакет com.sonnik.pin, SHA-1 3A:ED:4A:D2:91:BF:82:D9:E1:12:0A:9E:2F:B3:E3:C5:56:60:2E:96 и что он в том же проекте, где включён Drive API. Новый клиент начинает работать через 5–30 минут." to
            "Google did not find an Android OAuth client for Pin. Check in Google Cloud: client type Android, package com.sonnik.pin, SHA-1 3A:ED:4A:D2:91:BF:82:D9:E1:12:0A:9E:2F:B3:E3:C5:56:60:2E:96 and that it is in the same project where the Drive API is enabled. A new client starts working after 5–30 minutes.",
        "Google не узнал приложение: проверьте OAuth-клиент Android в Google Cloud (пакет com.sonnik.pin и SHA-1)" to
            "Google did not recognize the app: check the Android OAuth client in Google Cloud (package com.sonnik.pin and SHA-1)",
        "Нет связи с Google — проверьте интернет или попробуйте через VPN" to "No connection to Google — check the internet or try a VPN",
        "Вход отменён" to "Sign-in canceled",
        "Нет доступа к Диску — войдите заново" to "No access to Drive — sign in again",
        "Google Диск ответил {0}: {1}" to "Google Drive responded with {0}: {1}",
        "Нужно войти в Google заново" to "You need to sign in to Google again",
        "Получено файлов: {0}, отправлено: {1}" to "Files received: {0}, sent: {1}",
        ", конфликтов: {0} (копии — в папке Pin/conflicts)" to ", conflicts: {0} (copies are in the Pin/conflicts folder)",
        "Нет связи с Google Диском: {0}" to "No connection to Google Drive: {0}",
        "файл после записи не совпадает с записанным" to "the file does not match what was written",
        "недостижимо" to "internal error",
        "Файл недоступен для чтения" to "The file is not available for reading",
        "Файл недоступен для записи" to "The file is not available for writing",
        "Нет доступа к файлу — выберите его заново" to "No access to the file — choose it again",
        "Файл не найден — возможно, его удалили или нет связи" to "The file is not found — it may have been deleted or there is no connection",
        "Не получилось прочитать или записать файл — проверьте связь и попробуйте ещё раз" to
            "Couldn't read or write the file — check your connection and try again",

        // Предпросмотр описания, имена копий конфликтов, сообщения хранилища ключей (попадают в окно пароля).
        "Не удалось открыть ссылку" to "Couldn't open the link",
        "Пусто" to "Empty",
        "Кому" to "Assign",
        "список" to "list",
        "(конфликт {0})" to "(conflict {0})",
        "хранилище ключей недоступно" to "the key store is unavailable",
        "не удалось закрыть секрет" to "couldn't encrypt the secret",

        // Комментарии к задаче (1.20): строка задачи, диалог комментария, редактор.
        "Комментарии" to "Comments",
        "Комментарий к задаче" to "Comment on the task",
        "Комментарий к пункту" to "Comment on the item",
        "к пункту «{0}»" to "on “{0}”",
        "💬 Добавить комментарий" to "💬 Add comment",
        "Напишите комментарий" to "Write a comment",
        "Удалить комментарий" to "Delete comment",
        "Удалить комментарий?" to "Delete comment?",
        "Комментарий удаляется. Отмены нет." to "The comment is deleted for good.",
        "Да, удалить" to "Yes, delete",
        "Нет" to "No",
        // Комментарий прошедшего повтора — из «Истории повторов» (HistoryBlock.kt, общий с Windows).
        "Комментарий к повтору" to "Comment on the occurrence",
        "Комментарий к повтору за {0}" to "Comment on the occurrence of {0}",
        "История повторов" to "Occurrence history",
        "Комментарий можно добавить после сохранения задачи." to "Comments can be added once the task is saved.",
    )
}
