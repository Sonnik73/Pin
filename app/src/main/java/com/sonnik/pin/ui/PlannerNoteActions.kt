package com.sonnik.pin.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.NoteDraft
import com.sonnik.pin.engine.tr

internal enum class NoteCommand { PIN, MOVE, ARCHIVE, TRASH, RESTORE, DELETE }

/** Вторая кнопка мыши открывает то же меню, что и удержание. Обычный щелчок остаётся у карточки. */
internal fun Modifier.noteContextMenu(show: () -> Unit): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                show()
            }
        }
    }
}

@Composable
internal fun NoteMenu(note: NoteDraft, dismiss: () -> Unit, open: () -> Unit, action: (NoteCommand) -> Unit) {
    fun perform(command: NoteCommand) {
        dismiss()
        action(command)
    }
    DropdownMenu(expanded = true, onDismissRequest = dismiss) {
        DropdownMenuItem({ Text(tr("Открыть заметку")) }, { dismiss(); open() },
            leadingIcon = { Icon(PinIcons.Sheet, null) })
        if (note.trashed) {
            DropdownMenuItem({ Text(tr("Восстановить")) }, { perform(NoteCommand.RESTORE) },
                leadingIcon = { Icon(Icons.Default.Refresh, null) })
            DropdownMenuItem({ Text(tr("Удалить навсегда"), color = MaterialTheme.colorScheme.error) },
                { perform(NoteCommand.DELETE) }, leadingIcon = { Icon(Icons.Default.Delete, null) })
        } else {
            DropdownMenuItem({ Text(if (note.pinned) tr("Открепить") else tr("Закрепить")) },
                { perform(NoteCommand.PIN) }, leadingIcon = { Icon(Icons.Default.Star, null) })
            DropdownMenuItem({ Text(tr("Переместить в папку")) }, { perform(NoteCommand.MOVE) },
                leadingIcon = { Icon(PinIcons.Folder, null) })
            DropdownMenuItem({ Text(if (note.archived) tr("Из архива") else tr("В архив")) },
                { perform(NoteCommand.ARCHIVE) }, leadingIcon = { Icon(PinIcons.Archive, null) })
            HorizontalDivider()
            DropdownMenuItem({ Text(tr("В корзину"), color = MaterialTheme.colorScheme.error) },
                { perform(NoteCommand.TRASH) }, leadingIcon = { Icon(Icons.Default.Delete, null) })
        }
    }
}

@Composable
internal fun DeleteNoteDialog(title: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(tr("Удалить заметку навсегда?")) },
        text = { Text(tr("«{0}» исчезнет из корзины. Восстановить её в Pin будет нельзя.",
            if (title.length > 64) title.take(63) + "…" else title)) },
        dismissButton = { PinTextButton(dismiss) { Text(tr("Отмена")) } },
        confirmButton = {
            PinButton(confirm, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError)) { Text(tr("Удалить навсегда")) }
        })
}

/** Пустые папки храним отдельно от заметок. Заполненные по-прежнему приезжают с полем folder. */
internal fun noteFolders(notes: Collection<NoteDraft>, local: String): Map<String, NoteDraft> {
    val folders = sortedMapOf<String, NoteDraft>()
    fun add(n: NoteDraft) {
        var path = n.folder
        if (path.isBlank()) return
        folders[path] = n
        while ('/' in path) {
            path = path.substringBeforeLast('/')
            if (path.isNotBlank()) folders.putIfAbsent(path, NoteDraft(folder = path))
        }
    }
    for (name in local.lineSequence()) add(NoteDraft(folder = name))
    for (note in notes) if (!note.trashed) add(note)
    return folders
}

internal fun folderPath(input: String): String? {
    if (input.any { it.isISOControl() || it == '\u2028' || it == '\u2029' }) return null
    val parts = input.split('/').map(String::trim)
    if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
    return parts.joinToString("/")
}

internal fun NoteDraft.inFolder(folder: NoteDraft?) = copy(folder = folder?.folder.orEmpty(),
    icon = folder?.icon.orEmpty(), color = folder?.color ?: 0)

@Composable
internal fun NoteFolderDialog(
    initial: String, folders: Map<String, NoteDraft>, local: String, dismiss: () -> Unit, create: (String) -> Unit,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(initial.length)))
    }
    val input = field.text
    val path = folderPath(input)
    val error = when {
        input.isBlank() || input == initial -> null
        path == null -> tr("Проверьте название папки")
        folders.keys.any { it.equals(path, true) } -> tr("Такая папка уже есть")
        local.length + path.length + 1 > 8192 -> tr("Нет места для новых папок на этом устройстве")
        else -> null
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(tr("Новая папка")) },
        text = {
            OutlinedTextField(field, { field = it }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("Название папки")) }, isError = error != null,
                supportingText = { Text(error ?: tr("Для вложенной папки укажите путь, например Дом/Ремонт")) })
        },
        dismissButton = { PinTextButton(dismiss) { Text(tr("Отмена")) } },
        confirmButton = { PinButton({ path?.let(create) }, enabled = path != null && error == null) { Text(tr("Создать")) } })
}

@Composable
internal fun MoveNoteDialog(
    current: String, folders: Map<String, NoteDraft>, dismiss: () -> Unit, newFolder: () -> Unit, move: (NoteDraft?) -> Unit,
) {
    AlertDialog(onDismissRequest = dismiss, title = { Text(tr("Переместить в папку")) },
        text = {
            LazyColumn(Modifier.width(360.dp).heightIn(max = 360.dp)) {
                item {
                    DropdownMenuItem({ Text(tr("Без папки")) }, { move(null) },
                        trailingIcon = { if (current.isBlank()) Icon(Icons.Default.Check, null) })
                }
                items(folders.keys.toList(), key = { it }) { path ->
                    DropdownMenuItem({ Text(path) }, { move(folders.getValue(path)) },
                        leadingIcon = { Icon(PinIcons.Folder, null, tint = folderColor(folders.getValue(path).color)) },
                        trailingIcon = { if (current == path) Icon(Icons.Default.Check, null) })
                }
            }
        },
        dismissButton = { PinTextButton(dismiss) { Text(tr("Отмена")) } },
        confirmButton = { PinTextButton(newFolder) { Text(tr("Новая папка")) } })
}
