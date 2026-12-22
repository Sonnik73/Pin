package com.sonnik.pin.ecosystem

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import com.sonnik.ecosystem.contract.EcosystemContract.Tasks
import com.sonnik.pin.BuildConfigInfo
import com.sonnik.pin.PinApp
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.runBlocking

/**
 * Данные задач для приложений экосистемы (Крепость): только чтение. Имена доступны отдельно с согласия владельца.
 * Доступ — по разрешению экосистемы (signature), см. AndroidManifest и docs/CONTRACT.md.
 */
class PinProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private val app: PinApp get() = context!!.applicationContext as PinApp

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val repo = app.repository
        val path = uri.pathSegments.singleOrNull() ?: throw IllegalArgumentException("Неизвестный путь: $uri")
        val cursor = runBlocking {
            // Перенос детерминирован: досчитываем, чтобы вчерашние долги попали в цифры даже без открытия Pin.
            repo.rollover()
            when (path) {
                Tasks.Info.PATH -> {
                    val settings = repo.settings()
                    rows(Tasks.Info.COLUMNS, projection) {
                        add(
                            mapOf(
                                Tasks.Info.SCHEMA_VERSION to Tasks.SCHEMA_VERSION,
                                Tasks.Info.APP_VERSION to BuildConfigInfo.versionName(context!!),
                                Tasks.Info.LAST_CHANGED_AT to settings.lastChangedAt,
                                Tasks.Info.DAY_BOUNDARY_MINUTES to settings.dayBoundaryMinutes,
                            ),
                        )
                    }
                }
                Tasks.Courtyard.PATH -> {
                    if (callingPackage != "com.sonnik.garnizon" || !courtEnabled(app)) {
                        throw SecurityException(tr("Доступ к жителям закрыт"))
                    }
                    val residents = repo.courtyard()
                    // Берём обе стороны из одного снимка живых людей, включая людей без задач.
                    // Односторонние ссылки при чтении не восстанавливаем.
                    val spouses = if (familiesEnabled(app) && (projection == null || Tasks.Courtyard.SPOUSE_ID in projection)) {
                        residents.associate { it.person.id to it.person.spouseId }
                    } else emptyMap()
                    rows(Tasks.Courtyard.COLUMNS, projection) {
                        residents.forEach { r ->
                            val id = r.person.id
                            add(mapOf(
                                Tasks.Courtyard.ID to id,
                                Tasks.Courtyard.NAME to r.person.name,
                                Tasks.Courtyard.OPEN to r.open,
                                Tasks.Courtyard.DONE to r.done,
                                Tasks.Courtyard.SPOUSE_ID to spouses[id]?.takeIf { it != id && spouses[it] == id },
                            ))
                        }
                    }
                }
                Tasks.DayStats.PATH -> {
                    val today = repo.logicalDay().today()
                    val to = uri.longParam(Tasks.PARAM_TO) ?: today
                    val from = uri.longParam(Tasks.PARAM_FROM) ?: (to - Tasks.DEFAULT_PERIOD_DAYS + 1)
                    val stats = if (!rangeOk(from, to)) emptyList() else repo.dayStats(from, to)
                    rows(Tasks.DayStats.COLUMNS, projection) {
                        stats.forEach { d ->
                            add(
                                mapOf(
                                    Tasks.DayStats.DAY to d.day,
                                    Tasks.DayStats.PLANNED to d.planned,
                                    Tasks.DayStats.DONE to d.done,
                                    Tasks.DayStats.DONE_ON_TIME to d.doneOnTime,
                                    Tasks.DayStats.ROLLED_OVER to d.rolledOver,
                                    Tasks.DayStats.MISSED to d.missed,
                                    Tasks.DayStats.IMPORTANT_DONE to d.importantDone,
                                ),
                            )
                        }
                    }
                }
                Tasks.Habits.PATH -> {
                    val today = repo.logicalDay().today()
                    val to = uri.longParam(Tasks.PARAM_TO) ?: today
                    val from = uri.longParam(Tasks.PARAM_FROM) ?: (to - Tasks.DEFAULT_PERIOD_DAYS + 1)
                    val days = if (!rangeOk(from, to)) emptyList() else repo.habitDays(from, to)
                    rows(Tasks.Habits.COLUMNS, projection) {
                        days.forEach { (day, done, scheduled) ->
                            add(mapOf(Tasks.Habits.DAY to day, Tasks.Habits.DONE to done, Tasks.Habits.SCHEDULED to scheduled))
                        }
                    }
                }
                Tasks.Focus.PATH -> {
                    val today = repo.logicalDay().today()
                    val to = uri.longParam(Tasks.PARAM_TO) ?: today
                    val from = uri.longParam(Tasks.PARAM_FROM) ?: (to - Tasks.DEFAULT_PERIOD_DAYS + 1)
                    val days = if (!rangeOk(from, to)) emptyList() else repo.focusDays(from, to)
                    rows(Tasks.Focus.COLUMNS, projection) {
                        days.forEach { (day, minutes, sessions) ->
                            add(mapOf(Tasks.Focus.DAY to day, Tasks.Focus.MINUTES to minutes, Tasks.Focus.SESSIONS to sessions))
                        }
                    }
                }
                Tasks.Completions.PATH -> {
                    val since = uri.longParam(Tasks.PARAM_SINCE) ?: (repo.now() - Tasks.DEFAULT_PERIOD_DAYS * DAY_MS)
                    val done = repo.completionsSince(since)
                    rows(Tasks.Completions.COLUMNS, projection) {
                        done.forEach { j ->
                            add(
                                mapOf(
                                    Tasks.Completions.COMPLETION_ID to j.id,
                                    Tasks.Completions.COMPLETED_AT to j.at,
                                    Tasks.Completions.DAY to j.day,
                                    Tasks.Completions.KIND to (EntryType.parse(j.kind) ?: EntryType.ONE_TIME).contractKind,
                                    Tasks.Completions.ON_TIME to if (j.onTime) 1 else 0,
                                    Tasks.Completions.ROLLOVERS to j.rollovers,
                                    Tasks.Completions.PRIORITY to j.priority,
                                ),
                            )
                        }
                    }
                }
                else -> throw IllegalArgumentException("Неизвестный путь: $uri")
            }
        }
        context?.let { cursor.setNotificationUri(it.contentResolver, Uri.parse(Tasks.BASE_URI)) }
        return cursor
    }

    private fun Uri.longParam(name: String): Long? {
        val raw = getQueryParameter(name) ?: return null
        return raw.toLongOrNull() ?: throw IllegalArgumentException("Параметр $name должен быть числом: $raw")
    }

    /** Курсор с колонками из [projection] (в его порядке) или всеми [all]. */
    private inline fun rows(all: Array<String>, projection: Array<out String>?, fill: MutableList<Map<String, Any?>>.() -> Unit): MatrixCursor {
        val columns = projection?.toList() ?: all.toList()
        columns.firstOrNull { it !in all }?.let { throw IllegalArgumentException("Неизвестная колонка: $it") }
        val data = ArrayList<Map<String, Any?>>().apply(fill)
        return MatrixCursor(columns.toTypedArray(), data.size).apply {
            data.forEach { row -> addRow(columns.map { row[it] }) }
        }
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Только чтение")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Только чтение")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("Только чтение")

    companion object {
        private fun preferences(context: Context) = context.getSharedPreferences("courtyard", Context.MODE_PRIVATE)

        fun courtEnabled(context: Context) = preferences(context).getBoolean("enabled", false)

        fun familiesEnabled(context: Context) = courtEnabled(context) && preferences(context).getBoolean("families", false)

        fun setCourtEnabled(context: Context, enabled: Boolean) {
            val editor = preferences(context).edit().putBoolean("enabled", enabled)
            if (!enabled) editor.remove("families")
            editor.apply()
            notifyChanged(context)
        }

        fun setFamiliesEnabled(context: Context, enabled: Boolean) {
            if (!courtEnabled(context) || familiesEnabled(context) == enabled) return
            preferences(context).edit().putBoolean("families", enabled).apply()
            notifyChanged(context)
        }

        private const val DAY_MS = 24L * 60 * 60 * 1000
        /** Больше двух лет за раз не отдаём — защита от случайно огромного запроса. */
        private const val MAX_DAYS = 800L

        /** Разность не должна переполняться: `Long.MAX_VALUE - Long.MIN_VALUE` даёт −1 и проходила прежнюю проверку — запрос шёл по диапазону длиной 2⁶⁴. */
        fun rangeOk(from: Long, to: Long): Boolean = from in 0..to && to - from <= MAX_DAYS

        /** Сообщить читателям, что данные изменились. */
        fun notifyChanged(context: Context) {
            runCatching { context.contentResolver.notifyChange(Uri.parse(Tasks.BASE_URI), null) }
        }
    }
}
