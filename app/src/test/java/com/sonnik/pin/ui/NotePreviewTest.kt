package com.sonnik.pin.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "ru-w360dp-h720dp-xhdpi")
class NotePreviewTest {
    @get:Rule val compose = createAndroidComposeRule<QuickAddActivity>()
    private val navigation = NoteNavigation {}
    private var printed: NotePrint? = null
    private val notesVisible = mutableStateOf(true)
    private val changes = mutableListOf<NoteEdit>()
    private val opened = mutableListOf<String>()

    private fun preview(body: String, heading: String = "", extra: List<EntryEntity> = emptyList()) {
        val entries = listOf(
            EntryEntity("n", "NOTE", "Список", body, createdAt = 1, updatedAt = 1),
            EntryEntity("t", "ONE_TIME", "Краска", dueDay = 20000, createdAt = 1, updatedAt = 1),
            EntryEntity("s", "NOTE", "Вставка", "- [ ] Чужая строка", createdAt = 1, updatedAt = 1),
        ) + extra
        val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) { opened.add(it.key) }
        navigation.show("n", heading = heading)
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides access, LocalNotePrinter provides { printed = it }) {
                        val tabs = rememberSaveableStateHolder()
                        if (notesVisible.value) tabs.SaveableStateProvider("NOTES") {
                            Surface {
                                NotesPane(entries, emptyList(), emptyList(), 20000, false, changes::add,
                                    back = { enabled, action -> BackHandler(enabled, action) }, files = {})
                            }
                        }
                    }
                }
            }
        }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun androidPrintReflowsAndDrawsSelectedPages() {
        val body = (1..100).joinToString("\n") { "Дрель $it — [[people/p|Ира]]" }
        val printer = AndroidNotePrinter(compose.activity,
            NotePrint.from(NoteDraft("Склад", body), Documents(emptyList(), emptyList(), emptyList())))
        val paper = android.print.PrintAttributes.Builder().setMinMargins(android.print.PrintAttributes.Margins.NO_MARGINS)
        val a4 = android.print.PrintAttributes.MediaSize.ISO_A4
        val count = printer.layout(paper.setMediaSize(a4).build())
        assertEquals(3, count)
        val selected = printer.selectedPages(arrayOf(android.print.PageRange(1, 1)))
        assertEquals(listOf(1), selected)
        val bitmap = android.graphics.Bitmap.createBitmap(596, 842, android.graphics.Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(android.graphics.Color.WHITE)
        printer.drawPage(android.graphics.Canvas(bitmap), selected.single())
        assertTrue((24..55).any { y -> (24..160).any { x -> bitmap.getPixel(x, y) != android.graphics.Color.WHITE } })
        assertTrue(printer.layout(paper.setMediaSize(a4.asLandscape()).build()) > count)
    }

    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Test fun largeFindCounterKeepsQueryAndNavigation() {
        val find = NoteFind("да")
        find.parts[FindPart(0)] = "да ".repeat(1200)
        find.step(false)
        var closed = 0
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                        NoteFindBar(find) { closed++ }
                    }
                }
            }
        }
        compose.onNodeWithText("1200/1200").assertIsDisplayed()
        val field = compose.onNodeWithContentDescription("Найти в заметке")
        field.assertWidthIsAtLeast(120.dp).assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующее совпадение").performTouchInput { click() }
        compose.onNodeWithText("1/1200").assertIsDisplayed()
        field.performTextReplacement("нет")
        compose.onNodeWithContentDescription("Ничего не найдено").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть поиск").performTouchInput { click() }
        assertEquals(1, closed)
    }

    @Test fun findInNoteFollowsVisibleMatchesOnly() {
        preview("## Отчёт\n- [ ] [[notes/s|Отчёт]] и **отчёт**\n![[notes/s|Ссылка]]\n" +
            "Строка\n".repeat(50) + "| Итого | Отчёт в таблице |")
        compose.onNodeWithContentDescription("Найти в заметке").performClick()
        val input = compose.onNodeWithContentDescription("Найти в заметке")
        input.performTextReplacement("notes/s")
        compose.onNodeWithText("0/0").assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующее совпадение").assertIsNotEnabled()
        input.performTextReplacement("Чужая строка")
        compose.onNodeWithText("0/0").assertIsDisplayed()
        input.performTextReplacement("ОТЧЕТ")
        compose.onNodeWithText("1/4").assertIsDisplayed()
        compose.onNodeWithContentDescription("Предыдущее совпадение").performClick()
        compose.onNodeWithText("4/4").assertIsDisplayed()
        compose.onNodeWithText("Отчёт в таблице").assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующее совпадение").performClick()
        compose.onNodeWithText("1/4").assertIsDisplayed()
        compose.onNodeWithText("Отчёт").assertIsDisplayed()
        input.performTextReplacement("Список")
        compose.onNodeWithText("1/1").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Править").assertIsDisplayed()
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-xhdpi")
    @Test fun findInDraftKeepsLinkAndMovesCaret() {
        preview("## Дом\nСм. [[notes/s|Смета]]")
        compose.onNodeWithText("Править").performClick()
        val editor = compose.onNodeWithContentDescription("Текст заметки")
        val raw = "## Дом\nСм. [[notes/s|Смета]] и смета"
        editor.performTextReplacement(raw)
        editor.performTextInputSelection(TextRange(raw.indexOf("Смета"), raw.indexOf("]]")))
        compose.onNodeWithContentDescription("Ещё").performClick()
        compose.onNodeWithText("Найти в заметке").performClick()
        compose.onNodeWithText("1/2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующее совпадение").performClick()
        compose.onNodeWithText("2/2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть поиск").performClick()
        editor.assertIsFocused().performTextInput("новая ")
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle { assertEquals("## Дом\nСм. [[notes/s|Смета]] и новая смета", changes.last().after.body) }
    }

    @Test fun printPreviewUsesCurrentDraft() {
        preview("Прежний текст")
        compose.onNodeWithText("Править").performClick()
        compose.onNodeWithContentDescription("Текст заметки").performTextReplacement("Новый текст")
        compose.onNodeWithContentDescription("Ещё").performClick()
        compose.onNodeWithText("Предпросмотр печати").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf("Список", "Новый текст"), requireNotNull(printed)
                .pages(500, 700) { s, _ -> s.length.toDouble() }.flatten().map { it.text })
        }
    }

    private fun showPersonHistory(docs: Documents, fontScale: Float = 1f) {
        val access = DocumentAccess(docs) { opened.add(it.id) }
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(
                        LocalDocuments provides access,
                        LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    ) {
                        androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                            DocumentLinks("people/p")
                        }
                    }
                }
            }
        }
    }

    @Test fun longPersonHistoryCanOpenLastReference() {
        showPersonHistory(personHistorySample(100))
        compose.onNodeWithText("Обратные ссылки · 100").assertIsDisplayed()
        compose.onNodeWithText("Станок 100").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(99)
        compose.onNodeWithText("Станок 100").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("e100"), opened) }
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-xhdpi")
    @Test fun personHistoryFilterWithLargeText() {
        showPersonHistory(personHistorySample(33, lastClosed = true), fontScale = 2f)
        val label = "Показывать выполненные и закрытые задачи"
        val filter = compose.onNodeWithText(label)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(2f, layout.layoutInput.density.fontScale, 0f)
        assertTrue("Подпись фильтра должна переноситься", layout.lineCount > 1)
        assertFalse("Подпись фильтра обрезана", layout.hasVisualOverflow)
        compose.onNodeWithText("Обратные ссылки · 32").assertIsDisplayed()
        filter.assertIsOff().assertHeightIsAtLeast(48.dp).performTouchInput { click() }
        filter.assertIsOn()
        compose.onNodeWithText("Обратные ссылки · 33").assertIsDisplayed()
        compose.onNode(hasScrollToIndexAction()).performScrollTo().performScrollToIndex(32)
        compose.onNodeWithText("Станок 33").assertIsDisplayed().performTouchInput { click() }
        filter.performScrollTo().performTouchInput { click() }
        filter.assertIsOff()
        compose.onNodeWithText("Обратные ссылки · 32").assertIsDisplayed()
        compose.onNodeWithText("Станок 32").performScrollTo().assertIsDisplayed().performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("e33", "e32"), opened) }
    }

    @Test fun personHistoryFiltersAreIndependent() {
        val person = PersonEntity("p", "Ира", "other", createdAt = 1, updatedAt = 1)
        val active = EntryEntity("a", "ONE_TIME", "Проверка", "Ключ — [[Ира]]", createdAt = 1, updatedAt = 1)
        val archived = Notebook.save(null, NoteEdit("n", null,
            NoteDraft("Склад", "Пила — [[Ира]]", archived = true)), 1L).entries.getValue("n")
        val docs = Documents(listOf(active, archived,
            active.copy(id = "b", status = "DONE", body = "Стол — [[Ира]]"),
            active.copy(id = "c", status = "FAILED", body = "", personId = "p", title = "Возврат")),
            listOf(person), emptyList())
        showPersonHistory(docs)
        fun count(n: Int) = compose.onNodeWithText("Обратные ссылки · " + n).assertIsDisplayed()
        val closed = compose.onNodeWithText("Показывать выполненные и закрытые задачи")
        val archive = compose.onNodeWithText("Показывать заметки из архива")
        count(1)
        compose.onNodeWithText("Ключ").assertIsDisplayed()
        compose.onNodeWithText("Связи", substring = true).assertDoesNotExist()
        archive.performClick()
        count(2)
        compose.onNodeWithText("Пила").assertIsDisplayed()
        compose.onNodeWithText("Стол").assertDoesNotExist()
        closed.performClick()
        count(3)
        compose.onNodeWithText("Связи · 1", substring = true).performClick()
        compose.onNodeWithText("Возврат", substring = true).assertIsDisplayed()
        archive.performClick()
        count(2)
        compose.onNodeWithText("Стол").assertIsDisplayed()
        compose.onNodeWithText("Пила").assertDoesNotExist()
        closed.performClick()
        count(1)
        compose.onNodeWithText("Возврат", substring = true).assertDoesNotExist()
    }

    @Test fun peopleLinksOpenIndividualLines() {
        val person = PersonEntity("p", "Ира", "other", createdAt = 1, updatedAt = 1)
        val note = EntryEntity("n", "NOTE", "Имущество", "- Пила — [[Ира]]\nДрель — [[Ира]]\nСтол — [[Ира]]", createdAt = 1, updatedAt = 1)
        val access = DocumentAccess(Documents(listOf(note), listOf(person), emptyList())) {}
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides access) {
                        androidx.compose.foundation.layout.Column { DocumentLinks("people/p") }
                    }
                }
            }
        }
        compose.onNodeWithText("Обратные ссылки · 3").assertIsDisplayed()
        compose.onNodeWithText("Пила").assertIsDisplayed()
        compose.onNodeWithText("Стол").assertIsDisplayed()
        compose.onNodeWithText("Дрель").performClick()
        compose.runOnIdle {
            assertEquals("n", navigation.request?.id)
            assertEquals(1, navigation.request?.sourceLine)
        }
    }

    @Test fun backlinksShowAddressesAndJumpToTheSelectedHouse() {
        val body = "# Район\n- Рябикова 6 — [[Список]]\n" +
            (1..55).joinToString("\n") { "Другой дом $it — [[Вставка]]" } +
            "\n- [ ] Рябикова 17 - [[notes/n|девятиэтажный]]\n" + "Следующий дом\n".repeat(30)
        preview("", extra = listOf(EntryEntity("r", "NOTE", "Дома", body, createdAt = 1, updatedAt = 1)))
        compose.onNodeWithText("Править").assertIsDisplayed()
        compose.onNodeWithText("Обратные ссылки · 2").assertIsDisplayed()
        compose.onNodeWithText("Рябикова 6").assertIsDisplayed()
        compose.onNodeWithText("Рябикова 17").performScrollTo().performClick()
        compose.onNodeWithText("Рябикова 17 - девятиэтажный").assertIsDisplayed()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Рябикова 6").assertIsDisplayed()
    }

    @Test fun backlinksOpenTheCorrectSubheading() {
        val source = EntryEntity("r", "NOTE", "Ремонт",
            "# Дом\n## Стены\nВнутри [[Список]]\n# Сад\n## Стены\nСнаружи [[Список#Цвет]]",
            createdAt = 1, updatedAt = 1)
        preview("## Цвет\nБелый", extra = listOf(source))
        val first = compose.onNodeWithText("↙ Заметки · Ремонт/Дом/Стены")
        val second = compose.onNodeWithText("↙ Заметки · Ремонт/Сад/Стены → Список/Цвет")
        assertTrue(first.fetchSemanticsNode().boundsInRoot.bottom <= second.fetchSemanticsNode().boundsInRoot.top)
        second.performScrollTo().performClick()
        compose.onNodeWithText("Снаружи Список").assertIsDisplayed()
        compose.onNodeWithText("Внутри Список").assertDoesNotExist()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Белый").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun selectedTitleLinksImmediatelyAndPreservesSpaces() {
        preview("См. вставка ниже")
        compose.onNodeWithText("Править").performClick()
        compose.onNodeWithContentDescription("Текст заметки")
            .performTextInputSelection(TextRange(12, 3))
        compose.onNodeWithText("Ссылка").performClick()
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle { assertEquals("См. [[notes/s|вставка]] ниже", changes.last().after.body) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun selectedDuplicateTitleOffersFoldersAndCancelKeepsText() {
        val notes = listOf("Дом", "Работа").mapIndexed { i, folder ->
            Notebook.save(null, NoteEdit("f$i", null, NoteDraft("Форма 7", folder = folder)), 1L).entries.getValue("f$i")
        }
        preview("Форма 7", extra = notes)
        compose.onNodeWithText("Править").performClick()
        val field = compose.onNodeWithContentDescription("Текст заметки")
        field.performTextInputSelection(TextRange(0, 7))
        compose.onNodeWithText("Ссылка").performClick()
        compose.onNodeWithText("Дом").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        field.assertTextEquals("Форма 7")
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
        field.performTextInputSelection(TextRange(0, 7))
        compose.onNodeWithText("Ссылка").performClick()
        compose.onNodeWithText("Работа").performClick()
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle { assertEquals("[[notes/f1|Форма 7]]", changes.last().after.body) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun selectedPhraseCreatesAndLinksNoteOnRequest() {
        preview("Форма 19")
        compose.onNodeWithText("Править").performClick()
        compose.onNodeWithContentDescription("Текст заметки")
            .performTextInputSelection(TextRange(0, 8))
        compose.onNodeWithText("Ссылка").performClick()
        compose.onNodeWithText("+ Заметка · Форма 19").performClick()
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle {
            val created = changes.single { it.id != "n" }
            assertEquals("Форма 19", created.after.title)
            assertEquals("[[notes/${created.id}|Форма 19]]", changes.last().after.body)
        }
    }

    private fun library(draft: NoteDraft, count: Int = 1, folders: String = "Дом/Ремонт") {
        val entries = (1..count).map {
            val n = if (it == 1) draft else NoteDraft("Запись $it")
            Notebook.save(null, NoteEdit(it.toString(), null, n), 1000L - it).entries.getValue(it.toString())
        }
        val options = PlannerOptions().apply { this["noteFolders"] = folders }
        val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) {}
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides access, LocalPlanner provides options) {
                        Surface { NotesPane(entries, emptyList(), emptyList(), 20000, false, changes::add, { _, _ -> }, files = {}) }
                    }
                }
            }
        }
    }

    @Test fun librarySearchShowsMatchingLinePastFirstParagraph() {
        library(NoteDraft("Инвентарь", "Акт\nСклад\nЯщик\nШуруповёрт 125"))
        compose.onNodeWithText("Поиск по заметкам").performTextReplacement("инвентарь шуруповерт")
        compose.onNodeWithText("Шуруповёрт 125", substring = true).assertIsDisplayed()
    }

    @Test fun holdAndDragIntoNestedFolder() {
        val draft = NoteDraft("План", "Текст", tags = "дом", pinned = true)
        library(draft)
        compose.onNodeWithContentDescription("Плитки").performClick()
        val root = compose.onRoot()
        val card = compose.onNodeWithText("План").fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(card)
            moveTo(card, delayMillis = 750)
        }
        val folder = compose.onNodeWithText("Дом/Ремонт").assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput { moveTo(folder, delayMillis = 90) }
        compose.onNodeWithText("→ Дом/Ремонт").assertIsDisplayed()
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
        root.performTouchInput { up() }
        compose.onNodeWithText("Новая папка").assertDoesNotExist()
        compose.onNodeWithText("Открыть заметку").assertDoesNotExist()
        compose.runOnIdle {
            assertNull(navigation.flushEditor)
            assertEquals(NoteEdit("1", draft, draft.copy(folder = "Дом/Ремонт")), changes.single())
        }
    }

    @Test fun currentFolderIsIgnoredAndUnfileKeepsNoteContents() {
        val draft = NoteDraft("План", "Текст", folder = "Дом/Ремонт", icon = "★", color = 2)
        library(draft)
        val root = compose.onRoot()
        val card = compose.onNodeWithText("План").fetchSemanticsNode().boundsInRoot.center
        for (destination in listOf("Дом/Ремонт", "Без папки")) {
            root.performTouchInput {
                down(card)
                moveTo(card, delayMillis = 750)
            }
            val row = compose.onAllNodesWithText(destination).fetchSemanticsNodes().last().boundsInRoot.center
            root.performTouchInput { moveTo(row); up() }
            compose.runOnIdle {
                if (destination == draft.folder) assertTrue(changes.isEmpty())
                else assertEquals(draft.copy(folder = "", icon = "", color = 0), changes.single().after)
            }
        }
    }

    @Test fun dragScrollsFoldersAtTheEdge() {
        library(NoteDraft("План"), folders = (11..35).joinToString("\n") { "Проект $it" })
        val root = compose.onRoot()
        val card = compose.onNodeWithText("План").fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput {
            down(card)
            moveTo(card, delayMillis = 750)
        }
        compose.onNodeWithText("Проект 11").assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            root.performTouchInput { moveTo(Offset(centerX, height - 23.dp.toPx())) }
            compose.mainClock.advanceTimeBy(1600)
            compose.onNodeWithText("Проект 11").assertIsNotDisplayed()
            val label = compose.onNodeWithText("→ Проект", substring = true).fetchSemanticsNode()
                .config[androidx.compose.ui.semantics.SemanticsProperties.Text].single().text.removePrefix("→ ")
            root.performTouchInput { up() }
            compose.runOnIdle { assertEquals(label, changes.single().after.folder) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun cancelledDragAndScrollDoNotMoveOrOpenNotes() {
        library(NoteDraft("План"), 18)
        val card = compose.onNodeWithText("План").fetchSemanticsNode().boundsInRoot.center
        val root = compose.onRoot()
        root.performTouchInput {
            down(card)
            moveTo(card, delayMillis = 750)
        }
        val folder = compose.onNodeWithText("Дом/Ремонт").fetchSemanticsNode().boundsInRoot.center
        root.performTouchInput { moveTo(folder); cancel() }
        compose.onNodeWithText("Новая папка").assertDoesNotExist()
        root.performTouchInput {
            down(card)
            moveTo(card, delayMillis = 750)
            moveTo(card + Offset(0f, 60.dp.toPx()))
            up()
        }
        compose.onNodeWithText("Открыть заметку").assertDoesNotExist()
        compose.onNodeWithText("Новая папка").assertDoesNotExist()
        root.performTouchInput { swipeUp(startY = height * .78f, endY = height * .32f) }
        compose.onNodeWithText("План").assertIsNotDisplayed()
        compose.runOnIdle {
            assertNull(navigation.flushEditor)
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun holdMoveArchiveRestoreAndConfirmDeletion() {
        val draft = NoteDraft("Список", "- [x] [[tasks/11111111-2222-3333-4444-555555555555|Кисть]] ✅ 2026-12-16T06:30:00Z")
        val entry = mutableStateOf(Notebook.save(null, NoteEdit("n", null, draft), 1000).entries.getValue("n"))
        val options = PlannerOptions().apply { this["noteFolders"] = "Дом/Ремонт" }
        fun save(change: NoteEdit) {
            entry.value = Notebook.save(entry.value, change, entry.value.updatedAt + 1000).entries.getValue("n")
        }
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    val entries = listOf(entry.value)
                    val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) {}
                    CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides access, LocalPlanner provides options) {
                        Surface { NotesPane(entries, emptyList(), emptyList(), 20000, false, ::save, { _, _ -> }, files = {}) }
                    }
                }
            }
        }
        fun menu() = compose.onNodeWithContentDescription("Действия с заметкой").performClick()
        fun choose(label: String) = compose.onNodeWithText(label).performClick()
        fun shelf(label: String) {
            compose.onNodeWithContentDescription("Разделы и папки").performClick()
            choose(label)
        }
        compose.onNodeWithText("+ Папка").assertIsDisplayed()
        compose.onNodeWithText("Список").performTouchInput { longClick() }
        choose("Закрепить")
        compose.runOnIdle { assertTrue(NoteDraft.of(entry.value).pinned) }
        menu()
        choose("Переместить в папку")
        choose("Дом/Ремонт")
        compose.runOnIdle { assertEquals("Дом/Ремонт", NoteDraft.of(entry.value).folder) }
        compose.onNodeWithContentDescription("Плитки").performClick()
        menu()
        choose("В архив")
        shelf("Архив")
        compose.onNodeWithText("☑ Кисть").assertIsDisplayed()
        menu()
        choose("В корзину")
        shelf("Корзина")
        menu()
        choose("Восстановить")
        shelf("Архив")
        menu()
        choose("В корзину")
        shelf("Корзина")
        menu()
        choose("Удалить навсегда")
        compose.onNodeWithText("Удалить заметку навсегда?").assertIsDisplayed()
        choose("Отмена")
        compose.runOnIdle { assertFalse(entry.value.deleted) }
        menu()
        choose("Удалить навсегда")
        choose("Удалить навсегда")
        compose.onNodeWithText("Список").assertDoesNotExist()
        compose.runOnIdle { assertTrue(entry.value.deleted) }
    }

    @Test fun backRestoresLinkedSectionAfterTabReopens() {
        preview("Введение\n## Смета\n[[notes/s|К расчётам]]\n## Итог\nДругая часть", "Смета")
        compose.onNodeWithText("К расчётам", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
        compose.runOnIdle { notesVisible.value = false }
        compose.onNodeWithText("Чужая строка").assertDoesNotExist()
        compose.runOnIdle { notesVisible.value = true }
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("К расчётам").assertIsDisplayed()
        compose.onNodeWithText("Введение").assertDoesNotExist()
        compose.onNodeWithText("Другая часть").assertDoesNotExist()
        compose.onNodeWithContentDescription("К списку заметок").assertIsDisplayed()
    }

    @Test fun wideTableScrollsTogetherAndKeepsTaskLine() {
        val body = """
            | Этап | Ответственный | План | Факт | Остаток |
            | --- | :--- | ---: | ---: | ---: |
            | Первый | Дежурный по мастерской | 105 | 25 | 80 |
            | Второй | Мастер |
            |  |  |  |  |  |

            - [ ] Проверить расчёт
        """.trimIndent()
        preview(body)
        compose.onNodeWithText("Остаток").assertIsNotDisplayed()
        compose.onNodeWithText("80").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Остаток").assertIsDisplayed()
        compose.onNodeWithText("Этап").assertIsNotDisplayed()
        compose.onNodeWithText("Мастер").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Дежурный по мастерской").assertIsDisplayed()
        compose.onNode(isToggleable()).performTouchInput { click() }
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals(body.replace("[ ]", "[x]"), changes.single().after.body)
    }

    @Test fun autosaveWaitsForPauseAfterLastEdit() {
        preview("Дом")
        compose.onNodeWithText("Править").performClick()
        val field = compose.onNodeWithContentDescription("Текст заметки")
        field.assertIsFocused()
        compose.mainClock.autoAdvance = false
        try {
            field.performTextReplacement("Дом 1")
            compose.mainClock.advanceTimeBy(500)
            compose.runOnIdle { assertTrue(changes.isEmpty()) }
            field.performTextReplacement("Дом 17")
            compose.mainClock.advanceTimeBy(500)
            compose.runOnIdle { assertTrue(changes.isEmpty()) }
            compose.mainClock.advanceTimeBy(350)
            compose.runOnIdle { assertEquals("Дом 17", changes.single().after.body) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun previewKeepsLastEditInLongNote() {
        val body = "Замеры\n" + "Стена на кухне, 240 см.\n".repeat(120) + "Итог"
        preview(body)
        val field = compose.onNodeWithContentDescription("Текст заметки")
        compose.onNodeWithText("Править").performClick()
        field.assertIsFocused().performTextInputSelection(TextRange(body.length))
        field.performTextInput(" готов")
        compose.onNodeWithText("Просмотр").performClick()
        compose.onNodeWithText("Итог готов").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(body + " готов", changes.single().after.body) }
        compose.onNodeWithText("Править").performClick()
        field.assertIsFocused().assertTextEquals(body + " готов")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun editLinkLabelAndOpenOriginalNote() {
        val raw = "См. [[notes/s|Расчёты]]"
        preview(raw)
        compose.onNodeWithText("Править").performClick()
        val field = compose.onNodeWithContentDescription("Текст заметки")
        field.performTextInputSelection(TextRange(raw.indexOf("Расчёты"), raw.indexOf("]]")))
        field.performTextInput("Материалы")
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle { assertEquals("См. [[notes/s|Материалы]]", changes.last().after.body) }
        compose.onNodeWithText("См. Материалы", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun selectedWordsLinkToAnotherNoteWithoutChangingLabel() {
        preview("Продали по этой форме.")
        compose.onNodeWithText("Править").performClick()
        val field = compose.onNodeWithContentDescription("Текст заметки")
        field.performTextInputSelection(TextRange(8, 21))
        compose.onNodeWithText("Ссылка").performClick()
        compose.onNodeWithText("Вставка").performClick()
        compose.onNodeWithText("Просмотр").performClick()
        compose.runOnIdle { assertEquals("Продали [[notes/s|по этой форме]].", changes.last().after.body) }
        compose.onNodeWithText("Продали по этой форме.", useUnmergedTree = true).performTouchInput { click() }
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
    }

    @Test fun sectionChecksOnlyItsOwnLineAndKeepsEmbedsReadOnly() {
        val body = "- [ ] Кисть\r\n## Покупки\r\n1. [ ] Кисть\r\n![[Вставка]]\r\n## Дом\r\n- [ ] Кисть"
        preview(body, "Покупки")
        val item = compose.onNode(isToggleable())
        compose.onNodeWithText("Чужая строка").assertIsDisplayed()
        item.assertIsOff().performTouchInput { click() }
        item.assertIsOn()
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals(body.replace("1. [ ]", "1. [x]"), changes.single().after.body)
        compose.onNodeWithText("Кисть", useUnmergedTree = true).performTouchInput { click() }
        item.assertIsOff()
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals(body, changes.last().after.body)
    }

    @Test fun linkOpensTaskAndCheckboxStaysInPreview() {
        preview("- [ ] [[tasks/t|Краска]]")
        compose.onNodeWithText("Краска", useUnmergedTree = true).performTouchInput { click() }
        compose.waitForIdle()
        assertEquals(listOf("tasks/t"), opened)
        val item = compose.onNode(isToggleable())
        item.assertIsOff().performTouchInput { click(center.copy(x = 24.dp.toPx())) }
        item.assertIsOn()
        assertEquals(listOf("tasks/t"), opened)
        compose.runOnIdle { navigation.flushEditor?.invoke() }
        assertEquals("- [x] [[tasks/t|Краска]]", changes.single().after.body)
    }
}
