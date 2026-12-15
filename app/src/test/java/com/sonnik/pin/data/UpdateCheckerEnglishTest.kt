package com.sonnik.pin.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Strings
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Английский интерфейс: сообщения окна обновлений — понятный текст ошибки проверки и неудача загрузки, объяснённая
 * словами (окно показывает её текст). Без сети: берётся неудача, которая случается до всякого соединения. После каждого
 * теста язык возвращается прежний.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UpdateCheckerEnglishTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var was = Lang.RU

    @Before
    fun english() {
        was = Strings.lang
        Strings.setLang(Lang.EN)
    }

    @After
    fun restore() = Strings.setLang(was)

    @Test
    fun `понятный текст ошибки проверки`() {
        val checker = UpdateChecker(context)
        assertEquals("No connection — check your internet connection and try again", checker.describeFailure(java.io.IOException("refused")))
        assertEquals("No connection — check your internet connection and try again", checker.describeFailure(java.net.UnknownHostException("api.github.com")))
        assertEquals("GitHub gave an unexpected answer — try again later", checker.describeFailure(org.json.JSONException("Expected a value")))
        assertEquals("Couldn't check for updates", checker.describeFailure(IllegalStateException()))
        assertEquals("Couldn't check for updates", checker.describeFailure(RuntimeException(" ")))
    }

    @Test
    fun `неудача загрузки — объяснена словами на языке интерфейса`() {
        val checker = UpdateChecker(context)
        // В выпуске нет файла для телефона: проверщик говорит об этом сам, до всякого соединения.
        val failure = runCatching { runBlocking { checker.download(ReleaseInfo("v9.9", "", apkUrl = null, notes = "")) } }.exceptionOrNull()
        assertTrue("ожидалось «не найдено»", failure is java.io.FileNotFoundException)
        // Тип — метка для окна обновления: оно показывает этот текст, а не свою догадку (в английском тексте нет кириллицы).
        assertTrue(failure is UpdateChecker.Explained)
        assertEquals("the release has no file for the phone", failure!!.message)
        assertFalse(failure.message!!.any { it in '\u0400'..'\u04FF' })
        // Скачивания не было — ничего не ждёт установки.
        assertNull(checker.pendingVersion)
        assertNull(checker.wantedPending())
    }

    @Test
    fun `по-русски — тот же текст, что и прежде`() {
        Strings.setLang(Lang.RU)
        val checker = UpdateChecker(context)
        assertEquals("Нет связи — проверьте интернет и попробуйте ещё раз", checker.describeFailure(java.io.IOException("refused")))
        assertEquals("GitHub ответил неожиданно — попробуйте позже", checker.describeFailure(org.json.JSONException("x")))
        assertEquals("Не получилось проверить обновления", checker.describeFailure(IllegalStateException()))
        val failure = runCatching { runBlocking { checker.download(ReleaseInfo("v9.9", "", apkUrl = null, notes = "")) } }.exceptionOrNull()
        assertEquals("у выпуска нет файла для телефона", failure!!.message)
        assertTrue(failure is java.io.FileNotFoundException)
        assertTrue(failure is UpdateChecker.Explained)
    }
}
