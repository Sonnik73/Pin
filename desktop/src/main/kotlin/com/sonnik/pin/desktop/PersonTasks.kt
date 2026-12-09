package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.PersonEntity

/**
 * Окно «Задачи: Аня» — открытые задачи человека строками «Сегодня», отдельным окном над карточкой. Карточка остаётся под ним
 * с тем, что в ней успели написать: «← Карточка» и крестик закрывают список и возвращают к ней. Метка «👤» в строке ведёт
 * списком другого человека в этом же окне — тогда «←» возвращает к прежнему списку, а крестик закрывает окно совсем.
 * Задача открывается своим окном поверх списка.
 *
 * [persons] — чьи списки открыты, снизу вверх; [show] — каким сделать стек после шага (пустой — закрыть окно).
 */
@Composable
internal fun PersonTasksWindow(
    data: PinData,
    persons: List<String>,
    today: Long,
    show: (List<String>) -> Unit,
    /** Задачи людей, посчитанные одним проходом на смену данных; без параметра окно считает их само. */
    index: Assignments.Index = remember(data, today) { Assignments.index(data.people, data.entries, today) },
) {
    val named = { id: String -> data.people.firstOrNull { it.id == id && !it.deleted } }
    val person = persons.lastOrNull()?.let(named) ?: return
    val previous = persons.getOrNull(persons.size - 2)?.let(named)
    DialogWindow(
        onCloseRequest = { show(emptyList()) },
        title = "Задачи: ${person.name.trim()}",
        state = rememberDialogState(size = dialogSize(620, 780)),
        resizable = true,
    ) {
        PinTheme {
            // Метка человека в строке ведёт другим списком здесь же, а не карточкой: карточка под окном осталась бы от прежнего
            // человека — уже без недописанного. Своя метка ничего не открывает: его список и так открыт. Самого открывателя
            // держим через состояние: тогда действия меняются только со сменой родительских, и строки списка не перерисовываются
            // из-за новых действий при каждой перерисовке окна.
            val parent = LocalActions.current
            val showOther by rememberUpdatedState { id: String -> if (id != person.id) show(persons + id) }
            val actions = remember(parent) { parent.copy(openPerson = { id -> showOther(id) }) }
            CompositionLocalProvider(LocalActions provides actions) {
                key(person.id) {
                    PersonTasksContent(data, person, today, back = if (previous == null) "← Карточка" else "← ${previous.name.trim()}", onBack = { show(persons.dropLast(1)) }, index = index)
                }
            }
        }
    }
}

/**
 * Содержимое окна: возврат на уровень выше ([back] — «← Карточка» или «← Аня») и разделы «Сегодня» — только задачи этого
 * человека (правило общее с телефоном, [Assignments.sections]). Открытые только: отмеченная уходит в выполненные, как
 * на «Сегодня». Чужая задача, где у него часть пунктов, раскрыта сразу.
 */
@Composable
internal fun PersonTasksContent(
    data: PinData,
    person: PersonEntity,
    today: Long,
    back: String,
    onBack: () -> Unit,
    /** Задачи людей, посчитанные одним проходом на смену данных; без параметра список считает их сам. */
    index: Assignments.Index = remember(data, today) { Assignments.index(data.people, data.entries, today) },
) {
    val sections = remember(index, person.id) { index.sections(person) }
    val expandedIds = remember(sections) { sections.all.filter { it.items.isNotEmpty() }.map { it.entry.id }.toSet() }
    fun tasks(lines: List<Assignments.Line>) = lines.map { it.task }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text(back) }
        }
        if (sections.all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в её описании.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // «⏱ Фокус по задаче» в этих строках нет: он сменил бы вкладку под окном и закрыл карточку, а окно списка осталось бы с «← Карточка» в никуда.
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                section("Перенесённые", tasks(sections.rolledOver), data, today, expandedIds = expandedIds, focusMenu = false)
                section("На сегодня", tasks(sections.today), data, today, expandedIds = expandedIds, focusMenu = false)
                // «Скоро» здесь за любую дальность — день при каждой задаче. Выключатель «Скоро» про неделю внизу «Сегодня»
                // и на список не влияет: без будущих задач он не был бы всем, что на человеке.
                section("Скоро", tasks(sections.upcoming), data, today, showDay = true, expandedIds = expandedIds, focusMenu = false)
                // Без дня задачу из списка не закрывают (правилам нечего закрывать) — строка открывает её и переносит на день.
                section("Без даты", tasks(sections.undated), data, today, expandedIds = expandedIds, hint = NO_DATE_HINT, focusMenu = false)
                item(key = "tail") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** Под заголовком «Без даты»: почему у этих строк кружок не нажимается. */
internal const val NO_DATE_HINT = "День не поставлен — отметить нельзя. Откройте задачу и выберите день или правой кнопкой мыши: «На сегодня», «На завтра»."
