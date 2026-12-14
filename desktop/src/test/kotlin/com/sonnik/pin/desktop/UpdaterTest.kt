package com.sonnik.pin.desktop

import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/** Обновление самой собой: где взять установщик, как его сверить с GitHub, когда можно перезапускать программу и что об этом сказать. */
class UpdaterTest {
    private val root = java.nio.file.Files.createTempDirectory("pin-update").toFile()
    private val local = File(root, "local")
    private val shared = File(root, "shared").apply { mkdirs() }

    /** «Установщик» и его сумма — как их прислал бы GitHub. */
    private val body = "installer of version 1.06".toByteArray()
    private val digest = "sha256:" + sha256(body)

    @Before
    fun prepare() {
        local.mkdirs()
        shared.mkdirs()
    }

    @After
    fun cleanup() {
        root.deleteRecursively()
    }

    /** Сценарий обновления так, как его читает программа. */
    private fun script(): String = javaClass.getResourceAsStream("/update.ps1")?.use { it.readBytes().toString(Charsets.US_ASCII) }
        ?: throw AssertionError("сценарий update.ps1 не найден в ресурсах программы")

    /** Качалка для теста: пишет [bytes] и считает, сколько раз её звали. */
    private class FakeDownload(private val bytes: ByteArray) {
        var asked = 0
        suspend fun go(target: File, onBytes: (Long) -> Unit): Boolean {
            asked++
            target.writeBytes(bytes)
            onBytes(bytes.size.toLong())
            return true
        }
    }

    private fun names(dir: File): Set<String> = dir.listFiles()?.map { it.name }?.toSet() ?: emptySet()

    @Test
    fun `имя установщика — как файл выпуска на GitHub`() {
        val files = UpdateFiles(local, null)
        assertEquals("Pin-1.06.msi", files.name("v1.06"))
        assertEquals("1.06", files.digits("v1.06"))
        assertEquals("1.06", files.versionOf(File("Pin-1.06.msi")))
        assertNull("полускачанный файл — не установщик", files.versionOf(File("Pin-1.06.msi.123.part")))
        assertNull("чужой файл", files.versionOf(File("заметки.msi")))
        assertEquals("64 знака суммы", 64, files.digestOf(digest)!!.length)
        assertNull("без суммы верить нечему", files.digestOf(null))
        assertNull("не сумма", files.digestOf("sha256:abc"))
        assertEquals(files.digestOf(digest), files.digestOf(digest.uppercase()))
    }

    @Test
    fun `нет нигде — качает, сверяет и делится с общей папкой`() = runBlocking {
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.INTERNET, got.source)
        assertEquals(1, download.asked)
        assertTrue("сумма сошлась — файл тот самый", got.file.readBytes().contentEquals(body))
        assertEquals(File(local, "Pin-1.06.msi"), got.file)
        assertTrue("копия в общей папке — для остальных компьютеров", File(shared, "Pin-1.06.msi").isFile)
        assertEquals("временного файла не осталось", setOf("Pin-1.06.msi"), names(local))
    }

    @Test
    fun `свой установщик берётся без новой загрузки`() = runBlocking {
        local.mkdirs()
        File(local, "Pin-1.06.msi").writeBytes(body)
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.THIS_PC, got.source)
        assertEquals(0, download.asked)
    }

    @Test
    fun `свой установщик испорчен — берёт из общей папки`() = runBlocking {
        local.mkdirs()
        File(local, "Pin-1.06.msi").writeBytes("bit rot".toByteArray())
        File(shared, "Pin-1.06.msi").writeBytes(body)
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.SHARED_FOLDER, got.source)
        assertEquals("0 загрузок: сосед уже скачал", 0, download.asked)
        assertTrue("у себя лежит свереная копия", File(local, "Pin-1.06.msi").readBytes().contentEquals(body))
    }

    @Test
    fun `из общей папки — без интернета`() = runBlocking {
        File(shared, "Pin-1.06.msi").writeBytes(body)
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.SHARED_FOLDER, got.source)
        assertEquals(0, download.asked)
        assertTrue(File(local, "Pin-1.06.msi").isFile)
        assertEquals("одна копия в общей папке", setOf("Pin-1.06.msi"), names(shared))
    }

    @Test
    fun `испорченный файл в общей папке не берётся — качает сам и заменяет его`() = runBlocking {
        File(shared, "Pin-1.06.msi").writeBytes("half of the file".toByteArray())
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.INTERNET, got.source)
        assertEquals(1, download.asked)
        assertTrue("соседям остался целый файл", File(shared, "Pin-1.06.msi").readBytes().contentEquals(body))
    }

    @Test
    fun `без суммы файл не берут и не качают`() = runBlocking {
        local.mkdirs()
        File(local, "Pin-1.06.msi").writeBytes(body)
        File(shared, "Pin-1.06.msi").writeBytes(body)
        val download = FakeDownload(body)
        assertNull(UpdateFiles(local, shared).obtain("v1.06", null) { target, onBytes -> download.go(target, onBytes) })
        assertNull(UpdateFiles(local, shared).obtain("v1.06", "   ") { target, onBytes -> download.go(target, onBytes) })
        assertEquals(0, download.asked)
    }

    @Test
    fun `скачанное не сошлось с суммой — ничего не осталось`() = runBlocking {
        val download = FakeDownload("truncated".toByteArray())
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }
        assertNull(got)
        assertEquals("испорченного файла у себя нет", emptySet<String>(), names(local))
        assertEquals("испорченное соседям не отдаём", emptySet<String>(), names(shared))
    }

    @Test
    fun `загрузка сорвалась — пробуют в следующий раз`() = runBlocking {
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, _ ->
            target.writeBytes("x".toByteArray())
            false
        }
        assertNull(got)
        assertEquals(emptySet<String>(), names(local))
    }

    @Test
    fun `новая версия в общей папке заменяет прежнюю`() = runBlocking {
        val old = File(shared, "Pin-1.05.msi").apply { writeBytes("old".toByteArray()) }
        val broken = File(shared, "Pin-1.05.msi.4321.part").apply {
            writeBytes("x".toByteArray())
            setLastModified(System.currentTimeMillis() - 2 * 60 * 60_000)
        }
        val notes = File(shared, "заметки.txt").apply { writeText("не трогать") }
        val download = FakeDownload(body)
        UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }
        assertFalse("прошлая версия убрана", old.exists())
        assertFalse("чья-то оборванная копия убрана", broken.exists())
        assertTrue("посторонний файл на месте", notes.exists())
        assertEquals(setOf("Pin-1.06.msi", "заметки.txt"), names(shared))
    }

    @Test
    fun `общая папка недоступна — установщик всё равно у себя`() = runBlocking {
        val nowhere = File(root, "no-such-folder/deeper")
        val download = FakeDownload(body)
        val got = UpdateFiles(local, nowhere).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.INTERNET, got.source)
        assertTrue(got.file.isFile)
    }

    @Test
    fun `позже выбрали общую папку — готовый установщик делится`() {
        local.mkdirs()
        File(local, "Pin-1.06.msi").writeBytes(body)
        val installer = UpdateFiles.Installer("v1.06", File(local, "Pin-1.06.msi"), UpdateFiles(local, null).digestOf(digest)!!, UpdateSource.THIS_PC)
        UpdateFiles(local, shared).share(installer)
        assertTrue(File(shared, "Pin-1.06.msi").isFile)
    }

    @Test
    fun `сосед обновился — видно по общей папке`() {
        val files = UpdateFiles(local, shared)
        assertFalse("папка пуста", files.sharedHasNewer("1.05"))
        File(shared, "Pin-1.05.msi").writeText("same")
        assertFalse("та же версия", files.sharedHasNewer("1.05"))
        File(shared, "Pin-1.06.msi").writeText("newer")
        assertTrue(files.sharedHasNewer("1.05"))
        assertFalse("без общей папки соседей нет", UpdateFiles(local, null).sharedHasNewer("1.05"))
    }

    @Test
    fun `наведение порядка у себя`() {
        local.mkdirs()
        val old = File(local, "Pin-1.05.msi").apply { writeText("старше, чем стоит") }
        val same = File(local, "Pin-1.06.msi").apply { writeText("эта версия и стоит") }
        val waiting = File(local, "Pin-1.07.msi").apply { writeText("ждёт установки") }
        val stale = File(local, "Pin-1.07.msi.part").apply {
            writeText("оборванная загрузка")
            setLastModified(System.currentTimeMillis() - 2 * 60 * 60_000)
        }
        val fresh = File(local, "Pin-1.07.msi.part.new").apply { writeText("свежая") }
        val notes = File(local, "pending.properties").apply { writeText("version=1.07") }
        UpdateFiles(local, shared).prune("1.06")
        assertFalse(old.exists())
        assertFalse(same.exists())
        assertTrue(waiting.exists())
        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertTrue(notes.exists())
    }

    @Test
    fun `пропущенную версию убирают из своих`() {
        local.mkdirs()
        val skipped = File(local, "Pin-1.06.msi").apply { writeText("пропустили") }
        val other = File(local, "Pin-1.07.msi").apply { writeText("другая") }
        UpdateFiles(local, shared).remove("v1.06")
        assertFalse(skipped.exists())
        assertTrue(other.exists())
    }

    @Test
    fun `спокойный момент — только когда никто не работает`() {
        fun quiet(visible: Boolean = false, unsaved: Boolean = false, editing: Boolean = false, reviewing: Boolean = false, focusing: Boolean = false, typing: Boolean = false) =
            canAutoUpdate(visible, unsaved, editing, reviewing, focusing, typing)
        assertTrue("окно в трее, всё записано", quiet())
        assertFalse("окно открыто", quiet(visible = true))
        assertFalse("есть несохранённые правки", quiet(unsaved = true))
        assertFalse("открыто окно правки", quiet(editing = true))
        assertFalse("открыт разбор", quiet(reviewing = true))
        assertFalse("идёт фокус-таймер", quiet(focusing = true))
        assertFalse("набрана строка быстрого добавления", quiet(typing = true))
    }

    @Test
    fun `сколько скачано — obtain передаёт дальше, а не обрывает`() = runBlocking {
        val seen = ArrayList<Long>()
        val got = UpdateFiles(local, shared).obtain("v1.06", digest, onProgress = { seen += it }) { target, onBytes ->
            target.writeBytes(body)
            onBytes(5)
            onBytes(body.size.toLong())
            true
        }!!
        assertEquals(UpdateSource.INTERNET, got.source)
        assertEquals("каждый отчёт качалки дошёл", listOf(5L, body.size.toLong()), seen)
    }

    @Test
    fun `напоминания переживают обновление`() {
        val file = File(root, "alerts.properties")
        val onScreen = Alert("Pin — пора", "Позвонить врачу", "t1", Alert.Kind.TASK)
        val info = Alert("Pin — сводка", "Сегодня 3 задачи")
        val snoozed = Alert("Pin — привычка", "Зарядка", "h1", Alert.Kind.HABIT)
        // Со срезом записи: пережив обновление, карточка так же уступает отметке, поставленной за это время.
        val stamped = Alert("Pin — пора", "Отчёт", "t2", Alert.Kind.TASK, Alert.Stamp(1_780_000_000_000, 20_000, 19_998))
        val habit = Alert("Pin — привычка", "Зарядка", "h2", Alert.Kind.HABIT, Alert.Stamp(1_780_000_000_001, 20_000, null))
        // Со источником: пережив обновление, сообщение так же уступит данным, из которых вышло другое.
        val sourced = Alert("Pin — повод", "Подарок ещё не куплен", null, Alert.Kind.INFO, null, Alert.Source.OCCASION, 20_001)
        Updater.writeAlerts(file, listOf(Alerts.Pending(onScreen, 0L), Alerts.Pending(info, 0L), Alerts.Pending(snoozed, 1_790_000_000_000), Alerts.Pending(stamped, 0L), Alerts.Pending(habit, 5L), Alerts.Pending(sourced, 0L)))
        val back = Updater.readAlerts(file)
        assertEquals(listOf(onScreen, info, snoozed, stamped, habit, sourced), back.map { it.alert })
        assertEquals(listOf(0L, 0L, 1_790_000_000_000, 0L, 5L, 0L), back.map { it.dueAt })
        // Карточка «в кавычках», с переводами строк и знаком = — свойства всё это переносят как есть.
        val tricky = Alert("Pin = \"итог\"\nвторая строка", "текст\nс = знаком", null, Alert.Kind.TASK)
        Updater.writeAlerts(file, listOf(Alerts.Pending(tricky, 5L)))
        assertEquals(tricky, Updater.readAlerts(file).single().alert)
    }

    @Test
    fun `карточки возвращаются на экран и в очередь`() {
        val onScreen = Alert("Pin — пора", "Позвонить врачу", "t1", Alert.Kind.TASK)
        val snoozed = Alert("Pin — привычка", "Зарядка", "h1", Alert.Kind.HABIT)
        try {
            Alerts.items.clear()
            Alerts.putBack(listOf(Alerts.Pending(onScreen, 0L), Alerts.Pending(snoozed, Long.MAX_VALUE)))
            assertEquals("было на экране — вернулось на экран", listOf(onScreen), Alerts.items.toList())
            // Отложенная — в очереди: время ещё не пришло, на экран её не выдают, а ближайшее время — её.
            assertEquals(Alerts.Pending(snoozed, Long.MAX_VALUE), Alerts.pending().last())
            assertTrue(Alerts.dueSnoozed(Long.MAX_VALUE - 1).isEmpty())
            assertEquals(listOf(snoozed), Alerts.dueSnoozed(Long.MAX_VALUE))
        } finally {
            Alerts.items.clear()
        }
    }

    @Test
    fun `общая папка по умолчанию — папка файла с задачами, если она в сети`() {
        val nas = "\\\\nas\\family\\Pin"
        assertEquals(File(nas), UpdatePrefs.resolveFolder(null, "$nas\\Pin.zip"))
        assertNull("Pin.zip на этом компьютере — делиться не с кем", UpdatePrefs.resolveFolder(null, "C:\\Users\\X\\Google Drive\\Pin.zip"))
        assertNull("файл ещё не выбран", UpdatePrefs.resolveFolder(null, null))
        assertNull("выключили", UpdatePrefs.resolveFolder("off", "$nas\\Pin.zip"))
        assertEquals("выбранная папка важнее папки Pin.zip", File("Z:\\Pin"), UpdatePrefs.resolveFolder("Z:\\Pin", "$nas\\Pin.zip"))

        // Папка файла считается из самой строки, каким бы ни был разделитель в системе, где работает тест: тесты компьютера идут в CI и на Linux, и на Windows.
        assertEquals(nas, UpdatePrefs.parentFolder("$nas\\Pin.zip"))
        assertEquals("косая черта на конце не мешает", nas, UpdatePrefs.parentFolder("$nas\\Pin.zip\\"))
        assertEquals("//nas/family/Pin", UpdatePrefs.parentFolder("//nas/family/Pin/Pin.zip"))
        assertEquals("\\\\nas\\share", UpdatePrefs.parentFolder("\\\\nas\\share\\Pin.zip"))
        assertNull("файл в корне диска — папки нет", UpdatePrefs.parentFolder("C:\\Pin.zip"))
        assertNull("голое имя файла", UpdatePrefs.parentFolder("Pin.zip"))
        assertNull(UpdatePrefs.parentFolder(null))
    }

    @Test
    fun `отчёт об обновлении`() {
        val dir = "C:\\Users\\X\\AppData\\Local\\Pin-updates"
        fun r(version: String, current: String = "1.06", code: Int?) = Updater.report(version, current, code, dir)

        r("1.06", code = 0).also {
            assertTrue(it.ok)
            assertEquals("Теперь версия 1.06.", it.text)
        }
        r("1.06", code = 3010).also {
            assertTrue("поставлено, но нужна перезагрузка — тоже удалось", it.ok)
            assertTrue(it.text.contains("перезагрузить"))
        }
        r("1.06", code = null).also {
            assertFalse(it.ok)
            assertTrue("до установщика не дошли", it.text.contains("не успев поставить"))
        }
        r("1.06", code = 1603).also {
            assertFalse(it.ok)
            assertTrue("код и где лежит установщик", it.text.contains("1603") && it.text.contains(dir))
        }
        r("1.06", code = -3).also {
            assertFalse(it.ok)
            assertEquals("Обновление отложено", it.title)
        }
        r("1.06", code = Updater.SPOILED).also {
            assertFalse(it.ok)
            assertEquals("Установщик не прошёл проверку", it.title)
            assertTrue("что делать: установщик скачается заново", it.text.contains("скачается заново"))
        }
        r("1.06", current = "1.05", code = 0).also {
            assertFalse("код хороший, а версия не поменялась — удачей не считать", it.ok)
            assertTrue(it.text.contains("1.05"))
        }
    }

    @Test
    fun `ссылка, сумма и размер установщика — только пока тот же выпуск`() {
        val link = InstallerLink("v1.16", "https://github.com/x.msi", "abc", 10L)
        assertSame(link, link.ofRelease("v1.16"))
        assertNull("выпуск сменился — с прежним установщиком его не смешивают", link.ofRelease("v1.15"))
        assertNull(link.ofRelease(null))
    }

    @Test
    fun `адрес из чужого ответа — только https и на своих доменах`() {
        assertEquals("https://github.com/Sonnik73/Pin/releases/latest", safeLink("https://github.com/Sonnik73/Pin/releases/latest"))
        assertEquals("https://github.com/x.msi", safeLink("  https://github.com/x.msi  "))
        assertNull("открытая схема", safeLink("http://github.com/x"))
        assertNull("файловая схема", safeLink("file:///C:/Pin/Pin.exe"))
        assertNull("без схемы", safeLink("github.com/x"))
        assertNull("пусто", safeLink("  "))
        assertNull("не адрес", safeLink("https://"))
        assertNull(safeLink(null))
        val hosts = setOf("github.com", "githubusercontent.com")
        assertEquals("https://github.com/x.msi", safeLink("https://github.com/x.msi", hosts))
        assertEquals("https://objects.githubusercontent.com/x", safeLink("https://objects.githubusercontent.com/x", hosts))
        assertNotNull("регистр домена не мешает", safeLink("https://GITHUB.COM/x", hosts))
        assertNull("чужой домен", safeLink("https://evil.example/x", hosts))
        assertNull("наш домен — только часть чужого", safeLink("https://github.com.evil.example/x", hosts))
        assertNull("наш домен — только в пути", safeLink("https://evil.example/github.com/x", hosts))
        assertNull("без хоста", safeLink("https:///x", hosts))
    }

    @Test
    fun `сосед принёс установщик — весть о нём одна, пока файл тот же`() {
        val files = UpdateFiles(local, shared)
        assertNull("папка пуста", files.sharedNews("1.05", null))
        val theirs = File(shared, "Pin-1.06.msi").apply { writeText("newer") }
        val news = files.sharedNews("1.05", null)!!
        assertTrue(news, news.startsWith("Pin-1.06.msi|"))
        assertNull("тот же файл уже видели — GitHub о нём не спрашивают каждую минуту", files.sharedNews("1.05", news))
        theirs.writeText("newer and longer")
        theirs.setLastModified(theirs.lastModified() + 5_000)
        assertTrue("файл изменился — снова весть", files.sharedNews("1.05", news) != null)
        assertNull("та же версия и старше — не весть", files.sharedNews("1.06", null))
        File(shared, "Pin-1.07.msi").writeText("the newest")
        assertTrue("из двух — весть о новейшем", files.sharedNews("1.05", null)!!.startsWith("Pin-1.07.msi|"))
        assertFalse("общая папка — не папка: беды нет", UpdateFiles(local, File(root, "file.txt").apply { writeText("x") }).sharedHasNewer("1.05"))
    }

    @Test
    fun `имя с числом больше Int — не версия, и проверка от него не падает`() {
        val files = UpdateFiles(local, shared)
        File(shared, "Pin-2147483648.msi").writeText("x")
        File(shared, "Pin-1.99999999999.msi").writeText("x")
        assertFalse("не версия — не новее", files.sharedHasNewer("1.05"))
        assertNull(files.sharedNews("1.05", null))
        assertFalse(files.isNewer("99999999999", "1.15"))
        assertFalse(files.isNewer("1.15", "99999999999"))
        assertTrue(files.isNewer("1.16", "1.15"))
        assertFalse("числа сравниваются по значению: 1.9 старее 1.10", files.isNewer("1.9", "1.10"))
        assertTrue(files.isNewer("1.10", "1.9"))
        // Наведение порядка в своей папке с таким файлом тоже не падает и не путается: это не установщик, который ждёт.
        val junk = File(local, "Pin-2147483648.msi").apply { writeText("x") }
        val waiting = File(local, "Pin-1.07.msi").apply { writeText("ждёт установки") }
        files.prune("1.06")
        assertFalse(junk.exists())
        assertTrue(waiting.exists())
    }

    @Test
    fun `файл из общей папки другого размера не берут — качают сами`() = runBlocking {
        File(shared, "Pin-1.06.msi").writeBytes(ByteArray(1_000_000))
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest, bytes = body.size.toLong()) { target, onBytes -> download.go(target, onBytes) }!!
        assertEquals(UpdateSource.INTERNET, got.source)
        assertEquals(1, download.asked)
        assertTrue("соседам оставлен целый файл", File(shared, "Pin-1.06.msi").readBytes().contentEquals(body))
    }

    @Test
    fun `файл другого размера не читают, остановленную сверку не доводят`() {
        assumeTrue("нужны блокировки файлов, как в Windows", System.getProperty("os.name").startsWith("Windows"))
        val files = UpdateFiles(local, null)
        val sum = files.digestOf(digest)!!
        val real = File(root, "theirs.msi").apply { writeBytes(body) }
        /** Файл, размер которого «не тот»: на диске он как прислал GitHub, а длину выдаёт чужую. */
        val other = object : File(real.path) {
            override fun length() = body.size * 3L
        }
        java.nio.channels.FileChannel.open(real.toPath(), java.nio.file.StandardOpenOption.READ, java.nio.file.StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                // Файл под замком: прочитать его нельзя, значит и сумму не сверить — читающих это выдаёт.
                assertTrue("без ожидаемого размера файл читают", runCatching { files.isVerified(real, sum) }.isFailure)
                assertFalse("размер GitHub назван и не тот — не верен, и его не читают", files.isVerified(other, sum, bytes = body.size.toLong()))
            }
        }
        assertTrue(files.isVerified(real, sum))
        assertFalse("сумма от другого файла", files.isVerified(File(root, "other.msi").apply { writeText("другой файл") }, sum))
        assertFalse("остановленную сверку не доводят", files.isVerified(real, sum, cancelled = { true }))
        assertFalse("больше потолка — не наш", files.isVerified(object : File(real.path) {
            override fun length() = 600L * 1024 * 1024
        }, sum))
    }

    @Test
    fun `сбой при перекладывании — та же неудача, что обрыв загрузки, а не упавшая задача`() = runBlocking {
        // «Установщик» у себя — папка с таким именем: переложить скачанное некуда.
        File(local, "Pin-1.06.msi").apply { mkdirs() }.resolve("x").writeText("занято")
        val download = FakeDownload(body)
        val got = UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }
        assertNull("неудача — null, а не исключение из задачи", got)
        assertEquals("скачанное убрано", setOf("Pin-1.06.msi"), names(local))
        assertEquals("неудача у себя — соседям ничего не отдаём", emptySet<String>(), names(shared))
    }

    @Test
    fun `более новая версия в общей папке не убирается опоздавшим`() = runBlocking {
        // Вышли 1.06 и следом 1.07: сосед уже принёс 1.07, а этот компьютер только теперь скачал 1.06.
        val newer = File(shared, "Pin-1.07.msi").apply { writeText("сосед уже принёс") }
        val download = FakeDownload(body)
        UpdateFiles(local, shared).obtain("v1.06", digest) { target, onBytes -> download.go(target, onBytes) }
        assertTrue("1.07 на месте — остальным не качать её заново", newer.exists())
        assertTrue(File(shared, "Pin-1.06.msi").isFile)
    }

    @Test
    fun `установщик сверяется заново перед установкой — испорченный не запускают и качают заново`() = runBlocking {
        val dir = File(root, "updates").apply { mkdirs() }
        val before = Updater.folderOverride
        Updater.folderOverride = dir
        try {
            // Файл лежал без присмотра дни, пока окно не ушло в трей, и испортился (или ушёл в карантин).
            val spoiled = File(dir, "Pin-1.06.msi").apply { writeBytes("bit rot since download".toByteArray()) }
            assertFalse(Updater.install(UpdateFiles.Installer("v1.06", spoiled, UpdateFiles(local, null).digestOf(digest)!!, UpdateSource.THIS_PC), inTray = false))
            assertNull("испорченный установщик больше не считается готовым", Updater.installer)
            assertTrue(Updater.failure.orEmpty(), Updater.failure.orEmpty().contains("испортился после загрузки"))
            assertFalse("это не отказ сценария — качать можно сразу", Updater.installFailed)
            assertFalse("программа не закрывается", Updater.installing)
            assertFalse("сценарий не писали и не запускали", File(dir, "update.ps1").exists() || File(dir, "pending.properties").exists())
        } finally {
            Updater.folderOverride = before
            Updater.retry(null)
        }
    }

    @Test
    fun `PowerShell — полным путём из System32`() {
        val exe = Updater.powershell()
        if (System.getProperty("os.name").startsWith("Windows") && System.getenv("SystemRoot") != null) {
            assertEquals(File(System.getenv("SystemRoot"), "System32\\WindowsPowerShell\\v1.0\\powershell.exe").path, exe)
            assertTrue(exe, File(exe).isFile)
        } else {
            assertTrue(exe.endsWith("powershell.exe"))
        }
    }

    @Test
    fun `сценарий сверяет установщик по сумме перед msiexec`() {
        assumeTrue("только Windows", System.getProperty("os.name").startsWith("Windows"))
        val msi = File(root, "fake.msi").apply { writeBytes(body) }
        val sum = UpdateFiles(local, null).digestOf(digest)!!
        /** Сценарий убирает себя по окончании, результат и журнал — каждый раз новые. */
        fun perform(digest: String): Pair<Int, String> {
            val script = File(root, "update.ps1").apply { writeText(script()) }
            val result = File(root, "result.txt")
            val log = File(root, "update.log")
            val helper = ProcessBuilder(
                Updater.powershell(), "-NoProfile", "-ExecutionPolicy", "RemoteSigned", "-File", script.path,
                "-AppPid", "999999", "-Msi", msi.path, "-Digest", digest, "-Exe", File(root, "no-pin.exe").path,
                "-Result", result.path, "-Log", log.path, "-InTray", "0",
            ).redirectErrorStream(true).start()
            val finished = helper.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)
            if (!finished) helper.destroyForcibly()
            assertTrue("сценарий не завис", finished)
            assertTrue("вывод PowerShell: " + helper.inputStream.bufferedReader().readText(), helper.exitValue() == 0)
            return result.readText().trim().toInt() to log.readText()
        }

        // Сумма не та: до установщика не доходит, код -4.
        val (spoiled, refused) = perform("0".repeat(64))
        assertEquals(Updater.SPOILED, spoiled)
        assertTrue(refused, refused.contains("installer digest mismatch"))
        assertFalse("пакет не ставили", refused.contains("msiexec exit code"))

        // Сумма та: сверка пройдена, сценарий дошёл до установщика (файл — не пакет, и msiexec честно отказывает).
        val (code, passed) = perform(sum)
        assertTrue("до установщика дошли, а не отказали по сумме: $code", code != Updater.SPOILED && code != -3)
        assertTrue(passed, passed.contains("installer digest ok") && passed.contains("msiexec exit code"))
    }

    @Test
    fun `сценарий обновления — на месте и только латиницей`() {
        val script = script()
        assertTrue("только латиница: PowerShell читает файл в кодировке системы", script.all { it.code in 0..127 })
        assertTrue(script.contains("\"/qn\"") && script.contains("\"/norestart\""))
        assertTrue("другая установка — подождать и повторить", script.contains("-ne 1618"))
        assertTrue("не ставит поверх работающей программы", script.contains("still running"))
        assertFalse("политику сценариев машина не меняет", script.contains("Bypass"))
        assertTrue("запускает программу снова", script.contains("Start-Process -FilePath \$Exe"))
    }

    @Test
    fun `сценарий работает в настоящем PowerShell`() {
        assumeTrue("только Windows", System.getProperty("os.name").startsWith("Windows"))
        val script = File(root, "update.ps1").apply { writeText(script()) }
        val result = File(root, "result.txt")
        val log = File(root, "update.log")
        // Несуществующий процесс (номер не кратен четырём — таких Windows не даёт) и несуществующий установщик:
        // проверяем сам сценарий — параметры, ожидание, вызов установщика и запись кода.
        val helper = ProcessBuilder(
            "powershell.exe", "-NoProfile", "-ExecutionPolicy", "RemoteSigned", "-File", script.path,
            "-AppPid", "999999", "-Msi", File(root, "no-such.msi").path, "-Exe", File(root, "no-pin.exe").path,
            "-Result", result.path, "-Log", log.path, "-InTray", "0",
        ).redirectErrorStream(true).start()
        val finished = helper.waitFor(90, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) helper.destroyForcibly()
        assertTrue("сценарий не завис", finished)
        assertTrue("вывод PowerShell: " + helper.inputStream.bufferedReader().readText(), helper.exitValue() == 0)
        val code = result.readText().trim().toInt()
        assertTrue("msiexec честно сказал, что пакета нет: $code", code == 1619 || code == 1603)
        assertTrue(log.readText().contains("msiexec exit code $code"))
        assertFalse("сценарий убирает за собой", script.exists())
        assertFalse("несуществующую программу не запускали", File(root, "no-pin.exe").exists())
    }

    @Test
    fun `текст плашки говорит, что происходит и что делать`() {
        val base = UpdateBannerState(version = "1.06", bytes = 61_906_669, folder = "\\\\nas\\updates")
        fun text(s: UpdateBannerState) = updateBannerText(s)
        assertTrue("готово — поставит само", text(base.copy(ready = UpdateSource.INTERNET)).contains("само"))
        assertTrue("откуда взял", text(base.copy(ready = UpdateSource.SHARED_FOLDER)).contains("из общей папки"))
        assertTrue("выключено — кнопкой", text(base.copy(ready = UpdateSource.INTERNET, auto = false)).contains("«Обновить»"))
        assertTrue("не вышло само — кнопкой", text(base.copy(ready = UpdateSource.INTERNET, failedBefore = true)).contains("«Обновить»"))
        assertTrue("качает: сколько из скольких", text(base.copy(received = 30_000_000)).let { it.contains("из") && it.contains("28,6 МБ") && it.contains("59,0 МБ") })
        assertTrue("готовится", text(base).contains("Готовлю"))
        assertTrue("не скачалось", text(base.copy(failure = "Не удалось скачать установщик Pin 1.06")).contains("Проверьте интернет"))
        assertTrue("сценарий не пошёл — где файл", text(base.copy(installFailed = true)).contains("\\\\nas\\updates"))
        assertTrue("ставит", text(base.copy(installing = true)).contains("сейчас закроется"))
        assertTrue("запуск из сборки — качать руками", text(base.copy(installed = false)).contains("Скачайте установщик"))
        assertTrue("версия без «v»", text(base).contains("Pin 1.06"))
    }

    @Test
    fun `неудачную загрузку сами повторяют не сразу, а остановленную руками — никогда`() {
        val now = 1_790_000_000_000
        assertTrue("неудач ещё не было", retryDue(null, stopped = false, failedAt = 0, now = now))
        assertFalse("сразу после неудачи — шторм повторов", retryDue("не вышло", stopped = false, failedAt = now - 1_000, now = now))
        assertFalse("через десять минут — ещё рано", retryDue("не вышло", stopped = false, failedAt = now - 10 * 60_000, now = now))
        assertTrue("через четверть часа — можно", retryDue("не вышло", stopped = false, failedAt = now - RETRY_MS, now = now))
        assertFalse("остановили руками — ждём «Ещё раз»", retryDue("остановили", stopped = true, failedAt = now - 1_000_000, now = now))
    }

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
