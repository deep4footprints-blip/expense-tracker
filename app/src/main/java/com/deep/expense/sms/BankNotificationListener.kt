package com.deep.expense.sms

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.deep.expense.Store
import com.deep.expense.core.model.Source
import com.deep.expense.core.parser.Extract
import com.deep.expense.data.IncomingMsg
import com.deep.expense.notify.Notifier
import kotlinx.coroutines.launch

/**
 * A15: captures transaction notifications from UPI apps, bank apps and messaging apps (RCS alerts that never
 * reach the SMS inbox). Only allow-listed packages; only texts that contain an amount. Dedup (D1) collapses
 * anything that also arrived by SMS.
 */
class BankNotificationListener : NotificationListenerService() {
    companion object {
        val payApps = mapOf(
            "com.google.android.apps.nbu.paisa.user" to "GPAY", "com.phonepe.app" to "PHONPE", "net.one97.paytm" to "PAYTM",
            "in.org.npci.upiapp" to "BHIM", "com.dreamplug.androidapp" to "CRED", "in.amazon.mShop.android.shopping" to "AMAZON",
            "com.snapwork.hdfc" to "HDFCBK", "com.csam.icici.bank.imobile" to "ICICIB", "com.sbi.lotusintouch" to "SBIINB",
            "com.axis.mobile" to "AXISBK", "com.msf.kbank.mobile" to "KOTAKB", "com.kotak811mobilebankingapp.instantsavingsupiscanandpayrecharge" to "KOTAKB",
            "com.idfcfirstbank.optimus" to "IDFCFB", "com.mobikwik_new" to "MOBIKW", "money.jupiter" to "JUPITR", "com.epifi.paisa" to "FIMONY",
        )
        val messagingApps = setOf("com.google.android.apps.messaging", "com.samsung.android.messaging")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!Store.prefs.notificationCapture) return
        val pkg = sbn.packageName
        val isPay = pkg in payApps
        if (!isPay && pkg !in messagingApps) return
        val ex = sbn.notification.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        val body = if (isPay) "$title. $text" else text
        if (!Extract.hasAmount(body)) return
        // Messaging apps: keep only alphanumeric business senders (the conversation title), not people.
        val sender = if (isPay) "NT-${payApps[pkg]}" else title.takeIf { t -> t.any { it.isLetter() } && t.none { it == ' ' } } ?: return
        Store.scope.launch {
            val r = Store.repo.ingest(listOf(IncomingMsg(sender, body, sbn.postTime, -1, Source.NOTIFICATION)))
            Notifier.afterIngest(applicationContext, r.newTxnIds)
            runCatching { com.deep.expense.loc.Locator.tag(applicationContext, r.newTxnIds) }
        }
    }
}
