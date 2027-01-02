package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalContext
import com.sonnik.pin.engine.ShareText
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.sonnik.pin.PinApp
import androidx.compose.runtime.collectAsState
import com.sonnik.pin.engine.QuickAdd
import com.sonnik.pin.engine.QuickAdd.QuickMarkKind
import com.sonnik.pin.engine.QuickDraft
import com.sonnik.pin.engine.RuText
import kotlinx.coroutines.launch
import com.sonnik.pin.engine.tr

/** Подсветка распознанного в поле: дата/время/«!» — акцентом, теги и список — вторым акцентом. */
internal class QuickAddHighlight(marks: List<com.sonnik.pin.engine.QuickAdd.QuickMark>, accent: androidx.compose.ui.graphics.Color, second: androidx.compose.ui.graphics.Color) :
    VisualTransformation {
    private val spans = marks.map { m ->
        Triple(
            m.start,
            m.end,
            when (m.kind) {
                QuickMarkKind.TAG, QuickMarkKind.LIST -> SpanStyle(color = second, fontWeight = FontWeight.Medium)
                else -> SpanStyle(color = accent, fontWeight = FontWeight.Medium)
            },
        )
    }

    override fun filter(text: AnnotatedString): TransformedText = TransformedText(
        buildAnnotatedString {
            append(text.text)
            // Диапазоны — индексы той строки, по которой их считали. Выйдя за её конец, обрезаются; перевёрнутые пропускаются.
            spans.forEach { (start, end, style) ->
                val from = start.coerceIn(0, text.length)
                val to = end.coerceIn(from, text.length)
                if (to > from) addStyle(style, from, to)
            }
        },
        OffsetMapping.Identity,
    )
}

/** Правки атрибутов чипами поверх разобранной строки; сбрасываются, когда текст изменили. */
private data class QuickOverrides(val day: Long? = null, val time: Int? = null, val hasTime: Boolean = false, val priority: com.sonnik.pin.engine.Priority? = null)

/** Пример-чип для пустого поля: тап подставляет пример в ввод. */
@Composable
private fun ExampleChip(label: String, onClick: () -> Unit) {
    Surface(
        shape = chipShape(),
        shadowElevation = if (LocalStyle.current.raised) 1.dp else 0.dp,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** Чип атрибута: тап — поправить (дата, время, важность), без действия — просто показать (тег, список). */
@Composable
private fun AttrChip(label: String, active: Boolean = false, onClick: (() -> Unit)? = null) {
    Surface(
        shape = chipShape(),
        shadowElevation = if (LocalStyle.current.raised) 1.dp else 0.dp,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        onClick = onClick ?: {},
        enabled = onClick != null,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (active) androidx.compose.ui.text.font.FontWeight.SemiBold else null,
            color = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

private const val DAY_MILLIS = 24 * 60 * 60 * 1000L

/** Строка быстрого добавления: распознанное подсвечивается, атрибуты — чипами, тап поправит их. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QuickAddField(
    today: Long,
    onAdd: (QuickDraft) -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false,
    initialText: String = "",
    rankedTags: @Composable () -> List<String> = { emptyList() },
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    val context = LocalContext.current
    var focused by remember { mutableStateOf(false) }
    // Голосовой ввод: распознавание речи Android (по возможности без интернета); результат — в строку для проверки.
    val speechAvailable = remember { SpeechRecognizer.isRecognitionAvailable(context) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { heard ->
            text = heard.replaceFirstChar { it.uppercase() }
        }
    }
    val shown = text
    val parsed = remember(shown, today) { if (shown.isBlank()) null else QuickAdd.parse(shown, today) }
    // Правки чипами живут до следующей правки текста: изменил строку — разбор заново.
    var overrides by remember(text, today) { mutableStateOf(QuickOverrides()) }
    val draft = parsed?.let { p ->
        p.copy(
            day = overrides.day ?: p.day,
            timeMinutes = if (overrides.hasTime) overrides.time else p.timeMinutes,
            priority = overrides.priority ?: p.priority,
        )
    }
    // Диалоги даты и времени переживают поворот — как текст в поле и состояние диалогов редактора.
    var pickDate by rememberSaveable { mutableStateOf(false) }
    var pickTime by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    // Ключ — сама строка: разные строки разбираются в одинаковый черновик (пробелы схлопываются, регистр не важен),
    // а подсветка — индексы именно той строки, что в поле. По старому тексту выходил сдвиг, а то и перевёрнутый диапазон.
    val highlight = remember(text, parsed, colors.primary, colors.tertiary) {
        parsed?.let { QuickAddHighlight(QuickAdd.marks(text, it), colors.primary, colors.tertiary) } ?: VisualTransformation.None
    }
    val focus = remember { FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun submit() {
        val d = QuickAdd.forSubmit(text, today, shown, draft) ?: return
        onAdd(d)
        text = ""
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { TodayQuickHint(phone = true) },
        supportingText = if (draft == null && !focused) null else ({
            when {
                // Пустое поле — примеры одним тапом: видно, что вообще можно писать.
                draft == null && text.isBlank() -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(tr("завтра в 9 тренировка"), tr("в пятницу отчёт #работа"), tr("! срочно позвонить")).forEach { ex ->
                        ExampleChip(ex) { text = ex }
                    }
                }
                draft == null -> Unit
                draft.title.isBlank() -> Text(tr("Добавьте, что сделать"))
                else -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AttrChip(RuText.relativeDay(draft.day, today), active = overrides.day != null, onClick = { pickDate = true })
                    if (draft.timeMinutes != null) {
                        AttrChip(RuText.time(draft.timeMinutes), active = overrides.hasTime, onClick = { pickTime = true })
                    } else {
                        AttrChip(tr("+ время"), onClick = { pickTime = true })
                    }
                    // «важная» выключается тапом, «+ важно» — включает; правка сбрасывается к тому, что в строке.
                    if (draft.priority == com.sonnik.pin.engine.Priority.HIGH) {
                        // Явное «не важная»: «то, что в строке» при «!» в строке — та же важность, чип бы не снимался.
                        AttrChip(tr("важная"), active = true, onClick = { overrides = overrides.copy(priority = com.sonnik.pin.engine.Priority.NORMAL) })
                    } else {
                        AttrChip(tr("+ важно"), onClick = { overrides = overrides.copy(priority = com.sonnik.pin.engine.Priority.HIGH) })
                    }
                    draft.tags.forEach { AttrChip("#$it") }
                    draft.list?.let { AttrChip("@$it") }
                }
            }
        }),
        singleLine = true,
        visualTransformation = highlight,
        trailingIcon = {
            Row {
                if (speechAvailable && text.isEmpty() && com.sonnik.pin.engine.Feature.VOICE.on()) {
                    IconButton(onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU")
                            .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Например: «завтра в шесть позвонить маме»")
                        runCatching { speech.launch(intent) }
                    }) {
                        Icon(PinIcons.Mic, contentDescription = tr("Сказать голосом"))
                    }
                }
                IconButton(onClick = ::submit, enabled = draft?.title?.isNotBlank() == true) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = tr("Добавить"))
                }
            }
        },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }),
        shape = if (LocalStyle.current != com.sonnik.pin.engine.PinStyle.CLASSIC) RoundedCornerShape(LocalStyle.current.cardRadius(14)) else androidx.compose.material3.OutlinedTextFieldDefaults.shape,
        colors = quickFieldColors(),
        modifier = modifier.focusRequester(focus).onFocusChanged { focused = it.isFocused },
    )

    if (com.sonnik.pin.engine.Feature.TAGS.on()) QuickTagHints(text, rankedTags) { text = it }

    if (pickDate && draft != null) {
        // День мог прийти из строки («через 999 месяцев») или с синхронизацией — год выбирается и за пределами 1900–2100.
        val state = rememberDatePickerState(initialSelectedDateMillis = draft.day * DAY_MILLIS, yearRange = pickerYearRange(draft.day))
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                PinTextButton(onClick = {
                    state.selectedDateMillis?.let { overrides = overrides.copy(day = Math.floorDiv(it, DAY_MILLIS)) }
                    pickDate = false
                }) { Text(tr("Готово")) }
            },
            dismissButton = { PinTextButton(onClick = { pickDate = false }) { Text(tr("Отмена")) } },
        ) {
            // Окно диалога даёт пикеру локаль системы — внутри нужна локаль интерфейса.
            UiLanguage { PlannerDatePicker(state = state, showModeToggle = false) }
        }
    }
    if (pickTime) {
        val initial = draft?.timeMinutes ?: (9 * 60)
        val state = rememberTimePickerState(initialHour = initial / 60, initialMinute = initial % 60, is24Hour = true)
        AlertDialog(
            onDismissRequest = { pickTime = false },
            title = { Text(tr("Время")) },
            text = { UiLanguage { TimePicker(state = state) } },
            confirmButton = {
                PinTextButton(onClick = { overrides = overrides.copy(time = state.hour * 60 + state.minute, hasTime = true); pickTime = false }) { Text(tr("Готово")) }
            },
            dismissButton = {
                PinTextButton(onClick = { overrides = overrides.copy(time = null, hasTime = true); pickTime = false }) { Text(tr("Без времени")) }
            },
        )
    }
}

/** Окно быстрого добавления поверх рабочего стола (кнопка «+» в виджете). */
class QuickAddActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val repo = (application as PinApp).repository
        // «Поделиться → Pin»: тема и текст из другого приложения; ссылки и остальное — в описание задачи.
        val shared = if (intent?.action == Intent.ACTION_SEND) {
            ShareText.parse(intent.getStringExtra(Intent.EXTRA_SUBJECT), intent.getStringExtra(Intent.EXTRA_TEXT))
        } else {
            null
        }
        var today by mutableLongStateOf(Long.MIN_VALUE)
        lifecycleScope.launch { today = repo.logicalDay().today() }
        val disabledFeatures = (application as PinApp).featureSettings.disabled.value
        setContent {
            androidx.compose.runtime.CompositionLocalProvider(LocalDisabledFeatures provides disabledFeatures) {
            PinTheme {
                Box(
                    Modifier
                        .fillMaxSize()
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() }
                        .imePadding(),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (today != Long.MIN_VALUE) {
                        Surface(
                            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth().clickable(enabled = false) {},
                        ) {
                            Column(Modifier.padding(20.dp)) {
                                var noteMode by androidx.compose.runtime.saveable.rememberSaveable {
                                    mutableStateOf(intent?.getBooleanExtra("quick_note", false) == true || intent?.type?.startsWith("image/") == true)
                                }
                                if (com.sonnik.pin.engine.Feature.NOTES !in disabledFeatures) {
                                    NoteStrip {
                                        PinFilterChip(!noteMode, { noteMode = false }, { Text(tr("Задача")) })
                                        PinFilterChip(noteMode, { noteMode = true }, { Text(tr("Заметка")) })
                                    }
                                }
                                if (noteMode && com.sonnik.pin.engine.Feature.NOTES !in disabledFeatures) {
                                    QuickNote(intent, repo, this@QuickAddActivity)
                                } else {
                                HelpTitle(
                                    if (shared != null) tr("📌 Задача из «Поделиться»") else tr("📌 Новая задача"),
                                    HelpTopic.QUICK,
                                )
                                QuickAddField(
                                    rankedTags = {
                                        val entries by repo.allEntries.collectAsState(initial = emptyList())
                                        remember(entries) { com.sonnik.pin.engine.Tags.ranked(entries.flatMap { it.tagList }) }
                                    },
                                    today = today,
                                    autoFocus = true,
                                    initialText = shared?.line.orEmpty(),
                                    onAdd = { d ->
                                        lifecycleScope.launch {
                                            repo.quickAdd(d, shared?.body.orEmpty())
                                            if (shared != null) {
                                                android.widget.Toast.makeText(this@QuickAddActivity, tr("Добавлено в Pin"), android.widget.Toast.LENGTH_SHORT).show()
                                            }
                                            finish()
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                                if (!shared?.body.isNullOrBlank()) {
                                    Text(
                                        tr("В описание: {0}", shared!!.body.replace("\n", " · ")),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                    )
                                }
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
