package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.Tags
import com.sonnik.pin.engine.tr

@Composable
internal fun QuickTagHints(text: String, loadTags: @Composable () -> List<String>, onText: (String) -> Unit) {
    // При обычном открытии экрана не читаем и не ранжируем теги всех записей.
    if (!Tags.hasQuickPrefix(text)) return
    val ranked = loadTags()
    val matches = remember(text, ranked) { Tags.quickSuggestions(ranked, text) }
    if (matches.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            matches.forEach { tag ->
                PinAssistChip(onClick = { onText(Tags.completeQuick(text, tag)) }, label = { Text("#$tag") })
            }
        }
    }
}

@Composable
internal fun SelectedTags(value: String, change: (String) -> Unit) {
    val selected = remember(value) { Tags.selected(value) }
    if (selected.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            selected.forEach { tag ->
                PinInputChip(selected = true, onClick = { change(Tags.toggle(value, tag)) },
                    label = { Text("#$tag") }, trailingIcon = { Text("×") })
            }
        }
    }
}

@Composable
internal fun TagChoices(initial: String, ranked: Collection<String>, desktop: Boolean = false, apply: (String) -> Unit) {
    var value by rememberSaveable { mutableStateOf(initial) }
    var query by rememberSaveable { mutableStateOf("") }
    val needle = query.trim().removePrefix("#").lowercase()
    val selected = remember(value) { Tags.selected(value).toSet() }
    val choices = remember(ranked, selected, needle) {
        (ranked + selected).distinct().filter { needle in it }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(needle) { listState.scrollToItem(0) }
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(query, { query = it }, singleLine = true,
            trailingIcon = { HelpButton(HelpTopic.LISTS, desktop) },
            label = { Text(tr("Найти или создать тег")) }, modifier = Modifier.fillMaxWidth())
        if (needle.isNotEmpty() && needle !in choices && Tags.parse(needle) == listOf(needle) && '#' !in needle) {
            PinTextButton(onClick = { value = Tags.toggle(value, needle); query = "" }) {
                Text(tr("Создать #{0}", needle))
            }
        }
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp).weight(1f, fill = false), state = listState) {
            items(choices, key = { it }) { tag ->
                Row(Modifier.fillMaxWidth().toggleable(tag in selected, role = Role.Checkbox,
                    onValueChange = { value = Tags.toggle(value, tag) }).heightIn(min = 46.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(tag in selected, onCheckedChange = null)
                    Text("#$tag", Modifier.padding(start = 12.dp))
                }
            }
        }
        PinButton(onClick = { apply(value) }, modifier = Modifier.align(Alignment.End)) {
            Text(tr("Готово") + " · " + selected.size)
        }
    }
}
