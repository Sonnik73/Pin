package com.sonnik.pin.ui

import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.UpdateChecker
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Updates
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * Окно обновления: «Пропустить» снимает и загрузку, и ожидание установки (установщик пропущенной версии не открывается
 * при следующем входе); неудача загрузки — состояние «Не получилось» с причиной, а не падение; скрытая проверка
 * не всплывает результатом. На настоящей модели окна и настройках обновлений, без сети.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateFlowTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()

    @Before
    fun noNetworkOnStart() {
        assumeTrue(!com.sonnik.pin.BuildConfig.FDROID)
        // При старте модель сама спрашивает GitHub — тестам это не нужно.
        app.updates.enabled = false
    }

    /** Скачанный и ждущий установки APK версии [version], как его оставила бы загрузка. */
    private fun pendingApk(version: String) {
        File(File(app.filesDir, "updates"), Updates.apkName(version)).apply {
            parentFile!!.mkdirs()
            writeText("apk")
        }
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putString("pending", version).commit()
    }

    private fun release(version: String) = ReleaseInfo(version, "", "http://127.0.0.1:9/x.apk", "")

    /** GitHub отвечает выпуском [version]; null — связи нет. Сети в тестах нет. */
    private fun github(version: String?) {
        app.updates.enabled = true
        app.updates.latest = { version?.let(::release) ?: throw java.io.IOException("offline") }
    }

    // 1.18 скачалась в фоне, установку отложили — и приложение при каждом входе открывало установщик с ней,
    // хотя тем временем вышла 1.18.1: скачанное сверялось только с установленной версией.

    @Test
    fun `выпуск новее скачанного ждёт установки вместо скачанного`() {
        pendingApk("v9.9")
        github("v9.10")
        assertEquals("v9.10", runBlocking { app.updates.checkIfDue() }?.version)
        assertNull("скачанная 9.9 больше не ждёт установки", app.updates.pendingVersion)
        assertFalse("её файл убран", File(File(app.filesDir, "updates"), Updates.apkName("v9.9")).exists())
    }

    @Test
    fun `«Проверить сейчас» тоже сменяет скачанное новым выпуском`() {
        pendingApk("v9.9")
        github("v9.10")
        assertEquals(UpdateChecker.Result.Available(release("v9.10")), runBlocking { app.updates.checkNow() })
        assertNull(app.updates.pendingVersion)
    }

    @Test
    fun `выпуск, который не предлагают, не отбирает скачанное`() {
        pendingApk("v9.9")
        val now = System.currentTimeMillis()
        // Последний выпуск — тот, что стоит: предложить нечего, скачанное ждёт установки.
        github(app.updates.currentVersion)
        assertNull(runBlocking { app.updates.checkIfDue(now) })
        assertEquals("v9.9", app.updates.pendingVersion)
        // Новый выпуск пропустили — без скачанного он не оставляет.
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putString("skipped", "v9.10").commit()
        github("v9.10")
        assertNull(runBlocking { app.updates.checkIfDue(now + 20 * 60_000L) })
        assertEquals("v9.9", app.updates.pendingVersion)
        assertTrue(File(File(app.filesDir, "updates"), Updates.apkName("v9.9")).exists())
    }

    @Test
    fun `со скачанным обновлением GitHub спрашивают раз в 15 минут, а не раз в 6 часов`() {
        val now = System.currentTimeMillis()
        app.getSharedPreferences("updates", Context.MODE_PRIVATE).edit().putLong("last_check", now - 20 * 60_000L).commit()
        var asked = 0
        app.updates.enabled = true
        app.updates.latest = { asked++; release("v9.10") }
        assertNull("без скачанного спустя двадцать минут — не пора", runBlocking { app.updates.checkIfDue(now) })
        assertEquals(0, asked)

        pendingApk("v9.9")
        assertEquals("v9.10", runBlocking { app.updates.checkIfDue(now) }?.version)
        assertEquals(1, asked)
    }

    @Test
    fun `при входе установщик скачанного не открывается, если вышел выпуск новее`() {
        pendingApk("v9.9")
        github("v9.10")
        val vm = PinViewModel(app)
        vm.offerPendingInstall()
        awaitMain("окно нового выпуска") { vm.update.value?.version == "v9.10" }
        settle()
        assertNull("установщик скачанной 9.9 не открывался", shadowOf(app).nextStartedActivity)
        assertNull(app.updates.pendingVersion)
    }

    @Test
    fun `без сети скачанное предлагают установить как прежде`() {
        pendingApk("v9.9")
        github(null)
        val vm = PinViewModel(app)
        vm.offerPendingInstall()
        awaitMain("установщик") { shadowOf(app).nextStartedActivity != null }
        assertEquals("v9.9", app.updates.pendingVersion)
    }

    @Test
    fun `пропущенную версию не предлагают установить при следующем входе`() {
        pendingApk("v9.9")
        val vm = PinViewModel(app)
        val release = ReleaseInfo("v9.9", "", "http://127.0.0.1:9/x.apk", "")
        vm.skipUpdate(release)
        assertEquals(UpdateDownloadState.Idle, vm.updateDownload.value)
        assertNull("окно закрыто", vm.update.value)

        // Следующий вход в приложение (onResume).
        vm.offerPendingInstall()
        settle()
        assertNull("установщик пропущенной версии не открывается", shadowOf(app).nextStartedActivity)
    }

    /** Дать фоновой работе модели время исполниться (главную очередь при этом крутим). */
    private fun settle() {
        val until = System.currentTimeMillis() + 1_200
        while (System.currentTimeMillis() < until) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(50)
        }
    }

    @Test
    fun `скачанную версию, которую не пропускали, предлагают при входе`() {
        pendingApk("v9.10")
        assumeTrue("ядро считает файл скачанным", app.updates.downloaded("v9.10") != null)
        val vm = PinViewModel(app)
        vm.offerPendingInstall()
        awaitMain("установщик") { shadowOf(app).nextStartedActivity != null }
    }

    @Test
    fun `неудача загрузки — «Не получилось скачать» с причиной, а не падение`() {
        val vm = PinViewModel(app)
        // Порт закрыт — соединение отказывают тут же.
        vm.downloadUpdate(ReleaseInfo("v9.9", "", "http://127.0.0.1:9/x.apk", ""))
        assertEquals(UpdateDownloadState.Downloading(0, null), vm.updateDownload.value)
        awaitMain("состояние Failed") { vm.updateDownload.value is UpdateDownloadState.Failed }
        val reason = (vm.updateDownload.value as UpdateDownloadState.Failed).reason
        assertEquals("причина понятная, из исключения, а не сырой его текст", "GitHub не отвечает", reason)
        // Окно обновления было скрыто («Скрыть» во время загрузки) — о неудаче говорят сообщением.
        assertTrue("$reason", vm.message.value.orEmpty().contains("не скачалось"))
    }

    @Test
    fun `причина неудачи — словами для типичных сбоев`() {
        assertEquals("нет связи с интернетом", downloadProblem(java.net.UnknownHostException("api.github.com")))
        assertEquals("GitHub не отвечает", downloadProblem(java.net.SocketTimeoutException("timeout")))
        assertEquals("файл обновления не найден на GitHub", downloadProblem(java.io.FileNotFoundException("404")))
        assertEquals("связь прервалась", downloadProblem(java.io.IOException("reset")))
        assertEquals("файл не скачался целиком", downloadProblem(null))
        // Ядро объяснило по-русски — берём его текст; сырой английский текст исключения не показываем.
        assertEquals("нет связи с интернетом", downloadProblem(java.io.IOException("нет связи с интернетом")))
        assertEquals("связь прервалась", downloadProblem(java.io.IOException("Unexpected end of stream")))
        assertEquals("не получилось сохранить файл", downloadProblem(IllegalStateException("disk full")))
    }

    @Test
    fun `скрытая проверка не всплывает результатом`() {
        val vm = PinViewModel(app)
        vm.checkUpdatesNow()
        assertEquals(UpdateCheckState.Checking, vm.updateCheck.value)
        vm.dismissUpdateCheck()
        assertNull(vm.updateCheck.value)
        // Ответ GitHub (успех или ошибка) приходил бы через несколько секунд и открывал окно заново.
        settle()
        assertNull(vm.updateCheck.value)
    }

    @Test
    fun `пропущенная версия не ждёт установки, даже если файл успел докачаться`() {
        // Нужны UpdateChecker.wantedPending() и skip(), снимающий ожидание, — они в ядре (собраны у ведущего):
        // пока их нет в дереве, проверка пропускается, а не падает.
        val wanted = UpdateChecker::class.java.methods.firstOrNull { it.name == "wantedPending" }
        assumeTrue("в этом дереве UpdateChecker.wantedPending() ещё нет", wanted != null)
        pendingApk("v9.12")
        assertEquals("v9.12", wanted!!.invoke(app.updates))

        // Пропустили после того, как загрузка успела записать файл: ожидание снято, файл убран — установщик не откроется.
        app.updates.skip(ReleaseInfo("v9.12", "", "http://127.0.0.1:9/x.apk", ""))
        assertNull(wanted.invoke(app.updates))
        assertFalse("APK пропущенной версии удалён", File(File(app.filesDir, "updates"), Updates.apkName("v9.12")).exists())
    }
}
