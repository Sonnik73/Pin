package com.sonnik.pin.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.sonnik.pin.BuildConfigInfo
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.engine.tr
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Проверка обновлений: один запрос к GitHub за последним выпуском (без входа и ключей, репозиторий публичный).
 * Ничего о пользователе не отправляется — только обычный запрос страницы. Выключается в настройках.
 * Новая версия скачивается в фон в файлы приложения и ставится штатным установщиком Android.
 */
class UpdateChecker(private val context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    val currentVersion: String get() = BuildConfigInfo.versionName(context)

    /** Версия скачанного и ждущего установки APK (null — скачивания не было). Живёт между запусками. */
    var pendingVersion: String?
        get() = prefs.getString(KEY_PENDING, null)
        private set(value) {
            prefs.edit().putString(KEY_PENDING, value).apply()
        }

    /** Результат ручной проверки. */
    sealed interface Result {
        data class Available(val release: ReleaseInfo) : Result
        data class UpToDate(val latest: ReleaseInfo) : Result
        data class Failed(val reason: String) : Result
    }

    /** Последний выпуск с GitHub; в тестах заменяется ответом без сети. */
    internal var latest: suspend () -> ReleaseInfo = { fetch() }

    /**
     * При входе в приложение: не чаще раза в 6 часов, без пропущенной версии; ошибки молча. Пока есть скачанное
     * и не установленное обновление — чаще ([isDue]): его ставят при входе, не спрашивая сеть.
     */
    suspend fun checkIfDue(now: Long = System.currentTimeMillis()): ReleaseInfo? {
        if (!enabled || !isDue(now)) return null
        val release = runCatching { latest() }.getOrNull() ?: return null
        prefs.edit().putLong(KEY_LAST, now).apply()
        if (!Updates.shouldOffer(release, currentVersion, prefs.getString(KEY_SKIPPED, null))) return null
        supersedePending(release)
        return release
    }

    /** Кнопка «Проверить сейчас»: всегда спрашивает GitHub и показывает даже пропущенную версию. */
    suspend fun checkNow(): Result = runCatching { latest() }.fold(
        onSuccess = { r ->
            prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            if (!Updates.isNewer(r.version, currentVersion)) return@fold Result.UpToDate(r)
            supersedePending(r)
            Result.Available(r)
        },
        onFailure = { Result.Failed(describeFailure(it)) },
    )

    /**
     * Скачанное обновление ([pendingVersion]) сменяется выпуском [release], когда тот новее: ждём уже новый.
     * Повод: 1.18 скачалась в фоне, установку отложили — и при каждом входе приложение открывало установщик
     * с ней, хотя тем временем вышла 1.18.1. Файл старой убирается, недокачанное другой версии не трогается.
     */
    private fun supersedePending(release: ReleaseInfo) {
        val pending = pendingVersion ?: return
        if (!Updates.isNewer(release.version, pending)) return
        pendingVersion = null
        File(File(context.filesDir, UPDATES_DIR), Updates.apkName(pending)).delete()
    }

    /**
     * Пора ли спросить GitHub: раз в 6 часов, а пока есть скачанное обновление — ещё и раз в 15 минут:
     * установщик для него открывается при входе без проверки, и надо вовремя узнать, что выпуск новее уже вышел.
     */
    private fun isDue(now: Long): Boolean {
        val last = prefs.getLong(KEY_LAST, 0)
        return Updates.isDue(last, now) || (pendingVersion != null && now - last >= PENDING_RECHECK_MS)
    }

    /** Понятный текст ошибки проверки: «нет связи» вместо имени узла и трассировки исключения. */
    fun describeFailure(e: Throwable): String = when (e) {
        is java.io.IOException -> tr("Нет связи — проверьте интернет и попробуйте ещё раз")
        is org.json.JSONException -> tr("GitHub ответил неожиданно — попробуйте позже")
        else -> e.message?.takeIf { it.isNotBlank() } ?: tr("Не получилось проверить обновления")
    }

    /**
     * Неудача загрузки, которую проверщик уже объяснил словами ([Throwable.message] — на языке интерфейса): окно обновления
     * показывает этот текст, а сырой текст чужого исключения (системы, сети) заменяет своим (`downloadProblem` в
     * `ui/PinViewModel.kt`). Там свои сообщения узнавали по кириллице — по-английски это не работает, поэтому ставится тип.
     */
    sealed interface Explained

    /** Объяснённая неудача — «не найдено»: окно обновления отличает её от обрыва связи. */
    private class Missing(message: String) : java.io.FileNotFoundException(message), Explained

    /** Объяснённая неудача — иной ответ GitHub. */
    private class Rejected(message: String) : java.io.IOException(message), Explained

    /**
     * «Пропустить»: версию больше не предлагаем. Скачанное для неё убирается и ожидание установки снимается — иначе
     * установщик открывался при каждом следующем запуске, уже без всякого окна Pin.
     */
    fun skip(release: ReleaseInfo) {
        prefs.edit().putString(KEY_SKIPPED, release.version).apply()
        val pending = pendingVersion ?: return
        if (!Updates.isNewer(pending, release.version)) forgetPending()
    }

    /** Снять ожидание установки и убрать скачанные файлы. */
    fun forgetPending() {
        pendingVersion = null
        File(context.filesDir, UPDATES_DIR).listFiles()?.forEach { if (it.isFile) it.delete() }
    }

    /**
     * Версия, ждущая установки, если пользователь её не пропустил (скачанную в фоне — в том числе). Проверки обновлений
     * тут ни при чём: APK уже скачан, его предлагают и когда проверки потом выключили.
     */
    fun wantedPending(): String? = pendingVersion?.takeIf { it != prefs.getString(KEY_SKIPPED, null) }

    /** Скачанный файл версии [version], если он цел; битые и устаревшие файлы подчищает. */
    fun downloaded(version: String): File? {
        val dir = File(context.filesDir, UPDATES_DIR)
        val target = File(dir, Updates.apkName(version))
        // Остатки других версий не копятся: обновились — старый APK больше не нужен.
        dir.listFiles()?.forEach { if (it.isFile && it != target) it.delete() }
        return target.takeIf { it.isFile && it.length() > 0 }
    }

    /**
     * Скачать APK в файлы приложения (фоном); прогресс — байтами в [onProgress].
     * null — скачанное не сошлось с GitHub (размер или сумма): частичный файл удаляется. Нет связи, обрыв, нет такого файла —
     * исключение ([IOException], [java.io.FileNotFoundException]): причина уходит вызывающему, и окно обновления называет её словами
     * (свои тексты — с типом [Explained]).
     * «Пропустить» во время загрузки останавливает её: пометка «ждёт установки» не ставится у отменённого скачивания.
     */
    suspend fun download(release: ReleaseInfo, onProgress: (bytes: Long, total: Long?) -> Unit = { _, _ -> }): File? =
        withContext(Dispatchers.IO) {
            val url = release.apkUrl ?: throw Missing(tr("у выпуска нет файла для телефона"))
            val dir = File(context.filesDir, UPDATES_DIR).apply { mkdirs() }
            val target = File(dir, Updates.apkName(release.version))
            // Под временным именем: оборванное скачивание не оставляет половину APK, которую установщик сочтёт целой.
            val part = File(dir, target.name + ".part")
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                try {
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 30_000
                    connection.setRequestProperty("User-Agent", "Pin-Android")
                    if (connection.responseCode != 200) {
                        if (connection.responseCode == 404) throw Missing(tr("файл обновления не найден на GitHub"))
                        throw Rejected(tr("GitHub ответил кодом {0}", connection.responseCode))
                    }
                    val total = connection.contentLengthLong.takeIf { it > 0 }
                    connection.inputStream.use { input ->
                        part.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024)
                            var read = 0L
                            while (true) {
                                ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                read += n
                                onProgress(read, total)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                // Целостность: размер из GitHub, а если GitHub назвал и сумму файла — она тоже.
                val sizeOk = release.apkBytes == null || part.length() == release.apkBytes
                val sum = digest.digest().joinToString("") { "%02x".format(it) }
                val sumOk = release.apkSha256 == null || sum == release.apkSha256
                if (!sizeOk || !sumOk || part.length() == 0L) {
                    part.delete()
                    return@withContext null
                }
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                ensureActive()
                pendingVersion = release.version
                target
            } catch (e: Exception) {
                // Недописанный файл — убрать и при отмене тоже; сама причина (нет сети, обрыв) уходит вызывающему:
                // окно обновления ловит её и объясняет словами, приложение не падает.
                part.delete()
                throw e
            }
        }

    /** Открыть штатный установщик Android со скачанным APK. Без разрешения «неизвестные источники» — в настройки. */
    fun install(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    /** Обновились или файл потерялся — ожидание установки больше неактуально. */
    fun clearPendingIfStale(version: String? = pendingVersion) {
        if (version == null) return
        if (!Updates.isNewer(version, currentVersion) || downloaded(version) == null) pendingVersion = null
    }

    private suspend fun fetch(): ReleaseInfo = withContext(Dispatchers.IO) {
        val connection = URL(Updates.LATEST_URL).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Pin-Android")
            when (val code = connection.responseCode) {
                200 -> parse(connection.inputStream.bufferedReader().use { it.readText() })
                // Свои тексты — на языке интерфейса: окно «Проверить сейчас» показывает их как есть (describeFailure).
                404 -> error(tr("выпуски не найдены — репозиторий закрыт или выпусков нет"))
                403, 429 -> error(tr("GitHub временно ограничил запросы, попробуйте позже"))
                else -> error(tr("ответ GitHub {0}", code))
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun parse(json: String): ReleaseInfo {
        val o = JSONObject(json)
        val assets = o.optJSONArray("assets")
        val apkAsset = (0 until (assets?.length() ?: 0))
            .map { assets!!.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
        val apk = apkAsset?.optString("browser_download_url")?.takeIf { it.isNotBlank() }
        val published = o.optString("published_at").takeIf { it.isNotBlank() }?.let {
            runCatching { java.time.Instant.parse(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toEpochDay() }.getOrNull()
        }
        return ReleaseInfo(
            version = o.getString("tag_name"),
            pageUrl = o.optString("html_url").ifBlank { "https://github.com/Sonnik73/Pin/releases/latest" },
            apkUrl = apk,
            notes = Updates.cleanNotes(o.optString("body")),
            publishedDay = published,
            apkBytes = apkAsset?.optLong("size")?.takeIf { it > 0 },
            // GitHub прикладывает к файлу выпуска его сумму («sha256:…») — сверяем скачанное.
            apkSha256 = apkAsset?.optString("digest")?.removePrefix("sha256:")?.lowercase()?.takeIf { SHA256.matches(it) },
        )
    }

    private val SHA256 = Regex("[0-9a-f]{64}")

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_LAST = "last_check"
        const val KEY_SKIPPED = "skipped"
        const val KEY_PENDING = "pending"
        const val UPDATES_DIR = "updates"

        /** Пока обновление скачано, GitHub спрашивают не реже ([isDue]). */
        const val PENDING_RECHECK_MS = 15 * 60 * 1000L
    }
}
