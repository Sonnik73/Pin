package com.sonnik.pin.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.sonnik.pin.data.*
import com.sonnik.pin.engine.Feature
import com.sonnik.pin.engine.tr
import java.util.UUID
import kotlinx.coroutines.launch

/** Никаких записей по входящему Intent до явного нажатия «Сохранить». */
@Composable
internal fun QuickNote(intent: Intent, repo: PinRepository, activity: ComponentActivity) {
    val shared = intent.takeIf { it.action == Intent.ACTION_SEND }
    val image = shared?.takeIf { it.type?.startsWith("image/") == true }
        ?.let { IntentCompat.getParcelableExtra(it, Intent.EXTRA_STREAM, Uri::class.java) }
    var body by rememberSaveable { mutableStateOf(shared?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val id = rememberSaveable { UUID.randomUUID().toString() }
    HelpTitle(tr("Заметка"), com.sonnik.pin.engine.HelpTopic.NOTES)
    OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(), minLines = 2, maxLines = 5, enabled = !saving)
    val canAttach = Feature.ATTACHMENTS.on()
    if (image != null) Text(if (canAttach) tr("Приложено изображение") else tr("Вложения отключены"))
    if (failed) Text(tr("Не удалось сохранить заметку"), color = MaterialTheme.colorScheme.error)
    NoteStrip {
        PinButton({
            saving = true
            activity.lifecycleScope.launch {
                try {
                    val file = image?.let {
                        require(it.scheme == "content" && it.authority?.startsWith(activity.packageName) == false)
                        readNoteAttachment(activity.application, it)
                    }
                    val title = shared?.getStringExtra(Intent.EXTRA_SUBJECT)?.takeIf(String::isNotBlank)
                        ?: body.lineSequence().firstOrNull { it.isNotBlank() }?.take(72) ?: file?.first.orEmpty()
                    repo.saveNote(NoteEdit(id, null, NoteDraft(title, body)))
                    if (file != null) repo.addAttachment(id, file.first, file.second)
                    activity.finish()
                } catch (_: Exception) {
                    failed = true
                    saving = false
                }
            }
        }, enabled = !saving && (body.isNotBlank() || image != null) && (image == null || canAttach)) { Text(tr("Сохранить")) }
        if (Feature.VOICE.on()) NoteVoice { body = (body + " " + it).trim() }
    }
}
