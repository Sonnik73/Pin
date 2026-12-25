package com.sonnik.pin.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonnik.pin.engine.ReleaseInfo
import com.sonnik.pin.engine.RuText
import com.sonnik.pin.engine.Updates
import com.sonnik.pin.engine.tr

/** Состояние ручной проверки обновлений. */
sealed interface UpdateCheckState {
    data object Checking : UpdateCheckState
    data class UpToDate(val current: String, val latest: ReleaseInfo) : UpdateCheckState
    data class Failed(val reason: String) : UpdateCheckState
}

/** Скачивание обновления в фоне: приложение качает APK и ставит его штатным установщиком. */
sealed interface UpdateDownloadState {
    data object Idle : UpdateDownloadState
    data class Downloading(val bytes: Long, val total: Long?) : UpdateDownloadState
    data class Ready(val bytes: Long) : UpdateDownloadState
    data class Failed(val reason: String) : UpdateDownloadState
}

/** Круглый значок над заголовком окна. */
@Composable
private fun Badge(background: Color, content: @Composable () -> Unit) {
    Box(Modifier.size(64.dp).background(background, CircleShape), contentAlignment = Alignment.Center) { content() }
}

/** Карточка «что установлено / что на GitHub». */
@Composable
private fun VersionCard(rows: List<Pair<String, String>>) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().softCard(16.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            rows.forEach { (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

private fun ReleaseInfo.label() = version.removePrefix("v").removePrefix("V")

/** Окно ручной проверки: «Проверяем…», «Обновлений нет», «Не удалось проверить». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateCheckDialog(state: UpdateCheckState, today: Long, onRetry: () -> Unit, onChangelog: () -> Unit, onDismiss: () -> Unit) {
    BasicAlertDialog(onDismissRequest = onDismiss) { UpdateCheckContent(state, today, onRetry, onChangelog, onDismiss) }
}

@Composable
internal fun UpdateCheckContent(state: UpdateCheckState, today: Long, onRetry: () -> Unit, onChangelog: () -> Unit, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    UpdatePanel(
        icon = {
            when (state) {
                UpdateCheckState.Checking -> Badge(colors.secondaryContainer) {
                    CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp, color = colors.onSecondaryContainer)
                }
                is UpdateCheckState.UpToDate -> Badge(colors.primaryContainer) { Text("✓", fontSize = 30.sp, color = colors.onPrimaryContainer, fontWeight = FontWeight.Bold) }
                is UpdateCheckState.Failed -> Badge(colors.errorContainer) { Text("!", fontSize = 30.sp, color = colors.onErrorContainer, fontWeight = FontWeight.Bold) }
            }
        },
        title = {
            Text(
                when (state) {
                    UpdateCheckState.Checking -> tr("Проверяем обновления…")
                    is UpdateCheckState.UpToDate -> tr("Обновлений нет")
                    is UpdateCheckState.Failed -> tr("Не удалось проверить")
                },
                textAlign = TextAlign.Center,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                when (state) {
                    UpdateCheckState.Checking -> Text(
                        tr("Спрашиваем GitHub о последнем выпуске"),
                        textAlign = TextAlign.Center,
                        color = colors.onSurfaceVariant,
                    )
                    is UpdateCheckState.UpToDate -> {
                        Text(tr("У вас самая свежая версия Pin."), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                        VersionCard(
                            listOfNotNull(
                                tr("Установлена") to state.current,
                                tr("На GitHub") to state.latest.label(),
                                state.latest.publishedDay?.let { tr("Вышла") to RuText.date(it, today) },
                            ),
                        )
                    }
                    is UpdateCheckState.Failed -> Text(
                        tr("{0}. Проверьте интернет и попробуйте ещё раз.", state.reason.replaceFirstChar { it.uppercase() }),
                        textAlign = TextAlign.Center,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            when (state) {
                UpdateCheckState.Checking -> PinTextButton(onClick = onDismiss) { Text(tr("Скрыть")) }
                is UpdateCheckState.UpToDate -> PinButton(onClick = onDismiss) { Text(tr("Готово")) }
                is UpdateCheckState.Failed -> PinButton(onClick = onRetry) { Text(tr("Повторить")) }
            }
        },
        dismissButton = {
            when (state) {
                is UpdateCheckState.UpToDate -> PinTextButton(onClick = onChangelog) { Text(tr("Что нового")) }
                is UpdateCheckState.Failed -> PinTextButton(onClick = onDismiss) { Text(tr("Закрыть")) }
                else -> {}
            }
        },
    )
}

/** «Новая версия Pin»: было → стало, дата и размер, что нового, скачивание и кнопка «Установить». */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateDialog(
    release: ReleaseInfo,
    current: String,
    download: UpdateDownloadState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onSkip: () -> Unit,
    onLater: () -> Unit,
) {
    BasicAlertDialog(onDismissRequest = onLater) { UpdateOfferContent(release, current, download, onDownload, onInstall, onSkip, onLater) }
}

@Composable
internal fun UpdateOfferContent(
    release: ReleaseInfo,
    current: String,
    download: UpdateDownloadState,
    onDownload: () -> Unit,
    onInstall: () -> Unit,
    onSkip: () -> Unit,
    onLater: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    UpdatePanel(
        icon = { Badge(colors.primaryContainer) { Text("⬇", fontSize = 28.sp, color = colors.onPrimaryContainer) } },
        title = { Text(tr("Новая версия Pin"), textAlign = TextAlign.Center) },
        text = {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                VersionCard(
                    listOfNotNull(
                        tr("Сейчас") to current,
                        tr("Новая") to release.label(),
                        release.apkBytes?.let { tr("Размер") to Updates.size(it) },
                    ),
                )
                if (release.notes.isNotBlank()) {
                    Text(tr("Что нового"), style = MaterialTheme.typography.titleSmall)
                    MarkdownView(release.notes)
                }
                when (download) {
                    is UpdateDownloadState.Downloading -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { download.total?.let { (download.bytes.toFloat() / it).coerceIn(0f, 1f) } ?: 0.1f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            download.total?.let { tr("Скачиваем… {0} из {1}", Updates.size(download.bytes), Updates.size(it)) }
                                ?: tr("Скачиваем… {0}", Updates.size(download.bytes)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    is UpdateDownloadState.Ready -> Text(
                        tr("Скачано ({0}). Нажмите «Установить» — откроется системный установщик, данные сохранятся.", Updates.size(download.bytes)),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                    is UpdateDownloadState.Failed -> Text(
                        tr("Не получилось скачать ({0}). Проверьте интернет и попробуйте ещё раз.", download.reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.error,
                    )
                    UpdateDownloadState.Idle -> Text(
                        tr("Файл скачается с GitHub по кнопке «Скачать». Установщик откроется по кнопке «Установить» или при следующем входе в приложение. Все данные сохранятся."),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            when (download) {
                is UpdateDownloadState.Downloading -> PinTextButton(onClick = onLater) { Text(tr("Скрыть")) }
                is UpdateDownloadState.Ready -> PinButton(onClick = onInstall) { Text(tr("Установить")) }
                is UpdateDownloadState.Failed -> PinButton(onClick = onDownload) { Text(tr("Повторить")) }
                UpdateDownloadState.Idle -> PinButton(onClick = onDownload) { Text(tr("Скачать")) }
            }
        },
        dismissButton = {
            // Каждая кнопка — отдельный элемент строки кнопок: на узком экране они переносятся по одной.
            PinTextButton(onClick = onSkip) { Text(tr("Пропустить")) }
            if (download !is UpdateDownloadState.Downloading) PinTextButton(onClick = onLater) { Text(tr("Позже")) }
        },
    )
}

/** Содержимое окна обновлений в духе AlertDialog: значок, заголовок, текст, кнопки. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdatePanel(
    icon: @Composable () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit = {},
) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp) {
        BoxWithConstraints {
            val short = maxHeight < 420.dp
            Column(Modifier.padding(if (short) 10.dp else 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if (!short) icon()
                Box(Modifier.padding(top = if (short) 0.dp else 16.dp, bottom = if (short) 4.dp else 12.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.material3.LocalTextStyle provides MaterialTheme.typography.headlineSmall,
                        androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface,
                    ) { title() }
                }
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) { text() }
                // Кнопки переносятся на следующую строку по одной: на узком экране (360 dp) три в строку не лезут, и главная
                // («Установить») сжималась, подпись шла в две строки.
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = if (short) 4.dp else 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    dismissButton()
                    confirmButton()
                }
            }
        }
    }
}

/** Для скриншотов: содержимое окон без самих окон. */
@Composable
internal fun UpdateOfferPreview(release: ReleaseInfo) {
    Box(Modifier.padding(16.dp)) { UpdateOfferContent(release, "0.36", UpdateDownloadState.Idle, {}, {}, {}, {}) }
}

@Composable
internal fun UpdatePreviews(today: Long, release: ReleaseInfo) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        UpdateCheckContent(UpdateCheckState.UpToDate("0.36", release.copy(version = "v0.36")), today, {}, {}, {})
        UpdateCheckContent(UpdateCheckState.Failed("GitHub временно ограничил запросы"), today, {}, {}, {})

    }
}
