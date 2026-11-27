package com.deep.expense.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.deep.expense.R
import com.deep.expense.Store
import com.deep.expense.core.insights.Budget
import com.deep.expense.core.insights.Budgets
import com.deep.expense.core.insights.Insights
import com.deep.expense.core.insights.Time
import com.deep.expense.core.ledger.Categories
import com.deep.expense.ui.MainActivity
import com.deep.expense.util.Fmt
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** J1 post-transaction notification, J2 weekly digest, I1 budget alerts. */
object Notifier {
    const val CH_TXN = "txn"; const val CH_DIGEST = "digest"; const val CH_ALERT = "alerts"
    const val EXTRA_TXN = "open_txn"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_TXN, "New transactions", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_DIGEST, "Weekly digest", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Budget and unusual-spend alerts", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun can(c: Context) = android.os.Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openIntent(c: Context, txnId: Long?, req: Int): PendingIntent {
        val i = Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (txnId != null) i.putExtra(EXTRA_TXN, txnId)
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    suspend fun afterIngest(c: Context, newTxnIds: List<Long>) {
        if (newTxnIds.isEmpty()) return
        val repo = Store.repo
        if (Store.prefs.txnNotifications && can(c)) {
            for (id in newTxnIds.takeLast(5)) {
                val t = repo.dao.txn(id) ?: continue
                if (!t.live || !t.countsAsSpend) continue
                val who = t.merchant ?: t.person ?: "Payment"
                val n = NotificationCompat.Builder(c, CH_TXN).setSmallIcon(R.drawable.ic_notif)
                    .setContentTitle("${Fmt.money(t.amount, force = true)} · $who")
                    .setContentText(Categories.name(t.category) + " · " + Fmt.dateTime(t.at))
                    .setContentIntent(openIntent(c, t.id, id.toInt()))
                    .addAction(0, "Not a spend", NotificationActionReceiver.pending(c, NotificationActionReceiver.ACTION_EXCLUDE, t.key, id.toInt()))
                    .addAction(0, "Change category", openIntent(c, t.id, id.toInt() + 1_000_000))
                    .setAutoCancel(true).build()
                runCatching { NotificationManagerCompat.from(c).notify(id.toInt(), n) }
            }
        }
        if (Store.prefs.budgetAlerts) budgetAlerts(c)
    }

    private suspend fun budgetAlerts(c: Context) {
        if (!can(c)) return
        val budgets = Store.repo.dao.allBudgets().map { Budget(it.category, it.limitPaise, it.rollover) }
        if (budgets.isEmpty()) return
        val today = LocalDate.now(Time.IST)
        val ym = YearMonth.from(today)
        val st = Budgets.status(Store.repo.facts(), budgets, ym, today)
        val sent = Store.prefs.sentBudgetAlerts.toMutableSet()
        for (s in st) {
            val level = when { s.pct >= 100 -> 100; s.pct >= 80 -> 80; s.projected > s.available && today.dayOfMonth >= 7 -> 1; else -> 0 }
            if (level == 0) continue
            val key = "${s.budget.category}|$ym|$level"
            if (key in sent) continue
            sent += key
            val title = when (level) { 100 -> "Over budget: ${Categories.name(s.budget.category)}"; 80 -> "80% of ${Categories.name(s.budget.category)} budget used"; else -> "${Categories.name(s.budget.category)} is on track to overshoot" }
            val n = NotificationCompat.Builder(c, CH_ALERT).setSmallIcon(R.drawable.ic_notif).setContentTitle(title)
                .setContentText("${Fmt.money(s.spent, force = true)} of ${Fmt.money(s.available, force = true)} · projected ${Fmt.money(s.projected, force = true)}")
                .setContentIntent(openIntent(c, null, key.hashCode())).setAutoCancel(true).build()
            runCatching { NotificationManagerCompat.from(c).notify(key.hashCode(), n) }
        }
        Store.prefs.sentBudgetAlerts = sent.filter { it.contains("|$ym|") }.toSet()
    }

    suspend fun weeklyDigest(c: Context) {
        if (!can(c)) return
        val facts = Store.repo.facts()
        val today = LocalDate.now(Time.IST)
        val thisWeek = Time.days(today.minusDays(6), today.plusDays(1))
        val lastWeek = Time.days(today.minusDays(13), today.minusDays(6))
        val now = Insights.spend(facts, thisWeek); val before = Insights.spend(facts, lastWeek)
        val movers = Insights.variance(facts, lastWeek, thisWeek).take(2).joinToString(", ") { "${it.key} ${if (it.now >= it.before) "+" else "−"}${Fmt.compact(kotlin.math.abs(it.now - it.before))}" }
        val n = NotificationCompat.Builder(c, CH_DIGEST).setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("This week: ${Fmt.money(now, force = true)} (last week ${Fmt.money(before, force = true)})")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Biggest changes: ${movers.ifBlank { "none" }}"))
            .setContentIntent(openIntent(c, null, 42)).setAutoCancel(true).build()
        runCatching { NotificationManagerCompat.from(c).notify(42, n) }
    }
}

class NotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_EXCLUDE = "com.deep.expense.EXCLUDE"
        fun pending(c: Context, action: String, key: String, req: Int): PendingIntent =
            PendingIntent.getBroadcast(c, req, Intent(c, NotificationActionReceiver::class.java).setAction(action).putExtra("key", key).putExtra("nid", req),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra("key") ?: return
        val nid = intent.getIntExtra("nid", 0)
        val pending = goAsync()
        Store.scope.launch {
            try {
                if (intent.action == ACTION_EXCLUDE) Store.repo.setExcluded(key, true)
                NotificationManagerCompat.from(context).cancel(nid)
            } finally { pending.finish() }
        }
    }
}
