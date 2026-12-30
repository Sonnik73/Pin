package com.sonnik.pin.sync

import com.sonnik.pin.data.MdFiles
import com.sonnik.pin.data.Assignments
import kotlinx.coroutines.flow.first
import com.sonnik.pin.data.PinRepository
import com.sonnik.pin.engine.EntryType
import com.sonnik.pin.engine.Markdown
import com.sonnik.pin.engine.MdDoc
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import com.sonnik.pin.engine.tr

/** Копии конфликтов старше стольких дней удаляются после успешной синхронизации. */
const val CONFLICT_KEEP_DAYS = 30L

/** За одну синхронизацию удаляется не больше стольких копий конфликтов: чистка идёт понемногу, коротким пакетом запросов. */
const val CONFLICT_DELETE_BATCH = 20

/**
 * Итог синхронизации. [conflicts] — сколько копий проигравших версий появилось в `Pin/conflicts` за эту синхронизацию;
 * [renamed] — сколько файлов, переименованных руками на Диске, принято (имя человека, списка или заголовок записи этим сменено).
 */
data class SyncReport(val downloaded: Int, val uploaded: Int, val created: Int, val conflicts: Int, val renamed: Int = 0) {
    fun describe(): String = buildString {
        append(tr("Получено файлов: {0}, отправлено: {1}", downloaded, uploaded + created))
        if (conflicts > 0) append(tr(", конфликтов: {0} (копии — в папке Pin/conflicts)", conflicts))
    }
}

/** Хранилище, умеющее удалять файлы на Диске: им чистятся старые копии конфликтов ([SyncEngine]). Без него копии не трогаются. */
interface ConflictCleaner {
    suspend fun delete(file: RemoteFile)
}

/**
 * Синхронизация папки .md-файлов с Диском.
 *
 * 1. Скачиваются файлы, чьё содержимое отличается от локального (по MD5), и сливаются с базой: запись побеждает,
 *    если её `updated` новее; журнал объединяется без дублей.
 * 2. Если запись с последней синхронизации менялась и тут, и на Диске, проигравшая версия сохраняется копией
 *    в `Pin/conflicts` (такие файлы не читаются обратно). Копии старше 30 дней удаляются — понемногу за каждую
 *    успешную синхронизацию.
 * 3. Файл, переименованный руками на Диске при том же содержимом, не переименовывается обратно: новое имя становится
 *    именем человека, списка или заголовком записи.
 * 4. Локальные файлы, которых нет на Диске или которые отличаются, отправляются туда. Удаления — пометкой `deleted`.
 */
class SyncEngine(private val repo: PinRepository, private val store: DriveStore, private val zone: ZoneId) {
    /** Папки, которые заводит сам Pin: файл в другой папке туда положил пользователь, и оттуда Pin его не забирает. */
    private val PIN_FOLDERS: Set<String> = EntryType.values().mapTo(HashSet(), MdFiles::folderOf) + setOf("people", "lists", "journal")

    /** Дата впереди имени файла записи: `2026-12-15 Отчёт.md`. */
    private val DATE_PREFIX = Regex("""^\d{4}-\d{2}-\d{2} """)

    suspend fun sync(): SyncReport {
        val startedAt = repo.now()
        val lastSync = repo.settings().lastSyncAt
        val remoteAll = store.listAll()
        val remote = remoteAll.filter { !it.conflict && it.key != null }.groupBy { it.key!! }.mapValues { it.value.first() }

        // 1. Скачать отличающееся.
        val localBefore = repo.exportFiles(includeDeleted = true).associateBy { it.key }
        val changedRemote = remote.values.filter { r -> localBefore[r.key]?.let { md5Hex(it.text) != r.md5 } ?: true }
        val downloaded = changedRemote.map { r -> r to store.download(r) }
        val mergedKeys = if (downloaded.isNotEmpty()) {
            repo.importFiles(downloaded.map { (r, text) -> "${r.folder}/${r.name}" to text }).mergedKeys
        } else emptySet()
        // Состояние после импорта: нужно конфликтам и разбору переименований — выгружается один раз.
        var after: List<MdFiles.File>? = null
        suspend fun localAfter() = after ?: repo.exportFiles(includeDeleted = true).also { after = it }

        // 2. Конфликты: обе стороны менялись после прошлой синхронизации.
        var conflicts = 0
        if (lastSync > 0) {
            val localAfterByKey = localAfter().associateBy { it.key }
            for ((r, remoteText) in downloaded) {
                val key = r.key ?: continue
                if (key.startsWith("j:") || key in mergedKeys) continue
                val before = localBefore[key] ?: continue
                // Только по состоянию до импорта: после него запись уже несёт время версии с Диска.
                val localChanged = updatedOf(before.text) > lastSync
                if (r.modified <= lastSync || !localChanged || before.text == remoteText) continue
                val afterText = localAfterByKey[key]?.text
                val loser = if (afterText == remoteText || updatedOf(remoteText) > updatedOf(before.text)) before.text else remoteText
                val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm").withZone(zone).format(Instant.ofEpochMilli(startedAt))
                store.create("conflicts", "${r.name.removeSuffix(".md")} ${tr("(конфликт {0})", stamp)}.md", null, loser, conflict = true)
                conflicts++
            }
        }

        // Имя на Диске дал пользователь, и запись уже называется так — имя остаётся и при перезаписи файла: ключ → так ли это.
        val userNames = HashMap<String, Boolean>()

        // 3. Переименование руками — после конфликтов: те решаются по состоянию до переименования. Содержимое то же,
        //    а имя другое: новое имя становится именем человека, списка или заголовком записи. Правка идёт той же дорогой,
        //    что правка файла руками, — через импорт со временем startedAt: так новое имя уезжает и на другие устройства.
        val edits = ArrayList<Pair<String, String>>()
        val renamedPeople = ArrayList<Triple<String, String, String>>()
        for (file in localAfter()) {
            val r = remote[file.key] ?: continue
            // Журнал назван месяцом; файл с другим содержимым — не переименование.
            if (file.key.startsWith("j:") || r.name == file.name || r.md5 != md5Hex(file.text)) continue
            val name = nameFrom(file, r.name)
            userNames[file.key] = name != null
            if (name == null) continue
            val doc = MdDoc.parse(file.text)
            val entry = file.key.startsWith("e:")
            val field = if (entry) "title" else "name"
            val current = doc.string(field) ?: continue
            if (name == current) continue
            val fields = LinkedHashMap(doc.fields)
            fields[field] = name
            // Имя — часть записи: время правки меняется, иначе остальные устройства не узнали бы о переименовании.
            fields["updated"] = MdDoc.formatInstant(startedAt)
            edits += file.path to MdDoc(fields, doc.body).render()
            if (file.key.startsWith("p:")) renamedPeople += Triple(file.key.removePrefix("p:"), current, name)
        }
        val beforeRename = if (renamedPeople.isEmpty()) emptyList() else repo.people.first()
        if (edits.isNotEmpty()) repo.importFiles(edits)
        // Сначала проверяем, кому принадлежало имя. При обмене именами не переименовываем одну ссылку дважды.
        val afterRename = if (renamedPeople.isEmpty()) emptyList() else repo.people.first()
        for ((id, was, became) in renamedPeople) {
            if (Markdown.sameName(was, became) || afterRename.none { it.id == id && it.name == became }) continue
            val unique = Assignments.personIdFor(was, beforeRename) == id
            val stable = Assignments.needsAddress(id, became, beforeRename) || Assignments.needsAddress(id, became, afterRename)
            renameMentions(id, was, became, unique, stable)
        }
        if (edits.isNotEmpty()) after = null

        /** Имя на Диске дал пользователь (запись называется так же) — оно остаётся, когда Pin перезаписывает файл. */
        suspend fun userNamed(file: MdFiles.File, r: RemoteFile): Boolean = userNames[file.key] ?: (
            r.name != file.name && !file.key.startsWith("j:") &&
                nameFrom(file, r.name)?.let { it == MdDoc.parse(file.text).string(if (file.key.startsWith("e:")) "title" else "name") } == true
            )

        // 4. Отправить новое и изменённое.
        var uploaded = 0
        var created = 0
        val fresh = remote.toMutableMap()
        for (file in localAfter()) {
            val r = fresh[file.key]
            if (r == null) {
                fresh[file.key] = store.create(file.folder, file.name, file.key, file.text)
                created++
                continue
            }
            // Файл в своей папке пользователя остаётся в ней и после принятого переименования, и при следующих правках.
            val keepFolder = !file.key.startsWith("j:") && r.folder !in PIN_FOLDERS
            val keepName = r.name != file.name && userNamed(file, r)
            if (r.md5 != md5Hex(file.text)) {
                fresh[file.key] = store.update(r, if (keepFolder) r.folder else file.folder, if (keepName) r.name else file.name, file.text)
                uploaded++
            } else if ((r.name != file.name && !keepName) || (r.folder != file.folder && !keepFolder)) {
                // Имя не от пользователя (знаки, которые правило имён заменяет, пустое) или папка — не его: как раньше,
                // Pin называет файл по своему правилу и держит в своей папке; принятое измерение не трогается.
                fresh[file.key] = store.update(r, if (keepFolder) r.folder else file.folder, if (keepName) r.name else file.name, file.text)
                uploaded++
            }
        }
        repo.updateSettingsQuietly { it.copy(lastSyncAt = startedAt, lastSyncError = null) }
        cleanConflicts(remoteAll, startedAt)
        return SyncReport(downloaded.size, uploaded, created, conflicts, edits.size)
    }

    private fun updatedOf(text: String): Long = runCatching { MdDoc.parse(text).instant("updated", zone) }.getOrNull() ?: 0L

    /**
     * Как станет называться запись (человек, список), если принять имя файла с Диска; null — имя, какое Pin сам не пишет
     * (не «.md», знаки, заменяемые правилом имён, длиннее 80, пустое, у записи с датой в имени — без даты): принимать
     * нечего, файл переименовывается обратно. Дата впереди имени записи — только обозначение файла, в заголовок не идёт.
     */
    private suspend fun nameFrom(file: MdFiles.File, name: String): String? {
        if (!name.endsWith(".md")) return null
        val base = name.removeSuffix(".md")
        if (base.isBlank() || MdDoc.fileName(base) != base) return null
        if (!file.key.startsWith("e:")) return base
        val e = repo.get(file.key.removePrefix("e:")) ?: return null
        val dated = MdFiles.entryName(e) != e.title
        if (dated && !DATE_PREFIX.containsMatchIn(base)) return null
        return if (dated) base.substringAfter(' ') else base
    }

    /**
     * Следствия смены имени человека — как при переименовании в приложении ([com.sonnik.pin.data.RecordEdits.savePerson]):
     * в описаниях живых записей «[[Старое имя]]» → «[[Новое имя]]», заголовок дня рождения — с новым именем. Время правки
     * записей не двигается: это следствие переименования, а не правка задачи — иначе запись перебивала бы настоящие правки
     * с устройства, отставшего от синхронизации. Поэтому правка идёт через импорт с прежним «updated»: при равенстве
     * времени побеждает другое содержимое.
     */
    private suspend fun renameMentions(personId: String, was: String, became: String, unique: Boolean, stable: Boolean) {
        fun renamed(text: String): String? =
            if (unique) Markdown.renameMention(text, was, became, personId.takeIf { stable }) else null
        val birthday = repo.allEntries().firstOrNull { it.entryType == EntryType.BIRTHDAY && it.personId == personId }
        val edits = repo.exportFiles().mapNotNull { f ->
            if (!f.key.startsWith("e:")) return@mapNotNull null
            val doc = MdDoc.parse(f.text)
            val fields = LinkedHashMap(doc.fields)
            if (birthday != null && f.key == MdFiles.entryKey(birthday.id) && birthday.title.endsWith(was)) {
                fields["title"] = birthday.title.removeSuffix(was) + became
            }
            val body = renamed(doc.body)
            (doc.fields["completed_body"] as? String)?.let { done -> renamed(done)?.let { fields["completed_body"] = it } }
            if (body == null && fields == doc.fields) return@mapNotNull null
            f.path to MdDoc(fields, body ?: doc.body).render()
        }
        if (edits.isNotEmpty()) repo.importFiles(edits)
    }

    /**
     * Копии конфликтов старше [CONFLICT_KEEP_DAYS] дней — удалить, не больше [CONFLICT_DELETE_BATCH] за раз, старые раньше.
     * Неудача чистки — не ошибка синхронизации: данные уже сошлись, копии останутся до следующего раза.
     */
    private suspend fun cleanConflicts(all: List<RemoteFile>, now: Long) {
        val cleaner = store as? ConflictCleaner ?: return
        val until = now - TimeUnit.DAYS.toMillis(CONFLICT_KEEP_DAYS)
        try {
            // modified = 0 — время неизвестно: такую копию не трогаем.
            all.filter { it.conflict && it.modified in 1 until until }
                .sortedBy { it.modified }
                .take(CONFLICT_DELETE_BATCH)
                .forEach { cleaner.delete(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Неудача чистки не мешает отчёту: синхронизация данных уже прошла.
        }
    }
}
