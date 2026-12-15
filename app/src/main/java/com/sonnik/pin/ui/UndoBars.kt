package com.sonnik.pin.ui

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.sonnik.pin.engine.tr

/** Запрос на плашку отмены: запись и её заголовок. */
internal data class Undo(val id: String, val title: String)

/**
 * Плашки отмены внизу экрана — «Выполнено: … · Отменить» и «Не выполнено: … · Вернуть»: случайную отметку снимают сразу,
 * не разыскивая задачу. Показывает [SnackbarHost] экрана, здесь только решают, какую плашку показать и что значат нажатия.
 *
 * Новая просьба (сменился [done] или [failed]) заменяет прежнюю плашку. Когда плашка уходит — нажали действие, смахнули
 * или она истекла, — запрос считают снятым ([onShown]); нажатое действие исполняют ([onUndoDone], [onUndoFailed]).
 */
@Composable
internal fun UndoBars(
    /** Что только что отметили выполненным — покажет «Отменить»; null — такой плашки не нужно. */
    done: Undo?,
    /** Что только что закрыли как «Не получилось» — покажет «Вернуть»; null — такой плашки не нужно. */
    failed: Undo?,
    snackbar: SnackbarHostState,
    onUndoDone: (Undo) -> Unit,
    onUndoFailed: (Undo) -> Unit,
    /** Плашка ушла (её нажали, смахнули или истекла) — спросивший может снять свой запрос. */
    onShown: (done: Boolean) -> Unit,
) {
    // «Выполнено · Отменить».
    LaunchedEffect(done) {
        val request = done ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(
            tr("Выполнено: {0}", request.title), actionLabel = tr("Отменить"), withDismissAction = true, duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) onUndoDone(request)
        onShown(true)
    }
    // «Не выполнено · Вернуть»: закрытая случайным нажатием разовая задача возвращается, как ничего и не было.
    LaunchedEffect(failed) {
        val request = failed ?: return@LaunchedEffect
        snackbar.currentSnackbarData?.dismiss()
        val result = snackbar.showSnackbar(
            tr("Не выполнено: {0}", request.title), actionLabel = tr("Вернуть"), withDismissAction = true, duration = SnackbarDuration.Short,
        )
        if (result == SnackbarResult.ActionPerformed) onUndoFailed(request)
        onShown(false)
    }
}
