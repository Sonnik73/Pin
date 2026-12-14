<div align="center">
<img src="docs/readme/icon.png" width="112" alt="Pin">

<h1>Pin</h1>

<p><strong>Задачи, привычки и планы для Android и Windows — офлайн, в файлах, которые принадлежат вам.</strong></p>

<p>
  <a href="../../actions/workflows/build.yml"><img alt="Сборка" src="https://github.com/Sonnik73/Pin/actions/workflows/build.yml/badge.svg?branch=dev"></a>
  <a href="../../releases/latest"><img alt="Релиз" src="https://img.shields.io/github/v/release/Sonnik73/Pin?label=релиз"></a>
  <a href="../../releases"><img alt="Скачивания" src="https://img.shields.io/github/downloads/Sonnik73/Pin/total?label=скачиваний"></a>
  <a href="https://visitorbadge.io/status?path=Sonnik73/Pin"><img alt="Посетители" src="https://api.visitorbadge.io/api/visitors?user=Sonnik73&amp;repo=Pin&amp;labelColor=%23555555&amp;countColor=%23007ec6&amp;label=%D0%BF%D0%BE%D1%81%D0%B5%D1%82%D0%B8%D1%82%D0%B5%D0%BB%D0%B5%D0%B9&amp;style=flat"></a>
  <a href="LICENSE"><img alt="Лицензия: GPL-3.0" src="https://img.shields.io/badge/лицензия-GPL--3.0-blue"></a>
</p>

<p>
  <a href="../../releases/latest"><img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white"></a>
  <a href="../../releases/latest"><img alt="Windows 10/11 x64" src="https://img.shields.io/badge/Windows-10%2F11%20x64-0078D6?logo=windows11&logoColor=white"></a>
  <a href="README.md"><img alt="Read in English" src="https://img.shields.io/badge/Read_in_English-8B1A1A"></a>
</p>

<p>
  <a href="../../releases/latest"><strong>Скачать</strong></a> ·
  <a href="changelog/changelog_ru.md">Изменения</a> ·
  <a href="docs/SPEC.md">Спецификация</a>
</p>
</div>

Pin — личный планировщик для тех, кто хочет держать задачи в обычных файлах. Работает без аккаунта и сервера, хранит
всё в Markdown и работает на телефоне и на компьютере с одними и теми же данными. Выполненные задачи приносят бонусы
в Крепости.

<img src="docs/readme/desktop_calendar.png" alt="Pin для Windows: календарь и задачи дня" width="100%">

<p>
  <img src="docs/readme/phone_today.png" alt="Сегодня" width="24.5%">
  <img src="docs/readme/phone_task.png" alt="Задача" width="24.5%">
  <img src="docs/readme/phone_calendar.png" alt="Календарь" width="24.5%">
  <img src="docs/readme/phone_matrix.png" alt="Матрица Эйзенхауэра" width="24.5%">
</p>

<details>
<summary>Ещё скриншоты</summary>

<p>
  <img src="docs/readme/phone_stats.png" alt="Итоги" width="24.5%">
  <img src="docs/readme/phone_habit.png" alt="Привычка" width="24.5%">
  <img src="docs/readme/phone_focus.png" alt="Фокус-таймер" width="24.5%">
  <img src="docs/readme/phone_dark.png" alt="Тёмная тема" width="24.5%">
</p>

<img src="docs/readme/desktop_today.png" alt="Pin для Windows: сегодня" width="100%">

<img src="docs/readme/desktop_dark.png" alt="Pin для Windows в тёмной теме: календарь" width="100%">

<img src="docs/readme/desktop_task.png" alt="Pin для Windows: окно задачи" width="440">

</details>

## Возможности

**Задачи**
- Разовые и периодические: каждый день, каждые N дней, по дням недели, ежемесячно или ежегодно.
- Невыполненное переезжает на следующий день само. Самые «зависшие» всплывают наверх, а «Разбор перенесённых»
  помогает перенести, убрать в планы или удалить.
- Описание в Markdown с пунктами `- [ ]` — отмечаются прямо в предпросмотре.
- Задачу или пункт списка можно поручить человеку — а задачу и нескольким людям сразу: в задаче видно, кто
  ответственный, а строка «Задачи» в карточке человека открывает всё, что на нём, списком как «Сегодня».
- Быстрое добавление одной строкой: `завтра в 18 позвонить маме`, `в пятницу отчёт #работа`, `через 2 недели`,
  `!` — важная.
- Теги, цветные списки (проекты), три уровня важности, напоминания, утренняя сводка и виджеты.
- «Не получилось выполнить» — попытка была, сделать не вышло: задача закрывается, не переезжает, и её можно
  вернуть в работу.

**Не только задачи**
- Привычки с сериями и тепловой картой месяца.
- Фокус-таймер (помодоро) — запускается из задачи.
- Матрица Эйзенхауэра.
- Календарь; люди с днями рождения и идеями подарков; праздники; долгосрочные планы; важные даты со счётчиком
  «прошло…».
- Итоги: выполнено против запланированного по дням, неделям и месяцам, доля вовремя, серии дней без долгов.

**Android и Windows**
- Pin для Windows — те же разделы, что на телефоне; живёт в трее и напоминает уведомлениями Windows.
- Обновляется сама: скачает установщик, сверит его с выпуском и перезапустится, когда никто не работает в Pin.
  Компьютеры в одной локальной сети делят установщик через общую папку — интернет нужен только одному из них.
- Распечатать можно задачу — или все открытые задачи человека: чёрным по белому, с квадратами, чтобы отмечать ручкой.
- Светлая, тёмная темы и чёрный фон для AMOLED; необязательные части выключаются.

**Ваши данные**
- Полный офлайн. Без аккаунта и сервера.
- Одна запись — один файл Markdown с YAML-шапкой; экспорт — папка, которая открывается в Obsidian.
- Синхронизация как удобнее: один `Pin.zip` через Google Диск, общая папка в локальной сети или Google Диск
  папкой `.md`-файлов.
- Экспорт и импорт всего zip-файлом в любой момент.

## Установка

**Android.** Скачайте `Pin-X.Y.apk` из [последнего релиза](../../releases/latest) и откройте его. Android 8.0 или
новее. Все релизы подписаны одним ключом — тем же, что и другие приложения экосистемы, — поэтому обновление встаёт
поверх предыдущей версии.

**Windows.** Скачайте `Pin-X.Y.msi` из [последнего релиза](../../releases/latest). Установщик ставит программу для
текущего пользователя (права администратора не нужны) и приносит свою Java. Он подписан сертификатом, если для сборки задан
сертификат подписи кода (секреты репозитория `MSI_CERT_BASE64`, `MSI_CERT_PASSWORD`); неподписанному SmartScreen при первом
запуске спросит подтверждение: «Подробнее» → «Выполнить в любом случае». Дальше Pin обновляется
сама — ставит новую версию в тот момент, когда вы не в ней работаете. Если `Pin.zip` лежит в общей папке локальной
сети, установщик положится туда же, и остальные компьютеры возьмут его из сети.

### Как телефон и компьютер видят одни задачи

Три способа, и ни один не требует аккаунта:

1. **Google Диск — одним файлом.** На телефоне: *Настройки* → *«Google Диск — файлом»* → создать файл на Диске.
   На компьютер поставьте «Google Диск для компьютера», затем в Pin для Windows нажмите *«Открыть Pin.zip…»* и
   укажите этот файл. Если обе стороны что-то поменяли, победит более поздняя правка.
2. **Общая папка в локальной сети.** Положите `Pin.zip` в общую папку и откройте его на каждом компьютере. На время
   сохранения файл блокируется, правки не перетирают друг друга; если папка недоступна, работа продолжается с
   локальной копией, а правки уедут в файл, когда он вернётся.
3. **Google Диск — папкой `.md`-файлов** (только телефон). Нужны сервисы Google Play и разовая настройка проекта в
   Google Cloud — см. [docs/DRIVE.md](docs/DRIVE.md).

## Сборка из исходников

Нужны JDK 21 и Android SDK, остальное скачает Gradle.

```
./gradlew assembleRelease                          # APK → app/build/outputs/apk/release/
./gradlew -PdesktopOnly=true :desktop:packageMsi   # MSI → desktop/build/compose/binaries/main/msi/
```

Без переменных окружения `SIGNING_*` APK подписывается отладочным ключом; MSI подписывается в CI, только когда заданы секреты
`MSI_CERT_*`.

## Документация

- [Спецификация](docs/SPEC.md) — каждый экран, правило и решение
- [Формат файлов](docs/FORMAT.md) — файлы `.md` и zip
- [Настройка Google Диска](docs/DRIVE.md)
- [Контракт с Крепостью](docs/CONTRACT.md)
- Изменения: [по-русски](changelog/changelog_ru.md), [in English](changelog/changelog_en.md)

## Экосистема

Pin — одно из семейства офлайн-приложений автора:

- [SonnikToPower](https://github.com/Sonnik73/SonnikToPoer) — дневник тренировок для Android
- Крепость — игра, где крепость растёт от настоящих тренировок и выполненных задач; Pin отдаёт ей только цифры,
  без названий задач и имён

## Лицензия

[GPL-3.0](LICENSE)
