package com.sonnik.pin

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

/**
 * Экран ошибки после падения. Его открывает [CrashHandler] из падающего процесса, отчёт читается из файла ([CrashReport.read]).
 * Живёт в отдельном процессе (манифест), где [PinApp] ничего не инициализирует, и сам ничего из приложения не трогает —
 * темы, строки, палитры: то, из-за чего приложение упало, здесь не выполняется. Только системные виджеты и ресурсы APK.
 * Строки — системные, по языку телефона: выбранный в настройках язык приложение не читает.
 */
class CrashActivity : Activity() {
    private lateinit var reportView: TextView
    private var report: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_crash)
        reportView = findViewById(R.id.crash_report)
        show(CrashReport.read(this))
        findViewById<Button>(R.id.crash_copy).setOnClickListener { copy() }
        findViewById<Button>(R.id.crash_send).setOnClickListener { send() }
        findViewById<Button>(R.id.crash_restart).setOnClickListener { restart() }
        findViewById<Button>(R.id.crash_close).setOnClickListener { finish() }
    }

    /** Экран один на все падения (singleTask): отчёт нового падения приходит в открытое окно. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        show(CrashReport.read(this))
    }

    private fun show(text: String?) {
        report = text ?: getString(R.string.crash_no_report)
        reportView.text = report
        // Отчёт показан: следующее открытие приложения больше не встречает этим падением.
        CrashReport.markShown(this)
    }

    private fun copy() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(getString(R.string.crash_report_label), report))
        Toast.makeText(this, R.string.crash_copied, Toast.LENGTH_SHORT).show()
    }

    private fun send() {
        val share = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_send_subject))
            .putExtra(Intent.EXTRA_TEXT, report)
        startActivity(Intent.createChooser(share, getString(R.string.crash_send_title)))
    }

    /** Приложение открывается заново в чистом задании: окно, при котором упало, не восстанавливается. */
    private fun restart() {
        runCatching {
            packageManager.getLaunchIntentForPackage(packageName)?.let {
                startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
        }
        finish()
    }
}
