package com.sonnik.pin.desktop

import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinTextButton
import com.sonnik.pin.ui.buttonShape
import com.sonnik.pin.ui.softCard
import com.sonnik.pin.ui.softDepth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.sonnik.pin.engine.tr
import kotlin.math.abs

/** Один знак «+» и один контур для всех кнопок добавления в шапках и панели дня. */
@Composable
internal fun PaneAddButton(
    label: String,
    modifier: Modifier = Modifier,
    shape: Shape = buttonShape(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    onClick: () -> Unit,
) {
    PinButton(onClick, modifier.softDepth(shape), shape = shape, contentPadding = contentPadding) {
        Icon(Icons.Default.Add, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label)
    }
}

/** Заголовок раздела с кнопкой «добавить». */
@Composable
internal fun PaneHeader(title: String, subtitle: String?, addLabel: String?, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineLarge)
            subtitle?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (addLabel != null) PaneAddButton(addLabel, onClick = onAdd)
    }
}

@Composable
internal fun Card(onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().softCard(16.dp).clip(RoundedCornerShape(16.dp)).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) { content() }
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun FieldLabel(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Раздел панели настроек: заголовок и его блоки в 14 dp друг от друга. Над заголовком 10 dp и под последним блоком 2 dp:
 * с шагом самой панели (14) от последнего блока одного раздела до заголовка следующего выходит 26 dp — разделы читаются
 * группами, а не одной лентой.
 */
@Composable
internal fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 10.dp, bottom = 2.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

/**
 * Размер окна правки: не выше рабочей области экрана (без панели задач, рамки и заголовка). Окно фиксированной высоты на маленьком
 * экране или при большом масштабе не помещалось: Windows срезает верх, а низ заезжает на панель задач. Поля в окнах прокручиваются.
 */
internal fun dialogSize(width: Int, height: Int): DpSize {
    val usable = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds.height - 48
    return DpSize(width.dp, minOf(height, usable).coerceAtLeast(400).dp)
}

/** Окно правки: поля сверху с прокруткой, кнопки снизу; окно можно растягивать. */
@Composable
internal fun EditDialog(title: String, height: Int, onClose: () -> Unit, content: @Composable () -> Unit) {
    DialogWindow(
        onCloseRequest = onClose,
        title = title,
        state = rememberDialogState(size = dialogSize(560, height)),
        resizable = true,
    ) {
        DarkTitleBar()
        PinTheme { content() }
    }
}

/**
 * Строка сообщения формы над кнопками. Поля прокручиваются, и сообщение в их конце (как было) оказывалось за нижней кромкой
 * окна: «Сохранить» с пустым названием будто ничего не делал, а «Напишите, что сделать» стояло на сотни пикселей ниже видимого.
 * Без сообщения строка держит место — появление ошибки не двигает поля и кнопки.
 */
@Composable
internal fun FormNotice(error: String?) {
    Text(
        error ?: " ",
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 2.dp),
    )
}

/** [error] — сообщение проверки полей: строкой над кнопками ([FormNotice]), всегда на виду. */
@Composable
internal fun DialogBody(buttons: @Composable RowScope.() -> Unit, error: String? = null, fields: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            fields()
        }
        FormNotice(error)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            buttons()
        }
    }
}

/** Пауза после принятого действия, в течение которой повторный щелчок по тому же месту игнорируется ([DoubleClickGuard]). */
internal const val DOUBLE_CLICK_GAP_MS = 600L

/**
 * Защита от двойного щелчка там, где после действия на месте кнопки встаёт уже другое: в разборе перенесённых — кнопки
 * следующей задачи, после «Удалить» — «Да, удалить». Второй щелчок двойного (100–500 мс после первого) не должен сработать.
 * [admit] пропускает действие не раньше [gapMs] после предыдущего принятого; моменты передаёт вызывающий.
 */
internal class DoubleClickGuard(private val gapMs: Long = DOUBLE_CLICK_GAP_MS) {
    private var lastAt: Long? = null

    /** Пропустить действие в момент [now]: true — можно, момент запомнен; false — слишком скоро после предыдущего. */
    fun admit(now: Long): Boolean {
        val last = lastAt
        if (last != null && now - last < gapMs) return false
        lastAt = now
        return true
    }
}

/**
 * Защита галочки в списке от второго щелчка двойного. После первого щелчка строка уходит из списка, и на её место встаёт
 * соседняя — второй щелчок попадает уже в чужую галочку. Второй щелчок не срабатывает, если пришёл скорее [gapMs] после
 * принятого и в ту же точку экрана (в пределах радиуса галочки); щелчки по другим местам проходят как обычно — быстро
 * отмечать разные строки можно.
 */
internal class ToggleSpot(private val gapMs: Long = DOUBLE_CLICK_GAP_MS, private val now: () -> Long = System::currentTimeMillis) {
    private var lastAt = 0L
    private var lastX = Float.NaN
    private var lastY = Float.NaN

    /** Пропустить щелчок в точке окна ([x], [y] — пиксели): true — можно, точка запомнена; false — второй щелчок двойного. */
    fun admit(x: Float, y: Float, radius: Float): Boolean {
        val at = now()
        val same = abs(x - lastX) <= radius && abs(y - lastY) <= radius
        if (same && at - lastAt < gapMs) return false
        lastAt = at
        lastX = x
        lastY = y
        return true
    }
}

/** Галочки всех списков окна — одна защита: сравниваются точки щелчков по разным строкам. */
internal val toggleSpot = ToggleSpot()

/**
 * Действие, которое нельзя отменить (удалить, убрать вложение), — в два шага: первое нажатие спрашивает, и только нажатие
 * «Да…» после паузы ([DOUBLE_CLICK_GAP_MS]) выполняет — второй щелчок двойного по первой кнопке, попади он в подтверждение,
 * ничего не удалит. [action] задают на каждой перерисовке окна — она видит актуальные данные.
 */
internal class Ask(private val now: () -> Long = System::currentTimeMillis) {
    var action: () -> Unit = {}
    var open by mutableStateOf(false)
        private set
    private val guard = DoubleClickGuard()

    /** Первая кнопка («Удалить»): показать вопрос. */
    fun ask() {
        open = true
        guard.admit(now())
    }

    /** «Да…»: выполняет [action], если с показа вопроса прошла пауза; иначе щелчок слишком скоро — ничего. */
    fun yes() {
        if (!open || !guard.admit(now())) return
        open = false
        action()
    }

    /** «Нет»: закрыть вопрос. */
    fun no() {
        open = false
    }
}

/** Вопрос окна ([Ask]) с действием [action]; [key] — что правят (запись), при его смене вопрос закрывается. */
@Composable
internal fun rememberAsk(key: Any?, action: () -> Unit): Ask {
    val ask = remember(key) { Ask() }
    ask.action = action
    return ask
}

/**
 * Кнопка необратимого действия в два шага ([Ask]): «Удалить»; после нажатия — вопрос, «Да, …» и «Нет». Вопрос ([question])
 * пишут длиннее кнопки: на месте её правого края не должно оказаться «Да…» — второй щелчок двойного удалял бы без вопроса.
 */
@Composable
internal fun RowScope.TwoStepButton(ask: Ask, label: String, question: String, yes: String = tr("Да, удалить")) {
    val error = MaterialTheme.colorScheme.error
    if (ask.open) {
        Text(question, modifier = Modifier.align(Alignment.CenterVertically))
        PinTextButton(onClick = ask::yes) { Text(yes, color = error) }
        PinTextButton(onClick = ask::no) { Text(tr("Нет")) }
    } else {
        PinTextButton(onClick = ask::ask) { Text(label, color = error) }
    }
}
