package com.sonnik.pin.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.window.DialogProperties
import com.sonnik.pin.engine.tr

// В настольном окне не нужны отступы для экранной клавиатуры Android.
internal val HabitInputWindow = DialogProperties()
internal fun Modifier.habitInputInsets(): Modifier = this
internal fun habitIconHint() = tr("Нажмите Win + . или вставьте эмодзи из буфера обмена.")
