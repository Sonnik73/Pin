package com.sonnik.pin.ui

import androidx.compose.foundation.border
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.sonnik.pin.data.HabitDesign
import com.sonnik.pin.engine.*
import java.time.LocalDate

internal val habitColors = listOf(Color(0xff008b87), Color(0xff8074ed), Color(0xffd75a43), Color(0xff3378d6))
@Composable
internal fun habitInk(index: Int) = habitColors.getOrNull(index - 1) ?: MaterialTheme.colorScheme.tertiary

private val iconPresets = listOf("", "💧", "📚", "🚶", "🌿", "💪", "☀", "☾")
private val pausePresets = listOf(0, 1, 7, 14, 30)

private fun dayCount(days: Long) = "$days " + RuText.plural(days, "день", "дня", "дней")

internal fun HabitInfo.pauseLabel(today: Long): String? =
    Habits.remainingPauseDays(breaks, today).takeIf { it > 0 }?.let { tr("Пауза · ещё {0}", dayCount(it)) }

internal fun resumeLabel(day: Long) = tr("Возврат {0}", RuText.dateWithYear(day))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HabitAppearance(value: HabitDesign, fieldTextStyle: TextStyle, change: (HabitDesign) -> Unit) {
    val icon = value.icon
    val custom = icon !in iconPresets
    var editing by rememberSaveable { mutableStateOf(false) }
    val clearLabel = tr("Без значка")
    fun select(symbol: String) = change(value.copy(icon = symbol))
    Text(tr("Значок и цвет"))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (preset in iconPresets) {
            PinFilterChip(icon == preset, { select(preset) }, { Text(preset.ifEmpty { "—" }) },
                if (preset.isEmpty()) Modifier.semantics { contentDescription = clearLabel } else Modifier)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        PinFilterChip(custom, { editing = true }, {
            Text(if (custom) tr("Свой значок · {0}", icon) else tr("Свой значок"))
        })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val names = listOf(tr("Авто"), tr("Бирюзовый"), tr("Фиолетовый"), tr("Коралловый"), tr("Синий"))
            for (i in 0..habitColors.size) PinFilterChip(value.color == i, { change(value.copy(color = i)) }, {
                Text(if (i == 0) names[i] else "●", color = if (i == 0) MaterialTheme.colorScheme.tertiaryInk else habitInk(i))
            }, Modifier.semantics { contentDescription = names[i] })
        }
    }
    if (editing) {
        val clipboard = LocalClipboardManager.current
        HabitInputDialog(
            title = tr("Значок привычки"), label = tr("Эмодзи"),
            initial = if (custom) icon else "", fieldTextStyle = fieldTextStyle,
            keyboardType = KeyboardType.Text, parse = Habits::parseIcon,
            hint = { habitIconHint() }, error = tr("Введите один эмодзи"),
            paste = { runCatching { clipboard.getText()?.text }.getOrNull()?.let(Habits::parseIcon) },
            dismiss = { editing = false }, select = ::select,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitOptions(
    value: HabitDesign, today: Long, fieldTextStyle: TextStyle = MaterialTheme.typography.bodyLarge,
    change: (HabitDesign) -> Unit,
) {
    HabitAppearance(value, fieldTextStyle, change)
    val remaining = Habits.remainingPauseDays(value.breaks, today)
    val custom = pausePresets.none { it.toLong() == remaining }
    var editing by rememberSaveable { mutableStateOf(false) }
    fun select(days: Int) {
        if (days.toLong() != remaining) change(value.pause(today, days))
    }
    Text(tr("Пауза") + if (remaining > 0) " · " + resumeLabel(today + remaining) else "")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (n in pausePresets) {
            PinFilterChip(remaining == n.toLong(), { select(n) },
                { Text(if (n == 0) tr("Без паузы") else dayCount(n.toLong())) })
        }
        PinFilterChip(custom, { editing = true }, {
            Text(tr("Свой срок") + if (custom) " · " + dayCount(remaining) else "")
        })
    }
    if (editing) HabitPauseDialog(remaining, today, fieldTextStyle, dismiss = { editing = false }, select = ::select)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HabitPauseDialog(
    remaining: Long, today: Long, fieldTextStyle: TextStyle, dismiss: () -> Unit, select: (Int) -> Unit,
) {
    HabitInputDialog(
        title = tr("Пауза привычки"), label = tr("Сколько дней"),
        initial = remaining.takeIf { it > 0 }?.toString().orEmpty(), fieldTextStyle = fieldTextStyle,
        keyboardType = KeyboardType.Number,
        parse = { text -> text.toIntOrNull()?.takeIf { it > 0 && text.all(Char::isDigit) } },
        hint = { days -> if (days == null) tr("Первый день паузы — сегодня") else resumeLabel(today + days) },
        error = tr("Укажите целое число дней больше нуля"),
        suggestions = { value, fill ->
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (days in pausePresets.drop(1)) {
                    PinFilterChip(value == days, { fill(days.toString()) }, { Text(dayCount(days.toLong())) })
                }
            }
        },
        dismiss = dismiss, select = select,
    )
}

@Composable
private fun <T : Any> HabitInputDialog(
    title: String, label: String, initial: String, fieldTextStyle: TextStyle, keyboardType: KeyboardType,
    parse: (String) -> T?, hint: (T?) -> String, error: String, paste: (() -> String?)? = null,
    suggestions: (@Composable (T?, (String) -> Unit) -> Unit)? = null,
    dismiss: () -> Unit, select: (T) -> Unit,
) {
    var field by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    var pasteFailed by remember { mutableStateOf(false) }
    val value = parse(field.text)
    val invalid = field.text.isNotEmpty() && value == null
    fun confirm() {
        select(value ?: return)
        dismiss()
    }
    AlertDialog(
        onDismissRequest = dismiss,
        properties = HabitInputWindow,
        modifier = Modifier.habitInputInsets().widthIn(max = 440.dp),
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    field, { field = it; pasteFailed = false }, Modifier.fillMaxWidth().focusRequester(focus),
                    label = { Text(label) },
                    trailingIcon = paste?.let { read -> {
                        PinTextButton(onClick = {
                            val text = read()
                            pasteFailed = text == null
                            if (text != null) field = TextFieldValue(text, TextRange(0, text.length))
                        }) { Text(tr("Вставить")) }
                    } },
                    textStyle = fieldTextStyle, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                    isError = invalid,
                    supportingText = {
                        Text(when {
                            pasteFailed -> tr("Скопируйте один эмодзи")
                            invalid -> error
                            else -> hint(value)
                        })
                    },
                )
                suggestions?.invoke(value) { field = TextFieldValue(it, TextRange(0, it.length)) }
            }
            LaunchedEffect(focus) { focus.requestFocus() }
        },
        dismissButton = { PinTextButton(dismiss) { Text(tr("Отмена")) } },
        confirmButton = { PinButton(::confirm, enabled = value != null) { Text(tr("Готово")) } },
    )
}

@Composable
internal fun HabitWeek(h: HabitInfo, today: Long) {
    if (LocalPlanner.current.compact) return
    val colors = MaterialTheme.colorScheme
    val accent = habitInk(h.color)
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        for (day in today - 6..today) {
            val marked = day in h.doneDays
            val scheduled = Habits.isScheduled(h, day)
            val date = LocalDate.ofEpochDay(day).dayOfMonth.toString()
            val state = if (marked) "✓" else if (scheduled) "○" else "–"
            Box(
                Modifier.sizeIn(minWidth = 26.dp, minHeight = 26.dp)
                    .semantics { contentDescription = "$date $state" }
                    .then(when {
                        marked -> Modifier.background(accent.copy(alpha = 0.18f), CircleShape)
                        day == today -> Modifier.border(1.dp, colors.outline, CircleShape)
                        else -> Modifier
                    }),
                contentAlignment = Alignment.Center,
            ) {
                Text(date, style = MaterialTheme.typography.labelMedium,
                    color = if (scheduled || marked) colors.onSurface else colors.onSurfaceVariant)
                if (marked) Box(Modifier.align(Alignment.BottomCenter).size(4.dp).background(accent, CircleShape))
            }
        }
    }
}
