package com.sonnik.pin.ui

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr

/** Номер строки в заметке, внутри таблицы — ещё и столбец. Название идёт первым. */
internal data class FindPart(val line: Int, val column: Int = 0)
internal data class FindHit(val part: FindPart, val start: Int, val end: Int)

internal class NoteFind(initial: String = "") {
    val focus = FocusRequester()
    val parts = mutableStateMapOf<FindPart, String>()
    var query by mutableStateOf(initial)
        private set
    private var selected by mutableIntStateOf(0)

    // Сортируем строки и ячейки при изменении текста, а не при каждом нажатии клавиши.
    // Замена ё/е сохраняет смещения в видимом тексте.
    private val ordered by derivedStateOf {
        parts.map { (part, text) -> part to text.replace('ё', 'е', ignoreCase = true) }
            .sortedWith(compareBy({ it.first.line }, { it.first.column }))
    }

    val hits by derivedStateOf {
        val term = query.trim().replace('ё', 'е', ignoreCase = true)
        if (term.isEmpty()) return@derivedStateOf emptyList<FindHit>()
        buildList {
            for ((part, text) in ordered) {
                var start = text.indexOf(term, ignoreCase = true)
                while (start >= 0) {
                    val end = start + term.length
                    add(FindHit(part, start, end))
                    start = text.indexOf(term, end, ignoreCase = true)
                }
            }
        }
    }
    val byPart by derivedStateOf { hits.groupBy { it.part } }
    val index get() = selected.coerceAtMost(hits.lastIndex)
    val current get() = hits.getOrNull(index)

    fun change(value: String) {
        query = value
        selected = 0
    }

    fun step(forward: Boolean) {
        val n = hits.size
        if (n > 0) selected = (index + if (forward) 1 else n - 1) % n
    }
}

@Composable
internal fun NoteFindBar(find: NoteFind, close: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val hint = tr("Найти в заметке")
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 6.dp)) {
        // Поле появляется при подкомпозиции. Запрашиваем фокус в ней же, в том числе после Ctrl+F в Windows.
        LaunchedEffect(find) { find.focus.requestFocus() }
        // Три кнопки занимают 144 dp. Длинный счётчик переносим под запрос, сохраняя фокус поля.
        val stacked = maxWidth < 144.dp + 210.dp * LocalDensity.current.fontScale
        val found = find.hits.isNotEmpty()
        val counter: @Composable () -> Unit = {
            if (find.query.isNotBlank()) Text("${find.index + 1}/${find.hits.size}", Modifier.padding(horizontal = 6.dp)
                .semantics { if (!found) contentDescription = tr("Ничего не найдено") },
                style = MaterialTheme.typography.labelMedium, color = if (found) colors.onSurface else colors.error)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicTextField(find.query, find::change, Modifier.fillMaxWidth().focusRequester(find.focus)
                    .semantics { contentDescription = hint }
                    .onPreviewKeyEvent {
                        if (it.key != Key.Enter && it.key != Key.NumPadEnter) false else {
                            if (it.type == KeyEventType.KeyDown) find.step(!it.isShiftPressed)
                            true
                        }
                    },
                    singleLine = true, textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { find.step(true) }),
                    decorationBox = { input ->
                        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .background(colors.surfaceContainerHigh, MaterialTheme.shapes.medium).padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart) {
                            if (find.query.isEmpty()) Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                            input()
                        }
                    })
                if (stacked) counter()
            }
            if (!stacked) counter()
            IconButton({ find.step(false) }, Modifier.focusProperties { canFocus = false }, enabled = found) {
                Icon(Icons.Default.KeyboardArrowUp, tr("Предыдущее совпадение"))
            }
            IconButton({ find.step(true) }, Modifier.focusProperties { canFocus = false }, enabled = found) {
                Icon(Icons.Default.KeyboardArrowDown, tr("Следующее совпадение"))
            }
            NoteAction(Icons.Default.Close, tr("Закрыть поиск"), close)
        }
    }
}

/** Берём готовый текст после форматирования. Адреса, служебные метки и чужие вставки не попадают в поиск. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun NoteFindText(
    text: AnnotatedString, find: NoteFind?, line: Int, modifier: Modifier = Modifier, column: Int = 0,
    style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, fontWeight: FontWeight? = null,
    fontFamily: FontFamily? = null, textDecoration: TextDecoration? = null,
) {
    if (find == null) {
        Text(text, modifier, style = style, color = color, fontWeight = fontWeight, fontFamily = fontFamily, textDecoration = textDecoration)
        return
    }
    val part = FindPart(line, column)
    DisposableEffect(find, part, text.text) {
        find.parts[part] = text.text
        onDispose { find.parts.remove(part) }
    }
    val matches = find.byPart[part].orEmpty()
    val active = find.current?.takeIf { it.part == part }
    val colors = MaterialTheme.colorScheme
    val marked = if (matches.isEmpty()) text else buildAnnotatedString {
        append(text)
        for (hit in matches) if (hit.end <= length) {
            val current = hit == active
            addStyle(SpanStyle(background = colors.primary.copy(alpha = if (current) .42f else .16f),
                textDecoration = if (current) TextDecoration.Underline else null), hit.start, hit.end)
        }
    }
    val bring = remember { BringIntoViewRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(marked, modifier.bringIntoViewRequester(bring), style = style, color = color, fontWeight = fontWeight,
        fontFamily = fontFamily, textDecoration = textDecoration, onTextLayout = { layout = it })
    if (active != null) LaunchedEffect(active, layout) {
        val result = layout ?: return@LaunchedEffect
        if (active.start < result.layoutInput.text.length) bring.bringIntoView(result.getBoundingBox(active.start))
    }
}
