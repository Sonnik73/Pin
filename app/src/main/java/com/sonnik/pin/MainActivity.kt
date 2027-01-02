package com.sonnik.pin

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.content.Intent
import com.sonnik.pin.notify.AlarmReceiver
import com.sonnik.pin.ui.NoticeMove
import android.os.Bundle
import android.graphics.Color
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.sync.FileSyncWorker
import com.sonnik.pin.ui.SCREEN_FOCUS
import com.sonnik.pin.ui.SCREEN_REVIEW
import com.sonnik.pin.ui.isDarkTheme
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.sonnik.pin.ui.AppRoot
import com.sonnik.pin.ui.PinViewModel
import java.time.LocalDate

// FragmentActivity, а не ComponentActivity: окно подтверждения блокировки (отпечаток, лицо или PIN телефона) библиотека
// androidx.biometric показывает из своего фрагмента.
class MainActivity : androidx.fragment.app.FragmentActivity() {
    private val viewModel: PinViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Заставка с булавкой — до первого кадра приложения.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        // Запуск не удался или остался не показанным отчёт прошлого падения: интерфейс на полуинициализированном
        // приложении не собираем — экран ошибки откроет onResume.
        if (CrashReport.needsScreen(this)) return
        // Виджет или уведомление открыли приложение, а его окно уже запущено — с рабочего стола другим алиасом значка
        // (палитру сменили после запуска). Для системы это другой компонент, и поверх прежнего окна встаёт второе;
        // от него избавляемся: остаётся прежнее окно со всем его состоянием.
        if (intent?.action == Intent.ACTION_MAIN && !runCatching { isTaskRoot }.getOrDefault(true)) {
            finish()
            return
        }
        enableEdgeToEdge()
        // Экран из Intent (кнопка уведомления, виджет) — только при новом запуске: при пересоздании окна (поворот, смена
        // темы или шрифта) тот же Intent приходил бы снова и открывал бы этот экран заново, закрывая редактор.
        if (savedInstanceState == null) handleIntent(intent)
        val themes = (application as PinApp).themeSettings
        setContent {
            val mode by themes.mode.collectAsStateWithLifecycle()
            val palette by themes.palette.collectAsStateWithLifecycle()
            val dark = palette.usesDarkColors(isDarkTheme(mode))
            // Значки строки состояния — под выбранную тему, а не под системную.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
                )
                onDispose {}
            }
            AppRoot(viewModel)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Кнопки уведомлений и виджеты открывают нужный экран. */
    private fun handleIntent(intent: android.content.Intent?) {
        // Извне можно запросить только показ окна. Перенос выполняется после подтверждения в Pin.
        if (intent?.action == AlarmReceiver.ACTION_TOMORROW) {
            val id = intent.getStringExtra(AlarmReceiver.EXTRA_ID) ?: return
            val revision = intent.getStringExtra(AlarmReceiver.EXTRA_REVISION) ?: return
            viewModel.pendingMove.value = NoticeMove(id, revision)
            return
        }
        // Экран присылают любым приложением (окно экспортировано): открывается только известный, с возможным днём.
        when (val request = LaunchRequest.parse(intent?.getStringExtra(EXTRA_SCREEN))) {
            is LaunchRequest.Screen -> viewModel.pendingScreen.value = request.name
            is LaunchRequest.CalendarDay -> viewModel.pendingScreen.value = "calendar:${request.day}"
            null -> {}
        }
        // «Открыть в Pin» / «Поделиться → Люди в Pin» для файла людей (.zip, .vcf).
        val type = intent?.type.orEmpty()
        if (type.contains("vcard", ignoreCase = true) || type == "text/directory" || type.contains("zip", ignoreCase = true)) {
            val uri = when (intent?.action) {
                android.content.Intent.ACTION_VIEW -> intent.data
                android.content.Intent.ACTION_SEND -> androidx.core.content.IntentCompat.getParcelableExtra(intent, android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)
                else -> null
            }
            uri?.let(viewModel::loadPeopleFile)
        }
    }

    override fun onResume() {
        super.onResume()
        if (CrashReport.showScreenInsteadOfApp(this)) return
        // Пока приложение было в фоне, могла пройти граница дня.
        viewModel.refreshOnResume()
        // Хранение файлом: подтянуть правки с другого телефона.
        if ((application as PinApp).fileSync.state.value.enabled) FileSyncWorker.requestSoon(this, delaySeconds = 0)
        // Скачанное обновление — предложить установить штатным установщиком.
        viewModel.offerPendingInstall()
    }

    override fun onStop() {
        super.onStop()
        // Окно ушло с экрана — запереть, если включена блокировка. Пересоздание окна (поворот, смена темы или шрифта)
        // окно с экрана не убирает: запирать нечего, иначе каждое пересоздание спрашивало бы подтверждение.
        // Окно, которое сменил экран ошибки, тоже не запирает: приложение так и не открылось.
        if (!isChangingConfigurations && !CrashReport.needsScreen(this)) (application as PinApp).appLock.lock()
    }
}

/** Экстра Intent: какой экран открыть (`review`, `focus`, `calendar:<день>`). */
const val EXTRA_SCREEN = "com.sonnik.pin.screen"

/**
 * Экран, который просят открыть из Intent. Окно экспортировано (виджеты, уведомления, «Открыть в Pin», «Поделиться»),
 * и строку в нём может прислать любое приложение: открываются только известные экраны, а день календаря проверяется —
 * `LocalDate.ofEpochDay` с нереальным днём падал бы.
 */
internal sealed interface LaunchRequest {
    /** Экран по имени — из белого списка. */
    data class Screen(val name: String) : LaunchRequest

    /** Вкладка «Календарь» с этим днём — из виджета. */
    data class CalendarDay(val day: Long) : LaunchRequest

    companion object {
        /** Экраны, которые открывают извне: «Разобрать перенесённые» из сводки, фокус из уведомления таймера. */
        private val SCREENS = setOf(SCREEN_REVIEW, SCREEN_FOCUS)
        private const val CALENDAR = "calendar:"

        /** Реальные дни, которые имеет смысл открыть в календаре: 1800–2200 годы с запасом. */
        private val MIN_DAY = LocalDate.of(1800, 1, 1).toEpochDay()
        private val MAX_DAY = LocalDate.of(2200, 12, 31).toEpochDay()

        /** Строка из [EXTRA_SCREEN] → запрос; неизвестный экран или невозможный день — null, ничего не открывают. */
        fun parse(value: String?): LaunchRequest? {
            if (value in SCREENS) return Screen(value!!)
            if (!value.orEmpty().startsWith(CALENDAR)) return null
            val day = value.orEmpty().removePrefix(CALENDAR).toLongOrNull() ?: return null
            return if (day in MIN_DAY..MAX_DAY) CalendarDay(day) else null
        }
    }
}

private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
