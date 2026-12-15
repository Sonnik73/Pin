package com.sonnik.pin

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ContentProviderController
import org.robolectric.annotation.Config
import java.io.File

/**
 * Отчёт о падении: непойманное исключение записывается в файл, поверх открывается экран ошибки, затем процесс
 * завершается прежним обработчиком — как прежде. Отчёт должен быть и тогда, когда приложение падает при запуске
 * (1.17 и 1.18 не открывались ни на одном телефоне, а узнать причину на телефоне было нельзя).
 * Само открытие экрана из падающего процесса в отдельном процессе проверяется на эмуляторе (ветка `smoke-*`).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CrashReportTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var saved: Thread.UncaughtExceptionHandler? = null

    @Before
    fun keep() {
        saved = Thread.getDefaultUncaughtExceptionHandler()
    }

    @After
    fun restore() {
        Thread.setDefaultUncaughtExceptionHandler(saved)
    }

    private fun manifest(): String {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() && File(it, "app/src/main/AndroidManifest.xml").exists() }
        return File(root, "app/src/main/AndroidManifest.xml").readText()
    }

    @Test
    fun `отчёт — версия, система, устройство, поток и след стека с причинами`() {
        val thread = Thread.currentThread()
        val report = CrashReport.write(context, thread, IllegalStateException("проверка экрана ошибки", IllegalArgumentException("причина")))
        assertEquals(report, CrashReport.read(context))
        val lines = report.lineSequence().toList()
        assertTrue(report, Regex("""Pin \S+ \(\d+\)""").matches(lines[0]))
        assertEquals("Android 14 (API 34), build ${android.os.Build.DISPLAY}", lines[1])
        assertEquals("${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}", lines[2])
        assertTrue(report, Regex("""process com\.sonnik\.pin, thread "${Regex.escape(thread.name)}", age \d+ s""").matches(lines[3]))
        assertTrue(report, Regex("""locale [a-z]{2}(-[A-Z]{2})?""").matches(lines[4]))
        assertTrue(report, Regex("""\d{4}-\d\d-\d\d \d\d:\d\d:\d\d UTC""").matches(lines[5]))
        assertEquals("", lines[6])
        assertTrue(report, report.contains("java.lang.IllegalStateException: проверка экрана ошибки\n"))
        assertTrue(report, report.contains("Caused by: java.lang.IllegalArgumentException: причина\n"))
    }

    @Test
    fun `отчёт читается и после перезаписи, файла нет — отчёта нет`() {
        assertEquals(null, CrashReport.read(context))
        val first = CrashReport.write(context, Thread.currentThread(), RuntimeException("первое"))
        assertEquals(first, CrashReport.read(context))
        val second = CrashReport.write(context, Thread.currentThread(), RuntimeException("второе"))
        assertEquals(second, CrashReport.read(context))
    }

    @Test
    fun `обработчик пишет отчёт, открывает экран ошибки и передаёт падение прежнему обработчику`() {
        val passed = mutableListOf<Throwable>()
        CrashReport.install(context, Thread.UncaughtExceptionHandler { _, error -> passed += error })
        val thread = Thread.currentThread()
        val error = RuntimeException("падение")
        Thread.getDefaultUncaughtExceptionHandler().uncaughtException(thread, error)

        val screen = shadowOf(context as Application).nextStartedActivity
        assertNotNull("экран ошибки не открыт", screen)
        assertEquals(ComponentName(context, CrashActivity::class.java), screen.component)
        assertTrue("экран открывается не из окна — нужно новое задание", screen.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        val report = CrashReport.read(context)
        assertNotNull(report)
        assertTrue(report!!.contains("java.lang.RuntimeException: падение\n"))
        assertSame("прежнему обработчику — то же падение: он пишет журнал и завершает процесс", error, passed.single())
    }

    @Test
    fun `обработчик ставится один раз — повторная установка не цепляет второй`() {
        CrashReport.install(context)
        val first = Thread.getDefaultUncaughtExceptionHandler()
        assertTrue(first is CrashHandler)
        CrashReport.install(context)
        assertSame(first, Thread.getDefaultUncaughtExceptionHandler())
    }

    @Test
    fun `процесс экрана ошибки узнаётся по имени — в нём приложение не запускается`() {
        assertTrue(CrashReport.isDiagnosticProcess("com.sonnik.pin:crash", "com.sonnik.pin"))
        assertFalse(CrashReport.isDiagnosticProcess("com.sonnik.pin", "com.sonnik.pin"))
        assertFalse(CrashReport.isDiagnosticProcess("com.sonnik.pin:crash", "other.app"))
        assertFalse(CrashReport.isDiagnosticProcess(null, "com.sonnik.pin"))
        assertFalse("в тесте процесс обычный", CrashReport.inDiagnosticProcess(context))
    }

    @Test
    fun `экран ошибки объявлен в своём процессе, одним окном и закрыт от других приложений`() {
        val screen = manifest().substringAfter("""android:name=".CrashActivity"""").substringBefore("/>")
        assertTrue(screen, Regex("""android:process=":crash"""").containsMatchIn(screen))
        assertTrue(screen, Regex("""android:launchMode="singleTask"""").containsMatchIn(screen))
        assertTrue(screen, Regex("""android:taskAffinity="com\.sonnik\.pin\.crash"""").containsMatchIn(screen))
        assertTrue(screen, Regex("""android:exported="false"""").containsMatchIn(screen))
    }

    @Test
    fun `обработчик падений ставится раньше остальных провайдеров`() {
        val first = manifest().substringAfter("<application").substringAfter("<provider").substringBefore('>')
        assertTrue(first, Regex("""android:name="\.CrashGuard"""").containsMatchIn(first))
    }

    @Test
    fun `CrashGuard ставит обработчик при создании — раньше приложения`() {
        Thread.setDefaultUncaughtExceptionHandler(null)
        ContentProviderController.of(CrashGuard()).create(context.packageName)
        assertTrue(Thread.getDefaultUncaughtExceptionHandler() is CrashHandler)
    }
}
