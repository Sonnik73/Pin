package com.sonnik.pin.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import java.time.Clock
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArchiveExchangeTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun phoneArchive() = runBlocking {
        val s = ArchiveSample
        val content = Archive.readContent(s.input("desktop").inputStream())
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), PinDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repo = PinRepository(db, folder.newFolder()) { Clock.fixed(Instant.ofEpochMilli(s.now), s.zone) }
            repeat(2) {
                repo.importFiles(content.files)
                repo.importBlobs(content.blobs)
                s.verify(db.entries().allWithDeleted(), repo.attachmentFile(s.file)?.readBytes(),
                    if (s.exchange) s.pc else "Описание")
            }
            if (!s.exchange) {
                repo.setBody("task1", s.phone)
                s.save(Archive.toBytes(repo.exportFiles(includeDeleted = true), repo.exportBlobs()))
            }
        } finally {
            db.close()
        }
    }
}
