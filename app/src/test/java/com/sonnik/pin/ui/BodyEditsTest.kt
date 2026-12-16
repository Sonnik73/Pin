package com.sonnik.pin.ui

import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.Markdown
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Отметка пунктов прямо в строке задачи на настоящей модели окна и хранилище: быстрые тапы подряд не затирают друг друга. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BodyEditsTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()
    private val repo get() = app.repository
    private val body = "- [ ] Молоко\n- [ ] Хлеб\n- [ ] Сыр"

    @Before
    fun quietStart() {
        app.updates.enabled = false
    }

    private fun bodyOf(id: String): String? = runBlocking { repo.get(id)?.body }

    /** Тело без моментов отметки — каким его считает экран, переворачивая галочки ([Markdown.toggleTask]). */
    private fun bareOf(id: String): String? = bodyOf(id)?.let(Markdown::withoutDoneMarks)

    /** Сколько строк тела несут момент отметки. */
    private fun marksOf(body: String?): Int = body.orEmpty().count { it == '✅' }

    /** Экран подписан на данные — снимок, от которого он считает новое тело, у модели есть. */
    private fun subscribed(vm: PinViewModel) = CoroutineScope(Dispatchers.Unconfined).launch { vm.ui.collect { } }

    /** Тело, каким его видит экран (снимок `ui`). */
    private fun seenBody(vm: PinViewModel, id: String): String? = vm.ui.value?.entries?.get(id)?.body

    @Test
    fun `два быстрых тапа по разным галочкам — отмечены обе`() {
        val id = runBlocking { repo.create(TaskDraft("Купить", body = body, day = repo.logicalDay().today())) }
        val vm = PinViewModel(app)
        val screen = subscribed(vm)
        try {
            awaitMain("снимок загружен") { vm.ui.value?.entries?.get(id)?.body == body }
            // Пока база не ответила, экран считает оба новых тела от одного старого снимка.
            vm.setBody(id, Markdown.toggleTask(body, 0))
            vm.setBody(id, Markdown.toggleTask(body, 1))
            awaitMain("обе галочки в базе") { bareOf(id) == "- [x] Молоко\n- [x] Хлеб\n- [ ] Сыр" }
            // Каждая отмеченная строка — со своим моментом отметки.
            assertEquals(2, marksOf(bodyOf(id)))
        } finally {
            screen.cancel()
        }
    }

    @Test
    fun `три тапа подряд, последний — снятие первой галочки`() {
        val id = runBlocking { repo.create(TaskDraft("Купить", body = body, day = repo.logicalDay().today())) }
        val vm = PinViewModel(app)
        val screen = subscribed(vm)
        try {
            awaitMain("снимок загружен") { vm.ui.value?.entries?.get(id)?.body == body }
            val first = Markdown.toggleTask(body, 0)
            vm.setBody(id, first)
            // Экран уже перерисовался с первой галочкой — дальше считает от fresh-снимка.
            awaitMain("первая галочка в базе") { bareOf(id) == first }
            awaitMain("экран увидел первую") { seenBody(vm, id)?.let(Markdown::withoutDoneMarks) == first }
            val seen = seenBody(vm, id)!!
            vm.setBody(id, Markdown.toggleTask(seen, 1))
            vm.setBody(id, Markdown.toggleTask(seen, 0))
            awaitMain("итог в базе") { bareOf(id) == "- [ ] Молоко\n- [x] Хлеб\n- [ ] Сыр" }
            // Момент остался у отмеченной строки, у снятой его нет.
            assertEquals(1, marksOf(bodyOf(id)))
        } finally {
            screen.cancel()
        }
    }

    @Test
    fun `обычная правка описания пишется целиком`() {
        val id = runBlocking { repo.create(TaskDraft("Купить", body = body, day = repo.logicalDay().today())) }
        val vm = PinViewModel(app)
        val screen = subscribed(vm)
        try {
            awaitMain("снимок загружен") { vm.ui.value?.entries?.get(id)?.body == body }
            // Не галочка, а текст: базу не ищем — как раньше, целиком.
            vm.setBody(id, "- [ ] Молоко\n- [ ] Батон\n- [ ] Сыр")
            awaitMain("текст в базе") { bodyOf(id) == "- [ ] Молоко\n- [ ] Батон\n- [ ] Сыр" }
        } finally {
            screen.cancel()
        }
    }
}
