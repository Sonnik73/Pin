package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.sonnik.pin.BuildConfigInfo
import com.sonnik.pin.engine.Changelog
import com.sonnik.pin.engine.ChangelogEntry
import com.sonnik.pin.engine.Lang
import com.sonnik.pin.engine.Strings
import com.sonnik.pin.engine.tr

/** Журнал на языке интерфейса (русский или английский) из assets. */
fun loadChangelog(context: Context): List<ChangelogEntry> {
    val file = if (Strings.lang == Lang.EN) "changelog_en.md" else "changelog_ru.md"
    return runCatching { context.assets.open(file).bufferedReader().use { Changelog.parse(it.readText()) } }.getOrDefault(emptyList())
}

/** История версий: что менялось в каждом выпуске. [loaded] — готовый журнал (иначе читается из assets); для проверок. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogScreen(loaded: List<ChangelogEntry>? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val entries = loaded ?: remember { loadChangelog(context) }
    val current = remember { BuildConfigInfo.versionName(context) }
    BackHandler(onBack = onClose)
    Scaffold(
        topBar = {
            TopAppBar(
                actions = { HelpButton(HelpTopic.HISTORY) },
                title = { Text(tr("История версий")) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Назад")) } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (entries.isEmpty()) {
                // Журнал не прочитался (ресурса нет или он пуст) — объяснение вместо пустого экрана.
                item {
                    Text(
                        tr("История версий недоступна: журнал выпусков не прочитался."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Без ключа по версии: повтор версии в журнале ронял бы список, позиция — устойчивый ключ.
            items(entries) { entry ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().softCard(16.dp),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row {
                            Text(tr("Версия {0}", entry.version), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            if (entry.version == current) {
                                Text(
                                    tr("  · установлена"),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primaryInk,
                                )
                            }
                        }
                        entry.items.forEach { item ->
                            Row {
                                Text("•", color = MaterialTheme.colorScheme.primaryInk, modifier = Modifier.width(16.dp))
                                Text(item, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Окно с новинками текущей версии, показывается один раз после обновления. */
@Composable
fun WhatsNewDialog(entry: ChangelogEntry, onShowAll: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Что нового в версии {0}", entry.version)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                entry.items.forEach { item ->
                    Row {
                        Text("•", color = MaterialTheme.colorScheme.primaryInk, modifier = Modifier.width(16.dp))
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { PinTextButton(onClick = onDismiss) { Text("OK") } },
        dismissButton = { PinTextButton(onClick = { onDismiss(); onShowAll() }) { Text(tr("Вся история")) } },
    )
}

/**
 * После обновления один раз показывает новинки текущей версии, как в SonnikToPower.
 * При первой установке окно не показывается — сразу запоминается текущая версия.
 */
@Composable
fun WhatsNewOnUpdate(openChangelog: () -> Unit): Boolean {
    val context = LocalContext.current
    var entry by remember {
        val prefs = context.getSharedPreferences("changelog", Context.MODE_PRIVATE)
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        val current = info?.versionName.orEmpty()
        val freshInstall = info == null || info.firstInstallTime == info.lastUpdateTime
        val show = prefs.getString(KEY_LAST_SEEN, null) != current && !freshInstall
        prefs.edit().putString(KEY_LAST_SEEN, current).apply()
        mutableStateOf(if (show) loadChangelog(context).firstOrNull { it.version == current } else null)
    }
    entry?.let { WhatsNewDialog(it, onShowAll = openChangelog, onDismiss = { entry = null }) }
    return entry != null
}

private const val KEY_LAST_SEEN = "last_seen_version"
