package com.sonnik.pin.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.HabitInfo
import androidx.compose.foundation.layout.Column
import com.sonnik.pin.data.ReviewAction
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.data.RecordEdits
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import androidx.activity.compose.setContent
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.PinStyle
import com.sonnik.pin.engine.Priority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.key
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import com.sonnik.pin.engine.tr
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.TaskStatus
import com.sonnik.pin.engine.TodayBoard
import java.time.LocalDate
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * «Сегодня» после разбора внешнего вида: задачи дня — первыми, под строкой добавления (привычки и перенесённые — за ними);
 * разбор перенесённых — действием в заголовке раздела, а не второй плашкой над ним с тем же числом; «На завтра» и
 * «Не получилось выполнить» — пунктами меню за «⋮» в конце строки (кружок с крестиком читался как «убрать из списка»).
 * Проверяется, что ушло наружу с каждого нажатия.
 *
 * Экран собирается прямо на окне с готовым [PinUi], все шаги — в одном тесте, окно — лёгкая [QuickAddActivity]: как
 * в [ScreenGuardsTest].
 */
@RunWith(AndroidJUnit4::class)
// При разных радиусах углов верхней и нижней строки Compose проверяет попадание
// через Path. Нужна реализация Android, как у экранных снимков.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "ru-w400dp-h860dp-xxhdpi")
class TodayLookTest {
    @get:Rule
    val compose: AndroidComposeTestRule<ActivityScenarioRule<QuickAddActivity>, QuickAddActivity> = createAndroidComposeRule()

    /** Понедельник, 14 декабря 2026. */
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun entry(id: String, title: String, day: Long? = today, original: Long? = day, rollovers: Int = 0, type: EntryType = EntryType.ONE_TIME) =
        EntryEntity(
            id = id, type = type.name, title = title, dueDay = day, originalDay = original, rollovers = rollovers,
            status = TaskStatus.OPEN.name, createdAt = t0 + id.hashCode(), updatedAt = t0,
        )

    private fun ui(entries: List<EntryEntity>): PinUi {
        val byId = entries.associateBy { it.id }
        return PinUi(
            today = today,
            board = TodayBoard.build(entries.mapNotNull { it.toSnapshot() }, today, doneDayOf = { byId[it.id]?.completedDay }),
            entries = byId,
            settings = SettingsEntity(),
        )
    }

    private val entries = listOf(
        entry("1", "Помыть машину", original = today - 2, rollovers = 2),
        entry("2", "Звонок"),
        entry("3", "Зарядка", type = EntryType.RECURRING),
    )

    private val opened = mutableListOf<String>()
    private val moved = mutableListOf<String>()
    private val toggled = mutableListOf<String>()
    private val failed = mutableListOf<String>()
    private var reviewed = 0
    private var adds = 0

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun largeTextKeepsCardActionsAndDayTargets() {
        var edits = 0
        val days = mutableListOf<Long>()
        val changes = mutableListOf<Boolean>()
        val habit = HabitInfo("h", startDay = today - 5, doneDays = setOf(today), markMinutes = mapOf(today to 765))
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                        Column {
                            DetailsBar("Привычка", HelpTopic.HABITS, {}) { edits++ }
                            LastWeek(habit, today, days::add)
                            SettingSwitch("Сводка", "Утром", false, changes::add)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Привычка").assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        compose.onNodeWithContentDescription("Редактировать").assertIsDisplayed().performTouchInput { click() }
        assertEquals(1, edits)
        compose.onNodeWithContentDescription(RuText.dateWithYear(today)).assertIsOn()
            .assertWidthIsAtLeast(48.dp).performTouchInput { click() }
        compose.onNodeWithContentDescription(RuText.dateWithYear(today - 1)).assertIsOff().performTouchInput { click() }
        assertEquals(listOf(today, today - 1), days)
        compose.onNodeWithText("Сводка").assertIsOff().performTouchInput { click() }
        assertEquals(listOf(true), changes)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w600dp-h1000dp-mdpi")
    fun todayActionsMatrix() {
        val theme = (compose.activity.application as PinApp).themeSettings
        val scale = theme.uiScale.value
        val lang = theme.language.value
        val style = theme.style.value
        val palette = theme.palette.value
        val mode = theme.mode.value
        val selected = mutableStateOf<VisualCase?>(null)
        var frame = androidx.compose.ui.geometry.Rect.Zero
        try {
            compose.runOnUiThread {
                compose.activity.setContent {
                    selected.value?.let { case ->
                        key(case) {
                            Box(Modifier.size(case.width.dp, case.height.dp).onGloballyPositioned {
                                frame = it.boundsInWindow()
                            }) {
                                PinTheme {
                                    val state = androidx.compose.runtime.remember { ui(case.tasks(today)) }
                                    TodayScreen(state, {}, { adds++ }, { _, _ -> }, {})
                                }
                            }
                        }
                    }
                }
            }
            for ((i, case) in VisualCase.matrix(phone = true).withIndex()) {
                compose.runOnIdle {
                    theme.setLanguage(case.lang)
                    theme.setUiScale(case.scale)
                    theme.setMode(if (case.dark) ThemeMode.DARK else ThemeMode.LIGHT)
                    theme.setPalette(case.palette)
                    theme.setStyle(case.style)
                    selected.value = case
                }
                compose.waitForIdle()
                val label = tr("Справка по разделу «{0}»", tr("Сегодня"))
                val help = compose.onNode(hasClickAction() and hasContentDescription(label)).assertIsDisplayed()
                    .fetchSemanticsNode().boundsInWindow
                compose.runOnUiThread {
                    val view = compose.activity.window.decorView
                    val bitmap = Bitmap.createBitmap(case.width, case.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.translate(-frame.left, -frame.top)
                    view.draw(canvas)
                    case.output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    // На прозрачном фоне значок мог оставаться чёрным даже в ночном режиме.
                    // Сравниваем штрих вопроса внутри кольца с фоном сразу за его краем.
                    val x = (help.center.x - frame.left).toInt()
                    val y = (help.center.y - frame.top).toInt()
                    val background = ComposeColor(bitmap.getPixel(x + 14, y))
                    val ratio = (x - 6..x + 6).maxOf { px ->
                        (y - 6..y + 6).maxOf { py -> contrast(background, ComposeColor(bitmap.getPixel(px, py))) }
                    }
                    bitmap.recycle()
                    assertTrue("Контраст справки ${case.name} = $ratio", ratio >= 3f)
                }
                val dates = mutableListOf<TextLayoutResult>()
                compose.onNodeWithText("14", substring = true).assertIsDisplayed()
                    .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(dates) }
                val date = dates.single()
                val title = date.layoutInput.text.text
                // У строки и целочисленной рамки разное округление. Сверяем последний
                // видимый символ и реальную границу текста с точностью до пикселя.
                assertEquals("Видимая часть даты ${case.name} $title", title.length, date.getLineEnd(0, visibleEnd = true))
                assertTrue("Обрезана дата ${case.name} $title, край ${date.getLineRight(0)} из ${date.size.width}",
                    !date.isLineEllipsized(0) && date.getLineRight(0) <= date.size.width + 1f)
                val add = compose.onNode(hasClickAction() and hasText(tr("Задача"))).assertIsDisplayed()
                val bounds = add.fetchSemanticsNode().boundsInWindow
                assertTrue(case.name, help.right <= frame.right && help.center.x > frame.left + frame.width * .85f &&
                    help.top >= frame.top && help.bottom <= frame.top + frame.height * .25f)
                assertTrue(case.name, bounds.width >= 64 && bounds.height >= 32 &&
                    bounds.left >= frame.left && bounds.right <= frame.right &&
                    bounds.top >= frame.top && bounds.bottom <= frame.bottom)
                add.performTouchInput { click() }
                compose.waitForIdle()
                assertEquals(case.name, i + 1, adds)
            }
        } finally {
            compose.runOnIdle {
                selected.value = null
                theme.setLanguage(lang)
                theme.setUiScale(scale)
                theme.setMode(mode)
                theme.setPalette(palette)
                theme.setStyle(style)
            }
        }
    }

    @Test
    fun motionModesAreAccessibleAndRemembered() {
        val prefs = mutableMapOf("motion" to "0")
        fun settings() = PlannerOptions({ prefs[it].orEmpty() }, { k, v -> prefs[k] = v })
        val options = settings()
        compose.runOnUiThread {
            compose.activity.setContent {
                androidx.compose.material3.MaterialTheme {
                    androidx.compose.runtime.CompositionLocalProvider(LocalPlanner provides options) {
                        MotionChoices(options)
                    }
                }
            }
        }
        compose.onNodeWithText(tr("Выключены")).assertIsSelected()
        for ((label, mode) in listOf("Минимальные" to MotionMode.MINIMAL, "Полные" to MotionMode.FULL, "Выключены" to MotionMode.OFF)) {
            compose.onNodeWithText(tr(label)).assertIsDisplayed().performClick().assertIsSelected()
            assertEquals(mode, settings().motionMode)
            assertEquals(mode != MotionMode.OFF, settings().motion)
        }
    }

    @Test
    fun importantRowKeepsStaticBorderWithoutMotionAndLosesItOnCheck() {
        val colors = staticColorScheme(ThemePalette.CRYSTAL, dark = true)
        val options = PlannerOptions().apply { this["motion"] = "0" }
        val entry = entry("task", "Отправить смету")
        val task = mutableStateOf(entry.toSnapshot()!!)
        val checking = mutableStateOf(false)
        compose.runOnUiThread {
            compose.activity.setContent {
                androidx.compose.material3.MaterialTheme(colorScheme = colors) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalPlanner provides options) {
                        TaskPulseHost {
                            Surface(Modifier.fillMaxSize()) {
                                androidx.compose.foundation.layout.Column {
                                    TaskRow(task.value, entry, today, false, null,
                                        onOpen = { opened += entry.id }, onToggle = {}, onBody = {},
                                        completing = checking.value, part = TodayPart(true, true))
                                }
                            }
                        }
                    }
                }
            }
        }
        val title = compose.onNodeWithText(entry.title)
        fun edge(): Int {
            val bounds = title.fetchSemanticsNode().boundsInWindow
            return compose.runOnUiThread {
                val view = compose.activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                try {
                    view.draw(Canvas(bitmap))
                    val margin = (17 * view.resources.displayMetrics.density).toInt()
                    bitmap.getPixel(view.width - margin, bounds.center.y.toInt())
                } finally {
                    bitmap.recycle()
                }
            }
        }
        val ordinary = edge()
        compose.runOnIdle { task.value = task.value.copy(priority = Priority.HIGH) }
        val important = edge()
        assertTrue(Color.blue(important) > Color.blue(ordinary) + 60)
        compose.mainClock.advanceTimeBy(2400L)
        assertEquals(important, edge())
        title.performClick()
        compose.runOnIdle { checking.value = true }
        assertEquals(ordinary, edge())
        assertEquals(listOf(entry.id), opened)
    }

    @Test
    fun addButtonsUseTodayStyleAcrossTabs() {
        val style = mutableStateOf(PinStyle.ENAMEL)
        val tab = mutableStateOf(Tab.TODAY)
        val state = ui(emptyList())
        val colors = staticColorScheme(ThemePalette.CRYSTAL, dark = true)
        val clicked = mutableListOf<Tab>()
        val add = { clicked += tab.value }
        compose.runOnUiThread {
            compose.activity.setContent {
                androidx.compose.material3.MaterialTheme(colorScheme = colors) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalStyle provides style.value) {
                        when (tab.value) {
                            Tab.TODAY -> TodayScreen(state, {}, add, { _, _ -> }, {})
                            Tab.CALENDAR -> CalendarScreen(state, { _, _ -> flowOf(emptyList()) }, {}, { add() }, { _, _ -> }, {})
                            Tab.PEOPLE -> PeopleScreen(state, {}, add, {})
                            Tab.PLANS -> PlansScreen(state, { assertEquals(null, it); add() }, {})
                            Tab.HABITS -> HabitsTabScreen(state, { assertEquals(null, it); add() }, {}, {}, {})
                            else -> error("Вкладка без кнопки добавления")
                        }
                    }
                }
            }
        }
        val labels = mapOf(Tab.TODAY to "Задача", Tab.CALENDAR to "Задача", Tab.PEOPLE to "Человек",
            Tab.PLANS to "План", Tab.HABITS to "Привычка")
        for (theme in PinStyle.entries) {
            val fill = if (theme == PinStyle.CLASSIC) colors.secondaryContainer else colors.primary
            val corners = when (theme) {
                PinStyle.HACKER -> listOf(true, false, false, true)
                PinStyle.NOTEBOOK -> List(4) { true }
                else -> List(4) { false }
            }
            for ((target, label) in labels) {
                compose.runOnIdle {
                    style.value = theme
                    tab.value = target
                }
                val button = compose.onNodeWithText(label).assertIsDisplayed()
                val bounds = button.fetchSemanticsNode().boundsInWindow
                compose.runOnUiThread {
                    val view = compose.activity.window.decorView
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    try {
                        view.draw(Canvas(bitmap))
                        val dp = view.resources.displayMetrics.density
                        // Высота заливки 40 dp, зона нажатия может быть выше.
                        val dx = 3 * dp
                        val top = bounds.center.y - 17 * dp
                        val bottom = bounds.center.y + 17 * dp
                        fun filled(x: Float, y: Float) = bitmap.getPixel(x.toInt(), y.toInt()) == fill.toArgb()
                        assertTrue("$theme / $target", filled(bounds.left + 8 * dp, bounds.center.y))
                        assertEquals("$theme / $target", corners, listOf(
                            filled(bounds.left + dx, top), filled(bounds.right - dx, top),
                            filled(bounds.left + dx, bottom), filled(bounds.right - dx, bottom),
                        ))
                        // На 5 dp от угла у «Севера» уже заливка, у овальной кнопки ещё фон.
                        assertEquals("$theme / $target", theme in listOf(PinStyle.NORTH, PinStyle.NOTEBOOK, PinStyle.HACKER),
                            filled(bounds.left + 5 * dp, bounds.center.y - 15 * dp))
                    } finally {
                        bitmap.recycle()
                    }
                }
                button.performClick()
            }
            assertEquals(theme.name, labels.keys.toList(), clicked)
            clicked.clear()
        }
    }

    @Test
    fun iconOnlyAddButtonKeepsLabelAndTargetWhenStyleChanges() {
        val style = mutableStateOf(PinStyle.ENAMEL)
        var clicks = 0
        compose.runOnUiThread {
            compose.activity.setContent {
                androidx.compose.runtime.CompositionLocalProvider(LocalStyle provides style.value) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                        AddEntryButton("Новый список", iconOnly = true) { clicks++ }
                    }
                }
            }
        }
        for (theme in PinStyle.entries) {
            compose.runOnIdle { style.value = theme }
            compose.onNode(hasContentDescription("Новый список")).assertIsDisplayed()
                .assertWidthIsEqualTo(56.dp).assertHeightIsEqualTo(56.dp).performClick()
        }
        assertEquals(PinStyle.entries.size, clicks)
    }

    @Test
    fun lakeLayersFollowTheNightSliceOnAndroid() {
        // Фрагмент с котом и причалом без масштабирования. У ночного среза
        // верхняя кромка настила на три пикселя выше дневной.
        val frame = IntRect(-1000, -244, 774, 197)
        val bitmap = Bitmap.createBitmap(220, 197, Bitmap.Config.ARGB_8888)
        try {
            val canvas = androidx.compose.ui.graphics.Canvas(bitmap.asImageBitmap())
            for (dark in listOf(false, true)) {
                val layers = WallpaperLayers(Panorama.LAKE, frame, dark)
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(220f, 197f)) {
                    layers.distant(this) { drawRect(ComposeColor.Blue) }
                    layers.main(this) { drawRect(ComposeColor.Green) }
                    layers.foreground(this) { drawRect(ComposeColor.Red) }
                }
                assertEquals(Color.GREEN, bitmap.getPixel(120, 60)) // кот
                assertEquals(Color.RED, bitmap.getPixel(196, 136)) // настил
                assertEquals(Color.BLUE, bitmap.getPixel(196, 160)) // вода под настилом
                assertEquals(if (dark) Color.RED else Color.BLUE, bitmap.getPixel(196, 126))
            }
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    fun wallpapersFollowStyleAndPaletteWithoutMovingAddButton() {
        val theme = (compose.activity.application as PinApp).themeSettings
        val style = theme.style.value
        val palette = theme.palette.value
        val mode = theme.mode.value
        val black = theme.pureBlack.value
        val enabled = theme.planner["wallpaper"]
        // Свободные от текста участки неба и горизонта.
        fun lights(from: Int = 82, to: Int = 90): List<Int> {
            compose.waitForIdle()
            return compose.runOnUiThread {
                val view = compose.activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                val pixels = buildList {
                    for (y in view.height * from / 100 until view.height * to / 100 step 3) {
                        for (x in view.width * 63 / 100 until view.width * 97 / 100 step 3) {
                            add(bitmap.getPixel(x, y))
                        }
                    }
                }
                bitmap.recycle()
                pixels
            }
        }
        try {
            theme.planner.wallpaperEnabled = true
            theme.setMode(ThemeMode.DARK)
            theme.setPureBlack(false)
            theme.setPalette(ThemePalette.CRYSTAL)
            theme.setStyle(PinStyle.HACKER)
            // До и после возврата рисунка сравниваются пиксели одного статичного кадра.
            show(listOf(entry("1", "Покормить кота")), PlannerOptions().apply { motionMode = MotionMode.MINIMAL })
            val add = compose.onNodeWithText("Задача")
            val pos = add.fetchSemanticsNode().boundsInRoot
            assertTrue(lights().count { Color.blue(it) - Color.red(it) > 80 } > 100)
            // Выше самой иллюстрации свет виден и без анимации. Чёрный фон остаётся чёрным.
            assertTrue(lights(61, 65).distinct().size > 5)
            theme.setPureBlack(true)
            assertEquals(listOf(Color.BLACK), lights(61, 65).distinct())
            theme.setPureBlack(false)
            theme.setPalette(ThemePalette.OVERDRIVE)
            assertTrue(lights().count { Color.red(it) - Color.blue(it) > 60 } > 100)
            assertEquals(pos, add.fetchSemanticsNode().boundsInRoot)
            add.performClick()
            assertEquals(1, adds)
            val seen = mutableSetOf<Int>()
            for (current in PinStyle.entries) {
                theme.setStyle(current)
                val pixels = lights()
                assertTrue(current.name, pixels.distinct().size > 20)
                assertTrue(current.name, seen.add(pixels.hashCode()))
            }
            theme.setStyle(PinStyle.NORTH)
            theme.setPalette(ThemePalette.DYNAMIC)
            val colors = lights()
            assertTrue(colors.distinct().size > 20)
            theme.planner.wallpaperEnabled = false
            assertEquals(1, lights().distinct().size)
            theme.planner.wallpaperEnabled = true
            assertEquals(colors, lights())
        } finally {
            theme.planner["wallpaper"] = enabled
            theme.setPureBlack(black)
            theme.setStyle(style)
            theme.setPalette(palette)
            theme.setMode(mode)
        }
    }

    @Test
    fun tasksScrollBehindAddButtonAndLastItemStaysClear() {
        show((1..25).map { entry(it.toString(), "Дело $it") })
        val list = compose.onNode(hasScrollToIndexAction())
        val add = compose.onNodeWithText("Задача")
        val button = add.fetchSemanticsNode().boundsInRoot
        // В середине списка строки занимают всю высоту, в конце последняя строка целиком над кнопкой.
        val viewport = list.fetchSemanticsNode().boundsInRoot
        assertTrue(viewport.top < button.top && viewport.bottom >= button.bottom)
        list.performScrollToIndex(10)
        assertTrue(list.fetchSemanticsNode().boundsInRoot.bottom >= add.fetchSemanticsNode().boundsInRoot.bottom)

        list.performScrollToKey("archive")
        val archive = compose.onNodeWithText("Архив выполненных", substring = true).assertIsDisplayed()
        assertTrue(archive.fetchSemanticsNode().boundsInRoot.bottom <= button.top)
        add.performClick()
        assertEquals(1, adds)
    }

    @Test
    fun habitPauseHasDistinctDurationsAndCanBeCancelled() {
        val design = mutableStateOf(HabitDesign())
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    androidx.compose.foundation.layout.Column {
                        HabitOptions(design.value, today) { design.value = it }
                    }
                }
            }
        }
        compose.onNodeWithText("Свой срок").performClick()
        compose.onNodeWithText("Готово").assertIsNotEnabled()
        compose.onNodeWithText("Сколько дней").performTextInput("45")
        compose.onNodeWithText("Готово").performClick()
        assertEquals(listOf(today..today + 44), design.value.breaks)
        for (n in listOf(1, 7, 14, 30)) {
            compose.onNodeWithText(if (n == 1) "1 день" else "$n дней").performClick()
            assertEquals(listOf(today..today + n - 1), design.value.breaks)
        }
        compose.onNodeWithText("Без паузы").performClick()
        assertTrue(design.value.breaks.isEmpty())
    }

    @Test
    fun newHabitStartsInEditor() {
        var saved: String? = null
        var closed = 0
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    HabitScreen(ui(emptyList()), null, onSave = { title, _, _ -> saved = title },
                        onPause = {}, onToggle = {}, onDelete = {}, onClose = { closed++ })
                }
            }
        }
        compose.onNodeWithText("Редактировать").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("Зарядка")
        compose.onNodeWithText("Сохранить").performClick()
        assertEquals("Зарядка", saved)
        assertEquals(1, closed)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun habitOpensInViewModeAndDiscardRestoresTheDetails() {
        val entry = entry("h", "Плавание", day = null, type = EntryType.HABIT)
            .copy(repeatAnchor = today - 5, timeMinutes = 480)
        val info = com.sonnik.pin.engine.HabitInfo("h", startDay = today - 5,
            doneDays = setOf(today - 5, today - 4, today - 3, today - 1),
            markMinutes = mapOf(today - 1 to 490), icon = "🏊")
        val state = ui(listOf(entry)).copy(habits = listOf(info))
        var closed = 0
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    HabitScreen(state, "h", onSave = { _, _, _ -> error("save") },
                        onPause = {}, onToggle = { error("toggle") }, onDelete = { error("delete") }, onClose = { closed++ })
                }
            }
        }
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("🏊 Плавание").assertIsDisplayed()
        for (text in listOf("Текущая серия", "1", "Лучшая серия", "3", "Всего выполнений", "4",
            "Выполнение плана", "80%", "По плану за всё время: 4 из 5", "Календарь отметок",
            "14 декабря 2026 · По плану", "Последние 7 дней", "08:10")) {
            compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
        }
        // Воскресенье прошлой недели. В нижней полосе справа остаётся место под ещё один столбец.
        compose.onNode(hasContentDescription(" – 14 декабря 2026", substring = true)).performScrollTo()
            .performTouchInput { click(androidx.compose.ui.geometry.Offset(width - 25f, height - 8f)) }
        compose.onNodeWithText("13 декабря 2026 · Выполнено · 08:10").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Редактировать").assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Черновик")
        compose.onNode(hasContentDescription("Назад")).performClick()
        compose.onNodeWithText("🏊 Плавание").assertIsDisplayed()
        compose.onNodeWithText("Редактировать").performClick()
        compose.onNode(hasSetTextAction() and hasText("Плавание")).assertIsDisplayed()
        assertEquals(0, closed)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun habitCardPausesChangesDurationAndResumesWithoutEditing() {
        val current = mutableStateOf(entry("h", "Плавание", day = null, type = EntryType.HABIT)
            .copy(extra = HabitDesign("🏊", 2).encode(null), repeatAnchor = today - 10, timeMinutes = 480))
        val requests = mutableListOf<Int>()
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    HabitScreen(ui(listOf(current.value)), "h", onSave = { _, _, _ -> error("save") },
                        onPause = { days ->
                            requests += days
                            current.value = RecordEdits.pauseHabit(current.value, today, days, 1000L)!!.entries.getValue("h")
                        },
                        onToggle = { error("toggle") }, onDelete = { error("delete") }, onClose = { error("close") })
                }
            }
        }
        fun tap(text: String) = compose.onNodeWithText(text).assertIsDisplayed().performClick()
        tap("Пауза")
        compose.onNodeWithText("Готово").assertIsNotEnabled()
        tap("7 дней")
        compose.onNodeWithText("Возврат 21 декабря 2026").assertIsDisplayed()
        tap("Готово")
        compose.onNodeWithText("Пауза · ещё 7 дней").assertIsDisplayed()
        compose.onNodeWithText("Возврат 21 декабря 2026").assertIsDisplayed()
        tap("Изменить срок")
        compose.onNodeWithText("Сколько дней").performTextReplacement("3")
        tap("Отмена")
        assertEquals(listOf(7), requests)
        tap("Изменить срок")
        compose.onNodeWithText("7 дней").assertIsSelected()
        compose.onNodeWithText("Сколько дней").performTextReplacement("5")
        tap("Готово")
        compose.onNodeWithText("Пауза · ещё 5 дней").assertIsDisplayed()
        compose.onNodeWithText("Возврат 19 декабря 2026").assertIsDisplayed()
        tap("Снять паузу")
        compose.onNodeWithText("Пауза").assertIsDisplayed()
        compose.onNodeWithText("🏊 Плавание").assertIsDisplayed()
        compose.onNodeWithText("Редактировать").assertIsDisplayed()
        assertEquals(listOf(7, 5, 0), requests)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun customHabitIconCanBeReplacedClearedAndSaved() {
        val initial = HabitDesign("💧", 2).pause(today, 5)
        val habit = entry("h", "Плавание", day = null, type = EntryType.HABIT)
            .copy(extra = initial.encode(null), repeatAnchor = today - 10)
        val saved = mutableListOf<HabitDesign>()
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    HabitScreen(ui(listOf(habit)), "h", onSave = { _, _, _ -> error("missing design") },
                        onPause = {}, onToggle = {}, onDelete = {}, onClose = {}, onStyledSave = { _, _, _, design -> saved += design })
                }
            }
        }
        compose.onNodeWithText("Редактировать").assertIsDisplayed().performClick()
        fun chip(label: String) = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed()
        fun field() = compose.onNodeWithText("Эмодзи")
        fun paste(text: String) {
            compose.runOnUiThread {
                compose.activity.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("test", text))
            }
            compose.onNodeWithText("Вставить").assertIsDisplayed().performClick()
        }
        chip("Свой значок").performClick()
        compose.onNodeWithText("Готово").assertIsNotEnabled()
        field().performTextInput("😺🌿")
        compose.onNodeWithText("Введите один эмодзи").assertIsDisplayed()
        compose.onNodeWithText("Готово").assertIsNotEnabled()
        field().performTextReplacement("😺")
        compose.onNodeWithText("Отмена").performClick()
        chip("💧").assertIsSelected()
        chip("Свой значок").performClick()
        field().performTextInput("😺")
        compose.onNodeWithText("Готово").performClick()
        chip("Свой значок · 😺").assertIsSelected().performClick()
        compose.onNodeWithText("😺").assertIsDisplayed()
        paste("текст из буфера")
        compose.onNodeWithText("Скопируйте один эмодзи").assertIsDisplayed()
        compose.onNodeWithText("😺").assertIsDisplayed()
        paste("👍🏽")
        field().performImeAction()
        chip("Свой значок · 👍🏽").assertIsSelected()
        chip("🌿").performClick()
        chip("🌿").assertIsSelected()
        compose.onNode(hasContentDescription("Без значка")).performScrollTo().performClick()
        compose.onNode(hasContentDescription("Без значка")).assertIsSelected()
        chip("Свой значок").performClick()
        paste("🏊🏽‍♀️")
        compose.onNodeWithText("Готово").performClick()
        chip("Свой значок · 🏊🏽‍♀️").assertIsSelected()
        assertTrue(saved.isEmpty())
        compose.onNode(hasContentDescription("Сохранить")).assertIsDisplayed().performClick()
        assertEquals(listOf(initial.copy(icon = "🏊🏽‍♀️")), saved)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun customHabitPauseCanBeEditedAndSavedOnSmallScreen() {
        val initial = HabitDesign("💧", 3).pause(today - 2, 5)
        val habit = entry("h", "Вода", day = null, type = EntryType.HABIT)
            .copy(extra = initial.encode(null), repeatAnchor = today - 10)
        val saved = mutableListOf<HabitDesign>()
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    HabitScreen(ui(listOf(habit)), "h", onSave = { _, _, _ -> error("missing design") },
                        onPause = {}, onToggle = {}, onDelete = {}, onClose = {}, onStyledSave = { _, _, _, design -> saved += design })
                }
            }
        }
        compose.onNodeWithText("Редактировать").assertIsDisplayed().performClick()
        fun custom(days: String) = compose.onNodeWithText("Свой срок · $days").performScrollTo().assertIsSelected()
        fun field() = compose.onNodeWithText("Сколько дней")
        custom("3 дня").performClick()
        compose.onNodeWithText("3").assertIsDisplayed()
        for (invalid in listOf("", "0", "-2", "1.5", "99999999999")) {
            field().performTextReplacement(invalid)
            compose.onNodeWithText("Готово").assertIsNotEnabled()
        }
        field().performTextReplacement("10")
        compose.onNodeWithText("Возврат 24 декабря 2026").assertIsDisplayed()
        compose.onNodeWithText("Отмена").performClick()
        custom("3 дня").performClick()
        field().performTextReplacement("21")
        compose.onNodeWithText("Возврат 4 января 2027").assertIsDisplayed()
        compose.onNodeWithText("Готово").performClick()
        custom("21 день").performClick()
        field().performTextReplacement("5")
        field().performImeAction()
        custom("5 дней")
        assertTrue(saved.isEmpty())
        compose.onNode(hasContentDescription("Сохранить")).assertIsDisplayed().performClick()
        assertEquals(listOf(initial.pause(today, 5)), saved)
    }

    @Test
    fun quickActionsAndCollapse() {
        val options = PlannerOptions()
        val drafts = mutableListOf<com.sonnik.pin.data.TaskDraft>()
        val dates = mutableListOf<Long>()
        show(entries, options, QuickActions({ drafts += it }, { _, day, _ -> dates += day }))
        compose.onNodeWithText("На сегодня").performClick()
        compose.onAllNodesWithText("Звонок").assertCountEquals(0)
        assertTrue(options.folded("tasks"))
        compose.onNodeWithText("На сегодня").performClick()
        compose.onNode(rowMenu("Звонок")).performClick()
        compose.onNodeWithText("Дублировать").performClick()
        assertEquals("Звонок", drafts.single().title)
        compose.onNode(rowMenu("Звонок")).performClick()
        compose.onNodeWithText("На выходные").performClick()
        assertEquals(today + 5, dates.single())
    }

    private fun show(list: List<EntryEntity>, options: PlannerOptions = PlannerOptions(), quick: QuickActions? = null) {
        compose.mainClock.autoAdvance = true
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme {
                    androidx.compose.runtime.CompositionLocalProvider(LocalPlanner provides options, LocalQuickActions provides quick) {
                    Surface(Modifier.fillMaxSize()) {
                        TodayScreen(
                            ui(list),
                            onOpen = { opened += it },
                            onAdd = { adds++ },
                            onToggle = { id, _ -> toggled += id },
                            onSettings = {},
                            onTomorrow = { moved += it },
                            onFail = { failed += it },
                            onReview = { reviewed++ },
                        )
                    }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    /** Меню строки с таким названием: кнопка «⋮» в строке, где лежит этот текст. */
    private fun rowMenu(title: String) = hasContentDescription("Ещё") and hasAnyAncestor(hasText(title))

    private fun y(text: String) = compose.onAllNodesWithText(text).onLast().fetchSemanticsNode().positionInRoot.y

    @Test
    fun summaryAndQuickExamplesFollowFocus() {
        show(entries)
        compose.onNodeWithText("Осталось 3 задачи").assertIsDisplayed()
        compose.onNodeWithText("0/3").assertIsDisplayed()
        compose.onNodeWithText("1 перенесена").assertIsDisplayed()
        compose.onAllNodesWithText("завтра в 9 тренировка").assertCountEquals(0)
        compose.onNode(hasSetTextAction()).performClick()
        compose.onNodeWithText("завтра в 9 тренировка").assertIsDisplayed().performClick()
        compose.onNode(hasSetTextAction()).assert(hasText("завтра в 9 тренировка"))
    }

    @Test
    fun firstMiddleAndLastRowsHaveIndependentActions() {
        show(listOf(entry("1", "Первая"), entry("2", "Вторая"), entry("3", "Третья")))
        compose.onNodeWithText("Первая").performClick()
        compose.onNodeWithText("Вторая").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        compose.onNode(isToggleable() and hasAnyAncestor(hasText("Третья"))).assert(hasContentDescription("Третья")).performClick()
        assertEquals(listOf("1"), opened)
        assertEquals(listOf("2"), moved)
        assertEquals(listOf("3"), toggled)
    }

    @Test
    fun completedTasksCanBeExpanded() {
        val options = PlannerOptions()
        show(listOf(entry("done1", "Полить цветы").copy(
            status = TaskStatus.DONE.name, completedDay = today, completedAt = t0,
        )), options)
        compose.onNodeWithText("Всё сделано!").assertIsDisplayed()
        compose.onAllNodesWithText("Полить цветы").assertCountEquals(0)
        compose.onNodeWithText("Выполнено").performClick()
        compose.onNodeWithText("Полить цветы").assertIsDisplayed()
        assertTrue(!options.folded("done"))
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-rRU-w640dp-h320dp-land-xhdpi")
    fun `при разборе в альбомном окне одновременно видны задача и действия`() {
        var result: Pair<String, ReviewAction>? = null
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme { ReviewScreen(ui(entries), { id, action -> result = id to action }, {}) }
            }
        }
        compose.onNodeWithText("Помыть машину").assertIsDisplayed()
        compose.onNodeWithText("Удалить").assertIsDisplayed()
        // Поле закреплено внизу, прокручивается только описание над ним.
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("  Занят  ")
        compose.onNodeWithText("Завтра").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals("1" to ReviewAction.Keep(today + 1, "Занят"), result)
    }

    @Test
    fun reviewReasonsInlineAndNextCardIsBlank() {
        val notes = com.sonnik.pin.engine.Comments.format(listOf(
            com.sonnik.pin.engine.TaskComment(t0, "2026-12-10 → 2026-12-11 · Отпуск", null),
            com.sonnik.pin.engine.TaskComment(t0 + 1000, "2026-12-11 → 2026-12-12 · Жду поставку", null),
            com.sonnik.pin.engine.TaskComment(t0 + 2000, "Заметка о заказе", null),
        ))
        val batch = listOf(entries.first().copy(comments = notes), entry("b", "Следующая", original = today - 1, rollovers = 1))
        val actions = mutableListOf<Pair<String, ReviewAction>>()
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme { ReviewScreen(ui(batch), { id, action -> actions += id to action }, {}) }
            }
        }
        compose.onNodeWithText("Жду поставку").assertIsDisplayed()
        compose.onAllNodesWithText("Отпуск").assertCountEquals(0)
        compose.onNodeWithText("Все причины (2)").performClick()
        compose.onNodeWithText("Отпуск").performScrollTo().assertIsDisplayed()
        compose.onAllNodesWithText("Заметка о заказе").assertCountEquals(0)
        compose.onNode(hasSetTextAction()).assertIsDisplayed().performTextInput("Уточняю сроки")
        compose.onNodeWithText("Сделаю сегодня").performClick()
        compose.onNodeWithText("Следующая").assertIsDisplayed()
        compose.onAllNodesWithText("Уточняю сроки").assertCountEquals(0)
        compose.onAllNodesWithText("История переносов").assertCountEquals(0)
        compose.mainClock.advanceTimeBy(REVIEW_ACT_GAP_MS + 100)
        compose.onNodeWithText("Завтра").performClick()
        compose.waitForIdle()
        assertEquals(listOf("1" to ReviewAction.Keep(today, "Уточняю сроки"), "b" to ReviewAction.Keep(today + 1, "")), actions)
    }

    @Test
    fun todayOrderReviewAndRowMenu() {
        show(entries)

        // Задачи дня — над перенесёнными и выполненными; строки — на первом экране.
        assertTrue(y("На сегодня") < y("Звонок"))
        assertTrue(y("Звонок") < y("Зарядка"))
        assertTrue(y("Зарядка") < y("Перенесённые"))
        assertTrue(y("Перенесённые") < y("Помыть машину"))
        compose.onNodeWithText("Зарядка").assertIsDisplayed()

        // Разбор — действием в заголовке «Перенесённых»; отдельной плашки с тем же числом нет.
        compose.onNodeWithText("Разобрать →").performScrollTo().performClick()
        assertEquals(1, reviewed)
        compose.onAllNodesWithText("Разобрать перенесённые · 1").assertCountEquals(0)

        // Действия строки — за «⋮»: сначала «На завтра», нажатие уносит задачу.
        compose.onNode(rowMenu("Звонок")).performScrollTo().performClick()
        compose.onNodeWithText("На завтра").assertIsDisplayed()
        compose.onNodeWithText("Не получилось выполнить").assertIsDisplayed()
        compose.onNodeWithText("На завтра").performClick()
        assertEquals(listOf("2"), moved)
        compose.onAllNodesWithText("На завтра").assertCountEquals(0)

        // «Не получилось» — в том же меню другой строки.
        compose.onNode(rowMenu("Зарядка")).performScrollTo().performClick()
        compose.onNodeWithText("Не получилось выполнить").performClick()
        assertEquals(listOf("3"), failed)

        // Строку по-прежнему открывают нажатием — меню не перехватывает его.
        compose.onNodeWithText("Звонок").performClick()
        assertEquals(listOf("2"), opened)
    }

    @Test
    fun noReviewActionWithoutOverdue() {
        show(entries.filter { it.id != "1" })
        compose.onAllNodesWithText("Перенесённые").assertCountEquals(0)
        compose.onAllNodesWithText("Разобрать →").assertCountEquals(0)
        assertEquals(0, reviewed)
    }

    @Test
    @Config(sdk = [34], qualifiers = "ru-w320dp-h480dp-mdpi")
    fun longHabitListOpensLastRow() {
        val sample = (1..100).map { entry("h$it", "Действие №$it", type = EntryType.HABIT) }
        val state = ui(sample).copy(habits = sample.map { HabitInfo(it.id, startDay = today - 365, doneDays = setOf(today - 1)) })
        var opened: String? = null
        compose.runOnUiThread {
            compose.activity.setContent {
                PinTheme { HabitsTabScreen(state, { opened = it }, {}, {}, {}) }
            }
        }
        compose.onNodeWithText("Действие №1").assertIsDisplayed()
        compose.onNodeWithText("Действие №100").assertDoesNotExist()
        val list = compose.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(99)
        compose.onNodeWithText("Действие №100").assertIsDisplayed().performClick()
        assertEquals("h100", opened)
        list.performScrollToIndex(0)
        compose.onNodeWithText("Действие №1").assertIsDisplayed().performClick()
        assertEquals("h1", opened)
    }
}
