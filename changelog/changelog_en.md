# Pin changelog

## 1.48

- You can now mark a birthday greeting as done in advance. If you wish someone a happy birthday two days early, the task stays checked.
- When you add a task using Quick Add, Pin keeps the last character even if you press Enter immediately after typing it.
- Searching notes and choosing link targets are faster. Text and buttons are easier to reach on narrow screens. On Windows, Tab now moves through editor fields in the correct order.
- Contact cards open faster and statistics take less time to calculate. Long task and habit lists scroll more smoothly. On Windows, moving the mouse with parallax enabled uses fewer resources.
- Pin does less work at startup. On Android, checking a long history of completed tasks is much faster.
- Pin.zip is better protected against incomplete writes. On Windows, when you switch files, Pin keeps unsaved changes to the previous file in memory until it saves them to the local copy.

## 1.47.1

- On Windows, lists scroll more smoothly with parallax enabled. When the mouse stops moving, Pin reuses the last background frame as you scroll.
- On Android and Windows, Pin now redraws only a narrow strip of the background for the moving highlight in the Hacker theme.

## 1.47

- On Android and Windows, opening a habit now shows its details first. See your current and best streaks, total check-ins and completion percentage. The percentage counts scheduled days and excludes pauses.
- Select a day in the yearly calendar to see when you checked in. You can correct check-ins for the last seven days below the calendar.
- Choose Pause on the habit card for 1, 7, 14 or 30 days, or enter your own duration. The pause includes today. Pin shows the return date, silences reminders during the break and keeps your streak. You can change the duration or resume early.
- Choose Edit to change the schedule, set a reminder or use your own emoji as the habit icon.
- On Windows, the local copy now picks up edits that arrive just as the previous write finishes, without waiting for the next refresh.

## 1.46

- Backgrounds in all six themes now have more depth. Light and shadow separate the foreground, the main subjects and the distant scenery.
- Tilt your Android phone slightly or move the mouse pointer across the Pin window on Windows. The layers shift gently relative to each other while text and buttons stay in place.
- Parallax is on by default when Pin animations are set to Full. To keep other animations and turn off just this effect, open Settings → Appearance and switch off Background parallax. Pin remembers your choice.

## 1.45

- Find text in an open note on Android and Windows. Select the magnifying glass or open More → Find in note. Use the arrows to move between highlighted matches, even while editing. Search ignores case and treats the Russian letters е and ё as equivalent.
- On Windows, press Ctrl+F to search, Enter or Shift+Enter to move between matches, and Esc to return to the note. Select Hide panels or press F11 to use the full width of the window.
- Notes autosave 0.8 seconds after the last edit. Leaving a note or switching to preview still saves immediately. Fixed an issue that could save the same edit twice.
- Global search and quick navigation now include folders and visible link text. Moving a task to Plans and back preserves its links to notes.
- People with the same name are easier to tell apart when assigning tasks. Fixed mentions after renaming a person, saving contact and gift details, and reminders when rescheduling a task.

## 1.44.2

- The People list now shows phone numbers under names. Open a card to dial on Android or copy the number on Windows.
- Cards open in view mode. Empty fields and empty gift sections are hidden. Tasks and links from notes remain accessible.
- Select Edit to change details or add a gift in the same window. New contacts open directly in the editor.

## 1.44.1

- A person’s card now hides links to completed or closed tasks and archived notes by default, making current assignments easier to find.
- Use the two checkboxes above Backlinks to show past tasks and archived notes independently. Counts update with the visible links.

## 1.44

- A person’s card now shows each link to them separately. If one note lists three items issued to Irene, each item gets its own row. Select an item to jump to the original line.
- Quick switch now searches note contents and displays a matching excerpt.
- Open More → Print preview in a note to check the page count and print. Android opens the system print dialog. On Windows you can browse the A4 pages before printing.

## 1.43.2

- Backlinks now show the source line or list item, including checklist items. For example, a note called “Nine-storey buildings” can list each address separately. Select an address to jump to the original line.
- Empty notes with incoming links open in preview mode so you can see the list right away.

## 1.43.1

- Select a phrase in a note and press Link. If exactly one note has that title, Pin links to it immediately. Otherwise, choose an existing note or create a new one. The selected phrase stays as the link label.

## 1.43

- Backlinks now appear below each note, one per line. Each path shows where the link came from, for example “Renovation/Kitchen”. Select the path to open that section.
- When you edit a link, its internal address stays hidden. Changing the label keeps the link pointing to the same entry.
- Fixed counts for debt-free streaks, completed recurring tasks and habit check-ins. Android now shows long streaks in full. Day boundaries follow the scheduled time across daylight saving changes.
- Chart labels and important dates are easier to read on narrow screens. Disabled and future tasks no longer appear among overdue tasks.
- On Windows, Pin skips expired write attempts when a shared folder becomes available again.

## 1.42.2

- On Android, the system Back button now returns you to the previous note after you follow a link to another note.
- The “Enjoying Pin?” dialog on Android and Windows now has separate buttons to follow the Telegram channel for news or join the group to ask questions and suggest improvements.

## 1.42.1

- Fixed a Windows crash when switching from editing a long note to Preview. Select Edit to continue typing where you left off. You can also switch modes with Ctrl+E.
- On Android and Windows, Pin saves your latest changes as soon as you switch to Preview, even if you just finished typing.
- Tables in notes now keep their borders aligned when text wraps on Android and Windows. Headers stand out, and wide tables scroll horizontally as a whole.

## 1.42

- In Notes, select “+ Folder”. Enter a path such as “Home/Repairs” to create a subfolder. Empty folders stay on your device. Once you add a note, the folder path syncs with it.
- On Android, press and hold a note, then drag it onto a folder. On Windows, drag it with the mouse. Choose “No folder” to move a note out of its folder.
- To open the quick menu, press and hold a note and release it in place on Android, right-click on Windows or select ⋮ on either platform. You can pin, move, archive or trash a note.
- Restore a note from the trash or confirm permanent deletion. Pin cancels deletion if it receives a restore from another device while the confirmation is open.
- Archived notes and search results now hide internal markup. Links without a label show the title of the linked record when available instead of its ID.
- On your fourth day using Pin with your own records, the cat from the Hacker theme invites you to star Pin on GitHub or join the Telegram channel. Choose “Later” to see it again from tomorrow. Closing the window, choosing “Never” or following either link stops future invitations on this device.

## 1.41

- On Android, tap the magnifying glass on Today. On Windows, open Search. Leave the search field blank and select “All tasks” to see tasks across all dates, including undated and completed tasks. Plans, notes and birthdays stay out of this list.
- Choose “One-time” or “Recurring” to see just that type of task. Each recurring series appears once.
- Combine the task type with a text search, status, priority, lists and tags. Select the same button again to clear only the type filter. On Windows, the buttons and the Type menu stay in sync.
- In note preview, tap the box or the item text to check or uncheck it, even when you open a specific section. If the item links to a one-time task with a due date, its status changes too. Tap the link itself to open the task.

## 1.40

- On Android and Windows, open Notes → Templates → Notes from a conversation. Copy the prompt into an AI chat that can create ZIP files. It asks for a summary and a day-by-day history for each topic, distinguishing event dates from message dates and completed work from plans.
- Choose the resulting ZIP in the same window and review the notes before saving. Optionally link all tasks completed in Pin on those dates. Pin sends nothing to the chat. Keep your working Pin.zip file private.
- Importing the same archive again skips previously added and deleted notes and preserves your edits.
- In the graph, linked records attract each other and nearby nodes repel each other. Zoom in for more labels, pan the whole map and select a node to open its record.
- On Android, the controls in Notes, the editor and the graph now stay clear of the status bar and display cutouts.
- Help in People now explains how to import a TXT file. Copy a sample with two birthdays, one with a year and one without.

## 1.39

- Notes for Android and Windows support autosave, Markdown, checklists, tables, attachments, tags, search, folders, pinning and templates.
- Press Link or type [[ to automatically close the brackets and see suggestions for other notes, people, tasks, plans, lists, habits and events. Use Pin link in task and plan descriptions. Follow backlinks from cards or explore connections in the graph. Use ![[Title]] to embed another note.
- Quick switcher finds notes by title, former title or folder. Use the outline to jump to a heading and Back to return to the previous note. On Windows, Ctrl+O opens the switcher and Ctrl+E toggles reading and editing.
- Turn a selection or checklist item into a task with a due date, assignee and reminder. Completing or reopening it updates the linked checkbox.
- Start a journal entry from the calendar. Optionally include completed tasks, rescheduling reasons, habits and events for that day.
- Archive notes to hide them from regular lists and search. Links, folders and attachments stay in place. Recover deleted notes from Trash and previous text from History.
- On Android, add a note from a widget, the ongoing notification or the share sheet. In the Windows app, press Ctrl+Shift+N. Hide the tab in Features if you prefer.
- Person cards include an optional gender field that travels with your archive between Android and Windows.
- On Android, Today now shows Help in the top right. Tasks scroll behind the add button and the last row can scroll clear of it.
- Notes travel with Pin.zip. Back up your file and update both devices to 1.39 before sharing it.

## 1.38

- When rescheduling a task on Android or Windows, you can leave a reason or skip it. Pin saves the note with the old and new due dates. Undo restores the previous date and comments.
- Review overdue now shows the latest reason and an optional note field at the bottom of the card. Choose All reasons to see the history. Recurring tasks show notes for the current occurrence.
- For tasks with a date but no time, add a reminder for the due day or choose how far in advance to be notified. Pin counts back from 09:00 by default. Change Reminders for tasks without a time in Settings on each device. Tasks without a reminder stay silent.
- Select the question mark for help with the current screen. Choose All sections to explore the other guides. Help works offline in English and Russian. On Windows, you can also press F1.
- Sync preserves conflicting edits to tasks, people and lists so you can choose which version to keep. Fixed how Pin saves the shared archive on Windows.
- Fixed duplicate and canceled notifications on Windows, cleared stale snoozes when a schedule changes and corrected the next reminder shown on Today.
- Russian month and weekday names now appear correctly in both Windows editions when Pin is set to Russian. Fixed release note language selection, scrolling to the last task above the add button and screen reader access to task titles.
- Developers can explore an interactive map of Android and Windows code, follow links between files and find tests for a change.

## 1.37

- On Android and Windows, completing a task draws a checkmark and crosses out the title line by line. Pin saves the change immediately. The counter and progress bar animate, and the flame bounces when your habit streak grows.
- Buttons respond to presses and transitions between tabs and calendar months are smoother.
- Each of the six themes has its own animated background. In Hacker, windows light up across the skyline and the cat blinks, twitches its ears and nods when you finish a task. The effects follow your color scheme and background intensity.
- In Settings → Appearance → Pin animations, choose Full, Minimal for feedback on actions only, or Off. If you previously turned animations off, they stay off. Backgrounds pause when you minimize Pin.
- The Today header shortens the weekday to keep the date visible on small screens. In narrow Windows layouts, the heading fits the space beside the Task button.
- Release checks now cover upgrades from the previous Android version, archive exchange between platforms and button accessibility at different screen sizes.

## 1.36

- Pin Portable for Windows is here. Extract Pin-1.36-Portable.zip and run Pin.exe without installing it. Settings and local copies live in the data folder. Save Pin.zip there too to take your tasks with you.
- The regular MSI installer remains available. The two editions have separate settings and local copies.

## 1.35

- Pin rechecks the shared archive before writing. On Android you can export the previous version of Pin.zip from Settings. When another device changes a task while its Android editor is open, independent edits are kept and conflicting versions can be reviewed.
- A recurring task completed on two devices counts once. An old Android notification can no longer complete the next occurrence. Snoozed reminders work on Android 8–11.
- Focus gives you a 15-minute break after every fourth session, even when breaks finish on their own. Quick entry handles quantities, version numbers and intervals more accurately. Birthday import validates dates and preserves names beginning with the Cyrillic letter Г.
- Improved date picking, task review, focus controls, people import, editing and update dialogs on small screens. Adjusted the task editor, archive and important date reminders on Windows. Improved text contrast in light themes.

## 1.34

- On Android, the Calendar widget now shows your theme’s artwork in the bottom right corner. Look for a neon skyline in Hacker or a cat in the other five themes. The colors follow your color scheme and light or dark mode.
- The artwork fades toward the center to keep dates and events easy to read. Even on wide widgets, it stays in the lower half of the calendar.
- Go to Settings → Widgets to turn the artwork off or preview its transparency from 0 to 100%. It starts at 55% transparency and remembers your choice when switched off. Widget background opacity and in-app backgrounds have separate controls.

## 1.33

- Five new backgrounds are available on Android and Windows. Find the cat on a rooftop in Enamel, on a pier in North, watching a paper plane in Notebook, riding a hot air balloon in Soft depth or resting among gentle waves in Classic.
- Each new scene has day and night versions and follows your color scheme. The artwork is most visible on Today and more subtle in the calendar and other tabs to keep the text easy to read.
- Go to Settings → Appearance to preview a background and adjust its intensity from 0 to 100% for each theme, including Hacker. Turn off Background image to hide all backgrounds while keeping your choices on this device.
- Add buttons across tabs now match the shape of the “+ Task” button on Today. Action buttons, filters and segmented controls also follow the selected theme.

## 1.32

- Important tasks are easier to spot on Android and Windows. Set a task’s priority to High to give its card an outline in your accent color. You’ll see it on Today, in lists, in search results and on the selected day in the calendar. The outline disappears when you complete the task.
- The outlines brighten and dim together in a gentle 4.8-second cycle. They stay still when you turn off Pin animations or switch to another window.
- In the Hacker theme, the add buttons on every tab now have the same cut corners as “+ Task” on Today. Action buttons, filters and segmented controls share the same style.

## 1.31

- The Hacker theme on Android and Windows now features a neon skyline. The lights on the towers and their reflections in the water follow your color scheme. The city also appears behind the panther in your daily summary.
- Soft gradients behind buttons and headings on Today keep text readable over the city lights. They darken the background in dark mode and lighten it in light mode. The skyline is more subtle on the other main tabs.
- To see the city, go to Settings → Appearance → Themes and select Hacker. Use the Color schemes tab to change the lights.

## 1.30

- Four new themes are available on Android and Windows. Enamel matches the pushpin and progress rings to your palette. North adds a mountain landscape, Notebook uses ruled lines and serif headings, and Hacker pairs a neon panther with a segmented bar that fills as you finish tasks.
- Settings → Appearance now has two tabs. Use Themes to change the look of cards and buttons and Color schemes to pick a palette. You can change either independently.
- Try two new color schemes. Phantom pairs mint with violet, and Overdrive pairs coral with sand. Both work with all six themes in light and dark modes.
- If you used Soft depth in 1.29, Pin will open with Enamel after the update. You can switch back to Soft depth under Themes. If you chose Classic, Pin keeps that choice.

## 1.29

- The calendar on Android and Windows now shows tasks on visible dates from adjacent months. Select one of those dates to open that month and see everything planned for the day.
- On Android, both month and week views show the first open task under each date, ordered by priority and time. Compact Windows calendars also show a task title, with “+N” for additional entries.
- On Windows, drag a task title from the calendar grid or a card from the day panel onto today or a future date. The target day lights up. The time stays the same, and only the current occurrence of a recurring task moves. You can undo the move right away.
- In task descriptions on Android and Windows, use “☐ item” for a checklist or “• list” for bullets. Format an existing line or continue a list. On Android, both buttons are also available in Preview. Tap either to add a line at the end and start typing.

- Thanks to YuyW for suggesting task titles in adjacent months and drag-and-drop rescheduling in the calendar!

## 1.28.2

- Fixed a problem with launching Pin from shortcuts after a Windows app update. Pin and its desktop and Start menu shortcuts now share a stable app ID. If a pinned shortcut had already stopped working before this update, re-pin the app from the Start menu.

## 1.28.1

- On Android and Windows, select the search icon in the Spouse field to find someone by part of their name or phone number. Closing the search keeps your previous selection. You can still enter a new name manually.
- Windows reminders now have a transparent background around the cards and higher contrast on the buttons. The window adjusts to the text and display scale so the buttons stay readable even on the last card.
- Android now has a separate Families in Krepost switch. It is off by default. When enabled, Krepost can read spouse IDs for people who list each other as spouses, including people without tasks. Phone numbers, links and notes stay in Pin. Turning off the courtyard resets this permission.

## 1.28

- In People, choose a spouse from the list or type a name. Pin links both profiles and creates a second profile when you save a new name. Clearing the spouse field removes the link from both profiles.
- Add a phone number and social links to a person's profile. Open the dialer on Android or copy the number on Windows. Search by phone number, social link or spouse's name.
- Fixed saving edits to existing profiles on Windows.

- Android and Windows now merge independent edits to the same task. Change the title on your phone and reschedule the task on your PC while offline, and both changes will be there after sync.
- If you changed the same field in two different ways, open Compare task versions in Today or Settings. See the values, devices and edit times, then choose which value to keep for each field or decide later. Your choices sync the next time you connect.
- Before going offline, update and sync Pin on all devices. For older records without edit history, Pin still uses the last modification time.

## 1.27

- On Android, Settings now includes a “Krepost courtyard” switch. It is off by default. To use the courtyard, install a version of Krepost (Garnizon) that supports it on the same device.
- If you turn sharing on, Krepost can read the name, ID and counts of open and completed assignments for everyone in People, including people with no tasks. Task titles, descriptions, notes and contact details stay in Pin.
- Turn the switch off to revoke access to this data. If you move to a new phone, you will need to enable sharing again.

## 1.26.1

- On Android, new and saved plans now open in a full-screen editor, just like tasks. The title, tags and description fields are wider. With the keyboard open, you can scroll through the form while Save stays at the top.
- On Windows, the plan window now opens at the same size as the task window. The description shows more lines. In narrow windows, the button to turn a plan into a task moves below the date and time fields.

## 1.26

- Today has a new layout across all color themes on Android and Windows. The progress ring shows completed tasks. Next to it, you can see how many tasks are left, how many carried over and how many are important.
- Tasks in each section now share a card. Select a heading to expand or collapse the section. Completed tasks are collapsed by default. Pin keeps your previous choice if you already set one.
- Tap or click the empty quick entry field to see examples of tasks with dates and times.
- In wide Windows layouts, progress, events and habits appear on the right. In narrower windows, select the event or habit summary to see details.
- Two new themes are available in Settings → Appearance. CyberSec pairs red and blue. Teminal uses green monospaced text on a black background even when the system is in light mode. Both themes support Soft depth and Classic styles.

## 1.25.2

- On Android and Windows, open Settings → Feedback and support. Choose “Pin news on Telegram” for updates and tips or “Pin support chat on Telegram” to ask a question or suggest an improvement.
- If a link in this section fails to open, Pin shows its address.

## 1.25.1

- The Feedback and support buttons are more compact on Android and Windows. On Android, the labels now line up with the section heading.
- Fixed a crash when clicking Choose tags in the Windows task editor. Thanks to tester YuyW for finding the bug!

## 1.25

- Move a single occurrence or change the schedule for the whole series. Reopen a completed task when moving it to a future date. Jump to the new date in the calendar or undo the move.
- Use Choose tags to find, create or select multiple tags. Frequent tags appear first. Type # in quick add for suggestions.
- Open Feedback and support in Settings to draft an email or GitHub issue. Technical details are optional and off by default.

## 1.24

- Reorder and collapse sections on Today and see your next reminder. On Android, the add button floats over the list and can hide as you scroll.
- Use the task menu to duplicate a task or move it to the evening, the weekend or a specific date. You can undo a move. A progress bar shows how much of a checklist is complete.
- Give habits an icon and color, review the last seven days, or pause for 1, 7, 14 or 30 days. A pause preserves your streak and silences reminders.
- Tap a chart bar in Stats to see the tasks behind it. Compare weeks, find your most productive weekday, follow habit trends and record reasons for missed tasks.
- Adjust interface scale from 90% to 110% in Settings → Appearance. Open Cards and section order to enable compact cards and task dragging, reorder tabs, adjust shadow depth or disable animations.

## 1.23

- The new Crystal palette for Android and Windows keeps Steel’s background and green check marks. It uses vivid blue in light mode and Cyberpunk’s neon cyan in dark mode.
- To select Crystal, open Settings → Appearance and choose Color theme on Android or Palette on Windows. Crystal works with both Soft depth and Classic.
- On Android, the widgets and the Pin launcher icon background also follow the new palette.

## 1.22

- Soft depth is now the default style on Android and Windows. Cards, buttons and indicators have subtle shadows and highlights in every color theme.
- To restore the previous look, choose Classic under Settings → Appearance → Style. Each device remembers your style separately from the color theme.
- Today and Calendar fit better with large fonts on Android. On Windows, the calendar and navigation are easier to use in small windows.
- Editing a habit preserves its schedule. Long streaks now include check-ins older than 800 days.
- On Android, notification channel names now follow the selected language immediately.

## 1.21

- In Settings → Features, you can hide every tab except Settings. Separate switches control search, the archive
  shortcut, tags, holidays, comments, attachments and printing on Windows.
- Habits now show check-in times. Statistics shows the average check-in time for each habit over the selected
  period, taking your day boundary into account.
- On Windows, scale a task or assignment list from 50% to 120% in 5% steps before printing.
  If just one line spills onto a second page, try 95%.

## 1.20.1

- Phone: the review of overdue tasks opened with no buttons at all when the description was long — its card took
  the whole screen. A description longer than its card now scrolls inside the card, and the actions ("I'll do it
  today", "Tomorrow", "On a date…", "Already done", "To plans", "Delete", "Not now") always stay on screen.
- Phone and Windows: the comment window for an item with a long text showed the whole text in its title — with the
  keyboard open the field was out of sight. The title is short now ("Comment on the item"), and the item's text
  stands above the field, in three lines at most.
- Phone: the review screen's title, counters and buttons are now in English when the interface language is English.

## 1.20

- Phone and Windows: comments on a task and its items — notes made along the way ("called — they promised the logs
  by Friday", "the logs arrived, checking") that appear when the task is being done or its details get clearer. The
  task's description no longer has to be edited for this. Each comment shows when it was added: "yesterday at 09:12",
  today — the time only.
- Where to add: in the task's row the "💬 N" chip unfolds the description and the comments, "💬 Add comment" writes to the
  task as a whole, "💬" by an item writes to that item (the window names which one). The same in the task window — the
  "Comments" section under the description. A comment is saved at once; deleting asks first and cannot be undone.
- Comments belong to an occurrence: in a recurring task every occurrence has its own notes, and a new one starts
  clean. What was written for past occurrences stays in the task window's "Occurrence history" — under its occurrence;
  a note can be added there to an occurrence that is already done. The row of a completed occurrence shows that
  occurrence's notes. An item comment is labelled with the item's text at the time it was added — rename or remove the
  item, and the comment stays. Words from comments are found by search.
- Windows: printing a task sheet asks whether to print the comments (of the current occurrence). For a task with
  comments "Print…" asks ("With comments (N)", off by default); the program remembers the answer until it closes. On the
  sheet the comments are a section after the description, with date and time. A task without comments prints at once, as
  before.
- Files: comments live in the task file's header, the `comments` field, one line per comment: the time, the item and the
  text (`2026-12-16T06:12:00Z | | called — they promised the logs by Friday`); in a recurring task the occurrence day is
  the second field. Versions before 1.20 leave the field as it is but do not show it.

## 1.19

- Phone and Windows: you can see when a task was completed — the date and the time ("done today at 14:32", "done
  yesterday at 09:05"). Before, only the day was shown, and not everywhere. The line sits in the done task's row on
  "Today", in the calendar, in tag, list and person lists, in search and in the task window. For a recurring task the
  time belongs to the occurrence closed on the day it is shown for; tasks completed by older versions, which stored no
  time, still show the day only.
- Phone and Windows: a ticked item remembers when it was ticked — a small line stands by the struck-through item:
  "14:32" today, "yesterday at 09:05", further back the date and time. Untick it and the time is gone; tick it again
  and it is a new one. A new occurrence of a recurring task starts with a clean list, while the completed occurrence
  keeps its items' times.
- Files: the item's time is written at the end of its line as a ✅ mark and a UTC time
  (`- [x] summary ✅ 2026-12-16T06:30:00Z`). An item ticked by an older version or by hand in the file gets no time.
  The marks are not exported to the `.ics` calendar.

## 1.18.3

- Phone: the error report screen on Android 15 — the end of the report went under the navigation bar: the system
  draws the window edge to edge, and the screen's layout did not allow for it. Now the report scrolls to its last
  line above the bar.

## 1.18.2

- Phone: when the app closes with an error, a report screen opens instead of "Pin keeps stopping" — the version,
  the device and the error text. Copy the report or send it to the developer: it shows the cause right away. It
  contains no task data.
- Phone: update check fixed. An APK downloaded earlier and never installed kept being offered at every launch,
  even after a newer release came out — this is how the broken 1.18 was offered instead of 1.18.1. Now the newer
  release takes its place.

## 1.18.1

- Phone: the app opens again. In 1.17 and 1.18 it crashed at launch on every phone: Android rejected one of the regular
  expressions behind text templates ("{0}", "{1}") — the tests ran it on Java's engine, which accepts it. If you are on
  1.17 or 1.18, install this release by hand: download `Pin-1.18.1.apk` and open it; your data is intact.
- Build: before publishing, the signed APK is launched on Android 8, 10, 11, 14 and 15 emulators (previous release →
  update → launch); a new test checks every regular expression in the app against Android's rules.

## 1.18

- Phone, "Today": the day's tasks are on the first screen. The "For today" section sits right under the quick-add line — before, it came after habits and overdue tasks, and the day's tasks were below the bottom edge of the first screen; habits, "Overdue", "Done" and "Upcoming" now follow it. The header with the progress ring is a quarter shorter. Reviewing overdue tasks is the "Review →" button in the "Overdue" heading: a separate banner above it repeated the same number. The examples under the empty quick-add field are shown until ten tasks have been added this way — then the field stands without them.
- Phone: "Didn't work out" and "For tomorrow" are in the row's ⋮ menu. Before, "Didn't work out" was a second round button with a cross, mirroring the check, and read as "remove from the list". "For tomorrow" used to be a swipe only and no longer depends on whether the gesture is on. The menu appears only on rows that have something to do — done and future tasks have none.
- Phone: "Matrix" — the quadrants are full-width sections stacked one under another ("Do now", "Schedule", "Do quickly", "Postpone or drop"), each as tall as its content: in the 2×2 grid titles were cut in half the width and an empty quadrant took a quarter of the screen. Up to four rows per section, the rest behind a "N more →" link into the quadrant's list; the check is round as on "Today", the ring in the quadrant's colour.
- Phone: "People" — the details in two lines: who it is and when the birthday is; age, gifts and tasks on the second, and only when there are any. Calendar: the legend under the grid is one line, what does not fit scrolls. Habit: the hint that described what is visible under it is gone.
- Phone and Windows, task window: without a time there is nothing to count reminders from — one hint stays instead of disabled rows with crosses and a disabled button. Set a time, and the rows and the button are back.
- Windows: "Today" in two columns. The default window left 140 px empty on each side of the pane, and the "For today" section came after habits and overdue tasks. From 1000 dp the left column now holds the header, quick add, the list filter and the task sections ("For today" first); the right one — the day's progress, events and habits; each column scrolls on its own. Below 1000 dp — one column in the same order. The review banner is gone as on the phone: "Review →" in the "Overdue" heading.
- Windows: the calendar shows the titles of the day's open tasks in the month cells (important and early ones first) — up to three lines, "+N" for the rest; a short window shows fewer lines, the dots stay. The task window is 760 px with the short fields in two columns: "When" and "Reminders" on the left, "Priority", "List" and "Repeat" on the right, the rest full width; the description starts about 300 px higher, Tab goes down the left column first and then the right one. The settings are sections with headings ("File", "Appearance", "Lists and holidays", "Day", "Reminders", "Update", "Features").

## 1.17

- Two interface languages — Russian and English. The choice is in the settings: Appearance → Language — "System", "Russian", "English". After a fresh install the language follows the system: a Russian system gets Russian, any other gets English; after an update from a previous version it stays Russian, so the interface does not change on its own. The switch is instant, without a restart: screens, windows, notifications, widgets and the tray menu speak the chosen language, including the "What's new" window and the names of the notification channels in the phone's settings; with "System" — also after the phone's language changes. In English, so do dates ("March 8", "Mon") and counting ("1 task", "2 tasks"); quick add understands English words — `tomorrow`, `in 3 days`, `next monday`, `at 5pm`, `#tag` — always, whatever the interface language, and in Russian it reads as before. Data is not translated: task titles, names and notes stay in the language they were written in.
- Import from other planners — Todoist, TickTick and any `.ics` calendar (Google Calendar, Outlook, the phone's calendar) — on the phone and in Windows. In the settings there is the section "Import and export". You pick a file, and first you see what is in it and what will be transferred: how many tasks, important dates and lists, what was skipped and why (an unclear date, an unsupported repeat), what was already imported before. The switch "Transfer completed and abandoned" is turned off when closed tasks are not needed. The import erases and rewrites nothing; importing the same file again creates no duplicates, and tasks deleted after an import are not created again. Titles, descriptions, subtasks, dates and times, priority, tags, lists by the name of the project or folder and repeats are transferred; yearly events, birthdays and holidays become important dates. A Todoist export does not store the first day of a repeat, so the repeat starts today, and "every month" without a day stays a task without a date. A repeat rule Pin cannot do gives a one-time task on the first event, with the text of the rule in the description.
- Calendar export `.ics` — in the same "Import and export" section: tasks with a day, important dates and birthdays go into a file that opens in Google Calendar, Outlook and the phone's calendar app. A task with a time takes an hour in the calendar.
- A password for the shared file `Pin.zip` — for those who keep it in a shared folder or on Drive. In the settings: Security → "Password for the shared file". One password on all devices: a device with the password locks the file on every save and unlocks it on reading; the locked archive is of a standard kind, 7-Zip and WinRAR open it. Only the device knows the password (on the phone — the key store, on Windows — the account protection), it is never written into the file. A device without the password does not read and does not touch a locked file — it works with its own data and says that the password has to be set. Remove the password, and the file becomes open again on the next save.
- Lock on opening (phone). Security → "Lock on opening": Pin locks every time you come back to it, and the system unlocks it — with a fingerprint, a face or the phone's PIN. The open screen and a started edit survive the lock. The phone's PIN is needed: without it the switch is off and explains why.
- Windows: saving big files is noticeably faster. One packing of the archive per edit and one write of the copy on this computer instead of two. "Quit" asks about what will be lost: unsaved edits, text typed in edit windows (task, habit, plan, important date, person, gift, list), the quick add line, a running focus timer. Edit windows report unsaved text themselves, and the cards of the summary, the occasions and the important dates remember what data they were built from and go away when the data or the day changes.
- Windows: autostart has three states, including "turned off in Task Manager"; turning it on clears the mark. "New file…" looks for the Drive folder on all disks; a disk letter without a slash becomes the root of the disk. A rule error is a short message about the edit, not a banner about the file. The copy is read in the background. An external change with the same second is noticed by size, and with the same size — by comparing the content not more often than once in 10 minutes. An edit without data is not lost silently. Changing the password of the shared file re-reads and rewrites the file at once — locked or open, without waiting for the first edit.
- Windows: the installer is signed with a code-signing certificate when one is set in the build; without it SmartScreen asks for confirmation at the first start, as before. The Windows program is built and tested on JDK 21.
- Core: the `.md` export on a big profile is seven times faster (71 thousand records: 0.8 → 0.1 s), the bytes are the same. Markdown: bold "__text__" only at word boundaries; the boundaries of italics follow Unicode; a numbered item with a checkbox "1. [ ]" is the same checkbox; addresses with brackets and in angle brackets. Windows device names (`con`, `prn`, `com1`…) and names of only dots get a safe name. A shared file cut off during a write is read up to the cut and repaired with the data of the phone; the copy of the cut-off file — "Share", "Delete the copy". Unknown fields of people and lists and an unknown record type are read into `extra` and written back the way they were.
- Sync with a folder on Drive: a file renamed by hand with the same content is accepted — the new name becomes the name of a person, a list or the title of a record. Copies of conflicts older than 30 days go to the Drive trash, where they can still be restored; the number of conflicts of the last sync is visible in the settings. Widgets: the drawings go through one queue in the order of the taps — quick taps on the month are not lost. Windows: a gift reminder no longer repeats the same note twice.

## 1.16

- Sync is more reliable. An edit made in the file by hand (for example, in Obsidian) is picked up even without changing the `updated` field; two devices that changed a record in the same second converge on one version — before, the edit of one of them was lost. Moments in files are written in UTC: devices in different time zones no longer rewrite the shared file on every sync. A file that is still being written is not taken for a corrupt one — it is re-read and merged, and an edit made during the write does not wait for the next change. File sync and Google Drive do not go to the file at the same time; the Drive token is refreshed in the middle of a long first sync, and without a connection the sync repeats by itself. The night rollover after a long pause does not fill the journal with "tasks × nights": events are carried over only for the last 31 nights, the counter counts all of them.
- Files written by hand and by other programs are read in full: list items without an indent, comments after a value (including in quotes and after `[a, b]`), `|` and `>` blocks, a value continued on the next line, UTF-16 with a BOM. A quote, an apostrophe or a bracket inside a list element (`[3", home]`) no longer glues neighbouring tags together, and one `.md` in `Pin.zip` may be up to 32 MB. An attachment over 10 MB from someone else's archive is not silently cut — it is skipped and named in the import summary.
- Done and rollovers. A double tap on the checkbox of a recurring task does not close the next occurrence; a birthday or a holiday cannot be closed on a day of its own; returning a past date in the task window does not produce double rollover events; a mark set again in the same second the previous one was removed is not erased by the next sync; deleting a list on a device that lags behind the sync does not bring done tasks back to open; removing the mark of a month-old task does not count rollovers retroactively. "Tomorrow" is no longer applicable to a plan — the plan stays without a date. Saving the task window without changes does not move the edit time and does not rewrite the file.
- A gift bought or given last year no longer turns off the "buy a gift" reminder for all the following years: a gift belongs to the nearest occasion.
- Reminders arrive on time on the day of the clock change ("at 18:00" — at 18:00); the alarm of the day boundary does not loop after the autumn clock change.
- Quick add reads more carefully: "1.5 kg" is not a date; "in 2 copies", "twice" and "Vanya is 5 years old" are not a time; of two weekdays ("on Friday or on Monday") the one that comes first in the line is taken; a year like 0199 is not accepted, and "in 999 months" does not crash the date picker.
- Phone: an update without a network does not crash the app — the update window explains the reason ("no internet connection", "GitHub is not responding", "update file not found on GitHub"). "Skip" works: a skipped version is not offered again even if the file has managed to download, and the installer is not opened for it. The installer opens by the "Install" button and at the next launch, instead of popping up when the download ends; "Checking for updates…" can be hidden; the update window fits on a narrow screen.
- Phone: the task window does not throw away what you have typed. "Mark as done", "Focus on task" and "Expand" save the draft first; the edit and the mark are written in one transaction, so a recurring task gets the already corrected description in "Done". Two quick taps on checkboxes in the description are both applied, not only the last one. A screen opened from a notification or a widget does not close the open task window with unsaved text.
- Phone: the checkbox is set at once, at the moment of the tap; the row with it stays in place for a moment before going to done, and the second tap of a double one does nothing — the same in the day panel, the matrix and the habit circle. A swipe to the left does not set a date for a plan, a done or a future task; in the review a double tap acts on one task, and "Delete" asks again. "Reset" in the archive returns to the state the screen was opened with.
- Phone: after flipping months the calendar shows the day panel with data; a habit cannot be marked for a day before it starts; a birth year in the future and a name with the characters `[`, `]`, `|` are an error instead of silently corrupting mentions; creating a namesake gives a warning; a habit rule of another kind from a file does not turn into "every day"; an expanded history does not collapse after a rotation; the same list opened a second time is not duplicated. "×" on an attachment asks before deleting.
- Phone: reminders are not set for a time in the past, and the recalculation at the day boundary does not loop after a clock change; the focus timer survives a reboot, an update and a time change, "25 more minutes" does not lose the task; widgets are recoloured when day changes to night, and a tap on a widget or a notification opens the app even with the launcher icon switched off. A shown habit notification is removed when the habit is marked in the app.
- Phone: export assembles the archive into a temporary file and does not leave a half-written document; a truncated archive is not read at all. Android backup rules added: the database, settings and journal are backed up, the downloaded update APK and attachments are not in the cloud backup (the backup quota is 25 MB), and on a transfer to a new phone attachments are transferred. A `file://` link in a description stays text and does not crash the window; an address without a scheme, if it is a site, opens as a site.
- Phone, settings: the "Drive" section is hidden together with "Disconnect Google Drive"; the day boundary dialog scrolls; after a calendar permission refusal there is a link to the app settings; an empty "What's new" screen explains itself; file operations go not on the main thread. If the shared file turned out corrupt and was replaced with the data of this phone, the settings warn about it until "Got it" is pressed.
- Windows: a `Pin.zip` of 0 bytes (another process is rewriting the file) does not wipe the data on the screen and the spare copy; an edit is visible at once, even while the shared folder does not respond; changing the file during a read or a write does not mix the data of two files; a corrupt file is repaired from the spare copy with a message about it; quitting waits for the write to end; a failed spare copy gets its own banner; the same content of the file does not rebuild the data.
- Windows: reminder cards remember the record they are about: a task marked in the window or on the phone can no longer be closed with "Done" from a stale card, and "Mark" does not remove a habit mark. "In 10 min" remembers the time for the task — until it there are no reminders about it. Messages (the summary, occasions) live on the screen no longer than six hours. The window does not go beyond the screen and remembers its place; the background loop does not stop after an error. A second copy of Pin does not start and asks to show the window; "New file…" with a name that is already taken opens the existing file, erasing nothing.
- Windows: the task window tells the truth when the record has changed. The record was deleted or changed on another device while the window was open — instead of a silent edit there is a message or the question "Write what is in the window over it?"; the same in the windows of a habit, a plan, a person, an important date and a list. "Save" is unavailable while nothing has changed; a validation error is visible as a line above the buttons; deletion takes two steps with a question. A window left open overnight does not move the task to yesterday: an untouched date follows the record. "To tasks" in a plan does not throw away what you have typed; a double click on the checkbox does not close the next occurrence and does not mark the neighbouring row that has taken the place of the first one.
- Windows: update. GitHub is asked on schedule, not every minute; the installer is verified by its checksum before it starts; a file of a different size is not read in full; "Check now" with a network failure says "GitHub is unavailable" instead of "you have the latest version" and warns that you have already skipped this version; addresses from the GitHub response are only https and GitHub domains; a computer that is late does not remove a newer version from the shared folder; the registry and the updates folder are read in the background, without delays of the window.
- Windows: search and archive. "Search" in the left column opens search, not the archive; tabs remember their state while the settings are open; a typo in a date bound does not open the whole period; "On date" in the review does not accept a past day; the query goes to search with a short delay after the last character, long filter lists do not slow down.
- Windows: Today, calendar and review. An empty page says "No tasks for today"; the quick add line is not lost when scrolling; the expanded description of a card does not collapse when the card is scrolled off the screen and back; the count is declined properly («21 важная / важные / важных»); pasted multi-line text is joined into one line. The calendar arrows move the selection together with the month; the "Tasks · N" line in the day panel opens the list of the day and "+ Task…". In the review a double click does not act on a neighbouring task, "Delete" and "Could not do" ask again. The menu of a "view only" row has no actions that change the record; an attachment opens in the background, a failure is a message.
- Windows: people. Deleting a person asks first; reminder days that could not be parsed are an error, not a silent drop; the first letter of a name is a whole character even for an emoji; a name with the characters `[`, `]`, `|` is an error; the people import reads the file in the background and does not take files over 64 MB. A link to a file of this computer in a description opens as a file, a missing one explains what to do; the system gets only sites, mail and phone.
- Sharing people: a vCard with Cyrillic in QUOTED-PRINTABLE (old phones, Outlook) is read; the year placeholders of Outlook and Apple do not reject a birthday; lines are folded by the vCard rules, and the name lies in the name component. Birthdays from text: "Anna-Maria" stays one name, "1997-11-10" is read, "03/25" is month first, "7 March 1990." has no dot in the name. A too large or "exploding" archive with people is not read in full.
- Small things: `HTTPS://` links are recognised; mentions like `[[Folder/Name#Part]]` are recognised and rewritten on renaming; a line with two mentions (`[[Ann]] and [[Boris]]`) does not lose the first one on assigning; cutting long titles and file names does not cut emoji; "Share" does not duplicate the subject of a letter in the description; nested items in "Version history" stand under their item. A description with thousands of brackets or asterisks in one line — for example, pasted from someone else's file — no longer freezes the app; in quick add a line with hundreds of tags is parsed without delay, and the expressions are built once, not on every keystroke.

## 1.15

- Windows: with the dark theme the system title bar of the window — the cross, the square and the dash — is dark too. The content of the window used to be dark while the title bar stayed white. Now the title bar follows the theme in every Pin window — the main one, the edit windows, the lists and the review of carried-over tasks: a window opens with the right title bar at once, without a white flash, and changing the theme in the settings repaints the title bars of the windows that are already open. In the "as in the system" mode the title bar follows the Windows theme. Done with the means of Java itself, without new libraries.
- Windows: the archive has a filter by date — one day or a period. In Archive and search there is the button "Date: all" in the title line. A panel opens under it: "Any date", the ready periods — "Last week", "Last month", "Last three months", "This year" — and the bounds "From" and "To", typed as text, like the date in the task window ("4.11.2026"). An empty bound does not limit; under the field it says what day it is ("yesterday", "Wed, 4 November"), and an unclear entry or a "To" earlier than "From" is marked as an error with an example. The list changes as you type; Enter or a click outside closes the panel. The button shows what is chosen: a day, "from …", "to …" or both bounds. Records are taken by the day they were done. If you leave the archive by unticking "Done", the date choice is cleared by itself — there is no date button there, and the filter would stay unnoticed; "Reset" clears it too. The phone has no date filter yet.

## 1.14

- Windows: in Search and in Archive and search the filters became dropdowns and take one line above the tasks. The header used to grow with the number of tags and lists: every tag, every list and every state was a button of its own, and with dozens and hundreds of tags the tasks were left with almost no screen. Now above the tasks there is always one line of buttons — "Entries", "Type", "List" and "Tag" — however many tags and lists there are: the header stays the same size, and the tasks keep about three quarters of the window. The header does not change height as you choose — the tasks do not jump. "Found: N" and "Reset" (it clears every filter at once) stand in the title line, and "important only" is the star at the end of the search line.
- Windows: a search filter takes several values at once. A filter button opens a list with check marks under itself: mark as many as you like, and a record fits if it has any of the marked — several tags, lists, states or types, where before only one could be chosen. The list stays open while you mark; it is closed by a click outside or Esc. A long list does not go past the bottom edge of the window and scrolls, and with more than eight tags or lists there is a search line above the list. The button shows what is chosen: nothing — "all"; otherwise the names ("Tag: tag14, tag16") or the first one and how many more ("done +1"); a button with a choice is filled.

## 1.13

- Windows: in the background Pin gives spare memory back to the system. Loading the file and every edit left "garbage" the program no longer needed, and it kept that garbage until you came back. Now, when the window is closed to the tray, minimized or open without focus, the garbage is collected by itself: after 20 seconds in the tray or minimized, after 10 minutes without focus. While you work in the window nothing is collected and nothing slows down. The difference is most visible on a large base without attachments; a small file has almost nothing to collect, and attachments are held in memory as data, so this does not touch them.

## 1.12

- Windows: a task with several people responsible shows its "description" button again. The marks of people, the list, the time and the tags wrap onto a new line, while the task card stayed one line high — and everything that did not fit was cut off: the "description" or "tasks" button, in the calendar also the "📎" attachment mark. Now the height of the card is set by its content.

## 1.11

- A tag or a list in a task row opens its tasks. Tap "#work" or "● Home" in a task row on Today (on Windows in the calendar too) — all open tasks with that tag or in that list open, the same way as a person's tasks: the same rows with the check mark, "Couldn't get it done" and swipes (on the phone), and the same sections "Carried over", "For today", "Soon" and "No date". Before, the tag and the list in a row were only a label: to gather the tasks by a tag, one had to look for them in "All entries", and the list filter on Today showed only the tasks within today's screen. Now the list shows everything open in it, including future tasks and tasks without a date. Inside such a list a tag, a list and a "👤" label open one more list right here: "back" returns to the previous one, and what was open before it (for example, a person's card with an unsaved note) stays in place. On the phone the list opens as a screen on top; a task opened from the list closes back into it. On Windows — as a separate window: "←" returns to the previous list, the cross closes the window.
- Tasks in search come as the same rows as on Today. A found task — in "All entries", in "Done archive" and with any filter — is shown the same way as on Today: the check mark ticks right in the result, and "Undo" appears right here; on the phone the row also has swipes ("to the right — done, to the left — tomorrow") and "Couldn't get it done", and a tag and a list in the row open their tasks. On a done task the check mark returns it to work. The day stands at every row — the results are not split by days; a task without a date says so — "no date". Before, every result was a single line of text: to tick a found task, one had to open it. Plans, dates, habits and holidays stay plain rows — as do tasks closed as "Couldn't get it done": they, as before, have "↺ Return to work". On Windows the same in "Search" and "Archive and search": a task comes as the same card as on Today, with the right-click menu.
- A matrix quadrant opens as a task list. Tap the header of a quadrant in the Eisenhower matrix — "Do now", "Schedule", "Do quickly" or "Postpone or drop" — and its tasks open as rows like on Today: with the check mark, the day at each row and the importance star, which, as in the quadrant itself, moves the task to another quadrant (the row then leaves the list). On the phone the list opens as a screen over the matrix and "back" returns to the matrix; on Windows — as a separate window. Plans in the list are rows marked "💡 plan": they are not ticked, only opened (on Windows a plan opens in the "Plans" tab). Before, the quadrant was only a cramped list: a task showed its name and day, and there were no swipes, tags or "Couldn't get it done".
- Phone: a day's tasks as a list from the calendar. The day panel under the calendar grid has the line "Tasks · N". A tap opens that day's tasks as rows like on Today — with the check mark, swipes and "Couldn't get it done" — apart from the phone events, holidays and done items with which the panel shows the day at a glance. Future occurrences of recurring tasks come as their own section: they are only looked at. A task ticked in the list leaves it, and the counter in the panel goes down. On Windows the calendar day already shows tasks as cards.
- Phone: "Undo" after a tick in the matrix shows right here. The "Done · Undo" bar after a check mark in the matrix waited for another screen and appeared later — on Today. Now it shows in the matrix itself.
- Phone: tabs keep their state. While another tab or a screen on top is open — a task, settings — the calendar stays on the same month, Today does not scroll back to the beginning, collapsed sections stay collapsed, a query typed on the tab stays. Before, coming back to a tab, one had to look for everything again.
- Phone: "People" no longer freezes on a large base. Task counters and people's task lists were counted anew at every redraw of the screen — with thousands of tasks every redraw took noticeable time. Now the records are read once per data change. Attachments are read and removed off the main thread — the screen does not wait for the file.
- Windows: the person's task list counts records the same way as Today and the task window. When the phone is rolling the file over and Windows has not reread it yet, a task lagging behind is shown in the list on today's occurrence with a clean checklist — as on Today.

## 1.10

- A task without a date no longer goes to the year 1970 on Windows. Such a task opened in the task window with the date "1.01.1970", and "Save" put it on that day — and the phone, after syncing, counted a rollover for it for every day since 1970. Now it opens on today's date, as on the phone, and "Save" leaves it on that day.
- Phone: a screen opened from a notification or a widget no longer reopens on every turn. The launch by the notification button ("Review") or by the calendar widget was remembered, and every time the window was recreated — a turn, a change of theme or font size — that screen opened again and the open task window closed. Now it opens once, at launch.
- A change of the repeat rule no longer counts misses backwards. If the rule of a recurring task is changed (it was "every day", it became "every Monday") and the date is left alone, the new plan starts from today. Before, it was counted from the previous start date — often weeks back — and those weeks came into the statistics as misses and rollovers. If the date is changed too, the new plan goes from the chosen day, as before. A one-time task given a repeat keeps its series from its own day. Removing the repeat leaves a one-time task on today.
- "To plans" no longer carries a closed task. On Windows a task closed as "Couldn't get it done" could be moved to plans — and the plan stayed closed, and back as a task it came invisible. Now a plan and a task made from a plan are always open.
- Windows: several task windows. If from a task window you open a person's card, from it the task list, and in it another task, the second opens in its own window on top, and the first waits under it with everything typed; close the upper one — and you are back in the lower one. Before, the new window replaced the old one, and what was typed in it was lost. A person's name in the description of a task opened over someone else's card opens their task list on top instead of replacing that card — the unsaved name and note in it stay.
- Windows: the person's task list has no "⏱ Focus on task". That item in a list row switched the app to the "Focus" tab and closed the card under the list together with what was typed in it, while the list window itself stayed with a "← Card" button leading nowhere. On the phone the list never had this item.
- Windows: "Done" and "Return to work" in the task window first save what is typed. Before, the window simply closed, and the changes made in it were lost. "Delete" asks: "Delete? Yes, delete / No".
- Windows: the task, task list and card windows can be resized, and their height is never more than the working area of the screen. On a small screen or with a large scale the task window did not fit: the top was cut off and the buttons went under the taskbar.
- Windows: "Create" next to a list picks an existing list when its name starts with what was typed ("Home" with "Home chores" already there). Before, the button silently did nothing.
- Windows: the update download shows how much is downloaded. Before, the counter always stayed at zero.
- Windows: the quick-add line counts as work in progress. If you type in it and close the window to the tray, the update waits — as with an open task window.
- Phone: "+ Own…" needs a name — with an empty line "Save" does not press (before, the person was saved as "Acquaintance"). "Full history" after an update returns to where it was opened from, not to "Settings".

## 1.09

- A person's tasks behind one line. The list of tasks in the person's card is replaced by the line "Tasks · N": a tap opens their tasks the same way as the Today screen — the same cards with the check mark and "Couldn't get it done" (on the phone with swipes too), and the same sections "Carried over", "For today" and "Soon" (only without the one-week limit); when there are tasks without a date, also "No date". A task ticked right in the list goes to the done ones, and "Undo" shows right there in the list. A task without a date cannot be closed from the list — there is no day to close: its row has no check mark; open it or move it to a day. Someone else's task where the person has only a few items is expanded at once — their part is visible without a tap. A "👤" label in a row leads to that person's list right here, not to their card: "back" returns to the previous list, and whatever was typed in the card without "Save" stays. On the phone the list opens as a screen over the card: "back" returns to the card, and a task opened from the list closes back into the list. On Windows the list opens as a separate window over the card: "← Card" or the cross closes it and returns to the card — with whatever was typed there without "Save"; a task from the list opens in its own window on top. The "Tasks" line stands above the note and is visible as soon as the card opens; the card window on Windows has become taller (720 instead of 640), otherwise the line would be below the edge. "Print tasks…" stays in the card, and the sheet prints the same tasks as the list.

## 1.08

- Several people responsible for one task. A job can be shared: "Repairs" lies on both Ann and Boris. In the task window any number of people can now be ticked — on the phone in the picker with check marks and a "Done" button, on Windows in the "Responsible" list with "✓" and "Done". The task card has a "👤" label for each of them; a click opens the person. The task lies on each of them: it is in the card and in the "People" counter of everyone it belongs to, and it is printed on each one's sheet. To drop one of several — pick them once more; deleting a person removes only that person, the others stay. When space is tight in the people picker (keyboard open, many people), its list no longer runs under the buttons: the list scrolls and "Cancel" and "Done" stay in place — in 1.07, with too little room, the list ran under the buttons. One responsible person is stored as before, such files do not change; a task with several has the `people` and `people_id` fields in its file. Versions before 1.08 open such a file but see the task as having no responsible person. A phone updated from a version before 1.08 finds the responsible people in the tasks that had already reached it at its first start and shows them.

## 1.07

- Choosing a person comes with a search. With many people, scrolling the list takes long. The picker on the phone has a search line: it looks through the name, who the person is and the note, and a name that starts with the query comes first; with more than eight people the keyboard opens by itself. On Windows the search line with the cursor in it stands in the "Responsible" and "👤 who" lists, Enter picks the first match; when there are many people, a right-click on a description line opens "Give to…" — a window with the same search line. Letter case does not matter.
- Pin for Windows: the tray icon opens the window. When the window is minimized or closed to the tray, a click on the icon — single or double, in the notification area or in the menu of hidden icons behind "^" — restores it, brings it in front of the other windows and gives it the keyboard; a window minimized while maximized comes back maximized. When the window is covered by other windows, a click brings it to the front. The same is done by "Open Pin" in the icon's menu, a second launch of Pin and the "Open Pin" button in the reminders window. Before, a single click never reached the app, and a minimized window stayed minimized.

## 1.06

- A task's people. A task now has a person responsible for it: chosen in the task window ("Responsible"), shown in the task card as a "👤 Ann" label that opens the person when clicked. A checklist item is given to a person by naming them in its line: "- [ ] Turn off the alarm [[Ann]]" — an Obsidian-style link, so the file stays readable outside the app. In the description it is the same "👤 Ann" label; it can be placed with the "👤 who" button or by choosing a person on a description line. The person's card has a "Tasks" section: what they are responsible for and their items in other people's tasks, open ones only, by date; a click opens the task. The "People" list shows how many tasks each person has. Rollover, reminders and statistics do not depend on the responsible person — it is a label for people. A line with several names belongs to each of them. Because of this two old rules changed: deleting a person no longer touches their tasks — the responsible person is simply removed from them, and only the birthday and the gifts go away; renaming a person rewrites their name in the items given to them. A mention does not tell apart people with the same name: if there are two, the name in a line stands for nobody.
- Pin for Windows: a printed sheet for a person. In the person's card — "Print tasks…": their open tasks by date, with the unticked items as boxes to tick by hand. The sheet is handed over and ticked with a pen on paper. Black on white, like the task sheet.
- Pin for Windows: it updates itself. The app learns about a new version, downloads the installer and installs it at a quiet moment — the window is closed to the tray, no task window is open, all changes are saved and the focus timer is not running — and then opens again; reminders that were on screen come back. While you are working, the update waits: at the top of the window is a banner with an "Update" button, and the version can be skipped. It is switched off in the settings ("Update by itself"). Whether the update went through is reported by a notification at the next start; if it did not, that version is from then on installed only by the button. 1.06 itself is installed by hand, like any update: from it on, the app updates itself.
- Pin for Windows: computers in one local network update together. If Pin.zip lies in a shared folder, the installer of the new version is put there too: whoever downloads it first shares it, the others take it from the network and notice the new version within a couple of minutes — only one of the computers needs the Internet. An installer taken from the network is checked against the checksum of the release, so it is as reliable as a downloaded one. Another folder can be chosen in the settings, and it is switched off there too ("Update over the local network"). A folder opened over the network (a path like `\\Computer\Folder`) is taken by the app itself; a network drive with a letter (Z:, say) looks no different from a local one — it has to be pointed out by hand. If the file is synced through Google Drive, each computer downloads by itself.
- Pin for Windows: the copy of the tasks on the computer is now stored apart from the app. On an update the installer wipes the app's folder — and the copy, together with the changes that had not yet reached the shared file (while the network folder is unavailable, say), was lost. Now the copy lies in `%LOCALAPPDATA%\Pin-data`, updates do not touch it, and the old copy is moved at the first start. So it is better to install 1.06 while the file with the tasks is available.

## 1.05

- Pin for Windows: a task can be printed — the "Print…" item in the task menu (right-click a card or "⋯") and the "Print…" button in the task window; from the window it prints what is currently in it, even unsaved. The page has the title, the date with the weekday and the year (for a recurring task, the repeat rule), the time, "important", the list and tags, the description with boxes at the "- [ ]" items, and the names of the attachments; at the bottom of every page are the task name and the page number. The page is handy to take along to a site: tick the items with a pen, then transfer the ticks into the app. The page is printed black on white, as suits a black-and-white printer. The print dialog is the standard Java one (it is in English): the printer and the number of copies are chosen there.

## 1.04

- Pin for Windows: the form in the task window (and in the other windows) no longer shifts while typing. An empty single-line field was one pixel taller than a filled one (two at 150 % scaling or more), so the first character typed or the last one deleted moved everything below the field. Filled fields look as before, only the text caret in them is slightly shorter.

## 1.03

- Pin for Windows: text in input fields no longer "swims" while typing. On every keystroke the letters right of the caret shifted by a fraction of a pixel and were anti-aliased anew — that is how Compose Desktop draws text (letters on fractional coordinates, plus the letter spacing of the text styles). Letters now stand on whole pixels and the letter spacing of the styles is zero, so the text is slightly tighter. The sharpness of static text is unchanged.

## 1.02

- New "Couldn't get it done" button for when you tried and it didn't work out: on the phone it is the second round ✕ button on the right of the task row, on Windows an item in the task menu. A one-time task is closed as "Not done" and no longer appears in the list of tasks for today; for a recurring task only today's occurrence closes and the next one comes as scheduled, with a clean checklist — so on the phone a recurring task with checked items asks for confirmation. The button only appears on an open task due today or earlier.
- A closed task can be brought back. On the phone a "Not done · Restore" bar appears right after the tap, and the task returns as if nothing had happened. Later on, "All entries" ("Search" on Windows) has a new "Not done" filter: the tasks closed this way are listed there with a "Return to work" button — the task is open again, as a new plan for today.
- Journal: "couldn't get it done" is written as its own event. "Stats" gets a "Couldn't get it done" tile, and such a day counts as a day with debts, like a missed occurrence. In the occurrence history it is a third outcome next to "done" and "missed".

## 1.01

- The third and last stage of the rework: the rules for habits and their marks, the focus timer, attachments, key dates and quick add are now written once and shared by the phone and Pin for Windows too, as is the calculation of rollover events in the journal. Every edit of a record is now written once; only the sync merge and "snooze" in notifications remain platform-specific (the latter has no counterpart on Windows). Behavior is unchanged, and the data and sync files keep the same format.

## 1.00

- The second stage of the rework begun in 0.99: the rules for people and birthdays, holidays, gifts, plans and lists (projects) are now written once and shared by the phone and Pin for Windows too — those duplicate copies are gone. On the phone such edits are applied in a single transaction, like tasks. Behavior is unchanged, and the data and sync files keep the same format. One stage remains: habits, focus, attachments and quick add.

## 0.99

- Internal rework: the task rules — create, edit, delete, complete and undo, skip an occurrence, move to a day, send to plans and back, description, importance, list — are now written once and shared by the phone and Pin for Windows. Until now every edit lived in two copies, so each fix had to be made twice. Behavior is unchanged: the same actions give the same result, and the data and sync files keep the same format. This is the first of three stages: people and birthdays, gifts, lists, habits and focus are unified the same way next.

## 0.98

- "Occurrence history" in a recurring task: see how its occurrences went — "30 November · done · 5 of 5 items", "29 November · missed" — and the totals: how many times done, how many missed. The dates come from the journal, so the history reaches back into the past; checklist items are counted from this version on. Phone and Pin for Windows.
- "Checklist items" in "Stats": how many checklist items were checked in completed tasks over the period. The tile appears when there is something to count.
- Fixed: a completed task that was given a repeat used to vanish while staying "done" — it never showed up on "Today" and never reminded. Such a task is now open and rolls over like any recurring task, and the ones stuck earlier reopen on today's occurrence.

## 0.97

- A recurring task with a checklist starts over: checked items no longer carry over to the next occurrence. Whether the task is completed, skipped, or its occurrence is closed by the nightly rollover, the next occurrence's description has a clean list with the same item text — no more unchecking by hand.
- In "Done" the completed occurrence is shown as it was at the moment you checked it off, with its checkmarks (view only). Unchecking the task brings the checkmarks back, as long as the description hasn't been edited since.
- After the update, checkmarks that the previous version already carried over to the current occurrence are cleared on their own for tasks untouched since they were completed. Phone and Pin for Windows.

## 0.96

- The home-screen icon now follows the theme: each palette has its own icon background ("Cyberpunk" gets a dark neon night). Changing the theme in "Appearance" updates the icon within seconds; the pin itself stays the same and always reads as Pin.
- Note: right after this update the launcher may briefly lose the icon or reset a folder shortcut — just find Pin in the app list again; after that the icon switches on its own.

## 0.95

- Widgets: the "+" on the yellow button and the number on the "today" circle are visible again — icons on a light accent (neon themes like Cyberpunk) are now dark, while staying white on dark accents. This also fixed pale icons on light accents of other dark themes.

## 0.94

- New "Cyberpunk" theme: neon-yellow accent and cyan on a night-purple base. Settings → "Appearance"; widgets and Pin for Windows follow the app's palette.

## 0.93

- Quick add understands human time: "at noon", "at midnight", "at six in the evening", "at 2 at night", "at 11 in the morning", "meeting at three in the afternoon". Highlighted and editable with chips like everything else. Phone and Pin for Windows.
- Numbers in titles still don't turn into times: "buy three bananas" stays a plain title.

## 0.92

- Done is green now: the completed task's checkmark and habit marks, week circles and the year heatmap are green (success), while red is left for the important and the overdue — colors no longer get confused. Phone and Pin for Windows, in every palette.
- "Today" widget: a thin day-progress line under the date shows how much of the planned work is already done (green, matching the marks).

## 0.91

- A lighter chronicle: "Insights" and habit marks now read the last two years of the journal instead of all of it — screens open faster on large data, and memory no longer grows with every year. Insights shows at most a year and the habit heatmap needs 53 weeks, so two years covers everything; the database upgrades automatically.
- File sync: when the document's size and modification time are unchanged, Pin.zip is not read or hashed at all — opening the app with sync enabled is now instant. Providers that don't report these fall back to the old check.

## 0.90

- Pin for Windows gets smart quick add like the phone: recognized words are highlighted right in the field, attributes are chips. Tapping the date or time chip offers quick corrections ("today", "← a day earlier", "+30 min", "no time"); importance toggles in place, and the empty field shows example hints.
- Desktop reminders now wake up at the nearest event (task, habit, morning summary, snoozed card) instead of polling every 30 seconds — less disk and CPU while in tray.
- The update check sleeps 6 hours between checks instead of waking every hour.
- Temporary local-copy files left over from an interrupted save are cleaned up on startup.

## 0.89

- Smart quick add: recognized words — "tomorrow", "at 6", "!", "#tag" — are highlighted right in the input field, so you instantly see what became the date, time or priority, and what stayed in the title.
- Task attributes are chips under the field: tap the date for the calendar, the time for the clock picker; "important" toggles in place, "+ time" adds a time with one tap. Chip edits stick until you edit the text.
- The empty field shows example hints ("tomorrow at 9, workout", "friday report #work") — tap one to fill the input.

## 0.88

- Task and event cards now have a hairline outline, so they stand out from the background in every palette, light and dark (before, cards nearly blended into the cream background and dark themes).
- "Today" widget: the check circle is bigger and easier to tap; times and recurrence marks in task rows have more contrast.

## 0.87

- Lighter app: the APK is 4× smaller — R8 strips unused library code, and only Russian and English locales ship.
- Database: indices for frequent queries (Today, calendar, People, the done counter) — checking tasks and the People screen are noticeably faster on large data. The database upgrades automatically; your data is untouched.
- Checking a task now reads the database once instead of several times: reminders, the morning summary, important dates and the pinned notice share a single snapshot.
- The main screen builds off the UI thread — no stutter while editing large data.
- Search in "All entries" filters after a pause in typing instead of on every keystroke, so typing never lags.

## 0.86

- Updates install from within the app: the new version downloads as an APK from GitHub in the background (progress shown in the update dialog), and on the next entry the app opens the standard Android installer — no browser or Files app. The size is verified against GitHub and incomplete downloads restart. On Android 8+ you allow installs from Pin once; the installer opens the right setting itself. (Phone.)
- Holidays: the phone and Pin for Windows seed built-in holidays and save custom ones the same way — reminding a day ahead — so reminders no longer depend on which device added the holiday first.
- Reminders: "in N minutes" is counted from the alarm's fire time instead of the system clock. The morning summary and important dates are no longer silently lost when notification permission isn't granted yet — they show up once it is.
- Pin for Windows: "shown" marks for reminders are written to the registry off the UI thread, so the window doesn't stutter.

## 0.85

- Faster with large data (tested with 18,000 entries and five years of history): instant search, an idle Pin.zip sync no longer re-reads the file, unchanged files are skipped, and Pin for Windows saves edits 2–3× faster.

## 0.84

- Pin for Windows runs as a single instance: launching it again shows the running window instead of adding another tray icon.
- Persistent reminders on Windows: an always-on-top card in the bottom-right corner that stays until you press "Done" ("Mark" for habits), "In 10 min" or "Close". Turn off in Settings → "Reminders require action".

## 0.83

- "Done archive": most recently completed on top, older below. Phone and Pin for Windows.

## 0.82

- The new card style on all main phone screens: Today (big date, events strip, task cards with a round checkbox), Plans, People, Habits and the calendar day list. Numbers in summary tiles are centered.

## 0.81

- New look for "Important dates": cards with a big number and a period progress bar, a "now" badge, colors per group, group summary as tiles, theme-colored icons instead of emoji. Also in Pin for Windows.

## 0.80

- Important dates: the folder icon no longer separates from the group name — "· 📁 Group" wraps to the next line as a whole. Same for the 🔔 bell.

## 0.79

- Important dates with a "remind every year / month / week" are marked 📍 in the calendar — on the day itself and on every reminder day — and appear in Today next to birthdays (anniversaries a week ahead, monthly the day before, weekly on the day). Also in Pin for Windows and the calendar widget.

## 0.78

- Fixed: in the plan, important date, gift, holiday and list windows the text being typed went behind the keyboard. The window now shrinks above the keyboard and the field scrolls to the cursor.

## 0.77

- Important dates: a "Remind every…" checkbox — week (pick the weekday), month or year. On that day a notification comes in the morning with the summary: how long ago it was. Phone and Pin for Windows.

## 0.76

- Stats: a new "Important dates" block — totals, periods and their days; what is going on now; the last and the next event; per-group summaries; per year — entries started and days in periods.

## 0.75

- Important dates: a period has a "Until now" checkbox — e.g. "working here since 1 Sep 2024". No end date; the counter grows every day. When it ends, untick the box: the end defaults to today and can be adjusted. Group summaries count such a period up to today.

## 0.74

- Important dates: a period can be set "from date to date". On the phone there is a "Until…" button with a calendar under "How many days"; in Pin for Windows — an "Until" field next to "Days". Each updates the other. Picking an end before the start swaps the dates.

## 0.73

- Persistent notification: when expanded, each task is on its own line with full title and time (up to 12 lines, then "…and N more"). Carried-over tasks are marked "↻", important ones "❗". Collapsed it is still one narrow line.

## 0.72

- New: "Important dates" — marks for events and periods so you can later find when something happened, e.g. "got an award" or "vacation from 10.11.2026 for 17 days". Each shows a counter: "1 year 2 months 3 days ago (428 days)"; a period shows "day 3 of 17 · 14 days left" or "ended 2 months ago". Grouped by year, with search by title, note and tags; also found in global search.
- Important dates can be put into groups ("Vacations", "Awards"). Tap a group at the top to see a summary: entries, periods, their total days and days this year.
- New on the phone: a persistent notification so you don't forget your tasks. A narrow line at the bottom of the shade: "5 today · 1 carried over" and the first tasks. Silent, updates itself on every change and at the start of a new day. Turn off in Settings → Features → "Persistent notification".
- On the phone — in the "Plans" tab (switch "Plans | Important dates" at the top); in Pin for Windows — its own "Dates" tab. Can be turned off in "Features". Synced via Pin.zip (moments folder). Update Pin on all devices: older versions treat important dates as plans.

## 0.71

- A task can have up to five reminders. The task window has "Reminders": "+ Add reminder" adds a "Remind … before" row where you pick how early (2 hours, a day, custom — up to a week). The cross removes a row. Remove them all and the task won't remind. The notification says how much time is left: "At 18:00 — in 2 hours". Works on the phone and in Pin for Windows; reminders sync via Pin.zip.

## 0.70

- Fixed: a Pin.zip whose write was cut off exactly between archive entries could be read as whole but missing some tasks. Such a file is now recognised as damaged and replaced with full data.
- Fixed (Windows): if the shared file's folder disappeared (e.g. a drive was disconnected), the app could create a new empty folder with a new file in its place, and edits diverged. Now it is just "no connection to the file": edits wait on the computer until the folder returns.
- Pin for Windows: the autostart setting shows what is actually set in Windows. Internal code cleanup and new checks of shared-file handling (offline, after restart, with a damaged file).

## 0.69

- Fixed: removing a task's time, attachment, list or tags on one device left them on the others. Removals now reach all devices.
- Attachments are synced as a stream, one file at a time, not all in memory — the phone won't crash on big files. Attachments total up to 50 MB: that fits Pin.zip without a long Drive upload on every edit. An attachment removed on one device is deleted from the others.
- A damaged Pin.zip (if a write was ever cut off) no longer stops syncing: the phone and the computer replace it with their full data. After writing, the phone verifies the file.
- Pin for Windows: "New day starts at" in settings (like the phone's day boundary). The calendar shows an overdue recurring task on today, like the phone.

## 0.68

- Fixed: the phone's nightly rollover of unfinished tasks could overwrite an edit made in the evening on another device (another phone or a computer). Rollover no longer counts as an edit.
- Fixed: a removed mark — a habit or an accidental "done" — came back when syncing with another device. Removals now reach all devices.
- Pin for Windows: the local data copy is kept per file, so switching files no longer loses unsaved edits of the previous one; attachments in the copy are no longer rewritten on every edit.

## 0.67

- Pin for Windows keeps a copy of all data on the computer itself. If the shared file is unavailable (the computer with the shared folder is off, the network is down, Google Drive is not running), tasks, people and plans stay on screen and can be edited as usual — with a quiet "no connection to the file" mark on the left. When the file comes back, edits merge into it automatically. Unsaved edits survive closing the program too: on the next start they go to the shared file again.

## 0.66

- Pin for Windows: one Pin.zip can safely be shared by two computers on a local network (a shared folder). The file is locked while saving: the other computer waits a fraction of a second and saves right after, so simultaneous edits no longer overwrite each other. After writing, the program checks that the file holds exactly what was written; if not, edits stay in memory and the write is retried.

## 0.65

- Pin for Windows: the "People" tab gets "Import from file…" (.zip from "Share people", .vcf or .txt with "Anna 10.11.1997" per line) with a preview and checkboxes: new people are added, your own only get a missing birthday, nothing is duplicated. And "Share…" — pick people and save a .zip that opens in Pin on the phone.

## 0.64

- Pin for Windows: reminders as Windows notifications — task time (with "remind in advance"), habits, a morning summary with birthdays, holidays and "gift not bought yet". The summary time is in Settings.
- Pin for Windows: the close button hides the window to the tray and reminders keep coming; quit via right click on the Pin icon. Pin can start with Windows — straight to the tray.
- Pin for Windows: update check on GitHub (at most every 6 hours, can be turned off). A banner at the top with a "Download" button announces a new version — the installer replaces the program, tasks stay.

## 0.63

- Pin for Windows: gifts for people — ideas with price, link and occasion; click the status: idea → bought → given. A person's card shows how many ideas and bought gifts there are.
- Pin for Windows, Settings: lists (create, rename, recolor, delete — tasks stay), holidays (turn on and off, your own holiday, restore Russian holidays), "What's new" and "Features" — the same switches as on the phone.
- Pin for Windows: a new file started from scratch gets Russian holidays right away — with the same ids as the phone, so they won't be duplicated when the phone connects.

## 0.62

- Pin for Windows: "Summary" — done, on time, rollovers, streak, a "done and debts" chart for a week, month or year, breakdown by type and tag, the most "stuck" tasks.
- Pin for Windows: Eisenhower matrix — four quadrants, mark done, the star toggles importance.
- Pin for Windows: focus timer (25/5/15 minutes) — from the task menu "⏱ Focus on task" or the "Focus" tab. Minutes go to the journal and show up in the phone's "Summary"; a Windows notification marks the end of a session. The program now has a notification-area icon.

## 0.61

- Phone: Settings → "Features" can turn off "Google Drive over network" — the .md folder sync with a Google sign-in. The section disappears from settings and Pin does not go online for it. "Google Drive — as a file" (Pin.zip) works as before.
- Pin for Windows: the permanent file line at the top of the window is gone. If Google Drive briefly locks Pin.zip, the program retries reading and writing by itself and edits are not lost; a dismissible message appears only if the problem persists. File details are in Settings.
- Pin for Windows, "Today" like on the phone: habits, "Review rolled over" one by one, list filter, collapsible "Done" and "Upcoming", "Done archive". Each task has a menu on right click or "⋯": today, tomorrow, in a week, to plans, skip occurrence, delete. "- [ ]" items in the description can be ticked right in the task row.
- Pin for Windows: a "Search" tab — by title, description, tag and person, with filters by state, type, importance, list and tag.

## 0.60

- "Share people" now sends a .zip file (with a .vcf with birthdays inside). It can be forwarded via Telegram: a bare .vcf was turned into a contact card and the birthdays were lost.
- "Add from file" and "Open in Pin" understand .zip — both the new one from "Share people" and your own archive with a .vcf or .txt inside. Old .vcf and .txt files still work.

## 0.59

- Pin for Windows can start from scratch without a phone: "Create a new Pin.zip…" on the first screen (or Settings → "New file…"). Put the file into the Google Drive folder, and later the phone can connect it — Settings → "Google Drive — as a file" → "Connect an existing file", and tasks from both sides merge.

## 0.58

- Calendar: the day panel at the bottom now sits right under the calendar legend ("task", "repeat", "holiday"…), and the whole grid with the legend is visible without scrolling. Works for both month and week. To get the old behaviour back — Settings → "Features" → "Calendar without scrolling". On a small screen where the grid does not fit, scrolling stays.

## 0.57

- Settings → "Features" can also turn off the left swipe on a task (move to tomorrow). A task can still be moved from its card or in "Review rolled over".

## 0.56

- Settings → "Features" can turn off the right swipe on a task (mark as done), so tasks are not closed by accident while scrolling. The checkbox still marks tasks done, and the left swipe "to tomorrow" stays.

## 0.55

- Pin for Windows gets "Plans", "Habits", "People" and "Settings". Plans are grouped by month, year and "someday", can be edited and turned into a task for a chosen day and time. Habits are marked with circles for the last week, with the streak and the 30-day rate; habits can be added and edited. People come with search, nearest birthdays and ages; a person and their birthday can be added, edited and deleted.
- The program settings have the theme (system, light, dark), pure black background and the same palettes as the phone: Pin, Steel, Forest, Sunset, Amethyst, Graphite, Forge and Garrison.
- A mark removed on the computer no longer comes back from the file when saving.

## 0.54

- Pin for Windows can edit tasks: a quick-add line ("tomorrow at 18 call mom ! @home"), a "Task" button, an edit window with date, time, repeat, priority, list, tags, markdown description (lists continue on Enter) and attachments. The box next to a task marks it done, clicking a task opens it; the calendar can add a task to the selected day.
- Before writing, the program re-reads Pin.zip and merges its edits with what the phone has written: the newer edit wins, the journal has no duplicates. The file is overwritten in place, so the phone keeps seeing the same file on Drive.

## 0.53

- Pin for Windows: releases now include the Pin-0.53.msi installer. The program opens Pin.zip from the Google Drive folder and shows "Today" (rolled over, today, done, upcoming, nearest birthdays) and a monthly "Calendar" with birthdays and holidays. Descriptions with checklists expand, attachments open in the default Windows app. The file is re-read automatically when the phone syncs. View-only for now — adding and completing tasks come next.

## 0.52

- Task attachments: "📎 Attach a file" in the editor (photos, PDFs, documents up to 10 MB). Tasks in the list and calendar get a "📎" button: one attachment opens right away, several — from a menu. Attachments travel to the other phone in Pin.zip and go into the export.

## 0.51

- Birthdays from a text file: "People" → ⋮ → "Add from file (.vcf, .txt)…". In .txt each line holds a name and a date in any order ("Anya 10.11.1997", "Mom — 04.03", "Vasya: 5 марта 1990"). A list with checkboxes comes first; existing people aren't duplicated. Lines without a date are skipped and reported. Windows Notepad ANSI files work too.

## 0.50

- Widgets follow the chosen theme: palette-tinted background, the "+" button, the "today" circle and dots in the app's accent colours; light or dark per the theme mode. Changing the theme repaints them.
- Habit rings: a week ring around the check-in (done of planned), and "week 3/7" in the subtitle.

## 0.49

- Quick edit: tapping a one-off task opens a bottom panel — title, "Today / Tomorrow / In a week", time, importance. "Expand ↗" opens the full editor.
- Empty screens get illustrations: Today, Plans, People, search and lists.
- New icon — a note pinned with a pin — and a launch splash screen.

## 0.48

- Calendar heatmap: the more tasks a day has, the stronger its tint.
- Swipe the grid to flip months, plus a "Month / Week" switch; in week mode arrows and swipes move by weeks. "Today" jumps back.
- The selected day lives in a bottom panel you can drag up to full screen, with "+ Task" right there.

## 0.47

- Swipe tasks on "Today": right — "✓ Done" ("↺ Undo" for completed), left — "Tomorrow →".
- Ticking feels alive: the check and strike-through appear at once, then the task glides into "Done". Tasks move between sections smoothly.
- Confetti 🎉 when everything for today is done.

## 0.46

- "Today": a progress card on top with a ring — "Done 3 of 7", what's left, rolled over and important. When everything is done — "All done!".
- Tasks are rounded cards; the stripe on the left shows the list colour, or importance for tasks without a list.
- "Done" and "Soon" collapse with a tap on the header; section headers stick to the top while scrolling.

## 0.45

- More holidays: memorable dates (Old New Year, Students' Day, Valentine's Day, Cosmonautics Day, Children's Day, Youth Day, Family Day, Flag Day, Knowledge Day, Elderly Day, Teachers' Day, Constitution Day) and military days (Special Operations Forces, Airborne, Aerospace Forces, Ground Forces, Signal troops, Missile troops and artillery, Strategic Missile Forces).
- Only days off are red in the calendar; memorable dates get ✨, military days 🎖. "Settings → Holidays" shows the kind, and any of them can be turned off.

## 0.44

- Settings → "Widgets" → "Background transparency": a slider from solid to text only, with a preview. Applies to both the Today and Calendar widgets.
- Task dots in the calendar are bigger and easier to see, in the tab and in the widget.

## 0.43

- The calendar widget lists the month's birthdays and holidays below the grid ("🎂 14 — Anya, 29"), nearest first, as many lines as fit.
- Widgets are laid out for the exact size reported by the launcher (Android 12+): on a small calendar widget 🎂 and marks are no longer clipped.
- The Today widget scales its font to its size and fits as many tasks as its height allows; resizing recalculates both.

## 0.42

- The Calendar widget scales its font to its size: on a big widget dates, marks, title and the "today" circle are larger, and resizing recalculates them.
- Birthdays no longer get an extra "!" in the widget or the calendar — they have their own 🎂.

## 0.41

- New "Calendar" widget: the month like in the Calendar tab — task and repeat dots, "!" for important, 🎂 birthdays, red holidays, today circled. ‹ › flip months, tapping a day opens it in Pin, "+" is quick add.
- Bottom bar labels shrink to fit: "Calendar" is no longer cut off on narrow screens.

## 0.40

- The person card shows the next birthday and age right under the date: "29 November, in 28 days · turns 51". The hint wraps to a second line when needed.

## 0.39

- Share people with birthdays: "People" → ⋮ → "Share people…" — tick who to send and pick a messenger, mail or Drive. A .vcf file goes out: name, relation, note, birthday and reminders (gifts stay with you).
- On the other phone open the file in Pin ("Open" / "Share → People in Pin") or use ⋮ → "Add from file…": see who's new, who gets a birthday added and who's already there; tick and "Add". Your own data is never overwritten. Contact app exports work too.

## 0.38

- Fixed doubled completions of tasks and habits after sync: an event coming back from the sync file was treated as new (the file stores time without milliseconds). Existing duplicates are removed automatically on launch, so the calendar and stats count each completion once again.

## 0.37

- Search in "People": the field at the top matches name, relation, note and gifts (case-insensitive).

## 0.36

- Redesigned update dialogs: "Checking…" with a spinner, "No updates" with an "Installed / On GitHub / Released" card and "What's new", "Couldn't check" with "Retry". The new-version offer shows "Current → New", file size and release notes.

## 0.35

- Update check: on launch (at most every 6 hours) Pin asks GitHub for a newer version and offers it with release notes. "Download" fetches the APK, "Skip" stops offering this version, "Later" asks again next time.
- Settings → "About": "Check for updates" and "Check now".

## 0.34

- Custom "remind before": the 🔔 chip opens a picker — on time, 5/15/30 minutes, an hour, 2 hours, a day, or "Custom…" with days, hours and minutes (up to a week).

## 0.33

- With "Summary" turned off in "Features", a "Habits" tab takes its place: the habit list with check-ins, "+ Habit" and the focus timer.

## 0.32

- Settings → "Features": turn off what you don't need — quick add, voice input, rolled-over review, "Soon", habits, lists, matrix, focus timer and the "People", "Plans", "Summary" tabs. Turning off only hides things: your data stays.

## 0.31

- Large system font no longer breaks the layout: bottom bar labels stay on one line, theme mode and "Description" labels don't wrap mid-word, matrix titles keep the count on the right, the quick-add hint gets an ellipsis.
- Habits in the calendar: one "🔥 … · habit done" row per day, without the reminder time or duplicates; dots under dates are for tasks only.

## 0.30

- Habit reminders: "🔔 Pick a time" in the habit card. The notification arrives on the habit's days only if it is not marked yet; "Done" marks it right from the notification.
- Ticked a task by accident? "Done: … · Undo" appears at the bottom.
- Completed tasks stay on "Today" until the end of the day (and in the matrix, struck through, with the tick removable), then go to the archive. "Completed archive →" link under the list.

## 0.29

- Plan descriptions get the same markdown toolbar as tasks (checkbox, bullet, heading, bold, italic, link) and a preview.
- Lists continue automatically: Enter after an item adds a new one with the same marker (empty checkbox, next number); Enter on an empty item ends the list. Works in all descriptions.
- In "Plans" sub-items expand right in the list and can be ticked without opening the plan.

## 0.28

- Task descriptions expand right in the list: a "▾ ☑ 1/3" (or "▾ description") button under the task. Tick sub-items and open links without opening the task. Works on "Today" and in "Calendar".
- Plan to task: after the date you pick the time right away (or "No time").

## 0.27

- The calendar shows importance: a red "!" under the date when the day has an important task; "❗" and an "important" label in the day list.

## 0.26

- Phone calendar in the "Calendar" tab: meetings and events appear next to tasks (a small square under the date) and in the day list. Tap opens the event in the calendar app.
- Turn on in Settings → "Phone calendar"; Pin only reads the calendar, never writes to it or stores events.

## 0.25

- Eisenhower matrix: the four-squares icon on "Today". Four boxes: "Do now", "Schedule", "Do quickly", "Postpone or drop".
- Urgent means due today, tomorrow or rolled over; important means high priority. The ☆/★ star moves a task between boxes, the checkbox completes it.
- Undated plans appear too: important ones go to "Schedule".

## 0.24

- Lists (projects): "Home", "Work", "Renovation", each with its own colour. Settings → "Lists": add, rename, recolour, delete (tasks stay).
- List picker in the editor; a coloured list label in task rows.
- List filter on "Today" and in "All entries".
- Quick add understands "@home": the task goes to that list, which is created if needed.
- Lists are stored in `lists/`, tasks get a `list` field (see FORMAT.md).

## 0.23

- Voice add: microphone in the quick-add line; Pin parses the date and time from what you say. Uses Android speech recognition, offline when possible.
- "Share → Task in Pin" from browsers, messengers and other apps: the title is the subject or first line, links go to the description.

## 0.22

- Focus timer (pomodoro): 25 minutes of work, 5 minutes break, every fourth — 15. Start from a task or from "Summary".
- Countdown in the notification and as a banner on "Today"; a signal at the end of work and break.
- Focus minutes in "Summary" and for Krepost (`focus` in the contract).

## 0.21

- Habits: daily or on chosen weekdays, tick on "Today", streak 🔥, best streak, 30-day rate and a year heatmap.
- New habits and the list are on the "Summary" tab; past week ticks are in the habit card.
- Krepost sees habits: new `habits` path in the contract and `habit` completions.

## 0.20

- Early reminders: 5, 15, 30 minutes or an hour before the task time (🔔 button in the editor).
- Reminder notifications have "+15 min", "+1 h", "Tomorrow" and "Done".

## 0.19

- "Review rolled-over": stuck tasks one by one — today, tomorrow, pick a date, already done, to plans (skip for repeats), delete.
- The review button is on "Today" above rolled-over tasks and in the morning summary.

## 0.18

- Search and "All entries" (magnifier on "Today"): by title, description, tags and people's names.
- Filters: open, overdue, no date, done; important; by type and by tag.

## 0.17

- Calendar: birthdays are marked with a cake 🎂, holidays with a red date like in a paper calendar; tasks, repeats and completed items are dots of different colours. A legend below explains the marks.
- The day list shows the age for birthdays.

## 0.16

- Date fields insert the dots automatically: type 05031996 and see 05.03.1996.
- Text fields start with a capital letter: titles, descriptions, notes, gifts, holidays.
- Tags are suggested in a drop-down list as you type.
- People: new "husband" category and custom categories ("+ Custom…"), which are then offered as buttons.

## 0.15

- After an update Pin shows once what is new in the version, with a link to the full history.

## 0.14

- Version history in settings: what changed in each release.

## 0.13

- "Soon" shows the date next to "tomorrow" and "the day after tomorrow".

## 0.12

- Google Drive without Google Cloud: keep everything in one Pin.zip file via the Google Drive app (Settings → Google Drive — as a file). Pin saves changes to it and pulls edits from another phone on open.
- Folder sync of .md files remains — it needs a one-time Google Cloud setup.

## 0.11

- Clear message when Google cannot find the Pin OAuth client (UNREGISTERED_ON_API_CONSOLE): what to check in Google Cloud.

## 0.10

- Themes like in SonnikToPower: light, dark or system; palettes Pin, Steel, Forest, Sunset, Amethyst, Graphite, Forge, Garrison and Wallpaper (Android 12+); black background for AMOLED.
- Choose in Settings → Appearance, with live palette swatches.

## 0.9

- Google Drive sync: a "Pin" folder of .md files (same as the export), in the background and on demand. Pin only sees its own files (drive.file scope).
- Conflicts: the newer edit wins, the losing version is kept as a copy in Pin/conflicts. Deletions are synced as marks.
- Connect in Settings → Google Drive. Requires Google Play services and a one-time Google Cloud setup (docs/DRIVE.md).

## 0.8

- "Today" home-screen widget: today's tasks (rolled-over first), event of the day, tap the circle to complete, "+" for quick add.
- One-line quick add on "Today" and from the widget: "завтра в 18 позвонить маме !", "в пятницу отчёт #работа", "12 ноября техосмотр", "через 3 дня полить цветы".

## 0.7

- Pin shares task numbers with Krepost: per-day summaries and a list of completions — no task titles or names.
- Only ecosystem apps signed with the same key can read them. See docs/CONTRACT.md.

## 0.5

- "Summary" tab: done of planned, on-time share, rollovers and misses, streak of days without debts (current and best).
- Chart for a week, a month (by day) and a year (by month): done vs. not done on its day.
- Breakdown by type and tag, list of the most "stuck" tasks.

## 0.4

- Markdown task description with preview: headings, lists, checkboxes, bold, italic, links, code.
- Checkboxes can be ticked right in the preview; the task list shows "☑ 2/5".
- Formatting bar: item, list, heading, bold, italic, link.
- Export everything to zip — an Obsidian-compatible folder of .md files; import from zip with merge (newer wins).
- Hand-edited files are read: unknown fields are kept, missing fields do not reset data.

## 0.3

- People: wife, friends, family — with birthday (year optional for age) and a note.
- Birthdays: reminders 7 and 1 day before (configurable) and a "Congratulate" task on the day; not rolled over for a year if missed.
- Holidays: built-in Russian ones (can be turned off) and custom dates such as a wedding anniversary.
- Gifts: idea → bought → given, price, link, occasion; "buy a gift" a week before if nothing is bought.
- Plans without exact date: someday, a month or a year; can be turned into a task.
- "Today" shows an events card with holidays and upcoming occasions; they are also in the morning summary.

## 0.2

- Recurring tasks: daily, every N days, on weekdays, monthly (date or last day), yearly.
- An unfinished occurrence rolls over until the next one; then the old one is closed as missed — no duplicates.
- Calendar: month view with dots for tasks, completions and upcoming occurrences; add a task to the selected day.
- Morning summary (08:00 by default) and time reminders with a "Done" button.
- Settings screen: day boundary, summary time, reminders, Android permissions.

## 0.1

- First version: one-time tasks with date, time, priority (low, normal, important), tags and description.
- "Today" screen: rolled-over tasks on top, today's tasks, completed and the next 7 days.
- An unfinished task moves to the next day by itself with a "rolled over N times" counter; missed days are caught up when the app is opened.
- Day boundary is 04:00, as in Krepost (Garnizon); configurable in settings.
- Completion and rollover journal — the basis for future statistics and Krepost bonuses.
- Signed with the shared ecosystem key.
