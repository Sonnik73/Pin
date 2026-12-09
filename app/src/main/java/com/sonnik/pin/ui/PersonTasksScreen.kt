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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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

/**
 * Карточка человека и то, что открывают из неё, слоями снизу вверх: карточка → список его задач («Задачи · N») → список
 * другого человека (метка «👤» в строке) → задача, открытая из списка. «Назад» поднимается на уровень выше. Карточка под
 * списком остаётся в композиции, так что написанное в ней без «Сохранить» никуда не девается; слой, закрытый другим,
 * для TalkBack и клавиатуры (Tab, стрелки) закрыт. Плашки («Выполнено · Отменить») показываются и здесь — отмечают и в списке.
 *
 * [card] и [list] — что показать слоями; [alive] — жив ли человек (удалённого правкой с другого устройства из стопки
 * пропускают), [editor] — задача над списком или null.
 */
@Composable
internal fun PersonStack(
    /** Чья карточка; null — новый человек. Смена человека — новая стопка: недописанное прежнего никуда не переносится. */
    personId: String?,
    alive: (String) -> Boolean,
    snackbar: SnackbarHostState,
    editor: (@Composable () -> Unit)?,
    card: @Composable (onOpenTasks: () -> Unit) -> Unit,
    list: @Composable (personId: String, onBack: () -> Unit) -> Unit,
) {
    key(personId) {
        // Чьи списки открыты, снизу вверх: первый — задачи человека из карточки, следующие — куда повела метка «👤».
        var lists by rememberSaveable { mutableStateOf(listOf<String>()) }
        val open = lists.filter(alive)
        val shown = open.lastOrNull()
        LaunchedEffect(open) {
            if (open.isEmpty()) lists = emptyList()
        }
        val people = LocalPeople.current
        Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().covered(editor != null)) {
                Box(Modifier.fillMaxSize().covered(shown != null)) { card { personId?.let { lists = listOf(it) } } }
                if (shown != null) {
                    // Метка человека в строке ведёт другим списком здесь же, а не карточкой: карточка под списком осталась бы
                    // от прежнего человека — уже без недописанного. Своя метка ничего не открывает: его список и так открыт.
                    // Самого открывателя держим через состояние: тогда lookup меняется только со сменой людей, и строки
                    // списка не перерисовываются из-за нового lookup при каждой перерисовке списка.
                    val openOther by rememberUpdatedState { id: String -> if (id != shown) lists = open + id }
                    val listed = remember(people) { people.opening { id -> openOther(id) } }
                    CompositionLocalProvider(LocalPeople provides listed) {
                        key(shown) { list(shown) { lists = open.dropLast(1) } }
                    }
                }
            }
            editor?.invoke()
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Слой, закрытый другим сверху: пока тот не закроется, его не видят ни TalkBack (семантика снята), ни фокус с клавиатуры. */
private fun Modifier.covered(covered: Boolean): Modifier =
    if (!covered) this else clearAndSetSemantics { }.focusProperties { canFocus = false }

/**
 * Задачи человека — как «Сегодня»: те же строки и разделы, только его задачи (правило общее — [Assignments.sections]).
 * Открытые только: отмеченная уходит в выполненные, как с «Сегодня». Чужая задача, где у него часть пунктов, раскрыта сразу —
 * его дело видно без нажатия. Лежит над карточкой человека ([PersonStack]), а задача, открытая из списка, — над списком.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PersonTasksScreen(
    ui: PinUi,
    personId: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Свайп влево — на завтра. */
    onTomorrow: (String) -> Unit = {},
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
    /** Записи, прочитанные один раз на смену данных; без параметра список читает их сам. */
    index: PeopleIndex = remember(ui) { PeopleIndex(ui) },
) {
    val person = ui.people.firstOrNull { it.id == personId } ?: return
    val sections = remember(index, personId) { index.assignments.sections(person) }
    val expandedIds = remember(sections) { sections.all.filter { it.items.isNotEmpty() }.map { it.entry.id }.toSet() }
    val fail = failWithConfirm(onFail)
    // Карточка под списком остаётся как была, но её поле больше не в фокусе — клавиатура закрывается и не заслоняет список.
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    BackHandler(onBack = onBack)
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            "ЗАДАЧИ",
                            style = MaterialTheme.typography.labelMedium,
                            letterSpacing = 1.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            person.name,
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
                Text(
                    "Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в её описании.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(bottom = 96.dp)) {
                section("Перенесённые", sections.rolledOver.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, accent = true, onTomorrow = onTomorrow, onFail = fail)
                section("На сегодня", sections.today.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, onTomorrow = onTomorrow, onFail = fail)
                // «Скоро» здесь за любую дальность — день при каждой задаче. Выключатель «Скоро» про неделю внизу «Сегодня»
                // и на список не влияет: без будущих задач он не был бы всем, что на человеке.
                section("Скоро", sections.upcoming.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, showDay = true)
                // Без дня задачу из списка не закрывают (правилам нечего закрывать) — строка открывает её и уносит «на завтра».
                section("Без даты", sections.undated.map { it.task }, ui, onOpen, onToggle, onBodyChange, expandedIds, hint = NO_DATE_HINT, onTomorrow = onTomorrow)
            }
        }
    }
}

/** Под заголовком «Без даты»: почему у этих строк нет галочки. */
internal const val NO_DATE_HINT = "День не поставлен — отметить нельзя. Откройте задачу и выберите день или смахните влево: на завтра."
