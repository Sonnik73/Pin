package com.sonnik.pin.data

import androidx.room.withTransaction
import com.sonnik.pin.engine.JournalTable
import com.sonnik.pin.engine.MdDoc
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Разбор архива и применение к актуальным данным одной транзакцией Room. */
internal class ArchiveImport(private val db: PinDatabase) {
    private val entries = db.entries()
    private val journal = db.journal()
    private val peopleDao = db.people()
    private val listDao = db.lists()

    data class Result(val report: PinRepository.ImportReport, val changed: Boolean)

    suspend fun apply(
        files: List<Pair<String, String>>, zone: ZoneId, at: Long, onChanged: suspend () -> Unit,
    ): Result {
        var added = 0
        var updated = 0
        var unchanged = 0
        var same = 0
        var journalAdded = 0
        var detached = 0
        val mergedKeys = mutableSetOf<String>()
        val skipped = ArrayList<String>()
        fun sec(ms: Long) = ms / 1000
        fun changed() = added + updated + journalAdded + detached > 0
        // Разбор текстов не требует блокировки Room. Применение остаётся одной транзакцией.
        val (docs, rows) = withContext(Dispatchers.Default) {
            val parsed = files.map { (path, text) -> Triple(path, text, runCatching { MdFiles.parseFile(path, text) }.getOrNull()) }
            val events = parsed.filter { (path, _, doc) -> doc != null && MdFiles.isJournal(path, doc) }
                .flatMap { (_, text, _) -> JournalTable.parse(text, zone) }.map(MdFiles::journalEntity)
            parsed to events
        }
        db.withTransaction {
            val people = peopleDao.allWithDeleted().associateBy { it.id }.toMutableMap()
            for ((path, _, doc) in docs) {
                if (doc == null || !MdFiles.isPerson(doc)) continue
                val existing = doc.string("id")?.let { people[it] }
                val incoming = MdFiles.docToPerson(doc, existing, zone, at)
                if (incoming == null) { skipped += path; continue }
                val merged = RecordMerge.person(existing, incoming)
                when {
                    existing == null -> { peopleDao.upsert(merged); added++ }
                    merged != existing -> { peopleDao.upsert(merged); updated++ }
                    else -> unchanged++
                }
                people[merged.id] = merged
            }
            for (p in Spouses.reconcile(people.values.toList())) {
                if (people[p.id] != p) {
                    peopleDao.upsert(p)
                    people[p.id] = p
                    updated++
                }
            }
            val lists = listDao.allWithDeleted().associateBy { it.id }.toMutableMap()
            for ((path, _, doc) in docs) {
                if (doc == null || !MdFiles.isList(doc)) continue
                val existing = doc.string("id")?.let { lists[it] }
                val incoming = MdFiles.docToList(doc, existing, zone, at)
                if (incoming == null) { skipped += path; continue }
                val merged = RecordMerge.list(existing, incoming)
                when {
                    existing == null -> { listDao.upsert(merged); added++ }
                    merged != existing -> { listDao.upsert(merged); updated++ }
                    else -> unchanged++
                }
                lists[merged.id] = merged
            }
            val local = journal.all()
            val mergedJournal = MdFiles.mergeJournal(local + rows)
            val keptIds = mergedJournal.mapTo(HashSet()) { it.id }
            val stale = local.filterNot { it.id in keptIds }
            stale.forEach { journal.deleteById(it.id) }
            journalAdded += stale.size
            // Все записи — одним запросом, а не по запросу на файл.
            val byId = entries.allWithDeleted().associateByTo(HashMap()) { it.id }
            val peopleList = people.values.toList()
            val listList = lists.values.toList()
            for ((path, _, doc) in docs) {
                if (doc == null) { skipped += path; continue }
                if (MdFiles.isPerson(doc) || MdFiles.isList(doc)) continue
                if (MdFiles.isJournal(path, doc)) continue
                if (path.startsWith(".pin/")) continue
                val existing = doc.string("id")?.let { byId[it] }
                // Даже в старом файле может быть поле, которого это устройство ещё не видело.
                val fileUpdated = if (existing != null) doc.instant("updated", zone) else null
                val tracked = existing?.extra?.contains(TaskMerge.KEY) == true && TaskMerge.KEY in doc.fields
                if (!tracked && existing != null && fileUpdated != null && sec(fileUpdated) < sec(existing.updatedAt)) { unchanged++; continue }
                val tie = existing != null && fileUpdated != null && sec(fileUpdated) == sec(existing.updatedAt)
                val incoming = MdFiles.docToEntry(doc, existing, peopleList, zone, at, listList)
                if (incoming == null) { skipped += path; continue }
                val merged = if (tracked) TaskMerge.merge(existing, incoming) else null
                when {
                    existing == null -> { entries.upsert(incoming); byId[incoming.id] = incoming; added++ }
                    merged != null -> {
                        if (TaskMerge.conflicts(merged).isEmpty()) mergedKeys += MdFiles.entryKey(merged.id)
                        if (sameContent(existing, merged) && sec(merged.updatedAt) == sec(existing.updatedAt)) same++
                        else { entries.upsert(merged); byId[merged.id] = merged; updated++ }
                    }
                    tie && TaskMerge.KEY !in doc.fields && existing.extra?.contains(TaskMerge.KEY) == true &&
                        TaskMerge.eligible(existing) && TaskMerge.eligible(incoming) -> unchanged++
                    tie && sameContent(incoming, existing) -> same++
                    incoming.updatedAt > existing.updatedAt || tie -> { entries.upsert(incoming); byId[incoming.id] = incoming; updated++ }
                    else -> unchanged++
                }
            }
            // У удалённых списков и людей записей не остаётся — даже у записей новее удаления (правка с устройства, которое его ещё не видело).
            val targets = DeletedTargets(peopleList, listList)
            val freed = byId.values.mapNotNull { e -> targets.detach(e).takeUnless { it === e } }
            if (freed.isNotEmpty()) {
                entries.upsertAll(freed)
                detached = freed.size
            }
            val fresh = mergedJournal.filter { it.id == 0L }
            journal.insertAll(fresh)
            journalAdded += fresh.size
            if (changed()) onChanged()
        }
        val report = PinRepository.ImportReport(added, updated, unchanged, journalAdded, skipped, same, mergedKeys)
        return Result(report, changed())
    }

    /** Одна и та же запись из файла и из базы: поля, которые хранит файл, равны (время создания и правки — не в счёт: в файле оно с точностью до секунды). */
    private fun sameContent(a: EntryEntity, b: EntryEntity): Boolean =
        a.copy(createdAt = 0, updatedAt = 0, snoozeUntil = null) == b.copy(createdAt = 0, updatedAt = 0, snoozeUntil = null)
}
