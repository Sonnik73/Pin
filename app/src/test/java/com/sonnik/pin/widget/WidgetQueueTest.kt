package com.sonnik.pin.widget

import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Очередь рисования виджетов — без устройства: подаём работы и смотрим порядок, число одновременных и отчёт об ошибке. */
class WidgetQueueTest {
    private val errors = ArrayList<Exception>()
    private val queue = WidgetQueue(Dispatchers.Default) { errors += it }

    @Test
    fun `работы идут по одной и в порядке подачи — быстрые щелчки не теряются и не гоняются`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val all = CompletableDeferred<Unit>()
        val order = ArrayList<Int>()
        val running = AtomicInteger()
        val overlaps = AtomicInteger()
        var finished = 0
        repeat(5) { i ->
            queue.post(finish = { if (++finished == 5) all.complete(Unit) }) {
                if (running.incrementAndGet() > 1) overlaps.incrementAndGet()
                try {
                    order += i
                    // Первая — как месяц с запросом к базе: подвисает в ожидании, и очередь при этом держит.
                    if (i == 0) {
                        started.complete(Unit)
                        gate.await()
                    }
                } finally {
                    running.decrementAndGet()
                }
            }
        }
        started.await()
        assertEquals("долгая работа держит очередь", listOf(0), order)
        assertEquals("броадкасты ждут своей работы", 0, finished)
        gate.complete(Unit)
        all.await()
        assertEquals("по порядку подачи, ни одна не потеряна", listOf(0, 1, 2, 3, 4), order)
        assertEquals("по одной за раз", 0, overlaps.get())
        assertEquals("каждый броадкаст отпущен", 5, finished)
    }

    @Test
    fun `ошибка рисунка не мешает остальным, отпускает броадкаст и попадает в журнал`() = runBlocking {
        val all = CompletableDeferred<Unit>()
        val order = ArrayList<Int>()
        var finished = 0
        fun done() {
            if (++finished == 3) all.complete(Unit)
        }
        queue.post(::done) {
            order += 1
            error("рисование упало")
        }
        queue.post(::done) { order += 2 }
        queue.post(::done) { order += 3 }
        all.await()
        assertEquals(listOf(1, 2, 3), order)
        assertEquals(1, errors.size)
        assertEquals("рисование упало", errors.single().message)
    }

    @Test
    fun `перерисовка из приложения ждёт своей очереди`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val order = ArrayList<String>()
        queue.post({}) {
            started.complete(Unit)
            gate.await()
            order += "щелчок"
        }
        started.await()
        val fromApp = async { queue.draw { order += "правка данных" } }
        gate.complete(Unit)
        fromApp.await()
        assertEquals(listOf("щелчок", "правка данных"), order)
    }
}
