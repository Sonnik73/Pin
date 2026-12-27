package com.sonnik.pin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.sonnik.pin.data.EntryEntity
import com.sonnik.pin.data.ListEntity
import com.sonnik.pin.data.PersonEntity
import com.sonnik.pin.engine.*
import java.time.LocalDate
import kotlinx.coroutines.delay

// В новой базе уже есть встроенные праздники. Первая личная запись может быть и импортированной.
private val builtInHolidayIds = Holidays.RU.mapTo(hashSetOf()) { it.entryId }

internal fun hasPersonalContent(
    entries: Collection<EntryEntity>, people: List<PersonEntity>, lists: List<ListEntity>,
): Boolean = people.any { !it.deleted } || lists.any { !it.deleted } ||
    entries.any { !it.deleted && it.id !in builtInHolidayIds }

internal fun PlannerOptions.openSupportLink(url: String, open: (String) -> Boolean): Boolean {
    if (!open(url)) return false
    if (url == PIN_REPOSITORY || url == TELEGRAM_CHANNEL) this[SupportInvite.KEY] = SupportInvite.CLOSED
    return true
}

@Composable
internal fun SupportInvitation(
    ready: Boolean,
    foreground: Boolean = LocalWindowActive.current && LocalWindowInfo.current.isWindowFocused,
    day: () -> Long = { LocalDate.now().toEpochDay() },
    open: (String) -> Boolean,
) {
    val planner = LocalPlanner.current
    var showing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(planner, foreground, ready) {
        if (!foreground || showing) return@LaunchedEffect
        val saved = planner[SupportInvite.KEY]
        if (saved == SupportInvite.CLOSED) return@LaunchedEffect
        val visit = SupportInvite.visit(saved, day())
        if (visit.show) {
            if (!ready) return@LaunchedEffect
            // Дать приоритет переходу из уведомления, разблокировке и окнам при запуске.
            delay(1200)
            if (planner[SupportInvite.KEY] != saved) return@LaunchedEffect
            showing = true
        }
        if (visit.saved != saved) planner[SupportInvite.KEY] = visit.saved
    }
    // Собственный диалог забирает фокус у главного окна.
    if (showing && ready) {
        fun close() { showing = false }
        Dialog(onDismissRequest = ::close) {
            SupportInviteCard(
                open = { url -> planner.openSupportLink(url, open) },
                later = { planner[SupportInvite.KEY] = SupportInvite.later(day()); close() },
                close = ::close,
            )
        }
    }
}

@Composable
private fun SupportInviteHeader() {
    val (primary, second) = hackerAccents()
    val night = Color(0xFF080E17)
    val sky = Brush.horizontalGradient(listOf(lerp(night, primary, .09f), night, lerp(night, second, .17f)))
    Row(Modifier.fillMaxWidth().background(sky).padding(start = 20.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Нравится Pin?"), Modifier.weight(1f).padding(vertical = 12.dp),
            style = MaterialTheme.typography.headlineSmall, color = Color.White)
        Panther(Modifier.fillMaxWidth(.36f).padding(top = 6.dp).aspectRatio(220f / 156f).align(Alignment.Bottom),
            primary, second, done = true)
    }
}

@Composable
internal fun SupportInviteCard(open: (String) -> Boolean, later: () -> Unit, close: () -> Unit) {
    var failed by rememberSaveable { mutableStateOf(false) }
    fun follow(url: String) {
        if (open(url)) close() else failed = true
    }
    Surface(Modifier.widthIn(max = 420.dp).fillMaxWidth().softCard(24.dp), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            SupportInviteHeader()
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(tr("Звезда на GitHub поможет другим найти Pin. В Telegram-канале вы найдёте новости и советы, а в группе сможете задать вопросы и предложить улучшения."),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SupportButton(Icons.Default.Star, tr("Поставить звезду на GitHub")) { follow(PIN_REPOSITORY) }
                SupportButton(Icons.AutoMirrored.Filled.Send, tr("Подписаться на Telegram-канал")) { follow(TELEGRAM_CHANNEL) }
                SupportButton(PinIcons.Chat, tr("Вступить в Telegram-группу")) { follow(TELEGRAM_GROUP) }
                if (failed) Text(tr("Не удалось открыть браузер"), color = MaterialTheme.colorScheme.error)
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PinTextButton(close, Modifier.weight(1f)) { Text(tr("Никогда")) }
                    PinTextButton(later, Modifier.weight(1f)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(tr("Позже"))
                            Text(tr("Напомнить завтра"), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    PinOutlinedButton(onClick, Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, textAlign = TextAlign.Center)
    }
}
