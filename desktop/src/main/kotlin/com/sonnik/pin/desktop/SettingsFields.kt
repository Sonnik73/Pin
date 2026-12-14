package com.sonnik.pin.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.tr
import com.sonnik.pin.ui.ThemeMode
import com.sonnik.pin.ui.ThemePalette
import com.sonnik.pin.ui.staticColorScheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Части панели настроек ([SettingsPane]) — по одной на графу. Какое окно открыто (список, праздники, журнал изменений)
 * решает панель; настройки этого компьютера части читают и меняют сами, как и раньше.
 */

/** «Файл»: где лежит Pin.zip, когда изменён и есть ли с ним связь; открыть другой или завести новый. */
@Composable
internal fun FileCard(path: String?, modified: Long?, offlineSince: Long?, onChoose: () -> Unit, onCreate: () -> Unit) {
    FieldLabel("Файл")
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(path ?: "Не выбран", style = MaterialTheme.typography.bodyLarge)
                modified?.takeIf { it > 0 }?.let {
                    Hint("Изменён " + java.time.format.DateTimeFormatter.ofPattern("d.MM.yyyy HH:mm").format(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())))
                }
                Hint("Pin.zip — лучше в папке Google Диска, тогда тот же файл подключается на телефоне. Программа перечитывает его сама.")
                Hint("Копия всех данных хранится и на этом компьютере (" + LocalCopy.defaultDir().path + "): если общий файл недоступен, задачи видны и правятся, а правки уедут в файл, когда он вернётся.")
                offlineSince?.let {
                    Text(
                        "Нет связи с файлом с " + java.time.format.DateTimeFormatter.ofPattern("HH:mm").format(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault())) +
                            " — работаю с копией на этом компьютере.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onChoose) { Text("Открыть…") }
                TextButton(onClick = onCreate) { Text("Новый файл…") }
            }
        }
    }
}

/** «Язык» — на каком языке пишет интерфейс на этом компьютере; сохраняется и применяется сразу. */
@Composable
internal fun LanguageFields() {
    FieldLabel(tr("Язык"))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Lang.entries.forEach { lang ->
            FilterChip(selected = Appearance.language == lang, onClick = { Appearance.setLanguage(lang) }, label = { Text(tr(lang.title)) })
        }
    }
}

/** «Тема» и «Палитра» — оформление этого компьютера. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ThemeFields() {
    FieldLabel("Тема")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ThemeMode.entries.forEach { m ->
            FilterChip(selected = Appearance.mode == m, onClick = { Appearance.update(mode = m) }, label = { Text(m.title) })
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Чёрный фон в тёмной теме", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = Appearance.pureBlack, onCheckedChange = { Appearance.update(pureBlack = it) })
    }
    FieldLabel("Палитра")
    val dark = isDark()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        (ThemePalette.entries - ThemePalette.DYNAMIC).forEach { p ->
            val scheme = staticColorScheme(p, dark)
            val selected = Appearance.palette == p
            Column(
                Modifier.width(120.dp).clip(RoundedCornerShape(14.dp))
                    .background(scheme.background)
                    .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                    .clickable { Appearance.update(palette = p) }
                    .padding(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(scheme.primary, scheme.tertiary, scheme.surfaceContainerHigh).forEach { c ->
                        Box(Modifier.size(18.dp).clip(CircleShape).background(c))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(p.title, color = scheme.onBackground, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    Hint("Оформление хранится на этом компьютере и в телефон не передаётся.")
}

/** «Списки» (строка — правка, «+ Список» — новый), «Праздники…» и «Что нового…»: только при открытом файле. */
@Composable
internal fun ListsFields(
    data: PinData,
    onEditList: (String) -> Unit,
    onHolidays: () -> Unit,
    onChangelog: () -> Unit,
) {
    FieldLabel("Списки")
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val lists = data.lists.filter { !it.deleted }.sortedBy { it.sortOrder }
            if (lists.isEmpty()) Hint("Списков пока нет. Их можно создать здесь или строкой «@дом» в быстром добавлении.")
            lists.forEach { l ->
                val count = data.entries.count { !it.deleted && it.listId == l.id && it.entryStatus == com.sonnik.pin.engine.TaskStatus.OPEN }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onEditList(l.id) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(listColor(l.color)))
                    Spacer(Modifier.width(12.dp))
                    Text(l.name, modifier = Modifier.weight(1f))
                    Text("открытых: $count", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            TextButton(onClick = { onEditList("") }) { Text("+ Список") }
        }
    }
    FieldLabel("Праздники и журнал изменений")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onHolidays) { Text("Праздники…") }
        OutlinedButton(onClick = onChangelog) { Text("Что нового…") }
    }
}

/** «Новый день начинается в»: до этого времени ещё «вчера». */
@Composable
internal fun DayBoundaryFields() {
    FieldLabel("Новый день начинается в")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0, 1, 2, 3, 4, 5, 6).forEach { h ->
            FilterChip(
                selected = DesktopPrefs.boundaryMinutes == h * 60,
                onClick = { DesktopPrefs.setBoundary(h * 60) },
                label = { Text("%d:00".format(h)) },
            )
        }
    }
    Hint("Поставьте так же, как на телефоне (Настройки → «Граница дня»): до этого времени ещё «вчера», ночью ничего не переносится.")
}

/** «Напоминания и запуск»: напоминания Windows, утренняя сводка, крестик в трей, запуск при входе в Windows. */
@Composable
internal fun ReminderSettings() {
    FieldLabel("Напоминания и запуск")
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SwitchLine("Напоминания Windows", "Время задач, привычки, утренняя сводка с днями рождения — пока Pin запущен (можно в трее)", DesktopReminders.enabled) {
                DesktopReminders.switch(it)
            }
            SwitchLine(
                "Напоминания требуют действия",
                "Окно в углу экрана поверх всех программ не исчезает само: «Готово», «Через 10 мин» или «Закрыть». Выключено — обычные уведомления Windows, которые пропадают сами",
                DesktopReminders.sticky,
            ) { DesktopReminders.switchSticky(it) }
            var morning by remember { mutableStateOf(RuText.time(DesktopReminders.morningMinutes)) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Утренняя сводка в", style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(
                    morning,
                    { v -> morning = v; DateText.parseTime(v)?.let(DesktopReminders::setMorning) },
                    textStyle = fieldTextStyle,
                    singleLine = true,
                    isError = DateText.parseTime(morning) == null,
                    modifier = Modifier.width(110.dp),
                )
            }
            SwitchLine("Закрывать в трей", "Крестик прячет окно, Pin остаётся в области уведомлений; выйти — правой кнопкой по значку", TrayMode.onClose) {
                TrayMode.set(it)
            }
            AutostartLine()
        }
    }
}

/** Состояние автозапуска: [installed] — есть установленный Pin.exe (настройка имеет смысл), [autostart] — что в реестре, включая «Автозагрузку» Диспетчера задач. */
private data class AutostartState(val installed: Boolean, val autostart: Autostart.State)

/**
 * «Запускать при входе в Windows». Реестр читают и меняют команды `reg` — процесс с ожиданием выхода: всё это в фоновой
 * корутине ([Dispatchers.IO]). Раньше первое чтение шло в композиции (при первом открытии настроек окно ждало `reg query`),
 * а переключатель запускал два процесса в главном потоке и при отказе системы молча откатывался — теперь об отказе сказано.
 * Программу, выключенную в Диспетчере задач, показывают выключенной и говорят, что делать: строка в реестре стоит,
 * а Windows её не запускает.
 */
@Composable
private fun AutostartLine() {
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AutostartState?>(null) }
    var switching by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    suspend fun read(): AutostartState = withContext(Dispatchers.IO) { AutostartState(Autostart.exe != null, Autostart.refresh()) }
    LaunchedEffect(Unit) { state = read() }
    val shown = state
    SwitchLine(
        "Запускать при входе в Windows",
        when {
            shown == null -> "Читаю настройку…"
            !shown.installed -> "Доступно в установленной программе"
            shown.autostart == Autostart.State.OFF_IN_TASK_MANAGER ->
                tr("Выключено в Диспетчере задач → Автозагрузка. Включите переключатель — Pin пропишет запуск заново и снимет пометку. Или включите Pin в самом Диспетчере задач (Ctrl+Shift+Esc → Автозагрузка).")
            else -> "Сразу в трей, без окна — чтобы напоминания приходили с утра"
        },
        shown?.autostart == Autostart.State.ON,
        enabled = shown?.installed == true && !switching,
    ) { on ->
        switching = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { Autostart.set(on) }
            state = read()
            switching = false
            problem = if (ok) null else "Windows не разрешила ${if (on) "включить" else "убрать"} запуск при входе — реестр не изменился."
        }
    }
    problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
}

/** «Обновления»: проверка, самостоятельная установка и общая папка сети; [store] — открытый файл, рядом с ним предлагают папку. */
@Composable
internal fun UpdateSettings(store: PinStore?) {
    FieldLabel("Обновления")
    Card {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SwitchLine("Проверять обновления", "Не чаще раза в 6 часов спросить GitHub, нет ли новой версии", UpdateCheck.enabled) { UpdateCheck.switch(it) }
            var checking by remember { mutableStateOf<String?>(null) }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = {
                    checking = "Проверяю…"
                    scope.launch {
                        val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { UpdateCheck.check(force = true) }
                        checking = when {
                            // Нет сети — не «у вас последняя версия», а правда: GitHub недоступен.
                            UpdateCheck.failed -> "GitHub недоступен — проверьте сеть и попробуйте ещё раз"
                            // Ручная проверка показывает и пропущенную версию — но предупреждает, что её уже пропускали.
                            found != null -> "Есть новая версия ${found.version} — плашка вверху окна" + if (UpdateCheck.skipped == found.version) " (эту версию вы пропускали)" else ""
                            else -> "У вас последняя версия ($APP_VERSION)"
                        }
                    }
                }) { Text("Проверить сейчас") }
                checking?.let { Hint(it) }
            }
            // Можно ли ставить самому — тоже читается в фоне: путь программы и реестр автозапуска не ждутся в композиции.
            val canInstall by produceState(false) { value = withContext(Dispatchers.IO) { Updater.canInstall } }
            if (canInstall) {
                SwitchLine(
                    "Ставить обновление самому",
                    "Скачает установщик и перезапустит программу, когда никто не работает в Pin: окно в трее и все правки записаны",
                    UpdatePrefs.auto,
                ) { UpdatePrefs.switchAuto(it) }
                val folder = UpdatePrefs.folder(store?.path)
                var folderEditing by remember { mutableStateOf(false) }
                SwitchLine(
                    "Обновляться по локальной сети",
                    if (folder != null) "Кто скачает обновление первым, положит установщик в общую папку — остальные возьмут его из сети"
                    else "Компьютеры в одной сети скачают обновление один раз: включите и укажите папку, которую видят все",
                    folder != null,
                ) {
                    if (it) folderEditing = true else UpdatePrefs.setFolder(null)
                }
                folder?.let {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Папка: ${it.path}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { folderEditing = true }) { Text("Сменить…") }
                    }
                }
                if (folderEditing) {
                    EditDialog("Общая папка обновлений", 320, onClose = { folderEditing = false }) {
                        SharedFolderContent(
                            current = folder,
                            suggested = store?.path?.let { File(it).parentFile },
                            onClose = { folderEditing = false },
                            onSave = {
                                UpdatePrefs.setFolder(it)
                                Updater.share(store?.path)
                                folderEditing = false
                            },
                        )
                    }
                }
            }
        }
    }
}

/** «Функции»: что показывать; выключенное только прячется. */
@Composable
internal fun FeatureFields() {
    FieldLabel("Функции")
    Hint("Выключенное только прячется: данные остаются, включите — всё на месте. Хранится на этом компьютере.")
    Card {
        Column {
            DESKTOP_FEATURES.forEach { f ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(f.title, style = MaterialTheme.typography.bodyLarge)
                        Text(f.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = f.on(), onCheckedChange = { DesktopFeatures.set(f, it) })
                }
            }
        }
    }
}
