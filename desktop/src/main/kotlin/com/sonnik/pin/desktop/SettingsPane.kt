package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.sonnik.pin.ui.SettingSwitch
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinFilterChip
import com.sonnik.pin.ui.PinOutlinedButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.AppearanceEntry
import com.sonnik.pin.ui.LanguageChoices
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.Holidays
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.ListColor
import com.sonnik.pin.engine.RepeatRule
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import java.io.File
import javax.swing.JFileChooser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---------- Настройки ----------

@Composable
internal fun SettingsPane(
    path: String?,
    onChoose: () -> Unit,
    onCreate: () -> Unit = {},
    modified: Long? = null,
    data: PinData? = null,
    store: PinStore? = null,
    today: Long = 0,
    offlineSince: Long? = null,
) {
    var listEditing by remember { mutableStateOf<String?>(null) }
    var holidays by remember { mutableStateOf(false) }
    var changelog by remember { mutableStateOf(false) }
    val settingsScroll = rememberScrollState()
    var appearance by remember { mutableStateOf(false) }
    if (appearance) {
        AppearancePane { appearance = false }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(settingsScroll), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            PaneHeader(tr("Настройки"), tr("Pin {0} для Windows", APP_VERSION), null) {}
            // Блоки собраны по разделам с заголовками ([SettingsSection]); подпись блока, повторявшую заголовок раздела, убрали.
            SettingsSection(tr("Файл")) {
                FileCard(path, modified, offlineSince, onChoose, onCreate)
                PasswordFields(store)
                ImportExportFields(data, store)
            }
            SettingsSection(tr("Интерфейс")) {
                AppearanceEntry(Appearance.mode) { appearance = true }
                LanguageChoices(Appearance.language, Appearance::setLanguage)
            }
            if (data != null) {
                SettingsSection(tr("Списки и праздники")) {
                    ListsFields(
                        data,
                        onEditList = { listEditing = it },
                        onHolidays = { holidays = true },
                        onChangelog = { changelog = true },
                    )
                }
            }
            SettingsSection(tr("День")) { DayBoundaryFields() }
            // Автозапуск — в этой карточке с напоминаниями (так и было): он нужен ради утренней сводки.
            SettingsSection(tr("Напоминания")) { ReminderSettings() }
            SettingsSection(tr("Обновление")) { UpdateSettings(store) }
            SettingsSection(tr("Функции")) { FeatureFields() }
            SettingsSection(tr("Обратная связь и поддержка")) {
                com.sonnik.pin.ui.FeedbackSection(
                    com.sonnik.pin.engine.FeedbackInfo(
                        "$APP_VERSION ($APP_VERSION_CODE)", "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
                        Appearance.palette.title, Appearance.palette.usesDarkColors(isDark()), Appearance.style, Appearance.uiScale,
                    ),
                ) { openLink(it) == null }
            }
        }
    }

    if (store != null && data != null) {
        listEditing?.let { lid ->
            EditDialog(if (lid.isEmpty()) tr("Новый список") else tr("Список"), 420, topic = HelpTopic.LISTS, onClose = { listEditing = null }) {
                ListContent(
                    data, lid.ifEmpty { null },
                    // Записи уже нет (список удалили на другом устройстве) — окно не закрывают: набранное ещё можно забрать.
                    onSave = { name, color ->
                        if (store.commitEditOrNotice(lid.ifEmpty { null }) { Edits.saveList(it, lid.ifEmpty { null }, name, color, System.currentTimeMillis()).first }) listEditing = null
                    },
                    onDelete = { store.commit { Edits.deleteList(it, lid, System.currentTimeMillis()) }; listEditing = null },
                    onClose = { listEditing = null },
                )
            }
        }
        if (holidays) {
            EditDialog(tr("Праздники"), 760, topic = HelpTopic.HOLIDAYS, onClose = { holidays = false }) { HolidaysContent(data, today, store) }
        }
    }
    if (changelog) {
        EditDialog(tr("Что нового"), 760, topic = HelpTopic.HISTORY, onClose = { changelog = false }) { ChangelogContent() }
    }
}

@Composable
internal fun SwitchLine(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingSwitch(title, subtitle, checked, onChange, Modifier.padding(vertical = 4.dp), enabled = enabled)
}

/** Пауза после знака в пути, прежде чем проверять папку ([FolderCheck]). */
internal const val FOLDER_CHECK_DELAY_MS = 400L

/** Состояние проверки пути общей папки: [Checking] — ещё проверяется (в фоне), [Problem] — что не так, [Ok] — папка на месте. */
internal sealed interface FolderCheck {
    data object Checking : FolderCheck
    data object Ok : FolderCheck
    data class Problem(val text: String) : FolderCheck
}

/**
 * Путь, как его пишут в поле: без пробелов и кавычек по краям («Копировать как путь» в проводнике даёт путь в кавычках).
 * Голая буква диска («X:», так проводник копирует адрес диска) — это корень диска: без косой черты File считает её
 * текущей папкой этого диска, и сохранялась бы то «X:/», то папка, из которой запустили программу.
 */
internal fun cleanFolderPath(raw: String): String {
    val path = raw.trim().trim('"', '“', '”').trim()
    // Буква диска — латинская: у Windows других не бывает.
    val drive = path.length == 2 && path[1] == ':' && (path[0] in 'A'..'Z' || path[0] in 'a'..'z')
    return if (drive) "$path\\" else path
}

/** Что не так с путём общей папки ([exists] — есть ли такая папка; для сети это обращение к сети, зовут не из главного потока). */
internal fun folderPathProblem(raw: String, exists: (String) -> Boolean): String? {
    val path = cleanFolderPath(raw)
    return when {
        path.isBlank() -> tr("Укажите папку")
        !exists(path) -> tr("Такой папки нет — проверьте путь, имя компьютера и доступ к папке")
        else -> null
    }
}

/** Общая папка обновлений: путь вписывают (сетевой — как «\\Компьютер\Папка») или выбирают папку на диске. */
@Composable
internal fun SharedFolderContent(current: File?, suggested: File?, onClose: () -> Unit, onSave: (String) -> Unit) {
    // Сетевую папку Pin.zip подставляем: чаще всего общая папка для обновлений — та же. Локальную не подставляем.
    var path by remember { mutableStateOf(current?.path ?: suggested?.takeIf { UpdatePrefs.isNetwork(it.path) }?.path ?: "") }
    // Папку проверяют в фоне и с паузой после знака: для сетевого пути это обращение к сети, а выполнялось оно в композиции —
    // на каждое нажатие клавиши, и окно замирало, пока Windows разыскивает хост «\\Д», «\\До» и так далее.
    var check by remember { mutableStateOf<FolderCheck>(FolderCheck.Checking) }
    LaunchedEffect(path) {
        val typed = path
        if (cleanFolderPath(typed).isBlank()) {
            check = FolderCheck.Problem(tr("Укажите папку"))
        } else {
            check = FolderCheck.Checking
            delay(FOLDER_CHECK_DELAY_MS)
            check = withContext(Dispatchers.IO) { folderPathProblem(typed) { File(it).isDirectory } }
                ?.let { FolderCheck.Problem(it) } ?: FolderCheck.Ok
        }
    }
    val problem = (check as? FolderCheck.Problem)?.text
    DialogBody(
        buttons = {
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            // Готово — только для папки, которая на месте; сохраняют абсолютный путь (относительный жил бы от текущей папки программы).
            PinButton(enabled = check == FolderCheck.Ok, onClick = { onSave(File(cleanFolderPath(path)).absolutePath) }) { Text(tr("Готово")) }
        },
    ) {
        Hint(
            tr("Папка, которую видят все компьютеры с Pin. Кто скачает обновление первым, положит туда установщик, остальные возьмут его из сети, а не из интернета. Сетевую папку проще вписать руками: «\\\\Компьютер\\Папка»."),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                path,
                { path = it },
                label = { Text(tr("Путь к папке")) },
                textStyle = fieldTextStyle,
                singleLine = true,
                isError = problem != null,
                modifier = Modifier.weight(1f),
            )
            PinOutlinedButton(onClick = { chooseFolder(path)?.let { path = it.path } }) { Text(tr("Выбрать…")) }
        }
        Text(
            problem ?: if (check == FolderCheck.Checking) tr("Проверяю папку…") else "",
            style = MaterialTheme.typography.bodySmall,
            color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Выбрать папку — окно Swing: AWT-овский FileDialog, которым выбирают Pin.zip, умеет выбирать только файлы. */
private fun chooseFolder(current: String): File? {
    val chooser = JFileChooser(current.takeIf { it.isNotBlank() }?.let(::File)).apply {
        dialogTitle = tr("Общая папка обновлений")
        fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    // Владелец — окно нашего диалога настроек: тогда окно выбора не спрячется за ним.
    return if (chooser.showOpenDialog(java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** Функции, которые есть в программе для Windows (свайпы, голос и сетевой Диск — только на телефоне). */
internal val DESKTOP_FEATURES = listOf(
    Feature.TODAY, Feature.CALENDAR, Feature.SEARCH, Feature.ARCHIVE,
    Feature.TAGS, Feature.HOLIDAYS,
    Feature.COMMENTS, Feature.ATTACHMENTS, Feature.PRINT,
    Feature.QUICK_ADD, Feature.REVIEW, Feature.UPCOMING, Feature.HABITS, Feature.LISTS,
    Feature.MATRIX, Feature.FOCUS, Feature.PEOPLE, Feature.PLANS, Feature.MOMENTS, Feature.NOTES, Feature.STATS,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListContent(data: PinData, id: String?, onSave: (String, ListColor) -> Unit, onDelete: () -> Unit, onClose: () -> Unit) {
    val list = id?.let { lid -> data.lists.firstOrNull { it.id == lid } }
    var name by remember(id) { mutableStateOf(list?.name ?: "") }
    var color by remember(id) { mutableStateOf(list?.let { ListColor.parse(it.color) } ?: ListColor.next(data.lists.filter { !it.deleted }.map { it.color })) }
    // «Сохранить» недоступен, пока ничего не менялось; удаление списка — в два шага.
    val unchanged = list != null && list.name == name.trim() && list.color == color.name
    // «Выход» спрашивает о набранном: окно списка отмечает себя, пока «Сохранить» есть чем нажать.
    val draft = remember(id) { Any() }
    DisposableEffect(draft) { onDispose { Drafts.forget(draft) } }
    SideEffect { if (name.isNotBlank() && !unchanged) Drafts.set(draft) else Drafts.forget(draft) }
    val askDelete = rememberAsk(id) { onDelete() }
    DialogBody(
        buttons = {
            if (list != null) TwoStepButton(askDelete, tr("Удалить"), tr("Удалить список?"))
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose) { Text(tr("Отмена")) }
            PinButton(enabled = name.isNotBlank() && !unchanged, onClick = { onSave(name, color) }) { Text(tr("Сохранить")) }
        },
    ) {
        OutlinedTextField(name, { name = it }, label = { Text(tr("Название")) }, textStyle = fieldTextStyle, singleLine = true, modifier = Modifier.fillMaxWidth())
        FieldLabel(tr("Цвет"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            ListColor.entries.forEach { c ->
                PinFilterChip(
                    selected = color == c,
                    onClick = { color = c },
                    label = { Text(c.title) },
                    leadingIcon = { Box(Modifier.size(10.dp).clip(CircleShape).background(listColor(c.name))) },
                )
            }
        }
        if (list != null) Hint(tr("Удаление списка не трогает задачи — они просто останутся без списка."))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HolidaysContent(data: PinData, today: Long, store: PinStore?) {
    val all = data.entries.filter { it.entryType == EntryType.HOLIDAY && !it.deleted }
        .sortedWith(compareBy({ (it.rule as? RepeatRule.Yearly)?.month }, { (it.rule as? RepeatRule.Yearly)?.day }))
    val missing = Holidays.RU.count { h -> data.byId[h.entryId] == null }
    var title by remember { mutableStateOf("") }
    var date by remember { mutableStateOf("") }
    val parsed = if (date.isBlank()) null else parseBirthday(date)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Hint(tr("Праздники видны в календаре и на «Сегодня». Выключенный праздник прячется и на телефоне."))
                if (missing > 0) {
                    PinOutlinedButton(onClick = { store?.commit { Edits.seedHolidays(it, today, System.currentTimeMillis()) } }) {
                        Text(tr("Добавить праздники России ({0})", missing))
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val stacked = maxWidth < 460.dp * LocalDensity.current.fontScale
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(title, { title = it }, label = { Text(tr("Свой праздник")) }, textStyle = fieldTextStyle, singleLine = true, modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f))
                        OutlinedTextField(date, { date = it }, label = { Text(tr("Дата")) }, placeholder = { Text("14.06") }, textStyle = fieldTextStyle, singleLine = true, isError = date.isNotBlank() && parsed == null, modifier = Modifier.width(140.dp))
                        PinButton(
                            modifier = Modifier.align(Alignment.CenterVertically),
                            enabled = title.isNotBlank() && parsed != null,
                            onClick = {
                                val p = parsed ?: return@PinButton
                                store?.commit { Edits.saveHoliday(it, null, title, p.month, p.day, today, System.currentTimeMillis()) }
                                title = ""
                                date = ""
                            },
                        ) { Text(tr("Добавить")) }
                    }
                }
            }
        }
        items(all, key = { it.id }) { h ->
            val builtIn = Holidays.byEntryId(h.id)
            val rule = h.rule as? RepeatRule.Yearly
            // Свой праздник удаляют в два шага: отмены нет.
            val askDelete = rememberAsk(h.id) { store?.commit { Edits.delete(it, h.id, System.currentTimeMillis()) } }
            PaneLine(if (builtIn == null) 480.dp else 200.dp, Modifier.padding(vertical = 4.dp), text = {
                Column {
                    Text(h.title)
                    Text(
                        (rule?.let { RuText.dayMonth(it.day, it.month) } ?: "") + " · " + (builtIn?.let { it.kind.emoji + " " + it.kind.title } ?: tr("свой")),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (builtIn == null) {
                        PinTextButton(onClick = askDelete::ask, enabled = !askDelete.open) { Text(if (askDelete.open) tr("Удалить праздник?") else tr("Удалить")) }
                        if (askDelete.open) {
                            PinTextButton(onClick = askDelete::yes) { Text(tr("Да"), color = MaterialTheme.colorScheme.error) }
                            PinTextButton(onClick = askDelete::no) { Text(tr("Нет")) }
                        }
                    }
                    Switch(checked = !h.disabled, modifier = Modifier.semantics { contentDescription = h.title }, onCheckedChange = { on -> store?.commit { Edits.setDisabled(it, h.id, !on, System.currentTimeMillis()) } })
                }
            }
        }
    }
}

/** Журнал изменений — тот же файл, что в «Истории версий» на телефоне. */
@Composable
internal fun ChangelogContent() {
    val entries = remember {
        val text = Thread.currentThread().contextClassLoader.getResourceAsStream(if (Strings.lang == Lang.EN) "changelog_en.md" else "changelog_ru.md")?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        com.sonnik.pin.engine.Changelog.parse(text)
    }
    LazyColumn(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (entries.isEmpty()) item { Hint(tr("Журнал изменений не найден.")) }
        items(entries, key = { it.version }) { e ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Pin ${e.version}", style = MaterialTheme.typography.titleMedium)
                e.items.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}
