package com.sonnik.pin.ui

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.sonnik.pin.engine.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Замок приложения. Включается в настройках и запирает Pin при каждом открытии: при старте и после того, как окно ушло
 * с экрана. Вместо данных — экран с замком, а подтверждение показывает сама система: отпечаток, лицо или PIN телефона
 * (`BiometricPrompt`, на Android 8–9 — PIN телефона). Своего пароля нет: подтвердить личность может только владелец
 * телефона, другого способа открыть данные приложение не знает.
 */
class AppLock(context: Context) {
    private val prefs = context.getSharedPreferences("lock", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(prefs.getBoolean(KEY, false))
    private val _locked = MutableStateFlow(_enabled.value)
    private var asked = false

    val enabled: StateFlow<Boolean> = _enabled
    val locked: StateFlow<Boolean> = _locked

    /** Система показывает подтверждение прямо сейчас. */
    @Volatile
    internal var prompting = false

    /** Включить или выключить. Включение не запирает сейчас — замок сработает при следующем открытии. */
    fun setEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY, value).apply()
        synchronized(this) {
            _enabled.value = value
            _locked.value = false
            asked = false
        }
    }

    /**
     * Окно ушло с экрана — запереть, если замок включён. Если в это время система показывает подтверждение (на некоторых
     * телефонах его окно закрывает наше), это не уход: иначе после отмены подтверждение появлялось бы снова само.
     */
    fun lock() {
        synchronized(this) {
            if (!_enabled.value) return
            if (!prompting) asked = false
            _locked.value = true
        }
    }

    fun unlock() {
        synchronized(this) {
            asked = false
            _locked.value = false
        }
    }

    /** true — с момента запирания подтверждение ещё не спрашивали, и его пора показать (один раз за запирание). */
    fun askOnce(): Boolean = synchronized(this) {
        if (!_locked.value || asked) false else {
            asked = true
            true
        }
    }

    /** На телефоне задан PIN, графический ключ или пароль — без них подтверждать нечем. */
    fun canLock(context: Context): Boolean = context.getSystemService(KeyguardManager::class.java)?.isKeyguardSecure == true

    private companion object {
        const val KEY = "enabled"
    }
}

/** Способ показать подтверждение системы; [problem] — текст последнего сбоя или null. */
internal class SystemUnlock(private val asker: (onError: (String) -> Unit) -> Unit) {
    var problem by mutableStateOf<String?>(null)
        private set

    fun ask() {
        problem = null
        asker { problem = it }
    }
}

/**
 * [SystemUnlock] окна приложения. Библиотека показывает окно подтверждения из своего фрагмента, поэтому нужно окно
 * приложения — наследник `FragmentActivity`; без него (в тестах) подтверждение недоступно.
 */
@Composable
internal fun rememberSystemUnlock(lock: AppLock): SystemUnlock {
    val activity = LocalContext.current as? FragmentActivity
    return remember(activity, lock) {
        SystemUnlock { onError ->
            val window = activity?.takeIf { !it.isFinishing && !it.isDestroyed }
                ?: return@SystemUnlock onError(tr("Система не показала подтверждение"))
            runCatching { askSystemUnlock(window, lock, onError) }
                .onFailure {
                    lock.prompting = false
                    onError(it.message ?: tr("Система не показала подтверждение"))
                }
        }
    }
}

/**
 * Пока заперто — экран с замком вместо [content]. Открыв окно или вернувшись в него, подтверждение появляется само;
 * после отмены — только по кнопке «Открыть». Состояние приложения (открытый экран, черновик редактора, прокрутка)
 * переживает запирание: `rememberSaveable` держится в держателе, а не в самой композиции.
 */
@Composable
internal fun LockGate(lock: AppLock, unlock: SystemUnlock, content: @Composable () -> Unit) {
    val locked by lock.locked.collectAsStateWithLifecycle()
    val holder = rememberSaveableStateHolder()
    if (!locked) {
        holder.SaveableStateProvider("app") { content() }
        return
    }
    BackHandler {}
    LifecycleResumeEffect(Unit) {
        if (lock.askOnce()) unlock.ask()
        onPauseOrDispose { }
    }
    LockScreen(unlock.problem, onOpen = unlock::ask)
}

/** Экран с замком: что случилось, как открыть и кнопка, если подтверждение отменили. */
@Composable
internal fun LockScreen(problem: String?, onOpen: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(56.dp))
            Spacer(Modifier.height(16.dp))
            Text(tr("Pin заблокирован"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                tr("Откройте отпечатком, лицом или PIN телефона"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (problem != null) {
                Spacer(Modifier.height(8.dp))
                Text(problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Spacer(Modifier.height(24.dp))
            Button(onClick = onOpen) { Text(tr("Открыть")) }
        }
    }
}

/**
 * Подтверждение системы: на Android 10 и новее — окно `BiometricPrompt` (отпечаток, лицо или PIN телефона), на Android 8–9 —
 * экран PIN телефона; его показывает библиотека androidx.biometric, своего пароля у приложения нет. Включённому замку
 * нечем подтверждать, если PIN телефона сняли, — тогда замок выключается. Сбой показывает [onError].
 */
internal fun askSystemUnlock(activity: FragmentActivity, lock: AppLock, onError: (String) -> Unit) {
    if (!lock.canLock(activity)) {
        lock.setEnabled(false)
        return
    }
    val prompt = BiometricPrompt(
        activity,
        ContextCompat.getMainExecutor(activity),
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                lock.prompting = false
                lock.unlock()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                lock.prompting = false
                // PIN телефона сняли, пока замок был включён: подтверждать нечем — замок больше не защищает.
                if (errorCode == BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL) lock.setEnabled(false) else onError(errString.toString())
            }
        },
    )
    // Отпечаток или лицо вместе с PIN телефона система показывает с Android 10; на Android 8–9 — только PIN телефона.
    val authenticators = if (Build.VERSION.SDK_INT >= 29) {
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.DEVICE_CREDENTIAL
    }
    lock.prompting = true
    prompt.authenticate(
        BiometricPrompt.PromptInfo.Builder()
            .setTitle(tr("Pin заблокирован"))
            .setSubtitle(tr("Откройте отпечатком, лицом или PIN телефона"))
            .setAllowedAuthenticators(authenticators)
            .build(),
    )
}
