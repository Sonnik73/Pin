package com.sonnik.pin.ui

import com.sonnik.pin.engine.PinStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.remember
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarHost
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.engine.tr

/**
 * Вкладки с их экранами: «Сегодня», «Календарь», «Люди», «Итоги» или «Привычки» (встаёт на место «Итогов», когда их
 * выключили), «Планы» или «Важные даты»; под ними плашки «Отменить» и нижняя панель. Состояние вкладки держит [tabState].
 * Переходы (экран поверх, редактор новой задачи, карточка человека) решает корень — сюда переданы действия.
 */
@Composable
internal fun TabScreens(
    viewModel: PinViewModel,
    state: PinUi,
    tab: Tab,
    disabled: Set<com.sonnik.pin.engine.Feature>,
    tabState: androidx.compose.runtime.saveable.SaveableStateHolder,
    plansSection: PlansSection,
    onPlansSection: (PlansSection) -> Unit,
    focusState: com.sonnik.pin.engine.FocusState?,
    snackbar: SnackbarHostState,
    appContext: android.content.Context,
    open: (String) -> Unit,
    /** Новая задача на этот день — открывается полным редактором. */
    onAdd: (Long) -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    onReview: () -> Unit,
    onFocus: () -> Unit,
    onMatrix: () -> Unit,
    onArchive: () -> Unit,
    onHabitOpen: (String?) -> Unit,
    onPlanOpen: (String?) -> Unit,
    /** Карточка человека; без id — новый человек. */
    onPerson: (String?) -> Unit,
    onTab: (Tab) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
    // Если скрыты все вкладки, оставляем вход в настройки.
    val activeTab = when {
        tab.visible(disabled) -> tab
        // «Итоги» выключили — на их место встают «Привычки», и наоборот.
        tab == Tab.STATS && Tab.HABITS.visible(disabled) -> Tab.HABITS
        tab == Tab.HABITS && Tab.STATS.visible(disabled) -> Tab.STATS
        else -> Tab.entries.firstOrNull { it.visible(disabled) }
    }
    if (activeTab == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            PinButton(onClick = onSettings) { Text(tr("Настройки")) }
        }
        return
    }
    val fullScreen = activeTab == Tab.NOTES && LocalNotes.current?.fullScreen == true
    // У заметок своя шапка без TopAppBar, в том числе в редакторе и на графе.
    // Боковой вырез и навигацию учитываем до поглощения отступа нижней панели.
    val safeNotes = if (activeTab == Tab.NOTES) Modifier.windowInsetsPadding(
        WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    ) else Modifier
    val insets = if (fullScreen) Modifier.navigationBarsPadding() else Modifier.consumeWindowInsets(WindowInsets.navigationBars)
    Box(Modifier.weight(1f).then(safeNotes).then(insets).motionShift(activeTab.ordinal.toLong())) {
        // Состояние вкладки держится отдельным держателем над экранами: вкладки уходят из композиции и при открытии
        // экрана поверх, а вернуться нужно туда же — на тот же месяц, с тем же запросом поиска.
        tabState.SaveableStateProvider(activeTab.name) {
            when (activeTab) {
                Tab.TODAY -> TodayScreen(
                    ui = state,
                    onResolve = viewModel::resolveConflict,
                    onOpen = open,
                    onAdd = { onAdd(state.today) },
                    onToggle = viewModel::setDone,
                    onSettings = onSettings,
                    onQuickAdd = viewModel::quickAdd,
                    onSearch = onSearch,
                    onReview = onReview,
                    onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                    onHabitOpen = { onHabitOpen(it) },
                    focus = focusState,
                    onFocus = onFocus,
                    onMatrix = onMatrix,
                    onArchive = onArchive,
                    onTomorrow = LocalQuickActions.current?.tomorrow(state),
                    onFail = viewModel::fail,
                    onBodyChange = viewModel::setBody,
                )
                Tab.CALENDAR -> CalendarScreen(
                    ui = state,
                    doneBetween = viewModel::doneBetween,
                    onOpen = open,
                    onAdd = { onAdd(it) },
                    onToggle = viewModel::setDone,
                    onSettings = onSettings,
                    phoneEvents = { from, to -> com.sonnik.pin.data.PhoneCalendar.between(appContext, from, to) },
                    onPhoneEvent = { com.sonnik.pin.data.PhoneCalendar.open(appContext, it) },
                    onBodyChange = viewModel::setBody,
                    jumpTo = viewModel.calendarJump.collectAsStateWithLifecycle().value,
                    onJumped = { viewModel.calendarJump.value = null },
                )
                Tab.PEOPLE -> PeopleScreen(
                    ui = state,
                    onOpen = { onPerson(it) },
                    onAdd = { onPerson(null) },
                    onSettings = onSettings,
                    onShare = viewModel::sharePeople,
                    onImportFile = viewModel::loadPeopleFile,
                )
                Tab.STATS -> {
                    val events by viewModel.statEvents.collectAsStateWithLifecycle()
                    StatsScreen(
                        state,
                        events,
                        onOpen = open,
                        onSettings = onSettings,
                        onHabitOpen = { onHabitOpen(it) },
                        onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                        onFocus = { viewModel.focusTask.value = null; onFocus() },
                    )
                }
                Tab.HABITS -> HabitsTabScreen(
                    state,
                    onHabitOpen = { onHabitOpen(it) },
                    onHabitToggle = { viewModel.toggleHabit(it, state.today) },
                    onFocus = { viewModel.focusTask.value = null; onFocus() },
                    onSettings = onSettings,
                )
                Tab.NOTES -> {
                    val events by viewModel.noteEvents.collectAsStateWithLifecycle(initialValue = emptyList())
                    NotesPane(state.entries.values, state.people, events, state.today, false, viewModel::saveNote,
                        back = { enabled, onBack -> androidx.activity.compose.BackHandler(enabled, onBack) },
                        chatTemplate = { onAdded ->
                            ChatNotesButton(state.entries.values, events, viewModel::importChatNotes, onAdded) { picked ->
                                val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
                                    androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
                                ) { uri ->
                                    if (uri != null) picked { checkNotNull(appContext.contentResolver.openInputStream(uri)) }
                                }
                                val select: () -> Unit = {
                                    launcher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                                }
                                select
                            }
                        },
                        voice = { insert -> if (com.sonnik.pin.engine.Feature.VOICE.on()) NoteVoice(insert) },
                        files = { e ->
                            if (com.sonnik.pin.engine.Feature.ATTACHMENTS.on()) AttachmentsSection(
                                com.sonnik.pin.engine.Attachments.parse(e.attachments), { viewModel.addAttachment(e.id, it) },
                                viewModel::openAttachment, { viewModel.removeAttachment(e.id, it.id) })
                        })
                }
                Tab.PLANS -> {
                    val plansOn = com.sonnik.pin.engine.Feature.PLANS !in disabled
                    val momentsOn = com.sonnik.pin.engine.Feature.MOMENTS !in disabled
                    val section = when {
                        !momentsOn -> PlansSection.PLANS
                        !plansOn -> PlansSection.MOMENTS
                        else -> plansSection
                    }
                    val switcher: (@Composable () -> Unit)? =
                        if (plansOn && momentsOn) ({ PlansSwitcher(section) { onPlansSection(it) } }) else null
                    if (section == PlansSection.MOMENTS) {
                        MomentsScreen(
                            ui = state,
                            onSave = viewModel::saveMoment,
                            onDelete = viewModel::delete,
                            onSettings = onSettings,
                            switcher = switcher,
                        )
                    } else {
                        PlansScreen(
                            ui = state,
                            onEdit = onPlanOpen,
                            onBodyChange = viewModel::setBody,
                            onSettings = onSettings,
                            switcher = switcher,
                        )
                    }
                }
            }
        }
    }
    SnackbarHost(snackbar, Modifier.fillMaxWidth())
    if (!fullScreen) PinNavigationBar(activeTab, onTab)
    }
}

/**
 * Нижняя панель. Подписи — в одну строку: при крупном системном шрифте «Календарь» иначе переносится
 * на две строки и сдвигает значок.
 */
@Composable
internal fun PinNavigationBar(tab: Tab, onSelect: (Tab) -> Unit) {
    val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
    // Подпись не растёт с системным шрифтом: пять вкладок на узком экране иначе не помещаются.
    val labelSize = 12.sp / fontScale
    val style = LocalStyle.current
    val scheme = MaterialTheme.colorScheme
    NavigationBar(containerColor = if (style.illustrated) scheme.navBackground(style) else scheme.surfaceContainer) {
        val disabled = LocalDisabledFeatures.current
        ordered(Tab.entries, LocalPlanner.current["tabs"]) { it.name }.filter { it.visible(disabled) }.forEach { t ->
            NavigationBarItem(
                selected = tab == t,
                colors = if (style != PinStyle.CLASSIC) NavigationBarItemDefaults.colors(
                    selectedIconColor = scheme.navInk(style),
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = scheme.navIndicator(style),
                ) else NavigationBarItemDefaults.colors(),
                onClick = { onSelect(t) },
                icon = { Icon(t.icon, contentDescription = null, modifier = Modifier.marker(tab == t, icon = true)) },
                label = { FitText(t.label(disabled), labelSize) },
            )
        }
    }
}


/**
 * Подпись в одну строку, которая уменьшается, пока не поместится в отведённую ширину
 * (на узких экранах «Календарь» иначе обрезался), но не мельче 9 sp.
 */
@Composable
private fun FitText(text: String, maxSize: androidx.compose.ui.unit.TextUnit) {
    androidx.compose.foundation.layout.BoxWithConstraints(contentAlignment = Alignment.Center) {
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val style = MaterialTheme.typography.labelMedium
        val width = constraints.maxWidth
        val density = androidx.compose.ui.platform.LocalDensity.current
        val size = androidx.compose.runtime.remember(text, width, maxSize, density) {
            var s = maxSize.value
            val min = 9f / density.fontScale
            while (s > min && measurer.measure(text, style.copy(fontSize = s.sp), maxLines = 1, softWrap = false).size.width > width) {
                s -= 0.5f
            }
            s.sp
        }
        Text(text, fontSize = size, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Clip)
    }
}

/** Что показано на вкладке «Планы». */
internal enum class PlansSection { PLANS, MOMENTS }

/** «Планы | Важные даты» в заголовке вкладки. */
@Composable
internal fun PlansSwitcher(section: PlansSection, onSelect: (PlansSection) -> Unit) {
    androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)) {
        PinFilterChip(
            selected = section == PlansSection.PLANS,
            onClick = { onSelect(PlansSection.PLANS) },
            label = { Text(tr("Планы")) },
        )
        PinFilterChip(
            selected = section == PlansSection.MOMENTS,
            onClick = { onSelect(PlansSection.MOMENTS) },
            label = { Text(tr("Важные даты")) },
        )
    }
}

/** Свайп и пункт меню ведут к тому же вопросу, что и «На дату…». */
internal fun QuickActions.tomorrow(state: PinUi): (String) -> Unit = { id ->
    state.entries[id]?.let { move(it, state.today + 1, null) }
}

@Composable
internal fun NoteVoice(insert: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let(insert)
    }
    NoteAction(PinIcons.Mic, tr("Голосовой ввод")) {
        val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try { launcher.launch(intent) } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, tr("Голосовой ввод недоступен"), android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}
