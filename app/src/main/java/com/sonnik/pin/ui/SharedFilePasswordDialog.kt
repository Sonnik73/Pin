package com.sonnik.pin.ui

import com.sonnik.pin.engine.HelpTopic
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sonnik.pin.PinApp
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFileSecret
import com.sonnik.pin.engine.tr

/**
 * Состояние окна пароля на общий файл: поля, проверка и сохранение — без интерфейса, чтобы проверить их напрямую.
 * Пароль не короче [SecretArchive.MIN_PASSWORD] и дважды одинаковый; пустое поле, когда пароль уже задан, — убрать его.
 */
internal class PasswordForm(
    private val hasPassword: Boolean,
    private val target: SharedFileSecret?,
    private val onSaved: () -> Unit,
    private val onFailure: (String) -> Unit,
) {
    var password by mutableStateOf("")
    var repeat by mutableStateOf("")
    var show by mutableStateOf(false)

    val mismatch: Boolean get() = password != repeat
    val problem: String? get() = SecretArchive.passwordProblem(password, repeat, hasPassword)

    /** Сохранить пароль на устройство (или убрать); нельзя — ничего не делает. */
    fun save() {
        if (problem != null) return
        // Устройства с хранилищем нет: пароль открытым текстом не храним — сообщение, окно остаётся.
        val secret = target ?: return onFailure(tr("Не удалось сохранить пароль"))
        try {
            // Пустое поле при заданном пароле — убрать пароль: устройство помнит его, пока общий файл не станет открытым.
            if (hasPassword && password.isEmpty()) secret.remove() else secret.set(password)
            onSaved()
        } catch (e: IllegalStateException) {
            onFailure(tr("Не удалось сохранить пароль"))
        }
    }
}

/** Окно пароля на общий файл: задать, сменить или убрать (пустое поле, когда пароль уже задан). */
@Composable
internal fun SharedFilePasswordDialog(hasPassword: Boolean, onMessage: (String) -> Unit, onClose: () -> Unit, onSaved: () -> Unit = onClose) {
    val app = LocalContext.current.applicationContext as? PinApp
    val form = remember(hasPassword) {
        PasswordForm(hasPassword, app?.sharedFilePassword, onSaved = onSaved, onFailure = onMessage)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { HelpTitle(tr("Пароль на общий файл"), HelpTopic.PASSWORD) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    tr("Pin.zip закрывается шифром при каждом сохранении. Тот же пароль введите на каждом телефоне и компьютере, где открыт этот файл. Забытый пароль восстановить нельзя."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val transformation = if (form.show) VisualTransformation.None else PasswordVisualTransformation()
                OutlinedTextField(
                    value = form.password,
                    onValueChange = { form.password = it },
                    label = { Text(tr("Новый пароль")) },
                    singleLine = true,
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.repeat,
                    onValueChange = { form.repeat = it },
                    label = { Text(tr("Ещё раз")) },
                    singleLine = true,
                    isError = form.mismatch,
                    supportingText = if (form.mismatch) ({ Text(tr("Пароли не совпадают")) }) else null,
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = form.show, onCheckedChange = { form.show = it })
                    Text(tr("Показать пароль"), style = MaterialTheme.typography.bodyMedium)
                }
                if (hasPassword) {
                    Text(tr("Оставьте пустым, чтобы убрать пароль"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = { PinTextButton(enabled = form.problem == null, onClick = form::save) { Text(tr("Сохранить")) } },
        dismissButton = { PinTextButton(onClick = onClose) { Text(tr("Отмена")) } },
    )
}
