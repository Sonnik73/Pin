package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinTextButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.engine.tr

/** Что показать в плашке «Вышла новая версия» и какие кнопки дать — снимок состояния обновления на этот момент. */
internal data class UpdateBannerState(
    val version: String,
    /** Размер установщика в байтах, если GitHub его назвал. */
    val bytes: Long? = null,
    /** Программа установлена и умеет ставить обновление сама; иначе — только ссылка на установщик. */
    val installed: Boolean = true,
    val portable: Boolean = false,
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
    portable = Portable.enabled,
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
        // Размер установщика (« · 28,6 МБ») и приставка к нему — без русских слов шаблона: их собирает ядро ([Updates.size]).
        s.portable -> tr("Вышла Pin Portable {0}. Распакуйте ZIP в новую папку. Закройте Pin и перенесите папку data.", version)
        !s.installed -> tr("Вышла Pin {0}", version) + (size?.let { " · $it" } ?: "") +
            tr(". Скачайте установщик и запустите — он заменит эту версию, задачи останутся.")
        s.installing -> tr("Ставлю Pin {0}: программа сейчас закроется и откроется уже новой.", version)
        s.installFailed -> tr("Не удалось запустить установку — Windows не дал выполнить сценарий. Закройте Pin и запустите установщик из папки {0}.", s.folder)
        s.ready != null ->
            tr("Обновление до Pin {0} готово", version) +
                (if (s.ready == UpdateSource.SHARED_FOLDER) tr(" — установщик взял из общей папки") else "") + "." + when {
                s.failedBefore -> tr(" Само не поставилось — обновите кнопкой «Обновить».")
                s.auto -> tr(" Поставлю само, как только вы отойдёте: окно в трее и все правки записаны.")
                else -> tr(" «Обновить» закроет программу и откроет её уже новой.")
            }
        s.failure != null -> "${s.failure}. " + (size?.let { tr("Проверьте интернет (нужно {0})", it) } ?: tr("Попробуйте ещё раз")) + tr(" или скачайте вручную.")
        s.received != null ->
            tr("Скачиваю Pin {0} — ", version) +
                (s.bytes?.let { total -> tr("{0} из {1}", Updates.size(s.received), Updates.size(total)) } ?: Updates.size(s.received)) + "…"
        else -> tr("Готовлю обновление до Pin {0}…", version)
    }
}

/**
 * Плашка «Вышла новая версия». У установленной программы установщик достаётся сам (свой → общая папка → интернет) и «Обновить»
 * закрывает Pin и откроет её уже новой; у запуска из сборки — ссылка на установщик. Версию можно пропустить.
 */
@OptIn(ExperimentalLayoutApi::class)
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
        PaneLine(680.dp, Modifier.padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), text = {
            Text(
                updateBannerText(state),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    !state.installed -> PinButton(onClick = onDownload) { Text(tr("Скачать")) }
                    state.installing -> {}
                    state.installFailed -> PinButton(onClick = { Updater.openFolder() }) { Text(tr("Папка с установщиком")) }
                    state.ready != null -> PinButton(onClick = onInstall) { Text(tr("Обновить")) }
                    // «Повторить», а не «Ещё раз»: то же слово, что у кнопки перечитать файл, и не ключ окна пароля («Repeat»).
                    state.failure != null -> PinButton(onClick = onRetry) { Text(tr("Повторить")) }
                    state.downloading -> PinTextButton(onClick = onStop) { Text(tr("Остановить")) }
                }
                PinTextButton(onClick = { openUrl(pageUrl) }) { Text(tr("Что нового")) }
                PinTextButton(onClick = onSkip) { Text(tr("Пропустить")) }
            }
        }
    }
}

/** Открыть адрес в браузере — только https: что пришло из сети другой схемой (file:, javascript:), системе не отдают. */
internal fun openUrl(url: String?) {
    val link = safeLink(url) ?: return
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(link)) }
}
