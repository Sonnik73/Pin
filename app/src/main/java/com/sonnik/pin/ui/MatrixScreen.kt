package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.ui.text.style.TextDecoration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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

/** Сколько строк поля показывают на самой матрице; остальные — за ссылкой «Ещё N →» в списке поля. */
private const val QUADRANT_ROWS = 4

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
                actions = { HelpButton(HelpTopic.MATRIX) },
                title = { Text(tr("Матрица")) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // Поля — секциями во всю ширину, друг под другом, по порядку важности, каждое высотой по своему содержимому.
            // Сетка 2×2 делила экран пополам: в половине ширины названия рвались и обрезались, а пустое «Сделать сейчас»
            // занимало четверть экрана.
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "intro") {
                    Text(
                        tr("Срочно — на сегодня, завтра и перенесённое. Важно — ★ (высокий приоритет)."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
                listOf(Quadrant.DO, Quadrant.SCHEDULE, Quadrant.QUICK, Quadrant.LATER).forEach { q ->
                    item(key = q.name) { QuadrantCard(q, board.getValue(q), ui, onOpen, onToggle, onImportant) }
                }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Оттенок поля. Свои, а не роли палитры: в некоторых темах primary и error почти совпадают. */
@Composable
private fun quadrantTint(q: Quadrant): Color =
    when (q) {
        Quadrant.DO -> com.sonnik.pin.engine.ListColor.RED
        Quadrant.SCHEDULE -> com.sonnik.pin.engine.ListColor.BLUE
        Quadrant.QUICK -> com.sonnik.pin.engine.ListColor.AMBER
        Quadrant.LATER -> com.sonnik.pin.engine.ListColor.GRAY
    }.color()

/**
 * Поле матрицы: заголовок со счётом — вход в список его задач строками «Сегодня» ([ListStack]); счётчик в нём тот же, что и в
 * списке, их считает одно правило. Под ним — строки, не больше [QUADRANT_ROWS]; остальные — ссылкой под ними.
 */
@Composable
private fun QuadrantCard(
    q: Quadrant,
    items: List<MatrixItem>,
    ui: PinUi,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImportant: (String, Boolean) -> Unit,
) {
    val tint = quadrantTint(q)
    val surface = MaterialTheme.colorScheme.surface
    val openList = LocalEntryLists.current
    /** Заголовок поля и ссылка «Ещё» открывают один и тот же список. */
    fun open() = openList(EntryList(EntryList.Kind.QUADRANT, q.name).code())
    Surface(color = tint.copy(alpha = 0.18f).compositeOver(surface), contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().softCard(16.dp)) {
        Column(Modifier.padding(top = 10.dp, bottom = 4.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClickLabel = tr("Открыть списком")) { open() }.padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(q.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${items.count { !it.done }}", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 2.dp))
            }
            Text(q.hint, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 12.dp))
            if (items.isEmpty()) {
                Text(
                    if (q == Quadrant.DO) tr("Пусто — хорошо.") else "—",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 2.dp, bottom = 6.dp),
                )
            }
            items.take(QUADRANT_ROWS).forEach { item ->
                key(item.id) { QuadrantRow(item, ui, q.important, tint, onOpen, onToggle, onImportant) }
            }
            val rest = items.size - QUADRANT_ROWS
            if (rest > 0) {
                Text(
                    tr("Ещё {0} →", rest),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable(onClickLabel = tr("Открыть списком")) { open() }.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

/**
 * Строка поля: круглая галочка — как на «Сегодня», кольцо — цветом поля; у плана вместо галочки 💡 (план не отмечают);
 * в конце — звёздочка важности. Отметка ставится сразу, а галочка на это мгновение закрашивается; пока запись не ответила
 * (строка не сменилась), второе нажатие не отправляется: двойное иначе закрывало два повтора периодической задачи.
 */
@Composable
private fun QuadrantRow(
    item: MatrixItem,
    ui: PinUi,
    important: Boolean,
    ring: Color,
    onOpen: (String) -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onImportant: (String, Boolean) -> Unit,
) {
    val entry = ui.entries[item.id] ?: return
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
            // Место галочки пустое: название стоит там же, где у остальных строк.
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Text("💡") }
        } else {
            RoundCheck(item.done || completing, { checked ->
                when {
                    completing -> Unit
                    checked && !item.done -> {
                        completing = true
                        onToggle(item.id, true)
                    }
                    else -> onToggle(item.id, checked)
                }
            }, ring, entry.title)
        }
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            Text(
                entry.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (item.done || completing) null else FontWeight.Medium,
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
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        ImportanceStar(important, { onImportant(item.id, it) })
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
