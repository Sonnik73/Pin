package com.sonnik.pin.desktop

import com.sonnik.pin.data.Archive
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFile
import com.sonnik.pin.data.SharedFileSecret
import java.time.ZoneId

/** Выполняется под блокировкой общего файла. Не меняет состояние окна или очереди записи. */
internal class ArchiveWrite(
    private val secret: SharedFileSecret,
    private val pack: (PinData, ZoneId) -> ByteArray,
) {
    fun prepare(
        raw: ByteArray, edited: PinData, known: Pair<ByteArray, PinData>?, ready: ByteArray?, z: ZoneId,
    ): Pair<Pair<PinData, ByteArray>, ByteArray> {
        // Файл на диске может быть закрыт паролем: раскрыть паролем этого компьютера, слить, а записать закрытым ([SharedFile]).
        // Оборванный закрытый файл — та же беда, что оборванный открытый: его заменят полные данные из памяти.
        val current = try {
            SharedFile.open(raw, secret)
        } catch (e: SecretArchive.Problem) {
            if (e.reason == SecretArchive.Problem.Reason.DAMAGED) ByteArray(0) else throw e
        }
        // Даже в оборванном файле могут быть целые правки с другого устройства.
        // Файл тот же, что мы читали или писали последним, — его данные уже в памяти, разбирать незачем.
        val unchanged = known != null && known.first.contentEquals(current)
        // Наша же попытка дописала файл уже после того, как мы перестали её ждать: в нём ровно наши байты.
        val ours = ready != null && ready.contentEquals(current)
        val onDisk = when {
            current.isEmpty() -> PinData.EMPTY
            unchanged -> known!!.second
            ours -> edited
            else -> readOrRescue(current, z)
        }
        val merged = Edits.merge(edited, onDisk)
        // Готовые байты годятся, только если файл с тех пор не менялся и слияние ничего не меняет: тогда архив тот же.
        val bytes = if (ready != null && (unchanged || ours) && sameArchive(merged, edited)) ready else pack(merged, z)
        return (merged to bytes) to SharedFile.seal(bytes, secret)
    }

    /**
     * Слияние с файлом ничего не меняет: те же записи, люди, списки, журнал и вложения — значит, архив правки и есть архив
     * слитых данных ([Edits.toBytes] зависит только от них и пояса). Сравнение быстрое: нетронутые записи — те же объекты.
     */
    private fun sameArchive(a: PinData, b: PinData): Boolean =
        a.entries == b.entries && a.people == b.people && a.lists == b.lists && a.journal == b.journal &&
            a.blobs.size == b.blobs.size && a.blobs.all { (k, v) -> b.blobs[k] === v || b.blobs[k]?.contentEquals(v) == true }

    private fun readOrRescue(bytes: ByteArray, zone: ZoneId): PinData =
        try {
            PinData.read(bytes, zone)
        } catch (e: Archive.PartialRead) {
            throw e
        } catch (e: java.io.IOException) {
            PinData.salvage(bytes, zone) ?: PinData.EMPTY
        }
}
