package com.sonnik.pin

import android.app.Activity
import android.app.Application
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.io.File

/** Экран ошибки после падения: показывает отчёт, копирует и отправляет его, открывает приложение заново. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class CrashActivityTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun report() {
        CrashReport.resetForTests()
        File(context.cacheDir, "crash").deleteRecursively()
        CrashReport.write(context, Thread.currentThread(), RuntimeException("ошибка из теста"))
    }

    @After
    fun clean() {
        CrashReport.resetForTests()
    }

    private fun open(): Screen = Screen(Robolectric.buildActivity(CrashActivity::class.java).setup())

    private class Screen(val controller: ActivityController<CrashActivity>) {
        val activity: CrashActivity get() = controller.get()
        val shown: String get() = activity.findViewById<TextView>(R.id.crash_report).text.toString()
        fun click(id: Int) = activity.findViewById<Button>(id).performClick()
    }

    @Test
    fun `экран показывает отчёт последнего падения`() {
        val screen = open()
        assertEquals(CrashReport.read(context), screen.shown)
        assertTrue(screen.shown.contains("java.lang.RuntimeException: ошибка из теста"))
        assertEquals(context.getString(R.string.crash_title), screen.activity.title.toString())
    }

    @Test
    fun `показанный отчёт больше не встречает следующее открытие приложения`() {
        File(context.cacheDir, "crash").deleteRecursively()
        CrashReport.install(context, Thread.UncaughtExceptionHandler { _, _ -> })
        CrashReport.write(context, Thread.currentThread(), RuntimeException("до окна"))
        assertTrue(CrashReport.unshownCrash(context))
        open()
        assertFalse(CrashReport.unshownCrash(context))
    }

    @Test
    fun `без отчёта экран говорит об этом`() {
        File(context.cacheDir, "crash").deleteRecursively()
        assertEquals(context.getString(R.string.crash_no_report), open().shown)
    }

    @Test
    fun `«Скопировать» кладёт отчёт в буфер обмена и подтверждает`() {
        val screen = open()
        screen.click(R.id.crash_copy)
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertNotNull(clip)
        assertEquals(screen.shown, clip!!.getItemAt(0).text.toString())
        assertEquals(context.getString(R.string.crash_copied), ShadowToast.getTextOfLatestToast())
    }

    @Test
    @Suppress("DEPRECATION") // типизированного получения вложенного намерения до Android 13 нет
    fun `«Отправить» отдаёт отчёт системному окну «Поделиться»`() {
        val screen = open()
        screen.click(R.id.crash_send)
        val chooser = shadowOf(context as Application).nextStartedActivity
        assertNotNull(chooser)
        assertEquals(Intent.ACTION_CHOOSER, chooser!!.action)
        val share = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        assertNotNull(share)
        assertEquals(Intent.ACTION_SEND, share!!.action)
        assertEquals("text/plain", share.type)
        assertEquals(context.getString(R.string.crash_send_subject), share.getStringExtra(Intent.EXTRA_SUBJECT))
        assertEquals(screen.shown, share.getStringExtra(Intent.EXTRA_TEXT))
        assertFalse("экран остаётся — после отправки можно досмотреть отчёт", screen.activity.isFinishing)
    }

    @Test
    fun `«Открыть заново» запускает приложение начисто и закрывает экран`() {
        val screen = open()
        screen.click(R.id.crash_restart)
        val launch = shadowOf(context as Application).nextStartedActivity
        assertNotNull(launch)
        assertEquals(Intent.ACTION_MAIN, launch!!.action)
        assertTrue(launch.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
        assertTrue("окно, при котором упало, не восстанавливается", launch.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK != 0)
        assertTrue(screen.activity.isFinishing)
    }

    @Test
    fun `«Закрыть» закрывает экран`() {
        val screen = open()
        screen.click(R.id.crash_close)
        assertTrue(screen.activity.isFinishing)
    }

    @Test
    fun `новое падение приходит в открытое окно — окно одно на все падения`() {
        val screen = open()
        CrashReport.write(context, Thread.currentThread(), RuntimeException("второе падение"))
        screen.controller.newIntent(Intent(context, CrashActivity::class.java))
        assertTrue(screen.shown.contains("java.lang.RuntimeException: второе падение"))
        assertEquals(CrashReport.read(context), screen.shown)
    }

    @Test
    fun `окно от края до края — прокрутка отступает от системных панелей, конец отчёта виден над панелью навигации`() {
        // Android 15 рисует окно от края до края: без отступа последняя строка отчёта уходила под панель навигации.
        val root = open().activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0) as android.view.ViewGroup
        val content = root.getChildAt(0)
        val padding = intArrayOf(content.paddingLeft, content.paddingTop, content.paddingRight, content.paddingBottom)
        val bars = android.view.WindowInsets.Builder()
            .setInsets(android.view.WindowInsets.Type.systemBars(), android.graphics.Insets.of(0, 60, 0, 130))
            .build()
        root.dispatchApplyWindowInsets(bars)
        assertEquals(60, root.paddingTop)
        assertEquals(130, root.paddingBottom)
        assertTrue("содержимое от системных панелей не отступает — отступ сделан прокруткой", content.paddingLeft == padding[0] && content.paddingTop == padding[1] && content.paddingBottom == padding[3])
    }
}
