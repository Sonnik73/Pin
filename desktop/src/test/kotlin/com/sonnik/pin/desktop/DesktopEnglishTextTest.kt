package com.sonnik.pin.desktop

import com.sonnik.pin.engine.CalendarEvent
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Два языка у текстов второй половины программы для Windows: по-русски строки собраны как прежде (обёртывание в `tr` и шаблоны
 * `{0}` их не меняют), по-английски русского в них нет — кроме того, что дают ядро или сами данные. Чистые функции и
 * заголовки-геттеры, окна не нужны. Язык после теста возвращается: остальные тесты идут по-русски.
 */
class DesktopEnglishTextTest {
    private val was = Strings.lang
    private val today = LocalDate.of(2026, 12, 14).toEpochDay()
    private val start = LocalDate.of(2026, 11, 10).toEpochDay()

    /** Английские строки, собранные тестом: в них не должно быть русского. */
    private val english = ArrayList<String>()

    @After
    fun restore() = Strings.setLang(was)

    @After
    fun noRussian() {
        for (s in english) assertTrue(s, s.none { it in '\u0400'..'\u04FF' })
    }

    /** По-русски — [ru] в точности, по-английски — [en]; язык переключают на каждый вызов [get]. */
    private fun both(ru: String, en: String, get: () -> String) {
        Strings.setLang(Lang.RU)
        assertEquals(ru, get())
        Strings.setLang(Lang.EN)
        assertEquals(en, get())
        english += en
    }

    private fun bothList(ru: List<String>, en: List<String>, get: () -> List<String>) {
        Strings.setLang(Lang.RU)
        assertEquals(ru, get())
        Strings.setLang(Lang.EN)
        assertEquals(en, get())
        english += en
    }

    @Test
    fun `плашка обновления — по-русски как прежде, по-английски перевод`() {
        val base = UpdateBannerState(version = "1.07")
        both(
            "Вышла Pin 1.07. Скачайте установщик и запустите — он заменит эту версию, задачи останутся.",
            "Pin 1.07 is available. Download the installer and run it — it will replace this version; your tasks will remain.",
        ) { updateBannerText(base.copy(installed = false)) }
        both(
            "Ставлю Pin 1.07: программа сейчас закроется и откроется уже новой.",
            "Installing Pin 1.07: the program will close now and reopen in the new version.",
        ) { updateBannerText(base.copy(installing = true)) }
        both(
            "Не удалось запустить установку — Windows не дал выполнить сценарий. Закройте Pin и запустите установщик из папки \\\\nas\\updates.",
            "Could not start the installation — Windows did not allow running the script. Close Pin and run the installer from the folder \\\\nas\\updates.",
        ) { updateBannerText(base.copy(installFailed = true, folder = "\\\\nas\\updates")) }
        both(
            "Обновление до Pin 1.07 готово. Поставлю само, как только вы отойдёте: окно в трее и все правки записаны.",
            "The update to Pin 1.07 is ready. It will be installed on its own as soon as you step away: the window is in the tray and all changes are saved.",
        ) { updateBannerText(base.copy(ready = UpdateSource.INTERNET)) }
        both(
            "Обновление до Pin 1.07 готово — установщик взял из общей папки. Само не поставилось — обновите кнопкой «Обновить».",
            "The update to Pin 1.07 is ready — the installer was taken from the shared folder. It did not install on its own — update with the “Update” button.",
        ) { updateBannerText(base.copy(ready = UpdateSource.SHARED_FOLDER, failedBefore = true)) }
        both(
            "Обновление до Pin 1.07 готово. «Обновить» закроет программу и откроет её уже новой.",
            "The update to Pin 1.07 is ready. “Update” will close the program and reopen it in the new version.",
        ) { updateBannerText(base.copy(ready = UpdateSource.INTERNET, auto = false)) }
        // Причина неудачи — текст, сохранённый в момент сбоя: он не переводится заново, переводится только то, что вокруг него.
        Strings.setLang(Lang.RU)
        assertEquals("Не вышло. Попробуйте ещё раз или скачайте вручную.", updateBannerText(base.copy(failure = "Не вышло")))
        Strings.setLang(Lang.EN)
        assertEquals("Не вышло. Try again or download it manually.", updateBannerText(base.copy(failure = "Не вышло")))
        both("Готовлю обновление до Pin 1.07…", "Preparing the update to Pin 1.07…") { updateBannerText(base) }
    }

    @Test
    fun `отчёт об обновлении — по-русски как прежде, по-английски перевод`() {
        both("Pin обновлена", "Pin updated") { Updater.report("1.07", "1.07", 0, "C:\\upd").title }
        both("Теперь версия 1.07.", "The version is now 1.07.") { Updater.report("1.07", "1.07", 0, "C:\\upd").text }
        both("Обновление не завершилось", "Update did not complete") { Updater.report("1.07", "1.06", null, "C:\\upd").title }
        both("Обновление отложено", "Update postponed") { Updater.report("1.07", "1.06", -3, "C:\\upd").title }
        both("Установщик не прошёл проверку", "The installer failed verification") { Updater.report("1.07", "1.06", Updater.SPOILED, "C:\\upd").title }
        both("Обновление не состоялось", "Update did not happen") { Updater.report("1.07", "1.06", 0, "C:\\upd").title }
        both(
            "Установщик версии 1.07 вернул код 1603. Закройте Pin и запустите его вручную из папки C:\\upd — или скачайте со страницы выпуска.",
            "The installer of version 1.07 returned code 1603. Close Pin and run it manually from the folder C:\\upd — or download it from the release page.",
        ) { Updater.report("1.07", "1.06", 1603, "C:\\upd").text }
        both(
            "Установщик версии 1.07 отработал без ошибки, но стоит по-прежнему версия 1.06. Обновите кнопкой «Обновить» или скачайте со страницы выпуска.",
            "The installer of version 1.07 finished without an error, but version 1.06 is still installed. Update with the “Update” button or download it from the release page.",
        ) { Updater.report("1.07", "1.06", 0, "C:\\upd").text }
    }

    @Test
    fun `правила форм и ссылки — по-русски как прежде, по-английски перевод`() {
        both("Напишите, что произошло", "Write what happened") { momentProblem("  ", start, false, false, null, "", today)!! }
        both("Проверьте дату: например, 10.11.2026", "Check the date: for example, 10.11.2026") { momentProblem("Отпуск", null, true, false, null, "", today)!! }
        both("Дата окончания — в виде 14.12.2026", "End date — in the form 14.12.2026") { momentProblem("Отпуск", start, true, false, 17, "28.13.2026", today)!! }
        both("Дата окончания раньше начала периода", "The end date is earlier than the start of the period") { momentProblem("Отпуск", start, true, false, 17, "1.11.2026", today)!! }
        both(
            "Укажите, сколько дней длится период или по какое число",
            "Set how many days the period lasts or on which date it ends",
        ) { momentProblem("Отпуск", start, true, false, null, "", today)!! }
        both("Укажите папку", "Enter a folder") { folderPathProblem("  ") { true }!! }
        both(
            "Такой папки нет — проверьте путь, имя компьютера и доступ к папке",
            "There is no such folder — check the path, the computer name and access to the folder",
        ) { folderPathProblem("\\\\nas\\family\\Pin") { false }!! }
        both(
            "Такую ссылку Pin не открывает: подходят сайты, почта, телефон и файлы на этом компьютере.",
            "Pin does not open this kind of link: websites, mail, phone and files on this computer will do.",
        ) { openLink("javascript:alert(1)")!! }
        both(
            "Сетевые ссылки «file://» Pin не открывает — откройте папку в проводнике.",
            "Pin does not open network links “file://” — open the folder in File Explorer.",
        ) { openLink("file://host/share/y")!! }
        both(
            "Файла нет на этом компьютере: C:\\no-such-folder\\missing.pdf",
            "The file is not on this computer: C:\\no-such-folder\\missing.pdf",
        ) { openLink("C:\\no-such-folder\\missing.pdf")!! }
        both("копия на этом компьютере ещё читается", "the copy on this computer is still being read") { notSavedReason(copyReading = true, offline = true, fileProblem = true) }
        both("файл сейчас сохраняет другой компьютер", "another computer is saving the file right now") { FileBusyException().message!! }
        both("папка не отвечает", "the folder is not responding") { (null as Throwable?).reason() }
        both("файл пуст — в нём нет архива", "the file is empty — there is no archive inside") {
            runCatching { PinData.read(ByteArray(0), ZoneId.of("UTC")) }.exceptionOrNull()!!.message!!
        }
        // Варианты повтора после третьего собирает ядро (RepeatRule.describe) — здесь первые три.
        bothList(listOf("Не повторять", "Каждый день", "По будням"), listOf("Doesn't repeat", "Every day", "On weekdays")) { repeatChoices(today, null).take(3).map { it.first } }
        // Имя человека — данные, оно не переводится; переводится то, что вокруг.
        Strings.setLang(Lang.RU)
        assertEquals("🎂 Анна — исполнится 51", eventText(CalendarEvent(today, true, "Анна", 51)))
        Strings.setLang(Lang.EN)
        assertEquals("🎂 Анна — turning 51", eventText(CalendarEvent(today, true, "Анна", 51)))
    }

    @Test
    fun `заголовки-геттеры следуют языку — вкладки и подсказка`() {
        bothList(
            listOf("Сегодня", "Календарь", "Люди", "Планы", "Заметки", "Даты", "Привычки", "Итоги", "Матрица", "Фокус", "Поиск", "Настройки"),
            listOf("Today", "Calendar", "People", "Plans", "Notes", "Dates", "Habits", "Statistics", "Matrix", "Focus", "Search", "Settings"),
        ) { Tab.entries.map { it.title } }
        both(
            "День не поставлен — отметить нельзя. Откройте задачу и выберите день или правой кнопкой мыши: «На сегодня», «На завтра».",
            "No day set — it can't be checked off. Open the task and pick a day, or right-click: “For today”, “For tomorrow”.",
        ) { NO_DATE_HINT }
    }

    @Test
    fun calendarDatesFollowPinLanguage() {
        val system = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val months = (1..12).map { LocalDate.of(2026, it, 1) }
            bothList(
                "Январь Февраль Март Апрель Май Июнь Июль Август Сентябрь Октябрь Ноябрь Декабрь".split(' ').map { "$it 2026" },
                "January February March April May June July August September October November December".split(' ').map { "$it 2026" },
            ) { months.map(::monthTitle) }
            both("Суббота, 26 декабря", "Saturday, December 26") { longDate(LocalDate.of(2026, 12, 26).toEpochDay()) }
        } finally {
            Locale.setDefault(system)
        }
    }
}
