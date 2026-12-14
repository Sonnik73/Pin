package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Updates

/** Что показать в плашке «Вышла новая версия» и какие кнопки дать — снимок состояния обновления на этот момент. */
internal data class UpdateBannerState(
    val version: String,
    /** Размер установщика в байтах, если GitHub его назвал. */
    val bytes: Long? = null,
    /** Программа установлена и умеет ставить обновление сама; иначе — только ссылка на установщик. */
    val installed: Boolean = true,
    val installing: Boolean = false,
    /** Установщик скачан и сверен; откуда он — в значении. */
    val ready: UpdateSource? = null,
    /** Не удалось достать установщик — чем именно. */
    val failure: String? = null,
    /** Установщик на месте, но установка сама не пошла. */
    val installFailed: Boolean = false,
    /** Скачано байт на этот момент; null — сейчас не качаем. */
    val received: Long? = null,
    /** Эту версию уже пробовали поставить самой — и не вышло. */
    val failedBefore: Boolean = false,
    /** Ставить самому в спокойный момент. */
    val auto: Boolean = true,
    /** Папка, где лежит установщик, — для случая, когда ставить приходится руками. */
    val folder: String = "",
) {
    val downloading: Boolean get() = received != null
}

internal fun updateBannerState(release: ReleaseInfo): UpdateBannerState = UpdateBannerState(
    version = release.version.removePrefix("v"),
    bytes = release.apkBytes,
    installed = Updater.canInstall,
    installing = Updater.installing,
    ready = Updater.installer?.takeIf { it.version == release.version }?.source,
    failure = Updater.failure,
    installFailed = Updater.installFailed,
    received = Updater.received,
    failedBefore = UpdatePrefs.failedFor(release.version),
    auto = UpdatePrefs.auto,
    folder = Updater.dir().path,
)

/** Текст плашки: что происходит с обновлением и что от человека нужно. */
internal fun updateBannerText(s: UpdateBannerState): String {
    val version = s.version
    val size = s.bytes?.let(Updates::size)
    return when {
        !s.installed -> "Вышла Pin $version" + (size?.let { " · $it" } ?: "") + ". Скачайте установщик и запустите — он заменит эту версию, задачи останутся."
        s.installing -> "Ставлю Pin $version: программа сейчас закроется и откроется уже новой."
        s.installFailed -> "Не удалось запустить установку — Windows не дал выполнить сценарий. Закройте Pin и запустите установщик из папки ${s.folder}."
        s.ready != null ->
            "Обновление до Pin $version готово" + (if (s.ready == UpdateSource.SHARED_FOLDER) " — установщик взял из общей папки" else "") + "." + when {
                s.failedBefore -> " Само не поставилось — обновите кнопкой «Обновить»."
                s.auto -> " Поставлю само, как только вы отойдёте: окно в трее и все правки записаны."
                else -> " «Обновить» закроет программу и откроет её уже новой."
            }
        s.failure != null -> "${s.failure}. " + (size?.let { "Проверьте интернет (нужно $it)" } ?: "Попробуйте ещё раз") + " или скачайте вручную."
        s.received != null ->
            "Скачиваю Pin $version — " + (s.bytes?.let { total -> "${Updates.size(s.received)} из ${Updates.size(total)}" } ?: Updates.size(s.received)) + "…"
        else -> "Готовлю обновление до Pin $version…"
    }
}

/**
 * Плашка «Вышла новая версия». У установленной программы установщик достаётся сам (свой → общая папка → интернет) и «Обновить»
 * закрывает Pin и откроет её уже новой; у запуска из сборки — ссылка на установщик. Версию можно пропустить.
 */
@Composable
internal fun UpdateBanner(
    state: UpdateBannerState,
    pageUrl: String,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
    onStop: () -> Unit,
    onDownload: () -> Unit,
    onSkip: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                updateBannerText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f),
            )
            when {
                !state.installed -> Button(onClick = onDownload) { Text("Скачать") }
                state.installing -> {}
                state.installFailed -> Button(onClick = { Updater.openFolder() }) { Text("Папка с установщиком") }
                state.ready != null -> Button(onClick = onInstall) { Text("Обновить") }
                state.failure != null -> Button(onClick = onRetry) { Text("Ещё раз") }
                state.downloading -> TextButton(onClick = onStop) { Text("Остановить") }
            }
            TextButton(onClick = { openUrl(pageUrl) }) { Text("Что нового") }
            TextButton(onClick = onSkip) { Text("Пропустить") }
        }
    }
}

/** Открыть адрес в браузере — только https: что пришло из сети другой схемой (file:, javascript:), системе не отдают. */
internal fun openUrl(url: String?) {
    val link = safeLink(url) ?: return
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(link)) }
}
