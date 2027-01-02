# Обязательные сценарии Pin

Перед изменением поведения добавляем воспроизведение ошибки, проверяем, что оно падает по ожидаемой причине, затем исправляем и повторяем. В таблицу вносим критичные случаи, которые нельзя тихо потерять при переименовании или фильтрации тестов. При переименовании обновляем строку в том же коммите. Остальные тесты продолжают идти штатно.

`gate.py` сверяет этот список с результатами JUnit сразу после соответствующего прогона. Имена относительны к `com.sonnik.pin`. Строки `shared` обязательны для обоих модулей, `windows` проверяются на Windows. Отдельные прогоны перечислены ниже.

| Прогон | Класс | Метод | Что защищаем |
|---|---|---|---|
| shared | engine.StatsTest | dayCacheFollowsEditsUndoAndTags | Дневные итоги после правок в прошлом, отмены и смены тегов |
| shared | engine.MdDocTest | utcSecondsAcrossEpochAndLargeYears | Формат дат до начала эпохи и за границами четырёхзначных лет |
| shared | engine.MdDocTest | journalShortRowsDoNotInheritCells | Короткая строка журнала не получает значения предыдущей |
| android | data.RepositoryTest | habitProjectionMatchesImportedTypesAndEarlierMark | Импортированные привычки и более ранняя отметка |
| android | ui.QuickAddFieldTest | enterUsesLatestTextBeforeNextFrame | Enter в кадре последней правки сохраняет всю строку |
| windows | desktop.QuickInputTest | enterUsesLatestTextBeforeNextFrame | Клавиша Enter сразу после последнего символа не обрезает задачу |
| android | ui.QuickAddFieldTest | tagsLoadOnlyWhileTypingHash | Подсказки тегов запрашиваются после ввода решётки |
| android | data.RepositoryTest | startupKeepsFirstJournalRowPerSecond | При запуске убираются только дубли по ключу журнала, сохраняется вся первая запись |
| windows | desktop.ParallaxTest | welcomeLoadsArtworkOnlyWhenAVisiblePaneNeedsIt | Приветствие и нулевая интенсивность не загружают панораму, при включении она появляется |
| android | ui.WallpaperParallaxTest | scrollPausesBackgroundThroughFling | Пауза движения фона до конца прокрутки |
| windows | desktop.ParallaxTest | scrollPausesBackgroundThroughFling | Пауза фона во время прокрутки |
| windows | desktop.ParallaxTest | wheelFreezesIntermediateFrameAndResumesTowardsLatestPointer | Прокрутка удерживает промежуточный кадр без скачка, затем фон следует за последним положением мыши |
| shared | data.TaskEditsTest | earlyBirthdayCompletion | Поздравление за два дня, защита следующего года и снятие отметки |
| shared | data.TaskEditsTest | birthdayLeadIncludesReminderAndLeapYear | Период раннего поздравления и 29 февраля |
| shared | data.MdFilesTest | mergedJournalUsesWholeSecondAndHonorsUndo | Слияние совпадающих отметок и их отмен с секундной точностью |
| android | data.RepositoryTest | earlyBirthdayKeepsCalendarDate | Отметка в декабре, день рождения в январе и отмена |
| android | data.RepositoryTest | dailyCountsMatchFullJournal | Дневные итоги Room совпадают с расчётом полного журнала |
| windows | desktop.EditsTest | earlyBirthdaySurvivesZip | Досрочное поздравление после повторного открытия архива |
| shared | data.MdFilesTest | zipBufferGrowthKeepsStreamingBytes | Архив в памяти и потоковая запись дают одинаковые байты при расширении буфера |
| shared | engine.MdDocTest | canonicalTimesKeepIsoPrecisionAndDateFallback | Даты Pin, смещения и доли секунды читаются без изменения времени |
| shared | engine.MdDocTest | simpleScalarsKeepYamlQuotingAndIndentedListSyntax | Кавычки и списки YAML сохраняют прежний смысл |
| android | data.RepositoryTest | sequentialExportKeepsJournalOrderAndIdenticalBytes | Последовательная выгрузка из базы сохраняет порядок журнала и байты архива |
| shared | data.MdFilesTest | uniquePathsForRepeatedIdPrefix | При совпадении названий и начала id все записи получают разные пути |
| shared | data.MdFilesTest | zipCountIncludesDirectoriesAndIgnoresSignatureInsideComment | Оглавление ZIP учитывает каталоги и комментарии |
| shared | data.MdFilesTest | cannotWriteUnreadableMarkdown | Экспорт не создаёт файл за пределом чтения |
| shared | engine.MdDocTest | journalWithLegacyColumnsAndOffset | Время, даты и старые столбцы журнала сохраняют смысл |
| android | sync.FileSyncEngineTest | missingLocalHeaderLeavesSharedFileIntact | Повреждён заголовок внутри архива, общий файл не заменяется |
| android | sync.FileSyncEngineTest | skippedAttachmentLeavesSharedFileIntact | Вложение сверх лимита не пропадает при замене архива |
| android | sync.FileSyncEngineTest | failedRescueCopyPreventsOverwrite | Ошибка аварийного копирования оставляет оригинал на месте |
| windows | desktop.PinDataTest | missingLocalHeaderBlocksReplacement | После неполного чтения запрещена запись поверх общего файла |
| windows | desktop.PinDataTest | crcFailureBeforeIntactRecordBlocksReplacement | Ошибка CRC в начале ZIP не уничтожает следующие записи |
| windows | desktop.PinDataTest | skippedAttachmentBlocksReplacement | При пропуске вложения запись не начинается |
| windows | desktop.PinDataTest | salvageKeepsLargeNote | При обрыве архива уцелеет целая заметка размером более 2 МБ |
| windows | desktop.PinDataTest | queuedWriteRescuesOtherDeviceAfterTruncation | В очереди своя правка, целые записи с другого устройства сохраняются |
| windows | desktop.PinStoreTest | repairPreservesPeopleAndListsWithoutTasks | Восстановление людей и списков без задач |
| windows | desktop.PinStoreTest | immediateReturnWhilePreviousCopyIsBlocked | При немедленном возврате последняя правка видна до окончания записи копии |
| windows | desktop.PinStoreTest | failedCopyAtSwitchCanBeRetriedWithoutTouchingNewProfile | При смене файла не теряем последнюю правку даже при сбое локальной копии |
| windows | desktop.PinStoreTest | packingErrorKeepsPreviousArchiveAndPendingEdit | При сбое упаковки видна ошибка, правка ждёт и прежний архив цел |
| windows | desktop.PinFileIoTest | intactCopyWinsOverStaleSidecarAndReadsLegacyFiles | Вложение из проверенной копии имеет приоритет, старый формат доступен |
| shared | engine.LogicalDayTest | repeatedHourDoesNotUndoDayChange | При повторном прохождении часа уже начавшийся день не откатывается |
| shared | engine.LogicalDayTest | springGapUsesTheSameBoundaryForSchedulingAndCounting | Весной будильник и определение дня используют одну границу |
| shared | engine.StatsTest | focusAndRemovedEventsDoNotStartTaskStreaks | Таймер и отменённые отметки не начинают серию без долгов |
| shared | engine.StatsTest | chartAndSummaryCountTheSameTasks | Состав столбца совпадает с планом, повтор тега не удваивает число задач |
| shared | ui.PlannerStatsTest | labelsFitAndKeepBothEnds | Даты не пересекаются и не выходят за границы графика при разном масштабе |
| shared | data.SettleTest | stuckTasksOnlyIncludeVisibleDebts | В «Самых зависших» нет выключенных, удалённых и будущих задач |
| shared | data.SettleTest | completedOccurrenceIsShownOnce | Один выполненный повтор даёт одну строку на экране «Сегодня» |
| shared | data.RecordEditsTest | habitShowsOnlyMarksWithinTrackedDays | Отметки привычки до начала и после сегодняшнего дня скрыты без удаления данных |
| android | data.RepositoryTest | statsKeepStreaksBeforeTheDetailWindow | Двухлетнее окно не обрезает длинную серию и сохраняет время событий |
| windows | desktop.PinStoreTest | expiredWritesDoNotAccumulateBehindBlockedFolder | Просроченные попытки записи не выполняются после восстановления связи |
| shared | engine.SupportInviteTest | onlyFourthActiveDayCanShowTheInvitation | Три разных дня знакомства, пропуски и повторные запуски, единственный показ |
| shared | engine.SupportInviteTest | laterWaitsForNextCalendarDateEvenAcrossNewYear | «Позже» переносит на следующую местную дату, в том числе через Новый год |
| android | ui.SupportInviteUiTest | laterSurvivesRestartThenNeverStopsReminders | Приглашение ждёт свободного окна, «Позже» и «Никогда» сохраняются после перезапуска |
| android | ui.SupportInviteUiTest | interruptionBeforeShowingDoesNotConsumeInvitation | Если за время паузы пользователь начал работу, показ откладывается |
| android | ui.SupportInviteUiTest | builtInHolidaysAndDeletedItemsDoNotStartTheCounter | Дни знакомства считаются только при наличии личных записей, людей или списков |
| android | ui.SupportInviteUiTest | githubStopsReminders | Ошибка открытия GitHub оставляет выбор, успешный переход закрывает приглашение |
| android | ui.SupportInviteUiTest | telegramStopsReminders | Переход в канал Pin отменяет дальнейшие приглашения |
| android | ui.SupportInviteUiTest | groupStopsReminders | При ошибке открытия группы можно повторить попытку, после перехода приглашение больше не появляется |
| android | ui.SupportInviteUiTest | settingsOnlySuppressAfterSuccessfulVisitToRepoOrChannel | Переход из настроек учитывается, чат и ошибка запуска браузера пропускаются |
| android | ui.SupportInviteUiTest | allActionsFitWithCatHeader | Заголовок с котом и все пять действий видны на экране 320 × 480 |
| windows | desktop.SupportInviteDesktopTest | onlyExplicitClicksOpenLinks | Кот виден справа от заголовка, щелчок по нему ничего не открывает, каждая ссылка срабатывает только по своей кнопке |
| windows | desktop.SupportInviteDesktopTest | smallWindow | Все пять кнопок работают без прокрутки в окне 320 × 480 |
| shared | data.NotebookTest | linksSurviveTaskPlanConversion | При переходе между задачами и планами ссылки работают в обе стороны, старое откладывание сбрасывается |
| shared | data.NotebookTest | undatedAndDisabledTasksKeepLocalChecks | У задач без даты и отключённых задач отметка в заметке остаётся локальной |
| shared | data.NotebookTest | searchIndexesFolderAndVisibleLabels | Общий поиск находит папку и подпись ссылки, скрытый адрес исключён |
| shared | data.AssignmentsTest | stableAssignmentsUseIdsAndKeepVisibleNames | Поручение относится к выбранному человеку даже при совпадении имён и знаках разметки |
| shared | data.RecordEditsTest | ambiguousRenameDoesNotGuessOwner | При переименовании тёзки не переписываются неоднозначные упоминания |
| shared | data.RecordEditsTest | staleGiftCannotOverwriteDeletion | Старая форма не воскрешает удалённый подарок |
| shared | data.RecordEditsTest | giftStatusStopsAtGiven | Щелчок по статусу не возвращает подаренное в идеи |
| android | data.RepositoryTest | deletedPersonRejectsLateEditsInRoom | Удалённая карточка не возвращается при запоздалой правке |
| android | data.RepositoryTest | renameOnlyReferencesInRoom | В коде и экранированных фрагментах имя не меняется |
| android | data.RepositoryTest | replanPreservesLinksAndResetsSnoozeInRoom | Сохранение плана в Room не разрывает ссылку и не возвращает старое уведомление |
| android | sync.SyncEngineTest | ambiguousPersonRenameOnDriveKeepsLiteralReferences | Переименование файла на Диске не приписывает старую ссылку одному из тёзок |
| windows | desktop.EditsTest | deletedOwnerIsNotReplacedByNamesake | После открытия архива поручения удалённого человека не переходят новой карточке |
| shared | data.NotebookTest | backlinksKeepPathsOccurrencesAndExactSection | Каждое вхождение с путём к разделу, без кода и удалённых заметок |
| shared | ui.PlannerLinkInputTest | selectionRejectsCodeMultilineAndExistingLinks | Выделение внутри кода и готовых ссылок не превращается во вложенную ссылку |
| android | ui.NotePreviewTest | selectedWordsLinkToAnotherNoteWithoutChangingLabel | Выделенная фраза сохраняется и открывает выбранную заметку |
| android | ui.NotePreviewTest | selectedDuplicateTitleOffersFoldersAndCancelKeepsText | Для одноимённых заметок видны папки, отмена сохраняет текст |
| windows | desktop.NotesPaneTest | selectedTextLinksFromToolbar | Кнопка связывает выделенное название с заметкой на узком и широком экране |
| shared | data.NotebookTest | backlinksSeparateHousesByFloorCount | Каждый адрес попадает в свою заметку без маркеров списка и служебной даты |
| android | ui.NotePreviewTest | backlinksShowAddressesAndJumpToTheSelectedHouse | Нажатие на адрес открывает исходный пункт в длинном разделе |
| android | ui.NotePreviewTest | backlinksOpenTheCorrectSubheading | Обратная ссылка открывает нужный из одноимённых подпунктов, назад возвращает к цели |
| windows | desktop.NotesPaneTest | backlinksHaveSeparateClickableRows | Каждый путь открывается мышью в отдельной строке на узком и широком экране |
| android | ui.NotePreviewTest | holdAndDragIntoNestedFolder | Перенос плитки во вложенную папку только после отпускания |
| android | ui.NotePreviewTest | currentFolderIsIgnoredAndUnfileKeepsNoteContents | Текущая папка не меняет запись, «Без папки» снимает путь, цвет и значок |
| android | ui.NotePreviewTest | dragScrollsFoldersAtTheEdge | Прокрутка списка под пальцем и перенос именно в подсвеченную папку |
| android | ui.NotePreviewTest | cancelledDragAndScrollDoNotMoveOrOpenNotes | Отмена перетаскивания, отпускание вне папок и обычная прокрутка |
| windows | desktop.NotesPaneTest | mouseDragMovesOnlyOnFolderInSidebarOrCompactPanel | Мышь в широком и узком окне, отмена вне папок и обычный щелчок |
| shared | data.NotebookTest | archivedTextHidesPinMetadataBeforeCuttingLinks | Подписи ссылок, номера строк и время отметки в архиве |
| shared | data.NotebookTest | purgeOnlyWhileStillInTrash | Защита восстановленной заметки от запоздалого подтверждения удаления |
| android | ui.NotePreviewTest | holdMoveArchiveRestoreAndConfirmDeletion | Удержание, перенос, архив, восстановление, отмена и подтверждение удаления |
| android | data.RepositoryTest | purgeNoteInRoomKeepsLinkedTaskAndBlocksReimport | Удаление в Room сохраняет задачу и блокирует повторный импорт |
| windows | desktop.NotesPaneTest | rightClickAndPinWithoutOpeningEditor | Щелчок правой кнопкой и закрепление через меню карточки |
| windows | desktop.NotesPaneTest | emptyFoldersMoveAndDeleteSurviveReopen | Пустые папки, перенос и удаление с повторным чтением файла |
| shared | data.NotebookTest | previewOnlyCompletesAnUnambiguousDatedTask | Связь галочки по id, повторы, несколько ссылок, блок кода, корзина и переносы строк Windows |
| android | ui.NotePreviewTest | sectionChecksOnlyItsOwnLineAndKeepsEmbedsReadOnly | Переключение касанием строки в разделе, сохранность соседних и встроенных пунктов |
| android | ui.NotePreviewTest | linkOpensTaskAndCheckboxStaysInPreview | Переход по ссылке и отметка задачи без выхода из заметки |
| android | data.RepositoryTest | previewCheckAndUndoUpdateAllLinkedNotesInRoom | Отметка из просмотра и отмена синхронно меняют задачу и две заметки в Room |
| windows | desktop.NotesPaneTest | clickChecklistInPreviewAndReopenFile | Щелчки по пункту и ссылке, повторное открытие архива и журнал выполнения |
| shared | data.PersonContactsTest | genderIsOptionalAndIndependentOfSpouseAndCategory | Пол, сброс, частичный импорт и выбор версии карточки |
| shared | data.ChatNotesTest | datedHistoryUsesOnlyMatchingCompletions | Даты событий и ссылки только на выполненные в этот день задачи |
| shared | data.ChatNotesTest | damagedMixedAndOversizedArchivesAreRejectedAsAWhole | Загрузка переписки не принимает архивы с чужими типами записей и повреждениями |
| shared | engine.HelpTopicTest | txtExampleAndChatPromptWorkInBothLanguages | Пример TXT из справки читается на обоих языках, в запросе присутствует формат пакета |
| android | ui.ChatNotesUiTest | previewBeforeSavingAndLocalLinksOnlyAfterSelection | Копирование только запроса, отмена предпросмотра, явный выбор ссылок |
| android | ui.ChatNotesUiTest | peopleExampleCopiesOnlyTwoLines | Кнопка в справке копирует только строки для TXT |
| android | data.RepositoryTest | chatNotesInRoomKeepLocalChanges | Повторный импорт переписки сохраняет правки и удаления |
| windows | desktop.NotesPaneTest | chatNotesJoinCurrentFileOnce | Заметки добавляются в текущий файл один раз и переживают повторное открытие |
| shared | data.NotebookTest | suggestOtherNotesBeforeTasksEvenWhenManyMatch | Другие заметки видны даже при множестве похожих дел |
| shared | ui.PlannerLinkInputTest | editingTheLabelKeepsTheAddressHidden | Ввод, выделение и очистка подписи без показа адреса и изменения цели |
| shared | ui.PlannerLinkInputTest | legacyLinkShowsTitleWithoutLeakingId | Старые ссылки без подписи используют название вместо UUID |
| android | ui.NotePreviewTest | editLinkLabelAndOpenOriginalNote | После изменения подписи в редакторе ссылка открывает исходную заметку |
| shared | ui.PlannerLinkInputTest | closingBracketsAndCursorSurviveTypingPickingAndDeleting | Скобки без дублирования при ручном вводе и выборе подсказки |
| shared | ui.PlannerLinkInputTest | buttonWrapsSelectionAndCodeIsLeftAlone | Выделение текста, экранирование и блоки кода |
| shared | data.NotebookTest | outlineKeepsWindowsOffsetsAndDuplicateHeadings | Оглавление, повтор заголовков и переносы строк Windows |
| shared | data.NotebookTest | bodySearchUsesVisibleWordsAndPrioritizesTitles | Поиск по содержимому и подписям без внутренних адресов |
| shared | data.NotebookTest | searchFollowsLinkLabelsAcrossSnapshots | Список и быстрый переход видят переименование цели ссылки и скрытие тегов |
| shared | data.NotebookTest | relatedKeepsGraphOrderAndBacklinkFilters | Источники идут в порядке графа, повторные упоминания и фильтры карточки не теряются |
| shared | data.NotebookTest | autosavePreservesHistoryAndConcurrentMetadata | Автосохранение сохраняет историю и параллельный перенос заметки в папку |
| shared | data.NotebookTest | searchBeyondCacheAndExcerptAfterRename | Поиск за пределами кэша и обновление фрагмента карточки после переименования |
| shared | data.MdFilesTest | archiveReusesBufferWithoutMixingEntries | Распаковка на границе размера, пропуск большого файла и следующий пустой файл |
| android | data.RepositoryTest | unchangedNoteDoesNotNotifyObserversAgain | Сохранение неизменённой заметки не вызывает повторное обновление |
| android | ui.NotePreviewTest | longPersonHistoryCanOpenLastReference | Переход по сотому упоминанию в карточке человека |
| windows | desktop.NotesPaneTest | longPersonHistoryScrollsWithMouse | Колесо мыши прокручивает список до последнего упоминания |
| android | ui.NotePreviewTest | largeFindCounterKeepsQueryAndNavigation | При шрифте 200 % счётчик 1200/1200 оставляет доступными ввод, переход к началу и закрытие поиска |
| android | ui.ScreenGuardsTest | fixes | Длинное имя вложения не вытесняет кнопку удаления, отмена сохраняет файл |
| android | ui.TodayLookTest | longHabitListOpensLastRow | На ширине 320 dp последняя из ста привычек создаётся при прокрутке, обе крайние карточки доступны |
| android | ui.TodayLookTest | largeTextKeepsCardActionsAndDayTargets | На ширине 320 dp при шрифте 200 % видны заголовок и правка, нажатие меняет выбранный день или переключатель один раз |
| android | ui.NotePreviewTest | personHistoryFilterWithLargeText | На ширине 320 dp при шрифте 200 % подпись фильтра видна целиком, после переключения открываются 33-я и 32-я строки |
| windows | desktop.NotesPaneTest | personHistoryWheelAfterFilterChange | В окне 320 × 480 колесо и щелчок достигают последней строки при переходе с 32 упоминаний на 33 и обратно |
| shared | data.NotebookTest | suggestionsKeepPrefixOrderAndLateMatches | Подсказки ссылок учитывают точное начало названия после первых 12 совпадений |
| shared | engine.SearchTest | mixedResultsKeepRelevanceDatesAndStableTies | Поиск сохраняет приоритет названия, порядок по дате и порядок равных совпадений |
| windows | desktop.EditsTest | togglingTaskPreservesOrderAndOtherEvents | Отметка задачи и её снятие сохраняют соседние строки и события журнала |
| shared | data.NotebookTest | personReferencesCountEveryItemInOneNote | Несколько предметов в одной заметке дают отдельные ссылки на человека |
| shared | data.NotebookTest | printLayoutKeepsVisibleLabelsChecksAndLongLines | Печать сохраняет подписи, галочки и длинные строки |
| android | ui.NotePreviewTest | personHistoryFiltersAreIndependent | В карточке фильтры задач и архива независимы, обновляют счётчики и список связей |
| windows | desktop.NotesPaneTest | personHistoryOnNarrowWindow | В окне 320 × 480 оба фильтра меняют доступные переходы |
| android | ui.NotePreviewTest | peopleLinksOpenIndividualLines | Ссылки в карточке человека открывают строки имущества |
| android | ui.NotePreviewTest | androidPrintReflowsAndDrawsSelectedPages | Выбор страниц и смена ориентации бумаги |
| windows | desktop.TaskPrinterTest | notePreviewAndPrintHaveTheSamePages | Предпросмотр и принтер используют одинаковые страницы |
| shared | data.NotebookTest | quickSwitchPrioritizesTitleAndSkipsArchivedAndTrashed | Быстрый переход по названию, старому имени и папке |
| shared | data.NotebookTest | windowsClipboardKeepsLinkOffsets | Позиции ссылок после переноса строк Windows |
| shared | data.NotebookTest | sectionSkipsFencedHeadingsAndHashesInText | Ссылка на раздел пропускает блоки кода и теги |
| shared | data.NotebookTest | partialMarkdownEditRetainsArchivedStateAndRevisions | Короткая шапка сохраняет архив и историю, полная снимает флаги |
| shared | data.NotebookTest | shortNoteSurvivesReassignment | Смена ответственного сохраняет короткую ссылку на заметку |
| windows | desktop.PinStoreTest | lastNoteEditBeforeExitAndProfileSwitch | Последняя правка перед выходом и сменой файла |
| windows | desktop.PinStoreTest | localCopyKeepsEditRequestedWhilePreviousWriteStops | Новая правка попадает в локальную копию при завершении предыдущей записи, даже если общий файл недоступен |
| android | data.RepositoryTest | archivedNoteReflectsTaskAndUndoInRoom | Выполнение связанной задачи и отмена при архивации заметки |
| ui | ui.TabStateTest | notePauseThenFollowSuggestionAndBacklink | Пауза редактора, вставка ссылки из подсказок, переход туда и обратно |
| ui | ui.TabStateTest | systemBackRetracesNoteLinks | Системная кнопка «Назад» проходит две ссылки в обратном порядке и лишь затем открывает список, даже если заметки появились после открытия вкладки |
| android | ui.NotePreviewTest | backRestoresLinkedSectionAfterTabReopens | После повторного открытия вкладки системная кнопка возвращает в исходный раздел заметки |
| ui | ui.TabStateTest | notesRespectSystemBars | Шапки списка заметок, графа и редактора не заходят под строку состояния и вырез Android |
| shared | ui.PlannerNoteGraphLayoutTest | overviewFits308NodesAndSeparatesNeighbours | На карте из 308 узлов видны все точки, связанные записи сближаются, попадания по узлам совпадают с рисунком |
| shared | ui.PlannerNoteGraphLayoutTest | crowdedLabelsNeverCoverNodesOrOtherLabels | Подписи графа помещаются в окно и не закрывают точки и друг друга |
| shared | data.NotebookTest | simultaneousFolderMovesCanBeResolved | Выбор папки при одновременном переносе заметки |
| shared | data.NotebookTest | linkedCheckReflectsDoneUndoAndOrdinaryCheckIsLocal | Связь галочки с выполнением задачи и отменой |
| shared | data.NotebookTest | archiveTrashRestoreAndHistorySurviveSync | Архив и корзина сохраняют папку, историю, вложения и неизвестные поля |
| shared | data.NotebookTest | parallelArchiveKeepsBodyAndConflictOffersBothEdits | Архивирование при параллельной правке заметки |
| shared | data.NotebookTest | linksAreTypedAndPeopleKeepAssignments | Одноимённые документы и поручения |
| windows | desktop.NotesPaneTest | compactLinksKeepEveryVisibleCursorPosition | Положение курсора при компактном показе адресов ссылок |
| windows | desktop.NotesPaneTest | quickSwitchShortcutAndSidebarCreation | Быстрый переход, создание шаблона и режим чтения |
| windows | desktop.NotesPaneTest | fullWidthNoteKeepsDraftAndRestoresPanels | Кнопка и F11 скрывают панели, черновик и курсор сохраняются, выход к списку возвращает навигацию |
| shared | ui.PlannerLinkInputTest | noteFindOrdersVisibleMatchesAndWraps | Поиск в заметке учитывает порядок строк и ячеек, одинаково находит «ё» и «е» и переходит по кругу |
| shared | ui.PlannerLinkInputTest | flushKeepsTypingDuringSave | Новая правка во время сохранения остаётся в черновике и записывается один раз |
| android | ui.NotePreviewTest | autosaveWaitsForPauseAfterLastEdit | Короткие паузы при вводе не вызывают запись, через 800 мс после последней правки сохраняется один черновик |
| android | ui.NotePreviewTest | findInNoteFollowsVisibleMatchesOnly | Переход к совпадению в таблице и обратно, без скрытых адресов и текста встроенной заметки |
| android | ui.NotePreviewTest | findInDraftKeepsLinkAndMovesCaret | Поиск выделенной подписи через меню на узком экране, возврат к правке в найденном месте |
| windows | desktop.NotesPaneTest | findInNoteWithKeyboard | Ctrl+F, Enter, Shift+Enter и Esc в просмотре и при редактировании, правка в найденном месте |
| windows | desktop.NotesPaneTest | commitAndCheckFromWindows | Задача из заметки, её выполнение и отмена |
| windows | desktop.NotesPaneTest | previewAfterTypingInLongNote | Просмотр длинной заметки сразу после ввода, повторная правка через Ctrl+E и проверка текста после открытия архива |
| android | ui.NotePreviewTest | previewKeepsLastEditInLongNote | Последние символы в просмотре длинной заметки и фокус при возврате к правке |
| windows | desktop.NotesPaneTest | multilineTableHasContinuousGrid | Непрерывные границы и один разделитель между строками таблицы с переносами текста при двух ширинах окна |
| android | ui.NotePreviewTest | wideTableScrollsTogetherAndKeepsTaskLine | Заголовок прокручивается вместе со строками. Галочка под таблицей меняет только свою строку |
| ui | ui.TabStateTest | jumpToHeadingAndReturnFromProperties | Оглавление длинной заметки и возврат из свойств |
| ui | ui.TabStateTest | notesArchiveAndRestore | Заметка, предпросмотр, архив и возврат |
| shared | engine.HelpTopicTest | allTopicsAreLocalized | Справка на обоих языках с учётом платформы |
| android | ui.EditorDraftTest | helpKeepsDraftAndOpensCalendarFromIndex | Справка и оглавление поверх незаписанного черновика |
| windows | desktop.WindowHelpTest | contextAndF1 | Выбор статьи и F1 в активном окне |
| windows | desktop.WindowHelpTest | helpStaysAtTopRight | Кнопка справки справа сверху в главном окне, в том числе рядом с уведомлением |
| shared | data.TaskMergeTest | clonedWriterRetainsBothTitlesAndResolutionSurvivesReplay | Совпадение автора, номера и времени правки |
| shared | data.TaskMergeTest | equalRecordTimesKeepVariantsAndUserChoiceAcrossArchives | Выбор версии человека и списка |
| shared | data.TaskMergeTest | snoozeFollowsScheduleNotTitle | Сброс отсрочки при смене расписания |
| shared | engine.RemindersTest | explicitUntimedRemindersFollowLocalTimeAndAdvance | Выбранное время отсчёта и напоминание за три дня |
| shared | data.TaskEditsTest | untimedTasksStaySilentUntilAnExplicitReminder | Старые и новые задачи без неявного уведомления |
| android | ui.EditorDraftTest | untimedEditorOffersThreeDaysAndCancelDoesNotOptIn | Выбор и отмена напоминания без времени |
| android | ui.EditorDraftTest | nextNoticeFollowsUntimedSettingWithoutChangingTask | Смена часа ближайшего напоминания на экране «Сегодня» |
| android | notify.NotifierTest | untimedThreeDaysUsesSettingWithoutNotifyingOtherTasks | Показ и снятие уведомления Android |
| windows | desktop.DesktopEnglishTextTest | calendarDatesFollowPinLanguage | Названия месяцев и дней недели при английском языке Windows |
| windows | desktop.EditsTest | untimedReminderWorksThroughZipAndUsesWindowsClock | Локальное время Windows после обмена архивами |
| shared | engine.RemindersTest | sameInstantSnoozePreservesOtherTasksAndLaterReminders | Один сигнал при совпадении моментов |
| shared | engine.UpdatesTest | localizedNotesPreserveOlderReleasesAndSkipSharedFooter | Язык примечаний выпуска |
| android | data.RepositoryTest | importKeepsExactTimesChoicesAndLocalSnoozeOnlyForSameSchedule | Обмен с Room и повторный импорт после выбора |
| windows | desktop.EditsTest | queuedAlertDoesNotDuplicateOrResurrectAnAlarm | Сверка очереди карточек с текущим расписанием |
| windows | desktop.EditsTest | sameSecondEditsOfPeopleAndListsKeepLatestThroughZip | Точность времени в ZIP и замена облачного файла |
| windows | desktop.EditsTest | deletingTargetsDuringOfflineEditDetachesOnlyDeletedReferences | Удаление человека и списка во время правки задачи |
| shared | data.TaskEditsTest | moveWithOptionalReasonKeepsCommentsAndSupportsUndo | Перенос срока с причиной и без неё, сохранность комментариев и отмена |
| shared | data.TaskEditsTest | reviewStoresOneReasonAndShowsOnlyMovesOfThisOccurrence | История и причины переноса без дублей |
| android | data.RepositoryTest | reviewReasonSavedWithDecisionAndRevertedWithUndo | Сохранение и отмена решения в Room |
| android | ui.TodayLookTest | reviewReasonsInlineAndNextCardIsBlank | Раскрытие истории и сброс поля разбора |
| windows | desktop.ReviewGuardTest | reviewReasonTypedInCardAppliesOnce | Ввод в карточке и перенос одним нажатием |
| windows | desktop.EditsTest | reviewFromUnsettledArchiveKeepsReasonAndUndo | Ночной перенос, архив и отмена |
| android | data.RepositoryTest | moveAndReasonAreAtomicAndUndoable | Срок и причина в одной транзакции |
| windows | desktop.EditsTest | tomorrowScopePersistsInArchive | Перенос повтора или серии с причиной в архиве |
| shared | data.TaskMergeTest | independentEditsInEitherOrderAndClockSkew | Независимые правки двух устройств |
| shared | data.TaskMergeTest | sameSecondTwoFieldsResolveSeparatelyAndReplayOldFile | Повторное чтение конфликта |
| shared | engine.ChangelogTest | настоящий журнал начинается с текущей версии | Обе локали и версия |
| shared | ui.PaletteContrastTest | readableControls | Контраст текста, меток и кнопок |
| android | data.MigrationTest | миграция 1 → 23 | Открытие старой базы с данными и настройками |
| android | data.RepositoryTest | tomorrowOnCompletedTaskRequiresExplicitReopen | Перенос выполненной задачи |
| android | sync.FileSyncEngineTest | offlineFieldEditsAndResolutionRoundTrip | Сохранение выбора при конфликте |
| android | ecosystem.PinProviderTest | семьи требуют отдельного согласия, отзыв и отключение двора скрывают пары | Приватность двора |
| android | ui.TodayLookTest | todayActionsMatrix | Дата без обрезки, контраст справки справа вверху и касание кнопки добавления |
| android | ui.TodayLookTest | tasksScrollBehindAddButtonAndLastItemStaysClear | Список виден за кнопкой, последняя строка доступна |
| android | ui.TodayLookTest | addButtonsUseTodayStyleAcrossTabs | Одинаковые кнопки добавления во вкладках |
| android | ui.TodayLookTest | motionModesAreAccessibleAndRemembered | Сохранение выбора режима анимации |
| android | ui.TodayLookTest | importantRowKeepsStaticBorderWithoutMotionAndLosesItOnCheck | Отключение анимации важной задачи |
| android | ui.NarrowDialogsTest | действия окна обновления в альбомной ориентации видны при каждом состоянии загрузки | Действия при нехватке высоты |
| windows | desktop.ParallaxTest | mouseAndScrollReuseArtworkUntilThemeChanges | Фон при движении мыши и прокрутке, обновление при смене оформления |
| windows | desktop.MotionTest | fullMotionRequiresVisiblePaneAndFocusedWindow | Остановка фоновых эффектов в скрытых окнах и вкладках |
| windows | desktop.VisualMatrixTest | momentStatsWithGroupsFitBothLayouts | Важные даты с группами отображаются и открываются при ширине 320 и 900 |
| windows | desktop.VisualMatrixTest | narrowImportKeepsPrimaryAction | При ширине 320 и 680 кнопка импорта видна и передаёт выбранных людей один раз |
| windows | desktop.VisualMatrixTest | longFileNameLeavesRemoveAndConfirmation | Длинное имя файла оставляет доступными снятие вложения и подтверждение |
| windows | desktop.VisualMatrixTest | todayActions | Доступность кнопки мышью |
| windows | desktop.AlertWindowTest | у стопки прозрачные поля и доступные кнопки даже у последней двухстрочной задачи | Доступность действий в уведомлениях |
| windows | desktop.SoftDepthTest | в напоминании читаются заголовок, основной текст и все кнопки | Контраст кнопок уведомления |
| windows | desktop.PaneLayoutTest | Tab в узком окне задачи идёт через ответственного к тегам и обратно | Работа с клавиатуры |
| windows | desktop.EditorTagsTest | выбор тегов открывается, применяется по Готово и отменяется щелчком мимо | Сбой выбора тегов, YuyW |
| windows | desktop.CalendarDragTest | moveDialogAcceptsKeyboardInputInShortWindow | Ввод причины переноса и отмена в низком окне |
| windows | desktop.CalendarDragTest | мышь переносит заголовок и карточку между годами, обычный щелчок открывает и не переносит | Перенос мышью |
| windows | desktop.PortableTest | settingsAndOfflineEditsFollowAMovedFolder | Перенос профиля и вложения |
| windows | desktop.PortableTest | zipUpdateRequiresPublishedAssetFromThisRelease | Обновление из ZIP |
| ui | ui.PersonTasksTest | phoneInPeopleListOpensPerson | Номер виден в списке людей на узком экране, нажатие открывает нужную карточку |
| ui | ui.PersonTasksTest | personCardEditInPlace | На ширине 320 карточка открывается без пустых полей и переключается в редактирование на месте |
| windows | desktop.NotesPaneTest | personCardEditInPlace | После перехода из просмотра в редактор новое имя сохраняется вместе с прежним телефоном |
| ui | ui.PersonTasksTest | задачи человека — слои над карточкой, разделы как на «Сегодня», назад — уровень за уровнем | Карточка человека и переход назад |
| ui | ui.EntryListTest | birthdayFromUpcoming | Галочка поздравления за два дня сохраняется после завершения анимации |
| ui | ui.EntryListTest | тег и список в строке открывают свои задачи — слоями, назад — уровень за уровнем | Списки и теги |
| ui | ui.SearchRowsTest | задачи в поиске — строками «Сегодня», план — прежней строкой результата | Строки в поиске |
| ui | ui.QuadrantDayTest | заголовок поля матрицы и строка «Задачи» в панели дня открывают списки строк «Сегодня» | Открытие задач дня |
| ui | ui.LaunchIntentTest | экран из Intent открывается один раз за запуск — поворот его не повторяет | Защита от повторного открытия |
| ui | ui.TabStateTest | план открывается целым экраном с полями той же ширины, что у задачи | Полноэкранный редактор плана |
| ui | ui.UndoBarsTest | плашки отмены — «Отменить» и «Вернуть» исполняются, новая заменяет прежнюю, истёкшая снимает запрос | Отмена и возврат |
| ui | ui.CommentsTest | комментарии в строке задачи — чип, список, подпись пункта и удаление | Удаление комментария |
| ui | ui.EnglishUiTest | на каждой вкладке и в настройках — ни одной русской надписи, кроме данных | Переводы разделов |
| ui | ui.EnglishUiTest | compareTaskVersionsDeferThenChooseFromToday | Отложенный выбор версии задачи |
| exchange | data.ArchiveExchangeTest | phoneArchive | Импорт файла Windows в Room |
| exchange | desktop.ArchiveExchangeTest | desktopArchive | Импорт файла Room в PinData |

Проверку обновления подписанного APK выполняет `.github/emulator/launch.sh`. Перенос готовой программы между папками и сохранность ярлыков MSI проверяют `desktop/windows/Test-Portable.ps1` и `Test-ShortcutUpgrade.ps1`. Оба сценария проверяют русские календарные данные в поставляемой среде Java через `Test-RussianLocale.ps1`. Их сбои прерывают сборку независимо от JUnit.
