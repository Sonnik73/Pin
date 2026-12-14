package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VCardTest {
    @Test
    fun `туда и обратно без потерь`() {
        val people = listOf(
            SharedPerson("Кристина", "WIFE", "любит пионы; и сирень", 1, 4, 1997, listOf(7, 1)),
            SharedPerson("Серёга", "крёстный", "", 3, 8, null),
            SharedPerson("Без даты"),
        )
        assertEquals(people, VCard.parse(VCard.write(people)))
    }

    @Test
    fun `файл из контактов телефона читается`() {
        val text = "BEGIN:VCARD\nVERSION:2.1\nN:Иванова;Мария;;;\nitem1.BDAY;VALUE=date:19800315\nTEL:+700\nEND:VCARD\n" +
            "BEGIN:VCARD\nVERSION:3.0\nFN:Длинное\n  имя\nBDAY:--12-31\nEND:VCARD\n" +
            "BEGIN:VCARD\nVERSION:3.0\nFN:Apple\nBDAY:1604-05-06\nEND:VCARD\n"
        val people = VCard.parse(text)
        assertEquals(SharedPerson("Мария Иванова", month = 3, day = 15, year = 1980), people[0])
        assertEquals(SharedPerson("Длинное имя", month = 12, day = 31), people[1])
        assertEquals(SharedPerson("Apple", month = 5, day = 6), people[2])
        assertNull(VCard.parseBirthday("31.12"))
    }

    @Test
    fun `vCard 21 в QUOTED-PRINTABLE, заглушка года Outlook, base64 не склеивается`() {
        // Старые телефоны и Outlook пишут кириллицу закодированно, с мягким переносом «=» в конце строки.
        val qp = "BEGIN:VCARD\r\nVERSION:2.1\r\nFN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=D0=90=D0=BD=\r\n=D1=8F\r\nBDAY:16010101\r\nEND:VCARD\r\n"
        assertEquals(SharedPerson("Аня", month = 1, day = 1), VCard.parse(qp).single())
        // 1601 — заглушка Outlook «год не указан»: дата остаётся, без возраста (прежде браковался весь день рождения).
        assertEquals(Triple(1, 1, null), VCard.parseBirthday("16010101"))
        // «=» в конце строки base64 — заполнитель, а не мягкий перенос: конец карточки не склеивается с ним.
        val photo = "BEGIN:VCARD\r\nFN:Борис\r\nPHOTO;ENCODING=BASE64;TYPE=JPEG:AAAA\r\n BBBB=\r\nBDAY:--0503\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nFN:Вика\r\nBDAY:19900201\r\nEND:VCARD\r\n"
        val two = VCard.parse(photo)
        assertEquals(listOf("Борис", "Вика"), two.map { it.name })
        assertEquals(SharedPerson("Вика", month = 2, day = 1, year = 1990), two[1])
    }

    @Test
    fun `запись по правилам vCard — строки свёрнуты, имя в своём компоненте, цифры обычные`() {
        val note = "любит пионы".repeat(90)
        val was = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale("ar", "EG"))
            val text = VCard.write(listOf(SharedPerson("Анна-Мария 😀", note = note, month = 1, day = 4, year = 1997, remindDays = listOf(7, 1))))
            // Ни одна строка не длиннее 75 октетов, свёрнутые строки читаются обратно без потерь.
            text.split("\r\n").forEach { assertTrue("длиннее 75 октетов: $it", it.toByteArray(Charsets.UTF_8).size <= 75) }
            assertTrue(text.contains("N:;Анна-Мария 😀;;;\r\n"))
            assertTrue(text.contains("BDAY:1997-01-04\r\n"))
            assertTrue(text.contains("X-PIN-REMIND:7,1\r\n"))
            assertEquals(SharedPerson("Анна-Мария 😀", note = note, month = 1, day = 4, year = 1997, remindDays = listOf(7, 1)), VCard.parse(text).single())
        } finally {
            java.util.Locale.setDefault(was)
        }
    }

    @Test
    fun `пробел перед двоеточием и точка с запятой в фамилии`() {
        val text = "BEGIN:VCARD\r\nFN :Аня \r\nBDAY :--0503\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nN:Фамилия\\;часть;Имя;;;\r\nEND:VCARD\r\n"
        val people = VCard.parse(text)
        assertEquals(SharedPerson("Аня", month = 5, day = 3), people[0])
        assertEquals("Имя Фамилия;часть", people[1].name)
    }

    @Test
    fun `план импорта — новый, дописать дату, пропустить`() {
        val existing = mapOf("Мама" to true, "Семён" to false)
        val plan = PeopleImport.plan(
            existing,
            listOf(
                SharedPerson("мама", month = 3, day = 4),
                SharedPerson("Семен", month = 5, day = 6),
                SharedPerson("Кристина", month = 1, day = 4),
                SharedPerson("Кристина"),
            ),
        )
        assertEquals(listOf(ImportAction.SKIP, ImportAction.ADD_BIRTHDAY, ImportAction.ADD, ImportAction.SKIP), plan.map { it.second })
    }
}
