package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Priority
import com.sonnik.pin.engine.SearchState
import com.sonnik.pin.engine.TaskStatus
import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.roundToInt
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * «Поиск» и «Архив и поиск»: шапка одного размера, сколько бы ни было тегов и списков, — задачам остаётся не меньше трёх
 * четвертей окна. Фильтры — записи, тип, список и тег — кнопки выпадающих списков с выбором нескольких, всегда одной строкой;
 * «только важные» — звезда в строке поиска. Раньше каждый тег и список были чипом в шапке, и при 400 тегах задачам не оставалось
 * места.
 *
 * Рисуется без экрана, через тему приложения ([PinTheme]); доступа к элементам у такой сцены нет, поэтому размеры считаются
 * по снимку. Сами выпадающие окна в сцене не открываются: список фильтра ([FilterMenuPanel]) проверяется отдельно, а кнопки
 * и панели в сборе — пробой в настоящем окне.
 */
@OptIn(ExperimentalComposeUiApi::class)
class SearchFiltersTest {
    private val today = LocalDate.of(2026, 11, 4).toEpochDay()
    private val t0 = 1_780_000_000_000L

    /** [tags] тегов у первой записи, [lists] списков «С1», «С2»… и [done] выполненных; из шести задач одна — важная, когда [important]. */
    private fun data(tags: Int, lists: Int, important: Boolean = false, done: Int = 0): PinData {
        fun e(id: String, title: String, day: Long, priority: Priority = Priority.NORMAL) =
            EntryEntity(
                id = id, type = EntryType.ONE_TIME.name, title = title, dueDay = day, originalDay = day,
                createdAt = t0, updatedAt = t0, priority = priority.level,
            )
        return PinData(
            entries = listOf(e("all", "Всё сразу", today).copy(tags = (1..tags).joinToString(","))) +
                (1..6).map { e("t$it", "Задача $it", today - it.toLong() + 1, if (important && it == 2) Priority.HIGH else Priority.NORMAL) } +
                // Выполненные — с днём выполнения на столько же дней назад.
                (1..done).map { e("d$it", "Сделано $it", today - 10).copy(status = TaskStatus.DONE.name, completedDay = today - it.toLong()) },
            people = emptyList(),
            lists = (1..lists).map { ListEntity("l$it", "С$it", "BLUE", it - 1, t0, t0) },
            journal = emptyList(),
            blobs = emptyMap(),
        )
    }

    /** Сцена без экрана: снимок, пересчёт пикселей и щелчок. */
    private class Shot(val density: Float, val scene: ImageComposeScene) : AutoCloseable {
        lateinit var image: java.awt.image.BufferedImage
            private set

        fun dp(v: Float) = (v * density).roundToInt()

        /** Снимок — 8 бит на канал: цвета сравниваются с допуском в два шага. */
        fun same(argb: Int, color: Color) = listOf(0, 8, 16).all { shift -> abs(((argb shr shift) and 255) - ((color.toArgb() shr shift) and 255)) <= 2 }

        private var clock = 0L

        /** Следующий кадр — на секунду вперёд: анимации (галочка, волна от щелчка) успевают закончиться. */
        fun render() {
            clock += 1_000_000_000L
            val png = scene.render(clock).encodeToData(EncodedImageFormat.PNG) ?: error("снимок не закодировался")
            image = ImageIO.read(ByteArrayInputStream(png.bytes))
        }

        /**
         * Следующие кадры — пока [condition] не станет верным; между кадрами — 20 мс настоящего времени. Анимация стартует
         * в своём потоке и на медленной машине приходит позже, чем на быстрой: поэтому ждём её, а не считаем кадры.
         * Не стало за [frames] кадров — false.
         */
        fun await(frames: Int = 60, condition: () -> Boolean): Boolean {
            repeat(frames) {
                Thread.sleep(20)
                render()
                if (condition()) return true
            }
            return false
        }

        /** Щелчок левой кнопкой и два кадра: перерисовка после щелчка и ещё кадр, чтобы анимации дошли до конца. */
        fun click(x: Int, y: Int) {
            fun pointer(px: Int, py: Int, pressed: Boolean) = listOf(ComposeScenePointer(PointerId(0), Offset(px.toFloat(), py.toFloat()), pressed, PointerType.Mouse))
            scene.sendPointerEvent(PointerEventType.Move, pointer(x, y, pressed = false))
            scene.sendPointerEvent(
                PointerEventType.Press, pointer(x, y, pressed = true),
                buttons = PointerButtons(isPrimaryPressed = true),
            )
            scene.sendPointerEvent(PointerEventType.Release, pointer(x, y, pressed = false))
            // Курсор — в нижний угол сцены, подальше от того, по чему щёлкнули: не держать наведение.
            scene.sendPointerEvent(PointerEventType.Move, pointer(image.width - 1, image.height - 1, pressed = false))
            render()
            render()
        }

        /** Отрезки линии [y] (в пикселях) от [from] до [to], где [ink] верно. */
        fun spans(y: Int, from: Int = 0, to: Int = image.width, ink: (Int) -> Boolean): List<IntRange> {
            val spans = mutableListOf<IntRange>()
            var start = -1
            for (x in from until to) {
                if (ink(x) && start < 0) start = x
                if (!ink(x) && start >= 0) {
                    spans += start until x
                    start = -1
                }
            }
            if (start >= 0) spans += start until to
            return spans
        }

        /** Сколько пикселей цвета [color] в прямоугольнике от ([x], [y]) размером [w] × [h]. */
        fun pixels(x: Int, y: Int, w: Int, h: Int, color: Color): Int {
            var n = 0
            for (py in y until y + h) for (px in x until x + w) if (same(image.getRGB(px, py), color)) n++
            return n
        }

        /** Первый от правого края пиксель линии [y], где [ink] верно. */
        fun fromRight(y: Int, ink: (Int) -> Boolean): Int = (image.width - 1 downTo 0).first(ink)

        override fun close() = scene.close()
    }

    private fun shot(width: Int, height: Int, density: Float, content: @Composable () -> Unit): Shot {
        val scene = ImageComposeScene((width * density).roundToInt(), (height * density).roundToInt(), Density(density)) { content() }
        return try {
            scene.render() // первый кадр — раскладка
            Shot(density, scene).also { it.render(); it.render() } // дальше сцену закрывает владелец
        } catch (e: Throwable) {
            scene.close()
            throw e
        }
    }

    /** Тема заливает всю сцену и передаёт содержимому границы окна; коробка освобождает их — содержимое своей высоты. */
    @Composable
    private fun loose(content: @Composable () -> Unit) = Box { content() }

    /** «Поиск» в сцене без экрана: снимок и цвета, по которым в нём ищут, — карточка задачи, рамка и фон. */
    private class Frame(val shot: Shot, val card: Color, val outline: Color, val background: Color) : AutoCloseable by shot {
        fun dp(v: Int) = shot.dp(v.toFloat())

        /** Верх карточек задач: в средней колонке каждая — сплошная полоса цвета карточки высотой с неё (названия короткие). */
        fun cards(): List<Int> {
            val x = shot.image.width / 2
            val solid = BooleanArray(shot.image.height) { y ->
                y < shot.image.height - dp(24) && (0 until dp(24)).all { shot.same(shot.image.getRGB(x, y + it), card) }
            }
            return solid.indices.filter { solid[it] && (it == 0 || !solid[it - 1]) }
        }

        /** Сравниваем внешний край карточек: у важной перед началом заливки теперь цветная рамка. */
        fun cardsTop(what: String): Int {
            var top = cards().firstOrNull() ?: error("$what — в окне нет карточки задачи")
            val x = shot.image.width / 2
            while (top > 0 && !shot.same(shot.image.getRGB(x, top - 1), background)) top--
            return top
        }
    }

    private fun frame(data: PinData, density: Float, state: SearchState = SearchState.ALL): Frame {
        var card = Color.Unspecified
        var outline = Color.Unspecified
        var background = Color.Unspecified
        val shot = shot(1120, 820, density) {
            PinTheme(dark = false) {
                card = MaterialTheme.colorScheme.surfaceContainerLow
                outline = MaterialTheme.colorScheme.outline
                background = MaterialTheme.colorScheme.background
                SearchPane(data, today, state, 0)
            }
        }
        return Frame(shot, card, outline, background)
    }

    /** Верх карточки при [tags] тегах и [lists] списках; карточка должна найтись. */
    private fun top(tags: Int, lists: Int, density: Float): Int =
        frame(data(tags, lists), density).use { it.cardsTop("масштаб ${(density * 100).toInt()}%, тегов $tags, списков $lists") }

    @Test
    fun `быстрые фильтры задач переключаются мышью и повторный щелчок возвращает план`() {
        val one = data(0, 0).entries.first()
        val sample = PinData(
            entries = listOf(
                one, one.copy(id = "later", title = "Выбрать книгу", dueDay = null, originalDay = null),
                one.copy(id = "r", title = "Почта", type = EntryType.RECURRING.name, repeatRule = "daily", repeatAnchor = today),
                one.copy(id = "p", title = "Поездка", type = EntryType.PLAN.name),
                one.copy(id = "deleted", title = "Удалённая", deleted = true),
            ),
            people = emptyList(), lists = emptyList(), journal = emptyList(), blobs = emptyMap(),
        )
        for (density in listOf(1f, 2f)) {
            frame(sample, density).use { f ->
                // Верхние рамки трёх чипов до выбора. Остальные подписи в шапке не имеют длинных сплошных линий.
                val y = f.dp(28)
                val buttons = f.shot.spans(y) { x -> !f.shot.same(f.shot.image.getRGB(x, y), f.background) }
                    .filter { it.count() > f.dp(40) }
                assertEquals("три фильтра задач", 3, buttons.size)
                fun choose(index: Int, expected: Int) {
                    val button = buttons[index]
                    f.shot.click((button.first + button.last) / 2, f.dp(44))
                    assertEquals("выбор $index, масштаб $density", expected, f.cards().size)
                }
                assertEquals(4, f.cards().size)
                choose(0, 3)
                choose(1, 2)
                choose(2, 1)
                choose(2, 4)
            }
        }
    }

    /** Тегов и списков сколько угодно — шапка одна и та же, задачам остаётся не меньше трёх четвертей окна. */
    @Test
    fun `шапка поиска одного размера, сколько бы ни было тегов и списков`() {
        for (density in listOf(1f, 1.5f, 2f)) {
            val scale = "масштаб ${(density * 100).toInt()}%"
            val tops = listOf(0 to 0, 3 to 3, 35 to 12, 400 to 80).associate { (tags, lists) -> "$tags тегов и $lists списков" to top(tags, lists, density) }
            val first = tops.values.first()
            tops.forEach { (what, top) ->
                assertEquals("$scale: при $what верх карточки не там, где без тегов и списков", first, top)
                val rest = (820 * density - top) / (820 * density) * 100
                assertTrue("$scale: при $what задачам остаётся ${rest.toInt()}% окна — меньше трёх четвертей", rest >= 74.0)
            }
        }
    }

    /**
     * Строка фильтров шириной [width]; с [selected] во всех четырёх выбрано по нескольку с длинным первым названием — подписи
     * («Записи: просрочено +1», «Список: Очень длинное название… +1») длиннее кнопки. Возвращает высоту строки и отрезки
     * средней линии — по залитой кнопке на каждый фильтр.
     */
    private fun filterRow(width: Int, density: Float, selected: Boolean): Pair<Int, List<IntRange>> {
        val lists = listOf(
            ListEntity("l1", "Очень длинное название списка, которое на кнопке целиком не поместится", "BLUE", 0, t0, t0),
            ListEntity("l2", "Работа", "GREEN", 1, t0, t0),
        )
        val tags = listOf("важный и очень длинный тег, которого на кнопке не видно целиком", "дом", "путешествия")
        var height = -1
        var background = Color.Unspecified
        return shot(width, 200, density) {
            PinTheme(dark = false) {
                background = MaterialTheme.colorScheme.background
                loose {
                    Box(Modifier.width(width.dp).onSizeChanged { height = it.height }) {
                        SearchFilterRow(
                            states = if (selected) setOf(SearchState.OVERDUE, SearchState.DONE) else emptySet(),
                            // Оба типа задач вместе теперь дают короткую подпись «Все задачи». Здесь нужна длинная.
                            types = if (selected) setOf(EntryType.RECURRING, EntryType.PLAN) else emptySet(),
                            lists = lists,
                            inLists = if (selected) lists.map { it.id }.toSet() else emptySet(),
                            tags = tags,
                            inTags = if (selected) tags.toSet() else emptySet(),
                            onState = {}, onType = {}, onList = {}, onTag = {},
                        )
                    }
                }
            }
        }.use { shot ->
            assertTrue("строка фильтров не нарисовалась", height > 0)
            val y = height / 2
            // Кнопка с выбором залита: на средней линии строки это отрезок цвета, отличного от фона, шириной с кнопку.
            val buttons = if (selected) shot.spans(y, ink = { x -> !shot.same(shot.image.getRGB(x, y), background) }) else emptyList()
            height to buttons.filter { it.last - it.first >= shot.dp(30f) }
        }
    }

    /** Четыре фильтра с длинным выбором — всё ещё одна строка, и каждой кнопке достаётся её доля: подпись видна на всех. */
    @Test
    fun `строка фильтров одна, какими бы ни были подписи`() {
        for (density in listOf(1f, 2f)) {
            val scale = "масштаб ${(density * 100).toInt()}%"
            for (width in listOf(784, 376)) {
                val plain = filterRow(width, density, selected = false).first
                val full = filterRow(width, density, selected = true).first
                assertEquals("$scale, ширина $width: строка без выбора и с выбором в четырёх фильтрах — разной высоты", plain, full)
                assertEquals("$scale, ширина $width: строка фильтров — высотой с одну кнопку", (48 * density).roundToInt(), full)
            }
            val buttons = filterRow(784, density, selected = true).second
            assertEquals("$scale: кнопок в строке", 4, buttons.size)
            // Доля каждой — (784 − 24) / 4 = 190 пикселей.
            buttons.forEach {
                val w = it.last - it.first + 1
                assertTrue("$scale: кнопка шириной ${w / density} вместо 190 — подпись срезана", w >= (180 * density).roundToInt())
            }
        }
    }

    /** Список фильтра в сцене без экрана: [items] строками, [selected] — отмеченные, [onToggle] — щелчок по строке. */
    private fun panel(density: Float, items: List<String>, selected: Set<String>, onToggle: (String) -> Unit = {}): Shot =
        shot(400, 260, density) {
            PinTheme(dark = false) {
                loose { FilterMenuPanel(items, selected, { it }, onToggle, Modifier.width(300.dp)) }
            }
        }

    /** Щелчок по строке списка — отметка своего значения; повторный щелчок по ней — снова запрос на переключение. */
    @Test
    fun `щелчок по строке списка отмечает значение, повторный — снимает`() {
        val items = listOf("дом", "работа", "дача")
        for (density in listOf(1f, 2f)) {
            val toggled = mutableListOf<String>()
            panel(density, items, emptySet()) { toggled += it }.use { f ->
                // Строка списка — 48 пикселей высотой: середина первой на 24-м, третьей — на 120-м.
                f.click(f.dp(150f), f.dp(24f))
                f.click(f.dp(150f), f.dp(120f))
                f.click(f.dp(150f), f.dp(24f))
                assertEquals("масштаб ${(density * 100).toInt()}%: щелчки по первой, третьей и снова первой строке", listOf("дом", "дача", "дом"), toggled)
            }
        }
    }

    /** Галочка на месте у отмеченных строк и только у них. */
    @Test
    fun `галочка стоит у отмеченных строк и только у них`() {
        val items = listOf("дом", "работа", "дача")
        for (density in listOf(1f, 2f)) {
            var primary = Color.Unspecified
            val shot = shot(400, 260, density) {
                PinTheme(dark = false) {
                    primary = MaterialTheme.colorScheme.primary
                    loose { FilterMenuPanel(items, setOf("работа", "дача"), { it }, {}, Modifier.width(300.dp)) }
                }
            }
            shot.use { f ->
                // Отмеченная галочка — квадрат 20 × 20 основного цвета (галочка на нём светлым), строка — 48 пикселей высотой.
                fun box(row: Int) = f.pixels(f.dp(12f), f.dp(48f * row + 14f), f.dp(20f), f.dp(20f), primary)
                val filled = (200 * density * density).roundToInt()
                val scale = "масштаб ${(density * 100).toInt()}%"
                assertEquals("$scale: у неотмеченной строки залита галочка", 0, box(0))
                // Галочка ставится анимацией — ждём, пока отметки зальются (у обеих строк сразу).
                assertTrue("$scale: у отмеченных строк галочки не залились (${box(1)}, ${box(2)})", f.await { box(1) > filled && box(2) > filled })
                assertEquals("$scale: у неотмеченной строки залита галочка", 0, box(0))
            }
        }
    }

    /** Высота списка с поиском: [count] строк (дом, дача, работа, здоровье и дальше «тег5»…) при запросе [query]; [cap] — потолок панели. */
    private fun panelHeight(density: Float, count: Int, query: String = "", cap: Int? = null): Int {
        val items = (listOf("дом", "дача", "работа", "здоровье") + (5..count).map { "тег$it" }).take(count)
        var height = -1
        val sized = Modifier.width(300.dp).heightIn(max = (cap ?: 2000).dp).onSizeChanged { height = it.height }
        return shot(400, 400, density) {
            PinTheme(dark = false) {
                loose { FilterMenuPanel(items, emptySet(), { it }, {}, sized, searchHint = "Найти тег", query = query) }
            }
        }.use { height }
    }

    /** Поиск поверх списка фильтра оставляет только подходящее — без регистра, как общий поиск. */
    @Test
    fun `поиск в списке фильтра оставляет только подходящее`() {
        for (density in listOf(1f, 1.5f, 2f)) {
            val rows = (48 * density).roundToInt()
            val all = panelHeight(density, 4)
            val what = "масштаб ${(density * 100).toInt()}%"
            assertEquals("$what: «до» — дом и здоровье, две строки из четырёх", all - 2 * rows, panelHeight(density, 4, "до"))
            assertEquals("$what: одна строка из четырёх", all - 3 * rows, panelHeight(density, 4, "работа"))
            assertEquals("$what: без регистра находит то же, что и с ним", panelHeight(density, 4, "работа"), panelHeight(density, 4, "РАБОТА"))
            assertTrue("$what: ничего не найдено — список ниже одной строки", panelHeight(density, 4, "кл") < all - 3 * rows)
        }
    }

    /** Длинный список — не выше потолка, и строки под ним не сплющиваются: лишнее уходит под прокрутку (само колесо в настоящем
     *  окне проверяют пробой — в сцене без экрана оно список почти не двигает). Короткий список под тем же потолком — своей высоты. */
    @Test
    fun `длинный список фильтра не сплющивается под потолком`() {
        assertEquals("двадцать строк под потолком 200 — панель выше потолка", 200, panelHeight(1f, 20, cap = 200))
        assertTrue("две строки под тем же потолком растянули панель", panelHeight(1f, 2, cap = 200) < 200)
        var box = Color.Unspecified
        val shot = shot(400, 400, 1f) {
            PinTheme(dark = false) {
                box = MaterialTheme.colorScheme.onSurfaceVariant
                loose {
                    FilterMenuPanel((1..20).map { "тег$it" }, emptySet(), { it }, {}, Modifier.width(300.dp).heightIn(max = 200.dp), searchHint = "Найти тег")
                }
            }
        }
        shot.use { f ->
            // Строка поиска занимает 68 пикселей, строка — 48, рамка галочки — в 2 пикселя, с 14-го по 33-й пиксель строки.
            // Под потолком 200 помещаются две строки и ещё 36 пикселей: список прокручивается, поэтому третья строка осталась
            // полной высоты и лишь обрезана снизу — без прокрутки её сжало бы до остатка места.
            val lines = (68 until 200).filter { y -> f.pixels(12, y, 20, 1, box) > 10 }
            val full = (0..2).flatMap { row -> listOf(82, 83, 100, 101).map { it + 48 * row } }.sorted()
            assertEquals("горизонтальные линии рамок галочек первых трёх строк", full, lines)
        }
    }

    /** Звезда концом строки поиска оставляет только важные и не двигает шапку; «Сбросить» в строке заголовка возвращает остальные. */
    @Test
    fun `звезда в строке поиска оставляет только важные, «Сбросить» возвращает остальные`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            frame(data(0, 0, important = true), density).use { f ->
                val top = f.cardsTop(what)
                assertEquals("$what: до фильтра в списке не все семь задач", 7, f.cards().size)
                // Звезда — концом строки поиска: центр её кнопки за 24 пикселя до правой рамки поля (поле — 68–124 пикселей).
                val y = f.dp(96)
                val fieldRight = f.shot.fromRight(y) { x -> f.shot.same(f.shot.image.getRGB(x, y), f.outline) }
                f.shot.click(fieldRight - f.dp(24), y)
                assertEquals("$what: со звездой осталась не одна важная задача", 1, f.cards().size)
                assertEquals("$what: звезда сдвинула задачи", top, f.cardsTop(what))
                // «Сбросить» — правый край строки заголовка (20–68 пикселей): первый не фон от края — конец надписи.
                val title = f.dp(44)
                val reset = f.shot.fromRight(title) { x -> !f.shot.same(f.shot.image.getRGB(x, title), f.background) }
                f.shot.click(reset - f.dp(6), title)
                assertEquals("$what: после «Сбросить» задачи не вернулись", 7, f.cards().size)
            }
        }
    }

    /** На кнопке — что выбрано: ничего — «все»; короткие — все названия; иначе первое и сколько ещё. */
    @Test
    fun `подпись фильтра — все названия, пока вместе короткие, дальше первое и сколько ещё`() {
        fun label(vararg names: String) = selectionLabel(names.toList()) { it }
        assertEquals("все", label())
        assertEquals("работа, дом", label("работа", "дом"))
        assertEquals("путешествия", label("путешествия"))
        assertEquals("путешествия +1", label("путешествия", "здоровье"))
        assertEquals("дом +2", label("дом", "дача", "работа"))
    }

    private fun dayOf(text: String): Long = LocalDate.parse(text).toEpochDay()

    /** На кнопке даты — что выбрано: день, открытая граница или обе границы коротко. */
    @Test
    fun `подпись даты — все, день, открытая граница или обе границы коротко`() {
        val tenth = dayOf("2026-12-10")
        assertEquals("Дата: все", dateFilterLabel(null, null))
        assertEquals("10.12.2026", dateFilterLabel(tenth, tenth))
        assertEquals("с 10.12.2026", dateFilterLabel(tenth, null))
        assertEquals("до 10.12.2026", dateFilterLabel(null, tenth))
        assertEquals("1–10.12.2026", dateFilterLabel(dayOf("2026-12-01"), tenth))
        assertEquals("30.11–10.12.2026", dateFilterLabel(dayOf("2026-11-30"), tenth))
        assertEquals("30.12.25–2.01.26", dateFilterLabel(dayOf("2025-12-30"), dayOf("2026-01-02")))
    }

    /** Быстрые периоды — по сегодняшний день включительно; месяц и три месяца назад — календарные. */
    @Test
    fun `быстрые периоды — по сегодняшний день включительно`() {
        val december = dayOf("2026-12-14")
        assertEquals(
            listOf(
                "За неделю" to (dayOf("2026-12-08")..december),
                "За месяц" to (dayOf("2026-11-15")..december),
                "За три месяца" to (dayOf("2026-09-15")..december),
                "В этом году" to (dayOf("2026-01-01")..december),
            ),
            quickPeriods(december),
        )
        // 15 января месяц назад — 16 декабря прошлого года; год только начался.
        val january = dayOf("2026-01-15")
        assertEquals("За месяц" to (dayOf("2025-12-16")..january), quickPeriods(january)[1])
        assertEquals("В этом году" to (dayOf("2026-01-01")..january), quickPeriods(january)[3])
    }

    /** Границы даты: непонятная запись — ошибка в своём поле; «По» раньше «С» — ошибка у «По»; открытая граница — не ошибка. */
    @Test
    fun `границы даты — ошибка у непонятной записи и у «По» раньше «С»`() {
        val december = dayOf("2026-12-14")
        assertEquals(false to false, dateFieldErrors("", "", december))
        assertEquals(false to false, dateFieldErrors("1.12.2026", "10.12.2026", december))
        assertEquals(true to false, dateFieldErrors("32.12.2026", "", december))
        assertEquals(false to true, dateFieldErrors("10.12.2026", "1.12.2026", december))
        assertEquals(false to true, dateFieldErrors("1.12.2026", "без даты", december))
        // «С» ещё не разобралась — сравнивать не с чем: ошибка только у «С».
        assertEquals(true to false, dateFieldErrors("1x", "10.12.2026", december))
    }

    /** Под границей — подсказка: пустая — «без ограничения», понятная — какой это день, непонятная — пример; «По» раньше «С» — об этом. */
    @Test
    fun `подпись под границей даты — какой это день, пример или «раньше, чем «С»»`() {
        val december = dayOf("2026-12-14")
        assertEquals("без ограничения", dateFieldHint("", december, null))
        assertEquals("сегодня", dateFieldHint("14.12.2026", december, null))
        assertEquals("вчера", dateFieldHint("13.12.2026", december, dayOf("2026-12-10")))
        assertEquals("ср, 4 ноября", dateFieldHint("4.11", december, dayOf("2026-11-01")))
        assertEquals("например, 4.11.2026", dateFieldHint("32.13", december, null))
        assertEquals("раньше, чем «С»", dateFieldHint("10.12.2026", december, dayOf("2026-12-12")))
        assertEquals("вчера", dateFieldHint("13.12.2026", december, dayOf("2026-12-10")))
    }

    /**
     * Кнопка панели даты на снимке. Ищут её по линии верхней грани рамки — [top]; [x] — отрезок грани, внутри кнопки, без
     * закруглённых углов. [band] — линия чуть ниже грани, ещё без текста: по ней видна заливка; [y] — середина кнопки, сюда щёлкают.
     */
    private class Chip(val top: Int, val band: Int, val y: Int, val x: IntRange)

    /**
     * Панель даты ([DateFilterPanel]) в сцене без экрана шириной 380: сцена, цвет её поверхности и цвет заливки отмеченной кнопки.
     * [from], [to] — стоящий период, [onPick] — щелчок по готовому выбору. По умолчанию стоит период не из готовых: все кнопки
     * неотмеченные.
     */
    private fun datePanel(density: Float, from: Long? = 1L, to: Long? = 2L, onPick: (Long?, Long?) -> Unit = { _, _ -> }): Triple<Shot, Color, Color> {
        var panel = Color.Unspecified
        var fill = Color.Unspecified
        val f = shot(400, 260, density) {
            PinTheme(dark = false) {
                panel = MenuDefaults.containerColor
                fill = MaterialTheme.colorScheme.secondaryContainer
                loose { DateFilterPanel("", "", { _, _ -> }, from, to, today, onPick, {}, Modifier.width(380.dp)) }
            }
        }
        return Triple(f, panel, fill)
    }

    /**
     * Кнопки панели по порядку, по верхней грани. Кнопка — 48 пикселей с местом под палец, её рамка в 32 — по центру ряда; первый ряд
     * отступает от верха панели на 12, промежуток между рядами 8: грань рамки — на 20 + 56 · ряд. Грань — рамка у неотмеченной,
     * заливка у отмеченной — не цвета панели и длиннее тридцати пикселей.
     */
    private fun chips(f: Shot, panel: Color): List<Chip> =
        (0 until 3).flatMap { row ->
            val top = f.dp(20f + 56f * row)
            f.spans(top, f.dp(12f), f.dp(392f)) { x -> !f.same(f.image.getRGB(x, top), panel) }
                .filter { it.last - it.first >= f.dp(30f) }.map { Chip(top, top + f.dp(4f), top + f.dp(16f), it) }
        }

    /** Отмечена ли кнопка: на линии сразу под гранью залита цветом [fill] почти сплошь — у неотмеченной там цвет панели. */
    private fun filled(f: Shot, chip: Chip, fill: Color): Boolean =
        f.pixels(chip.x.first, chip.band, chip.x.last - chip.x.first + 1, 1, fill) > (chip.x.last - chip.x.first) * 4 / 5

    /** Какие кнопки панели отмечены — по порядку. */
    private fun marked(f: Shot, panel: Color, fill: Color): List<Int> {
        val buttons = chips(f, panel)
        return buttons.indices.filter { filled(f, buttons[it], fill) }
    }

    /** Панель даты: пять кнопок, щелчок по каждой отдаёт его период, «Любая дата» — снять выбор. */
    @Test
    fun `панель даты — щелчок по быстрому периоду отдаёт его границы, «Любая дата» снимает выбор`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            val picked = mutableListOf<Pair<Long?, Long?>>()
            val (f, panel, fill) = datePanel(density, onPick = { a, b -> picked += a to b })
            f.use {
                val buttons = chips(f, panel)
                assertEquals("$what: кнопок в панели даты", 5, buttons.size)
                assertEquals("$what: стоит период не из готовых, а отмечены кнопки", emptyList<Int>(), marked(f, panel, fill))
                buttons.forEach { f.click((it.x.first + it.x.last) / 2, it.y) }
                assertEquals("$what: щелчки по пяти кнопкам", listOf(null to null) + quickPeriods(today).map { it.second.first to it.second.last }, picked)
            }
        }
    }

    /** В панели даты отмечен тот готовый период, что стоит сейчас, — и только он; без выбора — «Любая дата». */
    @Test
    fun `в панели даты отмечен период, который стоит`() {
        val (none, panel, fill) = datePanel(1f, null, null)
        none.use { assertEquals("без выбора отмечена «Любая дата»", listOf(0), marked(it, panel, fill)) }
        quickPeriods(today).forEachIndexed { index, period ->
            val (f, p, s) = datePanel(1f, period.second.first, period.second.last)
            f.use { assertEquals("стоит «${period.first}»", listOf(index + 1), marked(it, p, s)) }
        }
    }

    /** Дата — кнопкой в строке заголовка архива: шапка архива той же высоты, что и поиска, — задачи не прыгают при переходе. */
    @Test
    fun `шапка архива с кнопкой даты — той же высоты, что и поиска`() {
        for (density in listOf(1f, 2f)) {
            val what = "масштаб ${(density * 100).toInt()}%"
            val search = frame(data(0, 0, done = 1), density).use { it.cardsTop(what) to it.cards().size }
            val archive = frame(data(0, 0, done = 1), density, SearchState.DONE).use { it.cardsTop(what) to it.cards().size }
            assertEquals("$what: шапка архива выше или ниже шапки поиска", search.first, archive.first)
            assertEquals("$what: в архиве только выполненные", 1, archive.second)
            assertEquals("$what: всего карточек до низа окна", 8, search.second)
        }
    }
}
