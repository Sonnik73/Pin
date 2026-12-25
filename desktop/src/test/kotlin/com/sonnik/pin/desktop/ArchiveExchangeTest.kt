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
        s.verify(merged.entries, merged.blob(s.file), if (s.exchange) s.phone else "Описание")
        if (!s.exchange) {
            val edited = Edits.setBody(merged, "task1", s.pc, s.day, s.now)
            s.save(Edits.toBytes(edited, s.zone))
        }
    }
}
