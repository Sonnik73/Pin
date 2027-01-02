package com.sonnik.pin.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.SearchItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** При наборе оставляем последний результат на экране. При смене данных или фильтров старые
 * строки уже не подходят. В этом случае до первого ответа не показываем ложный нулевой счётчик. */
@Composable
internal fun rememberSearchResults(ordered: List<SearchItem>, query: String): List<SearchItem>? {
    var rows by remember(ordered) { mutableStateOf<List<SearchItem>?>(if (query.isBlank()) ordered else null) }
    LaunchedEffect(ordered, query) {
        if (query.isBlank()) {
            rows = ordered
        } else {
            // Объединяем только частые нажатия на больших списках. При смене фильтра считаем сразу.
            if (rows != null && ordered.size >= 1_000) delay(80)
            // Отмена эффекта при новом вводе не даст позднему ответу заменить свежий.
            rows = withContext(Dispatchers.Default) { Search.within(ordered, query) }
        }
    }
    return if (query.isBlank()) ordered else rows
}
