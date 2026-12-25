package com.sonnik.pin

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.system.exitProcess

/**
 * Отчёт о падении и экран ошибки.
 *
 * Пока приложение падало при запуске, на телефоне было видно только системное «Приложение остановлено»: узнать причину
 * без компьютера и отладки было нельзя — 1.17 и 1.18 не открывались ни на одном телефоне. Теперь непойманное исключение
 * в любом потоке процесса записывается в файл, а поверх открывается [CrashActivity] с текстом отчёта, кнопками
 * «Скопировать» и «Отправить». Затем процесс завершается как прежде — прежним обработчиком системы.
 *
 * Падение при запуске показывается и вопреки запрету Android 15 (процессу, у которого ещё нет окна, система не даёт
 * открыть новое) — двумя обходами:
 * - [PinApp.onCreate] не роняет процесс, а ловит неудачу запуска ([startupFailed]) — экран ошибки открывает первое окно
 *   приложения ([needsScreen], [showScreenInsteadOfApp]);
 * - отчёт, который показать не удалось (падение в фоне или от процесса без окна — системе экран открыть не дают),
 *   запоминается ([unshownCrash]) — его покажет следующее открытие приложения.
 *
 * Экран живёт в своём процессе (суффикс [PROCESS_SUFFIX], манифест), и в нём [PinApp] ничего не инициализирует: иначе
 * падение при запуске повторилось бы и в этом процессе. Поэтому экран и отчёт не трогают ничего из приложения.
 * В отчёте — версия, система, устройство, поток и след стека с причинами; данных задач в нём нет.
 *
 * Имена в следе стека запутаны R8. Отчёт расшифровывают таблицей переименований выпуска — `Pin-<версия>.mapping.txt.gz`
 * рядом с APK: распаковать (gunzip) и подать `retrace` из SDK Android (`cmdline-tools/latest/bin/retrace`).
 */
object CrashReport {
    /** Суффикс процесса экрана ошибки в манифесте (`android:process=":crash"`). */
    const val PROCESS_SUFFIX = ":crash"

    /** В кэше: в облачную копию кэш не входит, а отчёт нужен, пока пользователь его не отправит. */
    private const val FILE = "last.txt"

    /** Пометка рядом с отчётом: его ещё не показывали на экране ошибки. */
    private const val UNSHOWN = "unshown"

    /** Пометка живёт неделю: давнее падение не встречает пользователя экраном ошибки. */
    private const val UNSHOWN_MAX_MS = 7 * 24 * 60 * 60 * 1000L

    /** Окно приложения только что открылось: запуск нового окна из него система ещё мгновение блокирует. */
    private const val SCREEN_DELAY_MS = 1000L

    /** Процесс запустили без окна (приёмник, будильник), и запуск не удался: окно не придёт — завершиться, как прежде. */
    private const val BACKGROUND_EXIT_MS = 5000L

    /** Завершить процесс приложения — после экрана ошибки или так и без окна. В тестах подменяется. */
    internal var exit: () -> Unit = {
        Process.killProcess(Process.myPid())
        exitProcess(1)
    }

    fun isDiagnosticProcess(processName: String?, packageName: String): Boolean = processName == packageName + PROCESS_SUFFIX

    /** Этот процесс создан ради экрана ошибки? */
    fun inDiagnosticProcess(context: Context): Boolean = isDiagnosticProcess(processName(context), context.packageName)

    private fun processName(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            // До Android 9 имени своего процесса напрямую не спросить — по своему pid в списке процессов приложения.
            val pid = Process.myPid()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
    }.getOrNull()

    /** Запуск приложения в этом процессе не удался ([startupFailed]): окно приложения показывает экран ошибки. */
    @Volatile private var startupFailure = false

    /** Открытые окна приложения: ноль — падение при запуске, до первого окна. */
    private val windows = object : Application.ActivityLifecycleCallbacks {
        @Volatile var started = 0

        override fun onActivityStarted(activity: Activity) { started++ }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Окно, которому уже назначен экран ошибки (одно окно — один показ). */
    private var scheduled: WeakReference<Activity>? = null

    /**
     * Ставит обработчик падений, если он ещё не стоит ([CrashGuard] — при создании процесса, [PinApp] — на случай,
     * если провайдер не создался). [previous] — прежний (системный) обработчик: ему процесс передаётся после отчёта;
     * не задан — берётся стоящий сейчас.
     */
    fun install(context: Context, previous: Thread.UncaughtExceptionHandler? = null) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (previous == null && current is CrashHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(context.applicationContext, previous ?: current))
        (context.applicationContext as? Application)?.registerActivityLifecycleCallbacks(windows)
    }

    /**
     * [PinApp.onCreate] не смог запустить приложение. Отчёт записывается здесь же, а экран ошибки открывает первое окно
     * приложения ([needsScreen], [showScreenInsteadOfApp]): из процесса, у которого ещё нет окна, Android 15 окно
     * открыть не даёт.
     */
    fun startupFailed(context: Context, error: Throwable) {
        startupFailure = true
        runCatching { write(context, Thread.currentThread(), error) }
        // Процесс запущен без окна — оно и не придёт: завершиться, как прежде завершало исключение (отчёт уже записан).
        Handler(Looper.getMainLooper()).postDelayed({ if (windows.started == 0) exit() }, BACKGROUND_EXIT_MS)
    }

    /**
     * Окну приложения ([MainActivity]) нужно показать экран ошибки, а не приложение: запуск в этом процессе не удался
     * или остался не показанным отчёт прошлого падения ([unshownCrash]).
     */
    fun needsScreen(context: Context): Boolean = startupFailure || unshownCrash(context)

    /**
     * Отчёт прошлого падения, который не показали: из фона и от процесса без окна система экран открыть не даёт.
     * Пометку ставит каждая запись отчёта и снимает экран ошибки, когда показывает его ([markShown]).
     */
    fun unshownCrash(context: Context): Boolean {
        val mark = File(dir(context), UNSHOWN)
        return mark.isFile && System.currentTimeMillis() - mark.lastModified() < UNSHOWN_MAX_MS
    }

    fun markShown(context: Context) { File(dir(context), UNSHOWN).delete() }

    /**
     * Вместо приложения открыть экран ошибки — когда окно уже показано: из только что открытого окна запуск нового
     * Android 15 блокирует ещё мгновение, поэтому экран открывается с задержкой. Окно закрывается, а процесс
     * приложения завершается: запустить приложение в нём уже нельзя («Открыть Pin заново» начнёт новый процесс).
     * Возвращает, назначен ли экран; повторные вызовы того же окна ничего не делают.
     */
    fun showScreenInsteadOfApp(activity: Activity): Boolean {
        if (!needsScreen(activity)) return false
        if (scheduled?.get() !== activity) {
            scheduled = WeakReference(activity)
            activity.window.decorView.postDelayed({
                runCatching { activity.startActivity(Intent(activity, CrashActivity::class.java)) }
                activity.finish()
                exit()
            }, SCREEN_DELAY_MS)
        }
        return true
    }

    /** Отчёт последнего падения или `null`, если приложения не падало (файл не читается — тоже `null`). */
    fun read(context: Context): String? {
        val file = file(context)
        return if (file.isFile) runCatching { file.readText() }.getOrNull() else null
    }

    fun write(context: Context, thread: Thread, error: Throwable): String {
        val report = text(context, thread, error)
        val target = file(context)
        target.parentFile?.mkdirs()
        // Целиком или ничего: экран может открыться в момент записи.
        val part = File(target.parentFile, "last.part")
        part.writeText(report)
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
        // Экран ошибки снимает пометку, когда показывает отчёт; не снял (из фона и без окна системе открыть экран
        // не дают) — отчёт покажет следующее открытие приложения.
        File(target.parentFile, UNSHOWN).writeText("")
        return report
    }

    /** Текст отчёта: версия, система, устройство, поток и след стека вместе с причинами. */
    fun text(context: Context, thread: Thread, error: Throwable): String = buildString {
        @Suppress("DEPRECATION") // код версии: longVersionCode есть только с Android 9
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        append("Pin ").append(info?.versionName ?: "?").append(" (").append(info?.versionCode ?: "?").append(")\n")
        append("Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append("), build ")
            .append(Build.DISPLAY).append('\n')
        append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n')
        // Сколько процесс прожил (секунды — падение при запуске) и было ли открыто окно приложения.
        append("process ").append(processName(context) ?: context.packageName).append(", thread \"").append(thread.name)
            .append("\", age ").append((SystemClock.uptimeMillis() - Process.getStartUptimeMillis()) / 1000)
            .append(" s, window ").append(if (windows.started == 0) "none" else "open").append('\n')
        append("locale ").append(Locale.getDefault().toLanguageTag()).append('\n')
        append(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.now()))
            .append("\n\n")
        val trace = StringWriter()
        error.printStackTrace(PrintWriter(trace))
        // Переводы строк — всегда «\n»: отчёт читают на телефоне и присылают как есть.
        append(trace.toString().replace("\r\n", "\n"))
    }

    private fun dir(context: Context): File = File(context.cacheDir, "crash")

    private fun file(context: Context): File = File(dir(context), FILE)

    /** Чистое состояние для тестов: объект один на JVM. Завершение процесса в тестах ничего не делает. */
    internal fun resetForTests() {
        startupFailure = false
        scheduled = null
        windows.started = 0
        exit = {}
    }
}

/**
 * Непойманное исключение: записать отчёт и открыть экран ошибки, затем передать прежнему обработчику — он пишет падение
 * в журнал и завершает процесс. Не записалось или не открылось — падает как прежде: экран не должен скрыть причину.
 */
internal class CrashHandler(private val context: Context, private val previous: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(thread: Thread, error: Throwable) {
        runCatching {
            CrashReport.write(context, thread, error)
            context.startActivity(
                Intent(context, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        if (previous != null) {
            previous.uncaughtException(thread, error)
        } else {
            Process.killProcess(Process.myPid())
            exitProcess(1)
        }
    }
}
