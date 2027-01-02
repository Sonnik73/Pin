package com.sonnik.pin.desktop

import com.sonnik.pin.data.Assignments
import com.sonnik.pin.data.LoadData
import com.sonnik.pin.data.LoadReport
import com.sonnik.pin.data.checkDecade
import com.sonnik.pin.data.toStatEvent
import com.sonnik.pin.engine.Reminders
import com.sonnik.pin.engine.Search
import com.sonnik.pin.engine.SearchFilter
import com.sonnik.pin.engine.SearchItem
import com.sonnik.pin.engine.TaskStatus
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Проверка нагрузкой Pin для Windows: тот же Pin.zip «за пять лет», что и у телефона.
 * Только с PIN_LOAD=1; отчёт — desktop/build/load-report.md.
 */
class LoadTest {
    private val zone = ZoneId.of("Europe/Moscow")
    private val today = LocalDate.of(2026, 11, 12).toEpochDay()
    private val now = 1_794_474_000_000L // 12.11.2026 12:00 МСК

    @Test
    fun `Pin для Windows — пять лет данных`() {
        assumeTrue(System.getenv("PIN_LOAD") == "1")
        val report = LoadReport("Pin для Windows")
        val gen = LoadData.generate(today, now)
        report.line("Данные: ${gen.describe()}")
        val start = PinData(gen.entries, gen.people, gen.lists, gen.journal, emptyMap())

        lateinit var zip: ByteArray
        report.measure("Запись Pin.zip", 20_000) { zip = Edits.toBytes(start, zone) }
        report.line("Pin.zip: ${zip.size / 1024} КБ")
        lateinit var data: PinData
        report.measure("Открытие Pin.zip (чтение и разбор)", 30_000) { data = PinData.read(zip, zone, now) }
        assertEquals(gen.entries.size, data.entries.size)

        // Компьютер не открывали две недели — перенос досчитывается при показе.
        val later = today + 14
        report.measure("Экран «Сегодня»", 3_000) {
            data.board(later)
            data.habitsFor(later)
            data.upcomingEvents(later)
        }
        report.measure("Календарь: месяц (значки, события)", 5_000) {
            data.monthMarks(later - 15, later + 20, later)
            data.monthEvents(later - 15, later + 20)
        }
        report.measure("Календарь: перелистать 12 месяцев", 20_000) {
            for (m in 0 until 12) {
                val from = later + m * 30
                data.monthMarks(from, from + 41, later)
                data.monthEvents(from, from + 41)
            }
        }
        report.measure("Проверка напоминаний (раз в 30 с)", 2_000) {
            Reminders.due(data.openSnapshots(later), now - 30_000, now, zone, 240)
            data.occasionTexts(later)
        }
        // «Люди»: счётчик в каждой строке и список задач каждого человека — из одного прохода по записям (Assignments.Index).
        // До индекса каждая строка перечитывала и разбирала все записи заново.
        report.measure("«Люди»: счётчики строк и списки задач всех людей", 1_000) {
            val index = Assignments.index(data.people, data.entries, later)
            val counts = index.counts()
            data.people.filter { !it.deleted }.sumOf { index.sections(it).size + (counts[it.id] ?: 0) }
        }
        val items = data.entries.map { e -> SearchItem(e.id, e.entryType, e.title, e.body, e.tagList, e.entryPriority, e.entryStatus, e.dueDay ?: e.momentDay, "", e.completedDay, e.updatedAt) }
        report.measure("Поиск: 12 нажатий клавиш", 6_000) {
            val q = "позвонить 42"
            for (i in 1..q.length) Search.filter(items, SearchFilter(query = q.take(i)), later)
        }

        val open = data.entries.first { it.entryStatus == TaskStatus.OPEN && it.id.startsWith("open") }
        var edited = data
        report.measure("Отметить задачу и снять ×20 (в памяти)", 10_000) {
            repeat(10) {
                edited = Edits.setDone(edited, open.id, true, later, now)
                edited = Edits.setDone(edited, open.id, false, later, now)
            }
        }
        report.measure("Отметить привычку ×20 (в памяти)", 10_000) {
            repeat(20) { edited = Edits.toggleHabit(edited, "habit1", later - it, later, now) }
        }
        report.measure("Новая задача ×20 (в памяти)", 10_000) {
            repeat(20) { edited = Edits.create(edited, Draft("Нагрузка $it", day = later), now).first }
        }
        // Одно сохранение: перечитать файл, слить свои правки и записать.
        report.measure("Сохранение правки в Pin.zip (чтение + слияние + запись)", 30_000) {
            val onDisk = PinData.read(zip, zone, now)
            val merged = Edits.merge(edited, onDisk)
            zip = Edits.toBytes(merged, zone)
        }
        report.measure("Сохранение, когда файл не менялся (без чтения)", 30_000) {
            val merged = Edits.merge(Edits.setDone(edited, open.id, true, later, now + 1), data)
            zip = Edits.toBytes(merged, zone)
        }
        report.measure("Повторное открытие после сохранения", 30_000) { data = PinData.read(zip, zone, now) }
        assertEquals(edited.entries.size, data.entries.size)

        report.checkDecade(gen.journal.map { it.toStatEvent() }, today) { start.byId[it]?.tagList.orEmpty() }
        report.write(File("build/load-report.md"))
        report.assertWithinLimits()
    }

    /**
     * Профиль вчетверо больше «пяти лет» — тот же стресс-стенд, на котором одна правка в 31,7 МБ стоила 3,8 с: четыре копии
     * тех же данных, у второй–четвёртой с префиксом «k1»…«k3» id записей, людей и событий журнала (списки общие). Префикс, а не
     * суффикс: одноимённые файлы записей в архиве различают по первым восьми знакам id. Те же дни — вчетверо плотнее.
     */
    private fun stress(now: Long): PinData {
        val gen = LoadData.generate(today, now)
        val copies = 0 until 4
        return PinData(
            entries = copies.flatMap { k -> gen.entries.map { e -> if (k == 0) e else e.copy(id = "k$k${e.id}", personId = e.personId?.let { "k$k$it" }) } },
            people = copies.flatMap { k -> gen.people.map { p -> if (k == 0) p else p.copy(id = "k$k${p.id}") } },
            lists = gen.lists,
            journal = copies.flatMap { k -> gen.journal.map { j -> if (k == 0) j else j.copy(entryId = "k$k${j.entryId}") } },
            blobs = emptyMap(),
        )
    }

    /**
     * Профиль через хранилище целиком ([PinStore]): старт — чтение общего файла и запись копии на компьютере; одна правка —
     * от commit до «записано в файл» и до конца записи копии. Считает упаковки архива (подмена [PinStore.pack]) и записи
     * архива копии ([LocalCopy.zipWrites]): на одну правку должна быть одна упаковка и одна запись копии. Сумма архива в
     * файле и в копии — в отчёт: тот же архив для тех же данных, каким бы путём его ни собирали.
     */
    @Test
    fun `Pin для Windows — одна правка через хранилище (пять лет и стресс-стенд)`() {
        assumeTrue(System.getenv("PIN_LOAD") == "1")
        val report = LoadReport("Pin для Windows: хранилище")
        val gen = LoadData.generate(today, now)
        throughStore(report, "пять лет", PinData(gen.entries, gen.people, gen.lists, gen.journal, emptyMap()), checkArchive = true)
        System.gc()
        throughStore(report, "стресс-стенд", stress(now), checkArchive = false)
        report.write(File("build/load-report-store.md"))
        report.assertWithinLimits()
    }

    private fun throughStore(report: LoadReport, profile: String, start: PinData, checkArchive: Boolean) {
        val later = today + 14
        val root = java.nio.file.Files.createTempDirectory("pin-load-store").toFile()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        try {
            val share = File(root, "share").apply { mkdirs() }
            val file = File(share, "Pin.zip")
            file.writeBytes(Edits.toBytes(start, zone))
            val local = LocalCopy(File(root, "local"))
            var packs = 0
            val store = PinStore(
                scope, zone, local, file.path, rememberPath = {},
                pack = { data, z -> packs++; Edits.toBytes(data, z) },
            )
            var at = System.nanoTime()
            fun spent() = (System.nanoTime() - at) / 1_000_000
            suspend fun waitUntil(what: String, condition: () -> Boolean) {
                repeat(12_000) { if (condition()) return; delay(25) }
                error("не дождались: $what")
            }
            /** Ждёт ли копия записи — по её описанию (маленький файл), не разбирая сам архив. */
            fun copyWaits(): Boolean? = runCatching {
                File(root, "local").listFiles { f -> f.name.endsWith(".properties") }!!.single().inputStream().use { s ->
                    java.util.Properties().apply { load(s) }.getProperty("unsaved") == "true"
                }
            }.getOrNull()
            fun sha(bytes: ByteArray) = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            fun copyZip() = File(root, "local").listFiles { f -> f.name.endsWith(".zip") }!!.single()
            suspend fun measure(what: String, block: suspend () -> Unit) {
                at = System.nanoTime()
                block()
                report.add("$profile: $what", spent(), 600_000)
            }
            runBlocking {
                measure("старт — чтение Pin.zip из общей папки") {
                    store.tick()
                    waitUntil("файл прочитан") { store.loaded?.data != null }
                }
                measure("старт — копия на компьютере") { waitUntil("копия записана") { !store.busy && copyWaits() == false } }
                // Эталон — как писал прежний путь: прочитанные данные, правка, слияние с файлом, упаковка.
                val base = store.loaded!!.data!!
                val open = base.entries.first { it.entryStatus == TaskStatus.OPEN && it.id.startsWith("open") }
                val edited = Edits.setDone(base, open.id, true, later, now)
                report.line("$profile: записей ${edited.entries.size}, событий журнала ${edited.journal.size}; Pin.zip: ${file.length() / 1024} КБ")
                val written = local.zipWrites
                packs = 0
                measure("правка — от commit до «записано в файл»") {
                    assertTrue(store.commit { Edits.setDone(it, open.id, true, later, now) })
                    waitUntil("правка записана в файл") { !store.unsaved }
                }
                measure("правка — от «записано в файл» до конца записи копии") { waitUntil("копия дописана") { !store.busy && copyWaits() == false } }
                val onDisk = file.readBytes()
                val copy = copyZip().readBytes()
                report.line("$profile: на одну правку — упаковок архива: $packs, записей архива копии: ${local.zipWrites - written}; в файле ${onDisk.size / 1024} КБ, в копии ${copy.size / 1024} КБ")
                report.line("$profile: sha256 Pin.zip после правки: ${sha(onDisk)}")
                report.line("$profile: sha256 копии после правки: ${sha(copy)}")
                assertEquals("$profile: повторная упаковка", 1, packs)
                assertEquals("$profile: повторная запись копии", 1, local.zipWrites - written)
                assertTrue("$profile: копия отличается от архива", onDisk.contentEquals(copy))
                if (checkArchive) {
                    val expected = Edits.toBytes(Edits.merge(edited, base), zone)
                    report.line("$profile: sha256 эталона (правило + слияние + упаковка): ${sha(expected)}")
                    assertTrue("в файле — тот же архив, что пишет правило", expected.contentEquals(onDisk))
                }
            }
        } finally {
            scope.cancel()
            root.deleteRecursively()
        }
    }
}
