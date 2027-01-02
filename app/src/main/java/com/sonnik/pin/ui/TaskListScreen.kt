package com.sonnik.pin.ui

import androidx.compose.ui.platform.LocalDensity
import com.sonnik.pin.engine.HelpTopic
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.TaskSnapshot
import com.sonnik.pin.engine.tr
import java.time.LocalDate

/**
 * Открыть список задач слоем над экраном: тег («#работа») или список («Дом») в строке задачи, заголовок поля матрицы, строка
 * «Задачи · N» в панели дня ведут своими задачами строками «Сегодня». Как именно открывать, решает экран ([AppRoot]); место,
 * откуда открыли, только просит ([TaskRow], [MatrixScreen], [CalendarScreen]).
 * Аргумент — код слоя: [EntryList.encode] для тега, списка, квадранта и дня, «[PERSON_LAYER]<id>» для человека.
 */
val LocalEntryLists = compositionLocalOf<(String) -> Unit> { {} }

/** Слой «задачи человека» в стопке списков; тег, список, квадрант и день хранятся своим кодом ([EntryList.encode]). */
internal const val PERSON_LAYER = "person:"

/** Код слоя для списка — таким его передают [LocalEntryLists]. */
internal fun EntryList.code(): String = EntryList.encode(this)

/** Слой, закрытый другим сверху: пока тот не закроется, его не видят ни TalkBack (семантика снята), ни фокус с клавиатуры. */
internal fun Modifier.covered(covered: Boolean): Modifier =
    if (!covered) this else clearAndSetSemantics { }.focusProperties { canFocus = false }

/**
 * Рамка экрана списка: подпись и заголовок, «Назад», пустое состояние и «Не получилось» с вопросом. [content] получает
 * отступы окна и готовое «Не получилось» и рисует строки.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListFrame(
    caption: String,
    title: String,
    empty: Boolean,
    /** Что сказать, когда задач нет. */
    emptyText: String,
    onBack: () -> Unit,
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit,
    content: @Composable (padding: PaddingValues, fail: (TaskSnapshot, EntryEntity) -> Unit) -> Unit,
) {
    val fail = failWithConfirm(onFail)
    // Экран под списком остаётся как был, но его поле больше не в фокусе — клавиатура закрывается и не заслоняет список.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                actions = { HelpButton(HelpTopic.ENTRIES) },
                title = {
                    Column {
                        if (LocalDensity.current.fontScale <= 1.25f) Text(
                            caption,
                            style = MaterialTheme.typography.labelMedium,
                            letterSpacing = 1.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
            )
        },
    ) { padding ->
        if (empty) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(emptyText, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            content(padding, fail)
        }
    }
}

/**
 * Задачи строками «Сегодня» — общий экран для любого их набора: задачи человека ([PersonTasksScreen]), тега, списка.
 * Какие задачи и по каким разделам — общее с Windows правило ([Assignments]); здесь только показ: те же разделы и строки,
 * что на «Сегодня» ([section], [TaskRow]). Открытые только: отмеченная уходит в выполненные, как с «Сегодня». Чужая задача,
 * где у человека часть пунктов, раскрыта сразу — его дело видно без нажатия.
 *
 * Лежит над тем, откуда его открыли, — карточкой человека ([PersonStack]) или экраном ([ListStack]); задача, открытая
 * из списка, — над списком.
 */
@Composable
internal fun TaskListScreen(
    ui: PinUi,
    /** Строка над заголовком — какой это список: «ЗАДАЧИ», «ТЕГ», «СПИСОК». */
    caption: String,
    title: String,
    sections: Assignments.Sections,
    /** Что сказать, когда задач нет. */
    emptyText: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
) {
    val expandedIds = remember(sections) { sections.all.filter { it.items.isNotEmpty() }.map { it.entry.id }.toSet() }
    // После отметки список ещё мгновение показывает данные, какие были на нажатие ([ListHold]): строку с галочкой видно,
    // прежде чем она уйдёт из списка. Сама отметка уходит в базу сразу.
    val hold = remember { ListHold() }
    val requestHold = remember { { hold.hold() } }
    val (shownSections, shownUi) = hold.settled(sections to ui)
    // Пустоту считает то, что показано: сразу после отметки последней задачи ещё видна строка с галочкой, а не «задач нет».
    ListFrame(caption, title, shownSections.all.isEmpty(), emptyText, onBack, onFail) { padding, fail ->
        CompositionLocalProvider(LocalRowHold provides requestHold) {
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            section(tr("Перенесённые"), shownSections.rolledOver.map { it.task }, shownUi, onOpen, onToggle, onBodyChange, expandedIds, accent = true, onTomorrow = onTomorrow, onFail = fail)
            section(tr("На сегодня"), shownSections.today.map { it.task }, shownUi, onOpen, onToggle, onBodyChange, expandedIds, onTomorrow = onTomorrow, onFail = fail)
            // «Скоро» здесь за любую дальность — день при каждой задаче. Выключатель «Скоро» про неделю внизу «Сегодня»
            // и на список не влияет: без будущих задач он не был бы всем, что открытых по этому списку.
            section(tr("Скоро"), shownSections.upcoming.map { it.task }, shownUi, onOpen, onToggle, onBodyChange, expandedIds, showDay = true)
            // Без дня задачу из списка не закрывают (правилам нечего закрывать) — строка открывает её и уносит «на завтра».
            section(tr("Без даты"), shownSections.undated.map { it.task }, shownUi, onOpen, onToggle, onBodyChange, expandedIds, hint = NO_DATE_HINT, onTomorrow = onTomorrow)
        }
        }
    }
}

/**
 * Часть списка без разделов «Сегодня»: строки в порядке правила; [title] = null — без заголовка. [showDay] — день при каждой
 * строке: нужен, когда дни разные (квадрант), и лишний, когда все строки — один день (его пишет заголовок).
 */
internal class RowGroup(val title: String?, val rows: List<EntryList.Row>, val showDay: Boolean = false)

/**
 * Список без разделов «Сегодня» — квадрант матрицы и день календаря: строки в том порядке, как их считают матрица и календарь
 * ([EntryList.rows]), день при каждой — список не разделён по дням. Те же строки, что на «Сегодня» ([TaskLine]), только
 * показанные группами ([groups]) — с заголовком или без. [look] — что строка может сверх обычного: звёздочка важности в
 * списке квадранта, «нельзя отметить» у плана и будущего повтора; [hint] — над первыми строками.
 *
 * Открытые только, кроме выполненной сегодня в матрице: она остаётся на месте до конца дня, и галочка её возвращает.
 */
@Composable
internal fun RowListScreen(
    ui: PinUi,
    caption: String,
    title: String,
    groups: List<RowGroup>,
    look: (TaskSnapshot) -> RowLook = { RowLook() },
    hint: String? = null,
    /** Что сказать, когда строк нет. */
    emptyText: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
) {
    // После отметки список ещё мгновение показывает данные, какие были на нажатие ([ListHold]): строку с галочкой видно,
    // прежде чем она уйдёт из списка. Сама отметка уходит в базу сразу.
    val hold = remember { ListHold() }
    val requestHold = remember { { hold.hold() } }
    val (shownGroups, shownUi) = hold.settled(groups to ui)
    // Пустоту считает то, что показано: сразу после отметки последней задачи ещё видна строка с галочкой, а не «задач нет».
    ListFrame(caption, title, shownGroups.all { it.rows.isEmpty() }, emptyText, onBack, onFail) { padding, fail ->
        CompositionLocalProvider(LocalRowHold provides requestHold) {
        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
            hint?.let {
                item(key = "hint") {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 4.dp, bottom = 2.dp),
                    )
                }
            }
            shownGroups.forEach { group ->
                section(group.title, group.rows.map { it.line.task }, shownUi, onOpen, onToggle, onBodyChange, emptySet(), showDay = group.showDay, onTomorrow = onTomorrow, onFail = fail, look = look)
            }
        }
        }
    }
}

/** Под заголовком «Без даты»: почему у этих строк нет галочки. Геттер, а не const: язык меняется при работающем приложении. */
internal val NO_DATE_HINT: String
    get() = tr("День не поставлен — отметить нельзя. Откройте задачу и выберите день или смахните влево: на завтра.")

/**
 * Стопка списков над экраном — то, что открыли из строк и заголовков: тег или список на «Сегодня» и в списке человека, метка
 * «👤» в таком списке, поле матрицы, задачи дня из панели календаря. Открыт верхний слой; «Назад» снимает его и возвращает
 * к прежнему. Экран под стопкой остаётся в композиции (недописанное в карточке человека никуда не девается), но закрыт для
 * TalkBack и клавиатуры — его закрывает [AppRoot]. Задача, открытая из списка, — быстрой правкой или редактором над стопкой;
 * плашки («Выполнено · Отменить») — здесь же.
 *
 * [layers] — что открыто, снизу вверх: код списка ([EntryList.encode] — тег, список, квадрант, день) либо «person:<id>»;
 * удалённого человека [AppRoot] из стопки убирает. [state] держит состояние каждого слоя (место прокрутки, раскрытые
 * описания), пока он закрыт другим слоем или задачей из него.
 */
@Composable
internal fun ListStack(
    layers: List<String>,
    ui: PinUi,
    snackbar: SnackbarHostState,
    state: SaveableStateHolder,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit,
    onTomorrow: (String) -> Unit,
    onFail: (String) -> Unit,
    /** Звёздочка важности в списке квадранта — переносит задачу в другое поле матрицы. */
    onImportant: (String, Boolean) -> Unit = { _, _ -> },
) {
    val shown = layers.lastOrNull() ?: return
    // Метка человека в строке ведёт другим слоем сюда же, а не карточкой под стопкой: до неё сквозь списки не добраться,
    // и «Назад» в карточке вёл бы не туда. Самого открывателя держим через состояние — lookup меняется только со сменой людей,
    // и строки списка не перерисовываются из-за нового lookup при каждой перерисовке списка.
    val openList = LocalEntryLists.current
    val people = LocalPeople.current
    val openOther by rememberUpdatedState { id: String -> openList(PERSON_LAYER + id) }
    val listed = remember(people) { people.opening { id -> openOther(id) } }
    val plansOn = Feature.PLANS.on()
    CompositionLocalProvider(LocalPeople provides listed) {
        Box(Modifier.fillMaxSize()) {
            key(shown) {
                state.SaveableStateProvider(shown) {
                    val list = EntryList.decode(shown)
                    when {
                        list == null -> PersonTasksScreen(ui, shown.removePrefix(PERSON_LAYER), onBack = onBack, onOpen = onOpen, onToggle = onToggle, onBodyChange = onBodyChange, onTomorrow = onTomorrow, onFail = onFail)
                        // Поле матрицы и день календаря — списки без разделов «Сегодня»: какие строки и в каком порядке, считает
                        // то же правило, что матрицу и панель дня ([EntryList.rows]).
                        list.kind == EntryList.Kind.QUADRANT || list.kind == EntryList.Kind.DAY -> {
                            // Записи читаются один раз на смену данных и на смену списка.
                            val rows = remember(ui, list, plansOn) { list.rows(ui.entries.values, ui.today, plansOn) }
                            if (list.kind == EntryList.Kind.QUADRANT) {
                                val quadrant = Quadrant.entries.first { it.name == list.id }
                                val important = quadrant.important
                                RowListScreen(
                                    ui = ui,
                                    caption = tr("МАТРИЦА"),
                                    title = quadrant.title,
                                    groups = listOf(RowGroup(null, rows, showDay = true)),
                                    // Подсказка поля — как в матрице, с заглавной буквы.
                                    hint = quadrant.hint.replaceFirstChar { it.uppercase() },
                                    // План отмечать нельзя — только открыть, и дня у него может не быть; у каждой строки звёздочка, как в самом поле.
                                    look = { task ->
                                        RowLook(
                                            canToggle = if (task.type == EntryType.PLAN) false else null,
                                            notes = if (task.type == EntryType.PLAN) listOf(tr("💡 план")) else emptyList(),
                                            trailing = { ImportanceStar(important) { onImportant(task.id, it) } },
                                        )
                                    },
                                    emptyText = if (quadrant == Quadrant.DO) tr("Пусто — хорошо.") else tr("В этом поле матрицы ничего нет."),
                                    onBack = onBack,
                                    onOpen = onOpen,
                                    onToggle = onToggle,
                                    onBodyChange = onBodyChange,
                                    onTomorrow = onTomorrow,
                                    onFail = onFail,
                                )
                            } else {
                                val projected = rows.filter { it.projected }.map { it.line.entry.id }.toSet()
                                // Год в заголовке — только чужой: своего читают по календарю.
                                val otherYear = LocalDate.ofEpochDay(list.day).year != LocalDate.ofEpochDay(ui.today).year
                                RowListScreen(
                                    ui = ui,
                                    caption = tr("ДЕНЬ"),
                                    title = RuText.headline(list.day, year = otherYear),
                                    groups = listOf(
                                        RowGroup(tr("Задачи"), rows.filter { it.line.entry.id !in projected }),
                                        RowGroup(tr("Будущие повторы"), rows.filter { it.line.entry.id in projected }),
                                    ),
                                    // Повтор ещё не начался: строка только показывает его в этот день.
                                    look = { task -> if (task.id in projected) RowLook(canToggle = false, notes = listOf(tr("будущий повтор"))) else RowLook() },
                                    emptyText = tr("В этот день задач нет."),
                                    onBack = onBack,
                                    onOpen = onOpen,
                                    onToggle = onToggle,
                                    onBodyChange = onBodyChange,
                                    onTomorrow = onTomorrow,
                                    onFail = onFail,
                                )
                            }
                        }
                        else -> {
                            // Записи читаются один раз на смену данных и на смену списка.
                            val sections = remember(ui, list) { list.sections(ui.entries.values, ui.today) }
                            val listName = ui.listsById[list.id]?.name
                            val emptyText = when {
                                list.kind == EntryList.Kind.TAG -> tr("Задач с тегом #{0} нет.\nТеги ставят в задаче — поле «Теги через запятую».", list.id)
                                // Список удалили с другого устройства, пока его слой открыт: вместе с ним задачи лишились списка.
                                listName == null -> tr("Этот список удалили — задач в нём больше нет.")
                                else -> tr("Задач в списке «{0}» нет.\nСписок выбирают в задаче — строка «Список».", listName)
                            }
                            TaskListScreen(
                                ui = ui,
                                caption = if (list.kind == EntryList.Kind.TAG) tr("ТЕГ") else tr("СПИСОК"),
                                title = list.title(listName),
                                sections = sections,
                                emptyText = emptyText,
                                onBack = onBack,
                                onOpen = onOpen,
                                onToggle = onToggle,
                                onBodyChange = onBodyChange,
                                onTomorrow = onTomorrow,
                                onFail = onFail,
                            )
                        }
                    }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}
