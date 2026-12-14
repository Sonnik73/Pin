package com.sonnik.pin.desktop

import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.sonnik.pin.engine.tr

/** Что теряется при выходе из программы. */
internal enum class QuitLoss { EDITS, DRAFTS, QUICK_LINE, FOCUS }

/**
 * Что теряется при выходе — только настоящее (все комбинации проверяет тест). Правки, ещё не в общем файле, не теряются:
 * они уже в копии на этом компьютере и уедут в файл при следующем запуске — кроме случая, когда копию записать не удалось
 * ([copyBroken]). Набранное в окнах правки ([drafts] — сколько окон с несохранённым) и строка быстрого добавления ([typing])
 * живут только в памяти. Идущий фокус-таймер ([focusing]) выход переживает (минуты сохранятся), но сигнал об окончании
 * отрезка не прозвучит, пока программа закрыта.
 */
internal fun quitLosses(unsaved: Boolean, copyBroken: Boolean, drafts: Int, typing: Boolean, focusing: Boolean): List<QuitLoss> = buildList {
    if (unsaved && copyBroken) this += QuitLoss.EDITS
    if (drafts > 0) this += QuitLoss.DRAFTS
    if (typing) this += QuitLoss.QUICK_LINE
    if (focusing) this += QuitLoss.FOCUS
}

/** Что найдено на вопрос «есть что терять»: потери и сколько окон правки с несохранённым (для текста вопроса). */
internal class QuitRisk(val losses: List<QuitLoss>, val drafts: Int)

internal fun quitRisk(unsaved: Boolean, copyBroken: Boolean, drafts: Int, typing: Boolean, focusing: Boolean) =
    QuitRisk(quitLosses(unsaved, copyBroken, drafts, typing, focusing), drafts)

/** Строка вопроса о выходе для одной потери; [drafts] — сколько окон правки с несохранённым. */
internal fun lossLine(loss: QuitLoss, drafts: Int): String = when (loss) {
    QuitLoss.EDITS -> tr("несохранённые правки — копию на этом компьютере записать не удалось")
    // Одно окно — «в окне», несколько — с числом в скобках: склонять число не нужно.
    QuitLoss.DRAFTS -> if (drafts == 1) tr("набранное в окне правки") else tr("набранное в окнах правки ({0})", drafts)
    QuitLoss.QUICK_LINE -> tr("набранная строка быстрого добавления")
    QuitLoss.FOCUS -> tr("работающий фокус-таймер — сигнал об окончании отрезка не прозвучит")
}

internal fun quitLines(risk: QuitRisk): List<String> = risk.losses.map { lossLine(it, risk.drafts) }

/** Ключ окна правки задачи в [Drafts]: за ними следит главное окно, а не само окно. */
internal class TaskDraftKey(val key: Int)

/**
 * Окна правки с несохранённым набранным: «Выход» спрашивает [count]. Окно отмечает себя само ([set]), когда в нём есть
 * что терять, и снимает отметку ([forget]), сохранив или закрывшись. Иначе вопрос о выходе молчал бы о набранном.
 */
internal object Drafts {
    private val dirty = HashSet<Any>()

    fun set(key: Any) = synchronized(this) { dirty += key }

    fun forget(key: Any) = synchronized(this) { dirty -= key }

    val count: Int get() = synchronized(this) { dirty.size }

    /**
     * Окна правки задачи — ровно [keys] (закрытые забываются). Открытое окно считается с несохранённым, пока само окно
     * не сообщит, меняли ли в нём что-нибудь (см. [PinMainWindow]).
     */
    fun taskWindows(keys: Collection<Int>) = synchronized(this) {
        dirty.removeAll { it is TaskDraftKey }
        keys.forEach { dirty += TaskDraftKey(it) }
    }
}

/**
 * Просьба выйти: её подают значок в трее и крестик ([ask]), а оценивает главное окно — только ему известно, что не
 * сохранено ([probe]). Терять нечего — выходят сразу, окно не дёргают; есть что — окно показывают и спрашивают.
 */
internal class QuitAsk {
    /** Что теряется сейчас; задаёт главное окно. */
    var probe: (() -> QuitRisk?)? = null

    /** Ответ на вопрос: true — «Выйти». */
    var onAnswer: ((Boolean) -> Unit)? = null

    /** Открыт вопрос «Закрыть Pin?». */
    var asking by mutableStateOf(false)
        private set

    /** Что нашлось на момент вопроса. */
    var risk: QuitRisk? = null
        private set

    /** Спросить: true — есть что терять, вопрос открыт (окно показывают); false — выходят без вопроса. */
    fun ask(): Boolean {
        val found = probe?.invoke() ?: return false
        if (found.losses.isEmpty()) return false
        risk = found
        asking = true
        return true
    }

    fun answer(quit: Boolean) {
        asking = false
        onAnswer?.invoke(quit)
    }
}

/** Содержимое вопроса о выходе: что пропадёт, «Остаться» и «Выйти». */
@Composable
internal fun QuitContent(lines: List<String>, onQuit: () -> Unit, onStay: () -> Unit) {
    DialogBody(
        buttons = {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onStay) { Text(tr("Остаться")) }
            Button(onClick = onQuit) { Text(tr("Выйти")) }
        },
    ) {
        Hint(tr("При выходе пропадёт:"))
        lines.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
    }
}
