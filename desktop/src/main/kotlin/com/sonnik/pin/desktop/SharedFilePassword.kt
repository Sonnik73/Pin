package com.sonnik.pin.desktop

import com.sonnik.pin.engine.HelpTopic
import com.sonnik.pin.ui.PinButton
import com.sonnik.pin.ui.PinOutlinedButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.sonnik.pin.data.SecretArchive
import com.sonnik.pin.data.SharedFileSecret
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Пароль общего файла Pin.zip на этом компьютере — под защитой учётной записи Windows ([DesktopSecretStore]). Заданный
 * пароль закрывает файл шифром при каждом сохранении; убранный компьютер помнит, пока общий файл не станет открытым.
 * Чтение хранилища идёт через PowerShell и занимает полсекунды, поэтому пароль читается один раз и держится в памяти;
 * [preload] зовётся при старте в фоне. Флаг «закрывать шифром» — не секрет, лежит рядом открытым.
 */
object SharedFilePassword : SharedFileSecret {
    private const val NAME = DesktopSecretStore.SHARED_FILE_PASSWORD
    private val flags = pinPreferences("secrets")
    private var cached: String? = null
    private var loaded = false
    @Volatile private var sealing = runCatching { flags.getBoolean(KEY_ENCRYPT, false) }.getOrDefault(false)
    private val changes = mutableStateOf(0)

    /** Счётчик изменений: панель настроек перечитывает «задан / не задан». */
    val revision: State<Int> get() = changes

    /** Пароль или null (не задан, либо защищённое значение не раскрылось — тогда пароль попросят задать заново). */
    fun get(): String? = synchronized(this) {
        if (!loaded) {
            cached = runCatching { DesktopSecretStore.get(NAME) }.getOrNull()
            loaded = true
        }
        cached
    }

    override fun password(): String? = get()

    override fun encrypt(): Boolean = sealing

    /** Не получилось сохранить в хранилище — исключение, прежний пароль остаётся. */
    override fun set(password: String) {
        DesktopSecretStore.put(NAME, password)
        synchronized(this) {
            cached = password
            loaded = true
        }
        seal(true)
    }

    override fun remove() = seal(false)

    override fun forget() {
        // Зовётся при каждом чтении открытого файла: без сохранённого пароля ничего не делать — чтение хранилища небыстрое.
        if (sealing || get() == null) return
        DesktopSecretStore.put(NAME, null)
        synchronized(this) {
            cached = null
            loaded = true
        }
    }

    private fun seal(value: Boolean) {
        sealing = value
        changes.value++
        runCatching { flags.putBoolean(KEY_ENCRYPT, value); flags.flush() }
    }

    /** Прочитать пароль заранее, в фоне — пока пользователь не дошёл до файла. */
    fun preload() {
        Thread({ runCatching { get() } }, "pin-shared-file-password").apply { isDaemon = true }.start()
    }

    private const val KEY_ENCRYPT = "shared-file-encrypt"
}

/** «Защита»: пароль общего файла — задан или нет; задать, сменить или убрать. После смены [store] перечитывает файл. */
@Composable
internal fun PasswordFields(store: PinStore? = null) {
    // Чтение хранилища — половина секунды: не в потоке интерфейса и не в композиции; после «Сохранить» — заново.
    var hasPassword by remember { mutableStateOf<Boolean?>(null) }
    val revision = SharedFilePassword.revision.value
    LaunchedEffect(revision) { hasPassword = withContext(Dispatchers.IO) { SharedFilePassword.encrypt() } }
    var editing by remember { mutableStateOf(false) }

    FieldLabel(tr("Защита"))
    Card {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("Пароль на общий файл"), style = MaterialTheme.typography.bodyLarge)
                when (hasPassword) {
                    null -> Unit
                    true -> Hint(tr("Пароль задан: Pin.zip закрыт шифром при сохранении"))
                    false -> Hint(tr("Пароль не задан: Pin.zip лежит открытым"))
                }
                if (Portable.enabled) Hint(tr("На другом компьютере пароль нужно ввести заново. Пароль защищает общий Pin.zip. Локальные копии и открытые вложения в data хранятся без шифрования."))
                else Hint(tr("С паролем Pin.zip закрывается шифром при каждом сохранении — открыть его без пароля нельзя, даже сняв копию с Диска. Тот же пароль введите на каждом телефоне и компьютере, где открыт этот файл. Забытый пароль восстановить нельзя."))
            }
            PinOutlinedButton(onClick = { editing = true }, enabled = hasPassword != null) {
                Text(if (hasPassword == true) tr("Сменить…") else tr("Задать…"))
            }
        }
    }
    if (editing && hasPassword != null) {
        EditDialog(tr("Пароль на общий файл"), 400, topic = HelpTopic.PASSWORD, onClose = { editing = false }) {
            SharedPasswordContent(hasPassword == true, onClose = { editing = false })
        }
    }
    // Пароль задали, сменили или убрали: файл перечитывают и записывают заново — закрытым или открытым.
    if (revision > 0) LaunchedEffect(revision) { store?.rewrite() }
}

/** Поля пароля и повтор, показ по флажку; пустой пароль при заданном — убрать пароль. */
@Composable
private fun SharedPasswordContent(hasPassword: Boolean, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    // Убрать пароль — пустое поле; задать или сменить — не короче [SecretArchive.MIN_PASSWORD] и дважды одинаково.
    val problem = SecretArchive.passwordProblem(password, repeat, hasPassword)
    DialogBody(
        buttons = {
            Spacer(Modifier.weight(1f))
            PinOutlinedButton(onClick = onClose, enabled = !busy) { Text(tr("Отмена")) }
            PinButton(
                enabled = !busy && problem == null,
                onClick = {
                    busy = true
                    failure = null
                    scope.launch {
                        failure = withContext(Dispatchers.IO) {
                            // Пустое поле при заданном пароле — убрать пароль: компьютер помнит его, пока общий файл не станет открытым.
                            runCatching { if (hasPassword && password.isEmpty()) SharedFilePassword.remove() else SharedFilePassword.set(password) }
                                .fold({ null }, { tr("Не удалось сохранить пароль") })
                        }
                        if (failure == null) onClose() else busy = false
                    }
                },
            ) { Text(tr("Сохранить")) }
        },
        error = failure,
    ) {
        PasswordField(tr("Новый пароль"), password, show) { password = it }
        PasswordField(tr("Ещё раз"), repeat, show) { repeat = it }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = show, onCheckedChange = { show = it })
            Text(tr("Показать пароль"), style = MaterialTheme.typography.bodyMedium)
        }
        if (hasPassword) Hint(tr("Оставьте пустым, чтобы убрать пароль"))
    }
}

@Composable
private fun PasswordField(label: String, value: String, show: Boolean, onChange: (String) -> Unit) {
    OutlinedTextField(
        value,
        onChange,
        label = { Text(label) },
        textStyle = fieldTextStyle,
        singleLine = true,
        visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth(),
    )
}
