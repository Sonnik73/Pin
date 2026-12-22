package com.sonnik.pin.ecosystem

import android.database.Cursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.sonnik.ecosystem.contract.EcosystemContract.Tasks
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.ContactDraft
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.data.PinDatabase
import com.sonnik.pin.data.RecordEdits
import com.sonnik.pin.data.TaskDraft
import com.sonnik.pin.engine.Priority
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinProviderTest {
    private val app: PinApp = ApplicationProvider.getApplicationContext()
    private val provider = Robolectric.buildContentProvider(PinProvider::class.java).create(Tasks.AUTHORITY).get()

    private fun query(uri: String, projection: Array<String>? = null): Cursor = provider.query(Uri.parse(uri), projection, null, null, null)

    private fun Cursor.rows(): List<Map<String, String?>> = use { c ->
        buildList {
            while (c.moveToNext()) add(c.columnNames.associateWith { c.getString(c.getColumnIndexOrThrow(it)) })
        }
    }

    @Test
    fun `info, сводки дней и выполнения`() = runBlocking {
        val repo = app.repository
        val today = repo.logicalDay().today()
        val a = repo.create(TaskDraft("Секретная задача", day = today, priority = Priority.HIGH))
        repo.create(TaskDraft("Ещё одна", day = today))
        repo.setDone(a, true)

        val info = query(Tasks.Info.URI).rows().single()
        assertEquals("1", info[Tasks.Info.SCHEMA_VERSION])
        assertEquals("240", info[Tasks.Info.DAY_BOUNDARY_MINUTES])
        assertTrue(info.getValue(Tasks.Info.LAST_CHANGED_AT)!!.toLong() > 0)

        val days = query("${Tasks.DayStats.URI}?from=${today - 2}&to=$today").rows()
        assertEquals(listOf(today - 2, today - 1, today).map(Long::toString), days.map { it[Tasks.DayStats.DAY] })
        val last = days.last()
        assertEquals("2", last[Tasks.DayStats.PLANNED])
        assertEquals("1", last[Tasks.DayStats.DONE])
        assertEquals("1", last[Tasks.DayStats.DONE_ON_TIME])
        assertEquals("1", last[Tasks.DayStats.IMPORTANT_DONE])
        assertEquals(7, query(Tasks.DayStats.URI).rows().size)

        val done = query("${Tasks.Completions.URI}?since=0").rows().single()
        assertEquals(Tasks.Completions.KIND_ONE_TIME, done[Tasks.Completions.KIND])
        assertEquals("1", done[Tasks.Completions.ON_TIME])
        assertEquals("2", done[Tasks.Completions.PRIORITY])
        // Никаких названий наружу.
        assertTrue(done.values.none { it?.contains("Секретная") == true })

        val projected = query(Tasks.DayStats.URI, arrayOf(Tasks.DayStats.DONE, Tasks.DayStats.DAY))
        assertEquals(listOf(Tasks.DayStats.DONE, Tasks.DayStats.DAY), projected.columnNames.toList())
        projected.close()
    }

    @Test
    fun `двор доступен только Крепости с согласия владельца и не раскрывает тексты задач и заметок`() = runBlocking {
        val repo = app.repository
        val id = repo.savePerson(null, "Аня", "OTHER", "Личная заметка", null, emptyList())
        val day = repo.logicalDay().today()
        val task = repo.create(TaskDraft("Секретная задача", day = day, personIds = listOf(id)))
        val courtyard = Tasks.Courtyard
        fun denied() {
            val error = runCatching { query(courtyard.URI).close() }.exceptionOrNull()
            assertTrue("Запрос должен завершаться отказом в доступе", error is SecurityException)
        }

        shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
        denied()
        PinProvider.setCourtEnabled(app, true)
        try {
            shadowOf(provider).setCallingPackage("com.example.other")
            denied()
            shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
            val expected = mapOf("person_id" to id, "name" to "Аня", "open_count" to "1", "done_count" to "0", "spouse_id" to null)
            assertEquals(expected, query(courtyard.URI).rows().single())
            repo.setDone(task, true)
            assertEquals(expected + mapOf("open_count" to "0", "done_count" to "1"), query(courtyard.URI).rows().single())
        } finally {
            PinProvider.setCourtEnabled(app, false)
        }
        denied()
    }

    private fun spouses(): Map<String, String?> {
        val columns = arrayOf("spouse_id", "person_id")
        return query(Tasks.Courtyard.URI, columns).use { c ->
            assertEquals(columns.toList(), c.columnNames.toList())
            buildMap {
                while (c.moveToNext()) {
                    assertEquals(if (c.isNull(0)) Cursor.FIELD_TYPE_NULL else Cursor.FIELD_TYPE_STRING, c.getType(0))
                    put(c.getString(1), c.getString(0))
                }
            }
        }
    }

    @Test
    fun `семьи требуют отдельного согласия, отзыв и отключение двора скрывают пары`() = runBlocking {
        val repo = app.repository
        val b = repo.savePerson(null, "Борис", "OTHER", "", null, emptyList())
        val a = repo.savePerson(null, "Анна", "OTHER", "Личные записи", null, emptyList(),
            ContactDraft(phone = "12345", socialLinks = "https://example.org", spouseId = b))
        val hidden = mapOf(a to null, b to null)
        shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
        PinProvider.setFamiliesEnabled(app, true) // Нельзя выдать разрешение заранее.
        PinProvider.setCourtEnabled(app, true)
        try {
            assertFalse(PinProvider.familiesEnabled(app))
            assertEquals(hidden, spouses())
            val old = arrayOf("person_id", "name", "open_count", "done_count")
            val columns = old.toList() + "spouse_id"
            assertEquals(columns, Tasks.Courtyard.COLUMNS.toList())
            val before = query(Tasks.Courtyard.URI, old).rows()
            changed { PinProvider.setFamiliesEnabled(app, true) }
            assertEquals(before, query(Tasks.Courtyard.URI, old).rows())
            val rows = query(Tasks.Courtyard.URI).rows()
            assertEquals(columns, rows.first().keys.toList())
            assertEquals(mapOf(a to b, b to a), rows.associate { it["person_id"] to it["spouse_id"] })
            assertTrue(rows.all { it["open_count"] == "0" && it["done_count"] == "0" })
            for (privateColumn in listOf("phone", "social_links", "note")) {
                val error = runCatching { query(Tasks.Courtyard.URI, arrayOf(privateColumn)).close() }.exceptionOrNull()
                assertTrue(error is IllegalArgumentException)
            }
            shadowOf(provider).setCallingPackage("com.example.other")
            assertTrue(runCatching { spouses() }.exceptionOrNull() is SecurityException)
            shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
            changed { PinProvider.setFamiliesEnabled(app, false) }
            assertEquals(hidden, spouses())
            assertTrue(query(Tasks.Courtyard.URI).rows().all { it.getValue("spouse_id") == null })
            changed { PinProvider.setFamiliesEnabled(app, true) }
            changed { PinProvider.setCourtEnabled(app, false) }
            assertTrue(runCatching { spouses() }.exceptionOrNull() is SecurityException)
            PinProvider.setCourtEnabled(app, true)
            assertEquals(hidden, spouses())
        } finally {
            PinProvider.setCourtEnabled(app, false)
        }
    }

    private suspend fun changed(action: suspend () -> Unit) {
        fun notifications() = shadowOf(app.contentResolver).notifiedUris.count { it.uri == Uri.parse(Tasks.BASE_URI) }
        val before = notifications()
        action()
        assertTrue("Нет уведомления для ${Tasks.BASE_URI}", notifications() > before)
    }

    @Test
    fun `создание, смена, разрыв и удаление пары сохраняют дни рождения и общие дела`() = runBlocking {
        val repo = app.repository
        val birthday = RecordEdits.Birthday(3, 5, 1990)
        val a = repo.savePerson(null, "Анна", "OTHER", "", birthday, listOf(1))
        val b = repo.savePerson(null, "Борис", "OTHER", "", null, emptyList())
        val c = repo.savePerson(null, "Виктор", "OTHER", "", null, emptyList())
        suspend fun link(id: String?) = changed {
            repo.savePerson(a, "Анна", "OTHER", "", birthday, listOf(1), ContactDraft(spouseId = id))
        }
        val task = repo.create(TaskDraft("Общее дело", day = repo.logicalDay().today(), personIds = listOf(a, b)))
        shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
        PinProvider.setCourtEnabled(app, true)
        PinProvider.setFamiliesEnabled(app, true)
        try {
            link(b)
            assertEquals(mapOf(a to b, b to a, c to null), spouses())
            val open = query(Tasks.Courtyard.URI).rows().associate { it["person_id"] to it["open_count"] }
            assertEquals(mapOf(a to "1", b to "1", c to "0"), open)
            link(c)
            assertEquals(mapOf(a to c, b to null, c to a), spouses())
            repo.setDone(task, true)
            val done = query(Tasks.Courtyard.URI).rows().associate { it["person_id"] to it["done_count"] }
            assertEquals(mapOf(a to "1", b to "1", c to "0"), done)
            link(null)
            assertEquals(mapOf(a to null, b to null, c to null), spouses())
            link(c)
            changed { repo.deletePerson(c) }
            assertEquals(mapOf(a to null, b to null), spouses())
            assertTrue(repo.peopleBirthdays().getValue("Анна"))
        } finally {
            PinProvider.setCourtEnabled(app, false)
        }
    }

    @Test
    fun `двор не достраивает односторонние, удалённые и ошибочные связи`() = runBlocking {
        // Записываем напрямую, минуя автоматическое связывание супругов в редакторе и при импорте.
        val db = PinDatabase.create(app)
        try {
            suspend fun person(id: String, spouse: String?, deleted: Boolean = false) {
                db.people().upsert(PersonEntity(id, id, "OTHER", createdAt = 1, updatedAt = 1, spouseId = spouse, deleted = deleted))
            }
            person("a", "b")
            person("b", null)
            person("c", "d")
            person("d", "c", deleted = true)
            person("e", "e")
            person("f", "missing")
            shadowOf(provider).setCallingPackage("com.sonnik.garnizon")
            PinProvider.setCourtEnabled(app, true)
            PinProvider.setFamiliesEnabled(app, true)
            assertEquals(mapOf("a" to null, "b" to null, "c" to null, "e" to null, "f" to null), spouses())
        } finally {
            PinProvider.setCourtEnabled(app, false)
            db.close()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `неизвестный путь`() {
        query(Tasks.BASE_URI + "secrets")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `неизвестная колонка`() {
        query(Tasks.Info.URI, arrayOf("title"))
    }

    @Test(expected = UnsupportedOperationException::class)
    fun `запись запрещена`() {
        provider.delete(Uri.parse(Tasks.Info.URI), null, null)
    }
}
