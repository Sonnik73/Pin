package com.sonnik.pin.desktop

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.EntryList
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.engine.Attachment
import com.sonnik.pin.engine.Attachments
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.TELEGRAM_CHANNEL
import com.sonnik.pin.engine.TELEGRAM_GROUP
import java.io.File
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Правила окон Windows-версии, исправленные по ревью: что попадает в меню строки «только посмотреть», какие границы даты
 * применяются к фильтру, проверки форм (важная дата, человек), схема ссылки, путь общей папки, чтение файлов людей и вложений,
 * сверка записи с моментом открытия окна. Чистые функции — без окна.
 */
class EditorRulesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val t0 = 1_780_000_000_000L

    private fun day(text: String): Long = LocalDate.parse(text).toEpochDay()

    private fun task(id: String = "1", type: EntryType = EntryType.ONE_TIME, day: Long? = today) =
        EntryEntity(id = id, type = type.name, title = "Позвонить", dueDay = day, originalDay = day, createdAt = t0, updatedAt = t0)

    // ---------- Меню строки задачи ----------

    /** Строка «только посмотреть» (будущий повтор в дне): в меню нет пунктов, которые меняют запись, — только открыть, фокус и печать. */
    @Test
    fun `строка только посмотреть не предлагает менять запись`() {
        val weekly = task(type = EntryType.RECURRING).copy(repeatRule = "weekly mon", repeatAnchor = today - 7)
        val changeable = listOf("Выполнено", "На сегодня", "На завтра", "Через неделю", "Не получилось выполнить", "Пропустить этот повтор", "Удалить")
        val lookOnly = taskMenu(weekly, done = false, today = today, actions = Actions(), focusMenu = false, canToggle = false)
        assertEquals(listOf("Открыть задачу", "Печать…"), lookOnly.map { it.first })
        assertTrue("в меню «только посмотреть» нет действий над записью", lookOnly.none { it.first in changeable })
        // Обычная строка: те же действия, что и раньше.
        val usual = taskMenu(weekly, done = false, today = today, actions = Actions(), focusMenu = false).map { it.first }
        assertEquals(listOf("Открыть задачу", "Выполнено", "На сегодня", "На завтра", "Через неделю", "Не получилось выполнить", "Пропустить этот повтор", "Печать…", "Удалить"), usual)
        // Выполненный повтор в прошедшем дне: «Вернуть в работу» снял бы последнее выполнение, а не показанный повтор.
        val past = taskMenu(task(), done = true, today = today, actions = Actions(), focusMenu = false, canToggle = false).map { it.first }
        assertEquals(listOf("Открыть задачу", "Печать…"), past)
        assertEquals(listOf("Открыть задачу", "Вернуть в работу", "Печать…", "Удалить"), taskMenu(task(), done = true, today = today, actions = Actions(), focusMenu = false).map { it.first })
    }

    /** «Не получилось» и «Удалить» из меню идут через переспрос, а не сразу; остальные пункты — сразу. */
    @Test
    fun `меню строки переспрашивает удаление и «не получилось»`() {
        var failed = 0
        var deleted = 0
        var opened = 0
        val actions = Actions(fail = { failed++ }, delete = { deleted++ }, open = { opened++ })
        val asked = mutableListOf<TaskConfirm>()
        val menu = taskMenu(task(), done = false, today = today, actions = actions, focusMenu = false) { asked += it }
        menu.forEach { (label, act) -> act() }
        assertEquals("спрошено: удаление и «не получилось»", listOf(TaskConfirm.FAIL, TaskConfirm.DELETE), asked)
        assertEquals("ни одно из спорных действий не выполнено", 0, failed)
        assertEquals("ни одно из спорных действий не выполнено", 0, deleted)
        assertEquals("безопасные пункты работают как раньше", 1, opened)
        // Без переспроса (снимки, списки без вопроса) — сразу.
        taskMenu(task(), done = false, today = today, actions = actions, focusMenu = false).first { it.first == "Удалить" }.second()
        assertEquals(1, deleted)
    }

    // ---------- Разбор перенесённых и архив ----------

    /** Поле «На дату» разбора: прошедший день — ошибка (задача вернулась бы в перенесённые с досчитанными ночами), завтра — нет. */
    @Test
    fun `разбор не принимает прошедший день`() {
        assertEquals("например, 15.12.2026", reviewDateProblem("абракадабра", today))
        assertEquals("не раньше сегодняшнего дня", reviewDateProblem("10.12", today))
        assertEquals("не раньше сегодняшнего дня", reviewDateProblem("13.12.2026", today))
        assertNull(reviewDateProblem("14.12.2026", today))
        assertNull(reviewDateProblem("15.12", today))
    }

    /** Опечатка в границе даты архива не снимает границу: стоит прежняя; пустое поле — граница открыта. */
    @Test
    fun `опечатка в границе даты оставляет прежний период`() {
        val stood = day("2026-12-01") to day("2026-12-15")
        // «По 15.12.2026» правят на «28.13» — месяц не разбирается: период прежний.
        assertEquals(stood, settledRange(stood, "1.12.2026", "28.13", today))
        assertEquals(stood, settledRange(stood, "1.12.2026", "без даты", today))
        // Разобравшаяся граница применяется.
        assertEquals(day("2026-12-01") to day("2026-12-20"), settledRange(stood, "1.12.2026", "20.12.2026", today))
        // Пустое «По» — открытая верхняя граница.
        assertEquals(day("2026-12-01") to null, settledRange(stood, "1.12.2026", "", today))
        // «С» позже «По» — период не переворачивается, стоят обе прежние.
        assertEquals(stood, settledRange(stood, "25.12.2026", "15.12.2026", today))
        // Не разобралась «С» — стоит прежняя, «По» применяется.
        assertEquals(day("2026-12-01") to day("2026-12-20"), settledRange(stood, "1x", "20.12.2026", today))
        // Обе пустые — любая дата.
        assertEquals(null to null, settledRange(stood, "", "", today))
    }

    // ---------- Календарь, быстрое добавление ----------

    /** Листая месяцы, выбирают день нового месяца; в нынешнем месяце остаётся сегодня. */
    @Test
    fun `листание месяцев выбирает день в новом месяце`() {
        assertEquals(today, monthPickDay(LocalDate.of(2026, 12, 1), today))
        assertEquals(day("2027-01-01"), monthPickDay(LocalDate.of(2027, 1, 1), today))
        assertEquals(day("2026-11-01"), monthPickDay(LocalDate.of(2026, 11, 1), today))
    }

    /** Вставленный в поле в одну строку многострочный текст склеивается через пробел, а не слитно. */
    @Test
    fun `многострочная вставка в одну строку склеивается через пробел`() {
        assertEquals("молоко хлеб", singleLineText("молоко\nхлеб"))
        assertEquals("a b", singleLineText("a\r\n\r\n  b"))
        assertEquals("abc", singleLineText("abc"))
        assertEquals("", singleLineText("\n\n"))
    }

    // ---------- Формы ----------

    /** Важная дата: заполненное, но неверное «По» — ошибка (раньше сохраняли период со старым концом). */
    @Test
    fun `важная дата с неверным «По» не сохраняется`() {
        val start = day("2026-11-02")
        val seventeen = 17
        // «28.13.2026» — опечатка в месяце: конец считается прежним (17 дней), а сохранение не проходит.
        assertEquals("Дата окончания — в виде 14.12.2026", momentProblem("Отпуск", start, isPeriod = true, ongoing = false, days = seventeen, endText = "28.13.2026", today = today))
        assertEquals("Дата окончания раньше начала периода", momentProblem("Отпуск", start, true, false, seventeen, "1.11.2026", today))
        assertNull(momentProblem("Отпуск", start, true, false, seventeen, "18.11.2026", today))
        // Период «по настоящее время»: «По» нет, поля «Дней» нет — не ошибка.
        assertNull(momentProblem("Работаю", start, true, true, null, "", today))
        // Не период — «По» ни при чём.
        assertNull(momentProblem("Награда", start, false, false, null, "белиберда", today))
        assertEquals("Укажите, сколько дней длится период или по какое число", momentProblem("Отпуск", start, true, false, null, "", today))
        assertEquals("Проверьте дату: например, 10.11.2026", momentProblem("Отпуск", null, true, false, null, "", today))
        assertEquals("Напишите, что произошло", momentProblem("  ", start, false, false, null, "", today))
    }

    /** Набранное в окне важной даты сверяется с записью: ничего не меняли — сохранять нечего. */
    @Test
    fun `важная дата сверяется с записью`() {
        val start = day("2026-11-02")
        val m = com.sonnik.pin.data.momentEntry(null, "m1", "Отпуск", "Море", start, com.sonnik.pin.engine.Moments.endOf(start, 17), "отдых", t0, "Отпуска")
        val end = m.momentEnd
        assertTrue(momentUnchanged(m, "Отпуск", "Море", start, end, listOf("отдых"), "Отпуска", false, null))
        assertFalse(momentUnchanged(m, "Отпуск на море", "Море", start, end, listOf("отдых"), "Отпуска", false, null))
        assertFalse(momentUnchanged(m, "Отпуск", "Море", start, end, listOf("отдых"), "", false, null))
        assertFalse(momentUnchanged(m, "Отпуск", "Море", start, start + 9, listOf("отдых"), "Отпуска", false, null))
        // Новая запись — всегда «изменилось».
        assertFalse(momentUnchanged(null, "Отпуск", "", start, null, emptyList(), "", false, null))
    }

    /** Карточка человека: пустое имя и знаки «[ ] |» — ошибка, год рождения в будущем — ошибка, «за неделю» в напоминании — ошибка. */
    @Test
    fun `карточка человека проверяет имя год и напоминание`() {
        assertEquals("Напишите имя", personProblem("  ", "", null, "7, 1", 2026))
        assertEquals("Имя не может содержать знаки [ ] |", personProblem("Аня [работа]", "", null, "7, 1", 2026))
        assertEquals("Имя не может содержать знаки [ ] |", personProblem("М|ама", "", null, "7, 1", 2026))
        assertNull(personProblem("Аня", "", null, "7, 1", 2026))
        assertEquals("День рождения — в виде 29.11.1975 или 29.11", personProblem("Аня", "29.02.2001", null, "7, 1", 2026))
        assertEquals("Год рождения позже нынешнего — проверьте дату", personProblem("Аня", "10.11.2030", RecordEdits.Birthday(11, 10, 2030), "7, 1", 2026))
        assertNull(personProblem("Аня", "10.11.1997", RecordEdits.Birthday(11, 10, 1997), "7, 1", 2026))
        assertEquals("Напомнить за — числа от 1 до 60 через запятую, например 7, 1", personProblem("Аня", "10.11", RecordEdits.Birthday(11, 10, null), "за неделю", 2026))
        assertEquals("Напомнить за — числа от 1 до 60 через запятую, например 7, 1", personProblem("Аня", "10.11", RecordEdits.Birthday(11, 10, null), "100", 2026))
        // Пустое поле — не напоминать, не ошибка.
        assertNull(personProblem("Аня", "", null, "", 2026))
        assertNull(personProblem("Аня", "", null, "100", 2026))
    }

    @Test
    fun `дни напоминания из поля`() {
        assertNull(remindDaysProblem(""))
        assertNull(remindDaysProblem("7, 1"))
        assertNull(remindDaysProblem("1; 7 60"))
        assertEquals("Напомнить за — числа от 1 до 60 через запятую, например 7, 1", remindDaysProblem("0"))
        assertEquals("Напомнить за — числа от 1 до 60 через запятую, например 7, 1", remindDaysProblem("7, 61"))
        assertEquals("Напомнить за — числа от 1 до 60 через запятую, например 7, 1", remindDaysProblem("неделя"))
    }

    /** Год рождения — четыре цифры из 1900..2100. */
    @Test
    fun `год рождения вне диапазона не разбирается`() {
        assertEquals(RecordEdits.Birthday(11, 29, 1975), parseBirthday("29.11.1975"))
        assertEquals(RecordEdits.Birthday(11, 29, 1900), parseBirthday("29.11.1900"))
        assertEquals(RecordEdits.Birthday(11, 29, 2100), parseBirthday("29.11.2100"))
        assertNull(parseBirthday("29.11.1899"))
        assertNull(parseBirthday("29.11.2101"))
        assertNull(parseBirthday("29.11.203"))
        assertNull(parseBirthday("29.11.026"))
    }

    /** Первая буква имени — целый знак: эмодзи и математические буквы занимают две ячейки, половина давала битый значок. */
    @Test
    fun `первая буква имени — целый знак`() {
        assertEquals("А", initialOf("Аня"))
        assertEquals("😀", initialOf("😀 Аня"))
        assertEquals("𝒜", initialOf("𝒜ня"))
        assertEquals("", initialOf(""))
        assertFalse(initialOf("😀 Аня").length == 1)
    }

    // ---------- Окно правки против чужой правки ----------

    /** Запись изменилась с открытия окна не окном: «Сохранить» спросит. Свои вложения и новое время изменения — не изменение. */
    @Test
    fun `изменилась ли запись на другом устройстве пока окно открыто`() {
        val opened = task().copy(title = "Старое", attachments = "a1/Файл.txt")
        assertFalse(changedOutside(opened, opened))
        assertFalse("время изменения двигает любое действие", changedOutside(opened, opened.copy(updatedAt = opened.updatedAt + 5_000)))
        val comment = com.sonnik.pin.data.TaskMerge.edited(opened, opened.copy(comments = "2026-11-04T06:12:00Z | | позвонил"), "w-test")
        assertFalse("версия комментария принадлежит окну", changedOutside(opened, comment))
        assertFalse("вложения меняет само окно", changedOutside(opened, opened.copy(attachments = "a1/Файл.txt\nb2/Ещё.pdf", updatedAt = opened.updatedAt + 5_000)))
        assertFalse("комментарии меняет само окно", changedOutside(opened, opened.copy(comments = "2026-11-04T06:12:00Z | | позвонил", updatedAt = opened.updatedAt + 5_000)))
        assertTrue(changedOutside(opened, opened.copy(title = "Новое")))
        assertTrue(changedOutside(opened, opened.copy(body = "- [ ] пункт")))
        assertTrue("сняли с выполнения", changedOutside(opened.copy(status = "DONE"), opened))
        assertFalse("новая задача", changedOutside(null, null))
        assertFalse("записи больше нет", changedOutside(opened, null))
    }

    // ---------- Ссылки описания ----------

    /** Система получает только http(s), mailto и tel; локальный путь — файл; сетевой file:// и прочие схемы не открываются. */
    @Test
    fun `схема ссылки решает чем её открывать`() {
        assertEquals(LinkKind.WEB, linkKind("https://example.com/a?b=1"))
        assertEquals(LinkKind.WEB, linkKind("http://example.com"))
        assertEquals(LinkKind.WEB, linkKind(TELEGRAM_CHANNEL))
        assertEquals(LinkKind.WEB, linkKind(TELEGRAM_GROUP))
        assertEquals(LinkKind.MAIL, linkKind("mailto:anya@example.com"))
        assertEquals(LinkKind.CALL, linkKind("tel:+79001234567"))
        assertEquals(LinkKind.LOCAL, linkKind("C:\\Docs\\Отчёт.pdf"))
        assertEquals(LinkKind.LOCAL, linkKind("D:/Docs/a.pdf"))
        assertEquals(LinkKind.LOCAL, linkKind("\\\\server\\share\\a.pdf"))
        assertEquals(LinkKind.LOCAL, linkKind("file:///C:/Docs/a.pdf"))
        assertEquals("сетевой хост — не файл этого компьютера", LinkKind.OTHER, linkKind("file://host/share/y"))
        assertEquals(LinkKind.OTHER, linkKind("javascript:alert(1)"))
        assertEquals(LinkKind.OTHER, linkKind("ftp://example.com/a"))
    }

    /** Локальный путь открывается как файл; файла нет или путь не понять — понятное сообщение, а не молчание. */
    @Test
    fun `локальная ссылка на отсутствующий файл объясняет что делать`() {
        // Путь записан как в Windows, а не взят из временной папки: на сервере сборки с Linux путь «/tmp/…» — не ссылка на файл.
        val missing = "C:\\Pin-такой-папки-нет\\нет такого файла.pdf"
        assertEquals("Файла нет на этом компьютере: $missing", openLink(missing))
        assertTrue(openLink("file:///C:\\Docs\\a.pdf")!!.startsWith("Ссылка на файл написана непонятно"))
        assertTrue(openLink("javascript:alert(1)")!!.startsWith("Такую ссылку Pin не открывает"))
        assertTrue(openLink("file://host/share/y")!!.startsWith("Сетевые ссылки"))
        // Сам файл — тот, что по ссылке.
        assertEquals(File("C:\\Docs\\a.pdf"), localLinkFile("C:\\Docs\\a.pdf"))
        // Адрес «file:///» в путь диска превращает JDK только в Windows; на сервере сборки с Linux путь вышел бы «/C:/…».
        if (System.getProperty("os.name").startsWith("Windows")) assertEquals(File("C:/Docs/a.pdf"), localLinkFile("file:///C:/Docs/a.pdf"))
        assertNull(localLinkFile("file:///C:\\Docs\\a.pdf"))
    }

    /** Ссылка в описании — своя кнопка со своим обработчиком, а не системная: адрес лежит в метке кнопки и по нему решают,
     *  чем открывать; системный обработчик падал на пути с обратной косой чертой и открывал любую схему. */
    @Test
    fun `ссылка описания идёт через свой обработчик`() {
        val style = TextLinkStyles(SpanStyle())
        val line = inlines(Markdown.inline("[Сайт](https://example.com) и [Файл](C:\\\\Docs\\\\a.pdf)"), style)
        val links = line.getLinkAnnotations(0, line.length)
        assertEquals("обе ссылки — ссылки", 2, links.size)
        assertTrue("никакая не системная", links.all { it.item is LinkAnnotation.Clickable && it.item !is LinkAnnotation.Url })
        val shown = links.map { (it.item as LinkAnnotation.Clickable).tag to line.substring(it.start, it.end) }
        assertEquals(
            "адрес каждой — в метке своей кнопки",
            listOf("link:https://example.com" to "Сайт", "link:C:\\\\Docs\\\\a.pdf" to "Файл"),
            shown,
        )
    }

    // ---------- Общая папка обновлений ----------

    /** Путь папки: кавычки и пробелы по краям отбрасываются; проверка папки — отдельной функцией, чтобы звать её не из композиции. */
    @Test
    fun `путь общей папки чистится и проверяется отдельно`() {
        assertEquals("C:\\Pin", cleanFolderPath("\"C:\\Pin\""))
        assertEquals("\\\\nas\\family\\Pin", cleanFolderPath("  \\\\nas\\family\\Pin  "))
        assertEquals("", cleanFolderPath("   "))
        assertEquals("Укажите папку", folderPathProblem("  ") { true })
        assertEquals("Укажите папку", folderPathProblem("\"\"") { true })
        assertEquals("Такой папки нет — проверьте путь, имя компьютера и доступ к папке", folderPathProblem("\\\\nas\\family\\Pin") { false })
        // «Копировать как путь» даёт кавычки: раньше на них отвечали «Такой папки нет».
        assertNull(folderPathProblem("\"C:\\Pin\"") { it == "C:\\Pin" })
        // Голая буква диска (так проводник копирует адрес диска) — корень диска: без косой черты File считал её текущей
        // папкой этого диска, и сохранялось то «X:/», то папка, откуда запустили программу.
        assertEquals("X:\\", cleanFolderPath("X:"))
        assertEquals("x:\\", cleanFolderPath(" \"x:\" "))
        assertEquals("X:\\Pin", cleanFolderPath("X:\\Pin"))
        assertEquals("кириллическая «Х» — не диск", "\u0425:", cleanFolderPath("\u0425:"))
        assertEquals("буква без двоеточия — не диск", "C", cleanFolderPath("C"))
        assertNull("голая буква — настоящий корень диска", folderPathProblem("X:") { it == "X:\\" })
    }

    /** Новый Pin.zip предлагают в папке Google Диска — на любом диске, не только на G:; нет её — в «Документах», нет и их — дома. */
    @Test
    fun `новый файл предлагают в папке Диска на любом диске, затем в документах и дома`() {
        val temp = temp.newFolder("new-file")
        val g = File(temp, "G")
        val d = File(temp, "D")
        val home = File(temp, "home")
        val docs = File(home, "Documents")
        home.mkdirs()
        assertEquals("ни Диска, ни «Документов» — домашняя папка", home, newFileFolder(arrayOf(g, d), home))
        docs.mkdirs()
        assertEquals(docs, newFileFolder(arrayOf(g, d), home))
        File(d, "My Drive").mkdirs()
        assertEquals("Диск на D:, а не на G:", File(d, "My Drive"), newFileFolder(arrayOf(g, d), home))
        File(g, "Мой диск").mkdirs()
        assertEquals("на обоих дисках — первый из корней", File(g, "Мой диск"), newFileFolder(arrayOf(g, d), home))
        assertEquals("порядок корней — как у списка", File(d, "My Drive"), newFileFolder(arrayOf(d, g), home))
        assertNull("нет ни Диска, ни «Документов», ни домашней папки", newFileFolder(arrayOf(File(temp, "E")), File(temp, "nowhere")))
    }

    // ---------- Файлы вне главного потока ----------

    /** Файл людей: читается и разбирается; больше предела — не читается вовсе; не читается — «не получилось», без падения. */
    @Test
    fun `файл людей читается с пределом размера`() {
        val good = temp.newFile("люди.txt").apply { writeText("Аня 10.11.1997\n", Charsets.UTF_8) }
        val read = readPeopleFile(good, 2026) as PeopleFileRead.Read
        assertEquals("Аня", read.result.people.single().name)
        assertEquals(PeopleFileRead.TooBig, readPeopleFile(good, 2026, maxBytes = good.length() - 1))
        assertEquals(PeopleFileRead.Failed, readPeopleFile(File(temp.root, "нет такого файла.vcf"), 2026))
        assertEquals(MAX_PEOPLE_FILE_MB, (MAX_PEOPLE_FILE_BYTES / (1024 * 1024)).toInt())
    }

    /** Вложение читается с диска с проверкой пределов; не читается — текст ошибки. */
    @Test
    fun `файл вложения читается с проверкой пределов`() {
        val file = temp.newFile("Договор.pdf").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        assertEquals(byteArrayOf(1, 2, 3).toList(), readAttachment(file, used = 0).first?.toList())
        assertNull(readAttachment(file, used = 0).second)
        assertEquals("Файл больше 10 МБ", readAttachment(file, used = 0, limit = 2).second)
        assertEquals("Вложения уже занимают 0,0 МБ, а всего в Pin.zip помещается 50 МБ", readAttachment(file, used = 0, total = 2).second)
        assertTrue(readAttachment(File(temp.root, "нет.pdf"), used = 0).first == null)
        assertTrue(readAttachment(File(temp.root, "нет.pdf"), used = 0).second!!.startsWith("Не удалось прочитать файл"))
    }

    /** Временная копия вложения: перезаписывается, только когда байты изменились (сверяется содержимое, а не размер);
     *  копией воспользовались — её время обновляется; копии старше недели убираются. */
    @Test
    fun `копия вложения сверяется по содержимому и чистится`() {
        val root = temp.newFolder("attachments")
        val a = Attachment("a1b2c3d4", "Договор.pdf")
        val file = AttachmentCache.copy(a, byteArrayOf(1, 2, 3), root, now = 1_000_000L)
        assertEquals(File(File(root, "a1b2c3d4"), "Договор.pdf"), file)
        assertEquals(byteArrayOf(1, 2, 3).toList(), file.readBytes().toList())
        /** Время копии — с допуском в секунду: не всякая файловая система хранит его точно. */
        fun touched(at: Long, what: String) = assertTrue("$what: ${file.lastModified()} вместо $at", Math.abs(file.lastModified() - at) <= 1_000L)
        touched(1_000_000L, "время копии — момент, когда ей воспользовались")
        // Та же копия, новое обращение: файл не переписан, время обновлено.
        file.setLastModified(10L)
        AttachmentCache.copy(a, byteArrayOf(1, 2, 3), root, now = 2_000_000L)
        touched(2_000_000L, "той же копией воспользовались снова")
        // Другие байты того же размера (замена вложения): раньше копия с тем же размером оставалась старой.
        AttachmentCache.copy(a, byteArrayOf(9, 8, 7), root, now = 3_000_000L)
        assertEquals(byteArrayOf(9, 8, 7).toList(), file.readBytes().toList())
        touched(3_000_000L, "изменившаяся копия перезаписана")
        // Неделя спустя копией не пользовались — убрана; свежей — оставлена; осиротевший временный файл убран.
        val old = AttachmentCache.copy(Attachment("old00001", "Старый.txt"), byteArrayOf(1), root, now = 10L)
        File(File(root, "orphan01"), "x.pdf.part").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(0)) }.setLastModified(10L)
        AttachmentCache.cleanOld(root, now = AttachmentCache.MAX_AGE_MS + 100_000L)
        assertTrue("свежая копия на месте", file.isFile)
        assertFalse("копией неделю не пользовались", old.exists())
        assertFalse("осиротевший временный файл", File(File(root, "orphan01"), "x.pdf.part").exists())
        // Корня ещё нет — не беда.
        AttachmentCache.cleanOld(File(temp.root, "ещё нет"), now = 3_000_000L)
    }

    /** Копия готовится к открытию: имя вложения с путём не выводит за пределы папки копий. */
    @Test
    fun `копия вложения лежит в своей папке`() {
        val root = temp.newFolder("att")
        val safe = Attachments.parseOne("a1b2c3d4/..\\..\\вне.txt")!!
        val file = AttachmentCache.copy(safe, byteArrayOf(1), root, now = 1L)
        assertTrue(file.toPath().startsWith(root.toPath()))
    }

    // ---------- Список задач дня ----------

    /** Счётчик «Задачи · N» панели дня считает то же правило, что раскладывает список: задачи дня и будущие повторы на него,
     *  планы — не задачи. Сегодня — понедельник 14 декабря 2026. */
    @Test
    fun `счётчик задач дня сходится со списком`() {
        val data = PinData(
            entries = listOf(
                task("1"), task("2", day = today + 3),
                task("r", EntryType.RECURRING, today).copy(repeatRule = "weekly mon", repeatAnchor = today),
                task("p", EntryType.PLAN, day = null),
            ),
            people = emptyList(), lists = emptyList(), journal = emptyList(), blobs = emptyMap(),
        )
        fun rows(d: Long) = EntryList(EntryList.Kind.DAY, d.toString()).rows(data.entries, today) { Edits.rolled(it, today) }
        assertEquals("сегодня: задача и сегодняшний повтор; план не в счёте", 2, rows(today).size)
        assertEquals("через три дня: одна задача", 1, rows(today + 3).size)
        val nextMonday = day("2026-12-21")
        assertEquals("следующий понедельник: только будущий повтор", 1, rows(nextMonday).size)
        assertTrue(rows(nextMonday).single().projected)
        assertEquals("пустой день", 0, rows(today + 200).size)
    }

    /** Вложение, чьих байтов нет в Pin.zip, открывается с сообщением, а не молча. */
    @Test
    fun `вложение без байтов объясняет что случилось`() {
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)
        val said = mutableListOf<String>()
        openAttachment(scope, PinData.EMPTY, Attachment("a1b2c3d4", "Договор.pdf"), onError = { said += it })
        assertEquals(1, said.size)
        assertTrue(said.single().startsWith("Файл «Договор.pdf» не найден в Pin.zip"))
    }
}
