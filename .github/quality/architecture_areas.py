"""Пары экранов и проверки, которые нельзя вывести только из вызовов Kotlin.

Имена файлов без .kt. Экраны и тесты сами входят в область.
Одинаковые имена тестов на двух платформах означают оба файла.
"""
from typing import NamedTuple


class Area(NamedTuple):
    name: str
    sources: str
    android: str
    windows: str
    tests: str


AREAS = (
    Area("Заметки, дневник и связи",
         "Notebook ChatNotes PlannerChatNotes Documents PlannerNoteEditor PlannerNoteGraph PlannerNoteGraphLayout PlannerNoteList PlannerNotePreview PlannerNoteSwitch PlannerNoteTools PlannerNotes EnNotes NoteWidget QuickNote",
         "TabScreens MarkdownField CalendarScreen", "MainWindow EditorFields Calendar",
         "NotebookTest ChatNotesTest ChatNotesUiTest NotesPaneTest PlannerNoteGraphLayoutTest TabStateTest ArchiveExchangeTest"),
    Area("Анимации и сводка дня",
         "PlannerMotion PlannerCompletion PlannerLiveBackdrop PlannerPanther PlannerOptions "
         "PlannerPriority PlannerToday PlannerDate TodayBoard MomentCards TodayParts",
         "TodayScreen AppearanceSection", "Today TaskCard AppearancePane",
         "TodayLookTest MotionTest VisualMatrixTest TodayBoardTest"),
    Area("Темы и масштаб",
         "Palettes PinStyle SoftDepth PlannerAppearance PlannerStyle PlannerHacker PlannerWallpaper "
         "PlannerArtwork PlannerCity PlannerButtons Illustrations UiScale PaletteTypography Theme DesktopTypography "
         "NightMode Icons LauncherIcon DesktopUi",
         "AppearanceSection TodayScreen", "AppearancePane Today",
         "ThemeSettingsTest PaletteContrastTest SoftDepthTest TextStabilityTest VisualMatrixTest TodayLookTest "
         "AppearancePaneTest LauncherIconTest CityTest"),
    Area("Задачи, теги и ответственные",
         "TaskEdits Change Assignments Tags PlannerTags PlannerTasks Inputs QuickEdit EditorFields Model "
         "AddButtons AssignmentsUi Actions UndoBars",
         "EditorScreen TaskListScreen TodayScreen", "Editor TaskCard TaskLists Today",
         "TaskEditsTest AssignmentsTest TagsTest EditorTagsTest EditorDraftTest PaneLayoutTest EntryListTest "
         "UndoBarsTest TaskCardHeightTest EditorRulesTest ChecklistMergeTest"),
    Area("Календарь и перенос",
         "Rollover RolloverWorker Recurrence LogicalDay MonthMarks CalendarDrag PlannerDateEdit RepeatDialog",
         "CalendarScreen TodayScreen", "Calendar Today",
         "CalendarDragTest MonthMarksTest RolloverTest RecurrenceTest RepositoryTest QuadrantDayTest "
         "RecurringRolloverTest LogicalDayTest EditorOvernightTest DayEventTest"),
    Area("Синхронизация и конфликты",
         "TaskMerge RecordMerge ArchiveImport ArchiveWrite Repository Edits SyncEngine SyncWorker FileSync DriveStore Store PinData SyncConflicts",
         "TodayScreen AppRoot SettingsScreen", "MainWindow SettingsPane",
         "TaskMergeTest FileSyncEngineTest PinStoreTest EditsTest EnglishUiTest ArchiveExchangeTest "
         "SyncEngineTest PinDataTest SharedFileStoreTest"),
    Area("Архив и переносимость данных",
         "MdFiles Archive Entities Database AesZip SecretArchive SecretStore SharedFilePassword "
         "ArchiveImport ArchiveWrite ImportEdits MdDoc IcsExport DriveAuth DriveLogin DriveRest KeystoreSecretStore Import ImportCsv ImportPhrases Ics",
         "ImportUi SharedFilePasswordDialog", "ImportExport SettingsPane",
         "MigrationTest ArchiveExchangeTest MdFilesTest SecretArchiveTest FileSyncSecretTest PinFileIoTest "
         "ImportTest ImportEditsTest ArchiveFilesTest ImportUiTest ImportExportTest AesZipTest MdDocTest IcsTest"),
    Area("Люди, семьи и дни рождения",
         "RecordMerge RecordEdits ContactFields PersonContacts Occasions PeopleFile BirthdayText VCard PeopleShare PeopleFiles",
         "PeopleScreen PersonTasksScreen", "People PeoplePicker",
         "RecordEditsTest PersonContactsTest PeoplePickerTest SpouseSearchTest PersonTasksTest PinProviderTest "
         "BirthdayTextTest PeopleFileTest VCardTest OccasionsTest"),
    Area("Крепость и доступ ко двору",
         "EcosystemContract PinProvider", "SettingsScreen", "",
         "PinProviderTest BackupRulesTest"),
    Area("Привычки и статистика",
         "PlannerHabits PlannerStats Stats", "HabitsUi StatsScreen", "Habits Insights",
         "HabitsTest StatsTest MotionTest HabitRemindersTest"),
    Area("Планы", "", "PlansScreen", "Plans", "RecordEditsTest TabStateTest PaneLayoutTest"),
    Area("Описание и комментарии",
         "Markdown MarkdownField MarkdownView HistoryBlock", "CommentsUi EditorScreen", "Comments Editor",
         "MarkdownTest MarkdownContinueTest CommentsTest BodyFieldTest"),
    Area("Уведомления", "Reminders AlarmReceiver Notifier Services",
         "SettingsScreen", "Alerts", "RemindersTest AlertWindowTest SoftDepthTest AlertsSnoozeTest"),
    Area("Обновление и Portable",
         "Updater Portable Updates UpdateChecker WindowsAppId Changelog BuildConfigInfo",
         "UpdateUi ChangelogScreen", "UpdateBanner", "PortableTest UpdateFlowTest UpdaterTest WindowsAppIdTest "
         "NarrowDialogsTest ChangelogTest UpdatesTest DistributionTest"),
    Area("Виджеты", "WidgetColors WidgetLook WidgetSizes CalendarArtwork",
         "CalendarWidget TodayWidget CalendarArtworkSettings", "",
         "CalendarArtworkTest WidgetColorsTest WidgetLaunchTest WidgetLinesTest WidgetQueueTest"),
    Area("Поиск и обзор", "Search", "AllEntriesScreen ReviewScreen", "SearchReview",
         "SearchTest SearchRowsTest SearchFiltersTest ReviewGuardTest"),
    Area("Быстрый ввод", "QuickAdd", "TodayScreen", "Today",
         "QuickAddTest QuickAddEnglishTest QuickAddFieldTest"),
    Area("Списки", "EntryLists Lists", "ListsUi TaskListScreen", "TaskLists SettingsFields",
         "EntryListTest ListsTest"),
    Area("Вложения", "Attachments", "AttachmentsUi", "EditorFields TaskCard",
         "AttachmentsTest PinFileIoTest ArchiveExchangeTest"),
    Area("Фокус и матрица", "Focus FocusController Matrix PlannerFocusLayout",
         "FocusScreen MatrixScreen", "Insights", "FocusTest FocusRestoreTest MatrixTest"),
    Area("Памятные даты и праздники", "Moments Holidays",
         "MomentsScreen HolidaysScreen", "Moments SettingsPane", "MomentsTest OccasionsTest"),
    Area("Системный календарь", "PhoneCalendar PhoneEvents", "CalendarScreen", "", "PhoneEventsTest"),
    Area("Настройки и обратная связь", "Feedback Features Prefs",
         "FeedbackSection FeaturesUi SettingsScreen", "SettingsPane SettingsFields FeedbackSection",
         "FeaturesTest FeedbackTest SettingsGapsTest ToggleSpotTest"),
    Area("Запуск и навигация", "MainActivity PinApp PinViewModel Main Quit MemoryTrim TitleBar",
         "AppRoot TabScreens", "MainWindow Welcome",
         "MainWindowTest LaunchIntentTest LaunchRequestTest TabStateTest WindowShowTest QuitTest MemoryTrimTest"),
    Area("Защита приложения", "AppLock", "AppLock", "", "AppLockTest BackupRulesTest"),
    Area("Сбои", "CrashGuard CrashReport", "CrashActivity", "", "CrashReportTest CrashActivityTest"),
    Area("Печать", "Printout", "", "TaskPrinter", "PrintoutTest TaskPrinterTest"),
    Area("История и отправка", "History ShareText", "CommentsUi", "Comments", "HistoryTest ShareTextTest"),
    Area("Переводы и форматы",
         "Lang RuText DateText En EnContacts EnDesktop1 EnDesktop2 EnDesktop3 EnEngine EnFeedback EnImport EnImportDesktop "
         "EnImportPhone EnPhone1 EnPhone2 EnPlanner EnSecurity EnSync EnText",
         "SettingsScreen", "SettingsPane",
         "LocalizationTest LangFormatTest RuTextTest UiLanguageTest DesktopEnglishTextTest CoreTextsEnglishTest"),
)
