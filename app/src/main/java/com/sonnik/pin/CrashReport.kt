package com.sonnik.pin

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.os.SystemClock
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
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

    fun isDiagnosticProcess(processName: String?, packageName: String): Boolean = processName == packageName + PROCESS_SUFFIX

    /** Этот процесс создан ради экрана ошибки? */
    fun inDiagnosticProcess(context: Context): Boolean = isDiagnosticProcess(processName(context), context.packageName)

    private fun processName(context: Context): String? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            Application.getProcessName()
        } else {
            // До Android 9 имени своего процесса напрямую не спросить — по своему pid в списка процессов приложения.
            val pid = Process.myPid()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName
        }
    }.getOrNull()

    /**
     * Ставит обработчик падений, если он ещё не стоит ([CrashGuard] — при создании процесса, [PinApp] — на случай,
     * если провайдер не создался). [previous] — прежний (системный) обработчик: ему процесс передаётся после отчёта;
     * не задан — берётся стоящий сейчас.
     */
    fun install(context: Context, previous: Thread.UncaughtExceptionHandler? = null) {
        val current = Thread.getDefaultUncaughtExceptionHandler()
        if (previous == null && current is CrashHandler) return
        Thread.setDefaultUncaughtExceptionHandler(CrashHandler(context.applicationContext, previous ?: current))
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
        // Сколько процесс прожил: секунды — падение при запуске.
        append("process ").append(processName(context) ?: context.packageName).append(", thread \"").append(thread.name)
            .append("\", age ").append((SystemClock.uptimeMillis() - Process.getStartUptimeMillis()) / 1000).append(" s\n")
        append("locale ").append(Locale.getDefault().toLanguageTag()).append('\n')
        append(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC).format(Instant.now()))
            .append("\n\n")
        val trace = StringWriter()
        error.printStackTrace(PrintWriter(trace))
        // Переводы строк — всегда «\n»: отчёт читают на телефоне и присылают как есть.
        append(trace.toString().replace("\r\n", "\n"))
    }

    private fun file(context: Context): File = File(context.cacheDir, "crash/$FILE")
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
