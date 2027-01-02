package com.sonnik.pin

import kotlinx.coroutines.flow.drop
import android.app.Application
import android.content.res.Configuration
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.ecosystem.PinProvider
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.focus.FocusController
import com.sonnik.pin.notify.Notifier
import com.sonnik.pin.sync.FileSyncSettings
import com.sonnik.pin.sync.FileSyncWorker
import com.sonnik.pin.sync.SyncWorker
import com.sonnik.pin.ui.ThemeSettings
import com.sonnik.pin.widget.TodayWidget
import com.sonnik.pin.work.RolloverWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class PinApp : Application(), androidx.work.Configuration.Provider {
    // WorkManager и его база нужны планировщику, а не экрану запуска.
    override val workManagerConfiguration: androidx.work.Configuration
        get() = androidx.work.Configuration.Builder().build()

    val repository: PinRepository by lazy {
        // Локальный идентификатор не переносится резервной копией на другой телефон.
        val file = java.io.File(noBackupFilesDir, "sync-writer")
        val id = runCatching { file.readText().trim().takeIf { it.isNotEmpty() } }.getOrNull()
            ?: java.util.UUID.randomUUID().toString().also { runCatching { file.writeText(it) } }
        PinRepository(PinDatabase.create(this), attachmentsDir = java.io.File(filesDir, "attachments"), writer = "a-$id")
    }

    /** Хранение одним файлом (например, на Google Диске через его приложение). */
    val fileSync: FileSyncSettings by lazy { FileSyncSettings(this) }

    /** Фокус-таймер (помодоро). */
    val focus: FocusController by lazy { FocusController(this) }

    /** Замок приложения: включается в настройках, запирает Pin при открытии. */
    val appLock: com.sonnik.pin.ui.AppLock by lazy { com.sonnik.pin.ui.AppLock(this) }
    /** Пароль общего файла Pin.zip: заданный — закрывает файл шифром при каждом сохранении. */
    val sharedFilePassword: com.sonnik.pin.sync.SharedFilePassword by lazy { com.sonnik.pin.sync.SharedFilePassword(this) }

    /** Название задачи для уведомления фокуса (из кэша последнего состояния экрана; иначе — без названия). */
    @Volatile var titles: Map<String, String> = emptyMap()
    fun focusTaskTitle(id: String): String? = titles[id]

    /** Оформление: режим, палитра, чёрный фон. */
    val themeSettings: ThemeSettings by lazy { ThemeSettings(this) }
    val updates: com.sonnik.pin.data.UpdateChecker by lazy { com.sonnik.pin.data.UpdateChecker(this) }
    val featureSettings: com.sonnik.pin.ui.FeatureSettings by lazy { com.sonnik.pin.ui.FeatureSettings(this) }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** Запросы пересчитать уведомления: подряд идущие изменения схлопываются в один пересчёт. */
    private val changes = Channel<Unit>(Channel.CONFLATED)

    /**
     * Язык «как в системе»: язык телефона сменили, а процесс остался жить. Окно перерисует система, но строки оно берёт
     * из [Strings] — их язык разбирается заново; уведомления и их каналы переписываются, если язык изменился.
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val before = Strings.lang
        themeSettings.applyLanguage()
        if (before != Strings.lang) {
            renameChannels()
            changes.trySend(Unit)
        }
    }

    /** Названия и описания каналов уведомлений система хранит как задали при создании — после смены языка их пересоздают. */
    private fun renameChannels() {
        Notifier.createChannels(this)
        FocusController.createChannels(this)
    }

    override fun onCreate() {
        super.onCreate()
        // Этот процесс создан ради экрана ошибки (CrashActivity в «:crash»): приложение в нём не запускается —
        // иначе падение при запуске повторилось бы и здесь, и экран не открылся бы.
        if (CrashReport.inDiagnosticProcess(this)) return
        // Первым в процессе падения ловит CrashGuard (провайдер, он создаётся раньше приложения); здесь — на случай,
        // если он не создался. Ставится один раз: непойманное исключение где угодно в процессе запишется в отчёт
        // и откроет экран ошибки с кнопками «Скопировать» и «Отправить» (CrashReport).
        CrashReport.install(this)
        // Не удалось запустить приложение — процесс не роняем: отчёт запишет CrashReport, а экран ошибки откроет
        // первое окно приложения (MainActivity). Упавшее здесь приложение показывает только «Приложение остановлено»
        // и не даёт узнать причину: так 1.17 и 1.18 не открывались ни на одном телефоне.
        try {
            start()
        } catch (error: Throwable) {
            CrashReport.startupFailed(this, error)
        }
    }

    /** Всё, что приложение делает при создании процесса. Бросила — запуск не удался (см. onCreate). */
    private fun start() {
        // Язык — самым первым: уведомления, виджеты и сообщения правил правок пишутся уже на нём.
        themeSettings.applyLanguage()
        Notifier.createChannels(this)
        FocusController.createChannels(this)
        repository.onChanged = {
            changes.trySend(Unit)
            PinProvider.notifyChanged(this)
        }
        scope.launch {
            for (unit in changes) {
                runCatching { Notifier.deliver(this@PinApp, repository) }
                runCatching { TodayWidget.refresh(this@PinApp, repository) }
                runCatching { com.sonnik.pin.widget.CalendarWidget.refresh(this@PinApp, repository) }
                runCatching { if (repository.settings().syncEnabled) SyncWorker.requestSoon(this@PinApp) }
                runCatching { if (fileSync.state.value.enabled) FileSyncWorker.requestSoon(this@PinApp) }
            }
        }
        changes.trySend(Unit)
        // Включили или выключили функцию (постоянное уведомление, привычки) — пересчитать уведомления.
        scope.launch { featureSettings.disabled.drop(1).collect { changes.trySend(Unit) } }
        // Обновление вида виджетов не должно запускать синхронизацию данных.
        val initialStyle = themeSettings.style.value to themeSettings.pureBlack.value
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var previous = initialStyle
            kotlinx.coroutines.flow.combine(themeSettings.style, themeSettings.pureBlack) { style, black -> style to black }
                .collect {
                    if (it == previous) return@collect
                    previous = it
                    runCatching { TodayWidget.refresh(this@PinApp, repository) }
                    runCatching { com.sonnik.pin.widget.CalendarWidget.refresh(this@PinApp, repository) }
                }
        }
        // Сменили тему, палитру или язык — перекрасить виджеты и значок на рабочем столе, уведомления и названия их каналов —
        // на новом языке. Каналы — первыми: это быстро, а виджетам и значку нужна база.
        // Подписка начинается сразу в onCreate. Её первое значение — состояние на момент подписки, но приходит оно позже
        // самого запуска подписки (источники читаются в фоновом потоке). Поэтому оно сверяется с запомненным состоянием,
        // а не просто пропускается: иначе смена темы или языка, случившаяся в первые миллисекунды процесса, пропускалась
        // как «начальная» — так изредка падал ThemeSettingsTest (названия каналов не успевали смениться).
        val appearance = Triple(themeSettings.mode.value, themeSettings.palette.value, themeSettings.language.value)
        var first = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            kotlinx.coroutines.flow.combine(themeSettings.mode, themeSettings.palette, themeSettings.language) { m, p, l -> Triple(m, p, l) }
                .collect {
                    if (first) {
                        first = false
                        if (it == appearance) return@collect
                    }
                    runCatching { renameChannels() }
                    runCatching { com.sonnik.pin.ui.LauncherIcon.apply(this@PinApp, it.second) }
                    runCatching { TodayWidget.refresh(this@PinApp, repository) }
                    runCatching { com.sonnik.pin.widget.CalendarWidget.refresh(this@PinApp, repository) }
                    changes.trySend(Unit)
                }
        }
        // При старте — значок под текущую палитру (после установки или первого выбора темы).
        scope.launch { runCatching { com.sonnik.pin.ui.LauncherIcon.apply(this@PinApp, themeSettings.palette.value) } }
        // Тема «как в системе»: день сменился ночью или наоборот — виджеты перекрашиваются. Их цвета зашиты числами
        // при отрисовке, системные ресурсы `values-night` виджет не пересчитывают. (При старте процесса виджеты рисует
        // первый пересчёт выше — сохранённый флаг ночи не нужен.)
        val night = com.sonnik.pin.widget.NightModeTracker {
            if (themeSettings.mode.value == com.sonnik.pin.ui.ThemeMode.SYSTEM) changes.trySend(Unit)
        }
        night.update(resources.configuration.uiMode)
        @Suppress("DEPRECATION")
        registerComponentCallbacks(night)
        // Фокус-таймер: после перезагрузки, обновления или принудительной остановки будильник конца фазы и постоянное
        // уведомление ставятся заново, а кончившаяся без приложения фаза закрывается. Синхронно — раньше любого приёмника.
        runCatching { if (focus.restore()) com.sonnik.pin.focus.FocusReceiver.notifyBreak(this) }
        // В юнит-тестах WorkManager может быть не инициализирован — расписание там не нужно.
        scope.launch(Dispatchers.IO) {
            runCatching { RolloverWorker.schedule(this@PinApp) }
            runCatching { if (repository.settings().syncEnabled) SyncWorker.schedule(this@PinApp) }
        }
        // При запуске — сразу подтянуть правки с другого телефона из файла.
        runCatching {
            if (fileSync.state.value.enabled) {
                FileSyncWorker.schedule(this)
                FileSyncWorker.requestSoon(this, delaySeconds = 0)
            }
        }
    }
}
