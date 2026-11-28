package com.deep.expense.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.deep.expense.Store
import com.deep.expense.backup.BackupManager
import com.deep.expense.notify.Notifier
import com.deep.expense.sms.Sync
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

object Schedules {
    fun ensure(context: Context) {
        val wm = WorkManager.getInstance(context)
        wm.enqueueUniquePeriodicWork("reconcile", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReconcileWorker>(4, TimeUnit.HOURS).build())
        wm.enqueueUniquePeriodicWork("backup", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<BackupWorker>(24, TimeUnit.HOURS).setInitialDelay(2, TimeUnit.HOURS).build())
        val now = LocalDateTime.now()
        var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).withHour(10).withMinute(0)
        if (!next.isAfter(now)) next = next.plusWeeks(1)
        val delayMin = java.time.Duration.between(now, next).toMinutes()
        var daily = now.withHour(21).withMinute(0).withSecond(0)
        if (!daily.isAfter(now)) daily = daily.plusDays(1)
        wm.enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS).setInitialDelay(java.time.Duration.between(now, daily).toMinutes(), TimeUnit.MINUTES).build())
        wm.enqueueUniquePeriodicWork("digest", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DigestWorker>(7, TimeUnit.DAYS).setInitialDelay(delayMin, TimeUnit.MINUTES).build())
    }
}

/** A4: reconcile sweep every 4 hours. */
class ReconcileWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = runCatching { Sync.sweep(applicationContext); Result.success() }.getOrElse { Result.retry() }
}

/** K4: daily encrypted backup to your chosen folder, keeping the last 7. */
class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        if (Store.prefs.backupTreeUri == null) return Result.success()
        return runCatching { BackupManager.backupNow(applicationContext); Result.success() }.getOrElse {
            Store.prefs.lastBackupResult = "Failed: ${it.message}"; Result.retry()
        }
    }
}

/** J2: Sunday digest. */
class DigestWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { if (Store.prefs.weeklyDigest) Notifier.weeklyDigest(applicationContext); return Result.success() }
}

/** Evening: daily summary and bill reminders. */
class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        runCatching { if (Store.prefs.dailySummary) Notifier.dailySummary(applicationContext) }
        runCatching { Notifier.billReminders(applicationContext) }
        return Result.success()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { if (intent.action == Intent.ACTION_BOOT_COMPLETED) Schedules.ensure(context) }
}
