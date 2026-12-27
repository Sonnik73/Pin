package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.BuildConfig.FDROID
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import com.sonnik.pin.data.PhoneCalendar
import android.app.AlarmManager
import com.sonnik.pin.sync.FileSyncWorker
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sonnik.pin.ecosystem.PinProvider
import com.sonnik.pin.BuildConfigInfo
import com.sonnik.pin.data.SettingsEntity
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.tr
import com.sonnik.pin.notify.Notifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun Context.openFeedbackLink(url: String): Boolean {
    val action = if (url.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW
    return runCatching { startActivity(Intent(action, Uri.parse(url))) }.isSuccess
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: SettingsEntity,
    onDayBoundary: (Int) -> Unit,
    onChange: ((SettingsEntity) -> SettingsEntity) -> Unit,
    onHolidays: () -> Unit,
    onExport: (Uri) -> Unit,
    onImport: (Uri) -> Unit,
    onDriveConnected: () -> Unit,
    onDriveDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onMessage: (String) -> Unit,
    onChangelog: () -> Unit,
    onClose: () -> Unit,
    onLists: () -> Unit = {},
    onFeatures: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onWidgetsChanged: () -> Unit = {},
    listsCount: Int = 0,
    syncConflicts: @Composable () -> Unit = {},
) {
    val login = rememberDriveLogin(onDriveConnected, onMessage)
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri?.let(onExport)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(onImport) }
    val context = LocalContext.current
    var boundaryDialog by rememberSaveable { mutableStateOf(false) }
    var morningDialog by rememberSaveable { mutableStateOf(false) }
    var untimedDialog by rememberSaveable { mutableStateOf(false) }
    // Разрешения могут поменять в системных настройках — перечитываем при возврате.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val canNotify = remember(resumes) { Notifier.canNotify(context) }
    val exactAlarms = remember(resumes) { canExactAlarms(context) }
    var phoneCalendar by remember(resumes) { mutableStateOf(PhoneCalendar.isOn(context)) }
    // Доступ запрашивали, а его нет: после «Больше не спрашивать» повторный запрос молча ничего не делает — остаётся настройки приложения.
    var calendarDenied by rememberSaveable { mutableStateOf(false) }
    val calendarPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        PhoneCalendar.setEnabled(context, granted)
        phoneCalendar = granted
        calendarDenied = !granted
        if (!granted) onMessage(tr("Без доступа к календарю события телефона не показать."))
    }

    val themeSettings = (context.applicationContext as? com.sonnik.pin.PinApp)?.themeSettings
    val settingsScroll = rememberScrollState()
    var appearance by rememberSaveable { mutableStateOf(false) }
    if (appearance && themeSettings != null) {
        AppearanceScreen(themeSettings) { appearance = false }
        return
    }

    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                actions = { HelpButton(HelpTopic.SETTINGS) },
                title = { Text(tr("Настройки")) },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = tr("Назад")) }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(settingsScroll)) {
            syncConflicts()
            if (themeSettings != null) InterfaceSection(themeSettings) { appearance = true }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("День"))
            SettingRow(
                title = tr("Граница дня"),
                subtitle = tr("{0} — невыполненное переезжает на завтра в это время", RuText.time(settings.dayBoundaryMinutes)),
                onClick = { boundaryDialog = true },
            )

            SettingRow(
                title = tr("Функции"),
                subtitle = tr("Выключить ненужное: привычки, планы, матрицу, фокус…"),
                onClick = onFeatures,
            )

            if (com.sonnik.pin.engine.Feature.LISTS.on()) SettingRow(
                title = tr("Списки"),
                subtitle = if (listsCount == 0) tr("Проекты для задач: «Дом», «Работа»…") else tr("{0} · цвет, название, удаление", "$listsCount " + RuText.plural(listsCount, "список", "списка", "списков")),
                onClick = onLists,
            )

            var courtyard by remember { mutableStateOf(PinProvider.courtEnabled(context)) }
            var families by remember(courtyard) { mutableStateOf(PinProvider.familiesEnabled(context)) }
            SwitchRow(
                title = tr("Внутренний двор Крепости"),
                subtitle = tr("Передавать Крепости имена и идентификаторы людей, число открытых и выполненных дел. Тексты задач остаются в Pin."),
                checked = courtyard,
                onCheckedChange = {
                    courtyard = it
                    PinProvider.setCourtEnabled(context, it)
                },
            )
            SwitchRow(
                title = tr("Семьи в Крепости"),
                subtitle = tr("Передавать идентификатор супруга, только если оба человека указаны друг у друга. Телефоны, ссылки и заметки остаются в Pin."),
                checked = families,
                enabled = courtyard,
                onCheckedChange = {
                    PinProvider.setFamiliesEnabled(context, it)
                    families = PinProvider.familiesEnabled(context)
                },
            )

            SwitchRow(
                title = tr("Календарь телефона"),
                subtitle = if (phoneCalendar) tr("события видны во вкладке «Календарь» — только чтение") else tr("показывать события из календаря телефона"),
                checked = phoneCalendar,
                onCheckedChange = { on ->
                    if (!on) {
                        PhoneCalendar.setEnabled(context, false)
                        phoneCalendar = false
                    } else if (PhoneCalendar.hasPermission(context)) {
                        PhoneCalendar.setEnabled(context, true)
                        phoneCalendar = true
                    } else {
                        // Отмечаем до запроса: система после «Больше не спрашивать» окно не показывает, и ответ может не прийти вовсе.
                        calendarDenied = true
                        calendarPermission.launch(android.Manifest.permission.READ_CALENDAR)
                    }
                },
            )
            if (!phoneCalendar && calendarDenied) {
                SettingRow(
                    title = tr("Доступ к календарю запрещён"),
                    subtitle = tr("Разрешить чтение календаря в настройках приложения — «Разрешения»"),
                    warning = true,
                    onClick = {
                        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
                    },
                )
            }

            SettingRow(
                title = tr("Праздники"),
                subtitle = tr("Российские праздники и свои даты — годовщины и т. п."),
                onClick = onHolidays,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("Виджеты"))
            var opacity by remember { mutableIntStateOf(com.sonnik.pin.widget.WidgetLook.opacity(context)) }
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(tr("Заливка виджетов"), style = MaterialTheme.typography.bodyLarge)
                        Text(
                            when {
                                opacity >= 100 -> tr("сплошной фон")
                                opacity <= 0 -> tr("без заливки")
                                else -> tr("фон виден на {0}% — «Сегодня» и «Календарь»", opacity)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    // Образец: фон виджета на «обоях» в полоску.
                    Box(
                        Modifier
                            .size(48.dp)
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(androidx.compose.ui.graphics.Color(0xFF3A5A8C), androidx.compose.ui.graphics.Color(0xFFE08A3C)),
                                ),
                                RoundedCornerShape(12.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .size(36.dp)
                                .background(MaterialTheme.colorScheme.surface.copy(alpha = opacity / 100f), RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) { Text("12", style = MaterialTheme.typography.labelLarge) }
                    }
                }
                androidx.compose.material3.Slider(
                    value = opacity.toFloat(),
                    onValueChange = { opacity = (it / 5).toInt() * 5; com.sonnik.pin.widget.WidgetLook.setOpacity(context, opacity) },
                    onValueChangeFinished = onWidgetsChanged,
                    valueRange = 0f..100f,
                )
            }
            CalendarArtworkSettings(onWidgetsChanged)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("Уведомления"))
            SwitchRow(
                title = tr("Утренняя сводка"),
                subtitle = if (settings.morningEnabled) tr("в {0} — что на сегодня", RuText.time(settings.morningMinutes)) else tr("выключена"),
                checked = settings.morningEnabled,
                onClick = { if (settings.morningEnabled) morningDialog = true },
                onCheckedChange = { on -> onChange { it.copy(morningEnabled = on) } },
            )
            SwitchRow(
                title = tr("Напоминания по времени"),
                subtitle = tr("Для задач и привычек с напоминаниями"),
                checked = settings.remindersEnabled,
                onCheckedChange = { on ->
                    // Включили — прошедшие напоминания не догоняем.
                    onChange { it.copy(remindersEnabled = on, lastReminderAt = System.currentTimeMillis()) }
                },
            )
            SettingRow(
                title = tr("Напоминания для задач без времени"),
                subtitle = tr("{0} — только если в задаче добавлено напоминание", RuText.time(settings.untimedMinutes)),
                onClick = { untimedDialog = true },
            )
            if (!canNotify) {
                SettingRow(
                    title = tr("Уведомления запрещены"),
                    subtitle = tr("Разрешить в настройках Android"),
                    warning = true,
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    },
                )
            }
            if (!exactAlarms && Build.VERSION.SDK_INT >= 31) {
                SettingRow(
                    title = tr("Напоминания могут опаздывать"),
                    subtitle = tr("Разрешить точные будильники в настройках Android"),
                    warning = true,
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                        )
                    },
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(if (FDROID) tr("Общий файл Pin.zip") else tr("Google Диск — файлом"))
            FileSyncSection(onMessage)
            if (!FDROID && com.sonnik.pin.engine.Feature.DRIVE_NETWORK.on()) {
            Text(
                tr("Папкой .md-файлов (для Obsidian) — нужна разовая настройка Google Cloud, см. docs/DRIVE.md:"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            if (settings.syncEnabled) {
                val status = when {
                    settings.lastSyncError != null -> tr("Ошибка: {0}", settings.lastSyncError)
                    settings.lastSyncAt == 0L -> tr("Подключён, первая синхронизация скоро")
                    else -> tr(
                        "Синхронизировано: {0}",
                        java.time.format.DateTimeFormatter.ofPattern("d MMMM, HH:mm", Strings.locale())
                            .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(settings.lastSyncAt)),
                    )
                }
                SettingRow(title = tr("Синхронизировать сейчас"), subtitle = status, warning = settings.lastSyncError != null, onClick = onSyncNow)
                // Синхронизация чаще идёт в фоне, до того как приложение открыли: отчёт хранится в настройках приложения.
                val report by com.sonnik.pin.sync.SyncWorker.lastReport(context).collectAsStateWithLifecycle()
                report?.takeIf { it.conflicts > 0 }?.let { r ->
                    Text(
                        tr("Конфликтов при последней синхронизации: {0}. Копии — в папке Pin/conflicts на Диске.", r.conflicts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }
                if (settings.lastSyncError != null) {
                    SettingRow(title = tr("Войти заново"), subtitle = tr("Если Google просит подтвердить доступ"), onClick = login)
                }
                SettingRow(title = tr("Отключить"), subtitle = tr("Файлы на Диске останутся, синхронизация остановится"), onClick = onDriveDisconnect)
            } else {
                SettingRow(
                    title = tr("Подключить Google Диск"),
                    subtitle = tr("Папка «Pin» с .md-файлами; Pin видит только свои файлы"),
                    onClick = login,
                )
            }
            } else if (!FDROID && settings.syncEnabled) {
                // Сеть для Диска выключена в «Функциях», а подключение осталось: закрыть его можно только здесь.
                SettingRow(
                    title = tr("Отключить Google Диск"),
                    subtitle = tr("Функция «Google Диск по сети» выключена — синхронизация не идёт"),
                    onClick = onDriveDisconnect,
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("Данные"))
            SettingRow(
                title = tr("Экспорт в zip"),
                subtitle = tr("Все записи — папка .md-файлов, которую открывает Obsidian"),
                onClick = { exportLauncher.launch("Pin-${java.time.LocalDate.now()}.zip") },
            )
            SettingRow(
                title = tr("Импорт из zip"),
                subtitle = tr("Объединить записи из архива с текущими данными"),
                onClick = { importLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            SecuritySection(onMessage)
            ImportExportSection(onMessage)

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("Обратная связь и поддержка"))
            val appearance = (context.applicationContext as? com.sonnik.pin.PinApp)?.themeSettings
            if (appearance != null) {
                val palette by appearance.palette.collectAsStateWithLifecycle()
                val mode by appearance.mode.collectAsStateWithLifecycle()
                val scale by appearance.uiScale.collectAsStateWithLifecycle()
                FeedbackSection(
                    com.sonnik.pin.engine.FeedbackInfo(
                        "${com.sonnik.pin.BuildConfig.VERSION_NAME} (${com.sonnik.pin.BuildConfig.VERSION_CODE})" + if (FDROID) " F-Droid" else "",
                        "Android ${Build.VERSION.RELEASE}", palette.title, palette.usesDarkColors(isDarkTheme(mode)), LocalStyle.current, scale,
                    ),
                    modifier = Modifier.padding(horizontal = 8.dp),
                    open = context::openFeedbackLink,
                )
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Section(tr("О приложении"))
            SettingRow(
                title = "Pin ${BuildConfigInfo.versionName(context)}",
                subtitle = tr("Таск-трекер экосистемы Крепости. Работает без интернета."),
            )
            if (!FDROID) {
                val updates = (context.applicationContext as? com.sonnik.pin.PinApp)?.updates
                var checkUpdates by remember { mutableStateOf(updates?.enabled ?: true) }
                SwitchRow(
                    title = tr("Проверять обновления"),
                    subtitle = tr("При входе, не чаще раза в 6 часов: спросить GitHub, нет ли новой версии"),
                    checked = checkUpdates,
                    onCheckedChange = { on -> updates?.enabled = on; checkUpdates = on },
                )
                SettingRow(
                    title = tr("Проверить сейчас"),
                    subtitle = tr("Последний выпуск на github.com/Sonnik73/Pin"),
                    onClick = onCheckUpdates,
                )
            }
            SettingRow(
                title = tr("История версий"),
                subtitle = tr("Что нового в каждом выпуске"),
                onClick = onChangelog,
            )
            Spacer(Modifier.height(32.dp))
        }
    }

    if (boundaryDialog) {
        DayBoundaryDialog(
            current = settings.dayBoundaryMinutes,
            onPick = { onDayBoundary(it); boundaryDialog = false },
            onDismiss = { boundaryDialog = false },
        )
    }
    if (morningDialog || untimedDialog) {
        val current = if (untimedDialog) settings.untimedMinutes else settings.morningMinutes
        val state = rememberTimePickerState(current / 60, current % 60, is24Hour = true)
        fun dismiss() {
            morningDialog = false
            untimedDialog = false
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(if (untimedDialog) tr("Задачи без времени") else tr("Время сводки")) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { TimePicker(state = state) } },
            confirmButton = {
                PinTextButton(onClick = {
                    val minutes = state.hour * 60 + state.minute
                    if (untimedDialog) onChange { it.copy(untimedMinutes = minutes) }
                    else onChange { it.copy(morningMinutes = minutes) }
                    dismiss()
                }) { Text(tr("Готово")) }
            },
            dismissButton = { PinTextButton(onClick = ::dismiss) { Text(tr("Отмена")) } },
        )
    }
}

/** Хранение одним zip-файлом через системное окно «Сохранить в…» (Google Диск, его приложение). */
@Composable
private fun FileSyncSection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as? com.sonnik.pin.PinApp ?: return
    val state by app.fileSync.state.collectAsStateWithLifecycle()
    val exportScope = rememberCoroutineScope()
    val savePrevious = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) exportScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val current = app.fileSync.state.value
                    check(current.hasPrevious && current.uri != uri.toString())
                    app.fileSync.previous.inputStream().use { source ->
                        checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use { source.copyTo(it) }
                    }
                }.isSuccess
            }
            onMessage(if (ok) tr("Копия сохранена") else tr("Не удалось сохранить копию"))
        }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            FileSyncWorker.attach(context, uri)
            onMessage(if (FDROID) tr("Файл создан. Pin будет сохранять в него изменения.") else tr("Файл создан. Pin будет сам сохранять в него изменения; приложение Google Диска отправит его в облако."))
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            FileSyncWorker.attach(context, uri)
            onMessage(tr("Файл подключён — данные из него сливаются с этим телефоном."))
        }
    }
    if (!state.enabled) {
        SettingRow(
            title = if (FDROID) tr("Создать Pin.zip") else tr("Создать файл на Диске"),
            subtitle = if (FDROID) tr("Выберите папку в системном окне сохранения.") else tr("Выберите Google Диск в окне сохранения, например «Мой диск / Pin». Без входа и Google Cloud."),
            onClick = { create.launch("Pin.zip") },
        )
        SettingRow(
            title = tr("Подключить существующий файл"),
            subtitle = tr("Для второго телефона: выберите Pin.zip, созданный на первом"),
            onClick = { open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
        )
    } else {
        // Запрос к провайдеру документа (облако отвечает небыстро) — вне главного потока: экран рисуется сразу, имя придёт позже.
        var name by remember(state.uri) { mutableStateOf("Pin.zip") }
        LaunchedEffect(state.uri) {
            name = withContext(Dispatchers.IO) { state.uri?.let { documentName(context, it) } ?: "Pin.zip" }
        }
        val status = when {
            state.error != null -> tr("Ошибка: {0}", state.error)
            state.lastAt == 0L -> tr("Подключён: {0}", name)
            else -> tr(
                "{0} · сохранено {1}",
                name,
                java.time.format.DateTimeFormatter.ofPattern("d MMMM, HH:mm", Strings.locale())
                    .withZone(java.time.ZoneId.systemDefault()).format(java.time.Instant.ofEpochMilli(state.lastAt)),
            )
        }
        SettingRow(
            title = tr("Сохранить сейчас"),
            subtitle = status,
            warning = state.error != null,
            onClick = { FileSyncWorker.requestSoon(context, delaySeconds = 0); onMessage(tr("Синхронизация с файлом запущена.")) },
        )
        if (state.error != null) {
            SettingRow(title = tr("Выбрать файл заново"), subtitle = tr("Если доступ к файлу пропал"), onClick = {
                open.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
            })
        }
        SettingRow(title = tr("Отключить файл"), subtitle = if (FDROID) tr("Сам файл сохранится") else tr("Сам файл на Диске останется"), onClick = { FileSyncWorker.detach(context) })
        SettingRow(
            title = tr("Одновременная запись"),
            subtitle = tr("Перед правкой на другом устройстве дождитесь синхронизации. Облачный сервис может заменить файл во время записи."),
        )
        if (state.hasPrevious) {
            SettingRow(
                title = tr("Сохранить предыдущую версию Pin.zip"),
                subtitle = tr("На телефоне хранится одна копия перед заменой. При отключении файла она удаляется."),
                onClick = { savePrevious.launch("Pin-previous.zip") },
            )
            SettingRow(title = tr("Удалить предыдущую версию"), onClick = { app.fileSync.deletePrevious() })
        }
        if (state.repaired || state.brokenCopy != null) {
            // Общий файл не читался и заменён данными этого телефона: на другом устройстве могли остаться правки, которых
            // больше нет, — предупреждение остаётся, пока его не подтвердят. Что читалось из него целиком, слилось с базой,
            // а сам испорченный файл сохранён копией — её можно переслать себе (другое устройство допишет недостающее)
            // или удалить; строка о копии остаётся и после «Понятно».
            if (state.repaired) {
                SettingRow(
                    title = tr("Общий файл оказался испорчен и был заменён данными этого телефона. Проверьте на другом устройстве, что всё на месте."),
                    warning = true,
                )
            }
            if (state.brokenCopy != null) {
                val scope = rememberCoroutineScope()
                SettingRow(
                    title = tr("Сохранена копия испорченного файла"),
                    subtitle = state.brokenAt?.let { at ->
                        if (at.isEmpty()) tr("Файл оборван: прочитано не всё") else tr("Не прочиталось с записи «{0}»", at)
                    }.orEmpty(),
                )
                // Копия переписывается в кэш для обмена — не в главном потоке.
                SettingRow(title = tr("Поделиться"), onClick = { scope.launch(Dispatchers.IO) { FileSyncWorker.shareBrokenCopy(context) } })
                SettingRow(title = tr("Удалить копию"), onClick = { FileSyncWorker.deleteBrokenCopy(context) })
            }
            if (state.repaired) SettingRow(title = tr("Понятно"), onClick = { FileSyncWorker.acknowledgeRepair(context) })
        }
    }
}

/** Имя подключённого файла по адресу документа; провайдер не ответил — «Pin.zip». Блокирующий вызов — только вне главного потока. */
internal fun documentName(context: Context, uri: String): String =
    runCatching {
        context.contentResolver.query(Uri.parse(uri), arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Pin.zip"

private fun canExactAlarms(context: Context): Boolean =
    Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

@Composable
internal fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primaryInk,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
internal fun SettingRow(title: String, subtitle: String = "", warning: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(title, color = if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        if (subtitle.isNotEmpty()) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { if (onClick != null) onClick() else onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

/** Защита: замок при открытии (подтверждение показывает система) и пароль на общий файл Pin.zip. */
@Composable
private fun SecuritySection(onMessage: (String) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as? com.sonnik.pin.PinApp ?: return
    val lock = app.appLock
    val enabled by lock.enabled.collectAsStateWithLifecycle()
    // PIN телефона могли задать или снять в системных настройках — перечитываем при возврате.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose { }
    }
    val secure = remember(resumes) { lock.canLock(context) }
    Section(com.sonnik.pin.engine.tr("Защита"))
    SwitchRow(
        title = com.sonnik.pin.engine.tr("Блокировка при открытии"),
        subtitle = if (secure) com.sonnik.pin.engine.tr("При возвращении в Pin — отпечаток, лицо или PIN телефона")
        else com.sonnik.pin.engine.tr("На телефоне не задан PIN, ключ или пароль — задайте его в настройках Android"),
        checked = enabled,
        onCheckedChange = { lock.setEnabled(it) },
        enabled = secure,
    )
    val hasPassword = remember(resumes) { app.sharedFilePassword.encrypt() }
    var passwordDialog by remember { mutableStateOf(false) }
    SettingRow(
        title = com.sonnik.pin.engine.tr("Пароль на общий файл"),
        subtitle = if (hasPassword) com.sonnik.pin.engine.tr("Пароль задан: Pin.zip закрыт шифром при сохранении")
        else com.sonnik.pin.engine.tr("Пароль не задан: Pin.zip лежит открытым"),
        onClick = { passwordDialog = true },
    )
    // Пароль сохранили: общий файл перечитывают и записывают заново — закрытым или открытым.
    if (passwordDialog) SharedFilePasswordDialog(hasPassword, onMessage, onClose = { passwordDialog = false }, onSaved = {
        passwordDialog = false
        if (app.fileSync.state.value.enabled) com.sonnik.pin.sync.FileSyncWorker.passwordChanged(context)
    })
}

@Composable
fun DayBoundaryDialog(current: Int, onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val options = (0..6).map { it * 60 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Граница дня")) },
        text = {
            // На маленьком экране с крупным шрифтом варианты не лезут в окно — список прокручивается, последний доступен.
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    tr("Во сколько начинается новый день. Невыполненное переезжает на завтра в это время, а отмеченное ночью до границы засчитывается вчерашнему дню."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                options.forEach { minutes ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = minutes == current, onClick = { onPick(minutes) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = minutes == current, onClick = { onPick(minutes) })
                        Text(if (minutes == 4 * 60) tr("{0} — как в Крепости", RuText.time(minutes)) else RuText.time(minutes))
                    }
                }
            }
        },
        confirmButton = { PinTextButton(onClick = onDismiss) { Text(tr("Закрыть")) } },
    )
}
