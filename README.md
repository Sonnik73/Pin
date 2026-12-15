<div align="center">
<img src="docs/readme/icon.png" width="112" alt="Pin">

<h1>Pin</h1>

<p><strong>Tasks, habits and plans for Android and Windows — offline, in files you own.</strong></p>

<p>
  <a href="../../actions/workflows/build.yml"><img alt="Build" src="https://github.com/Sonnik73/Pin/actions/workflows/build.yml/badge.svg?branch=dev"></a>
  <a href="../../releases/latest"><img alt="Release" src="https://img.shields.io/github/v/release/Sonnik73/Pin?label=release"></a>
  <a href="../../releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/Sonnik73/Pin/total"></a>
  <a href="https://visitorbadge.io/status?path=Sonnik73/Pin"><img alt="Visitors" src="https://api.visitorbadge.io/api/visitors?user=Sonnik73&amp;repo=Pin&amp;labelColor=%23555555&amp;countColor=%23007ec6&amp;label=visitors&amp;style=flat"></a>
  <a href="LICENSE"><img alt="License: GPL-3.0" src="https://img.shields.io/badge/license-GPL--3.0-blue"></a>
</p>

<p>
  <a href="../../releases/latest"><img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white"></a>
  <a href="../../releases/latest"><img alt="Windows 10/11 x64" src="https://img.shields.io/badge/Windows-10%2F11%20x64-0078D6?logo=windows11&logoColor=white"></a>
  <a href="README_RU.md"><img alt="Читать по-русски" src="https://img.shields.io/badge/Читать_по--русски-8B1A1A"></a>
</p>

<p>
  <a href="../../releases/latest"><strong>Download</strong></a> ·
  <a href="changelog/changelog_en.md">Changelog</a> ·
  <a href="docs/SPEC.md">Specification</a>
</p>
</div>

Pin is a personal planner for people who want to keep their tasks in plain files. It works without an account or a
server, stores everything as Markdown, and runs on the phone and on the computer from the same data. Completed tasks
earn bonuses in Крепость.

<img src="docs/readme/desktop_calendar.png" alt="Pin for Windows: the calendar and the tasks of the day" width="100%">

<p>
  <img src="docs/readme/phone_today.png" alt="Today" width="24.5%">
  <img src="docs/readme/phone_task.png" alt="Task" width="24.5%">
  <img src="docs/readme/phone_calendar.png" alt="Calendar" width="24.5%">
  <img src="docs/readme/phone_matrix.png" alt="Eisenhower matrix" width="24.5%">
</p>

<details>
<summary>More screenshots</summary>

<p>
  <img src="docs/readme/phone_stats.png" alt="Statistics" width="24.5%">
  <img src="docs/readme/phone_habit.png" alt="Habit" width="24.5%">
  <img src="docs/readme/phone_focus.png" alt="Focus timer" width="24.5%">
  <img src="docs/readme/phone_dark.png" alt="Dark theme" width="24.5%">
</p>

<img src="docs/readme/desktop_today.png" alt="Pin for Windows: today" width="100%">

<img src="docs/readme/desktop_dark.png" alt="Pin for Windows in the dark theme: the calendar" width="100%">

<img src="docs/readme/desktop_task.png" alt="Pin for Windows: the task window" width="440">

</details>

## Features

**Tasks**
- One-time and recurring tasks: every day, every N days, on given weekdays, monthly or yearly.
- Unfinished tasks move to the next day on their own. The most postponed ones float to the top, and a separate
  review helps to reschedule, plan for later or delete them.
- Markdown descriptions with `- [ ]` checklists — the items are ticked right in the preview.
- A task or a checklist item can be given to a person — and a task to several people at once: the task shows who is
  responsible, and one line in the person's card opens everything on their plate as a list like Today.
- Quick add in one line: `завтра в 18 позвонить маме`, `в пятницу отчёт #работа`, `через 2 недели`, `!` for important.
  The same words work in English: `tomorrow at 5pm call mom`, `next monday report #work`, `in 2 weeks`.
- Tags, coloured lists (projects), three priority levels, reminders, a morning digest and home-screen widgets.
- A task that was attempted but not done is closed as such, not carried over — and can be returned to work.

**More than tasks**
- Habits with streaks and a month heatmap.
- Focus timer (Pomodoro) started from a task.
- The Eisenhower matrix.
- Calendar; people with birthdays and gift ideas; holidays; long-term plans; important dates with "days since" counters.
- Statistics: done against planned by day, week and month, the share done on time, streaks of days without debts.

**Android and Windows**
- Pin for Windows has the same sections as the phone app, lives in the tray and reminds with Windows notifications.
- The interface is Russian or English; the choice is in the settings (Appearance → Language), after a fresh install it
  follows the system.
- It updates itself: downloads the installer, checks it against the release and restarts when nobody is working in Pin.
  Computers in one local network share the installer through a shared folder — only one of them needs the Internet.
- A task — or all of a person's open tasks — can be printed: black on white, with boxes to tick by hand and carry to a site.
- Light, dark and AMOLED themes; the optional parts can be switched off.

**Your data**
- Fully offline. No account, no server.
- One record is one Markdown file with a YAML header; the export is a folder that opens in Obsidian.
- Sync as you prefer: a single `Pin.zip` through Google Drive, a shared folder in the local network, or Google Drive
  as a folder of `.md` files.
- Export and import everything as a zip at any time.
- Coming from another planner: import from Todoist and TickTick (CSV) or from a calendar file (`.ics`). A preview shows
  what will be transferred and what is skipped; importing the same file again creates no duplicates. Tasks and dates can be
  exported to a calendar `.ics` file that opens in Google Calendar and Outlook.
- A password for the shared file `Pin.zip` — one for all devices: a device with the password locks the file on every
  save, the locked archive opens in 7-Zip and WinRAR. On the phone — a lock on opening: a fingerprint, a face or the
  phone's PIN.

## Install

**Android.** Download `Pin-X.Y.apk` from the [latest release](../../releases/latest) and open it. Android 8.0 or newer.
Every release is signed with the same key, so an update installs over the previous version.

**Windows.** Download `Pin-X.Y.msi` from the [latest release](../../releases/latest). The installer is per-user (no
administrator rights) and brings its own Java runtime. It is signed with an Authenticode certificate when a code-signing
certificate is configured for the build (repository secrets `MSI_CERT_BASE64`, `MSI_CERT_PASSWORD`); an unsigned installer makes
SmartScreen ask for confirmation the first time: *More info* → *Run anyway*. After that Pin updates itself — it installs
a new version at a moment when you are not working in it. If `Pin.zip` lives in a shared folder of a local network, the
installer is put there too, and the other computers take it from the network.

### Keeping phone and PC in sync

Three ways, and none of them needs an account:

1. **Google Drive, as a single file.** On the phone: *Настройки* → *«Google Диск — файлом»* → create the file on
   Drive. Install *Google Drive for desktop* on the PC, then in Pin for Windows choose *«Открыть Pin.zip…»* and
   point to that file. If both sides changed something, the later edit wins.
2. **A shared folder in the local network.** Put `Pin.zip` in a shared folder and open it on every computer. The
   file is locked while saving, so edits do not overwrite each other; when the share is unreachable, work continues
   on the local copy and the changes reach the file when it is back.
3. **Google Drive, as a folder of `.md` files** (phone only). Needs Google Play services and a one-time setup of a
   Google Cloud project — see [docs/DRIVE.md](docs/DRIVE.md) (in Russian).

## Build from source

JDK 21 and the Android SDK; Gradle downloads the rest.

```
./gradlew assembleRelease                          # APK → app/build/outputs/apk/release/
./gradlew -PdesktopOnly=true :desktop:packageMsi   # MSI → desktop/build/compose/binaries/main/msi/
```

Without the `SIGNING_*` environment variables the APK is signed with the debug key; the MSI is signed by CI only when the
`MSI_CERT_*` secrets are set.

## Documentation

The interface and the documentation are in Russian.

- [Specification](docs/SPEC.md) — every screen, rule and decision
- [File format](docs/FORMAT.md) — the `.md` files and the zip
- [Google Drive setup](docs/DRIVE.md)
- [Contract with Крепость](docs/CONTRACT.md) (Russian)
- Changelog: [English](changelog/changelog_en.md), [Russian](changelog/changelog_ru.md)

## Ecosystem

Pin is one of a family of offline apps by the same author:

- [SonnikToPower](https://github.com/Sonnik73/SonnikToPoer) — a workout diary for Android
- Крепость (*Garnizon*) — a game where the fortress grows from real workouts and completed tasks; Pin passes it
  only the numbers, never the names of tasks or people

## License

[GPL-3.0](LICENSE)
