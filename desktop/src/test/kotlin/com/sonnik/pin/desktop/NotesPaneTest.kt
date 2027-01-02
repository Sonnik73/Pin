package com.sonnik.pin.desktop

import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.input.key.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.scene.ComposeScenePointer
import java.awt.Canvas
import java.awt.event.KeyEvent as AwtKeyEvent
import com.sonnik.pin.data.*
import com.sonnik.pin.ui.*
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalComposeUiApi::class)
class NotesPaneTest {
    private val now = 1760000000000L
    private val draft = NoteDraft("Мастерская", "## План на выходные\n- [ ] Выбрать краску\n- [x] Снять размеры\n![[Смета]]", "дом", "Дом/Ремонт")
    private val empty = PinData(emptyList(), emptyList(), emptyList(), emptyList(), emptyMap())

    @OptIn(InternalComposeUiApi::class)
    @Test fun findInNoteWithKeyboard() {
        val note = NoteDraft("Учёт домов", "## Осмотр фасадов\n- [ ] Рябикова, 6 — [[notes/t|девятиэтажный]]\n" +
            "- [x] Рябикова, 9 — пятиэтажный\n- [ ] Рябикова, 17 — девятиэтажный\n" +
            "## Документы\nСверить адреса с актом осмотра.", "осмотр", "Объекты")
        val data = Edits.saveNote(Edits.saveNote(empty, NoteEdit("n", null, note), now),
            NoteEdit("t", null, NoteDraft("Девятиэтажные дома")), now)
        val access = DocumentAccess(Documents(data.entries, emptyList(), emptyList())) {}
        val nav = NoteNavigation {}.apply { show("n") }
        val edits = mutableListOf<NoteEdit>()
        Scene(1240, 680, 1f) {
            PinTheme(dark = true) {
                CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                    Surface {
                        MainWindowLayout(Tab.NOTES, {}, offline = false, unsaved = false) {
                            NotesPane(data.entries, emptyList(), emptyList(), 20000, true, edits::add, { _, _ -> }, files = {})
                        }
                    }
                }
            }
        }.use { window ->
            fun press(key: Key, code: Int, ctrl: Boolean = false, shift: Boolean = false) {
                val flags = if (ctrl) AwtKeyEvent.CTRL_DOWN_MASK else if (shift) AwtKeyEvent.SHIFT_DOWN_MASK else 0
                val event = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, flags, code, AwtKeyEvent.CHAR_UNDEFINED)
                assertTrue(key.toString(), window.scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, 0,
                    isCtrlPressed = ctrl, isShiftPressed = shift, nativeEvent = event)))
                val release = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_RELEASED, 0, flags, code, AwtKeyEvent.CHAR_UNDEFINED)
                window.scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyUp, 0,
                    isCtrlPressed = ctrl, isShiftPressed = shift, nativeEvent = release))
                repeat(3) { window.render() }
            }
            fun type(text: String) {
                for (ch in text) {
                    val event = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                    assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = event)))
                    window.render()
                }
            }
            press(Key.F, AwtKeyEvent.VK_F, ctrl = true)
            type("рябикова")
            press(Key.Enter, AwtKeyEvent.VK_ENTER)
            if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                val out = File("build/screenshots/notes-find.png")
                out.parentFile.mkdirs()
                javax.imageio.ImageIO.write(window.image, "png", out)
            }
            press(Key.Escape, AwtKeyEvent.VK_ESCAPE)
            assertTrue(edits.isEmpty())
            press(Key.E, AwtKeyEvent.VK_E, ctrl = true)
            press(Key.F, AwtKeyEvent.VK_F, ctrl = true)
            type("рябикова")
            press(Key.Enter, AwtKeyEvent.VK_ENTER, shift = true)
            press(Key.Escape, AwtKeyEvent.VK_ESCAPE)
            type("ул. ")
            nav.flushEditor!!()
            assertEquals(note.body.replace("Рябикова, 17", "ул. Рябикова, 17"), edits.last().after.body)
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun fullWidthNoteKeepsDraftAndRestoresPanels() {
        val note = draft.copy(body = "## Материалы\n- [ ] Заказать краску\n- [x] Снять размеры\n\nСм. [[Смета]]")
        val data = Edits.saveNote(Edits.saveNote(empty, NoteEdit("n", null, note), now),
            NoteEdit("s", null, NoteDraft("Смета", "Краска для стен", folder = "Дом/Ремонт")), now)
        val access = DocumentAccess(Documents(data.entries, emptyList(), emptyList())) {}
        val help = WindowHelp()
        fun f11(down: Boolean): Boolean {
            val native = AwtKeyEvent(Canvas(), if (down) AwtKeyEvent.KEY_PRESSED else AwtKeyEvent.KEY_RELEASED,
                0, 0, AwtKeyEvent.VK_F11, AwtKeyEvent.CHAR_UNDEFINED)
            return help.onKey(KeyEvent(Key.F11, if (down) KeyEventType.KeyDown else KeyEventType.KeyUp, 0, nativeEvent = native))
        }
        for (width in listOf(1320, 920, 480, 320)) {
            val nav = NoteNavigation {}.apply { show("n") }
            val edits = mutableListOf<NoteEdit>()
            Scene(width, if (width <= 480) 480 else 720, 1f) {
                PinTheme(dark = width != 920) {
                    CompositionLocalProvider(LocalMainHelp provides help, LocalNotes provides nav, LocalDocuments provides access) {
                        Surface {
                            MainWindowLayout(Tab.NOTES, {}, offline = width == 480, unsaved = width == 480) {
                                NotesPane(data.entries, emptyList(), emptyList(), 20000, true, edits::add, { _, _ -> }, files = {})
                            }
                        }
                    }
                }
            }.use { window ->
                fun snap(name: String) {
                    if (System.getenv("PIN_NOTES_SCREENSHOTS") != "1") return
                    repeat(3) { window.render() }
                    val out = File("build/screenshots/notes-$width-$name.png")
                    out.parentFile.mkdirs()
                    javax.imageio.ImageIO.write(window.image, "png", out)
                }
                val editor = requireNotNull(nav.flushEditor)
                window.render()
                snap("panels")
                window.click(width - 144, 20)
                assertTrue("Скрыть панели при ширине $width", nav.fullScreen)
                snap("full")
                window.click(width - 144, 20)
                assertFalse(nav.fullScreen)
                val key = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, AwtKeyEvent.CTRL_DOWN_MASK, AwtKeyEvent.VK_E, 'e')
                assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.E, KeyEventType.KeyDown, 'e'.code, isCtrlPressed = true, nativeEvent = key)))
                window.render()
                fun type(ch: Char) {
                    val event = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                    assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = event)))
                }
                type('А')
                assertTrue(f11(true))
                assertTrue(f11(true))
                assertTrue(f11(false))
                window.render()
                assertTrue(nav.fullScreen)
                type('Б')
                snap("writing")
                window.click(width - 144, 20)
                assertFalse(nav.fullScreen)
                assertSame(editor, nav.flushEditor)
                type('В')
                editor()
                assertEquals("АБВ" + note.body, edits.last().after.body)
                window.click(width - 144, 20)
                nav.show("s")
                repeat(3) { window.render() }
                assertTrue(nav.fullScreen)
                window.click(30, 68) // Вся левая часть теперь принадлежит редактору. Назад к первой заметке.
                assertTrue(nav.fullScreen)
                window.click(30, 68) // К списку
                assertFalse(nav.fullScreen)
                assertNull(nav.flushEditor)
                assertFalse(f11(true))
            }
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun selectedTextLinksFromToolbar() {
        for (width in listOf(320, 600)) {
            val entries = listOf(
                EntryEntity("n", "NOTE", "Маяк", "Форма 7", createdAt = 1, updatedAt = 1),
                EntryEntity("f", "NOTE", "Форма 7", "Отгрузки", createdAt = 1, updatedAt = 1),
            )
            val nav = NoteNavigation {}.apply { show("n") }
            val edits = mutableListOf<NoteEdit>()
            val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) {}
            Scene(width, 480, 1f) {
                PinTheme(dark = false) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                        Surface { NotesPane(entries, emptyList(), emptyList(), 20000, true, edits::add, { _, _ -> }, files = {}) }
                    }
                }
            }.use { window ->
                fun ctrl(key: Key, code: Int, ch: Char) {
                    val event = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, AwtKeyEvent.CTRL_DOWN_MASK, code, ch)
                    assertTrue(window.scene.sendKeyEvent(KeyEvent(key, KeyEventType.KeyDown, ch.code, isCtrlPressed = true, nativeEvent = event)))
                    window.render()
                    window.render()
                }
                ctrl(Key.E, AwtKeyEvent.VK_E, 'e')
                ctrl(Key.A, AwtKeyEvent.VK_A, 'a')
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val out = File("build/screenshots/link-selection-$width.png")
                    out.parentFile.mkdirs()
                    javax.imageio.ImageIO.write(window.image, "png", out)
                }
                window.click(if (width == 320) 48 else 122, 456)
                nav.flushEditor?.invoke()
                assertEquals("Ширина $width", "[[notes/f|Форма 7]]", edits.lastOrNull()?.after?.body)
            }
        }
    }

    @Test fun backlinksHaveSeparateClickableRows() {
        val entries = listOf(
            EntryEntity("n", "NOTE", "Смета", "Краска", createdAt = 1, updatedAt = 1),
            EntryEntity("r", "NOTE", "Ремонт", "# Дом\n## Кухня\n[[Смета]]\n## Ванная\n[[Смета]]\n- [ ] Рябикова 17 — [[Смета]]", createdAt = 1, updatedAt = 1),
        )
        val docs = Documents(entries, emptyList(), emptyList())
        for (width in listOf(320, 900)) {
            val nav = NoteNavigation {}
            Scene(width, 480, 1f) {
                PinTheme(dark = false) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides DocumentAccess(docs) {}) {
                        Surface { NoteBacklinks("notes/n", "") }
                    }
                }
            }.use { window ->
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val out = File("build/screenshots/notes-$width-backlinks.png")
                    out.parentFile.mkdirs()
                    javax.imageio.ImageIO.write(window.image, "png", out)
                }
                val rows = linkedSetOf<Triple<String?, Int?, Int?>>()
                for (y in 25 until 280 step 16) {
                    window.click(30, y)
                    nav.request?.let {
                        assertEquals("r", it.id)
                        rows.add(Triple(it.heading, it.headingLine, it.sourceLine))
                    }
                    if (rows.size == 3) break
                }
                assertEquals(listOf(Triple("Кухня", 1, null), Triple("Ванная", 3, null), Triple("Ванная", 3, 5)), rows.toList())
            }
        }
    }

    private fun personHistory(docs: Documents, opened: MutableCollection<String>): Scene {
        val access = DocumentAccess(docs) { opened.add(it.id) }
        return Scene(320, 480, 1f) {
            PinTheme(dark = false) {
                CompositionLocalProvider(LocalDocuments provides access) {
                    Surface {
                        Column(Modifier.verticalScroll(rememberScrollState())) { DocumentLinks("people/p") }
                    }
                }
            }
        }
    }

    private fun Scene.scrollHistoryToEnd() {
        val mouse = listOf(ComposeScenePointer(PointerId(0), Offset(80f, 160f), false, PointerType.Mouse))
        scene.sendPointerEvent(PointerEventType.Move, mouse)
        scene.sendPointerEvent(PointerEventType.Scroll, mouse, scrollDelta = Offset(0f, 500f))
        repeat(6) { render() }
    }

    @Test fun longPersonHistoryScrollsWithMouse() {
        val opened = mutableListOf<String>()
        personHistory(personHistorySample(100), opened).use { window ->
            window.click(48, 48)
            assertEquals(listOf("e1"), opened)
            window.scrollHistoryToEnd()
            window.click(48, 354)
            assertEquals("e100", opened.last())
        }
    }

    @Test fun personHistoryWheelAfterFilterChange() {
        val opened = mutableListOf<String>()
        personHistory(personHistorySample(33, lastClosed = true), opened).use { window ->
            window.click(90, 24) // Включаем выполненные. У списка появляется своя прокрутка.
            window.scrollHistoryToEnd()
            window.click(48, 404)
            assertEquals(listOf("e33"), opened)
            window.click(90, 24) // Скрываем выполненные. Теперь прокручивается вся карточка.
            window.scrollHistoryToEnd()
            window.click(48, 456)
            assertEquals(listOf("e33", "e32"), opened)
        }
    }

    @Test fun personHistoryOnNarrowWindow() {
        val people = listOf(PersonEntity("p", "Ирина", "OTHER", createdAt = 1, updatedAt = 1))
        val task = EntryEntity("open", "ONE_TIME", "Замена", "Кран — [[Ирина]]", createdAt = 1, updatedAt = 1)
        val note = Notebook.save(null, NoteEdit("n", null,
            NoteDraft("Склад", "Пила — [[Ирина]]", archived = true)), now).entries.getValue("n")
        val docs = Documents(listOf(task, task.copy(id = "done", title = "Ремонт", status = "DONE"), note),
            people, emptyList())
        val opened = linkedSetOf<String>()
        personHistory(docs, opened).use { window ->
            fun visible(): Set<String> {
                opened.clear()
                for (y in 124..360 step 20) window.click(48, y)
                return opened.toSet()
            }
            assertEquals(setOf("open"), visible())
            window.click(90, 24)
            assertEquals(setOf("open", "done"), visible())
            window.click(90, 74)
            assertEquals(setOf("open", "done", "n"), visible())
            if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                val out = File("build/screenshots/person-history.png")
                out.parentFile.mkdirs()
                javax.imageio.ImageIO.write(window.image, "png", out)
            }
            window.click(90, 24)
            assertEquals(setOf("open", "n"), visible())
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun personCardEditInPlace() {
        val person = PersonEntity("p", "Анна", "FRIEND", phone = "+7 000", createdAt = 1, updatedAt = 1)
        val data = PinData(emptyList(), listOf(person), emptyList(), emptyList(), emptyMap())
        var saved: Pair<String, String?>? = null
        Scene(560, 600, 1f) {
            PinTheme(dark = false) {
                Surface {
                    PersonContent(data, "p", 20000, { name, _, _, _, _, contacts ->
                        saved = name to contacts.cleanPhone
                    }, {}, { fail("Карточка закрылась") })
                }
            }
        }.use { window ->
            window.click(490, 560) // Редактировать
            window.click(360, 560) // Отмена без правок возвращает к просмотру.
            window.click(490, 560) // Снова редактировать в том же окне.
            assertNull(saved)
            window.click(320, 56) // конец имени
            val key = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, 'Я')
            assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, 'Я'.code, nativeEvent = key)))
            window.render()
            window.render()
            window.click(490, 560) // Сохранить
            assertEquals("АннаЯ" to "+7 000", saved)
        }
    }

    @Test fun personCardListsEachItem() {
        val people = listOf(PersonEntity("p", "Ирина", "OTHER", createdAt = 1, updatedAt = 1))
        val entries = listOf(EntryEntity("n", "NOTE", "Имущество",
            "- Дрель — [[Ирина]]\n- [ ] Пила — [[people/p|Ирина]]\n- Стол — [[Ирина]]", createdAt = 1, updatedAt = 1))
        val nav = NoteNavigation {}
        val access = DocumentAccess(Documents(entries, people, emptyList())) {}
        Scene(640, 1050, 1f) {
            PinTheme(dark = false) {
                CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                    Surface {
                        PersonContent(PinData(entries, people, emptyList(), emptyList(), emptyMap()), "p", 20000,
                            { _, _, _, _, _, _ -> }, {}, {})
                    }
                }
            }
        }.use { window ->
            if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                val out = File("build/screenshots/person-items.png")
                out.parentFile.mkdirs()
                javax.imageio.ImageIO.write(window.image, "png", out)
            }
            val lines = linkedSetOf<Int>()
            for (y in 180..760 step 16) {
                window.click(44, y)
                nav.request?.sourceLine?.let { lines.add(it) }
                if (lines.size == 3) break
            }
            assertEquals(listOf(0, 1, 2), lines.toList())
        }
    }

    @Test fun housesByFloorCount() {
        val body = "Рябикова 6 — [[Девятиэтажный]]\n- [ ] Рябикова 4 — [[Пятиэтажный]]\n" +
            "- Рябикова 9 — [[Девятиэтажный]]\n- [x] Рябикова 17 — [[Девятиэтажный]]\n" +
            "1. Рябикова 12 — [[Пятиэтажный]]"
        val entries = listOf(
            EntryEntity("r", "NOTE", "Учёт зданий", body, createdAt = 1, updatedAt = 1),
            EntryEntity("9", "NOTE", "Девятиэтажный", "", createdAt = 1, updatedAt = 1),
            EntryEntity("5", "NOTE", "Пятиэтажный", "", createdAt = 1, updatedAt = 1),
        )
        val docs = Documents(entries, emptyList(), emptyList())
        for ((id, count) in listOf("9" to 3, "5" to 2)) {
            val nav = NoteNavigation {}.apply { show(id) }
            Scene(360, 540, 1f) {
                PinTheme(dark = false) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides DocumentAccess(docs) {}) {
                        Surface { NotesPane(entries, emptyList(), emptyList(), 20000, true, {}, { _, _ -> }, files = {}) }
                    }
                }
            }.use { window ->
                assertEquals(count, docs.backlinks("notes/$id").size)
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val out = File("build/screenshots/houses-$id.png")
                    out.parentFile.mkdirs()
                    javax.imageio.ImageIO.write(window.image, "png", out)
                }
            }
        }
    }

    @Test fun multilineTableHasContinuousGrid() {
        val body = """
            | Режим | Кто подключается | Порт |
            | --- | :--- | ---: |
            | Первый | Сервер запрашивает данные у устройства | 100 |
            | Второй | Устройство отправляет данные самостоятельно | 200 |
        """.trimIndent()
        val access = DocumentAccess(Documents(emptyList(), emptyList(), emptyList())) {}
        for (width in listOf(324, 720)) {
            var grid = Color.Unspecified
            Scene(width, 560, 1f) {
                PinTheme(dark = true) {
                    grid = MaterialTheme.colorScheme.outlineVariant
                    CompositionLocalProvider(LocalDocuments provides access) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            NotePreview(body, setOf("notes/n"))
                        }
                    }
                }
            }.use { window ->
                val box = requireNotNull(window.box(grid))
                assertEquals(width, box.width)
                for (x in listOf(0, width / 3, 2 * width / 3, width - 1)) {
                    assertTrue("Разрыв в столбце x=$x при ширине $width", (box.top until box.bottom).all { window.has(x, it, grid) })
                }
                val lines = (box.top until box.bottom).count { y -> (0 until width).all { window.has(it, y, grid) } }
                assertEquals(4, lines)
            }
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun previewAfterTypingInLongNote() {
        val note = NoteDraft("Дневник", "Обмеры\n" + "Стена на кухне, 240 см.\n".repeat(300) + "- [ ] Сверить размеры")
        val data = mutableStateOf(Edits.saveNote(empty, NoteEdit("n", null, note), now))
        val nav = NoteNavigation {}.apply { show("n") }
        var saved = 0
        fun save(edit: NoteEdit) {
            saved++
            data.value = Edits.saveNote(data.value, edit, now + 1000L * saved)
        }
        Scene(600, 680, 1f) {
            PinTheme(dark = true) {
                val entries = data.value.entries
                val access = DocumentAccess(Documents(entries, emptyList(), emptyList())) {}
                CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                    Surface { NotesPane(entries, emptyList(), emptyList(), 20000, true, ::save, { _, _ -> }, files = {}) }
                }
            }
        }.use { window ->
            fun ctrlE() {
                val key = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, AwtKeyEvent.CTRL_DOWN_MASK, AwtKeyEvent.VK_E, 'e')
                assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.E, KeyEventType.KeyDown, 'e'.code, isCtrlPressed = true, nativeEvent = key)))
                window.render()
                window.render()
            }
            fun type(ch: Char) {
                val key = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_TYPED, 0, 0, AwtKeyEvent.VK_UNDEFINED, ch)
                assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.Unknown, KeyEventType.Unknown, ch.code, nativeEvent = key)))
                window.render()
            }
            ctrlE()
            type('Ж')
            window.click(500, 28) // Просмотр сразу после ввода
            assertEquals("Ж" + note.body, data.value.byId.getValue("n").body)
            ctrlE()
            type('Я')
            ctrlE()
            ctrlE() // после второго перехода в просмотр клавиатура по-прежнему работает
        }
        assertEquals(2, saved)
        val zone = java.time.ZoneOffset.UTC
        val reopened = PinData.read(Edits.toBytes(data.value, zone), zone, now + 3000)
        assertEquals(note.copy(body = "ЖЯ" + note.body), NoteDraft.of(reopened.byId.getValue("n")))
    }

    @Test fun mouseDragMovesOnlyOnFolderInSidebarOrCompactPanel() {
        val initial = draft.copy(folder = "")
        val data = Edits.saveNote(empty, NoteEdit("n", null, initial), now)
        val access = DocumentAccess(Documents(data.entries, data.people, data.lists)) {}
        for (wide in listOf(true, false)) {
            val nav = NoteNavigation {}
            val options = PlannerOptions().apply { this["noteFolders"] = "Дом" }
            val changes = mutableListOf<NoteEdit>()
            Scene(if (wide) 1160 else 600, 680, 1f) {
                PinTheme(dark = true) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access, LocalPlanner provides options) {
                        Surface { NotesPane(data.entries, emptyList(), emptyList(), 20000, true, changes::add, { _, _ -> }, files = {}) }
                    }
                }
            }.use { window ->
                val start = Offset(if (wide) 315f else 160f, 190f)
                val folder = if (wide) Offset(70f, 480f) else Offset(190f, 590f)
                fun send(kind: PointerEventType, point: Offset, pressed: Boolean) {
                    val pointer = ComposeScenePointer(PointerId(0), point, pressed, PointerType.Mouse)
                    window.scene.sendPointerEvent(kind, listOf(pointer), buttons = PointerButtons(isPrimaryPressed = pressed))
                    window.render()
                }
                for (destination in listOf(Offset(250f, 360f), folder)) {
                    send(PointerEventType.Move, start, false)
                    send(PointerEventType.Press, start, true)
                    send(PointerEventType.Move, start + Offset(16f, 8f), true)
                    send(PointerEventType.Move, folder, true)
                    assertTrue(changes.isEmpty())
                    send(PointerEventType.Release, destination, false)
                    assertNull(nav.flushEditor)
                    if (destination != folder) assertTrue(changes.isEmpty())
                }
                assertEquals("wide=$wide", listOf(NoteEdit("n", initial, initial.copy(folder = "Дом"))), changes)
                window.click(start.x.toInt(), start.y.toInt())
                assertNotNull(nav.flushEditor)
            }
        }
    }

    @Test fun rightClickAndPinWithoutOpeningEditor() {
        val data = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val nav = NoteNavigation {}
        val changes = mutableListOf<NoteEdit>()
        val access = DocumentAccess(Documents(data.entries, data.people, data.lists)) {}
        Scene(600, 680, 1f) {
            PinTheme(dark = true) {
                CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                    Surface { NotesPane(data.entries, emptyList(), emptyList(), 20000, true, changes::add, { _, _ -> }, files = {}) }
                }
            }
        }.use { window ->
            fun pointer(pressed: Boolean) = listOf(ComposeScenePointer(PointerId(0), Offset(85f, 205f), pressed, PointerType.Mouse))
            window.scene.sendPointerEvent(PointerEventType.Move, pointer(false))
            window.scene.sendPointerEvent(PointerEventType.Press, pointer(true), buttons = PointerButtons(isSecondaryPressed = true))
            window.scene.sendPointerEvent(PointerEventType.Release, pointer(false))
            repeat(5) { window.render() }
            assertNull(nav.flushEditor)
            window.click(465, 276)
            assertEquals(draft.copy(pinned = true), changes.single().after)
        }
    }

    @Test fun emptyFoldersMoveAndDeleteSurviveReopen() {
        assertEquals("Дом/Лето", folderPath(" Дом / Лето "))
        for (invalid in listOf("", "Дом//Лето", "../Дом", "Дом/.", "Дом\nПапка", "/Дом")) assertNull(folderPath(invalid))
        val folders = noteFolders(listOf(draft), "Дом/Лето\nПустая")
        assertEquals(setOf("Дом", "Дом/Ремонт", "Дом/Лето", "Пустая"), folders.keys)
        assertEquals(0, noteShelves(listOf(draft), folders).single { it.path == "Пустая" }.count)
        val zone = java.time.ZoneOffset.UTC
        val data = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val moved = draft.inFolder(folders.getValue("Дом/Лето"))
        val updated = Edits.saveNote(data, NoteEdit("n", draft, moved), now + 1000)
        val reopened = PinData.read(Edits.toBytes(updated, zone), zone, now + 2000)
        assertEquals(moved, NoteDraft.of(reopened.entries.single()))
        val trash = moved.copy(trashed = true)
        val confirm = NoteEdit("n", trash, trash, purge = true)
        assertSame(reopened, Edits.saveNote(reopened, confirm, now + 3000))
        val removed = Edits.saveNote(reopened, NoteEdit("n", moved, trash), now + 4000)
        val deleted = Edits.saveNote(removed, confirm, now + 5000)
        assertTrue(PinData.read(Edits.toBytes(deleted, zone), zone, now + 6000).byId.getValue("n").deleted)
    }

    @Test fun clickChecklistInPreviewAndReopenFile() {
        val note = NoteDraft("Список", "- [ ] Кисть\n- [ ] [[tasks/t|Краска]]")
        val data = Edits.saveNote(empty, NoteEdit("n", null, note, TaskDraft("Краска", day = 20000), "t"), now)
        val nav = NoteNavigation {}.apply { show("n") }
        val changes = mutableListOf<NoteEdit>()
        val opened = mutableListOf<String>()
        val access = DocumentAccess(Documents(data.entries, data.people, data.lists)) { opened.add(it.key) }
        Scene(600, 680, 1f) {
            PinTheme(dark = true) {
                CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides access) {
                    Surface { NotesPane(data.entries, emptyList(), emptyList(), 20000, true, changes::add, { _, _ -> }, files = {}) }
                }
            }
        }.use { window ->
            window.click(94, 137) // текст обычного пункта
            window.click(50, 193) // флажок пункта с задачей
            nav.flushEditor?.invoke()
            assertTrue(opened.isEmpty())
            window.click(97, 193) // сама ссылка
            assertEquals(listOf("tasks/t"), opened)
        }
        val saved = changes.fold(data) { state, change -> Edits.saveNote(state, change, now + 1000, 20000) }
        val zone = java.time.ZoneOffset.UTC
        val reopened = PinData.read(Edits.toBytes(saved, zone), zone, now + 2000)
        assertEquals(note.body.replace("[ ]", "[x]"), reopened.byId.getValue("n").body)
        assertEquals("DONE", reopened.byId.getValue("t").status)
        assertEquals(1, reopened.journal.count { it.event == JournalEvent.DONE && it.entryId == "t" })
    }

    @Test fun chatNotesJoinCurrentFileOnce() {
        val existing = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val bytes = ChatNotesTest.archive()
        val notes = ChatNotes.read(bytes.inputStream())
        val (updated, count) = Edits.importChatNotes(existing, notes, now)
        assertEquals(1, count)
        val zone = java.time.ZoneOffset.UTC
        val reopened = PinData.read(Edits.toBytes(updated, zone), zone, now)
        assertEquals(draft, NoteDraft.of(reopened.byId.getValue("n")))
        val note = notes.single()
        assertEquals(note.draft, NoteDraft.of(reopened.byId.getValue(note.id)))
        assertSame(reopened, Edits.importChatNotes(reopened, notes, now + 100).first)
        assertEquals(note.id, PinData.read(bytes, zone, now).entries.single().id)
    }

    @Test fun commitAndCheckFromWindows() {
        val data = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val start = draft.body.indexOf("краску")
        val created = Edits.saveNote(data, Notebook.task("n", draft, start, start, TaskDraft("Краска", day = 20000), "t"), now + 1000)
        val done = Edits.setDone(created, "t", true, 20000, now + 2000)
        assertTrue(done.byId.getValue("n").body.contains("- [x] [[tasks/t|Краска]]"))
        val undone = Edits.setDone(done, "t", false, 20000, now + 3000)
        assertEquals(created.byId.getValue("n").body, undone.byId.getValue("n").body)
    }

    @Test fun compactLinksKeepEveryVisibleCursorPosition() {
        val text = "## [[notes/n|Смета]]\r\n![[people/p|Анна]] и `[[notes/a|код]]`"
        val compact = NoteMarkup(Color.Red).filter(AnnotatedString(text))
        assertEquals("## [[Смета]]\r\n![[Анна]] и `[[notes/a|код]]`", compact.text.text)
        val map = compact.offsetMapping
        for (i in 0..compact.text.length) assertEquals(i, map.originalToTransformed(map.transformedToOriginal(i)))
        for (i in 1..text.length) assertTrue(map.originalToTransformed(i) >= map.originalToTransformed(i - 1))
        assertEquals(text.indexOf("Смета"), map.transformedToOriginal(compact.text.text.indexOf("Смета")))
    }

    @OptIn(InternalComposeUiApi::class)
    @Test fun quickSwitchShortcutAndSidebarCreation() {
        val navigation = NoteNavigation {}
        val help = WindowHelp()
        val native = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, AwtKeyEvent.CTRL_DOWN_MASK, AwtKeyEvent.VK_O, 'o')
        val event = KeyEvent(Key.O, KeyEventType.KeyDown, 'o'.code, isCtrlPressed = true, nativeEvent = native)
        assertFalse(help.onKey(event))
        help.switchNote = navigation::switch
        assertTrue(help.onKey(event))
        assertTrue(navigation.switching)
        navigation.switching = false
        val docs = Documents(emptyList(), emptyList(), emptyList())
        val changes = mutableListOf<NoteEdit>()
        Scene(1160, 720, 1f) {
            PinTheme(dark = true) {
                CompositionLocalProvider(LocalNotes provides navigation, LocalDocuments provides DocumentAccess(docs) {}) {
                    Surface { NotesPane(emptyList(), emptyList(), emptyList(), 20000, true, changes::add, { _, _ -> }, files = {}) }
                }
            }
        }.use { window ->
            window.click(75, 276) // шаблоны
            window.click(360, 686)
            assertTrue(changes.single().after.template)
            val edit = AwtKeyEvent(Canvas(), AwtKeyEvent.KEY_PRESSED, 0, AwtKeyEvent.CTRL_DOWN_MASK, AwtKeyEvent.VK_E, 'e')
            assertTrue(window.scene.sendKeyEvent(KeyEvent(Key.E, KeyEventType.KeyDown, 'e'.code, isCtrlPressed = true, nativeEvent = edit)))
            window.render()
        }
    }

    @Test fun centeredGraphOpensDocumentAfterZoomAndReset() {
        val data = Edits.saveNote(empty, NoteEdit("n", null, draft), now)
        val docs = Documents(data.entries, data.people, data.lists)
        val opened = mutableListOf<String>()
        Scene(360, 720, 1f) {
            PinTheme(dark = true) {
                Surface { NoteGraph(docs, "notes/n", {}, { opened.add(it.key) }) }
            }
        }.use { window ->
            window.click(254, 690) // увеличить
            window.click(180, 690) // по центру
            window.click(28, 180)  // пустое место
            assertTrue(opened.isEmpty())
            window.click(180, 354)
            assertEquals(listOf("notes/n"), opened)
        }
    }

    @Test fun editorAndGraphAtThreeWidths() {
        val examples = listOf(
            "n" to draft.copy(body = "В субботу собираем стеллаж у окна. На всё есть два дня.\n## План на выходные\n- [x] Снять размеры\n- [ ] Выбрать краску\n- [ ] Забрать доски\n## Материалы\n![[Смета]]", pinned = true),
            "s" to NoteDraft("Смета", "| Материал | Цена |\n| --- | --- |\n| Краска | 700 ₽ |\n| Сосна | 1 800 ₽ |\n![[Мастерская]]", "покупки", "Дом/Ремонт"),
            "j" to NoteDraft("Прогулка у реки", "Завтрак на набережной. На обратном пути заехали в мастерскую.", journalDay = 20368),
            "l" to NoteDraft("Что почитать", "Урсула Ле Гуин, «Волшебник Земноморья»\nСтанислав Лем, «Солярис»", "книги", "Личное"),
            "m" to NoteDraft("Встреча в пятницу", "Обсудить сроки. Показать новый макет.", "работа"),
            "a" to NoteDraft("Старые замеры", "Вместо них см. [[Мастерская]].", archived = true),
        )
        var data = empty
        for ((i, pair) in examples.withIndex()) {
            data = Edits.saveNote(data, NoteEdit(pair.first, null, pair.second), now - i * 86400000L)
        }
        val docs = Documents(data.entries, data.people, data.lists)
        for (width in listOf(320, 360, 800, 1160)) for (screen in listOf("preview", "graph", "write", "list", "switch")) {
            val nav = NoteNavigation {}
            if (screen == "switch") nav.switch()
            if (screen == "preview") nav.show("n") else if (screen == "write") nav.show(draft = NoteDraft("Мастерская"))
            val scene = ImageComposeScene(width, if (width == 320) 360 else 720, Density(1f)) {
                PinTheme(dark = width != 800) {
                    CompositionLocalProvider(LocalNotes provides nav, LocalDocuments provides DocumentAccess(docs) {}) {
                        Surface {
                            if (screen == "graph") NoteGraph(docs, "", {}, {})
                            else NotesPane(data.entries, emptyList(), emptyList(), 20370, width >= 800, {}, { _, _ -> }, files = {})
                        }
                    }
                }
            }
            try {
                repeat(4) { scene.render(it * 300_000_000L).close() }
                val bytes = scene.render(1500_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes
                assertTrue(bytes.size > 2000)
                if (System.getenv("PIN_NOTES_SCREENSHOTS") == "1") {
                    val out = File("build/screenshots/notes-" + width + "-" + screen + ".png")
                    out.parentFile.mkdirs()
                    out.writeBytes(bytes)
                }
            } finally { scene.close() }
        }
    }
}
