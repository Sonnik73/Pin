package com.sonnik.pin.engine

/**
 * Английские тексты программы для Windows: главное окно и вкладки, сегодняшний день, календарь, планы, привычки, важные даты,
 * настройки, хранилище, обновления, напоминания, экран приветствия. Ключ — русская строка из кода, как она есть.
 */
internal object EnDesktop2 {
    val map: Map<String, String> = mapOf(
        "Язык" to "Language",

        // Сегодняшний день: заголовки разделов, прогресс, быстрое добавление (Today.kt).
        "В списке «{0}» на сегодня задач нет" to "No tasks for today in the “{0}” list",
        "На сегодня задач нет" to "No tasks for today",
        "Привычки · {0}/{1}" to "Habits · {0}/{1}",
        "Архив выполненных →" to "Done archive →",
        "Свободный день" to "A free day",
        "Сделано {0} из {1}" to "{0} of {1} done",
        "осталось {0}" to "{0} left",
        "перенесено {0}" to "{0} carried over",
        " — исполнится {0}" to " — turning {0}",
        "Быстро: «завтра в 18 позвонить» — Enter добавит" to "Quick: “tomorrow at 6 pm call” — Enter adds it",
        "завтра в 9 тренировка" to "tomorrow at 9 workout",
        "в пятницу отчёт #работа" to "on friday report #work",
        "! срочно позвонить" to "! call urgently",
        "Добавьте, что сделать" to "Add what to do",
        "завтра" to "tomorrow",
        "послезавтра" to "day after tomorrow",
        "через неделю" to "in a week",
        "← на день раньше" to "← one day earlier",
        "на день позже →" to "one day later →",
        "+ время" to "+ time",
        "−1 ч" to "−1 h",
        "+30 мин" to "+30 min",
        "без времени" to "no time",
        "+ важно" to "+ important",

        // Настройки: общая папка обновлений, список, праздники, журнал изменений (SettingsPane.kt).
        "Pin {0} для Windows" to "Pin {0} for Windows",
        "Укажите папку" to "Enter a folder",
        "Такой папки нет — проверьте путь, имя компьютера и доступ к папке" to "There is no such folder — check the path, the computer name and access to the folder",
        "Папка, которую видят все компьютеры с Pin. Кто скачает обновление первым, положит туда установщик, остальные возьмут его из сети, а не из интернета. Сетевую папку проще вписать руками: «\\\\Компьютер\\Папка»." to
            "A folder that every computer with Pin can see. Whoever downloads the update first puts the installer there, and the rest take it over the network rather than from the internet. A network folder is easier to type in by hand: “\\\\Computer\\Folder”.",
        "Путь к папке" to "Folder path",
        "Выбрать…" to "Choose…",
        "Проверяю папку…" to "Checking the folder…",
        "Удалить список?" to "Delete the list?",
        "Цвет" to "Color",
        "Удаление списка не трогает задачи — они просто останутся без списка." to "Deleting a list does not touch its tasks — they simply remain without a list.",
        "Праздники видны в календаре и на «Сегодня». Выключенный праздник прячется и на телефоне." to
            "Holidays are shown in the calendar and in Today. A holiday that is turned off is hidden on the phone too.",
        "Добавить праздники России ({0})" to "Add Russian holidays ({0})",
        "Добавить" to "Add",
        "Удалить праздник?" to "Delete the holiday?",
        "Да" to "Yes",
        "Журнал изменений не найден." to "Changelog not found.",

        // Важные даты: вкладка и окно правки (Moments.kt).
        "События и периоды — когда это было и сколько прошло" to "Events and periods — when it was and how much time has passed",
        "Найти: отпуск, награда…" to "Find: vacation, award…",
        "Отмечайте важное: «пришла награда», «начался отпуск на 17 дней», «переехали». Потом легко найти, когда это было, а под каждой датой видно, сколько прошло времени." to
            "Mark the important things: “got an award”, “a 17-day vacation started”, “we moved”. Later it is easy to find when it was, and under each date you can see how much time has passed.",
        "Ничего не нашлось." to "Nothing found.",
        "Новая важная дата" to "New important date",
        "Важная дата" to "Important date",
        "Напишите, что произошло" to "Write what happened",
        "Проверьте дату: например, 10.11.2026" to "Check the date: for example, 10.11.2026",
        "Дата окончания — в виде {0}" to "End date — in the form {0}",
        "Дата окончания раньше начала периода" to "The end date is earlier than the start of the period",
        "Укажите, сколько дней длится период или по какое число" to "Set how many days the period lasts or on which date it ends",
        "Удалить важную дату?" to "Delete the important date?",
        "Что произошло" to "What happened",
        "С какого дня" to "From which day",
        "Период" to "Period",
        "по настоящее время" to "to the present",
        "Когда закончится — снимите галочку и укажите дату окончания." to "When it ends, clear the checkbox and set the end date.",
        "Напоминать каждый…" to "Remind every…",
        "неделю" to "week",
        "месяц" to "month",
        "год" to "year",
        "{0}, утром — вместе со сводкой" to "{0}, in the morning — together with the digest",
        "Группа — например, «Отпуска»" to "Group — for example, “Vacations”",
        "Теги через запятую" to "Tags, comma-separated",
        "Заметка (markdown)" to "Note (markdown)",

        // Хранилище: беды с файлом и копией, их причины (Store.kt).
        "папка не отвечает" to "the folder is not responding",
        "Копия на этом компьютере не читается ({0}): задачи появятся из общего файла, и копия запишется заново." to
            "The copy on this computer cannot be read ({0}): tasks will appear from the shared file, and the copy will be written again.",
        "Не удалось создать файл: {0}." to "Could not create the file: {0}.",
        "Не получилось обработать файл ({0})." to "Could not process the file ({0}).",
        "Файл не найден: {0}. Если он на другом компьютере — проверьте, что тот включён и папка доступна; если на Google Диске — что Диск запущен." to
            "File not found: {0}. If it is on another computer, check that the computer is on and the folder is accessible; if it is on Google Drive, check that Drive is running.",
        "Не удаётся прочитать файл ({0}). Повторяю каждые 3 секунды." to "Cannot read the file ({0}). Retrying every 3 seconds.",
        "Pin — файл восстановлен" to "Pin — file restored",
        "Файл {0} был испорчен — восстановил его из копии на этом компьютере." to "The file {0} was corrupt — restored it from the copy on this computer.",
        "Файл {0} был испорчен — восстановил его из копии на этом компьютере и добавил {1} {2}, {3} удалось прочитать из самого файла." to
            "The file {0} was corrupt — restored it from the copy on this computer and added {1} {2}, {3} could be read from the file itself.",
        "Не удаётся сохранить в файл ({0}). Правки не потеряны — сохраню, как только файл освободится." to
            "Cannot save to the file ({0}). No changes are lost — they will be saved as soon as the file is released.",
        "Не удалось записать копию на этом компьютере ({0}). Не закрывайте Pin, пока правки не уедут в файл: пока они только в памяти." to
            "Could not write the copy on this computer ({0}). Do not close Pin until the changes reach the file: for now they are only in memory.",
        "Записи больше нет" to "The entry is gone",
        "Этой записи нет в файле — её удалили на другом устройстве. Изменения не сохранены." to
            "This entry is not in the file — it was deleted on another device. The changes have not been saved.",
        "файл сейчас сохраняет другой компьютер" to "another computer is saving the file right now",
        "нет папки {0}" to "there is no folder {0}",
        "после записи в файле не то, что записано" to "after writing, the file does not contain what was written",
        "файл слишком большой" to "the file is too large",

        // Вкладки, меню значка в трее, уведомления (Main.kt).
        "Календарь" to "Calendar",
        "Даты" to "Dates",
        "Матрица" to "Matrix",
        "Открыть Pin" to "Open Pin",
        "Выход" to "Quit",
        "окно программы" to "the program window",
        "Pin работает в трее" to "Pin is running in the tray",
        "Напоминания будут приходить. Выйти — правой кнопкой по значку Pin." to "Reminders will keep coming. To quit, right-click the Pin icon.",
        "фоновая работа" to "a background job",
        "Pin — что-то пошло не так" to "Pin — something went wrong",
        "Сбой в {0}: {1}. Если программа ведёт себя странно, перезапустите её." to "Failure in {0}: {1}. If the program behaves strangely, restart it.",
        "обновлении" to "the update",
        "Вышла Pin {0}" to "Pin {0} is available",
        "Обновление приготовится само — кнопка вверху окна." to "The update will get ready on its own — see the button at the top of the window.",
        "Скачать можно в программе: плашка вверху окна." to "You can download it in the program: see the bar at the top of the window.",
        "Pin — фокус" to "Pin — focus",

        // Окно списков задач (TaskLists.kt).
        "Задачи: {0}" to "Tasks: {0}",
        "Задачи: #{0}" to "Tasks: #{0}",
        "Матрица: {0}" to "Matrix: {0}",
        "Задачи: удалённый список" to "Tasks: deleted list",
        "Задачи: список «{0}»" to "Tasks: list “{0}”",
        "Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в его описании." to
            "No tasks.\nThe assignee is chosen in the task, and a checklist item is assigned with the “👤 assign” button in its description.",
        "Задач в списке «{0}» нет.\nСписок выбирают в задаче — «Список»." to "No tasks in list “{0}”.\nThe list is chosen in the task — “List”.",
        "← Карточка" to "← Person card",
        "День не поставлен — отметить нельзя. Откройте задачу и выберите день или правой кнопкой мыши: «На сегодня», «На завтра»." to
            "No day set — it can't be checked off. Open the task and pick a day, or right-click: “For today”, “For tomorrow”.",

        // Плашка обновления (UpdateBanner.kt).
        ". Скачайте установщик и запустите — он заменит эту версию, задачи останутся." to ". Download the installer and run it — it will replace this version; your tasks will remain.",
        "Ставлю Pin {0}: программа сейчас закроется и откроется уже новой." to "Installing Pin {0}: the program will close now and reopen in the new version.",
        "Не удалось запустить установку — Windows не дал выполнить сценарий. Закройте Pin и запустите установщик из папки {0}." to
            "Could not start the installation — Windows did not allow running the script. Close Pin and run the installer from the folder {0}.",
        "Обновление до Pin {0} готово" to "The update to Pin {0} is ready",
        " — установщик взял из общей папки" to " — the installer was taken from the shared folder",
        " Само не поставилось — обновите кнопкой «Обновить»." to " It did not install on its own — update with the “Update” button.",
        " Поставлю само, как только вы отойдёте: окно в трее и все правки записаны." to
            " It will be installed on its own as soon as you step away: the window is in the tray and all changes are saved.",
        " «Обновить» закроет программу и откроет её уже новой." to " “Update” will close the program and reopen it in the new version.",
        "Проверьте интернет (нужно {0})" to "Check your internet connection ({0} needed)",
        "Попробуйте ещё раз" to "Try again",
        " или скачайте вручную." to " or download it manually.",
        "Скачиваю Pin {0} — " to "Downloading Pin {0} — ",
        "Готовлю обновление до Pin {0}…" to "Preparing the update to Pin {0}…",
        "Папка с установщиком" to "Installer folder",
        "Обновить" to "Update",
        "Остановить" to "Stop",

        // Планы: вкладка и окно правки (Plans.kt).
        "Без точной даты: на месяц, год или когда-нибудь" to "Without an exact date: this month, this year or someday",
        "Планов пока нет. Запишите то, что хочется сделать, но без даты." to "No plans yet. Write down what you would like to do, but without a date.",
        "Удалить план?" to "Delete the plan?",
        "Напишите, что запланировано" to "Write what you plan to do",
        "Что запланировано" to "What is planned",
        "Описание (markdown)" to "Description (markdown)",
        "Сделать задачей" to "Turn into a task",
        "Проверьте дату и время" to "Check the date and time",
        "В задачи" to "Create task",

        // Привычки: вкладка, карточка и окно правки (Habits.kt).
        "Отмечайте дни — щелчок по кружку" to "Mark the days — click the circle",
        "Привычка" to "Habit",
        "Привычек пока нет. Например: «Зарядка», «Читать 20 страниц»." to "No habits yet. For example: “Exercise”, “Read 20 pages”.",
        "Новая привычка" to "New habit",
        "каждый день" to "every day",
        "лучшее {0}" to "best {0}",
        "{0}% за 30 дней" to "{0}% over 30 days",
        "Удалить привычку?" to "Delete the habit?",
        "Напишите привычку" to "Enter the habit",
        "Выберите хотя бы один день" to "Select at least one day",
        "Время — в виде 8:30" to "Time — in the form 8:30",
        "По каким дням" to "On which days",
        "Напомнить в" to "Remind at",
        "например, 8:30" to "e.g. 8:30",
        "напоминание придёт в это время; пусто — без напоминания" to "the reminder comes at this time; empty — no reminder",

        // Окно правки задачи (Editor.kt).
        "По будням" to "On weekdays",
        "Приложить файл" to "Attach file",
        "Напишите, что сделать" to "Write what to do",
        "Дата — в виде 4.11.2026" to "Date — in the form 4.11.2026",
        "Время — в виде 18:30" to "Time — in the form 18:30",
        "Задача удалена на другом устройстве — сохранить правку некуда. Набранное можно перенести в другую задачу." to
            "The task was deleted on another device — there is nowhere to save the change. What you have typed can be moved to another task.",
        "Задача изменилась на другом устройстве, пока окно открыто. Записать вместо неё то, что в окне?" to
            "The task changed on another device while this window was open. Overwrite it with what is in the window?",
        "Дни рождения, праздники и планы пока меняются только на телефоне." to "Birthdays, holidays and plans can so far only be changed on the phone.",
        "Изначально на {0}" to "Originally on {0}",
        "Не выполнено: закрыта, в списках задач не показывается" to "Not done: closed, not shown in task lists",

        // Сообщения обновления (Updater.kt).
        "Не удалось скачать установщик Pin {0}" to "Could not download the Pin {0} installer",
        "Установщик Pin {0} испортился после загрузки — скачаю заново" to "The Pin {0} installer got corrupted after downloading — it will be downloaded again",
        "Обновление не завершилось" to "Update did not complete",
        "Pin закрылась, не успев поставить версию {0}. Установщик скачан — обновите кнопкой «Обновить» вверху окна." to
            "Pin closed before it could install version {0}. The installer is downloaded — update with the “Update” button at the top of the window.",
        "Обновление отложено" to "Update postponed",
        "Pin не закрылась за полминуты, и установка отменена. Попробуйте ещё раз кнопкой «Обновить»." to
            "Pin did not close within half a minute, and the installation was cancelled. Try again with the “Update” button.",
        "Установщик не прошёл проверку" to "The installer failed verification",
        "Файл установщика версии {0} изменился после загрузки, и Pin его не ставила. Установщик скачается заново — обновите кнопкой «Обновить» вверху окна или скачайте со страницы выпуска." to
            "The installer file of version {0} changed after downloading, and Pin did not install it. The installer will be downloaded again — update with the “Update” button at the top of the window or download it from the release page.",
        "Не удалось поставить обновление" to "Could not install the update",
        "Установщик версии {0} вернул код {1}. Закройте Pin и запустите его вручную из папки {2} — или скачайте со страницы выпуска." to
            "The installer of version {0} returned code {1}. Close Pin and run it manually from the folder {2} — or download it from the release page.",
        "Обновление не состоялось" to "Update did not happen",
        "Установщик версии {0} отработал без ошибки, но стоит по-прежнему версия {1}. Обновите кнопкой «Обновить» или скачайте со страницы выпуска." to
            "The installer of version {0} finished without an error, but version {1} is still installed. Update with the “Update” button or download it from the release page.",
        "Pin обновлена" to "Pin updated",
        "Теперь версия {0}. Windows просит перезагрузить компьютер, чтобы довершить установку." to
            "The version is now {0}. Windows asks you to restart the computer to finish the installation.",
        "Теперь версия {0}." to "The version is now {0}.",

        // Главное окно: окно правки поверх, диалоги файлов (MainWindow.kt).
        "Обновляю Pin" to "Updating Pin",
        "Ставлю версию {0} — программа на полминуты закроется и откроется снова." to "Installing version {0} — the program will close for half a minute and open again.",
        "Загрузку остановили." to "The download was stopped.",
        "● нет связи\nс файлом" to "● no connection\nto the file",
        "● не\nсохранено" to "● not\nsaved",
        "Оставить окно" to "Keep the window",
        "Закрыть окно" to "Close the window",
        "Этой записи нет в файле — её удалили на другом устройстве или она из прежнего файла. Изменения не сохранены. Скопируйте нужный текст, прежде чем закрыть окно." to
            "This entry is not in the file — it was deleted on another device or belongs to the previous file. The changes have not been saved. Copy the text you need before closing the window.",
        "Выберите Pin.zip" to "Choose Pin.zip",
        "Где хранить задачи — новый Pin.zip" to "Where to store tasks — new Pin.zip",
        "Файл уже существует" to "The file already exists",
        "«{0}» уже есть — открываю его, ничего не стираю. Для нового файла выберите другое имя." to
            "“{0}” already exists — opening it, nothing is erased. For a new file, choose another name.",

        // Экран приветствия (Welcome.kt).
        "Pin на компьютере" to "Pin on your computer",
        "Задачи хранятся в одном файле Pin.zip. Его можно завести прямо здесь или взять тот, что уже ведёт телефон." to
            "Tasks are stored in a single file, Pin.zip. You can create it right here or use the one your phone already keeps.",
        "Начать с чистого листа" to "Start from scratch",
        "Программа создаст пустой Pin.zip — телефон не нужен. Если положить файл в папку Google Диска («Google Диск для компьютера», обычно диск G:), позже его можно подключить на телефоне: Настройки → «Google Диск — файлом» → «Подключить существующий файл» — задачи сольются." to
            "The program will create an empty Pin.zip — no phone needed. If you put the file in a Google Drive folder (“Google Drive for desktop”, usually drive G:), you can later connect it on the phone: Settings → “Google Drive — as a file” → “Connect an existing file” — the tasks will merge.",
        "Создать новый Pin.zip…" to "Create a new Pin.zip…",
        "Уже есть задачи на телефоне" to "Already have tasks on your phone",
        "На телефоне: Pin → Настройки → «Google Диск — файлом» → «Создать файл на Диске»." to "On the phone: Pin → Settings → “Google Drive — as a file” → “Create file on Drive”.",
        "На компьютере установите «Google Диск для компьютера» — диск появится в проводнике." to "On the computer, install “Google Drive for desktop” — the drive appears in File Explorer.",
        "Выберите этот Pin.zip в папке Диска. Программа запомнит файл." to "Select this Pin.zip in the Drive folder. The program will remember the file.",
        "Открыть Pin.zip…" to "Open Pin.zip…",

        // Импорт людей и «Поделиться людьми» (PeopleFiles.kt).
        "Выбрать всех" to "Select all",
        "Снять все" to "Deselect all",
        "Добавить {0}" to "Add {0}",
        "В файле: {0}. Свои данные не перезаписываются: у тех, кто уже есть, добавится только день рождения, если его не было." to
            "In the file: {0}. Your own data is not overwritten: for those who are already there, only the birthday is added, if it was missing.",
        "Строки без даты пропущены: {0}" to "Lines without a date are skipped: {0}",
        "Всех" to "Everyone",
        "Никого" to "No one",
        "Сохранить .zip ({0})" to "Save .zip ({0})",
        "Уйдут имя, категория, заметка и день рождения. Задачи и подарки не передаются." to "Name, category, note and birthday will be shared. Tasks and gifts are not transferred.",

        // Ссылки в описании (MarkdownView.kt).
        "Ссылка не открылась" to "The link did not open",
        "Ссылка на файл написана непонятно: {0}" to "The file link is written unclearly: {0}",
        "Файла нет на этом компьютере: {0}" to "The file is not on this computer: {0}",
        "Сетевые ссылки «file://» Pin не открывает — откройте папку в проводнике." to "Pin does not open network links “file://” — open the folder in File Explorer.",
        "Такую ссылку Pin не открывает: подходят сайты, почта, телефон и файлы на этом компьютере." to
            "Pin does not open this kind of link: websites, mail, phone and files on this computer will do.",
        "Windows не даёт открывать ссылки из программы." to "Windows does not allow opening links from the program.",
        "Набрать номер с компьютера не вышло — Windows не знает, какой программой звонить: {0}" to
            "Could not dial the number from the computer — Windows does not know which program to call with: {0}",
        "Windows не удалось открыть файл: {0}" to "Windows could not open the file: {0}",
        "Не удалось открыть ссылку — Windows не нашла подходящей программы. Скопируйте адрес в браузер: {0}" to
            "Could not open the link — Windows found no suitable program. Copy the address into your browser: {0}",

        // Напоминания: заголовки уведомлений (Services.kt).
        "Pin — пора" to "Pin — it's time",
        "Pin — привычка" to "Pin — habit",
        "Pin — скоро" to "Pin — coming up",

        // Календарь: панель дня (Calendar.kt).
        "+ Задача на сегодня" to "+ Task for today",
        "+ Задача на этот день" to "+ Task for this day",
        "Перетащите на сегодня или будущий день" to "Drag to today or a later date",
        "Ничего не запланировано" to "Nothing scheduled",

        // Окно напоминаний (Alerts.kt).
        "Pin — напоминание" to "Pin — reminder",
        "Ещё {0}" to "More ({0})",
        "Закрыть все" to "Close all",
        "Через {0} мин" to "In {0} min",
        "Отметить" to "Mark done",

        // Чтение Pin.zip: сообщения об ошибках, которые видны в плашке (PinData.kt).
        "файл пуст — в нём нет архива" to "the file is empty — there is no archive inside",
        "архив оборван" to "the archive is cut off",

        // Комментарии к задаче (1.20): окно «Печать листа задачи» и раздел на листе (Comments.kt, TaskPrinter.kt);
        // окно комментария и список — те же строки, что у телефона (EnPhone2).
        "Печать листа задачи" to "Print task sheet",
        "С комментариями ({0})" to "With comments ({0})",
        "Лист берут с собой и отмечают пункты ручкой. Записи по ходу дела попадут на бумагу, только если отметить их здесь." to
            "The sheet is taken along and its items are ticked by hand. Notes made along the way reach paper only if you tick them here.",
    )
}
