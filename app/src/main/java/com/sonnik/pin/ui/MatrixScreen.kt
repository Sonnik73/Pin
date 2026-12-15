package com.sonnik.pin.ui

import androidx.compose.ui.text.style.TextDecoration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.matrixItems
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Matrix
import com.sonnik.pin.engine.MatrixItem
import com.sonnik.pin.engine.Quadrant
import com.sonnik.pin.engine.RuText
import kotlinx.coroutines.delay
import com.sonnik.pin.engine.tr

/** Открытые задачи и планы — то, что раскладывается по матрице; правило общее с Windows ([matrixItems]) и со списком квадранта. */
fun PinUi.matrixItems(): List<MatrixItem> = matrixItems(entries.values, today)

/** Матрица Эйзенхауэра: срочно — сегодня, завтра и перенесённое; важно — высокий приоритет. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MatrixScreen(
    ui: PinUi,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImportant: (String, Boolean) -> Unit,
    onClose: () -> Unit,
    /** Хост плашек («Выполнено · Отменить» после отметки в строке) — общий с «Сегодня»; без него плашка ждала бы другого экрана. */
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
) {
    val plansOn = com.sonnik.pin.engine.Feature.PLANS.on()
    val board = remember(ui, plansOn) { Matrix.build(ui.matrixItems().filter { plansOn || it.type != EntryType.PLAN }, ui.today) }
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(tr("Матрица")) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                tr("Срочно — на сегодня, завтра и перенесённое. Важно — ★ (высокий приоритет). Звёздочка переносит задачу между полями, заголовок поля открывает его задачи списком."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            listOf(Quadrant.DO to Quadrant.SCHEDULE, Quadrant.QUICK to Quadrant.LATER).forEach { (left, right) ->
                Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuadrantCard(left, board.getValue(left), ui, onOpen, onToggle, onImportant, Modifier.weight(1f))
                    QuadrantCard(right, board.getValue(right), ui, onOpen, onToggle, onImportant, Modifier.weight(1f))
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun quadrantColors(q: Quadrant): Pair<Color, Color> {
    // Свои оттенки, а не роли палитры: в некоторых темах primary и error почти совпадают.
    val tint = when (q) {
        Quadrant.DO -> com.sonnik.pin.engine.ListColor.RED
        Quadrant.SCHEDULE -> com.sonnik.pin.engine.ListColor.BLUE
        Quadrant.QUICK -> com.sonnik.pin.engine.ListColor.AMBER
        Quadrant.LATER -> com.sonnik.pin.engine.ListColor.GRAY
    }.color()
    val surface = MaterialTheme.colorScheme.surface
    return tint.copy(alpha = 0.18f).compositeOver(surface) to MaterialTheme.colorScheme.onSurface
}

@Composable
private fun QuadrantCard(
    q: Quadrant,
    items: List<MatrixItem>,
    ui: PinUi,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImportant: (String, Boolean) -> Unit,
    modifier: Modifier,
) {
    val (bg, fg) = quadrantColors(q)
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(16.dp), modifier = modifier.fillMaxSize()) {
        Column(Modifier.padding(top = 10.dp)) {
            // Заголовок поля — вход в список его задач строками «Сегодня» ([ListStack]): счётчик в нём тот же, что и в списке,
            // их считает одно правило. Число — отдельно справа, чтобы при переносе заголовка не уезжало на свою строку.
            val openList = LocalEntryLists.current
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = tr("Открыть списком")) { openList(EntryList(EntryList.Kind.QUADRANT, q.name).code()) }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(q.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${items.count { !it.done }}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 6.dp))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp, top = 1.dp))
            }
            Text(q.hint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp))
            if (items.isEmpty()) {
                Text(
                    if (q == Quadrant.DO) tr("Пусто — хорошо.") else "—",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
            LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item ->
                    val entry = ui.entries[item.id] ?: return@items
                    // Отметка ставится сразу, а галочка на это мгновение закрашивается; пока запись не ответила (строка не
                    // сменилась), второе нажатие не отправляется: двойное иначе закрывало два повтора периодической задачи.
                    var completing by remember(item.id, item) { mutableStateOf(false) }
                    LaunchedEffect(completing) {
                        // Правило отказало, и данные не изменились: галочка снимается сама.
                        if (completing) {
                            delay(REJECT_RESET_MS)
                            completing = false
                        }
                    }
                    Row(Modifier.fillMaxWidth().clickable { onOpen(item.id) }, verticalAlignment = Alignment.CenterVertically) {
                        if (item.type == EntryType.PLAN) {
                            Text("💡", modifier = Modifier.padding(horizontal = 12.dp))
                        } else {
                            Checkbox(
                                checked = item.done || completing,
                                onCheckedChange = { checked ->
                                    when {
                                        completing -> Unit
                                        checked && !item.done -> {
                                            completing = true
                                            onToggle(item.id, true)
                                        }
                                        else -> onToggle(item.id, checked)
                                    }
                                },
                                modifier = Modifier.size(40.dp),
                            )
                        }
                        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textDecoration = if (item.done || completing) TextDecoration.LineThrough else null,
                            )
                            val meta = listOfNotNull(
                                item.day?.let { RuText.relativeDay(it, ui.today) },
                                item.timeMinutes?.let { RuText.time(it) },
                                entry.listId?.let { ui.listsById[it]?.name },
                            )
                            if (meta.isNotEmpty()) {
                                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        ImportanceStar(q.important, { onImportant(item.id, it) })
                    }
                }
            }
        }
    }
}

/** Звёздочка важности — переносит задачу между полями матрицы; стоит в строке поля и в строке его списка ([RowListScreen]). */
@Composable
internal fun ImportanceStar(important: Boolean, onToggle: (Boolean) -> Unit) {
    IconButton(onClick = { onToggle(!important) }, modifier = Modifier.size(36.dp)) {
        Text(
            if (important) "★" else "☆",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { contentDescription = if (important) tr("Сделать не важной") else tr("Сделать важной") },
        )
    }
}
