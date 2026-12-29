package com.sonnik.pin.desktop

import androidx.compose.runtime.CompositionLocalProvider
import com.sonnik.pin.data.Documents
import com.sonnik.pin.ui.DocumentAccess
import com.sonnik.pin.ui.LocalDocuments
import com.sonnik.pin.ui.LocalNotes
import com.sonnik.pin.ui.NoteNavigation
import com.sonnik.pin.ui.NotesPane
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.ui.ThemePalette

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.JournalEntity
import com.sonnik.pin.data.JournalEvent
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.MdDoc
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.ui.HistoryBlock
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Снимки окна программы для Windows (SCREENSHOTS=1, как у телефона) — в app/build/screenshots; в CI при ручном запуске они переходят в docs/screenshots. */
class ScreenshotTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    /** Момент дня [daysAgo] назад в часах устройства — момент выполнения задачи и отметок подпунктов на снимках. */
    private fun at(hour: Int, minute: Int, daysAgo: Long = 0): Long =
        LocalDate.ofEpochDay(today - daysAgo).atTime(hour, minute).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Момент отметки подпункта в конце строки — как его пишет правило сохранения. */
    private fun mark(hour: Int, minute: Int, daysAgo: Long = 0): String = " ✅ " + MdDoc.formatInstant(at(hour, minute, daysAgo))

    private fun e(id: String, title: String, day: Long?, type: EntryType = EntryType.ONE_TIME) =
        EntryEntity(id = id, type = type.name, title = title, dueDay = day, originalDay = day, createdAt = t0 + id.hashCode(), updatedAt = t0)

    private val data = PinData(
        entries = listOf(
            e("1", "Отправить отчёт по серверам", today).copy(originalDay = today - 3, rollovers = 3, priority = Priority.HIGH.level, listId = "lw", tags = "работа",
                body = "- [x] собрать логи${mark(8, 40)}\n- [ ] свести таблицу\n\nСсылка: https://example.com/report"),
            e("2", "Записаться к стоматологу", today).copy(originalDay = today - 1, rollovers = 1),
            e("3", "Созвон с поставщиком", today).copy(timeMinutes = 11 * 60, listId = "lw", tags = "работа", attachments = "a1b2c3d4/Договор поставки.pdf"),
            e("4", "Зарядка", today, EntryType.RECURRING).copy(timeMinutes = 7 * 60 + 30, repeatRule = "daily", repeatAnchor = today - 10),
            e("5", "Купить продукты", today).copy(listId = "lh", body = "- [ ] молоко\n- [ ] хлеб\n- [x] яйца${mark(19, 20, 1)}"),
            e("6", "Полить цветы", today).copy(status = TaskStatus.DONE.name, completedDay = today, completedAt = at(9, 5)),
            e("7", "Поменять резину", today + 2).copy(listId = "lc"),
            e("8", "Оплатить интернет", today + 5).copy(priority = Priority.HIGH.level),
            e("p", "Покрасить забор", null, EntryType.PLAN).copy(planScope = "someday", body = "- [ ] купить краску\n- [ ] кисти"),
            e("q", "Отпуск на море", null, EntryType.PLAN).copy(planScope = "2027", tags = "отдых"),
            e("h", "Зарядка 15 минут", null, EntryType.HABIT).copy(repeatAnchor = today - 30, timeMinutes = 7 * 60),
            e("b", "Поздравить: Аня", today + 3, EntryType.BIRTHDAY).copy(personId = "p1", birthYear = 1990,
                repeatRule = LocalDate.ofEpochDay(today + 3).let { "yearly %02d-%02d".format(it.monthValue, it.dayOfMonth) }, repeatAnchor = today + 3),
        ),
        people = listOf(
            PersonEntity("p1", "Аня", "FRIEND", createdAt = t0, updatedAt = t0),
            PersonEntity("p2", "Мама", "FAMILY", note = "любит пионы", createdAt = t0, updatedAt = t0),
        ),
        lists = listOf(
            ListEntity("lw", "Работа", "BLUE", 0, t0, t0),
            ListEntity("lh", "Дом", "GREEN", 1, t0, t0),
            ListEntity("lc", "Машина", "ORANGE", 2, t0, t0),
        ),
        journal = (1..6).map { JournalEntity(entryId = "6", event = JournalEvent.DONE, day = today - it * 2L, at = t0, kind = "ONE_TIME", priority = 1, rollovers = 0) } +
            listOf(0L, 1, 2, 4, 5).map { JournalEntity(entryId = "h", event = JournalEvent.DONE, day = today - it, at = t0, kind = "HABIT", priority = 1, rollovers = 0) },
        blobs = emptyMap(),
    )

    private fun shot(name: String, dark: Boolean = false, width: Int = 1120, height: Int = 820, palette: ThemePalette = ThemePalette.PIN, style: PinStyle = PinStyle.ENAMEL, density: Float = 1f, content: @androidx.compose.runtime.Composable () -> Unit) {
        val dir = File("../app/build/screenshots").apply { mkdirs() }
        val scene = ImageComposeScene(width, height, Density(density)) { PinTheme(dark, palette, style) { content() } }
        try {
            scene.render() // первый кадр — раскладка
            val image = scene.render(1_000_000_000L)
            val png = image.encodeToData(EncodedImageFormat.PNG) ?: return
            File(dir, "desktop_$name.png").writeBytes(png.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun peoplePhones() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val people = listOf(
            PersonEntity("a", "Анна", "FRIEND", phone = "+7 (000) 123-45-67 доб. 12345", createdAt = t0, updatedAt = t0),
            PersonEntity("b", "Борис", "FAMILY", createdAt = t0, updatedAt = t0),
        )
        val state = PinData(emptyList(), people, emptyList(), emptyList(), emptyMap())
        shot("people_phones", dark = true, width = 320, height = 480,
            palette = ThemePalette.CRYSTAL, style = PinStyle.HACKER) { PeoplePane(state, today, null) }
        shot("person_contacts", dark = true, width = 360, height = 480,
            palette = ThemePalette.CRYSTAL, style = PinStyle.HACKER) {
            PersonContent(state, "a", today, { _, _, _, _, _, _ -> }, {}, {})
        }
    }

    @Test
    fun screenshots() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        shot("today") { TodayPane(data, today) }
        shot("classic_today", style = PinStyle.CLASSIC) { TodayPane(data, today) }
        for (style in PinStyle.entries.filter { it.illustrated }) {
            for (dark in listOf(false, true)) {
                val mode = if (dark) "DARK" else "LIGHT"
                shot("today_${style.name}_$mode", style = style, dark = dark, width = 1220) {
                    MainWindowLayout(Tab.TODAY, {}, offline = false, unsaved = false) {
                        TodayPane(data, today)
                    }
                }
            }
        }
        for (palette in ThemePalette.entries - ThemePalette.DYNAMIC) {
            for (dark in listOf(false, true)) {
                val mode = if (dark) "DARK" else "LIGHT"
                shot("soft_${palette.name}_$mode", style = PinStyle.SOFT, dark = dark, palette = palette, width = 1260) {
                    MainWindowLayout(Tab.TODAY, {}, offline = false, unsaved = false) {
                        TodayPane(data, today)
                    }
                }
            }
        }
        // «Сегодня» от 1000 dp — в две колонки (задачи слева, прогресс, события и привычки справа), уже — одной колонкой.
        shot("today_wide") { TodayPane(data, today) }
        shot("today_narrow", width = 760) { TodayPane(data, today) }
        shot("calendar") { CalendarPane(data, today) }
        for ((w, h) in listOf(680 to 540, 500 to 560, 900 to 600, 1120 to 820)) {
            shot("calendar_${w}_$h", width = w, height = h) {
                MainWindowLayout(Tab.CALENDAR, {}, offline = false, unsaved = false) {
                    CalendarPane(data, today)
                }
            }
        }
        shot("calendar_dark", dark = true) { CalendarPane(data, today) }
        // В клетках месяца — названия открытых задач: день с событием и задачами, день, где задачи не влезли («+N»), длинное название.
        val busy = PinData(
            data.entries + listOf(
                e("9", "Позвонить маме", today + 3).copy(timeMinutes = 10 * 60),
                e("10", "Заказать торт", today + 3),
                e("11", "Купить билеты на поезд", today + 5).copy(timeMinutes = 9 * 60),
                e("12", "Стрижка", today + 5),
                e("13", "Сдать отчёт за ноябрь и отправить его руководителю на проверку", today + 8),
            ),
            data.people, data.lists, data.journal, data.blobs,
        )
        shot("calendar_tasks") { CalendarPane(busy, today) }
        val withMoments = listOf(
            com.sonnik.pin.data.momentEntry(
                null, "m1", "Отпуск", "Море, Сочи", today - 2, com.sonnik.pin.engine.Moments.endOf(today - 2, 17), "отдых", 0, "Отпуска",
                remind = com.sonnik.pin.engine.Moments.Remind(com.sonnik.pin.engine.Moments.Every.WEEK, 5),
            ),
            com.sonnik.pin.data.momentEntry(null, "m5", "Работаю в «Ромашке»", "", today - 800, null, "", 0, "Работа", ongoing = true),
            com.sonnik.pin.data.momentEntry(null, "m4", "Отпуск в горах", "", today - 160, com.sonnik.pin.engine.Moments.endOf(today - 160, 10), "", 0, "Отпуска"),
            com.sonnik.pin.data.momentEntry(null, "m2", "Пришла награда", "Грамота за проект", today, null, "работа", 0),
            com.sonnik.pin.data.momentEntry(null, "m3", "Переехали в новую квартиру", "", today - 430, null, "", 0),
        ).fold(data) { d, m -> PinData(d.entries + m, d.people, d.lists, d.journal, d.blobs) }
        shot("moments") { MomentsPane(withMoments, today, null) }
        shot("stats_moments_narrow", width = 320, height = 1650) { StatsPane(withMoments, today) }
        shot("stats_moments", height = 1300) { StatsPane(withMoments, today) }
        shot("moments_group") { MomentsPane(withMoments, today, null, initialGroup = "Отпуска") }
        shot("moment_edit_ongoing", width = 560, height = 700) {
            MomentContent(withMoments, "m5", today, onSave = { _, _, _, _, _, _, _, _ -> }, onDelete = {}, onClose = {})
        }
        shot("moment_edit", width = 620, height = 820) {
            MomentContent(withMoments, "m1", today, groups = listOf("Отпуска", "Награды"), onSave = { _, _, _, _, _, _, _, _ -> }, onDelete = {}, onClose = {})
        }
        shot("search") { SearchPane(data, today, com.sonnik.pin.engine.SearchState.ALL, 0) }
        // Поиск по выполненным: у закрытой задачи — когда она выполнена («выполнено сегодня в 09:05»).
        shot("search_done", width = 760, height = 480) { SearchPane(data, today, com.sonnik.pin.engine.SearchState.DONE, 0) }
        shot("review", width = 560, height = 620) { ReviewContent(data, today, Actions(), onClose = {}) }
        shot("stats") { StatsPane(data, today) }
        shot("stats_narrow", width = 320, height = 480) { StatsPane(data, today) }
        shot("matrix") { MatrixPane(data, today) { _, _ -> } }
        shot("focus") { FocusPane(data, today, null) }
        shot("settings_full", height = 1500) { SettingsPane("G:\\Мой диск\\Pin\\Pin.zip", onChoose = {}, data = data, today = today) }
        // Настройки по разделам с заголовками — вся страница от «Файла» до «Функций».
        shot("settings_sections", height = 2960) { SettingsPane("G:\\Мой диск\\Pin\\Pin.zip", onChoose = {}, data = data, today = today) }
        shot("holidays", width = 560, height = 760) { HolidaysContent(data, today, null) }
        shot("people_import", width = 560, height = 680) {
            ImportPeopleContent(
                data,
                com.sonnik.pin.engine.BirthdayText.Result(
                    listOf(
                        com.sonnik.pin.engine.SharedPerson("Аня", month = 11, day = 7),
                        com.sonnik.pin.engine.SharedPerson("Сергей Петрович", "COLLEAGUE", month = 5, day = 12, year = 1980),
                        com.sonnik.pin.engine.SharedPerson("Мама", "FAMILY", month = 3, day = 4),
                    ),
                    listOf(4),
                ),
                {}, {},
            )
        }
        shot("welcome") { Welcome({}, {}) }
        shot("people") { PeoplePane(data, today, null) }
        shot("plans") { PlansPane(data, today, null) }
        shot("habits") { HabitsPane(data, today, null) }
        shot("settings") { SettingsPane("G:\\Мой диск\\Pin\\Pin.zip", onChoose = {}) }
        // Задачи Ани: её — «1», «2», «3», «7», «8»; «5» — Мамина, где у Ани один пункт; «n» — без дня, таким строкам раздел «Без даты».
        val anyas = PinData(
            data.entries.map { e ->
                when (e.id) {
                    "1", "2", "3", "7", "8" -> e.copy(personId = "p1")
                    "5" -> e.copy(personId = "p2", body = "- [ ] молоко\n- [ ] хлеб [[Аня]]\n- [x] яйца")
                    else -> e
                }
            } + e("n", "Прочитать «Мастер и Маргариту»", null).copy(personId = "p1"),
            data.people, data.lists, data.journal, data.blobs,
        )
        shot("person", width = 560, height = 720) { PersonContent(anyas, "p1", today, { _, _, _, _, _, _ -> }, {}, {}) }
        // Люди — настоящие: иначе «[[Аня]]» в пункте не узнаёт человека и остаётся как набрано.
        shot("person_tasks", width = 620, height = 1000) {
            androidx.compose.runtime.CompositionLocalProvider(LocalActions provides Actions(people = { anyas.people })) {
                // Разделы — из того же индекса, что считает окно.
                TaskListContent(anyas, com.sonnik.pin.data.Assignments.index(anyas.people, anyas.entries, today).sections(anyas.people.first { it.id == "p1" }), today, back = "← Карточка", onBack = {}, emptyText = "")
            }
        }
        // Задачи тега «#работа» и списка «Дом» — те же строки и разделы, что у человека; над главным окном без «← Карточка»,
        // а в стеке над другим списком — с возвратом к нему.
        shot("tag_tasks", width = 620, height = 780) {
            androidx.compose.runtime.CompositionLocalProvider(LocalActions provides Actions(people = { data.people })) {
                TaskListContent(data, EntryList(EntryList.Kind.TAG, "работа").sections(data.entries, today), today, back = null, onBack = {}, emptyText = "")
            }
        }
        shot("list_tasks", width = 620, height = 780) {
            TaskListContent(data, EntryList(EntryList.Kind.LIST, "lh").sections(data.entries, today), today, back = "← #работа", onBack = {}, emptyText = "")
        }
        // Поле матрицы «Сделать быстро» — его задачи карточками «Сегодня» со звёздочкой важности, день при каждой; день
        // календаря — задачи дня и будущие повторы на него. Строки считает то же правило, что матрицу и панель дня.
        val none = com.sonnik.pin.data.Assignments.Sections(emptyList(), emptyList(), emptyList(), emptyList())
        shot("quadrant_tasks", width = 620, height = 780) {
            androidx.compose.runtime.CompositionLocalProvider(LocalActions provides Actions(people = { data.people })) {
                val list = EntryList(EntryList.Kind.QUADRANT, "QUICK")
                TaskListContent(data, none, today, back = null, onBack = {}, emptyText = "", list = list, rows = list.rows(data.entries, today) { Edits.rolled(it, today) })
            }
        }
        shot("day_tasks", width = 620, height = 780) {
            val list = EntryList(EntryList.Kind.DAY, "${today + 2}")
            TaskListContent(data, none, today, back = null, onBack = {}, emptyText = "", list = list, rows = list.rows(data.entries, today) { Edits.rolled(it, today) })
        }
        // Окно задачи: 620 — узкое, короткие поля одной колонкой; 760 — по умолчанию, короткие поля в две колонки.
        shot("editor", width = 620, height = 1100) {
            editor(data, EditTarget("1", today))
        }
        shot("editor_new", width = 620, height = 780) {
            editor(data, EditTarget(null, today))
        }
        shot("editor_existing_wide", width = EDITOR_WIDTH, height = 1100) {
            editor(data, EditTarget("1", today))
        }
        shot("editor_new_wide", width = EDITOR_WIDTH, height = 780) {
            editor(data, EditTarget(null, today))
        }

        // Комментарии (1.20): у «Отчёта» — к задаче целиком и к пункту. На «Сегодня» — чип «💬 2» в карточке; раскрытая
        // карточка — «💬» у пунктов описания и список под ним. В окне правки раздел ниже описания, за краем снимка окна, — отдельно.
        val notes = com.sonnik.pin.engine.Comments.format(
            listOf(
                com.sonnik.pin.engine.TaskComment(at(9, 12, 1), "позвонил — обещали прислать логи к пятнице", null),
                com.sonnik.pin.engine.TaskComment(at(10, 5), "логи за ноябрь пришли, проверяю", "собрать логи"),
            ),
        )
        val report = data.entries.first { it.id == "1" }.copy(comments = notes)
        val commented = PinData(data.entries.map { if (it.id == "1") report else it }, data.people, data.lists, data.journal, data.blobs)
        shot("today_comments") { TodayPane(commented, today) }
        shot("card_comments", width = 760, height = 560) {
            Column(Modifier.padding(12.dp)) { TaskCard(report.toSnapshot()!!, report, commented, today, startExpanded = true) }
        }
        shot("comments_fields", width = 620, height = 420) { CommentsFields(report, today, onAdd = {}, onRemove = {}) }
        shot("comments_fields_new", width = 620, height = 180) { CommentsFields(null, today, onAdd = {}, onRemove = {}) }
        // Окно комментария к пункту: заголовок короткий, а длинный пункт — строкой над полем, не больше трёх строк.
        val longItem = "Сделать комментарии к задачам и подпунктам задачи, которые появляются в результате выполнения задач " +
            "или уточнения их данных, чтобы не приходилось редактировать описание самой задачи."
        shot("comment_dialog", width = 560, height = 390) { CommentDialogContent(longItem, onSend = {}, onClose = {}) }
        shot("print_choice", width = 560, height = 380) {
            androidx.compose.foundation.layout.Box(Modifier.padding(24.dp)) {
                PrintChoiceFields(PrintJob(Draft("Отправить отчёт по серверам", day = today), "Работа", emptyList(), report.commentList), false, {})
            }
        }
        // «История повторов» с записями прошедших повторов: под строкой повтора — его комментарии, «💬» — заметка к повтору.
        val occurrences = com.sonnik.pin.engine.OccurrenceHistory(
            listOf(
                com.sonnik.pin.engine.Occurrence(today, today, true, 0, 1, 2),
                com.sonnik.pin.engine.Occurrence(today - 1, today - 1, true, 0, 2, 2),
                com.sonnik.pin.engine.Occurrence(today - 2, null, false, 1, null, null),
            ),
        )
        val dayNotes = mapOf(
            today - 1 to listOf(com.sonnik.pin.engine.TaskComment(at(18, 40, 1), "сводка сошлась со счётчиком", null, today - 1)),
            today to listOf(
                com.sonnik.pin.engine.TaskComment(at(9, 12), "логи пришли с опозданием", "собрать логи", today),
                com.sonnik.pin.engine.TaskComment(at(11, 5), "отправил, ждём ответа", null, today),
            ),
        )
        shot("history_notes", width = 620, height = 520) {
            androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                HistoryBlock(occurrences, today, notes = dayNotes, onNote = {}, onRemove = { _, _ -> })
            }
        }
    }

    /** Содержимое окна правки для снимка: никуда не пишет, файл не спрашивает. */
    @androidx.compose.runtime.Composable
    private fun editor(data: PinData, target: EditTarget) {
        EditorContent(
            data, target, today, onClose = {}, onSave = {}, onDelete = {}, onAttach = { _, _, _ -> }, onRemoveAttachment = { _, _ -> },
            onCreateList = {}, onPrint = { _, _, _, _ -> }, pickFile = { null },
        )
    }

    /** Плашка обновления во всех состояниях — одна под другой. */
    @Test
    fun update_banner() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val base = UpdateBannerState(version = "1.06", bytes = 61_906_669, folder = "C:\\Users\\Аня\\AppData\\Local\\Pin-updates")
        val states = listOf(
            base.copy(ready = UpdateSource.INTERNET),
            base.copy(ready = UpdateSource.SHARED_FOLDER, auto = false),
            base.copy(ready = UpdateSource.INTERNET, failedBefore = true),
            base.copy(received = 28_311_552),
            base.copy(failure = "Не удалось скачать установщик Pin 1.06"),
            base.copy(installFailed = true),
            base.copy(installing = true),
            base.copy(installed = false),
        )
        shot("update_banner", height = 60 + states.size * 92) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                states.forEach { state -> UpdateBanner(state, "https://example.com", {}, {}, {}, {}, {}) }
            }
        }
    }

    /** Настройки обновления — так, как их видит установленная программа, и окно общей папки. */
    @Test
    fun update_settings() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        // Установленная программа: путь к ней jpackage передаёт свойством — иначе настроек самостоятельной установки нет.
        System.setProperty("jpackage.app-path", "C:\\Users\\Аня\\AppData\\Local\\Pin\\Pin.exe")
        // Файл с задачами — в сети: общая папка обновлений берётся оттуда же. Хранилище — без записи в настройки и в настоящую копию.
        val store = PinStore(
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default),
            java.time.ZoneId.systemDefault(),
            LocalCopy(File("../build/screenshots-local")),
            "\\\\nas\\family\\Pin\\Pin.zip",
        ) {}
        shot("update_settings", height = 2350) { SettingsPane(store.path, onChoose = {}, data = data, store = store, today = today) }
        shot("update_folder", width = 560, height = 330) { SharedFolderContent(null, File("\\\\nas\\family\\Pin"), onClose = {}, onSave = {}) }
        shot("update_folder_error", width = 560, height = 330) { SharedFolderContent(null, null, onClose = {}, onSave = {}) }
    }

    /** Английские примеры для README. Не меняем настройки пользователя на компьютере. */
    @Test
    fun englishGallery() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val previous = Strings.lang
        try {
            Strings.setLang(Lang.EN)
            val board = englishBoard()
            for (dark in listOf(false, true)) {
                val mode = if (dark) "DARK" else "LIGHT"
                for (tab in listOf(Tab.TODAY, Tab.CALENDAR)) {
                    shot("en_${tab.name}_$mode", dark = dark, width = 1260) {
                        MainWindowLayout(tab, {}, offline = false, unsaved = false) {
                            if (tab == Tab.TODAY) TodayPane(board, today) else CalendarPane(board, today)
                        }
                    }
                }
            }
        } finally {
            Strings.setLang(previous)
        }
    }

    private fun englishBoard() = PinData(
        entries = listOf(
            e("1", "Send the server report", today).copy(originalDay = today - 3, rollovers = 3,
                priority = Priority.HIGH.level, listId = "lw", tags = "work",
                body = "- [x] Collect logs${mark(8, 40)}\n- [ ] Update the spreadsheet"),
            e("2", "Book a dentist appointment", today).copy(originalDay = today - 1, rollovers = 1),
            e("3", "Call the supplier", today).copy(timeMinutes = 11 * 60, listId = "lw", tags = "work",
                attachments = "a1b2c3d4/Contract.pdf"),
            e("4", "Morning stretch", today, EntryType.RECURRING).copy(timeMinutes = 450, repeatRule = "daily", repeatAnchor = today - 10),
            e("5", "Buy groceries", today).copy(listId = "lh", body = "- [ ] Milk\n- [ ] Bread\n- [x] Eggs${mark(19, 20, 1)}"),
            e("6", "Water the plants", today).copy(status = TaskStatus.DONE.name, completedDay = today, completedAt = at(9, 5)),
            e("7", "Change the tires", today + 2).copy(listId = "lc"),
            e("8", "Pay the internet bill", today + 5).copy(priority = Priority.HIGH.level),
            data.byId.getValue("h").copy(title = "Read for 15 minutes"),
            data.byId.getValue("b").copy(title = "Anna’s birthday"),
        ),
        people = listOf(PersonEntity("p1", "Anna", "FRIEND", createdAt = t0, updatedAt = t0)),
        lists = listOf(
            ListEntity("lw", "Work", "BLUE", 0, t0, t0),
            ListEntity("lh", "Home", "GREEN", 1, t0, t0),
            ListEntity("lc", "Car", "ORANGE", 2, t0, t0),
        ),
        journal = data.journal,
        blobs = emptyMap(),
    )

    @Test
    fun crystalGallery() {
        assumeTrue(System.getenv("SCREENSHOTS") == "1")
        val previous = Strings.lang
        try {
            for (lang in listOf(Lang.RU, Lang.EN)) {
                Strings.setLang(lang)
                val ru = lang == Lang.RU
                val board = if (ru) data else englishBoard()
                val notes = listOf(
                    e("workshop", if (ru) "Мастерская" else "Workshop", null, EntryType.NOTE).copy(
                        body = if (ru) "## Полка у окна\n- [x] Снять размеры\n- [x] Купить крепёж\n- [ ] Повесить полку\n\n## Инструменты\nДрель и уровень у [[people/p1|Ани]]."
                            else "## Window shelf\n- [x] Take measurements\n- [x] Buy brackets\n- [ ] Mount the shelf\n\n## Tools\n[[people/p1|Anna]] has the drill and the level."),
                    e("home", if (ru) "Ремонт дома" else "Home renovation", null, EntryType.NOTE).copy(
                        body = if (ru) "Полка у окна — [[Мастерская]]" else "Window shelf — [[Workshop]]"),
                    e("order", if (ru) "Покупки" else "Shopping", null, EntryType.NOTE).copy(
                        body = if (ru) "Крепёж — [[Мастерская]]" else "Brackets — [[Workshop]]"),
                )
                val nav = NoteNavigation {}.apply { show("workshop") }
                val access = DocumentAccess(Documents(notes, board.people, board.lists)) {}
                for (tab in listOf(Tab.TODAY, Tab.CALENDAR, Tab.NOTES)) {
                    shot("crystal_${lang.name.lowercase()}_${tab.name.lowercase()}", dark = true, width = 2460,
                        height = 1660, palette = ThemePalette.CRYSTAL, style = PinStyle.HACKER, density = 2f) {
                        MainWindowLayout(tab, {}, offline = false, unsaved = false) {
                            when (tab) {
                                Tab.TODAY -> TodayPane(board, today)
                                Tab.CALENDAR -> CalendarPane(board, today)
                                else -> CompositionLocalProvider(LocalDocuments provides access, LocalNotes provides nav) {
                                    NotesPane(notes, board.people, emptyList(), today, true, {}, { _, _ -> }, files = {})
                                }
                            }
                        }
                    }
                }
            }
        } finally {
            Strings.setLang(previous)
        }
    }
}
