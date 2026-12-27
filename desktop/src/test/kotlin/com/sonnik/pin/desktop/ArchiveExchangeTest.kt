package com.sonnik.pin.desktop

import com.sonnik.pin.data.ArchiveSample
import org.junit.Test

class ArchiveExchangeTest {
    @Test
    fun desktopArchive() {
        val s = ArchiveSample
        val zip = s.input("app")
        val data = PinData.read(zip, s.zone, s.now)
        val merged = Edits.merge(data, PinData.read(zip, s.zone, s.now))
        org.junit.Assert.assertEquals("female", merged.people.single { it.id == "p1" }.gender)
        s.verify(merged.entries, merged.blob(s.file), if (s.exchange) s.phone else "Описание")
        val detached = Edits.removeAttachment(merged, "task1", s.file.id, s.now)
        org.junit.Assert.assertArrayEquals(s.bytes, detached.blob(s.file))
        if (!s.exchange) {
            val edited = Edits.setBody(merged, "task1", s.pc, s.day, s.now)
            val notes = Edits.saveNote(edited, s.editNote(edited.byId.getValue("n1"), s.pc), s.now)
            s.save(Edits.toBytes(notes, s.zone))
        }
    }
}
