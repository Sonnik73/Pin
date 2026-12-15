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
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.tr

/** Слой «задачи человека» в стеке окна списков — «person:<id>»; тег и список хранятся своим кодом ([EntryList.encode]). */
internal const val PERSON_LAYER = "person:"

/**
 * Окно списков задач — открытые задачи строками «Сегодня»: человека («Задачи: Аня»), тега («#работа»), списка («Дом»),
 * поля матрицы («Матрица: Сделать сейчас») или дня календаря. Отдельное окно над тем, откуда его открыли. Над карточкой
 * человека карточка остаётся под ним с тем, что в ней успели написать: «← Карточка» и крестик закрывают список и возвращаются
 * к ней. Тег, список или поле матрицы открывают из главного окна — возвращать некуда, окно закрывает крестик. Метка «👤»,
 * тег или список в строке ведёт другим списком в этом же окне — тогда «←» возвращает к прежнему списку, а крестик закрывает
 * окно совсем. Задача открывается своим окном поверх списка.
 *
 * [stack] — какие списки открыты, снизу вверх: «person:<id>» или код тега/списка/поля/дня ([EntryList.encode]); [show] —
 * каким сделать стек после шага (пустой — закрыть окно).
 */
@Composable
internal fun TaskListsWindow(
    data: PinData,
    stack: List<String>,
    today: Long,
    show: (List<String>) -> Unit,
    /** Задачи людей, посчитанные одним проходом на смену данных; без параметра окно считает их само. */
    index: Assignments.Index = remember(data, today) { Assignments.index(data.people, data.entries, today) },
) {
    val top = stack.lastOrNull() ?: return
    val entryList = EntryList.decode(top)
    val person = if (entryList == null) data.people.firstOrNull { it.id == top.removePrefix(PERSON_LAYER) && !it.deleted } else null
    if (entryList == null && person == null) return
    // Поле матрицы и день календаря — строки без разделов «Сегодня»: какие и в каком порядке, считает то же правило,
    // что матрицу и панель дня ([EntryList.rows]); записи — досчитанные до сегодня, как карточки «Сегодня».
    val rows = remember(data, entryList, today) {
        if (entryList != null && entryList.kind != EntryList.Kind.TAG && entryList.kind != EntryList.Kind.LIST) {
            entryList.rows(data.entries, today) { Edits.rolled(it, today) }
        } else {
            emptyList()
        }
    }
    // Записи читаются один раз на смену данных — и на смену списка в окне.
    val sections = remember(data, index, top) { sectionsOf(data, index, top, today) }
    val listName = entryList?.let { data.listsById[it.id]?.name }
    val title = when {
        entryList == null -> tr("Задачи: {0}", person?.name?.trim())
        entryList.kind == EntryList.Kind.TAG -> tr("Задачи: #{0}", entryList.id)
        entryList.kind == EntryList.Kind.QUADRANT -> tr("Матрица: {0}", entryList.title(listName))
        entryList.kind == EntryList.Kind.DAY -> tr("Задачи: {0}", entryList.title(listName))
        // Список удалили с другого устройства, пока его слой открыт: вместе с ним задачи лишились списка.
        listName == null -> tr("Задачи: удалённый список")
        else -> tr("Задачи: список «{0}»", listName)
    }
    val emptyText = when {
        entryList == null -> tr("Задач нет.\nОтветственного выбирают в задаче, а пункт поручают кнопкой «👤 кому» в его описании.")
        entryList.kind == EntryList.Kind.TAG -> tr("Задач с тегом #{0} нет.\nТеги ставят в задаче — поле «Теги через запятую».", entryList.id)
        entryList.kind == EntryList.Kind.DAY -> tr("В этот день задач нет.")
        entryList.kind == EntryList.Kind.QUADRANT -> if (Quadrant.entries.first { it.name == entryList.id } == Quadrant.DO) tr("Пусто — хорошо.") else tr("В этом поле матрицы ничего нет.")
        listName == null -> tr("Этот список удалили — задач в нём больше нет.")
        else -> tr("Задач в списке «{0}» нет.\nСписок выбирают в задаче — «Список».", listName)
    }
    // «←» ведёт к списку под верхним; внизу стека человек лежит над своей карточкой, а тег или список открывали из главного окна.
    val back = when {
        stack.size > 1 -> "← ${nameOf(data, stack[stack.size - 2])}"
        person != null -> tr("← Карточка")
        else -> null
    }
    DialogWindow(
        onCloseRequest = { show(emptyList()) },
        title = title,
        state = rememberDialogState(size = dialogSize(620, 780)),
        resizable = true,
    ) {
        DarkTitleBar()
        PinTheme {
            // Метка человека (тег, список) в строке ведёт другим списком здесь же, а не карточкой или новой цепочкой окон:
            // карточка под окном осталась бы от прежнего человека — уже без недописанного. Тот же список, что уже открыт,
            // вторым слоем не кладётся. Самого открывателя держим через состояние: тогда действия меняются только со сменой
            // родительских, и строки списка не перерисовываются из-за новых действий при каждой перерисовке окна.
            val parent = LocalActions.current
            val showPerson by rememberUpdatedState { id: String -> if (PERSON_LAYER + id != top) show(stack + PERSON_LAYER + id) }
            val showList by rememberUpdatedState { list: EntryList -> val code = EntryList.encode(list); if (code != top) show(stack + code) }
            // План живёт на вкладке «Планы»: открыть его из окна — значит уйти туда, и окно списков закрывается само — иначе
            // оно осталось бы над другой вкладкой. То же, что делает щелчок по плану в самом поле матрицы.
            val openEntry by rememberUpdatedState { e: EntryEntity -> if (e.entryType == EntryType.PLAN) show(emptyList()); parent.open(e) }
            val actions = remember(parent) { parent.copy(openPerson = { id -> showPerson(id) }, openEntryList = { showList(it) }, open = { openEntry(it) }) }
            CompositionLocalProvider(LocalActions provides actions) {
                key(top) {
                    TaskListContent(data, sections, today, back = back, onBack = { show(stack.dropLast(1)) }, emptyText = emptyText, list = entryList, rows = rows)
                }
            }
        }
    }
}

/** Разделы «Сегодня» для слоя стека: человека — из индекса, тега или списка — по общему правилу ([EntryList.sections]). Полю и дню разделов не нужно — их строки передают отдельно ([TaskListContent.rows]). */
private fun sectionsOf(data: PinData, index: Assignments.Index, layer: String, today: Long): Assignments.Sections {
    val list = EntryList.decode(layer)
    if (list != null) return list.sections(data.entries, today)
    val person = data.people.firstOrNull { it.id == layer.removePrefix(PERSON_LAYER) && !it.deleted }
    val none = emptyList<Assignments.Line>()
    return if (person != null) index.sections(person) else Assignments.Sections(none, none, none, none)
}

/** Имя слоя — «Аня», «#работа», «Дом»: так подписывают возврат к прежнему списку; имени нет — просто «Назад». */
private fun nameOf(data: PinData, layer: String): String {
    val list = EntryList.decode(layer)
    return if (list != null) {
        list.title(data.listsById[list.id]?.name)
    } else {
        data.people.firstOrNull { it.id == layer.removePrefix(PERSON_LAYER) && !it.deleted }?.name?.trim() ?: tr("Назад")
    }
}

/**
 * Содержимое окна списков: возврат на уровень выше ([back] — «← Карточка» или «← Аня»; null — внизу стека тег, список
 * или поле матрицы, окно закрывает крестик) и разделы «Сегодня» — чьи это задачи, решает правило ([Assignments.sections],
 * [EntryList.sections]). Поле матрицы и день календаря ([list] такого вида, [rows] от [EntryList.rows]) — строки без
 * разделов, день при каждой. Открытые только: отмеченная уходит в выполненные, как на «Сегодня». Чужая задача, где у
 * человека часть пунктов, раскрыта сразу.
 */
@Composable
internal fun TaskListContent(
    data: PinData,
    sections: Assignments.Sections,
    today: Long,
    back: String?,
    onBack: () -> Unit,
    /** Что сказать, когда задач нет. */
    emptyText: String,
    /** Список без разделов «Сегодня» — поле матрицы или день; с тегом и списком разделы уже разложены ([sections]). */
    list: EntryList? = null,
    rows: List<EntryList.Row> = emptyList(),
) {
    // Поле матрицы и день — список без разделов «Сегодня»; тегу и списку разделы уже разложены ([sections]).
    val flat = list?.takeIf { it.kind != EntryList.Kind.TAG && it.kind != EntryList.Kind.LIST }
    val expandedIds = remember(sections) { sections.all.filter { it.items.isNotEmpty() }.map { it.entry.id }.toSet() }
    fun tasks(lines: List<Assignments.Line>) = lines.map { it.task }
    Column(Modifier.fillMaxSize()) {
        if (back != null) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text(back) }
            }
        }
        if (if (flat != null) rows.isEmpty() else sections.all.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    emptyText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            // «⏱ Фокус по задаче» в этих строках нет: он сменил бы вкладку под окном и закрыл карточку, а окно списка осталось бы с «← Карточка» в никуда.
            LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (flat != null) {
                    when (flat.kind) {
                        EntryList.Kind.QUADRANT -> {
                            val quadrant = Quadrant.entries.first { it.name == flat.id }
                            // План отмечать нельзя — только открыть, и дня у него может не быть; у каждой карточки звёздочка, как в самом поле.
                            section(null, rows.map { it.line.task }, data, today, showDay = true, focusMenu = false, hint = quadrant.hint.replaceFirstChar { it.uppercase() } + ".", canToggle = { it.type != EntryType.PLAN }, notes = { if (it.type == EntryType.PLAN) listOf(tr("💡 план")) else emptyList() }, importance = quadrant.important)
                        }
                        EntryList.Kind.DAY -> {
                            val projected = rows.filter { it.projected }.map { it.line.entry.id }.toSet()
                            section(tr("Задачи"), rows.filter { it.line.entry.id !in projected }.map { it.line.task }, data, today, focusMenu = false)
                            // Повтор ещё не начался: строка только показывает его в этот день; день — в заголовке окна.
                            section(tr("Будущие повторы"), rows.filter { it.line.entry.id in projected }.map { it.line.task }, data, today, focusMenu = false, canToggle = { false }, notes = { listOf(tr("будущий повтор")) })
                        }
                        else -> {}
                    }
                } else {
                    section(tr("Перенесённые"), tasks(sections.rolledOver), data, today, expandedIds = expandedIds, focusMenu = false)
                    section(tr("На сегодня"), tasks(sections.today), data, today, expandedIds = expandedIds, focusMenu = false)
                    // «Скоро» здесь за любую дальность — день при каждой задаче. Выключатель «Скоро» про неделю внизу «Сегодня»
                    // и на список не влияет: без будущих задач он не был бы всем, что открытых по этому списку.
                    section(tr("Скоро"), tasks(sections.upcoming), data, today, showDay = true, expandedIds = expandedIds, focusMenu = false)
                    // Без дня задачу из списка не закрывают (правилам нечего закрывать) — строка открывает её и переносит на день.
                    section(tr("Без даты"), tasks(sections.undated), data, today, expandedIds = expandedIds, hint = NO_DATE_HINT, focusMenu = false)
                }
                item(key = "tail") { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

/** Под заголовком «Без даты»: почему у этих строк кружок не нажимается. Геттер, а не const: язык меняется при работающем приложении. */
internal val NO_DATE_HINT: String
    get() = tr("День не поставлен — отметить нельзя. Откройте задачу и выберите день или правой кнопкой мыши: «На сегодня», «На завтра».")
