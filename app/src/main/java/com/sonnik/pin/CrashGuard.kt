package com.sonnik.pin

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Ставит обработчик падений раньше всех. Провайдеры приложения создаются до `PinApp.onCreate` — WorkManager в их числе, —
 * и падение в них иначе осталось бы без отчёта. Сам ничего не предоставляет; в манифесте объявлен первым.
 * В процессе экрана ошибки (CrashReport) обработчик не ставится: упавший экран не должен затирать отчёт и открывать себя снова.
 */
class CrashGuard : ContentProvider() {
    override fun onCreate(): Boolean {
        val context = context ?: return false
        if (!CrashReport.inDiagnosticProcess(context)) CrashReport.install(context)
        return false
    }

    // Ничего не предоставляет: к нему не обращаются.
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}
