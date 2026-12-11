package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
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

    /** [tags] тегов у первой записи и [lists] списков «С1», «С2»…; из шести задач одна — важная, когда [important]. */
    private fun data(tags: Int, lists: Int, important: Boolean = false): PinData {
        fun e(id: String, title: String, day: Long, priority: Priority = Priority.NORMAL) =
            EntryEntity(
                id = id, type = EntryType.ONE_TIME.name, title = title, dueDay = day, originalDay = day,
                createdAt = t0, updatedAt = t0, priority = priority.level,
            )
        return PinData(
            entries = listOf(e("all", "Всё сразу", today).copy(tags = (1..tags).joinToString(","))) +
                (1..6).map { e("t$it", "Задача $it", today - it.toLong() + 1, if (important && it == 2) Priority.HIGH else Priority.NORMAL) },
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

        /** Колесо мыши над ([x], [y]): список сдвигается на [px] пикселей вниз. */
        fun wheel(x: Int, y: Int, px: Int) {
            fun pointer(at: Int, ay: Int) = listOf(ComposeScenePointer(PointerId(0), Offset(at.toFloat(), ay.toFloat()), false, PointerType.Mouse))
            scene.sendPointerEvent(PointerEventType.Move, pointer(x, y))
            scene.sendPointerEvent(
                PointerEventType.Scroll, pointer(x, y),
                buttons = PointerButtons(isPrimaryPressed = false), scrollDelta = Offset(0f, px.toFloat()),
            )
            // Список докручивается, пока курсор над ним: уводить его — только после перерисовки.
            render()
            render()
            scene.sendPointerEvent(PointerEventType.Move, pointer(image.width - 1, image.height - 1))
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

        /** Верх первой карточки; карточки нет — проверка падает здесь, а не на координатах снимка. */
        fun cardsTop(what: String): Int = cards().firstOrNull().also { assertTrue("$what — в окне нет карточки задачи", it != null) }!!
    }

    private fun frame(data: PinData, density: Float): Frame {
        var card = Color.Unspecified
        var outline = Color.Unspecified
        var background = Color.Unspecified
        val shot = shot(1120, 820, density) {
            PinTheme(dark = false) {
                card = MaterialTheme.colorScheme.surfaceContainerLow
                outline = MaterialTheme.colorScheme.outline
                background = MaterialTheme.colorScheme.background
                SearchPane(data, today, SearchState.ALL, 0)
            }
        }
        return Frame(shot, card, outline, background)
    }

    /** Верх карточки при [tags] тегах и [lists] списках; карточка должна найтись. */
    private fun top(tags: Int, lists: Int, density: Float): Int =
        frame(data(tags, lists), density).use { it.cardsTop("масштаб ${(density * 100).toInt()}%, тегов $tags, списков $lists") }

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
                            types = if (selected) setOf(EntryType.ONE_TIME, EntryType.RECURRING) else emptySet(),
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
                assertTrue("$scale: у отмеченной строки галочка не залита (${box(1)})", box(1) > filled)
                assertTrue("$scale: у второй отмеченной строки галочка не залита", box(2) > filled)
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

    /** Длинный список — не выше потолка, лишнее прокручивается колесом, а строка поиска и короткий список — на месте и своей высоты. */
    @Test
    fun `длинный список фильтра прокручивается, не выходя за потолок`() {
        assertEquals("двадцать строк под потолком 200 — панель выше потолка", 200, panelHeight(1f, 20, cap = 200))
        assertTrue("две строки под тем же потолком растянули панель", panelHeight(1f, 2, cap = 200) < 200)
        var outline = Color.Unspecified
        var box = Color.Unspecified
        val shot = shot(400, 400, 1f) {
            PinTheme(dark = false) {
                outline = MaterialTheme.colorScheme.outline
                box = MaterialTheme.colorScheme.onSurfaceVariant
                loose {
                    FilterMenuPanel((1..20).map { "тег$it" }, emptySet(), { it }, {}, Modifier.width(300.dp).heightIn(max = 200.dp), searchHint = "Найти тег")
                }
            }
        }
        shot.use { f ->
            // Строка поиска занимает 68 пикселей, строки списка — по 48; рамка галочки первой строки — на 14-м пикселе строки.
            // Колесо крутит над второй строкой (курсор на 150-м пикселе): его подсветка не касается проверяемой линии.
            val y = 68 + 14
            val field = { f.pixels(0, 0, 300, 68, outline) }
            val frame = { f.pixels(12, y, 20, 1, box) }
            val fieldBefore = field()
            assertTrue("рамка строки поиска не нашлась", fieldBefore > 100)
            assertTrue("рамка галочки первой строки не нашлась", frame() > 10)
            // На 120 пикселей вниз: на месте первой строки оказывается середина третьей — ниже галочки.
            f.wheel(150, 150, 120)
            assertTrue("после колеса список не сдвинулся", frame() == 0)
            assertEquals("колесо сдвинуло строку поиска", fieldBefore, field())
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
}
