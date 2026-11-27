package com.deep.expense.sms

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.deep.expense.Store
import com.deep.expense.core.parser.SmsParser
import com.deep.expense.notify.Notifier
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Full historical scan (A2) and reconcile sweep (A4), sharing one code path. */
object Sync {
    data class Progress(val running: Boolean = false, val read: Int = 0, val total: Int = 0, val phase: String = "")
    private val _progress = MutableStateFlow(Progress())
    val progress: StateFlow<Progress> = _progress
    private val lock = Mutex()

    fun hasSmsPermission(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    suspend fun sweep(context: Context, notifyNew: Boolean = true): Int = lock.withLock {
        if (!hasSmsPermission(context)) return 0
        val prefs = Store.prefs
        val repo = Store.repo
        val initial = !prefs.initialScanDone
        val since = if (initial) 0L else (prefs.lastSweepAt - 6 * 3_600_000L).coerceAtLeast(0)
        val startedAt = System.currentTimeMillis()
        val total = if (initial) SmsReader.inboxCount(context) else 0
        _progress.value = Progress(true, 0, total, if (initial) "Reading your inbox" else "Checking for new messages")
        val newTxns = mutableListOf<Long>()
        var inserted = 0
        SmsReader.read(context, since) { page, read ->
            val r = repo.ingest(page, recompute = false)
            inserted += r.inserted
            newTxns += r.newTxnIds
            _progress.value = _progress.value.copy(read = read)
        }
        if (prefs.parserVersion != SmsParser.VERSION && !initial) {
            _progress.value = _progress.value.copy(phase = "Re-parsing with parser v${SmsParser.VERSION}")
            repo.reparseAll()
        } else {
            _progress.value = _progress.value.copy(phase = "Building your ledger")
            repo.recompute()
            prefs.parserVersion = SmsParser.VERSION
        }
        prefs.lastSweepAt = startedAt
        if (initial) prefs.initialScanDone = true
        _progress.value = Progress(false, _progress.value.read, total, "Done")
        if (notifyNew && !initial) Notifier.afterIngest(context, newTxns)
        inserted
    }
}
