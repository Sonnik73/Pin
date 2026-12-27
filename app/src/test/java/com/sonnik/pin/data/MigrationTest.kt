package com.sonnik.pin.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** База версии 0.1 открывается в новой версии без потери данных. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    /** Схема 0.1 — ровно так её создавал Room. */
    private val v1 = listOf(
        "CREATE TABLE IF NOT EXISTS `entries` (`id` TEXT NOT NULL, `type` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, " +
            "`dueDay` INTEGER, `originalDay` INTEGER, `timeMinutes` INTEGER, `priority` INTEGER NOT NULL, `tags` TEXT NOT NULL, " +
            "`rollovers` INTEGER NOT NULL, `status` TEXT NOT NULL, `completedAt` INTEGER, `completedDay` INTEGER, " +
            "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE INDEX IF NOT EXISTS `index_entries_dueDay` ON `entries` (`dueDay`)",
        "CREATE INDEX IF NOT EXISTS `index_entries_status` ON `entries` (`status`)",
        "CREATE TABLE IF NOT EXISTS `journal` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `entryId` TEXT NOT NULL, " +
            "`event` TEXT NOT NULL, `day` INTEGER NOT NULL, `at` INTEGER NOT NULL, `kind` TEXT NOT NULL, `priority` INTEGER NOT NULL, " +
            "`rollovers` INTEGER NOT NULL, `onTime` INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS `index_journal_day` ON `journal` (`day`)",
        "CREATE INDEX IF NOT EXISTS `index_journal_entryId` ON `journal` (`entryId`)",
        "CREATE INDEX IF NOT EXISTS `index_journal_at` ON `journal` (`at`)",
        "CREATE TABLE IF NOT EXISTS `settings` (`id` INTEGER NOT NULL, `dayBoundaryMinutes` INTEGER NOT NULL, " +
            "`lastRolloverDay` INTEGER NOT NULL, `lastChangedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
    )

    @Test
    fun `миграция 1 → 23`() = runBlocking {
        val name = "migration-test.db"
        context.deleteDatabase(name)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name).apply { parentFile?.mkdirs() }, null).use { db ->
            v1.forEach(db::execSQL)
            db.execSQL(
                "INSERT INTO entries VALUES ('a', 'ONE_TIME', 'Купить хлеб', '', 100, 99, NULL, 2, 'дом', 1, 'OPEN', NULL, NULL, 1, 2, 0)",
            )
            db.execSQL("INSERT INTO journal (entryId, event, day, at, kind, priority, rollovers, onTime) VALUES ('a', 'ROLLED', 99, 5, 'ONE_TIME', 2, 1, 0)")
            db.execSQL("INSERT INTO settings VALUES (0, 180, 100, 7)")
            db.version = 1
        }
        val room = Room.databaseBuilder(context, PinDatabase::class.java, name)
            .addMigrations(*PinDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val entry = room.entries().get("a")!!
            assertEquals("Купить хлеб", entry.title)
            assertEquals(1, entry.rollovers)
            assertNull(entry.repeatRule)
            val settings = room.settings().get()!!
            assertEquals(180, settings.dayBoundaryMinutes)
            assertTrue(settings.morningEnabled)
            assertEquals(480, settings.morningMinutes)
            assertEquals(540, settings.untimedMinutes)
            assertEquals(false, entry.untimedReminders)
            assertNull(room.journal().between(99, 99).single().occurrenceDay)
            assertNull(room.journal().between(99, 99).single().itemsDone)
            assertNull(room.journal().between(99, 99).single().itemsTotal)
            assertTrue(room.people().allWithDeleted().isEmpty())
            assertEquals(false, entry.disabled)
            assertNull(entry.listId)
            assertNull(entry.attachments)
            // Старая задача напоминает, как раньше: одно напоминание за remindBefore.
            assertNull(entry.reminders)
            assertEquals(listOf(0), entry.reminderList)
            assertNull(entry.momentDay)
            assertNull(entry.momentEnd)
            assertNull(entry.momentGroup)
            assertEquals(false, entry.momentOngoing)
            assertNull(entry.momentRemind)
            assertNull(settings.fileSyncHash)
            assertTrue(room.lists().allWithDeleted().isEmpty())
            assertNull(entry.completedBody)
            // 1.08: несколько ответственных — новая колонка пуста, записей она не меняет.
            assertNull(entry.personIds)
            assertNull(entry.personId)
            assertEquals(emptyList<String>(), entry.personIdList)
            // 1.20: комментариев у прежних записей нет.
            assertNull(entry.comments)
            assertEquals(emptyList<com.sonnik.pin.engine.TaskComment>(), entry.commentList)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** 1.20: у записи появляется поле комментариев; строки, бывшие до обновления, остаются на месте. */
    @Test
    fun `миграция 19 → 23 — записи с новой колонкой comments`() = runBlocking {
        val name = "migration-test-19.db"
        context.deleteDatabase(name)
        // База версии 19 без Room: схема 0.1 и те же миграции по одной, до 19-й включительно.
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(19) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        v1.forEach(db::execSQL)
                        PinDatabase.MIGRATIONS.filter { it.endVersion <= 19 }.forEach { it.migrate(db) }
                        db.execSQL("INSERT INTO entries (id, type, title, body, dueDay, originalDay, timeMinutes, priority, tags, rollovers, status, createdAt, updatedAt, deleted) VALUES ('a', 'ONE_TIME', 'Отправить отчёт', '- [x] собрать логи', 100, 100, NULL, 2, 'работа', 0, 'OPEN', 1, 2, 0)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase
        helper.close()
        val room = Room.databaseBuilder(context, PinDatabase::class.java, name)
            .addMigrations(*PinDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val entry = room.entries().get("a")!!
            assertEquals("Отправить отчёт", entry.title)
            assertEquals("- [x] собрать логи", entry.body)
            assertNull(entry.comments)
            // Новая колонка записывается и читается.
            val stored = "2026-12-16T06:30:00Z | | позвонил — обещали к пятнице"
            room.entries().upsert(entry.copy(comments = stored))
            assertEquals(stored, room.entries().get("a")!!.comments)
            assertEquals("позвонил — обещали к пятнице", room.entries().get("a")!!.commentList.single().text)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }

    /** 1.17: у людей и списков появляется extra для неизвестных полей файла; строки, бывшие до обновления, остаются на месте. */
    @Test
    fun `миграция 18 → 23 — люди, контакты и списки`() = runBlocking {
        val name = "migration-test-18.db"
        context.deleteDatabase(name)
        // База версии 18 без Room: схема 0.1 и те же миграции по одной, до 18-й включительно.
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(18) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        v1.forEach(db::execSQL)
                        PinDatabase.MIGRATIONS.filter { it.endVersion <= 18 }.forEach { it.migrate(db) }
                        db.execSQL("INSERT INTO people (id, name, relation, note, createdAt, updatedAt, deleted) VALUES ('p1', 'Аня', 'wife', 'любит кофе', 1, 2, 0)")
                        db.execSQL("INSERT INTO lists (id, name, color, sortOrder, createdAt, updatedAt, deleted) VALUES ('l1', 'Дом', 'GREEN', 3, 1, 2, 0)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        )
        helper.writableDatabase
        helper.close()
        val room = Room.databaseBuilder(context, PinDatabase::class.java, name)
            .addMigrations(*PinDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val person = room.people().get("p1")!!
            assertEquals("Аня", person.name)
            assertEquals("любит кофе", person.note)
            assertNull(person.gender)
            assertNull(person.spouseId)
            assertNull(person.spouseUpdatedAt)
            assertNull(person.phone)
            assertNull(person.socialLinks)
            val updated = person.copy(gender = "female", phone = "+7 123", socialLinks = "https://example.org", spouseId = "p2", spouseUpdatedAt = 1234)
            room.people().upsert(updated)
            assertEquals(updated, room.people().get("p1"))
            assertNull(person.extra)
            val list = room.lists().get("l1")!!
            assertEquals("Дом", list.name)
            assertEquals(3, list.sortOrder)
            assertNull(list.extra)
            // Новая колонка записывается и читается.
            room.people().upsert(person.copy(extra = """{"ник":"anya"}"""))
            assertEquals("""{"ник":"anya"}""", room.people().get("p1")!!.extra)
        } finally {
            room.close()
            context.deleteDatabase(name)
        }
    }
}
