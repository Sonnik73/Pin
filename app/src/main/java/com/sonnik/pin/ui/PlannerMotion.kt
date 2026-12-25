package com.sonnik.pin.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.sonnik.pin.engine.tr
import kotlin.math.sin

// Прежний переключатель записывал «0» и «1». Оба значения сохраняют свой смысл.
internal enum class MotionMode(val key: String) { OFF("0"), MINIMAL("minimal"), FULL("1") }

// Desktop оставляет посещённые вкладки в композиции. Скрытой вкладке не нужны кадры.
internal val LocalWindowActive = compositionLocalOf { true }
internal val LocalPaneVisible = compositionLocalOf { true }

@Composable
internal fun ambientMotion() = LocalPlanner.current.motionMode == MotionMode.FULL &&
    LocalWindowActive.current && LocalPaneVisible.current && LocalWindowInfo.current.isWindowFocused

@Composable
internal fun MotionChoices(options: PlannerOptions) {
    val selected = options.motionMode
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Text(tr("Анимации Pin"), style = MaterialTheme.typography.titleMedium)
        for (mode in MotionMode.entries) {
            val (name, hint) = when (mode) {
                MotionMode.OFF -> tr("Выключены") to tr("Без эффектов Pin")
                MotionMode.MINIMAL -> tr("Минимальные") to tr("Только отклик на действия")
                MotionMode.FULL -> tr("Полные") to tr("Отклик, пульсация, живой фон и персонажи")
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected == mode, role = Role.RadioButton) { options.motionMode = mode }
                .padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected == mode, onClick = null, modifier = Modifier.padding(horizontal = 10.dp))
                Column(Modifier.weight(1f)) {
                    Text(name)
                    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun Modifier.pressMotion(press: MutableInteractionSource): Modifier {
    if (!LocalPlanner.current.motion) return this
    val scale = remember { Animatable(1f) }
    LaunchedEffect(press) {
        // Даже короткий щелчок успевает продавить кнопку. Обработчик нажатия не ждёт анимацию.
        press.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> scale.animateTo(.968f, tween(65))
                is PressInteraction.Cancel, is PressInteraction.Release -> scale.animateTo(1f, tween(115))
            }
        }
    }
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

// Не держим вторую копию экрана во время перехода. Фокус, прокрутка и действия
// с первого кадра принадлежат новому экрану. При первом открытии сдвига нет.
@Composable
internal fun Modifier.motionShift(index: Long, horizontal: Boolean = false): Modifier {
    if (!LocalPlanner.current.motion) return this
    var last by remember { mutableLongStateOf(index) }
    val direction = remember(index) { index.compareTo(last) }
    SideEffect { last = index }
    val phase = remember(index) { Animatable(if (direction == 0) 1f else 0f) }
    LaunchedEffect(phase) {
        if (direction != 0) phase.animateTo(1f, tween(210))
    }
    return graphicsLayer {
        val left = 1f - phase.value
        alpha = 1f - .38f * left
        if (horizontal) translationX = direction * 14.dp.toPx() * left
        else translationY = 6.dp.toPx() * left
    }
}

@Composable
internal fun Modifier.counterMotion(number: Int): Modifier = motionShift(number.toLong())

// Вызывается и для нулевой серии, иначе первая отметка не вызовет отклика.
@Composable
internal fun streakMotion(streak: Int): Modifier {
    if (!LocalPlanner.current.motion) return Modifier
    var previous by remember { mutableIntStateOf(streak) }
    val phase = remember { Animatable(1f) }
    LaunchedEffect(streak) {
        val grew = streak > previous
        previous = streak
        if (grew) {
            phase.snapTo(0f)
            phase.animateTo(1f, tween(420))
        } else phase.snapTo(1f)
    }
    return Modifier.graphicsLayer {
        val lift = sin(phase.value * Math.PI).toFloat()
        translationY = -3.dp.toPx() * lift
        scaleX = 1f + .12f * lift
        scaleY = scaleX
    }
}
