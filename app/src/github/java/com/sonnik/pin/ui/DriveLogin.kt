package com.sonnik.pin.ui

import androidx.compose.runtime.Composable
import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.result.IntentSenderRequest
import com.sonnik.pin.sync.DriveAuth
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.sonnik.pin.engine.tr

@Composable
internal fun rememberDriveLogin(onDriveConnected: () -> Unit, onMessage: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val appContext = LocalContext.current.applicationContext
    val signIn = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        runCatching { DriveAuth.resultFromIntent(appContext, result.data) }
            .onSuccess { if (it.accessToken != null) onDriveConnected() else onMessage(tr("Google не выдал доступ к Диску")) }
            .onFailure { onMessage(tr("Вход не удался: {0}", DriveAuth.describe(it))) }
    }
    return { connectDrive(context, signIn, onDriveConnected, onMessage) }
}

private fun connectDrive(
    context: Context,
    launcher: androidx.activity.result.ActivityResultLauncher<IntentSenderRequest>,
    onConnected: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val activity = context.findActivity() ?: return
    if (!DriveAuth.playServicesAvailable(context)) {
        onMessage(tr("На телефоне нет сервисов Google Play — вход в Google Диск невозможен. Экспорт в zip работает без Google."))
        return
    }
    DriveAuth.authorize(activity)
        .addOnSuccessListener { result ->
            val pending = result.pendingIntent
            if (result.hasResolution() && pending != null) {
                launcher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
            } else {
                onConnected()
            }
        }
        .addOnFailureListener { onMessage(tr("Вход не удался: {0}", DriveAuth.describe(it))) }
}

private fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) {
        if (c is Activity) return c
        c = c.baseContext
    }
    return null
}
