package com.sonnik.pin.desktop

import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr

@Composable
internal fun Welcome(onChoose: () -> Unit, onCreate: () -> Unit) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 600.dp).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(if (Portable.enabled) "Pin Portable" else tr("Pin на компьютере"), style = MaterialTheme.typography.headlineMedium)
            Text(
                tr("Задачи хранятся в одном файле Pin.zip. Его можно завести прямо здесь или взять тот, что уже ведёт телефон."),
                style = MaterialTheme.typography.bodyLarge,
            )
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Начать с чистого листа"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (Portable.enabled) tr("Сохраните Pin.zip в предложенной папке data рядом с Pin.exe. Чтобы перенести задачи и настройки, закройте Pin и скопируйте всю папку Pin-Portable.")
                        else tr("Программа создаст пустой Pin.zip — телефон не нужен. Если положить файл в папку Google Диска («Google Диск для компьютера», обычно диск G:), позже его можно подключить на телефоне: Настройки → «Google Диск — файлом» → «Подключить существующий файл» — задачи сольются."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    PinButton(onClick = onCreate) { Text(tr("Создать новый Pin.zip…")) }
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Уже есть задачи на телефоне"), style = MaterialTheme.typography.titleMedium)
                    Step("1", tr("На телефоне: Pin → Настройки → «Google Диск — файлом» → «Создать файл на Диске»."))
                    Step("2", tr("На компьютере установите «Google Диск для компьютера» — диск появится в проводнике."))
                    Step("3", tr("Выберите этот Pin.zip в папке Диска. Программа запомнит файл."))
                    PinOutlinedButton(onClick = onChoose) { Text(tr("Открыть Pin.zip…")) }
                }
            }
        }
    }
}

@Composable
private fun Step(n: String, text: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(28.dp)) {
            Box(contentAlignment = Alignment.Center) { Text(n, color = MaterialTheme.colorScheme.onPrimaryContainer) }
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun Centered(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
