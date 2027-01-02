package com.sonnik.pin.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

data class OpenCount(val type: String, val total: Int)
data class EventCount(
    val day: Long, val kind: String, val event: String, val total: Int,
    val onTimeCount: Int, val importantCount: Int, val withoutRollovers: Int,
)

@Dao
interface EntryDao {
    @Query("SELECT * FROM entries WHERE deleted = 0 AND dueDay IS NOT NULL")
    fun observeDated(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE deleted = 0")
    fun observeAll(): Flow<List<EntryEntity>>

    @Query("SELECT * FROM entries WHERE type = 'NOTE' AND deleted = 0 AND (instr(body, '[[tasks/') > 0 OR instr(body, '[[plans/') > 0)")
    suspend fun linkedNotes(): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE deleted = 0")
    suspend fun all(): List<EntryEntity>

    // Сохраняем нестандартные написания импортированных типов для EntryType.parse.
    @Query("SELECT * FROM entries WHERE deleted = 0 AND type NOT IN (:otherTypes)")
    suspend fun habitCandidates(otherTypes: List<String>): List<EntryEntity>

    /** Варианты вложений при конфликте находятся в extra, даже когда основной список пуст. */
    @Query("SELECT * FROM entries WHERE deleted = 0 AND (attachments IS NOT NULL OR extra IS NOT NULL)")
    suspend fun attachmentCandidates(): List<EntryEntity>

    @Query("SELECT * FROM entries")
    suspend fun allWithDeleted(): List<EntryEntity>

    /** Дни рождения всех людей, включая удалённые (чтобы воскресить, а не задвоить), — снимок справочника для общих правил (RecordEdits.PeopleBook). */
    @Query("SELECT * FROM entries WHERE type = 'BIRTHDAY'")
    suspend fun birthdays(): List<EntryEntity>

    /** Всё человека (день рождения, подарки, задачи, где он ответственный — один или один из нескольких) — включая помеченные удалёнными. */
    // Из нескольких — точное совпадение целого id между запятыми: id, написанные руками, бывают частью другого id.
    @Query("SELECT * FROM entries WHERE personId = :personId OR instr(',' || personIds || ',', ',' || :personId || ',') > 0")
    suspend fun forPerson(personId: String): List<EntryEntity>

    /** Записи, в «чужих» полях которых остались поля ответственных (см. [com.sonnik.pin.data.PinRepository.adoptResponsibles]). */
    @Query("SELECT * FROM entries WHERE extra LIKE '%people%'")
    suspend fun withStrayResponsibles(): List<EntryEntity>

    /** Записи списка (проекта) — включая помеченные удалёнными. */
    @Query("SELECT * FROM entries WHERE listId = :listId")
    suspend fun forList(listId: String): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE id = :id")
    suspend fun get(id: String): EntryEntity?

    @Query("SELECT id FROM entries WHERE id IN (:ids)")
    suspend fun existingIds(ids: List<String>): List<String>

    @Query("SELECT * FROM entries WHERE id IN (:ids)")
    suspend fun byIds(ids: List<String>): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE deleted = 0 AND status = 'OPEN' AND dueDay IS NOT NULL AND dueDay < :today")
    suspend fun openBefore(today: Long): List<EntryEntity>

    @Query("SELECT * FROM entries WHERE deleted = 0 AND status = 'OPEN' AND dueDay IS NOT NULL")
    suspend fun openDated(): List<EntryEntity>

    @Query("""
        SELECT type, COUNT(*) AS total FROM entries
        WHERE deleted = 0 AND disabled = 0 AND status = 'OPEN' AND dueDay <= :today GROUP BY type
    """)
    suspend fun openCounts(today: Long): List<OpenCount>

    /** Периодические после отметки: следующий повтор уже открыт, а сохранённого описания выполненного нет — см. [withoutLeftoverChecks]. */
    @Query("SELECT * FROM entries WHERE deleted = 0 AND status = 'OPEN' AND completedDay IS NOT NULL AND completedBody IS NULL")
    suspend fun openWithoutCompletedBody(): List<EntryEntity>

    /** Периодические, застрявшие «выполненными» (см. [revived]). */
    @Query("SELECT * FROM entries WHERE deleted = 0 AND type = 'RECURRING' AND status = 'DONE'")
    suspend fun doneRecurring(): List<EntryEntity>

    /** Сколько записей выполнено в логический день [day]. */
    @Query("SELECT COUNT(*) FROM entries WHERE deleted = 0 AND completedDay = :day")
    suspend fun doneCount(day: Long): Int

    @Upsert
    suspend fun upsert(entry: EntryEntity)

    @Upsert
    suspend fun upsertAll(entries: List<EntryEntity>)
}

@Dao
interface PersonDao {
    @Query("SELECT * FROM people WHERE deleted = 0 ORDER BY name")
    fun observe(): Flow<List<PersonEntity>>

    @Query("SELECT * FROM people")
    suspend fun allWithDeleted(): List<PersonEntity>

    @Query("SELECT * FROM people WHERE id = :id")
    suspend fun get(id: String): PersonEntity?

    @Upsert
    suspend fun upsert(person: PersonEntity)
}

@Dao
interface ListDao {
    @Query("SELECT * FROM lists WHERE deleted = 0 ORDER BY sortOrder, name")
    fun observe(): Flow<List<ListEntity>>

    @Query("SELECT * FROM lists")
    suspend fun allWithDeleted(): List<ListEntity>

    @Query("SELECT * FROM lists WHERE id = :id")
    suspend fun get(id: String): ListEntity?

    @Upsert
    suspend fun upsert(list: ListEntity)
}

@Dao
interface JournalDao {
    @Insert
    suspend fun insert(event: JournalEntity): Long

    @Insert
    suspend fun insertAll(events: List<JournalEntity>)

    @Query("DELETE FROM journal WHERE entryId = :entryId AND event = :event AND day = :day")
    suspend fun delete(entryId: String, event: String, day: Long)

    // Как MdFiles.journalKey: миллисекунды отбрасываем вниз, в том числе до 1970 года.
    // Побеждает наименьший id, даже если его время внутри секунды позже.
    @Query("""
        DELETE FROM journal WHERE id NOT IN (
            SELECT MIN(id) FROM journal
            GROUP BY entryId, event, day, (at / 1000 - CASE WHEN at % 1000 < 0 THEN 1 ELSE 0 END)
        )
    """)
    suspend fun deleteDuplicates(): Int

    @Query("SELECT * FROM journal ORDER BY at, id")
    suspend fun all(): List<JournalEntity>

    // Для архива читаем таблицу последовательно. Журнал каждого месяца сортируется по at
    // при записи, при равном времени стабильная сортировка сохраняет порядок id.
    @Query("SELECT * FROM journal ORDER BY id")
    suspend fun forExport(): List<JournalEntity>

    @Query("SELECT * FROM journal ORDER BY at, id")
    fun observeAll(): Flow<List<JournalEntity>>

    /** Подробности за окно графика. Для старых дней нужен лишь факт события и долга,
     * поэтому берём по одному представителю одинаковых для Stats.streaks событий. */
    @Query("""
        SELECT * FROM journal WHERE day >= :from
        UNION ALL
        SELECT * FROM journal WHERE id IN (
            SELECT MIN(id) FROM journal
            WHERE day < :from AND event IN ('DONE', 'ROLLED', 'MISSED', 'FAILED')
              AND kind NOT IN ('HOLIDAY', 'HABIT', 'NOTE')
            GROUP BY day, kind, event, (rollovers = 0)
        )
        ORDER BY at, id
    """)
    fun observeStats(from: Long): Flow<List<JournalEntity>>

    @Query("SELECT entryId, day, at FROM journal WHERE kind = 'HABIT' AND event = 'DONE' AND day >= :from")
    fun observeHabitDoneSince(from: Long): Flow<List<RecordEdits.HabitMark>>

    @Query("SELECT * FROM journal WHERE entryId = :entryId AND kind = 'HABIT' AND event = 'DONE' AND day = :day LIMIT 1")
    suspend fun habitDoneOn(entryId: String, day: Long): JournalEntity?

    @Query("SELECT entryId, day, at FROM journal WHERE kind = 'HABIT' AND event = 'DONE' AND day BETWEEN :from AND :to")
    suspend fun habitDoneBetween(from: Long, to: Long): List<RecordEdits.HabitMark>

    @Query("SELECT * FROM journal WHERE day BETWEEN :from AND :to ORDER BY at, id")
    suspend fun between(from: Long, to: Long): List<JournalEntity>

    // Для статистики порядок событий не нужен. Не читаем полные строки и не сортируем их по времени.
    @Query("""
        SELECT day, kind, event, COUNT(*) AS total,
            SUM(onTime) AS onTimeCount, SUM(priority >= :high) AS importantCount,
            SUM(rollovers = 0) AS withoutRollovers
        FROM journal WHERE day BETWEEN :from AND :to AND event IN ('DONE','ROLLED','MISSED','FAILED')
        GROUP BY day, kind, event
    """)
    suspend fun dayCounts(from: Long, to: Long, high: Int): List<EventCount>

    @Query("SELECT * FROM journal WHERE entryId = :entryId AND event = 'DONE' ORDER BY at DESC, id DESC LIMIT 1")
    suspend fun lastDone(entryId: String): JournalEntity?

    /** «Надгробия» — снятые отметки записи за день: новая отметка не должна попасть в ту же секунду (см. PinRepository.markAt). */
    @Query("SELECT * FROM journal WHERE entryId = :entryId AND day = :day AND event LIKE '-%'")
    suspend fun tombstonesOf(entryId: String, day: Long): List<JournalEntity>

    /**
     * События переноса записей, которые ночной перенос может посчитать снова: сверки с уже записанными перед вставкой.
     * `ROLLED` — только с дня [from] (старше переноса не считаются), `MISSED` — все (повтор мог начаться давно).
     */
    @Query("SELECT * FROM journal WHERE entryId IN (:ids) AND ((event = 'ROLLED' AND day >= :from) OR event = 'MISSED')")
    suspend fun rolloverEventsOf(ids: List<String>, from: Long): List<JournalEntity>

    @Query("SELECT * FROM journal WHERE entryId = :entryId AND event = 'FAILED' ORDER BY day DESC, at DESC, id DESC LIMIT 1")
    suspend fun lastFailed(entryId: String): JournalEntity?

    /** Выполнения, пропуски и «не получилось» одной записи — «История повторов», новые сверху. */
    @Query("SELECT * FROM journal WHERE entryId = :entryId AND event IN ('DONE', 'MISSED', 'FAILED') ORDER BY day DESC, at DESC, id DESC")
    fun observeHistory(entryId: String): Flow<List<JournalEntity>>

    @Upsert
    suspend fun upsertAll(events: List<JournalEntity>)

    @Query("DELETE FROM journal WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM journal WHERE event = 'DONE' AND at >= :since ORDER BY at, id")
    suspend fun doneSince(since: Long): List<JournalEntity>

    // Из предыдущих дней календарю нужны только поздравления, отмеченные заранее.
    @Query("""
        SELECT * FROM journal WHERE event = 'DONE' AND day BETWEEN :earliest AND :to
        AND (day >= :from OR (kind = 'BIRTHDAY' AND occurrenceDay BETWEEN :from AND :to))
    """)
    fun observeDone(from: Long, to: Long, earliest: Long): Flow<List<JournalEntity>>
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM settings WHERE id = 0")
    fun observe(): Flow<SettingsEntity?>

    @Query("SELECT * FROM settings WHERE id = 0")
    suspend fun get(): SettingsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(settings: SettingsEntity)
}

@Database(
    entities = [EntryEntity::class, JournalEntity::class, SettingsEntity::class, PersonEntity::class, ListEntity::class],
    version = 23,
    exportSchema = true,
)
abstract class PinDatabase : RoomDatabase() {
    abstract fun entries(): EntryDao
    abstract fun journal(): JournalDao
    abstract fun settings(): SettingsDao
    abstract fun people(): PersonDao
    abstract fun lists(): ListDao

    companion object {
        /** 0.2: периодические задачи и настройки уведомлений. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN repeatRule TEXT")
                db.execSQL("ALTER TABLE entries ADD COLUMN repeatAnchor INTEGER")
                db.execSQL("ALTER TABLE journal ADD COLUMN occurrenceDay INTEGER")
                db.execSQL("ALTER TABLE settings ADD COLUMN morningEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE settings ADD COLUMN morningMinutes INTEGER NOT NULL DEFAULT 480")
                db.execSQL("ALTER TABLE settings ADD COLUMN lastMorningDay INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN remindersEnabled INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE settings ADD COLUMN lastReminderAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN notificationsAsked INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 0.3: люди, дни рождения, праздники, подарки, планы. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf("personId TEXT", "birthYear INTEGER", "remindDays TEXT", "giftStatus TEXT", "price TEXT", "link TEXT",
                    "occasionId TEXT", "planScope TEXT", "disabled INTEGER NOT NULL DEFAULT 0")
                    .forEach { db.execSQL("ALTER TABLE entries ADD COLUMN $it") }
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `people` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `relation` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `deleted` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /** 0.4: неизвестные поля .md-файлов. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN extra TEXT")
            }
        }

        /** 0.9: синхронизация с Google Диском. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN syncEnabled INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN lastSyncAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN lastSyncError TEXT")
            }
        }

        /** 0.20: напоминание заранее и «отложить». */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN remindBefore INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE entries ADD COLUMN snoozeUntil INTEGER")
            }
        }

        /** 0.24: списки (проекты). */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN listId TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `lists` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `color` TEXT NOT NULL, " +
                        "`sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`deleted` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
            }
        }

        /** 0.52: вложения к задачам. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN attachments TEXT")
            }
        }

        /** 0.71: несколько напоминаний у задачи. Старые записи (null) напоминают, как раньше, — за remindBefore. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN reminders TEXT")
            }
        }

        /** 0.72: важные даты и периоды. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN momentDay INTEGER")
                db.execSQL("ALTER TABLE entries ADD COLUMN momentEnd INTEGER")
                db.execSQL("ALTER TABLE entries ADD COLUMN momentGroup TEXT")
            }
        }

        /** 0.75: период важной даты «по настоящее время». */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN momentOngoing INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** 0.77: «Напоминать каждый…» у важной даты. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN momentRemind TEXT")
            }
        }

        /** 0.85: отпечаток Pin.zip — синхронизация без изменений не разбирает файл заново. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN fileSyncHash TEXT")
            }
        }

        /** 0.87: индексы под частые запросы — «Сегодня»/календарь, люди, счётчик выполненных. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_deleted_dueDay` ON `entries` (`deleted`, `dueDay`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_personId` ON `entries` (`personId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_entries_completedDay` ON `entries` (`completedDay`)")
            }
        }

        /** 0.91: размер и время документа Pin.zip — быстрая сверка без чтения файла. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE settings ADD COLUMN fileSyncStat TEXT")
            }
        }

        /** 0.97: описание выполненного повтора периодической задачи — новый повтор начинается с чистым списком. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN completedBody TEXT")
            }
        }

        /** 0.98: пункты списка в событии выполнения — «История повторов» и «Подпункты» в «Итогах». */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE journal ADD COLUMN itemsDone INTEGER")
                db.execSQL("ALTER TABLE journal ADD COLUMN itemsTotal INTEGER")
            }
        }

        /** 1.08: несколько ответственных за задачу — id через запятую. Существующие записи не переписываются: один ответственный лежит в прежнем поле. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN personIds TEXT")
            }
        }

        /** 1.17: неизвестные поля людей и списков из .md-файлов — как у записи с 0.4 (extra). */
        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE people ADD COLUMN extra TEXT")
                db.execSQL("ALTER TABLE lists ADD COLUMN extra TEXT")
            }
        }

        /** 1.20: комментарии к задаче — по строке на комментарий; у записей, бывших до обновления, их нет. */
        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN comments TEXT")
            }
        }

        /** 1.28: контактные данные и взаимная связь двух карточек. */
        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE people ADD COLUMN phone TEXT")
                db.execSQL("ALTER TABLE people ADD COLUMN socialLinks TEXT")
                db.execSQL("ALTER TABLE people ADD COLUMN spouseId TEXT")
                db.execSQL("ALTER TABLE people ADD COLUMN spouseUpdatedAt INTEGER")
            }
        }

        /** Старые записи остаются без уведомлений, пока пользователь сам их не добавит. */
        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE entries ADD COLUMN untimedReminders INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE settings ADD COLUMN untimedMinutes INTEGER NOT NULL DEFAULT 540")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE people ADD COLUMN gender TEXT")
            }
        }

        val MIGRATIONS = arrayOf<Migration>(
            MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
            MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
            MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21, MIGRATION_21_22, MIGRATION_22_23,
        )

        fun create(context: Context): PinDatabase =
            Room.databaseBuilder(context, PinDatabase::class.java, "pin.db").addMigrations(*MIGRATIONS).build()
    }
}
