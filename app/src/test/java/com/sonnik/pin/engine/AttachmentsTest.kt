package com.sonnik.pin.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentsTest {
    @Test
    fun `вложения туда и обратно`() {
        val list = listOf(Attachment("a1b2", "Счёт за май.pdf"), Attachment("c3", "фото.jpg"))
        assertEquals(list, Attachments.parse(Attachments.format(list)))
        assertNull(Attachments.format(emptyList()))
        assertEquals("attachments/a1b2/Счёт за май.pdf", list[0].path)
        assertEquals(list[0], Attachments.fromPath("Pin/attachments/a1b2/Счёт за май.pdf"))
        assertNull(Attachments.fromPath("tasks/x.md"))
    }

    @Test
    fun `опасные имена и пути`() {
        assertEquals("passwd", Attachments.safeName("../../etc/passwd"))
        assertEquals("a_b.txt", Attachments.safeName("a:b.txt"))
        assertNull(Attachments.parseOne("../x/y"))
        assertEquals(80, Attachments.safeName("я".repeat(100) + ".pdf").length)
        // Эмодзи у границы длины не разрезается: одинокий суррогат в имени файла превращался в «?».
        val emoji = "😀"
        val cut = Attachments.safeName("a" + emoji.repeat(40) + ".pdf")
        assertEquals("a" + emoji.repeat(37) + ".pdf", cut)
        assertTrue(cut.codePoints().noneMatch { Character.isSurrogate(it.toChar()) })
        assertEquals("application/pdf", Attachment("1", "Скан.PDF").mime)
        assertEquals("🖼", Attachments.icon("x.jpeg"))
    }

    @Test
    fun `имя устройства Windows и имя из одних точек получают безопасное имя`() {
        // С таким именем файл на Windows не создать — даже с расширением: «_» добавляется к основанию.
        assertEquals("NUL_.txt", Attachments.safeName("NUL.txt"))
        assertEquals("nul_.txt", Attachments.safeName("nul.txt"))
        assertEquals("com1_.pdf", Attachments.safeName("com1.pdf"))
        assertEquals("LPT9_.tar.gz", Attachments.safeName("LPT9.tar.gz"))
        assertEquals("CON_", Attachments.safeName("CON"))
        assertEquals("prn_", Attachments.safeName("prn"))
        assertEquals("Aux_", Attachments.safeName("Aux"))
        // Похожие, но не устройства, — как были.
        assertEquals("console.txt", Attachments.safeName("console.txt"))
        assertEquals("NULx.txt", Attachments.safeName("NULx.txt"))
        assertEquals("COM10", Attachments.safeName("COM10"))
        // Имя из одних точек и пробелов Windows не создаёт.
        assertEquals("файл", Attachments.safeName(" . . "))
        assertEquals("файл", Attachments.safeName("..."))
        assertEquals("файл", Attachments.safeName("  "))
        // Опасный знак заменяется раньше: «CON:1» после замены — не устройство.
        assertEquals("CON_1", Attachments.safeName("CON:1"))
    }

    @Test
    fun `мегабайты — с разделителем локали интерфейса`() {
        val was = java.util.Locale.getDefault()
        val lang = Strings.lang
        try {
            // Русский язык на русском устройстве — запятая; английский — точка, какое бы ни было устройство.
            java.util.Locale.setDefault(java.util.Locale("ru", "RU"))
            Strings.setLang(Lang.RU)
            assertEquals("1,5", Attachments.megabytes(1_572_865L))
            assertEquals("50,0", Attachments.megabytes(Attachments.MAX_TOTAL_BYTES))
            Strings.setLang(Lang.EN)
            assertEquals("1.5", Attachments.megabytes(1_572_865L))
            java.util.Locale.setDefault(java.util.Locale("ru", "RU"))
            assertEquals("50.0", Attachments.megabytes(Attachments.MAX_TOTAL_BYTES))
        } finally {
            Strings.setLang(lang)
            java.util.Locale.setDefault(was)
        }
    }
}
