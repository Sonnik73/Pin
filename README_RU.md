<div align="center">

<img src="docs/readme/icon.png" width="74" alt="">

<h1>Pin</h1>
<p><strong>Планировщик на каждый день для Android и Windows</strong></p>
<p>Ведите задачи и привычки офлайн. Храните записи в Markdown и открывайте один файл на телефоне и компьютере.</p>

<p>
  <a href="https://github.com/Sonnik73/Pin/releases/latest"><strong>Скачать</strong></a> ·
  <a href="https://sonnik73.github.io/Pin/ru/">Сайт и демо</a> ·
  <a href="docs/screenshots/README.md">Галерея</a> ·
  <a href="changelog/changelog_ru.md">Что нового</a> ·
  <a href="README.md">English</a>
</p>
<p>
  <strong>Telegram</strong> ·
  <a href="https://t.me/PinPlannerApp">Новости и советы Pin</a> ·
  <a href="https://t.me/PinPlannerChat">Обсуждение и поддержка</a>
</p>

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/readme/cover-ru-dark.png">
  <img src="docs/readme/cover-ru-light.png" alt="Экран «Сегодня» в Pin на Windows и Android" width="100%">
</picture>

<p>
  <a href="https://github.com/Sonnik73/Pin/releases/latest"><img alt="Версия" src="https://img.shields.io/github/v/release/Sonnik73/Pin?label=Pin&amp;color=c8423a"></a>
  <a href="https://github.com/Sonnik73/Pin/actions/workflows/build.yml"><img alt="Статус сборки" src="https://github.com/Sonnik73/Pin/actions/workflows/build.yml/badge.svg?branch=dev"></a>
  <a href="LICENSE"><img alt="GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-515862"></a>
</p>
<p>
  <a href="https://visitorbadge.io/status?path=Sonnik73/Pin"><img alt="Просмотры" src="https://api.visitorbadge.io/api/visitors?user=Sonnik73&amp;repo=Pin&amp;labelColor=%23555555&amp;countColor=%23007ec6&amp;label=%D0%9F%D1%80%D0%BE%D1%81%D0%BC%D0%BE%D1%82%D1%80%D1%8B&amp;style=flat"></a>
  <a href="https://github.com/Sonnik73/Pin/releases"><img alt="Скачивания" src="https://img.shields.io/github/downloads/Sonnik73/Pin/total?label=%D0%A1%D0%BA%D0%B0%D1%87%D0%B8%D0%B2%D0%B0%D0%BD%D0%B8%D1%8F&amp;color=2e7d5b"></a>
</p>
</div>

## Начать работу

Выберите файл на [странице последнего выпуска](https://github.com/Sonnik73/Pin/releases/latest).

- **Android 8 и новее** · Откройте `Pin-X.Y.apk` на телефоне. Обновление ставится поверх предыдущей версии.
- **Windows 10 и 11, x64** · Запустите `Pin-X.Y.msi`. Java входит в комплект, права администратора не нужны.

Для неподписанного установщика Windows может показать предупреждение SmartScreen. Перед запуском [проверьте источник и контрольную сумму](docs/CODE_SIGNING.md).

[Установка и удаление](docs/DOWNLOAD.md) · [Code signing policy](docs/CODE_SIGNING.md) · [Конфиденциальность](docs/PRIVACY.md)

## От записи до выполнения

Введите `завтра в 18 позвонить маме` или `в пятницу отчёт #работа`. Pin распознает дату, время и тег.
В календаре видно, чем занят день. Матрица помогает выбрать срочные и важные дела, а таймер запускается прямо из задачи.

<p align="center">
  <a href="docs/screenshots/3_calendar.png"><img src="docs/screenshots/3_calendar.png" width="31%" alt="Календарь"></a>
  <a href="docs/screenshots/29_matrix.png"><img src="docs/screenshots/29_matrix.png" width="31%" alt="Матрица приоритетов"></a>
  <a href="docs/screenshots/25_focus.png"><img src="docs/screenshots/25_focus.png" width="31%" alt="Таймер фокуса"></a>
</p>

Выберите **«Мягкий объём»** или **«Классический»** в разделе **Настройки → Оформление → Стиль**. Оба варианта работают со светлыми и тёмными палитрами. Для AMOLED можно включить чёрный фон.

[**Открыть галерею**](docs/screenshots/README.md) · [Android · Светлая](docs/screenshots/soft_PIN_LIGHT.png) · [Android · Тёмная](docs/screenshots/soft_PIN_DARK.png) · [Windows · Светлая](docs/screenshots/desktop_calendar_1120_820.png) · [Windows · Тёмная](docs/screenshots/desktop_calendar_dark.png)

## Возможности

<details>
<summary><strong>Задачи</strong></summary>

- Разовые и периодические: каждый день, каждые N дней, по дням недели, ежемесячно или ежегодно.
- Невыполненное переезжает на следующий день само. Самые «зависшие» всплывают наверх, а «Разбор перенесённых»
  помогает перенести, убрать в планы или удалить.
- Описание в Markdown с пунктами `- [ ]` — отмечаются прямо в предпросмотре.
- Задачу или пункт списка можно поручить человеку — а задачу и нескольким людям сразу: в задаче видно, кто
  ответственный, а строка «Задачи» в карточке человека открывает всё, что на нём, списком как «Сегодня».
- Быстрое добавление одной строкой: `завтра в 18 позвонить маме`, `в пятницу отчёт #работа`, `через 2 недели`,
  `!` — важная. Те же слова понимаются и по-английски: `tomorrow at 5pm call mom`, `next monday report #work`,
  `in 2 weeks`.
- Теги, цветные списки (проекты), три уровня важности, напоминания, утренняя сводка и виджеты.
- «Не получилось выполнить» — попытка была, сделать не вышло: задача закрывается, не переезжает, и её можно
  вернуть в работу.

</details>

<details>
<summary><strong>Привычки, фокус и планы</strong></summary>

- Привычки с сериями и тепловой картой месяца.
- Фокус-таймер (помодоро) — запускается из задачи.
- Матрица Эйзенхауэра.
- Календарь; люди с днями рождения и идеями подарков; праздники; долгосрочные планы; важные даты со счётчиком
  «прошло…».
- Итоги: выполнено против запланированного по дням, неделям и месяцам, доля вовремя, серии дней без долгов.

</details>

<details>
<summary><strong>Android и Windows</strong></summary>

- Pin для Windows — те же разделы, что на телефоне; живёт в трее и напоминает уведомлениями Windows.
- Интерфейс — на русском или английском; выбор в настройках («Оформление» → «Язык»), после установки — как в системе.
- Обновляется сама: скачает установщик, сверит его с выпуском и перезапустится, когда никто не работает в Pin.
  Компьютеры в одной локальной сети делят установщик через общую папку — интернет нужен только одному из них.
- Распечатать можно задачу — или все открытые задачи человека: чёрным по белому, с квадратами, чтобы отмечать ручкой.
- Светлая и тёмная темы, чёрный фон для AMOLED. Лишние вкладки можно скрыть в настройках.

</details>

<details>
<summary><strong>Ваши данные</strong></summary>

- Планировщик работает офлайн без учётной записи Pin.
- Одна запись — один файл Markdown с YAML-шапкой; экспорт — папка, которая открывается в Obsidian.
- Синхронизация как удобнее: один `Pin.zip` через Google Диск, общая папка в локальной сети или Google Диск
  папкой `.md`-файлов.
- Экспорт и импорт всего zip-файлом в любой момент.
- Переход из другого планировщика: импорт из Todoist и TickTick (CSV) или из файла календаря (`.ics`). Предпросмотр
  показывает, что перенесётся и что пропущено; повторный импорт того же файла не создаёт двойников. Задачи и даты
  выгружаются в файл календаря `.ics`, который открывается в Google Календаре и Outlook.
- Пароль на общий файл `Pin.zip` — один на все устройства: устройство с паролем закрывает файл при каждом
  сохранении, закрытый архив открывают 7-Zip и WinRAR. На телефоне — блокировка при открытии: отпечаток, лицо или
  PIN телефона.

</details>

## Синхронизация

На одном устройстве Pin работает без регистрации. Для обмена записями выберите общую папку или подключите свой Google Диск.

1. **Google Диск — одним файлом.** На телефоне: *Settings → Google Drive — as a file* → создать файл на Диске.
   На компьютер поставьте «Google Диск для компьютера», затем в Pin для Windows нажмите *Open Pin.zip…* и
   укажите этот файл. Если обе стороны что-то поменяли, победит более поздняя правка.
2. **Общая папка в локальной сети.** Положите `Pin.zip` в общую папку и откройте его на каждом компьютере. На время
   сохранения файл блокируется, правки не перетирают друг друга; если папка недоступна, работа продолжается с
   локальной копией, а правки уедут в файл, когда он вернётся.
3. **Google Диск — папкой `.md`-файлов** (только телефон). Нужны сервисы Google Play и разовая настройка проекта в
   Google Cloud — см. [docs/DRIVE.md](docs/DRIVE.md).

## Сборка из исходников

Нужен JDK 21. Для Android дополнительно установите Android SDK. Установщик MSI собирается на Windows.

```sh
./gradlew assembleRelease                          # APK → app/build/outputs/apk/release/
./gradlew -PdesktopOnly=true :desktop:packageMsi   # MSI → desktop/build/compose/binaries/main/msi/
```

Без переменных окружения `SIGNING_*` APK использует отладочный ключ. См. [настройку подписи MSI](docs/SIGNPATH.md).

## Документация

- [Спецификация](docs/SPEC.md) — каждый экран, правило и решение
- [Формат файлов](docs/FORMAT.md) — файлы `.md` и zip
- [Настройка Google Диска](docs/DRIVE.md)
- [Контракт с Крепостью](docs/CONTRACT.md)
- Изменения: [по-русски](changelog/changelog_ru.md), [in English](changelog/changelog_en.md)

## Экосистема

Pin — одно из семейства офлайн-приложений автора:

- [SonnikToPower](https://github.com/Sonnik73/SonnikToPoer) — дневник тренировок для Android
- Крепость — игра, в которой настоящие тренировки и выполненные задачи помогают строить крепость.
  По умолчанию Pin передаёт ей только числовые сводки. Если включить «Внутренний двор Крепости» в настройках
  Pin на Android, Крепость сможет прочитать имя, идентификатор и число открытых и выполненных дел каждого
  человека из раздела «Люди», даже если у него пока нет задач. Названия и описания задач остаются в Pin.
  Чтобы жители поздравляли именинников, отдельно включите «Дни рождения в Крепости».
  Pin сообщает, у кого сегодня праздник. Дата рождения и возраст остаются в Pin.
  Если включить «Совместные дела в Крепости», жители смогут подружиться. Pin передаст количество
  совместных выполнений каждой пары исполнителей. Тексты задач останутся в Pin.

## Лицензия

[GPL-3.0](LICENSE)
