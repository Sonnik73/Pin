package com.sonnik.pin.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.sonnik.pin.engine.tr

/**
 * Карточка человека и то, что открывают из неё, слоями снизу вверх: карточка → список его задач («Задачи · N») → список
 * другого человека (метка «👤» в строке) → задача, открытая из списка. «Назад» поднимается на уровень выше. Карточка под
 * списком остаётся в композиции, так что написанное в ней без «Сохранить» никуда не девается; слой, закрытый другим,
 * для TalkBack и клавиатуры (Tab, стрелки) закрыт. Плашки («Выполнено · Отменить») показываются и здесь — отмечают и в списке.
 * Тег или список в строке открывают свои задачи стопкой над карточкой ([ListStack]).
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
                    // Человек уже в стопке (Аня → Борис → снова метка Ани) — возвращаемся к его слою, а не кладём второй:
                    // иначе «назад» проходил бы тот же список дважды, а прокрутка нижнего слоя терялась.
                    // Самого открывателя держим через состояние: тогда lookup меняется только со сменой людей, и строки
                    // списка не перерисовываются из-за нового lookup при каждой перерисовке списка.
                    val openOther by rememberUpdatedState { id: String ->
                        val at = open.indexOf(id)
                        lists = if (at >= 0) open.take(at + 1) else open + id
                    }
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

/**
 * Задачи человека строками «Сегодня» — [TaskListScreen] с его задачами (правило общее — [Assignments.sections]): открытые,
 * у чужой задачи с его пунктом — строка раскрыта сразу. Лежит над карточкой человека ([PersonStack]) или слоем стопки
 * списков ([ListStack]), а задача, открытая из списка, — над списком.
 */
@Composable
internal fun PersonTasksScreen(
    ui: PinUi,
    personId: String,
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onBodyChange: (String, String) -> Unit = { _, _ -> },
    /** Свайп влево — на завтра; null — свайп выключен. */
    onTomorrow: ((String) -> Unit)? = null,
    /** «Не получилось выполнить» — у задач на сегодня и раньше. */
    onFail: (String) -> Unit = {},
    /** Записи, прочитанные один раз на смену данных; без параметра список читает их сам. */
    index: PeopleIndex = remember(ui) { PeopleIndex(ui) },
) {
    val person = ui.people.firstOrNull { it.id == personId } ?: return
    val sections = remember(index, personId) { index.assignments.sections(person) }
    TaskListScreen(
        ui = ui,
        caption = tr("ЗАДАЧИ"),
        title = person.name,
        sections = sections,
        emptyText = tr("Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в её описании."),
        onBack = onBack,
        onOpen = onOpen,
        onToggle = onToggle,
        onBodyChange = onBodyChange,
        onTomorrow = onTomorrow,
        onFail = onFail,
    )
}
