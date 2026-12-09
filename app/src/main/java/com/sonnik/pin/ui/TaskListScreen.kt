package com.sonnik.pin.ui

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
import com.sonnik.pin.data.EntryList

/**
 * Открыть список задач слоем над экраном: тег («#работа») или список («Дом») в строке задачи ведут их задачами строками
 * «Сегодня». Как именно открывать, решает экран ([AppRoot]); строка только просит ([TaskRow]).
 * Аргумент — код слоя: [EntryList.encode] для тега и списка, «[PERSON_LAYER]<id>» для человека.
 */
val LocalEntryLists = compositionLocalOf<(String) -> Unit> { {} }

/** Слой «задачи человека» в стопке списков; тег и список хранятся своим кодом ([EntryList.encode]). */
internal const val PERSON_LAYER = "person:"

/** Код слоя для тега или списка — таким его передают [LocalEntryLists]. */
internal fun EntryList.code(): String = EntryList.encode(this)

/** Слой, закрытый другим сверху: пока тот не закроется, его не видят ни TalkBack (семантика снята), ни фокус с клавиатуры. */
internal fun Modifier.covered(covered: Boolean): Modifier =
    if (!covered) this else clearAndSetSemantics { }.focusProperties { canFocus = false }

/**
 * Задачи строками «Сегодня» — общий экран для любого их набора: задачи человека ([PersonTasksScreen]), тега, списка.
 * Какие задачи и по каким разделам — общее с Windows правило ([Assignments]); здесь только показ: те же разделы и строки,
 * что на «Сегодня» ([section], [TaskRow]). Открытые только: отмеченная уходит в выполненные, как с «Сегодня». Чужая задача,
 * где у человека часть пунктов, раскрыта сразу — его дело видно без нажатия.
 *
 * Лежит над тем, откуда его открыли, — карточкой человека ([PersonStack]) или экраном ([ListStack]); задача, открытая
 * из списка, — над списком.
 */
@OptIn(ExperimentalMaterial3Api::class)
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
    /** Свайп влево — на завтра. */
    onTomorrow: (String) -> Unit = {},
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
) {
    val expandedIds = remember(sections) { sections.all.filter { it.items.isNotEmpty() }.map { it.entry.id }.toSet() }
    val fail = failWithConfirm(onFail)
    // Экран под списком остаётся как был, но его поле больше не в фокусе — клавиатура закрывается и не заслоняет список.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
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
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
            )
        },
    ) { padding ->
        if (sections.all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding).padding(32.dp), contentAlignment = Alignment.Center) {
                Text(emptyText, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
                section("Перенесённые", sections.rolledOver.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, accent = true, onTomorrow = onTomorrow, onFail = fail)
                section("На сегодня", sections.today.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, onTomorrow = onTomorrow, onFail = fail)
                // «Скоро» здесь за любую дальность — день при каждой задаче. Выключатель «Скоро» про неделю внизу «Сегодня»
                // и на список не влияет: без будущих задач он не был бы всем, что открытых по этому списку.
                section("Скоро", sections.upcoming.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, showDay = true)
                // Без дня задачу из списка не закрывают (правилам нечего закрывать) — строка открывает её и уносит «на завтра».
                section("Без даты", sections.undated.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, hint = NO_DATE_HINT, onTomorrow = onTomorrow)
            }
        }
    }
}

/** Под заголовком «Без даты»: почему у этих строк нет галочки. */
internal const val NO_DATE_HINT = "День не поставлен — отметить нельзя. Откройте задачу и выберите день или смахните влево: на завтра."

/**
 * Стопка списков над экраном — то, что открыли из строк задач: тег или список на «Сегодня» и в списке человека, метка «👤»
 * в таком списке. Открыт верхний слой; «Назад» снимает его и возвращает к прежнему. Экран под стопкой остаётся в композиции
 * (недописанное в карточке человека никуда не девается), но закрыт для TalkBack и клавиатуры — его закрывает [AppRoot].
 * Задача, открытая из списка, — быстрой правкой или редактором над стопкой; плашки («Выполнено · Отменить») — здесь же.
 *
 * [layers] — что открыто, снизу вверх: код тега или списка ([EntryList.encode]) либо «person:<id>»; удалённого человека
 * [AppRoot] из стопки убирает. [state] держит состояние каждого слоя (место прокрутки, раскрытые описания), пока он
 * закрыт другим слоем или задачей из него.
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
) {
    val shown = layers.lastOrNull() ?: return
    // Метка человека в строке ведёт другим слоем сюда же, а не карточкой под стопкой: до неё сквозь списки не добраться,
    // и «Назад» в карточке вёл бы не туда. Самого открывателя держим через состояние — lookup меняется только со сменой людей,
    // и строки списка не перерисовываются из-за нового lookup при каждой перерисовке списка.
    val openList = LocalEntryLists.current
    val people = LocalPeople.current
    val openOther by rememberUpdatedState { id: String -> openList(PERSON_LAYER + id) }
    val listed = remember(people) { people.opening { id -> openOther(id) } }
    CompositionLocalProvider(LocalPeople provides listed) {
        Box(Modifier.fillMaxSize()) {
            key(shown) {
                state.SaveableStateProvider(shown) {
                    val list = EntryList.decode(shown)
                    if (list == null) {
                        PersonTasksScreen(ui, shown.removePrefix(PERSON_LAYER), onBack = onBack, onOpen = onOpen, onToggle = onToggle, onBodyChange = onBodyChange, onTomorrow = onTomorrow, onFail = onFail)
                    } else {
                        // Записи читаются один раз на смену данных и на смену списка.
                        val sections = remember(ui, list) { list.sections(ui.entries.values, ui.today) }
                        val listName = ui.listsById[list.id]?.name
                        val emptyText = when {
                            list.kind == EntryList.Kind.TAG -> "Задач с тегом #${list.id} нет.\nТеги ставят в задаче — поле «Теги через запятую»."
                            // Список удалили с другого устройства, пока его слой открыт: вместе с ним задачи лишились списка.
                            listName == null -> "Этот список удалили — задач в нём больше нет."
                            else -> "Задач в списке «$listName» нет.\nСписок выбирают в задаче — строка «Список»."
                        }
                        TaskListScreen(
                            ui = ui,
                            caption = if (list.kind == EntryList.Kind.TAG) "ТЕГ" else "СПИСОК",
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
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}
