package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.DialogWindowScope
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.HelpDialog
import com.sonnik.pin.ui.HelpIcon

/** F1 обрабатывает только текущее окно. Нажатие и кнопка ведут в одну и ту же статью. */
internal class WindowHelp {
    var open by mutableStateOf(false)
    var appearance by mutableStateOf(false)

    var quickNote: (() -> Unit)? = null
    var switchNote: (() -> Unit)? = null
    var toggleNotePanels: (() -> Unit)? = null
    fun onKey(event: KeyEvent): Boolean {
        if (event.key == Key.F11 && !event.isCtrlPressed && !event.isAltPressed && !event.isShiftPressed &&
            !event.isMetaPressed && !open && toggleNotePanels != null) {
            // Удержание клавиши не должно многократно переключать панели.
            if (event.type == KeyEventType.KeyUp) toggleNotePanels?.invoke()
            return true
        }
        if (event.isCtrlPressed && !event.isShiftPressed && !event.isAltPressed && event.key == Key.O && switchNote != null) {
            if (event.type == KeyEventType.KeyDown) switchNote?.invoke()
            return true
        }
        if (event.isCtrlPressed && event.isShiftPressed && event.key == Key.N && quickNote != null) {
            if (event.type == KeyEventType.KeyDown) quickNote?.invoke()
            return true
        }
        if (event.key != Key.F1) return false
        if (event.type == KeyEventType.KeyDown) open = true
        return true
    }

    @Composable
    fun Bar(topic: HelpTopic, notices: @Composable () -> Unit = {}) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp)) {
            Column(Modifier.weight(1f)) { notices() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("F1", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
                HelpIcon(topic, Modifier.size(40.dp)) { open = true }
            }
        }
        if (open) HelpDialog(topic, desktop = true) { open = false }
    }
}

internal val LocalMainHelp = staticCompositionLocalOf<WindowHelp?> { null }

internal fun Tab.helpTopic(archive: Boolean, welcome: Boolean, appearance: Boolean): HelpTopic {
    if (welcome && this != Tab.SETTINGS) return HelpTopic.FILES
    return when (this) {
        Tab.TODAY -> HelpTopic.TODAY
        Tab.CALENDAR -> HelpTopic.CALENDAR
        Tab.PEOPLE -> HelpTopic.PEOPLE
        Tab.NOTES -> HelpTopic.NOTES
        Tab.PLANS -> HelpTopic.PLANS
        Tab.MOMENTS -> HelpTopic.MOMENTS
        Tab.HABITS -> HelpTopic.HABITS
        Tab.STATS -> HelpTopic.STATS
        Tab.MATRIX -> HelpTopic.MATRIX
        Tab.FOCUS -> HelpTopic.FOCUS
        Tab.SEARCH -> if (archive) HelpTopic.ARCHIVE else HelpTopic.SEARCH
        Tab.SETTINGS -> if (appearance) HelpTopic.APPEARANCE else HelpTopic.SETTINGS
    }
}

/** Полоса справки занимает своё место над формой. На низком экране поля остаются в прокрутке. */
@Composable
internal fun FormWindow(
    title: String, width: Int, height: Int, onClose: () -> Unit, topic: HelpTopic?,
    content: @Composable DialogWindowScope.() -> Unit,
) {
    val help = remember { WindowHelp() }
    DialogWindow(
        onCloseRequest = onClose,
        title = title,
        state = rememberDialogState(size = dialogSize(width, if (topic == null) height else height + 40)),
        resizable = true,
        onPreviewKeyEvent = { topic != null && help.onKey(it) },
    ) {
        DarkTitleBar()
        PinTheme {
            if (topic == null) content() else Column(Modifier.fillMaxSize()) {
                help.Bar(topic)
                Box(Modifier.weight(1f).fillMaxWidth()) { content() }
            }
        }
    }
}
